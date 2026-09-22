export type MarkerSource = 'USER' | 'BILIBILI_VIEW_POINT' | 'BILIBILI_COMMENT' | 'IMPORTED'

export interface PlaybackMarker {
  id: string
  trackKey: string
  positionMs: number
  label: string | null
  source: MarkerSource
  sourceRef: string | null
  createdAt: number
  updatedAt: number
}

export interface PlaybackMarkerTrack {
  trackKey: string
  bvid?: string
  cid?: number
  avid?: number
  durationMs: number
}

const BILIBILI_BVID_RE = /^BV[0-9A-Za-z]{10}$/

export function canonicalBilibiliBvid(rawBvid: string): string | null {
  const trimmed = rawBvid.trim()
  if (trimmed.length !== 12 || trimmed.slice(0, 2).toLowerCase() !== 'bv') return null
  const canonical = `BV${trimmed.slice(2)}`
  return BILIBILI_BVID_RE.test(canonical) ? canonical : null
}

export function localPlaybackMarkerTrackKey(stableMediaId: string): string {
  const normalized = stableMediaId.trim()
  if (!normalized) throw new Error('Invalid local marker track')
  return `local:${normalized}`
}

export interface ParsedTimestampMarker {
  positionMs: number
  label: string | null
}

const MAX_TIMESTAMP_SECONDS = 24 * 60 * 60
const CLOCK_TIMESTAMP_RE = /(?<![-+\d])(?:(?:\d{1,2}:)?\d{1,2}[:：]\d{2})(?!\d)/g
const QUERY_TIMESTAMP_RE = /(?:[?&]t=)(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?(?:([0-9]+))?/gi
const LEADING_LABEL_SEPARATORS_RE = /^[\s\-–—|:：]+/
const BRACKET_PREFIX_RE = /^\[[^\]]{1,32}]\s*/

export function bilibiliPlaybackMarkerTrackKey(bvid: string, cid: number): string {
  const normalizedBvid = canonicalBilibiliBvid(bvid)
  if (!normalizedBvid || !Number.isSafeInteger(cid) || cid <= 0) throw new Error('Invalid Bilibili marker track')
  return `bili:${normalizedBvid}:${String(cid)}`
}

export function bilibiliViewPointMarkerId(trackKey: string, positionMs: number): string {
  return `bili-view-point:${trackKey}:${Math.round(positionMs)}`
}

export function bilibiliCommentMarkerId(trackKey: string, sourceRef: string, positionMs: number): string {
  return `bili-comment:${trackKey}:${sourceRef.trim()}:${Math.round(positionMs)}`
}

function validPosition(positionMs: number, durationMs?: number | null): boolean {
  return Number.isInteger(positionMs)
    && positionMs >= 0
    && positionMs <= MAX_TIMESTAMP_SECONDS * 1000
    && (!durationMs || durationMs <= 0 || positionMs < durationMs)
}

function parseClockTimestamp(raw: string): number | null {
  const values = raw.replace('：', ':').split(':').map(Number)
  if (values.some(value => !Number.isInteger(value)) || values.length < 2 || values.length > 3) return null
  const seconds = values.length === 2
    ? values[0] * 60 + values[1]
    : values[0] * 3600 + values[1] * 60 + values[2]
  if (values.length === 2 && (values[0] > 59 || values[1] > 59)) return null
  if (values.length === 3 && (values[1] > 59 || values[2] > 59)) return null
  return seconds >= 0 && seconds <= MAX_TIMESTAMP_SECONDS ? seconds * 1000 : null
}

function parseQueryTimestamp(match: RegExpExecArray): number | null {
  const hours = Number(match[1] || 0)
  const minutes = Number(match[2] || 0)
  const seconds = Number(match[3] || 0)
  const plainSeconds = match[4] ? Number(match[4]) : null
  if (plainSeconds !== null && !match[1] && !match[2] && !match[3]) {
    return plainSeconds <= MAX_TIMESTAMP_SECONDS ? plainSeconds * 1000 : null
  }
  if (minutes > 59 || seconds > 59 || (hours === 0 && minutes === 0 && seconds === 0)) return null
  const total = hours * 3600 + minutes * 60 + seconds
  return total <= MAX_TIMESTAMP_SECONDS ? total * 1000 : null
}

function extractLabel(line: string, timestampEnd: number): string | null {
  let label = line.slice(timestampEnd).trim()
  label = label.replace(LEADING_LABEL_SEPARATORS_RE, '').trim()
  label = label.replace(BRACKET_PREFIX_RE, '').trim()
  return label ? label.slice(0, 256) : null
}

export function parseTimestampMarkers(text: string, durationMs?: number | null): ParsedTimestampMarker[] {
  if (!text.trim()) return []
  const byPosition = new Map<number, ParsedTimestampMarker>()
  for (const line of text.split(/\r?\n/)) {
    QUERY_TIMESTAMP_RE.lastIndex = 0
    let queryMatch: RegExpExecArray | null
    while ((queryMatch = QUERY_TIMESTAMP_RE.exec(line))) {
      const positionMs = parseQueryTimestamp(queryMatch)
      if (positionMs !== null && validPosition(positionMs, durationMs)) {
        const candidate = { positionMs, label: extractLabel(line, queryMatch.index + queryMatch[0].length) }
        const existing = byPosition.get(positionMs)
        if (!existing || (!existing.label && candidate.label)) byPosition.set(positionMs, candidate)
      }
    }

    CLOCK_TIMESTAMP_RE.lastIndex = 0
    let clockMatch: RegExpExecArray | null
    while ((clockMatch = CLOCK_TIMESTAMP_RE.exec(line))) {
      if (/[A-Za-z]/.test(line[clockMatch.index + clockMatch[0].length] || '')) continue
      const positionMs = parseClockTimestamp(clockMatch[0])
      if (positionMs !== null && validPosition(positionMs, durationMs)) {
        const candidate = { positionMs, label: extractLabel(line, clockMatch.index + clockMatch[0].length) }
        const existing = byPosition.get(positionMs)
        if (!existing || (!existing.label && candidate.label)) byPosition.set(positionMs, candidate)
      }
    }
  }
  return [...byPosition.values()].sort((a, b) => a.positionMs - b.positionMs)
}

