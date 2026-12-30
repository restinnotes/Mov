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
        body: body instanceof Uint8Array ? body : body !== undefined ? JSON.stringify(body) : undefined,
      }),
      { DB },
    )
  return { callApi, db }
}

function makeWrappedDek() {
  const bytes = new Uint8Array(64)
  bytes.set([77, 79, 86, 75]) // "MOVK"
  crypto.getRandomValues(bytes.subarray(4))
  return Buffer.from(bytes).toString('base64')
}

const VALID_KDF_PARAMS = { m: 19456, t: 2, p: 1 }

test('e2ee-v2 register/prelogin/login never accepts raw password and pins DEK on sync and credentials', async () => {
  const { callApi, db } = setup()

  // Non-existent user prelogin returns deterministic fake e2ee-v2 salt (no account enumeration)
  const ghost1 = await (await callApi('auth/prelogin', 'POST', null, { username: 'NoSuchUser' })).json()
  const ghost2 = await (await callApi('auth/prelogin', 'POST', null, { username: 'nosuchuser' })).json()
  assert.equal(ghost1.authMode, 'e2ee-v2')
  assert.equal(ghost1.kdfAlg, 'argon2id-v1')
  assert.equal(ghost1.kdfSalt, ghost2.kdfSalt)
  assert.match(ghost1.kdfSalt, /^[a-f0-9]{32}$/)

  const dekCode = newCode()
  const dekVault = await unlock('Alice', dekCode)
  const authKey = 'ab'.repeat(32)
  const kdfSalt = 'cd'.repeat(16)
  const wrappedDek = makeWrappedDek()

  // Rejects raw password in e2ee-v2 mode
  const badPw = await callApi('auth/register', 'POST', null, {
    username: 'Alice',
    authMode: 'e2ee-v2',
    password: 'secret-raw-password',
    authKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: dekVault.keyId,
    wrappedDek,
  })
  assert.equal(badPw.status, 400)

  // Rejects weak KDF params
  const badParams = await callApi('auth/register', 'POST', null, {
    username: 'Alice',
    authMode: 'e2ee-v2',
    authKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: { m: 1024, t: 1, p: 1 },
    kdfSalt,
    dekKeyId: dekVault.keyId,
    wrappedDek,
  })
  assert.equal(badParams.status, 400)

  // Rejects invalid wrappedDek magic
  const badWrap = new Uint8Array(64)
  badWrap.set([1, 2, 3, 4])
  const badWrapRes = await callApi('auth/register', 'POST', null, {
    username: 'Alice',
    authMode: 'e2ee-v2',
    authKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: dekVault.keyId,
    wrappedDek: Buffer.from(badWrap).toString('base64'),
  })
  assert.equal(badWrapRes.status, 400)

  // Valid e2ee-v2 registration
  const regRes = await callApi('auth/register', 'POST', null, {
    username: 'Alice',
    authMode: 'e2ee-v2',
    authKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: dekVault.keyId,
    wrappedDek,
    deviceName: 'Mov. Desktop',
    platform: 'desktop',
  })
  assert.equal(regRes.status, 201)
  const reg = await regRes.json()
  assert.equal(reg.authMode, 'e2ee-v2')
  assert.equal(reg.dekKeyId, dekVault.keyId)
  assert.equal(reg.wrappedDek, wrappedDek)
  assert.equal(reg.keyId, null)

  // Stored password_hash is NOT raw authKey
  const stored = db.prepare('SELECT password_hash, auth_mode FROM users WHERE username = ?').get('alice')
  assert.equal(stored.auth_mode, 'e2ee-v2')
  assert.notEqual(stored.password_hash, authKey)

  // Prelogin returns real KDF params
  const pre = await (await callApi('auth/prelogin', 'POST', null, { username: 'alice' })).json()
  assert.equal(pre.authMode, 'e2ee-v2')
  assert.equal(pre.kdfSalt, kdfSalt)
  assert.deepEqual(pre.kdfParams, VALID_KDF_PARAMS)

  // Login rejects raw password, wrong authKey, accepts matching authKey
  assert.equal((await callApi('auth/login', 'POST', null, { username: 'alice', password: 'pw' })).status, 400)
  assert.equal((await callApi('auth/login', 'POST', null, { username: 'alice', authKey: 'ff'.repeat(32) })).status, 401)
  const loginRes = await callApi('auth/login', 'POST', null, {
    username: 'Alice',
    authKey,
    deviceName: 'Mov. Android',
    platform: 'android',
  })
  assert.equal(loginRes.status, 200)
  const login = await loginRes.json()
  assert.equal(login.authMode, 'e2ee-v2')
  assert.equal(login.dekKeyId, dekVault.keyId)
  assert.equal(login.wrappedDek, wrappedDek)

  // Server refuses plaintext snapshot upload even before first sync snapshot exists
  assert.equal(
    (await callApi('sync', 'PUT', login.token, new TextEncoder().encode('{"plain":true}'), { 'If-None-Match': '*' })).status,
    409,
  )

  // Server refuses snapshot encrypted with wrong DEK
  const wrongVault = await unlock('Alice', newCode())
  const wrongBlob = await wrongVault.seal(new TextEncoder().encode('hello'))
  assert.equal((await callApi('sync', 'PUT', login.token, wrongBlob, { 'If-None-Match': '*' })).status, 409)

  // Server accepts snapshot encrypted with pinned DEK
  const goodBlob = await dekVault.seal(new TextEncoder().encode('hello'))
  assert.equal((await callApi('sync', 'PUT', login.token, goodBlob, { 'If-None-Match': '*' })).status, 201)

  // Server enforces DEK keyId on credentials vault unlock and PUT
  assert.equal((await callApi('credentials/unlock', 'POST', login.token, { keyId: wrongVault.keyId })).status, 409)
  assert.equal((await callApi('credentials/unlock', 'POST', login.token, { keyId: dekVault.keyId })).status, 200)
  const sealedCred = await dekVault.seal(new TextEncoder().encode('{"v":1}'), 'credentials')
  assert.equal(
    (await callApi('credentials/bilibili', 'PUT', login.token, { sealed: Buffer.from(sealedCred).toString('base64') })).status,
    200,
  )

  // /auth/me reports e2ee-v2 metadata without wrappedDek
  const me = await (await callApi('auth/me', 'GET', login.token)).json()
  assert.equal(me.authMode, 'e2ee-v2')
  assert.equal(me.dekKeyId, dekVault.keyId)
  assert.equal(me.wrappedDek, undefined)
})

