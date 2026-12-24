// Exact TypeScript port of Android core/classical/catalog/RecognitionEngine.kt,
// BootstrapDictionary, and basicSource().

import type { TrackInfo } from '@/stores/player'
import { extractTrackBvid, extractTrackCid, extractVideoTitle } from '../playback/biliParts.ts'
import { biliDescriptionCredits, biliPartCatalogue, biliPartDescriptionHeading } from './biliCredits.ts'
import { normalizeCatalogKey } from './catalogFold.ts'
import {
  CATALOG_NUMBER_RE,
  ClassicalTitleText,
  findAllMatches,
  findFirstMatch,
  matchEntire,
  singleOrNull,
} from './classicalTitleText.ts'
import { TitleWorkResolver, isGenericForm } from './titleWorkResolver.ts'
import type {
  AliasRef,
  CatalogSpan,
  ClassicalDictionary,
  Composer,
  ContentKind,
  HistoricalRecording,
  PerformanceCluster,
  Performer,
  PlayableSource,
  PublishedSet,
  RecordingRecognition,
  Work,
  YearEvidence,
  YearKind,
} from './types.ts'

// --- Pure synchronous SHA-256 for exact parity with Android CatalogKeys.sha256 ---

const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
])

function sha256Hex(text: string): string {
  const bytes = new TextEncoder().encode(text)
  const bitLen = bytes.length * 8
  const paddedLen = Math.ceil((bytes.length + 9) / 64) * 64
  const buf = new Uint8Array(paddedLen)
  buf.set(bytes)
  buf[bytes.length] = 0x80
  const view = new DataView(buf.buffer)
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000), false)
  view.setUint32(paddedLen - 4, bitLen >>> 0, false)

  let h0 = 0x6a09e667
  let h1 = 0xbb67ae85
  let h2 = 0x3c6ef372
  let h3 = 0xa54ff53a
  let h4 = 0x510e527f
  let h5 = 0x9b05688c
  let h6 = 0x1f83d9ab
  let h7 = 0x5be0cd19
  const w = new Uint32Array(64)

  for (let offset = 0; offset < paddedLen; offset += 64) {
    for (let i = 0; i < 16; i++) w[i] = view.getUint32(offset + i * 4, false)
    for (let i = 16; i < 64; i++) {
      const s0 = ((w[i - 15] >>> 7) | (w[i - 15] << 25)) ^ ((w[i - 15] >>> 18) | (w[i - 15] << 14)) ^ (w[i - 15] >>> 3)
      const s1 = ((w[i - 2] >>> 17) | (w[i - 2] << 15)) ^ ((w[i - 2] >>> 19) | (w[i - 2] << 13)) ^ (w[i - 2] >>> 10)
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0
    }
    let a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7
    for (let i = 0; i < 64; i++) {
      const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7))
      const ch = (e & f) ^ (~e & g)
      const temp1 = (h + S1 + ch + SHA256_K[i] + w[i]) >>> 0
      const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10))
      const maj = (a & b) ^ (a & c) ^ (b & c)
      const temp2 = (S0 + maj) >>> 0
      h = g; g = f; f = e; e = (d + temp1) >>> 0
      d = c; c = b; b = a; a = (temp1 + temp2) >>> 0
    }
    h0 = (h0 + a) >>> 0; h1 = (h1 + b) >>> 0; h2 = (h2 + c) >>> 0; h3 = (h3 + d) >>> 0
    h4 = (h4 + e) >>> 0; h5 = (h5 + f) >>> 0; h6 = (h6 + g) >>> 0; h7 = (h7 + h) >>> 0
  }
  return [h0, h1, h2, h3, h4, h5, h6, h7].map(v => v.toString(16).padStart(8, '0')).join('')
}

// --- Bootstrap JSON Dictionary (exact match with Android Bootstrap + fast prefix pruning) ---

export interface RawBootstrapJson {
  alias?: Record<string, Array<{ id: string; kind: string }>>
  composer?: Record<string, { id: string; name: string; period?: string }>
  performer?: Record<string, { id: string; name: string; roles?: string[]; birth?: number; death?: number; credit_only?: boolean }>
  work?: Record<string, { id: string; name: string; composer_id: string; genre?: string; period?: string; solo_role?: string; catalog?: string }>
  recording?: Record<
    string,
    Array<{
      id: string
      work_id: string
      performer_ids?: string[]
      year?: number
      orchestra_id?: string
      source_ids?: string[]
      reference_codes?: string[]
      date_begin?: string
      date_end?: string
    }>
  >
  published_set?: Record<string, Array<{ work_id: string; count: number }>>
}

export class BootstrapDictionary implements ClassicalDictionary {
  readonly aliasMap = new Map<string, AliasRef[]>()
  readonly prefixes = new Set<string>()
  readonly composerMap = new Map<string, Composer>()
  readonly performerMap = new Map<string, Performer>()
  readonly workMap = new Map<string, Work>()
  readonly recordingMap = new Map<string, HistoricalRecording[]>()
  readonly publishedSetMap = new Map<string, PublishedSet[]>()

  constructor(raw: RawBootstrapJson) {
    if (raw.alias) {
      for (const [k, refs] of Object.entries(raw.alias)) {
        if (!Array.isArray(refs) || refs.length === 0) continue
        this.aliasMap.set(k, refs)
        for (let len = 1; len <= k.length; len++) {
          this.prefixes.add(k.slice(0, len))
        }
      }
    }
    if (raw.composer) {
      for (const [id, c] of Object.entries(raw.composer)) {
        if (!c?.id || !c?.name) continue
        this.composerMap.set(id, { id: c.id, name: c.name, period: c.period ?? null })
      }
    }
    if (raw.performer) {
      for (const [id, p] of Object.entries(raw.performer)) {
        if (!p?.id || !p?.name) continue
        this.performerMap.set(id, {
          id: p.id,
          name: p.name,
          roles: new Set((p.roles || []).map(r => r.toLowerCase())),
          birth: typeof p.birth === 'number' && p.birth >= 1 && p.birth <= 2999 ? p.birth : null,
          death: typeof p.death === 'number' && p.death >= 1 && p.death <= 2999 ? p.death : null,
          creditOnly: Boolean(p.credit_only),
        })
      }
    }
    if (raw.work) {
      for (const [id, w] of Object.entries(raw.work)) {
        if (!w?.id || !w?.name || !w?.composer_id) continue
        this.workMap.set(id, {
          id: w.id,
          name: w.name,
          composerId: w.composer_id,
          genre: w.genre ?? null,
          period: w.period ?? null,
          soloRole: w.solo_role ?? null,
          catalogue: w.catalog ?? null,
        })
      }
    }
    if (raw.recording) {
      for (const [workId, list] of Object.entries(raw.recording)) {
        if (!Array.isArray(list)) continue
        const recs: HistoricalRecording[] = []
        for (const r of list) {
          if (!r?.id || !r?.work_id) continue
          recs.push({
            id: r.id,
            workId: r.work_id,
            performerIds: new Set(r.performer_ids || []),
            year: typeof r.year === 'number' && r.year >= 1 && r.year <= 2999 ? r.year : null,
            orchestraId: r.orchestra_id ?? null,
            sourceIds: new Set(r.source_ids || []),
            referenceCodes: new Set(r.reference_codes || []),
            begin: r.date_begin ?? null,
            end: r.date_end ?? null,
          })
        }
        if (recs.length > 0) this.recordingMap.set(workId, recs)
      }
    }
    if (raw.published_set) {
      for (const [k, list] of Object.entries(raw.published_set)) {
        if (!Array.isArray(list)) continue
        const sets: PublishedSet[] = []
        for (const item of list) {
          const w = this.workMap.get(item.work_id)
          if (w && typeof item.count === 'number') sets.push({ work: w, count: item.count })
        }
        if (sets.length > 0) this.publishedSetMap.set(k, sets)
      }
    }
  }