export interface TimestampTextSegment {
  text: string
  /** 可点击 seek 的时间点（毫秒）；null 表示普通文本 */
  positionMs: number | null
}

/**
 * 把含时间戳的文本切分为可渲染片段（评论/简介正文点击 seek 用）。
 * 匹配规则与 parseTimestampMarkers 完全一致（含字母跟随、时长越界等守卫），
 * 只是额外保留原文区间；同一 position 去重逻辑在此不适用（保留每次出现）。
 */
export function splitTimestampSegments(
  text: string,
  durationMs?: number | null,
): TimestampTextSegment[] {
  if (!text) return []
  const hits: Array<{ start: number; end: number; positionMs: number }> = []
  // 按行处理以保持行内偏移计算简单
  const lines = text.split('\n')
  let base = 0
  for (const line of lines) {
    QUERY_TIMESTAMP_RE.lastIndex = 0
    let queryMatch: RegExpExecArray | null
    while ((queryMatch = QUERY_TIMESTAMP_RE.exec(line))) {
      const positionMs = parseQueryTimestamp(queryMatch)
      if (positionMs !== null && validPosition(positionMs, durationMs)) {
        hits.push({
          start: base + queryMatch.index,
          end: base + queryMatch.index + queryMatch[0].length,
          positionMs,
        })
      }
    }

    CLOCK_TIMESTAMP_RE.lastIndex = 0
    let clockMatch: RegExpExecArray | null
    while ((clockMatch = CLOCK_TIMESTAMP_RE.exec(line))) {
      if (/[A-Za-z]/.test(line[clockMatch.index + clockMatch[0].length] || '')) continue
      const positionMs = parseClockTimestamp(clockMatch[0])
      if (positionMs !== null && validPosition(positionMs, durationMs)) {
        hits.push({
          start: base + clockMatch.index,
          end: base + clockMatch.index + clockMatch[0].length,
          positionMs,
        })
      }
    }
    base += line.length + 1 // +1 for '\n'
  }
  hits.sort((a, b) => a.start - b.start || a.end - b.end)
  // 去掉重叠命中（query 与 clock 在同一区间时保留先开始者）
  const merged: typeof hits = []
  for (const hit of hits) {
    const last = merged[merged.length - 1]
    if (last && hit.start < last.end) continue
    merged.push(hit)
  }
  const segments: TimestampTextSegment[] = []
  let cursor = 0
  for (const hit of merged) {
    if (hit.start > cursor) segments.push({ text: text.slice(cursor, hit.start), positionMs: null })
    segments.push({ text: text.slice(hit.start, hit.end), positionMs: hit.positionMs })
    cursor = hit.end
  }
  if (cursor < text.length) segments.push({ text: text.slice(cursor), positionMs: null })
  if (segments.length === 0) segments.push({ text, positionMs: null })
  return segments
}

export function formatMarkerTimestamp(positionMs: number): string {  const totalSeconds = Math.max(0, Math.floor(positionMs / 1000))
  const hours = Math.floor(totalSeconds / 3600)
  const minutes = Math.floor((totalSeconds % 3600) / 60)
  const seconds = totalSeconds % 60
  return hours > 0
    ? `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`
    : `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`
}

export function normalizeMarker(marker: PlaybackMarker, durationMs = 0): PlaybackMarker | null {
  const trackKey = marker.trackKey?.trim()
  const id = marker.id?.trim()
  const positionMs = Math.round(marker.positionMs)
  if (!trackKey || !id || !validPosition(positionMs, durationMs)) return null
  const createdAt = Math.max(0, Number(marker.createdAt) || 0)
  return {
    ...marker,
    id,
    trackKey,
    positionMs,
    label: marker.label?.trim() || null,
    source: marker.source || 'USER',
    sourceRef: marker.sourceRef?.trim() || null,
    createdAt,
    updatedAt: Math.max(createdAt, Number(marker.updatedAt) || 0),
  }
}

export function sortAndDeduplicateMarkers(markers: PlaybackMarker[], durationMs = 0): PlaybackMarker[] {
  const byImportIdentity = new Map<string, PlaybackMarker>()
  for (const marker of markers) {
    const normalized = normalizeMarker(marker, durationMs)
    if (!normalized) continue
    const identity = normalized.source === 'BILIBILI_VIEW_POINT'
      ? [normalized.trackKey, normalized.source, normalized.positionMs].join('|')
      : [normalized.trackKey, normalized.source, normalized.sourceRef || '', normalized.positionMs].join('|')
    const existing = byImportIdentity.get(identity)
    if (!existing || normalized.updatedAt >= existing.updatedAt) byImportIdentity.set(identity, normalized)
  }
  return [...byImportIdentity.values()].sort((a, b) => a.positionMs - b.positionMs || a.id.localeCompare(b.id))
}

export function markerImportIdentity(marker: PlaybackMarker): string {
  return [marker.trackKey, marker.source, marker.sourceRef || '', marker.positionMs].join('|')
}
