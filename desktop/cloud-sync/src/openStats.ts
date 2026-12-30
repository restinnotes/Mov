export const OPEN_STATS_THRESHOLD = 10

const SOURCES = new Set(['bilibili', 'netease', 'youtube', 'qq', 'local', 'other'])
const ALLOWED_ENTRY_KEYS = new Set([
  'source',
  'itemId',
  'composerId',
  'workIds',
  'clusterId',
  'performerIds',
  'listenMs',
  'plays',
])
const ENTITY_ID_RE = /^(?:local|wd|oo|mb):[a-zA-Z0-9._~-]{1,96}$/
const CLUSTER_ID_RE = /^(?:ref:(?:local|mb|wd|oo):[a-zA-Z0-9._~-]{1,96}|take:[a-f0-9]{64})$/
const BILI_ITEM_ID_RE = /^BV[0-9A-Za-z]{10}(?::[0-9]{1,18})?$/
const YOUTUBE_ITEM_ID_RE = /^[A-Za-z0-9_-]{11}$/
const NETEASE_ITEM_ID_RE = /^[0-9]{1,19}$/
const QQ_ITEM_ID_RE = /^[A-Za-z0-9]{6,32}$/
const DAY_RE = /^(\d{4})-(\d{2})-(\d{2})$/
const EARLIEST_DAY = '2025-01-01'
const MAX_BODY_BYTES = 64 * 1024
const MAX_DAYS_PER_PUT = 31
const MAX_ENTRIES_PER_DAY = 100
const MAX_DAILY_LISTEN_MS = 24 * 60 * 60 * 1000
const MAX_DAILY_PLAYS = 1000
const MAX_PLAYS_PER_ENTRY = 500
const MAX_WORKS_PER_ENTRY = 8
const MAX_PERFORMERS_PER_ENTRY = 12
const MIN_ENTRY_LISTEN_MS = 1000
const MINE_LIMIT_DAYS = 90

export interface OpenStatsEntry {
  source: string
  itemId?: string
  composerId?: string
  workIds?: string[]
  clusterId?: string
  performerIds?: string[]
  listenMs: number
  plays: number
}

function isValidItemId(source: string, itemId: string): boolean {
  switch (source) {
    case 'bilibili':
      return BILI_ITEM_ID_RE.test(itemId)
    case 'youtube':
      return YOUTUBE_ITEM_ID_RE.test(itemId)
    case 'netease':
      return NETEASE_ITEM_ID_RE.test(itemId)
    case 'qq':
      return QQ_ITEM_ID_RE.test(itemId)
    default:
      return false
  }
}

interface DayPayload {
  day: string
  entries: OpenStatsEntry[]
}

const isInt = (n: unknown, min: number, max: number): n is number =>
  typeof n === 'number' && Number.isInteger(n) && n >= min && n <= max

function isValidDay(day: unknown, maxDay: string): day is string {
  if (typeof day !== 'string') return false
  const m = DAY_RE.exec(day)
  if (!m) return false
  const y = Number(m[1])
  const mo = Number(m[2])
  const d = Number(m[3])
  const dt = new Date(Date.UTC(y, mo - 1, d))
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== mo - 1 || dt.getUTCDate() !== d) {
    return false
  }
  return day >= EARLIEST_DAY && day <= maxDay
}

function validateIdList(val: unknown, maxLen: number): string[] | null {
  if (!Array.isArray(val) || val.length > maxLen) return null
  const out: string[] = []
  const seen = new Set<string>()
  for (const item of val) {
    if (typeof item !== 'string' || !ENTITY_ID_RE.test(item) || seen.has(item)) return null
    seen.add(item)
    out.push(item)
  }
  return out.sort()
}

