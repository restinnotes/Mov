import { test } from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import { createHash } from 'node:crypto'
import worker from '../src/index.ts'

function setup(onPrepare = () => {}) {
  const db = new DatabaseSync(':memory:')
  for (const migration of ['0001_init', '0002_playback', '0003_privacy', '0005_account_binding', '0006_password_e2ee']) {
    db.exec(readFileSync(new URL('../migrations/' + migration + '.sql', import.meta.url), 'utf8'))
  }
  for (const name of ['one', 'two']) {
    db.prepare("INSERT INTO users (id, username, display_name, password_salt, password_hash, created_at, updated_at) VALUES (?, ?, ?, '', '', 0, 0)").run(name, name, name)
    db.prepare("INSERT INTO sessions (token_hash, user_id, device_name, created_at, last_used_at, session_id, platform, cred_trusted) VALUES (?, ?, '', 0, 0, ?, 'android', 0)")
      .run(createHash('sha256').update(name).digest('hex'), name, 'sess-' + name + '-000001')
  }
  const DB = { prepare(sql) {
    onPrepare(sql)
    const statement = db.prepare(sql)
    return { bind(...values) {
      const args = values.map(v => v instanceof ArrayBuffer ? new Uint8Array(v) : v)
      return {
        first: () => statement.get(...args),
        all: () => ({ results: statement.all(...args) }),
        run: () => ({ meta: statement.run(...args) }),
      }
    } }
  } }
  DB.batch = statements => {
    db.exec('BEGIN')
    try { const results = statements.map(s => s.run()); db.exec('COMMIT'); return results }
    catch (e) { db.exec('ROLLBACK'); throw e }
  }
  const playback = (data, token = 'one') => worker.fetch(new Request('https://example.org/v1/playback', {
    method: data ? 'PUT' : 'GET',
    headers: { Authorization: 'Bearer ' + token },
    body: data && JSON.stringify(data),
  }), { DB })
  playback.callApi = (path, method = 'GET', token = 'one', data, headers = {}) =>
    worker.fetch(new Request('https://example.org/v1/' + path, {
      method, headers: { Authorization: 'Bearer ' + token, ...headers },
      body: data instanceof Uint8Array ? data : JSON.stringify(data)
    }), { DB })
  return playback
}

const start = {
  device: 'android', deviceId: 'mobile-12345678', sessionId: 'session-12345678', startedAt: 100,
  sequence: 1, claim: true, status: 'playing', speed: 1.25, positionMs: 15000,
  song: { id: '-9123456789876543210', name: 'Part II', durationMs: 900000,
    coverUrl: 'https://i0.hdslb.com/bfs/archive/example.jpg',
    channelId: 'bilibili', audioId: 'BV123', subAudioId: '456', streamUrl: 'private' },
}

test('account and metadata isolation, preserves 64-bit IDs and Bilibili part', async () => {
  const request = setup()
  assert.equal((await request(start, 'wrong')).status, 401)
  assert.equal((await request(start)).status, 200)
  assert.equal((await (await request(undefined, 'two')).json()).playback, null)
  const { playback } = await (await request()).json()
  assert.equal(playback.song.id, start.song.id)
  assert.equal(playback.song.subAudioId, '456')
  assert.equal(playback.song.coverUrl, start.song.coverUrl)
  assert.equal(playback.song.streamUrl, undefined)
  assert.equal((await request({ ...start, positionMs: -1 })).status, 400)
  assert.equal((await request({ ...start, song: { ...start.song, mediaUri: 'file:///local' } })).status, 400)
  assert.equal((await request({ ...start, song: { ...start.song, coverUrl: 'file:///local.jpg' } })).status, 400)
  assert.equal((await request({ ...start, song: { ...start.song, coverUrl: 'data:image/png;base64,AAAA' } })).status, 400)
  assert.equal((await request({ ...start, song: { ...start.song, coverUrl: 'https://a.test/' + 'x'.repeat(1020) } })).status, 400)
})

