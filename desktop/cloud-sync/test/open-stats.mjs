import { test } from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import worker from '../src/index.ts'

function setup() {
  const db = new DatabaseSync(':memory:')
  for (const migration of ['0001_init', '0002_playback', '0003_privacy', '0004_open_stats']) {
    db.exec(readFileSync(new URL('../migrations/' + migration + '.sql', import.meta.url), 'utf8'))
  }
  const DB = {
    prepare(sql) {
      const statement = db.prepare(sql)
      return {
        bind(...values) {
          const args = values.map(v => (v instanceof ArrayBuffer ? new Uint8Array(v) : v))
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
  return (path, method = 'GET', token, body) => {
    const headers = {}
    if (token) headers.Authorization = 'Bearer ' + token
    if (body !== undefined) headers['Content-Type'] = 'application/json'
    return worker.fetch(
      new Request('https://example.org' + path, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      }),
      { DB },
    )
  }
}

const tokenFor = n => String(n).padStart(64, 'a')
const today = () => new Date().toISOString().slice(0, 10)

test('open stats validates canonical IDs, rejects private fields and bounds daily totals', async () => {
  const req = setup()
  const day = today()
  const validEntry = {
    source: 'bilibili',
    itemId: 'BV1xx411c7mD:30758733016',
    composerId: 'wd:Q255',
    workIds: ['oo:work-03f56b84116d7c127fb63640bf8c0376~2'],
    clusterId: 'ref:mb:08277ab8-b69c-4ba6-b021-461b14be059f',
    performerIds: ['local:abbado'],
    listenMs: 120_000,
    plays: 1,
  }

  assert.equal((await req('/v1/open-stats/daily', 'PUT', 'short', { days: [{ day, entries: [validEntry] }] })).status, 401)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ ...validEntry, title: 'private' }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ ...validEntry, composerId: '贝多芬' }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ ...validEntry, clusterId: 'source:BV123' }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'local', itemId: 'BV1xx411c7mD', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'other', itemId: 'abc123456', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'bilibili', itemId: 'av12345', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'youtube', itemId: 'short', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'netease', itemId: 'not-num', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ source: 'qq', itemId: 'bad-mid!', listenMs: 60_000, plays: 1 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ ...validEntry, listenMs: 86_400_001 }] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day: '2026-02-30', entries: [validEntry] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day: '2024-12-31', entries: [validEntry] }] })).status, 400)
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(1), { days: [{ day, entries: [{ ...validEntry, listenMs: 500 }] }] })).status, 400)

  const ok = await req('/v1/open-stats/daily', 'PUT', tokenFor(1), {
    days: [{ day, entries: [validEntry] }],
  })
  assert.equal(ok.status, 200)
  const okJson = await ok.json()
  assert.equal(okJson.acceptedDays, 1)
  assert.equal(okJson.deletedDays, 0)

  const takeCluster = {
    source: 'netease',
    itemId: '186016',
    composerId: 'local:bach',
    workIds: ['local:bach-bwv1001'],
    clusterId: 'take:' + '0'.repeat(64),
    listenMs: 60_000,
    plays: 1,
  }
  const okTake = await req('/v1/open-stats/daily', 'PUT', tokenFor(2), {
    days: [{ day, entries: [takeCluster] }],
  })
  assert.equal(okTake.status, 200)

  const ytOk = await req('/v1/open-stats/daily', 'PUT', tokenFor(3), {
    days: [{ day, entries: [{ source: 'youtube', itemId: 'dQw4w9WgXcQ', listenMs: 60_000, plays: 1 }] }],
  })
  assert.equal(ytOk.status, 200)

  const qqOk = await req('/v1/open-stats/daily', 'PUT', tokenFor(4), {
    days: [{ day, entries: [{ source: 'qq', itemId: '0039MnYb0qxYhV', listenMs: 60_000, plays: 1 }] }],
  })
  assert.equal(qqOk.status, 200)
})

