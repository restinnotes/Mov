import { test } from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import worker from '../src/index.ts'
import { newCode, unlock } from './vault-helper.mjs'

function setup() {
  const db = new DatabaseSync(':memory:')
  for (const migration of ['0001_init', '0002_playback', '0003_privacy', '0005_account_binding', '0006_password_e2ee']) {
    db.exec(readFileSync(new URL('../migrations/' + migration + '.sql', import.meta.url), 'utf8'))
  }
  const DB = {
    prepare(sql) {
      const statement = db.prepare(sql)
      return {
        bind(...values) {
          const args = values.map(v => v instanceof ArrayBuffer ? new Uint8Array(v) : v)
          return {
            first: () => statement.get(...args),
            all: () => ({ results: statement.all(...args) }),
            run: () => ({ meta: statement.run(...args) }),
          }
        },
      }
    },
    batch(statements) {
      db.exec('BEGIN')
      try {
        const results = statements.map(s => s.run())
        db.exec('COMMIT')
        return results
      } catch (e) {
        db.exec('ROLLBACK')
        throw e
      }
    },
  }
  const callApi = (path, method = 'GET', token = null, body = undefined, headers = {}) =>
    worker.fetch(
      new Request('https://example.org/v1/' + path, {
        method,
        headers: {
          ...(token ? { Authorization: 'Bearer ' + token } : {}),
          ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
          ...headers,
        },
        body: body !== undefined ? JSON.stringify(body) : undefined,
      }),
      { DB },
    )
  return { callApi }
}

const toB64 = bytes => Buffer.from(bytes).toString('base64')
const fromB64 = str => new Uint8Array(Buffer.from(str, 'base64'))