function sanitizeEntry(raw: unknown): OpenStatsEntry | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const obj = raw as Record<string, unknown>
  for (const key of Object.keys(obj)) {
    if (!ALLOWED_ENTRY_KEYS.has(key)) return null
  }
  if (typeof obj.source !== 'string' || !SOURCES.has(obj.source)) return null
  if (!isInt(obj.listenMs, MIN_ENTRY_LISTEN_MS, MAX_DAILY_LISTEN_MS)) return null
  if (!isInt(obj.plays, 0, MAX_PLAYS_PER_ENTRY)) return null

  const entry: OpenStatsEntry = {
    source: obj.source,
    listenMs: obj.listenMs,
    plays: obj.plays,
  }
  if (obj.itemId !== undefined) {
    if (typeof obj.itemId !== 'string' || !isValidItemId(obj.source, obj.itemId)) return null
    entry.itemId = obj.itemId
  }
  if (obj.composerId !== undefined) {
    if (typeof obj.composerId !== 'string' || !ENTITY_ID_RE.test(obj.composerId)) return null
    entry.composerId = obj.composerId
  }
  if (obj.clusterId !== undefined) {
    if (typeof obj.clusterId !== 'string' || !CLUSTER_ID_RE.test(obj.clusterId)) return null
    entry.clusterId = obj.clusterId
  }
  if (obj.workIds !== undefined) {
    const workIds = validateIdList(obj.workIds, MAX_WORKS_PER_ENTRY)
    if (!workIds) return null
    if (workIds.length > 0) entry.workIds = workIds
  }
  if (obj.performerIds !== undefined) {
    const performerIds = validateIdList(obj.performerIds, MAX_PERFORMERS_PER_ENTRY)
    if (!performerIds) return null
    if (performerIds.length > 0) entry.performerIds = performerIds
  }
  return entry
}

function parseDaysPayload(raw: unknown, maxDay: string): DayPayload[] | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const obj = raw as Record<string, unknown>
  if (Object.keys(obj).some(k => k !== 'days')) return null
  if (!Array.isArray(obj.days) || obj.days.length < 1 || obj.days.length > MAX_DAYS_PER_PUT) {
    return null
  }
  const out: DayPayload[] = []
  const seenDays = new Set<string>()
  for (const rawDay of obj.days) {
    if (!rawDay || typeof rawDay !== 'object' || Array.isArray(rawDay)) return null
    const dObj = rawDay as Record<string, unknown>
    if (Object.keys(dObj).some(k => k !== 'day' && k !== 'entries')) return null
    if (!isValidDay(dObj.day, maxDay) || seenDays.has(dObj.day)) return null
    seenDays.add(dObj.day)
    if (!Array.isArray(dObj.entries) || dObj.entries.length > MAX_ENTRIES_PER_DAY) return null

    const entries: OpenStatsEntry[] = []
    let dayMs = 0
    let dayPlays = 0
    for (const rawEntry of dObj.entries) {
      const entry = sanitizeEntry(rawEntry)
      if (!entry) return null
      dayMs += entry.listenMs
      dayPlays += entry.plays
      if (dayMs > MAX_DAILY_LISTEN_MS || dayPlays > MAX_DAILY_PLAYS) return null
      entries.push(entry)
    }
    out.push({ day: dObj.day, entries })
  }
  return out
}

async function readJsonLimited(request: Request, limit: number): Promise<unknown | undefined> {
  const declared = Number(request.headers.get('content-length') || '0')
  if (Number.isFinite(declared) && declared > limit) return undefined
  const reader = request.body?.getReader()
  if (!reader) return undefined
  const bytes = new Uint8Array(limit)
  let used = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    if (used + value.byteLength > limit) {
      await reader.cancel()
      return undefined
    }
    bytes.set(value, used)
    used += value.byteLength
  }
  try {
    return JSON.parse(new TextDecoder().decode(bytes.subarray(0, used)))
  } catch {
    return undefined
  }
}

async function contributorHash(request: Request): Promise<string | null> {
  const token = /^Bearer ([a-f0-9]{64})$/i.exec(request.headers.get('Authorization') || '')?.[1]
  if (!token) return null
  const digest = await crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode(`open-stats:${token.toLowerCase()}`),
  )
  return Array.from(new Uint8Array(digest), v => v.toString(16).padStart(2, '0')).join('')
}