test('open stats replaces daily rows idempotently, inspects mine, suppresses small cohorts, and withdraws all', async () => {
  const req = setup()
  const day = today()
  const baseEntry = {
    source: 'bilibili',
    itemId: 'BV1xx411c7mD',
    composerId: 'local:bach',
    workIds: ['local:bach-bwv988'],
    clusterId: 'ref:local:gould-1981',
    performerIds: ['local:gould'],
    listenMs: 180_000,
    plays: 1,
  }

  for (let i = 0; i < 9; i++) {
    assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(i), { days: [{ day, entries: [baseEntry] }] })).status, 200)
  }
  // Idempotent overwrite by contributor 0 doesn't inflate participant count
  assert.equal((await req('/v1/open-stats/daily', 'PUT', tokenFor(0), { days: [{ day, entries: [{ ...baseEntry, listenMs: 240_000, plays: 2 }] }] })).status, 200)

  const below = await (await req('/v1/open-stats/summary?period=month')).json()
  assert.equal(below.available, false)
  assert.equal(below.threshold, 10)

  // 10th distinct contributor unlocks summary, with rare source/work still suppressed
  await req('/v1/open-stats/daily', 'PUT', tokenFor(9), {
    days: [
      {
        day,
        entries: [
          { ...baseEntry, source: 'qq', itemId: '0039MnYb0qxYhV', workIds: ['local:bach-bwv988', 'local:rare-work'] },
        ],
      },
    ],
  })

  const summary = await (await req('/v1/open-stats/summary?period=month')).json()
  assert.equal(summary.available, true)
  assert.equal(summary.participants, 10)
  assert.equal(summary.totalListenMs, 180_000 * 9 + 240_000)
  assert.equal(summary.totalPlays, 11)
  assert.deepEqual(summary.composers, [{ id: 'local:bach', listenMs: 1_860_000, plays: 11, listeners: 10 }])
  assert.deepEqual(summary.works, [{ id: 'local:bach-bwv988', listenMs: 1_860_000, plays: 11, listeners: 10 }])
  assert.deepEqual(summary.recordings, [{ id: 'ref:local:gould-1981', listenMs: 1_860_000, plays: 11, listeners: 10 }])
  assert.deepEqual(summary.performers, [{ id: 'local:gould', listenMs: 1_860_000, plays: 11, listeners: 10 }])
  // Only 9 contributors played BV1xx411c7mD and 1 played QQ 0039MnYb0qxYhV, so both items are suppressed (< 10)
  assert.deepEqual(summary.items, [])
  // Only 9 contributors used bilibili and 1 used qq, so both sources are suppressed (< 10)
  assert.deepEqual(summary.sources, {})

  // Once a 10th distinct contributor plays the same bilibili item, it appears in summary.items
  await req('/v1/open-stats/daily', 'PUT', tokenFor(10), {
    days: [{ day, entries: [baseEntry] }],
  })
  const summaryWithItem = await (await req('/v1/open-stats/summary?period=month')).json()
  assert.deepEqual(summaryWithItem.items, [
    { source: 'bilibili', itemId: 'BV1xx411c7mD', listenMs: 1_860_000, plays: 11, listeners: 10 },
  ])
  // Remove contributor 10 so later assertions stay consistent
  await req('/v1/open-stats', 'DELETE', tokenFor(10))

  // Inspect "mine" for contributor 0
  const mine = await (await req('/v1/open-stats/mine', 'GET', tokenFor(0))).json()
  assert.equal(mine.totalDays, 1)
  assert.equal(mine.totalListenMs, 240_000)
  assert.equal(mine.totalPlays, 2)
  assert.equal(mine.days[0].day, day)
  assert.equal(mine.days[0].entryCount, 1)

  // Empty entries array deletes that specific day
  const clearedDay = await (await req('/v1/open-stats/daily', 'PUT', tokenFor(0), { days: [{ day, entries: [] }] })).json()
  assert.equal(clearedDay.deletedDays, 1)
  const afterClear = await (await req('/v1/open-stats/mine', 'GET', tokenFor(0))).json()
  assert.equal(afterClear.totalDays, 0)

  // Re-add then withdraw all
  await req('/v1/open-stats/daily', 'PUT', tokenFor(0), { days: [{ day, entries: [baseEntry] }] })
  const del = await (await req('/v1/open-stats', 'DELETE', tokenFor(0))).json()
  assert.equal(del.ok, true)
  assert.equal(del.deletedDays, 1)
  const afterDel = await (await req('/v1/open-stats/summary?period=month')).json()
  assert.equal(afterDel.available, false)
})

test('CORS allows DELETE on open stats endpoints', async () => {
  const req = setup()
  const res = await req('/v1/open-stats', 'OPTIONS')
  assert.equal(res.status, 200)
  assert.match(res.headers.get('Access-Control-Allow-Methods') || '', /DELETE/)
})