test('legacy account keeps working and can upgrade in place to e2ee-v2 with pinned key check', async () => {
  const { callApi } = setup()

  const reg = await (await callApi('auth/register', 'POST', null, {
    username: 'bob',
    password: 'oldpassword',
    deviceName: 'Old App',
    platform: 'android',
  })).json()
  assert.equal(reg.authMode, 'legacy')

  const pre = await (await callApi('auth/prelogin', 'POST', null, { username: 'bob' })).json()
  assert.equal(pre.authMode, 'legacy')

  // Upload an existing recovery-code-encrypted snapshot first
  const existingCode = newCode()
  const existingVault = await unlock('bob', existingCode)
  const blob = await existingVault.seal(new TextEncoder().encode('data'))
  assert.equal((await callApi('sync', 'PUT', reg.token, blob, { 'If-None-Match': '*' })).status, 201)

  const newAuthKey = '12'.repeat(32)
  const kdfSalt = '34'.repeat(16)
  const wrappedDek = makeWrappedDek()

  // Wrong currentPassword rejected
  assert.equal((await callApi('auth/upgrade-e2ee', 'POST', reg.token, {
    currentPassword: 'wrong',
    authKey: newAuthKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: existingVault.keyId,
    wrappedDek,
  })).status, 401)

  // Mismatched DEK rejected
  assert.equal((await callApi('auth/upgrade-e2ee', 'POST', reg.token, {
    currentPassword: 'oldpassword',
    authKey: newAuthKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: 'ee'.repeat(32),
    wrappedDek,
  })).status, 409)

  // Matching DEK upgrades cleanly
  const up = await callApi('auth/upgrade-e2ee', 'POST', reg.token, {
    currentPassword: 'oldpassword',
    authKey: newAuthKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: existingVault.keyId,
    wrappedDek,
  })
  assert.equal(up.status, 200)

  // Double upgrade rejected
  assert.equal((await callApi('auth/upgrade-e2ee', 'POST', reg.token, {
    currentPassword: 'oldpassword',
    authKey: newAuthKey,
    kdfAlg: 'argon2id-v1',
    kdfParams: VALID_KDF_PARAMS,
    kdfSalt,
    dekKeyId: existingVault.keyId,
    wrappedDek,
  })).status, 409)

  // Prelogin and login now use e2ee-v2
  assert.equal((await (await callApi('auth/prelogin', 'POST', null, { username: 'bob' })).json()).authMode, 'e2ee-v2')
  assert.equal((await callApi('auth/login', 'POST', null, { username: 'bob', password: 'oldpassword' })).status, 400)
  const login = await (await callApi('auth/login', 'POST', null, { username: 'bob', authKey: newAuthKey })).json()
  assert.equal(login.authMode, 'e2ee-v2')
  assert.equal(login.dekKeyId, existingVault.keyId)
  assert.equal(login.wrappedDek, wrappedDek)
})
