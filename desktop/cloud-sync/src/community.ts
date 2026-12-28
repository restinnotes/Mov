const threshold = 10
const sources = ['netease', 'bilibili', 'youtube', 'qq', 'local', 'other']
const count = (n: unknown, min: number, max: number) =>
  typeof n === 'number' && Number.isInteger(n) && n >= min && n <= max

function validSummary(body: any) {
  if (!body || !count(body.minutes, 1, 527040) || !count(body.days, 1, 366) ||
      !Array.isArray(body.composers) || body.composers.length > 20 ||
      Object.keys(body).some(k => !['minutes', 'days', 'composers', 'sources'].includes(k))) return false
  const seen = new Set<string>()
  for (const item of body.composers) {
    if (!item || typeof item.name !== 'string' || item.name !== item.name.trim() ||
        !/^[\p{L}\p{M} .’'·・-]{1,80}$/u.test(item.name) || seen.has(item.name) ||
        !count(item.minutes, 1, body.minutes) || Object.keys(item).length !== 2) return false
    seen.add(item.name)
  }
  return body.sources === undefined || (body.sources !== null && typeof body.sources === 'object' &&
    !Array.isArray(body.sources) && Object.entries(body.sources)
      .every(([key, value]) => sources.includes(key) && count(value, 0, body.minutes)))
}

export async function community(request: Request, db: D1Database, year: number,
  reply: (status: number, data: Record<string, unknown>) => Response) {
  const invalid = () => reply(400, { error: 'Invalid annual summary' })
  if (year < 2025 || year > new Date(Date.now() + 86400000).getUTCFullYear()) return invalid()
  if (request.method === 'GET') {
    const totals = await db.prepare(`SELECT COUNT(*) AS participants,
      SUM(json_extract(summary, '$.minutes')) AS minutes FROM community WHERE year=?`)
      .bind(year).first<{ participants: number; minutes: number }>()
    if (!totals || totals.participants < threshold) return reply(200, { available: false, threshold })
    const composers = await db.prepare(`SELECT json_extract(j.value, '$.name') AS name,
      SUM(json_extract(j.value, '$.minutes')) AS minutes, COUNT(*) AS listeners
      FROM community c, json_each(c.summary, '$.composers') j WHERE c.year=?
      GROUP BY name HAVING COUNT(*) >= ? ORDER BY minutes DESC, name LIMIT 20`)
      .bind(year, threshold).all()
    const platforms = await db.prepare(`SELECT j.key AS platform, SUM(j.value) AS minutes
      FROM community c, json_each(c.summary, '$.sources') j WHERE c.year=? AND j.value > 0
      GROUP BY j.key HAVING COUNT(*) >= ?`).bind(year, threshold).all<{ platform: string; minutes: number }>()
    return reply(200, { available: true, ...totals, composers: composers.results,
      sources: Object.fromEntries(platforms.results.map(r => [r.platform, r.minutes])) })
  }
  const token = /^Bearer ([a-f0-9]{64})$/i.exec(request.headers.get('Authorization') || '')?.[1]
  if (!token) return reply(401, { error: 'Contribution credential required' })
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(year + ':' + token))
  const contributor = Array.from(new Uint8Array(digest), v => v.toString(16).padStart(2, '0')).join('')
  if (request.method === 'DELETE') {
    await db.prepare('DELETE FROM community WHERE year=? AND contributor=?').bind(year, contributor).run()
  } else if (request.method === 'PUT') {
    if (Number(request.headers.get('content-length')) > 8192) return invalid()
    const reader = request.body?.getReader()
    if (!reader) return invalid()
    const bytes = new Uint8Array(8192)
    let used = 0
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      if (used + value.length > bytes.length) { await reader.cancel(); return invalid() }
      bytes.set(value, used)
      used += value.length
    }
    let body
    try { body = JSON.parse(new TextDecoder().decode(bytes.subarray(0, used))) } catch { return invalid() }
    if (!validSummary(body)) return invalid()
    await db.prepare(`INSERT INTO community(year, contributor, summary) VALUES(?, ?, ?)
      ON CONFLICT(year, contributor) DO UPDATE SET summary=excluded.summary`)
      .bind(year, contributor, JSON.stringify(body)).run()
  } else return reply(405, { error: 'Method not allowed' })
  return reply(200, { ok: true })
}
