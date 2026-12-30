// Only build links to the canonical public video page. A queue slot is never a source page.
import { extractBiliSourceIdentity, type SourceTrackLike } from './identity.ts'
import { tr } from '../../i18n/translate.ts'

export function positiveInteger(input: unknown): number | null {
  if (typeof input !== 'number' && !(typeof input === 'string' && /^\d+$/.test(input))) return null
  const n = Number(input)
  return Number.isSafeInteger(n) && n > 0 ? n : null
}

export function storedPart(track?: SourceTrackLike | null): number | null {
  const p = track?.syncPayload
  return positiveInteger(p?.page) ?? positiveInteger(p?.partNumber)
}

type VideoInfo = { bvid: string; avid: number }
type VideoPage = { cid: number; page: number }
export interface VideoTarget { video: string; page: number }

export async function resolveVideoTarget(track: SourceTrackLike, info: (bvid: string | null, aid: number | null) => Promise<VideoInfo>, pages: (bvid: string) => Promise<VideoPage[]>): Promise<VideoTarget> {
  const id = extractBiliSourceIdentity(track)
  if (!id) throw new Error(tr('original_video.no_bili', 'This track has no Bilibili original video'))
  let { bvid, avid } = id
  let page = storedPart(track)
  if (!page && id.cid && !bvid && avid) bvid = (await info(null, avid)).bvid
  if (!page && id.cid && bvid) page = positiveInteger((await pages(bvid)).find(p => Number(p.cid) === id.cid)?.page)
  if (id.cid && !page) throw new Error(tr('original_video.part_unresolved', 'Could not resolve the original part; please retry'))
  const video = avid && positiveInteger(avid) ? 'av' + avid : bvid
  if (!video || !/^(av[1-9]\d*|BV[A-Za-z0-9]{10})$/.test(video)) throw new Error(tr('original_video.invalid_id', 'Invalid original video ID'))
  return { video, page: page ?? 1 } // a submission without a selected part opens at its beginning
}

export function sameVideoPart(a?: SourceTrackLike | null, b?: SourceTrackLike | null): boolean {
  if (!a || !b) return false
  if (a === b) return true
  const x = extractBiliSourceIdentity(a), y = extractBiliSourceIdentity(b)
  if (!x || !y || !(x.bvid && x.bvid === y.bvid || x.avid && x.avid === y.avid)) return false
  if (x.cid && y.cid) return x.cid === y.cid
  const px = storedPart(a), py = storedPart(b)
  return px !== null && px === py || !x.cid && !y.cid && !px && !py
}

export async function handoffVideo(track: SourceTrackLike, deps: {
  resolve: (t: SourceTrackLike) => Promise<VideoTarget>
  current: () => { track: SourceTrackLike | null; positionMs: number; playing: boolean }
  open: (url: string) => Promise<void>; pause: () => Promise<void>
}): Promise<string> {
  const target = await deps.resolve(track)
  const active = deps.current()
  const same = sameVideoPart(track, active.track)
  const seconds = same && Number.isFinite(active.positionMs) ? Math.max(0, Math.floor(active.positionMs / 1000)) : 0
  const url = new URL('https://www.bilibili.com/video/' + target.video + '/')
  url.searchParams.set('p', String(target.page))
  url.searchParams.set('t', String(seconds))
  await deps.open(url.href)
  const after = deps.current()
  if (same && active.playing && after.playing && sameVideoPart(track, after.track)) await deps.pause()
  return url.href
}