function isoDateUtc(ms: number): string {
  return new Date(ms).toISOString().slice(0, 10)
}

function periodWindow(periodRaw: string | null, nowMs: number): { period: string; from: string; to: string } {
  const period = periodRaw === 'week' || periodRaw === 'year' ? periodRaw : 'month'
  const spanDays = period === 'week' ? 7 : period === 'year' ? 365 : 30
  const to = isoDateUtc(nowMs)
  const from = isoDateUtc(nowMs - (spanDays - 1) * 86_400_000)
  return { period, from, to }
}

export async function handleOpenStats(
  request: Request,
  db: D1Database,
  subpath: string,
  reply: (status: number, data: Record<string, unknown>) => Response,
): Promise<Response> {
  const now = Date.now()

  if (subpath === '/summary') {
    if (request.method !== 'GET') return reply(405, { error: 'Method not allowed' })
    const url = new URL(request.url)
    const { period, from, to } = periodWindow(url.searchParams.get('period'), now)
    const totals = await db
      .prepare(
        `SELECT COUNT(DISTINCT d.contributor) AS participants,
                COALESCE(SUM(json_extract(e.value, '$.listenMs')), 0) AS totalListenMs,
                COALESCE(SUM(json_extract(e.value, '$.plays')), 0) AS totalPlays
         FROM open_stats_daily d, json_each(d.entries) e
         WHERE d.day >= ? AND d.day <= ?`,
      )
      .bind(from, to)
      .first<{ participants: number; totalListenMs: number; totalPlays: number }>()

    const participants = totals?.participants ?? 0
    if (participants < OPEN_STATS_THRESHOLD) {
      return reply(200, {
        available: false,
        threshold: OPEN_STATS_THRESHOLD,
        period,
        from,
        to,
      })
    }

    const composers = await db
      .prepare(
        `SELECT json_extract(e.value, '$.composerId') AS id,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e
         WHERE d.day >= ? AND d.day <= ?
           AND json_extract(e.value, '$.composerId') IS NOT NULL
         GROUP BY json_extract(e.value, '$.composerId')
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC, json_extract(e.value, '$.composerId')
         LIMIT 20`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ id: string; listenMs: number; plays: number; listeners: number }>()

    const works = await db
      .prepare(
        `SELECT w.value AS id,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e, json_each(e.value, '$.workIds') w
         WHERE d.day >= ? AND d.day <= ?
         GROUP BY w.value
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC, w.value
         LIMIT 20`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ id: string; listenMs: number; plays: number; listeners: number }>()

    const recordings = await db
      .prepare(
        `SELECT json_extract(e.value, '$.clusterId') AS id,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e
         WHERE d.day >= ? AND d.day <= ?
           AND json_extract(e.value, '$.clusterId') IS NOT NULL
         GROUP BY json_extract(e.value, '$.clusterId')
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC, json_extract(e.value, '$.clusterId')
         LIMIT 20`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ id: string; listenMs: number; plays: number; listeners: number }>()

    const performers = await db
      .prepare(
        `SELECT p.value AS id,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e, json_each(e.value, '$.performerIds') p
         WHERE d.day >= ? AND d.day <= ?
         GROUP BY p.value
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC, p.value
         LIMIT 20`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ id: string; listenMs: number; plays: number; listeners: number }>()

    const items = await db
      .prepare(
        `SELECT json_extract(e.value, '$.source') AS source,
                json_extract(e.value, '$.itemId') AS itemId,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e
         WHERE d.day >= ? AND d.day <= ?
           AND json_extract(e.value, '$.itemId') IS NOT NULL
         GROUP BY json_extract(e.value, '$.source'), json_extract(e.value, '$.itemId')
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC, json_extract(e.value, '$.source'), json_extract(e.value, '$.itemId')
         LIMIT 20`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ source: string; itemId: string; listenMs: number; plays: number; listeners: number }>()

    const sourcesRows = await db
      .prepare(
        `SELECT json_extract(e.value, '$.source') AS source,
                SUM(json_extract(e.value, '$.listenMs')) AS listenMs,
                SUM(json_extract(e.value, '$.plays')) AS plays,
                COUNT(DISTINCT d.contributor) AS listeners
         FROM open_stats_daily d, json_each(d.entries) e
         WHERE d.day >= ? AND d.day <= ?
         GROUP BY json_extract(e.value, '$.source')
         HAVING COUNT(DISTINCT d.contributor) >= ?
         ORDER BY listenMs DESC`,
      )
      .bind(from, to, OPEN_STATS_THRESHOLD)
      .all<{ source: string; listenMs: number; plays: number; listeners: number }>()

    const sources: Record<string, { listenMs: number; plays: number; listeners: number }> = {}
    for (const row of sourcesRows.results) {
      sources[row.source] = {
        listenMs: row.listenMs,
        plays: row.plays,
        listeners: row.listeners,
      }
    }

    return reply(200, {
      available: true,
      threshold: OPEN_STATS_THRESHOLD,
      period,
      from,
      to,
      participants,
      totalListenMs: totals?.totalListenMs ?? 0,
      totalPlays: totals?.totalPlays ?? 0,
      composers: composers.results,
      works: works.results,
      recordings: recordings.results,
      performers: performers.results,
      items: items.results,
      sources,
    })
  }

  const contributor = await contributorHash(request)
  if (!contributor) return reply(401, { error: 'Contribution credential required' })

  if (subpath === '/daily' && request.method === 'PUT') {
    const raw = await readJsonLimited(request, MAX_BODY_BYTES)
    const maxDay = isoDateUtc(now + 86_400_000)
    const days = parseDaysPayload(raw, maxDay)
    if (!days) return reply(400, { error: 'Invalid open stats payload' })

    let acceptedDays = 0
    let deletedDays = 0
    const stmts: D1PreparedStatement[] = []
    for (const item of days) {
      if (item.entries.length === 0) {
        deletedDays++
        stmts.push(
          db.prepare('DELETE FROM open_stats_daily WHERE contributor = ? AND day = ?')
            .bind(contributor, item.day),
        )
      } else {
        acceptedDays++
        stmts.push(
          db.prepare(
            `INSERT INTO open_stats_daily (contributor, day, entries, updated_at)
             VALUES (?, ?, ?, ?)
             ON CONFLICT(contributor, day) DO UPDATE
               SET entries = excluded.entries, updated_at = excluded.updated_at`,
          ).bind(contributor, item.day, JSON.stringify(item.entries), now),
        )
      }
    }
    if (stmts.length > 0) await db.batch(stmts)
    return reply(200, { ok: true, acceptedDays, deletedDays, updatedAt: now })
  }

  if (subpath === '/mine' && request.method === 'GET') {
    const rows = await db
      .prepare(
        `SELECT day, entries, updated_at
         FROM open_stats_daily
         WHERE contributor = ?
         ORDER BY day DESC`,
      )
      .bind(contributor)
      .all<{ day: string; entries: string; updated_at: number }>()

    let totalListenMs = 0
    let totalPlays = 0
    const parsedDays = rows.results.map(row => {
      const entries = JSON.parse(row.entries) as OpenStatsEntry[]
      let listenMs = 0
      let plays = 0
      for (const e of entries) {
        listenMs += e.listenMs
        plays += e.plays
      }
      totalListenMs += listenMs
      totalPlays += plays
      return {
        day: row.day,
        entryCount: entries.length,
        listenMs,
        plays,
        updatedAt: row.updated_at,
        entries,
      }
    })

    return reply(200, {
      totalDays: parsedDays.length,
      totalListenMs,
      totalPlays,
      days: parsedDays.slice(0, MINE_LIMIT_DAYS),
    })
  }

  if ((subpath === '' || subpath === '/') && request.method === 'DELETE') {
    const result = await db
      .prepare('DELETE FROM open_stats_daily WHERE contributor = ?')
      .bind(contributor)
      .run()
    return reply(200, { ok: true, deletedDays: result.meta.changes ?? 0 })
  }

  return reply(404, { error: 'Not Found' })
}