test('seek backwards, pause, take over, reject late old writes, complete', async () => {
  const request = setup()
  const send = async (change, expected = 200) =>
    assert.equal((await request({ ...start, ...change })).status, expected)
  await send({})
  await send({ sequence: 3, claim: false, status: 'paused', positionMs: 123 })
  await send({ sequence: 2 }, 409)
  assert.equal((await (await request()).json()).playback.positionMs, 123)
  const desktop = { sessionId: 'desktop-session', device: 'desktop', startedAt: 200 }
  await send(desktop)
  await send({ sequence: 10, claim: false }, 409)
  await send({ sequence: 11, claim: true }, 409)
  await send({ ...desktop, claim: false, sequence: 2, status: 'ended' })
  assert.equal((await (await request()).json()).playback.status, 'ended')
})

test('heartbeats skip the session update until the one-hour cutoff', async t => {
  t.mock.timers.enable({ apis: ['Date'], now: 10_000_000 })
  let updates = 0
  const request = setup(sql => { if (sql.startsWith('UPDATE sessions')) updates++ })
  for (let sequence = 1; sequence <= 61; sequence++) {
    assert.equal((await request({ ...start, sequence, claim: sequence === 1 })).status, 200)
    assert.equal(updates, 1)
    t.mock.timers.tick(60_000)
  }
  assert.equal((await request()).status, 200)
  assert.equal(updates, 2)
})

import { newCode, unlock } from './vault-helper.mjs'

test('concurrent chunk writes, encryption opt-in, key pinning and playback migration', async () => {
  const play = setup()
  const req = play.callApi
  const put = (data, etag) => req('sync', 'PUT', 'one', data,
    etag ? { 'If-Match': etag } : { 'If-None-Match': '*' })
  const initial = await put({ first: true })
  const copies = [new Uint8Array(610000).fill(5), new Uint8Array(510000).fill(7)]
  const outcomes = (await Promise.all(copies.map(copy => put(copy, initial.headers.get('etag'))))).map(r => r.status)
  assert.deepEqual([...outcomes].sort(), [200, 412])
  const winner = await req('sync')
  assert.deepEqual(new Uint8Array(await winner.arrayBuffer()), copies[outcomes.indexOf(200)])
  const code = newCode()
  const vault = await unlock('ONE', code)
  const blob = await vault.seal(copies[0])
  assert.equal((await play(start)).status, 200)
  const written = await put(blob, winner.headers.get('etag'))
  assert.equal(written.status, 200)
  assert.equal((await (await play()).json()).playback, null)
  assert.equal((await put({ clear: true }, written.headers.get('etag'))).status, 409)
  assert.equal((await play(start)).status, 409)
  const sealed = Buffer.from(await vault.seal(new TextEncoder().encode(JSON.stringify(start)), 'playback')).toString('base64')
  assert.equal((await play({ ...start, sealed })).status, 200)
  assert.equal((await (await play()).json()).playback.sealed, sealed)
  const login = await (await req('auth/me')).json()
  assert.equal(login.keyId, vault.keyId)
  const remote = new Uint8Array(await (await req('sync')).arrayBuffer())
  assert.deepEqual(await (await unlock(login.account, code, login.keyId)).open(remote), copies[0])
  await assert.rejects(vault.open(remote, 'playback'))
  await assert.rejects(unlock('one', newCode(), login.keyId))
  remote[80] ^= 1
  await assert.rejects(vault.open(remote))
})

test('community reports replace, suppress small cohorts and withdraw separately from login', async () => {
  const req = setup().callApi
  const path = 'community/2025'
  const summary = { minutes: 123, days: 4, composers: [{ name: '巴赫', minutes: 45 }], sources: { local: 20 } }
  const put = (id, data) => req(path, 'PUT', String(id).padStart(64, '0'), data)
  assert.equal((await req(path, 'PUT', 'one', summary)).status, 401)
  assert.equal((await put(1, { ...summary, song: 'private' })).status, 400)
  for (let n = 0; n < 9; n++) assert.equal((await put(n, summary)).status, 200)
  await put(0, summary)
  assert.equal((await (await req(path)).json()).available, false)
  await put(9, { ...summary, sources: { other: 3 } })
  const report = await (await req(path)).json()
  assert.equal(report.minutes, 1230)
  assert.deepEqual(report.sources, {})
  assert.deepEqual(report.composers, [{ name: '巴赫', minutes: 450, listeners: 10 }])
  await req(path, 'DELETE', '0'.repeat(64))
  assert.equal((await (await req(path)).json()).available, false)
})