  hasPrefix(prefix: string): boolean {
    return this.prefixes.has(prefix)
  }

  publishedSets(genre: string, catalogue: string): PublishedSet[] {
    return this.publishedSetMap.get(`${genre}|${catalogue}`) ?? []
  }

  possible(key: string): boolean {
    return this.aliasMap.has(key)
  }

  alias(key: string): AliasRef[] {
    return this.aliasMap.get(key) ?? []
  }

  composer(id: string): Composer | null {
    return this.composerMap.get(id) ?? null
  }

  performer(id: string): Performer | null {
    return this.performerMap.get(id) ?? null
  }

  work(id: string): Work | null {
    return this.workMap.get(id) ?? null
  }

  recordings(workId: string): HistoricalRecording[] {
    return this.recordingMap.get(workId) ?? []
  }
}

// --- Full Offline Catalog Dictionary (100% parity with Android catalog.db) ---

export interface RawFullCatalogJson {
  v: number
  /** [id, name, birth, death, period] */
  c: Array<[string, string, number | null, number | null, string | null]>
  /** [id, name, roles, birth, death, creditOnly] */
  p: Array<[string, string, string[], number | null, number | null, number]>
  /** [id, name, composerId, catalog, genre, soloRole] */
  w: Array<[string, string, string, string | null, string | null, string | null]>
  /** [genre, cat, workId, count] */
  ps: Array<[string, string, string, number]>
  /** [workId, id, year, begin, end, performerIds, sourceIds, refCodes] */
  r: Array<[string, string, number | null, string | null, string | null, string[], string[], string[]]>
  /** key -> flat [kindCode, entityIdx, ...] where 0=composer, 1=performer, 2=work */
  a: Record<string, number[]>
}

export class FullCatalogDictionary implements ClassicalDictionary {
  private readonly raw: RawFullCatalogJson
  private readonly composerIdxById = new Map<string, number>()
  private readonly performerIdxById = new Map<string, number>()
  private readonly workIdxById = new Map<string, number>()
  private readonly composerCache = new Map<string, Composer>()
  private readonly performerCache = new Map<string, Performer>()
  private readonly workCache = new Map<string, Work>()
  private readonly recordingMap = new Map<string, HistoricalRecording[]>()
  private readonly publishedSetMap = new Map<string, PublishedSet[]>()

  constructor(raw: RawFullCatalogJson) {
    this.raw = raw
    for (let i = 0; i < raw.c.length; i++) this.composerIdxById.set(raw.c[i][0], i)
    for (let i = 0; i < raw.p.length; i++) this.performerIdxById.set(raw.p[i][0], i)
    for (let i = 0; i < raw.w.length; i++) this.workIdxById.set(raw.w[i][0], i)

    for (const [workId, id, year, begin, end, performerIds, sourceIds, refCodes] of raw.r || []) {
      const rec: HistoricalRecording = {
        id,
        workId,
        performerIds: new Set(performerIds || []),
        year: typeof year === 'number' && year >= 1 && year <= 2999 ? year : null,
        orchestraId: null,
        sourceIds: new Set(sourceIds || []),
        referenceCodes: new Set(refCodes || []),
        begin: begin ?? null,
        end: end ?? null,
      }
      let list = this.recordingMap.get(workId)
      if (!list) {
        list = []
        this.recordingMap.set(workId, list)
      }
      list.push(rec)
    }

    for (const [genre, cat, workId, count] of raw.ps || []) {
      const work = this.work(workId)
      if (!work) continue
      const key = `${genre}|${cat}`
      let list = this.publishedSetMap.get(key)
      if (!list) {
        list = []
        this.publishedSetMap.set(key, list)
      }
      list.push({ work, count })
    }
  }

  possible(key: string): boolean {
    return Object.prototype.hasOwnProperty.call(this.raw.a, key)
  }

  alias(key: string): AliasRef[] {
    const flat = Object.prototype.hasOwnProperty.call(this.raw.a, key) ? this.raw.a[key] : undefined
    if (!flat || flat.length === 0) return []
    const out: AliasRef[] = []
    for (let i = 0; i + 1 < flat.length; i += 2) {
      const kindCode = flat[i]
      const idx = flat[i + 1]
      if (kindCode === 0) {
        const row = this.raw.c[idx]
        if (row) out.push({ kind: 'composer', id: row[0] })
      } else if (kindCode === 1) {
        const row = this.raw.p[idx]
        if (row) out.push({ kind: 'performer', id: row[0] })
      } else if (kindCode === 2) {
        const row = this.raw.w[idx]
        if (row) out.push({ kind: 'work', id: row[0] })
      }
    }
    return out
  }

  composer(id: string): Composer | null {
    const cached = this.composerCache.get(id)
    if (cached) return cached
    const idx = this.composerIdxById.get(id)
    if (idx === undefined) return null
    const row = this.raw.c[idx]
    const obj: Composer = { id: row[0], name: row[1], period: row[4] ?? null }
    this.composerCache.set(id, obj)
    return obj
  }

  performer(id: string): Performer | null {
    const cached = this.performerCache.get(id)
    if (cached) return cached
    const idx = this.performerIdxById.get(id)
    if (idx === undefined) return null
    const row = this.raw.p[idx]
    const obj: Performer = {
      id: row[0],
      name: row[1],
      roles: new Set((row[2] || []).map(r => r.toLowerCase())),
      birth: typeof row[3] === 'number' && row[3] >= 1 && row[3] <= 2999 ? row[3] : null,
      death: typeof row[4] === 'number' && row[4] >= 1 && row[4] <= 2999 ? row[4] : null,
      creditOnly: Boolean(row[5]),
    }
    this.performerCache.set(id, obj)
    return obj
  }

  work(id: string): Work | null {
    const cached = this.workCache.get(id)
    if (cached) return cached
    const idx = this.workIdxById.get(id)
    if (idx === undefined) return null
    const row = this.raw.w[idx]
    const obj: Work = {
      id: row[0],
      name: row[1],
      composerId: row[2],
      catalogue: row[3] ?? null,
      genre: row[4] ?? null,
      period: null,
      soloRole: row[5] ?? null,
    }
    this.workCache.set(id, obj)
    return obj
  }