test('independent credential vault, device approval with ECDH key transfer, recovery unlock and revocation', async () => {
  const { callApi } = setup()

  // Device A registers on Android
  const reg = await (await callApi('auth/register', 'POST', null, {
    username: 'alice',
    password: 'password123',
    deviceName: 'Pixel Android',
    platform: 'android',
  })).json()
  assert.ok(reg.token)
  assert.ok(reg.sessionId)
  assert.equal(reg.credKeyId, null)

  // Device A creates an independent credential key and uploads encrypted QQ credential
  const credCode = newCode()
  const credVault = await unlock('alice', credCode)
  const payload = { v: 1, provider: 'qq', payload: { raw: { str_musicid: '123456', musickey: 'secret_key' } } }
  const sealedBytes = await credVault.seal(new TextEncoder().encode(JSON.stringify(payload)), 'credentials')
  const putRes = await callApi('credentials/qq', 'PUT', reg.token, { sealed: toB64(sealedBytes) })
  assert.equal(putRes.status, 200)
  const putJson = await putRes.json()
  assert.equal(putJson.provider, 'qq')
  assert.equal(putJson.keyId, credVault.keyId)

  // Server rejects unencrypted / malformed credential payloads
  assert.equal((await callApi('credentials/bilibili', 'PUT', reg.token, { sealed: toB64(new Uint8Array([1, 2, 3])) })).status, 400)
  // Server rejects mismatched encryption key
  const wrongVault = await unlock('alice', newCode())
  const wrongSealed = await wrongVault.seal(new TextEncoder().encode('{}'), 'credentials')
  assert.equal((await callApi('credentials/bilibili', 'PUT', reg.token, { sealed: toB64(wrongSealed) })).status, 409)

  // Device B logs in on Web (untrusted by default)
  const webLogin = await (await callApi('auth/login', 'POST', null, {
    username: 'alice',
    password: 'password123',
    deviceName: 'Chrome Web',
    platform: 'web',
  })).json()
  assert.equal(webLogin.credKeyId, credVault.keyId)

  // Untrusted Device B sees metadata only, NOT sealed ciphertext!
  const beforeApprove = await (await callApi('credentials', 'GET', webLogin.token)).json()
  assert.equal(beforeApprove.currentDeviceTrusted, false)
  assert.equal(beforeApprove.canReadSecrets, false)
  assert.equal(beforeApprove.providers.length, 1)
  assert.equal(beforeApprove.providers[0].provider, 'qq')
  assert.equal(beforeApprove.providers[0].sealed, undefined)

  // Untrusted Device B cannot overwrite credentials
  assert.equal((await callApi('credentials/qq', 'PUT', webLogin.token, { sealed: toB64(sealedBytes) })).status, 403)

  // Device B initiates ECDH P-256 device approval request
  const webKeyPair = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits'])
  const webPubRaw = new Uint8Array(await crypto.subtle.exportKey('raw', webKeyPair.publicKey))
  const reqRes = await (await callApi('devices/approval-request', 'POST', webLogin.token, {
    publicKey: toB64(webPubRaw),
  })).json()
  assert.match(reqRes.verifyCode, /^\d{6}$/)

  // Device A lists devices and sees Device B's pending approval with matching verifyCode
  const devicesRes = await (await callApi('devices', 'GET', reg.token)).json()
  assert.equal(devicesRes.devices.length, 2)
  const pendingWeb = devicesRes.devices.find(d => d.id === webLogin.sessionId)
  assert.equal(pendingWeb.pendingApproval.verifyCode, reqRes.verifyCode)

  // Device A wraps the raw 32-byte credential key using ECDH + AES-GCM and approves Device B
  const androidKeyPair = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits'])
  const androidPubRaw = new Uint8Array(await crypto.subtle.exportKey('raw', androidKeyPair.publicKey))
  const importedWebPub = await crypto.subtle.importKey('raw', fromB64(pendingWeb.pendingApproval.publicKey), { name: 'ECDH', namedCurve: 'P-256' }, false, [])
  const sharedBitsA = new Uint8Array(await crypto.subtle.deriveBits({ name: 'ECDH', public: importedWebPub }, androidKeyPair.privateKey, 256))
  const info = new TextEncoder().encode('mov:device-approve:1:alice')
  const wrapKeyMaterialA = new Uint8Array(sharedBitsA.length + info.length)
  wrapKeyMaterialA.set(sharedBitsA)
  wrapKeyMaterialA.set(info, sharedBitsA.length)
  const wrapKeyA = await crypto.subtle.importKey('raw', await crypto.subtle.digest('SHA-256', wrapKeyMaterialA), 'AES-GCM', false, ['encrypt'])
  const rawCredKey = Uint8Array.from(credCode.replace(/-/g, '').match(/../g), n => parseInt(n, 16))
  const iv = crypto.getRandomValues(new Uint8Array(12))
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: info }, wrapKeyA, rawCredKey))
  const wrapped = new Uint8Array(12 + ct.length)
  wrapped.set(iv)
  wrapped.set(ct, 12)

  const approveRes = await callApi(`devices/${webLogin.sessionId}/approve`, 'POST', reg.token, {
    approverPublicKey: toB64(androidPubRaw),
    wrappedKey: toB64(wrapped),
  })
  assert.equal(approveRes.status, 200)

  // Device B polls approval status, unwraps the credential key, and acks to wipe wrappedKey
  const statusRes = await (await callApi('devices/approval-status', 'GET', webLogin.token)).json()
  assert.equal(statusRes.status, 'approved')
  const importedAndroidPub = await crypto.subtle.importKey('raw', fromB64(statusRes.approverPublicKey), { name: 'ECDH', namedCurve: 'P-256' }, false, [])
  const sharedBitsB = new Uint8Array(await crypto.subtle.deriveBits({ name: 'ECDH', public: importedAndroidPub }, webKeyPair.privateKey, 256))
  const wrapKeyMaterialB = new Uint8Array(sharedBitsB.length + info.length)
  wrapKeyMaterialB.set(sharedBitsB)
  wrapKeyMaterialB.set(info, sharedBitsB.length)
  const wrapKeyB = await crypto.subtle.importKey('raw', await crypto.subtle.digest('SHA-256', wrapKeyMaterialB), 'AES-GCM', false, ['decrypt'])
  const wrappedBytes = fromB64(statusRes.wrappedKey)
  const unwrapped = new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: wrappedBytes.slice(0, 12), additionalData: info }, wrapKeyB, wrappedBytes.slice(12)))
  const recoveredCode = Buffer.from(unwrapped).toString('hex')
  const webVault = await unlock('alice', recoveredCode, statusRes.keyId)
  assert.equal(webVault.keyId, credVault.keyId)

  await callApi('devices/approval-ack', 'POST', webLogin.token)
  assert.equal((await (await callApi('devices/approval-status', 'GET', webLogin.token)).json()).status, 'none')

  // Now Device B can read & decrypt the synced QQ credential!
  const afterApprove = await (await callApi('credentials', 'GET', webLogin.token)).json()
  assert.equal(afterApprove.currentDeviceTrusted, true)
  assert.equal(afterApprove.canReadSecrets, true)
  const decrypted = JSON.parse(new TextDecoder().decode(await webVault.open(fromB64(afterApprove.providers[0].sealed), 'credentials')))
  assert.equal(decrypted.payload.raw.str_musicid, '123456')

  // Device C logs in and unlocks directly via recovery code
  const deskLogin = await (await callApi('auth/login', 'POST', null, {
    username: 'alice',
    password: 'password123',
    deviceName: 'Windows Desktop',
    platform: 'desktop',
  })).json()
  assert.equal((await callApi('credentials/unlock', 'POST', deskLogin.token, { keyId: wrongVault.keyId })).status, 409)
  assert.equal((await callApi('credentials/unlock', 'POST', deskLogin.token, { keyId: credVault.keyId })).status, 200)
  assert.equal((await (await callApi('credentials', 'GET', deskLogin.token)).json()).canReadSecrets, true)

  // Device A revokes Device C; Device C immediately gets 401
  const revokeRes = await (await callApi(`devices/${deskLogin.sessionId}`, 'DELETE', reg.token)).json()
  assert.equal(revokeRes.revoked, true)
  assert.equal((await callApi('credentials', 'GET', deskLogin.token)).status, 401)

  // Delete all cloud credentials resets vault and trust
  assert.equal((await callApi('credentials', 'DELETE', reg.token)).status, 200)
  const cleared = await (await callApi('credentials', 'GET', reg.token)).json()
  assert.equal(cleared.keyId, null)
  assert.equal(cleared.providers.length, 0)
})