  publishedSets(genre: string, catalogue: string): PublishedSet[] {
    return this.publishedSetMap.get(`${genre}|${catalogue}`) ?? []
  }

  recordings(workId: string): HistoricalRecording[] {
    return this.recordingMap.get(workId) ?? []
  }
}

// --- RecognitionEngine (exact port of RecognitionEngine.kt) ---

const GENERIC_ORCHESTRA_ALIASES = new Set(['爱乐乐团', '爱乐管弦乐团', '交响乐团', '管弦乐团'])
const SINGLE_LATIN_WORD_RE = /^\p{Lu}[\p{L}\p{M}'’\-]{2,}$/u
const ADJACENT_FOLLOWING_WORD_RE = /^[ \t]+(\p{Lu}[\p{L}\p{M}'’\-]{2,})(?!\s*\.)/u
const ADJACENT_PRECEDING_WORD_RE = /(?<![\p{L}\d.])(\p{Lu}[\p{L}\p{M}'’\-]{2,})[ \t]+$/u
const NON_NAME_ADJACENT_WORDS = new Set([
  'plays', 'play', 'playing', 'conducts', 'conducted', 'conducting', 'conductor',
  'live', 'in', 'at', 'on', 'with', 'and', 'the', 'from', 'for', 'by', 'of',
  'piano', 'pianist', 'violin', 'violinist', 'cello', 'cellist', 'viola', 'organ',
  'harpsichord', 'soprano', 'alto', 'contralto', 'tenor', 'baritone', 'bass',
  'orchestra', 'orchester', 'orchestre', 'philharmonic', 'philharmoniker', 'symphony',
  'symphonie', 'quartet', 'quartett', 'trio', 'quintet', 'ensemble', 'choir', 'chorus',
  'sonata', 'sonatas', 'sonate', 'concerto', 'concertos', 'concert', 'preludes', 'prelude',
  'mass', 'requiem', 'variations', 'ballade', 'ballades', 'nocturne', 'nocturnes',
  'fantasia', 'fantasias', 'fantasy', 'intermezzo', 'rhapsody', 'capriccio', 'scherzo',
  'suite', 'suites', 'partita', 'partitas', 'etude', 'etudes', 'études', 'waltz',
  'impromptu', 'impromptus', 'lieder', 'songs', 'works', 'complete', 'recordings',
  'recording', 'recital', 'archive', 'archival', 'edition', 'vol', 'cd', 'disc', 'part',
  'remastered', 'reissue', 'mono', 'stereo', 'broadcast', 'studio', 'sessions',
  'festival', 'hall', 'radio', 'records', 'historic', 'historical', 'early', 'late',
  'book', 'op', 'opus', 'bwv', 'kv', 'woo', 'wab', 'hob', 'no', 'nr',
])
const EXPLICIT_COMPOSER_RE = /(?:作曲(?:者)?|composed by|composer)\s*(?::|：)?\s*$/iu
const THEME_REFERENCE_PREFIX_RE =
  /(?:(?:variations?\s+)?on\s+a\s+theme\s+(?:of|by)|theme\s+(?:of|by)|hommage\s+[àa]|homage\s+to|in\s+memoriam|über\s+ein\s+thema\s+von)\s+$/iu
const COMPOSER_SEPARATOR_RE = /^\s*[:：｜|‐–—-]\s*/u
const GENERIC_GENRES = new Set([
  '钢琴协奏曲', '钢琴奏鸣曲', '交响曲', '奏鸣曲', '协奏曲',
  'symphony', 'concerto', 'sonata', 'pianoconcerto', 'pianosonata',
])
const PIECES_RE = /\p{Script=Han}|(?:(?!\p{Script=Han})[\p{L}\p{M}])+(?=(?:1[89]|20)\d{2}(?!\d))|(?:(?!\p{Script=Han})[\p{L}\p{M}\p{N}])+/gu
const NAME_GAP_RE = /^[\s_.·•’‘'‐–—-]*$/u
const NON_CLASSICAL_RE = /装机|裝機|读书会|讀書會|政剧|政劇|v圈|虚拟主播|虛擬主播|游戏实况|遊戲實況|开箱|開箱/iu
const PERFORMANCE_ROLE_RE = /^(?:指[挥揮]|[弹彈]奏|演[奏唱]|plays?\b|conducts?\b)/iu
const PERFORMANCE_CUE_RE =
  /演奏|演出|指挥|指揮|[录錄]音|作品|[选選]集|全集|現場|现场|音乐会|音樂會|独[奏唱]|獨[奏唱]|[钢鋼]琴|[协協]奏|交[响響]|[乐樂]章|奏[鸣鳴]|主[题題][变變]奏|安魂曲|受[难難]曲|[组組]曲|夜曲|[叙敘]事曲|[间間]奏曲|弥撒|彌撒|弥散|赋格|賦格|幻想曲|前奏曲|帕[蒂提]塔|歌[剧劇]|[声聲][乐樂]|[艺藝][术術]歌曲|歌曲|套曲|小提琴|大提琴|管弦|[爱愛][乐樂]|重奏|[练練][习習]曲|[圆圓]舞曲|即[兴興]曲|狂想曲|[诙詼][谐諧]曲|恰空|序曲|康塔塔|平均律|清唱[剧劇]|之歌|首歌|[钢鋼][协協]|小[协協]|大[协協]|[钢鋼]奏|\b(?:symphon\w*|sym\.?|concert\w*|sonat\w*|quartet|quintet|trio|piano|clavier|harpsichord|violin|cello|orchestr\w*|philharmonic|recital|conduct\w*|plays?|sings?|live|record\w*|variations|chaconne|fugue|fantasi[ae]|prelud\w*|partita|suite|mass|requiem|passion|lieder?|ges[äa]ng\w*|cantata|overture|waltz|mazurka|polonaise|impromptu|rhapsody|scherzo|intermezzo|opera|arr\.)\b/iu
const COLLECTION_RE = /全集|合集|[曲選选]集|合[辑輯]|[选選]集|全[录錄]音|演奏集|\b(?:collection|edition|complete|recordings|plays?)\b/iu
const MOVEMENT_RE =
  /\s*(?:(?:(?:CD|Disc|Track|Part|分?P)\s*)?\d{1,4}[.、]?|[IVX]+[.、]?|(?:(?:P\d+\s*)?(?:[IVX]+|\d+)?[\s.:\-：]*(?:第.{1,4}[乐樂]章|allegro|largo|adagio|andante|scherzo|presto|finale).*))\s*/iu
const WORK_CUE_RE = /奏[鸣鳴]|交[响響]|[协協]奏|四重奏|序曲|[变變]奏|\b(?:symphony|concerto|sonata|quartet|overture|variations)\b/iu
const ENSEMBLE_CUE_RE = /指[挥揮]|[乐樂][团團]|改[编編]|合奏|orchestr|conduct|arrang|transcri/iu
const CONCERTO_RE = /协奏|協奏|concerto/iu
const ORCHESTRAL_RE = /协奏|協奏|交响|交響|\b(?:concerto|symphony)\b/iu
const ORCHESTRA_CREDIT_RE =
  /(?:[\p{Script=Han}]{2,}(?:爱乐|愛樂|交响|交響)[乐樂][团團])|(?:(?:Berlin|Vienna|London|New York|Philharmonia|Concertgebouw)[\w ]* (?:Philharmonic|Symphony|Orchestra))/iu
const WELL_KNOWN_ARRANGERS = new Set([
  '李斯特', 'liszt', 'franzliszt', '霍洛维茨', 'horowitz', 'vladimirhorowitz',
  'busoni', 'ferrucciobusoni', '布索尼', 'barshai', '巴尔沙伊', '巴爾沙伊', 'rudolfbarshai',
])
const BETWEEN_ARRANGER_RE = /^\s*[-–—/]\s*$/u
const ARRANGEMENT_RE = /改[编編]|編曲|编曲|\b(?:arr\.|arrang\w*|transcri\w*)/iu
const ARRANGER_PREFIX_RE =
  /(?:改[编編]|[编編]曲|(?:arr(?:\.|anged)|transcr(?:\.|ibed))(?:\s+for\s+[\p{L}\s]{1,24})?(?:\s+by)?)\s*(?::|：)?\s*$/iu
const ARRANGER_SUFFIX_RE = /^\s*(?:改[编編]|[编編]曲)/u
const CREDIT_ID_RE =
  /(?:matrix|take\s*id|recording\s*id|录音编号|錄音編號|矩阵号|矩陣號)\s*(?::|：|#)?\s*([A-Z0-9]+(?:[-./]|:)[A-Z0-9.-]+)/giu
const FOUR_DIGIT_RE = /(?<!\d)(1[5-9]\d{2}|20\d{2})(?!\d)/gu
const DATED_RECORDING_RE =
  /(?:\brec(?:orded|ordings?)?(?:\s|\.|:)*|\bR\.|\blive(?:\s+in\s+\w+)?(?:\s|\.|:|\[|\()*|录音[于]?(?::|：)?|錄音[於]?(?::|：)?|现场(?:录音)?(?::|：)?|現場(?:錄音)?(?::|：)?)(?:\d{1,2}[-./]){0,2}\s*$/iu
const DATED_RECORDING_AFTER_RE =
  /^(?:\.\d{1,2}\.\d{1,2}(?!\d)|\s*[\]）)]?\s*[\[(（]?\s*(?:live\b|现场|現場|实况|實況|录音|錄音))/iu
const DATED_COMPOSITION_RE = /(?:创作|創作|作曲于|composed|written)\s*(?::|：)?\s*$/iu
const DATED_ISSUE_RE = /(?:再版|重制|重製|remaster(?:ed)?|reissue(?:d)?|published)\s*(?::|：)?\s*$/iu
const DATED_ISSUE_AFTER_RE = /^\s*(?:再版|重制|重製|remaster(?:ed)?|reissue(?:d)?)/iu

const ENSEMBLE_ROLES = new Set(['orchestra', 'ensemble', 'institution'])
const LETTER_RE = /\p{L}/u

function countLetters(s: string): number {
  let n = 0
  for (const ch of s) if (LETTER_RE.test(ch)) n++
  return n
}

function countHan(s: string): number {
  let n = 0
  for (const ch of s) {
    const c = ch.charCodeAt(0)
    if (c >= 0x4e00 && c <= 0x9fff) n++
  }
  return n
}

function hasWorkMarker(s: string): boolean {
  return WORK_CUE_RE.test(s) || findFirstMatch(CATALOG_NUMBER_RE, s) !== null
}

function escapeRegExp(s: string): string {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function isSingleLatinWordInUnmatchedPersonName(
  text: string,
  start: number,
  end: number,
  spoken: string,
  fieldSpans: CatalogSpan[],
): boolean {
  if (!SINGLE_LATIN_WORD_RE.test(spoken)) return false
  const after = text.slice(end)
  const nextWord = findFirstMatch(ADJACENT_FOLLOWING_WORD_RE, after)
  if (nextWord) {
    const word = nextWord.groups[0] || ''
    const wordStart = end + nextWord.start + nextWord.value.indexOf(word)
    const wordEnd = wordStart + word.length
    const alreadyMatched = fieldSpans.some(s => s.start < wordEnd && s.end > wordStart)
    if (!alreadyMatched && !NON_NAME_ADJACENT_WORDS.has(word.toLowerCase())) return true
  }
  const before = text.slice(0, start)
  const prevWord = findFirstMatch(ADJACENT_PRECEDING_WORD_RE, before)
  if (prevWord) {
    const word = prevWord.groups[0] || ''
    const wordStart = prevWord.start
    const wordEnd = wordStart + word.length
    const alreadyMatched = fieldSpans.some(s => s.start < wordEnd && s.end > wordStart)
    if (!alreadyMatched && !NON_NAME_ADJACENT_WORDS.has(word.toLowerCase())) return true
  }
  return false
}

export function extractYears(raw: string, latestDeath: number | null): YearEvidence[] {
  const compositionSpans: Array<{ start: number; end: number }> = []
  let offset = 0
  for (const line of raw.split('\n')) {
    for (const sp of ClassicalTitleText.compositionYearSpans(line)) {
      compositionSpans.push({ start: sp.start + offset, end: sp.end + offset })
    }
    offset += line.length + 1
  }
  const seen = new Set<string>()
  const out: YearEvidence[] = []
  for (const m of findAllMatches(FOUR_DIGIT_RE, raw)) {
    const y = Number(m.value)
    const before = raw.slice(Math.max(0, m.start - 38), m.start)
    const after = raw.slice(m.end, m.end + 24)
    let kind: YearKind
    if (DATED_COMPOSITION_RE.test(before) || compositionSpans.some(sp => m.start >= sp.start && m.start < sp.end)) {
      kind = 'COMPOSITION'
    } else if (DATED_ISSUE_RE.test(before) || DATED_ISSUE_AFTER_RE.test(after) || (latestDeath !== null && y > latestDeath)) {
      kind = 'REISSUE'
    } else if (DATED_RECORDING_RE.test(before) || (y >= 1890 && y <= 2099 && DATED_RECORDING_AFTER_RE.test(after))) {
      kind = latestDeath !== null && y > latestDeath ? 'REISSUE' : 'RECORDING'
    } else {
      kind = 'UNRESOLVED'
    }
    const k = `${y}:${kind}`
    if (!seen.has(k)) {
      seen.add(k)
      out.push({ year: y, kind })
    }
  }
  return out
}

const POSSESSIVE_BIOGRAPHICAL_AFTER_RE =
  /^(?:['’]s\s+(?:concertmaster|konzertmeister|violinist|pianist|cellist|violist|organist|soprano|alto|tenor|baritone|bass|singer|conductor|pupil|student|disciple|friend|assistant|successor|mentor|teacher|biographer|patron|wife|widow|husband|daughter|son|brother|sister|family|circle|era|world|vienna|protege|protégé|collaborator|colleague|interpreter|specialist|champion)\b|的(?:首席|小提琴手|钢琴家|大提琴家|指挥|弟子|学生|學生|挚友|摯友|好友|时代|時代|传人|傳人|妻子|遗孀|遺孀|女儿|女兒|儿子|兒子))/iu

function emptyRecognition(kind: ContentKind, source: PlayableSource, extra?: Partial<RecordingRecognition>): RecordingRecognition {
  return {
    kind,
    source,
    composer: null,
    works: [],
    performers: [],
    performanceCluster: null,
    unknownOrchestra: false,
    candidates: [],
    arrangers: [],
    years: [],
    catalogueIssues: new Set(),
    programComposers: [],
    ...extra,
  }
}

export class RecognitionEngine {
  private readonly records: ClassicalDictionary
  private readonly prefixCheck: ((prefix: string) => boolean) | null

  constructor(records: ClassicalDictionary) {
    this.records = records
    this.prefixCheck = records instanceof BootstrapDictionary ? p => records.hasPrefix(p) : null
  }

  private matches(raw: string, fieldIndex: number): CatalogSpan[] {
    if (!raw) return []
    const workExclusions = ClassicalTitleText.workExclusions(raw)
    const units: Array<{ start: number; end: number; key: string }> = []
    for (const m of findAllMatches(PIECES_RE, raw)) {
      const key = normalizeCatalogKey(m.value)
      if (key) {
        units.push({ start: m.start, end: m.end, key })
        if (units.length >= 320) break
      }
    }
    const hits: CatalogSpan[] = []
    for (let i = 0; i < units.length; i++) {
      let joined = ''
      for (let j = i; j < Math.min(i + 48, units.length); j++) {
        if (j > i && !NAME_GAP_RE.test(raw.slice(units[j - 1].end, units[j].start))) break
        joined += units[j].key
        if (joined.length > 128) break
        if (this.prefixCheck && !this.prefixCheck(joined)) break
        if (joined.length < 2) continue
        if (this.records.possible(joined)) {
          const start = units[i].start
          const end = units[j].end
          const candidates = this.records.alias(joined).filter(ref => {
            if (ref.kind !== 'work') return true
            return !workExclusions.some(ex => start <= ex.end - 1 && end > ex.start)
          })
          if (candidates.length > 0) {
            hits.push({ start, end, key: joined, refs: candidates, field: fieldIndex })
          }
        }
      }
    }
    hits.sort((a, b) => (b.end - b.start) - (a.end - a.start) || a.start - b.start)
    const accepted: CatalogSpan[] = []
    const masked = new Uint8Array(raw.length)
    for (const hit of hits) {
      let overlaps = false
      for (let p = hit.start; p < hit.end; p++) {
        if (masked[p]) {
          overlaps = true
          break
        }
      }
      if (overlaps) continue
      for (let p = hit.start; p < hit.end; p++) masked[p] = 1
      accepted.push(hit)
    }
    accepted.sort((a, b) => a.start - b.start)
    return accepted
  }

  recognize(source: PlayableSource): RecordingRecognition {
    const printedPart = source.partTitle.slice(0, 512)
    const scopedPart = [source.partCatalogue, printedPart].filter(s => s.trim().length > 0).join(' ')
    const descHeading = biliPartDescriptionHeading(source.description, source.partIndex)
    const part = [...new Set([scopedPart, descHeading].filter(s => s.trim().length > 0))].join('\n')
    const rawParent = source.parentTitle.slice(0, 2048)
    const parent = rawParent === printedPart ? '' : rawParent
    const headings = [printedPart.trim() ? printedPart : null, parent.trim() ? parent : null]
      .filter((s): s is string => s !== null)
      .join('\n')
    const desc = biliDescriptionCredits(source.description, source.partIndex)

    if (ClassicalTitleText.isLecture(headings, part)) return emptyRecognition('LECTURE', source)
    if (NON_CLASSICAL_RE.test(headings)) return emptyRecognition('NON_CLASSICAL', source)

    const fields = [part, parent, desc, source.artistCredit.slice(0, 384)]
    const byField = fields.map((text, idx) => this.matches(text, idx))

    const partHasUniqueWork = byField[0].some(hit => {
      if (GENERIC_GENRES.has(hit.key) || isGenericForm(hit.key)) return false
      const cids = new Set(
        hit.refs
          .filter(r => r.kind === 'work')
          .map(r => this.records.work(r.id)?.composerId)
          .filter((x): x is string => Boolean(x)),
      )
      return cids.size === 1
    })
    const partHasComposer = byField[0].some(hit => hit.refs.some(r => r.kind === 'composer'))
    const partHasWork =
      !matchEntire(MOVEMENT_RE, part.trim()) &&
      ClassicalTitleText.movementOrdinal(part) === null &&
      ((findFirstMatch(CATALOG_NUMBER_RE, part) !== null && (partHasComposer || partHasUniqueWork)) ||
        (WORK_CUE_RE.test(part) && (partHasComposer || partHasUniqueWork)) ||
        byField[0].some(hit => {
          if (GENERIC_GENRES.has(hit.key) || isGenericForm(hit.key)) return false
          if (!hit.refs.some(r => r.kind === 'work')) return false
          const cids = new Set(
            hit.refs
              .filter(r => r.kind === 'work')
              .map(r => this.records.work(r.id)?.composerId)
              .filter((x): x is string => Boolean(x)),
          )
          if (!partHasComposer && cids.size !== 1) return false
          const slice = part.slice(hit.start, hit.end).trim()
          return countLetters(slice) >= 10 || countHan(slice) >= 4
        }))

    const sharedParent =
      !partHasWork ||
      COLLECTION_RE.test(parent) ||
      (!partHasComposer && findFirstMatch(CATALOG_NUMBER_RE, part) !== null)
    const parentPeople = byField[1].filter(m => m.refs.some(r => r.kind === 'performer'))
    const parentPeopleSet = new Set(parentPeople)

    const distinctParentCastGroups: Set<string>[] = []
    for (const m of parentPeople) {
      const ids = new Set(m.refs.filter(r => r.kind === 'performer').map(r => r.id))
      if (ids.size === 0) continue
      const overlaps = distinctParentCastGroups.some(existing => {
        for (const id of existing) if (ids.has(id)) return true
        return false
      })
      if (!overlaps) distinctParentCastGroups.push(ids)
    }

    const hasSoloRole = (p: Performer) => {
      for (const r of p.roles) if (ENSEMBLE_ROLES.has(r)) return false
      return true
    }
    const parentSoloistGroups = distinctParentCastGroups.filter(ids =>
      [...ids].map(id => this.records.performer(id)).some(p => p !== null && hasSoloRole(p)),
    )
    const soloistByRole = new Map<string, Set<string>[]>()
    for (const ids of parentSoloistGroups) {
      const roles = new Set<string>()
      for (const id of ids) {
        const p = this.records.performer(id)
        if (p && hasSoloRole(p)) for (const role of p.roles) roles.add(role)
      }
      for (const role of roles) {
        const arr = soloistByRole.get(role) || []
        arr.push(ids)
        soloistByRole.set(role, arr)
      }
    }
    const hasCompetingParentSoloists = [...soloistByRole.values()].some(groups => groups.length > 1)
    const anthology =
      part.trim().length > 0 &&
      (hasCompetingParentSoloists ||
        (COLLECTION_RE.test(parent) && distinctParentCastGroups.length > 1 && parentSoloistGroups.length > 1))

    const partHasSoloist = byField[0].some(m => {
      const before = part.slice(0, m.start)
      let prev: CatalogSpan | null = null
      for (const h of byField[0]) if (h.end <= m.start) prev = h
      const isPartArranger =
        (prev !== null &&
          prev.refs.some(r => r.kind === 'composer') &&
          BETWEEN_ARRANGER_RE.test(part.slice(prev.end, m.start)) &&
          (WELL_KNOWN_ARRANGERS.has(m.key) || ARRANGEMENT_RE.test(part))) ||
        ARRANGER_PREFIX_RE.test(before.slice(-28)) ||
        ARRANGER_SUFFIX_RE.test(part.slice(m.end, m.end + 12))
      return (
        !isPartArranger &&
        m.refs.some(r => {
          if (r.kind !== 'performer') return false
          const p = this.records.performer(r.id)
          return p !== null && hasSoloRole(p)
        }) &&
        m.refs.every(r => r.kind !== 'composer')
      )
    })

    const parentComposerIds = new Set<string>()
    for (const m of byField[1]) {
      if (m.refs.some(r => r.kind === 'performer')) continue
      for (const r of m.refs) if (r.kind === 'composer') parentComposerIds.add(r.id)
    }
    const parentHasManyComposers = parentComposerIds.size > 1
    const canInheritPartComposer = !parentHasManyComposers || part.trim().length === 0

    const all: CatalogSpan[] = [
      ...byField[0],
      ...byField[1].filter(hit => {
        const isParentPerformer = parentPeopleSet.has(hit)
        const inheritPerformerOnly =
          !sharedParent &&
          isParentPerformer &&
          !anthology &&
          (!partHasSoloist ||
            hit.refs.some(r => {
              if (r.kind !== 'performer') return false
              const p = this.records.performer(r.id)
              if (!p) return false
              for (const role of p.roles) if (ENSEMBLE_ROLES.has(role)) return true
              return false
            }))
        return (
          (sharedParent &&
            !(anthology && isParentPerformer) &&
            (canInheritPartComposer || hit.refs.every(r => r.kind !== 'composer'))) ||
          inheritPerformerOnly
        )
      }),
      ...byField[2],
      ...byField[3],
    ]

    const evidenceText = fields.join('\n')
    const titleEvidence = sharedParent || part.trim().length === 0 ? headings : part
    const basicCue = PERFORMANCE_CUE_RE.test(evidenceText) || findFirstMatch(CATALOG_NUMBER_RE, evidenceText) !== null
    const candidates = new Set<string>()
    const arrange = new Set<string>()
    const arrangeHits = new Set<CatalogSpan>()

    for (const hit of all) {
      const fieldText = fields[hit.field]
      const before = fieldText.slice(0, hit.start)
      let prev: CatalogSpan | null = null
      for (const h of all) if (h.field === hit.field && h.end <= hit.start) prev = h
      const paired =
        prev !== null &&
        prev.refs.some(r => r.kind === 'composer') &&
        BETWEEN_ARRANGER_RE.test(fieldText.slice(prev.end, hit.start)) &&
        (WELL_KNOWN_ARRANGERS.has(hit.key) || ARRANGEMENT_RE.test(fieldText))
      if (
        paired ||
        ARRANGER_PREFIX_RE.test(before.slice(-28)) ||
        ARRANGER_SUFFIX_RE.test(fieldText.slice(hit.end, hit.end + 12))
      ) {
        arrangeHits.add(hit)
        for (const r of hit.refs) {
          if (r.kind === 'performer' || r.kind === 'composer') arrange.add(r.id)
        }
      }
    }

    const exactCast = all.filter(m => {
      if (m.field >= 2) return false
      const t = fields[m.field].trim()
      if (normalizeCatalogKey(t) !== m.key) return false
      const pIds = new Set(m.refs.filter(r => r.kind === 'performer').map(r => r.id))
      if (pIds.size !== 1) return false
      return (/\s/.test(t) && countLetters(t) >= 8) || (/[·•]/.test(t) && countLetters(t) >= 4)
    })
    const hasNamedWork = all.some(m => m.field < 2 && !GENERIC_GENRES.has(m.key) && m.refs.some(r => r.kind === 'work'))
    const pureComposers = new Set(
      all.filter(
        h => h.field < 2 && !arrangeHits.has(h) && h.refs.some(r => r.kind === 'composer') && h.refs.every(r => r.kind !== 'performer'),
      ),
    )
    const hasComposerAndPerformer =
      pureComposers.size > 0 &&
      all.some(
        h => h.field < 2 && !arrangeHits.has(h) && !pureComposers.has(h) && h.refs.some(r => r.kind === 'performer'),
      )
    const eligible =
      basicCue ||
      exactCast.length > 0 ||
      hasNamedWork ||
      hasComposerAndPerformer ||
      (arrangeHits.size > 0 &&
        all.some(
          hit =>
            !arrangeHits.has(hit) &&
            hit.refs.some(r => r.kind === 'performer') &&
            hit.refs.every(r => r.kind !== 'composer'),
        ))

    const validComposer = (m: CatalogSpan): boolean => {
      if (arrangeHits.has(m) || m.field === 3) return false
      if (m.field === 1 && !sharedParent) return false
      if (
        m.field === 1 &&
        byField[0].some(h => h.refs.some(r => r.kind === 'composer') && h.refs.every(r => r.kind !== 'performer'))
      ) {
        return false
      }
      if (m.key === '祈马罗萨' && !hasWorkMarker(fields[m.field])) {
        candidates.add(fields[m.field].slice(m.start, m.end))
        return false
      }
      if (THEME_REFERENCE_PREFIX_RE.test(fields[m.field].slice(0, m.start))) return false
      if (POSSESSIVE_BIOGRAPHICAL_AFTER_RE.test(fields[m.field].slice(m.end))) return false
      return true
    }

    const composerHits = all.filter(validComposer).filter(m => m.refs.some(r => r.kind === 'composer'))
    const onlyComposer = composerHits.filter(m => m.refs.every(r => r.kind !== 'performer'))
    const explicitDual = composerHits
      .filter(m => m.refs.some(r => r.kind === 'performer'))
      .filter(m => {
        const text = fields[m.field]
        const rawTail = text.slice(m.end)
        const hasComposerSep = COMPOSER_SEPARATOR_RE.test(rawTail)
        const tail = rawTail.replace(/^[ :：·｜|\-–—]+/, '')
        const cat = findFirstMatch(CATALOG_NUMBER_RE, tail)
        const catAtStart = cat && cat.start === 0 ? cat : null
        const mCompIds = new Set(m.refs.filter(r => r.kind === 'composer').map(r => r.id))
        const sameFieldWork = byField[m.field].some(
          h =>
            h.start >= m.end &&
            !/[，,;；\n]/.test(text.slice(m.end, h.start)) &&
            h.refs.some(a => {
              if (a.kind !== 'work') return false
              const w = this.records.work(a.id)
              return w !== null && mCompIds.has(w.composerId)
            }),
        )
        const leadingSeparatedWork =
          onlyComposer.length === 0 &&
          hasComposerSep &&
          text.slice(0, m.start).trim().length === 0 &&
          !PERFORMANCE_ROLE_RE.test(tail.slice(0, 20)) &&
          (hasWorkMarker(tail) || sameFieldWork)
        return (
          tail.startsWith('作曲') ||
          leadingSeparatedWork ||
          (onlyComposer.length === 0 && !PERFORMANCE_ROLE_RE.test(tail.slice(0, 20)) && sameFieldWork) ||
          EXPLICIT_COMPOSER_RE.test(text.slice(Math.max(0, m.start - 24), m.start)) ||
          (catAtStart !== null &&
            [...mCompIds].some(cid => {
              const key = normalizeCatalogKey(
                `${cid}|${(catAtStart.groups[0] || '').replace('作品', 'Op')}${catAtStart.groups[1] || ''}`,
              )
              return this.records.possible(key) && this.records.alias(key).some(r => r.kind === 'work')
            }))
        )
      })

    const chosenIds = (hit: CatalogSpan) => hit.refs.filter(r => r.kind === 'composer').map(r => r.id)
    const selected = [...new Set([...onlyComposer, ...explicitDual])].filter(h => {
      const unique = new Set(chosenIds(h)).size === 1
      if (!unique) candidates.add(fields[h.field].slice(h.start, h.end))
      return unique
    })
    const selectedSet = new Set(selected)

    const resolved = new TitleWorkResolver(this.records).resolve(
      fields,
      all,
      selected,
      sharedParent && !partHasWork,
      candidates,
    )
    const works = new Map<string, Work>()
    for (const w of resolved) works.set(w.id, w)
    const compIds = [...new Set([...selected.flatMap(chosenIds), ...resolved.map(w => w.composerId)])]
    const compIdSet = new Set(compIds)
    const confirmedComposers = compIds
      .map(id => this.records.composer(id))
      .filter((c): c is Composer => c !== null)
    const composer = singleOrNull(confirmedComposers)

    const performers = new Map<string, Performer>()
    const preliminaryYears = extractYears(evidenceText, null)
    const recYear = singleOrNull(
      [...new Set(preliminaryYears.filter(y => y.kind === 'RECORDING').map(y => y.year))],
    )

    for (const m of all) {
      if (arrangeHits.has(m) || selectedSet.has(m)) continue
      const fieldText = fields[m.field]
      const spoken = fieldText.slice(m.start, m.end)
      if (GENERIC_ORCHESTRA_ALIASES.has(m.key)) {
        candidates.add(spoken)
        continue
      }
      if (isSingleLatinWordInUnmatchedPersonName(fieldText, m.start, m.end, spoken, byField[m.field])) {
        candidates.add(spoken)
        continue
      }
      const possibles = m.refs
        .filter(r => r.kind === 'performer' && !compIdSet.has(r.id) && !arrange.has(r.id))
        .map(r => this.records.performer(r.id))
        .filter((p): p is Performer => p !== null && !p.roles.has('institution'))
      if (possibles.some(p => p.creditOnly)) {
        candidates.add(spoken)
        continue
      }
      if (possibles.length === 0) continue
      const castCue = eligible || m.field === 3 || COLLECTION_RE.test(titleEvidence)
      if (!castCue) {
        candidates.add(spoken)
        continue
      }
      if (
        m.key === '奥特' &&
        !(
          CONCERTO_RE.test(evidenceText) &&
          (all.some(other => other.key === '萨洛宁' || other.key === 'salonen' || other.key === 'esapekkasalonen') ||
            /钢琴家|pianist/iu.test(evidenceText))
        )
      ) {
        candidates.add(spoken)
        continue
      }
      const singleWork = singleOrNull([...works.values()])
      const solo = singleWork?.soloRole ?? null
      const beforeChar = fieldText.slice(0, m.start).trimEnd().slice(-1)
      const afterChar = fieldText.slice(m.end).trimStart()[0]
      const parenthesized =
        (beforeChar === '(' || beforeChar === '（') && (afterChar === ')' || afterChar === '）')

      let surviving: Performer[]
      if (possibles.length === 1) {
        surviving = possibles
      } else if (solo !== null && parenthesized && !ENSEMBLE_CUE_RE.test(evidenceText)) {
        surviving = possibles.filter(p => p.roles.has(solo) || (solo === 'pianist' && p.roles.has('harpsichordist')))
      } else if (recYear !== null) {
        surviving = possibles.filter(
          p =>
            (p.birth == null || p.birth <= recYear) &&
            (p.death == null || (p.death >= 1898 && p.death >= recYear)),
        )
      } else {
        surviving = []
      }
      const singlePerf = singleOrNull(surviving)
      if (singlePerf) performers.set(singlePerf.id, singlePerf)
      else candidates.add(spoken)
    }

    const deaths = [...performers.values()].map(p => p.death).filter((d): d is number => d != null)
    const latestDeath = deaths.length > 0 ? Math.max(...deaths) : null
    const evidenceYears = extractYears(evidenceText, latestDeath)
    const kind: ContentKind =
      (confirmedComposers.length > 0 || works.size > 0 || performers.size > 0) && eligible
        ? 'PERFORMANCE'
        : 'UNKNOWN'

    if (kind !== 'PERFORMANCE') {
      return emptyRecognition(kind, source, {
        candidates: [...candidates],
        years: evidenceYears,
      })
    }

    const recorded = singleOrNull(
      [...new Set(evidenceYears.filter(y => y.kind === 'RECORDING').map(y => y.year))],
    )
    const singleWork = singleOrNull([...works.values()])
    const cluster =
      singleWork && confirmedComposers.length === 1 && !singleWork.id.startsWith('title:')
        ? this.identifyPerformance(source, singleWork, new Set(performers.keys()), recorded, evidenceText)
        : null
    const unknownOrchestra =
      (ORCHESTRAL_RE.test(titleEvidence) ||
        [...works.values()].some(w => w.genre === 'concerto' || w.genre === 'symphony')) &&
      [...performers.values()].every(p => !p.roles.has('orchestra') && !p.roles.has('ensemble')) &&
      !ORCHESTRA_CREDIT_RE.test(evidenceText)

    const arrangers: Performer[] = []
    for (const id of arrange) {
      const p = this.records.performer(id)
      if (p) {
        arrangers.push(p)
      } else {
        const c = this.records.composer(id)
        if (c) arrangers.push({ id: c.id, name: c.name, roles: new Set(['arranger']) })
      }
    }

    const labeledWorks = [...works.values()].map(w =>
      w.period == null ? { ...w, period: this.records.composer(w.composerId)?.period ?? null } : w,
    )

    return {
      kind,
      source,
      composer,
      works: labeledWorks,
      performers: [...performers.values()],
      performanceCluster: cluster,
      unknownOrchestra,
      candidates: [...candidates],
      arrangers,
      years: evidenceYears,
      catalogueIssues: new Set(),
      programComposers: confirmedComposers.length > 1 ? confirmedComposers : [],
    }
  }

  private identifyPerformance(
    source: PlayableSource,
    work: Work,
    cast: Set<string>,
    year: number | null,
    text: string,
  ): PerformanceCluster | null {
    const refs = this.records.recordings(work.id)
    const verified = refs.filter(ref => {
      if (ref.workId !== work.id || (ref.year !== null && year !== null && ref.year !== year)) return false
      if (
        ref.sourceIds.has(source.id) ||
        ref.sourceIds.has(source.groupId) ||
        (ref.id.startsWith('mb:') &&
          text.toLowerCase().includes(`musicbrainz.org/recording/${ref.id.slice(3).toLowerCase()}`))
      ) {
        return true
      }
      if (cast.size === 0) return false
      for (const id of cast) if (!ref.performerIds.has(id)) return false
      const catalogue = [...ref.referenceCodes].some(code =>
        new RegExp(`(?<![A-Za-z0-9])${escapeRegExp(code)}(?![A-Za-z0-9])`, 'i').test(text),
      )
      let overlap = 0
      for (const id of cast) if (ref.performerIds.has(id)) overlap++
      const datedCast =
        ref.begin !== null &&
        ref.begin === ref.end &&
        ref.begin.length === 10 &&
        text.includes(ref.begin) &&
        year === ref.year &&
        overlap >= 2
      return catalogue || datedCast
    })
    const singleVerified = singleOrNull(verified)
    if (singleVerified) return { id: `ref:${singleVerified.id}` }

    const labels = [...new Set(findAllMatches(CREDIT_ID_RE, text).map(m => (m.groups[0] || '').toLowerCase()))]
    if (cast.size === 0 || labels.length !== 1) return null
    const tag = labels[0]
    const digest = sha256Hex(`${work.id}|${[...cast].sort().join('|')}|${tag}|${year ?? ''}`)
    return { id: `take:${digest}` }
  }
}

// --- PlayableSource builder from desktop TrackInfo (exact parity with Android basicSource + Runtime.source) ---

export interface ObservedBiliEvidence {
  bvid: string
  aid?: number
  title?: string
  uploader?: string
  description?: string
  pages?: Array<{ page: number; cid: number; part: string; duration?: number }>
}

const LEGACY_SPLIT_BILI_PART_ARTIST_RE =
  /^(?:\d{1,3}\.\s+\S|(?:no|nr)\.?\s*\d{1,3}(?:\s*[,.:–—-]|\s+\S)|[IVX]{1,5}\.\s+\S|第[一二三四五六七八九十\d]+[乐樂]章)/iu

export function isBilibiliTrackLike(track: Pick<TrackInfo, 'id' | 'source' | 'album'>): boolean {
  return (
    track.source === 'bilibili' ||
    track.id.toLowerCase().startsWith('bilibili:') ||
    (track.album || '').toLowerCase().startsWith('bilibili|') ||
    (track.album || '').toLowerCase() === 'bilibili'
  )
}

export function basicSourceFromTrack(
  track: TrackInfo,
  description = '',
  observed?: ObservedBiliEvidence | null,
): PlayableSource {
  const isBili = isBilibiliTrackLike(track)
  const baseRecordingTitle = (track.title || '').trim()

  if (isBili) {
    const rawArtist = (track.artist || '').trim()
    const explicitCid = extractTrackCid(track)
    const hasExplicitCid = explicitCid !== null
    const recordingTitle =
      hasExplicitCid &&
      rawArtist.length > 0 &&
      !baseRecordingTitle.toLowerCase().includes(rawArtist.toLowerCase()) &&
      LEGACY_SPLIT_BILI_PART_ARTIST_RE.test(rawArtist)
        ? `${baseRecordingTitle} - ${rawArtist}`
        : baseRecordingTitle

    const bvid = observed?.bvid || extractTrackBvid(track)
    const avid = observed?.aid || Number(track.syncPayload?.avid ?? track.syncPayload?.aid ?? 0)
    const groupId = `bilibili:${bvid || (avid > 0 ? String(avid) : track.id.replace(/^bilibili:/i, ''))}`
    const fallbackCid = observed?.pages?.[0]?.cid ?? null
    const cid = explicitCid ?? fallbackCid
    const id = cid ? `${groupId}:${cid}` : groupId

    const pagesByPage = new Map<number, string>()
    let matchedPage: { page: number; cid: number; part: string } | undefined
    if (observed?.pages) {
      for (const p of observed.pages) {
        if (p.page > 0) pagesByPage.set(p.page, p.part)
        if (cid && p.cid === cid) matchedPage = p
      }
    }
    const explicitPageNum = Number(track.syncPayload?.page ?? track.syncPayload?.partNumber ?? 0)
    const partIndex =
      matchedPage?.page && matchedPage.page > 0
        ? matchedPage.page
        : Number.isSafeInteger(explicitPageNum) && explicitPageNum > 0
          ? explicitPageNum
          : null

    const parentFromTrack = extractVideoTitle(track)
    const parentTitle = (observed?.title?.trim() || (parentFromTrack !== baseRecordingTitle ? parentFromTrack : '')).slice(0, 1024)
    const partTitle = (matchedPage?.part?.trim() || recordingTitle).slice(0, 512)
    const partCatalogue =
      partIndex !== null && pagesByPage.size > 0
        ? biliPartCatalogue(partTitle, partIndex, () => pagesByPage)
        : ''

    return {
      id,
      groupId,
      parentTitle,
      partTitle,
      uploader: observed?.uploader?.trim() || (!hasExplicitCid ? rawArtist : ''),
      description: description || observed?.description || '',
      artistCredit: '',
      partIndex,
      partCatalogue,
    }
  }

  const provider =
    track.source ||
    (track.id.includes(':') ? track.id.split(':')[0] : track.audioUrl?.startsWith('file:') ? 'local' : 'audio')
  const rawId = track.id.includes(':') ? track.id.slice(track.id.indexOf(':') + 1) : track.id
  const groupId = `${provider}:${rawId}`
  // Video channel names (YouTube) are not performer credits; local audio tags and NetEase artists are.
  const artistCredit =
    provider === 'local' || provider === 'netease' ? (track.artist || '').trim() : ''

  return {
    id: groupId,
    groupId,
    parentTitle: provider === 'local' ? (track.album || '').slice(0, 512) : '',
    partTitle: baseRecordingTitle,
    uploader: '',
    description,
    artistCredit,
    partIndex: null,
    partCatalogue: '',
  }
}
