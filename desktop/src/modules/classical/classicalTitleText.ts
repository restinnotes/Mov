// Exact TypeScript port of ClassicalTitleText & catalogue child helpers from
// Android ClassicalDisplayNormalizer.kt and TitleWorkResolver.kt.

import { foldUtf16String, normalizeCatalogKey } from './catalogFold.ts'

export interface RegexSpanMatch {
  value: string
  start: number
  /** Exclusive end index (equals Kotlin match.range.last + 1). */
  end: number
  groups: (string | undefined)[]
}

export function findAllMatches(re: RegExp, text: string, fromIndex = 0): RegexSpanMatch[] {
  const flags = re.flags.includes('g') ? re.flags : `${re.flags}g`
  const copy = new RegExp(re.source, flags)
  copy.lastIndex = fromIndex
  const out: RegexSpanMatch[] = []
  let m: RegExpExecArray | null
  while ((m = copy.exec(text)) !== null) {
    out.push({
      value: m[0],
      start: m.index,
      end: m.index + m[0].length,
      groups: m.slice(1),
    })
    if (m[0].length === 0) copy.lastIndex += 1
  }
  return out
}

export function findFirstMatch(re: RegExp, text: string, fromIndex = 0): RegexSpanMatch | null {
  const flags = re.flags.includes('g') ? re.flags : `${re.flags}g`
  const copy = new RegExp(re.source, flags)
  copy.lastIndex = fromIndex
  const m = copy.exec(text)
  if (!m) return null
  return {
    value: m[0],
    start: m.index,
    end: m.index + m[0].length,
    groups: m.slice(1),
  }
}

export function matchEntire(re: RegExp, text: string): RegexSpanMatch | null {
  const flags = re.flags.replace(/g/g, '')
  const anchored = new RegExp(`^(?:${re.source})$`, flags)
  const m = anchored.exec(text)
  if (!m) return null
  return {
    value: m[0],
    start: 0,
    end: text.length,
    groups: m.slice(1),
  }
}

export function singleOrNull<T>(items: T[]): T | null {
  return items.length === 1 ? items[0] : null
}

// --- Shared catalogue number / child parsing (from TitleWorkResolver.companion) ---

export const CATALOG_NUMBER_RE =
  /(?<![a-z])(op(?:us)?|kv?|bwv|hob(?:[.\s]*[ivxlcdm]+(?=\s*(?:\.|:|：)))?|woo|wab|hwv|rv|d|作品)\s*(?:\.|:|：)?\s*(\d{1,4}[a-z]?)(?![a-z0-9])/giu

export interface CatalogueChild {
  number: string
  length: number
}

const EXPLICIT_CHILD_RE = /^\s*[,，]?\s*(?:(?:no|nr|number)\.?\s*|\/\s*)(\d{1,3})(?![\d./])/iu
const COMMA_CHILD_RE = /^\s*[,，]\s*(\d{1,3})(?![\d./]|\s*[,，、&])/u
const DASH_CHILD_RE = /^\s*[-–]\s*(\d{1,3})(?![\d./]|\s*[-–,，/])/u
const NAMED_CHILD_LEAD_RE = /^[\p{L}\p{M}]+(?:[\s,'’\-]+[\p{L}\p{M}]+){2,12}$/u
const GENERIC_CHILD_TITLE_RE =
  /\b(?:works?|sonatas?|sonate|concerto\w*|intermezz\w*|nocturne\w*|waltz\w*|quartets?|trios?|symphon\w*|suites?|variations?|ballades?)\b/iu

export interface OrdinalMatch {
  start: number
  end: number
  name: string
  genre: string
  number: number
}

const FORMS: Record<string, [string, string]> = {
  'piano sonatas': ['Piano Sonata', 'sonata'],
  'piano sonata': ['Piano Sonata', 'sonata'],
  '钢琴奏鸣曲': ['Piano Sonata', 'sonata'],
  'violin sonatas': ['Violin Sonata', 'sonata'],
  'violin sonata': ['Violin Sonata', 'sonata'],
  '小提琴奏鸣曲': ['Violin Sonata', 'sonata'],
  'sonatas': ['Sonata', 'sonata'],
  'sonata': ['Sonata', 'sonata'],
  'sonate': ['Sonata', 'sonata'],
  'klaviersonate': ['Piano Sonata', 'sonata'],
  'string quartets': ['String Quartet', 'chamber'],
  'string quartet': ['String Quartet', 'chamber'],
  '弦乐四重奏': ['String Quartet', 'chamber'],
  'keyboard concertos': ['Keyboard Concerto', 'concerto'],
  'keyboard concerto': ['Keyboard Concerto', 'concerto'],
  'piano concertos': ['Piano Concerto', 'concerto'],
  'piano concerto': ['Piano Concerto', 'concerto'],
  '钢琴协奏曲': ['Piano Concerto', 'concerto'],
  'violin concertos': ['Violin Concerto', 'concerto'],
  'violin concerto': ['Violin Concerto', 'concerto'],
  '小提琴协奏曲': ['Violin Concerto', 'concerto'],
  'cello concertos': ['Cello Concerto', 'concerto'],
  'cello concerto': ['Cello Concerto', 'concerto'],
  '大提琴协奏曲': ['Cello Concerto', 'concerto'],
  'symphony': ['Symphony', 'symphony'],
  'sym': ['Symphony', 'symphony'],
  '交响曲': ['Symphony', 'symphony'],
  'ballades': ['Ballade', 'piano'],
  'ballade': ['Ballade', 'piano'],
  '叙事曲': ['Ballade', 'piano'],
  'nocturnes': ['Nocturne', 'piano'],
  'nocturne': ['Nocturne', 'piano'],
  '夜曲': ['Nocturne', 'piano'],
}

const SPACES_RE = /\s+/g
const EN_FORMS_PATTERN = Object.keys(FORMS)
  .filter(k => k.charCodeAt(0) < 0x80)
  .map(k => k.replace(/ /g, '\\s+'))
  .join('|')
const EN_ORDINAL_RE = new RegExp(
  `\\b(${EN_FORMS_PATTERN})(?:\\.?\\s*(?:No|Nr|N°|n\\.)\\.?\\s*(\\d{1,3})|\\s+(\\d{1,2}))(?![\\d]|\\.\\d|\\s*(?:st|nd|rd|th)\\b)`,
  'giu',
)
const CN_FORMS_PATTERN = Object.keys(FORMS)
  .filter(k => k.charCodeAt(0) >= 0x80)
  .join('|')
const CN_NUM = '([0-9一二两三四五六七八九十百零〇]{1,5})'
export const COUNTED_SET_RE = new RegExp(`(?:夜曲\\s*${CN_NUM}\\s*首|(?:^|\\b)${CN_NUM}\\s*nocturnes\\b)`, 'iu')
const CN_BEFORE_RE = new RegExp(`第\\s*${CN_NUM}\\s*(?:号|首|部)?\\s*(${CN_FORMS_PATTERN})`, 'gu')
const CN_AFTER_RE = new RegExp(`(${CN_FORMS_PATTERN})\\s*第\\s*${CN_NUM}\\s*(?:号|首|部)?`, 'gu')

export function chineseNumber(s: string): number | null {
  if (/^\d+$/.test(s)) {
    const num = Number(s)
    return num >= 1 && num <= 999 ? num : null
  }
  let acc = 0
  let pending = 0
  for (const ch of s) {
    if (ch === '百' || ch === '十') {
      acc += (pending === 0 ? 1 : pending) * (ch === '百' ? 100 : 10)
      pending = 0
    } else if (ch === '两') {
      pending = 2
    } else if (ch === '零' || ch === '〇') {
      pending = 0
    } else {
      const idx = '一二三四五六七八九'.indexOf(ch)
      if (idx >= 0) pending = idx + 1
      else return null
    }
  }
  const total = acc + pending
  return total >= 1 && total <= 999 ? total : null
}

export function extractOrdinals(t: string): OrdinalMatch[] {
  const folded = foldUtf16String(t)
  const out: OrdinalMatch[] = []
  const addOne = (start: number, end: number, k: string, num: number | null) => {
    const hit = FORMS[k.replace(SPACES_RE, ' ').toLowerCase()]
    if (!hit) return
    if (num !== null && num >= 1 && num <= 999) {
      out.push({ start, end, name: hit[0], genre: hit[1], number: num })
    }
  }
  for (const m of findAllMatches(EN_ORDINAL_RE, t)) {
    const rawNum = m.groups[1] || m.groups[2] || ''
    addOne(m.start, m.end, m.groups[0] || '', /^\d+$/.test(rawNum) ? Number(rawNum) : null)
  }
  for (const m of findAllMatches(CN_BEFORE_RE, folded)) {
    addOne(m.start, m.end, m.groups[1] || '', chineseNumber(m.groups[0] || ''))
  }
  for (const m of findAllMatches(CN_AFTER_RE, folded)) {
    addOne(m.start, m.end, m.groups[0] || '', chineseNumber(m.groups[1] || ''))
  }
  return out
}

export function canonicalCatalogueTag(raw: string): string {
  const s = normalizeCatalogKey(raw)
  if (s === 'op' || s === '作品' || s === 'opus') return 'op'
  if (s === 'k' || s === 'kv') return 'k'
  return s
}

export function explicitNameBeforeCatalogue(text: string, mark: RegexSpanMatch): string | null {
  const trimmed = text.slice(0, mark.start).trim().replace(/[,，·]+$/u, '').trim()
  if (NAMED_CHILD_LEAD_RE.test(trimmed) && !GENERIC_CHILD_TITLE_RE.test(trimmed)) {
    return trimmed
  }
  return null
}

export function catalogueChild(text: string, mark: RegexSpanMatch): CatalogueChild | null {
  const tail = text.slice(mark.end)
  const exp = findFirstMatch(EXPLICIT_CHILD_RE, tail)
  if (exp) return { number: exp.groups[0]!, length: exp.value.length }
  if (canonicalCatalogueTag(mark.groups[0] || '') !== 'op') return null
  const comma = findFirstMatch(COMMA_CHILD_RE, tail)
  if (comma) {
    const prevOrdinals = extractOrdinals(text.slice(0, mark.start))
    const lastOrd = prevOrdinals[prevOrdinals.length - 1]
    if (lastOrd && lastOrd.genre === 'sonata' && mark.start - (lastOrd.end - 1) < 35) {
      return { number: comma.groups[0]!, length: comma.value.length }
    }
  }
  const dash = findFirstMatch(DASH_CHILD_RE, tail)
  if (!dash) return null
  const opus = /^\d+$/.test(mark.groups[1] || '') ? Number(mark.groups[1]) : null
  if (opus === null) return null
  const childNum = Number(dash.groups[0])
  if (childNum < opus && explicitNameBeforeCatalogue(text, mark) !== null) {
    return { number: dash.groups[0]!, length: dash.value.length }
  }
  return null
}

export function printedSongChild(text: string, mark: RegexSpanMatch): [string, CatalogueChild] | null {
  const name = explicitNameBeforeCatalogue(text, mark)
  if (!name) return null
  const child = catalogueChild(text, mark)
  if (!child) return null
  return [name, child]
}

export function isGenericSongSet(title: string): boolean {
  return /^\s*(?:(?:\d+)\s+)?(?:songs?|lieder|歌曲)(?:[\s,(]+(?:op\b|opus\b|for\b).*)?\s*$/iu.test(title)
}

// --- ClassicalTitleText (exact port of ClassicalTitleText in ClassicalDisplayNormalizer.kt) ---

const YEAR = '(?:1[5-9]\\d{2}|20\\d{2})'
const MONTH =
  '(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)'
const SEP = '[-–—~至]'
const MONTH_NUMBER = '(?:0?[1-9]|1[0-2])'
const DAY_NUMBER = '(?:0?[1-9]|[12][0-9]|3[01])'

const DATE_RE = new RegExp(
  `(?<![\\p{L}\\d])(?:${MONTH}\\.?\\s+${DAY_NUMBER},?\\s+${YEAR}|${DAY_NUMBER}\\s+${MONTH}\\.?\\s+${YEAR})(?!\\d)|(?<![\\d.])${YEAR}(?:\\s*[(（]\\s*${YEAR}\\s*\\?\\s*[)）]|\\s*[,，]\\s*${YEAR}|\\s*${SEP}\\s*(?:${YEAR}|\\d{2})(?![\\d.])|[./-]${MONTH_NUMBER}(?:[./-]${DAY_NUMBER}(?:\\s*${SEP}\\s*${DAY_NUMBER})?(?:\\s*/\\s*${MONTH_NUMBER}[./]${DAY_NUMBER})?)?|年(?:${MONTH_NUMBER}月(?:${DAY_NUMBER}日)?)?|\\?)?(?![\\da-z]|[./]\\d)`,
  'giu',
)
const YEAR_TOKEN_RE = new RegExp(YEAR, 'gu')
const PLAIN_YEAR_OR_RANGE_RE = new RegExp(`^${YEAR}(?:\\s*${SEP}\\s*(?:${YEAR}|\\d{2}))?$`, 'u')
const PLAIN_RANGE_RE = new RegExp(`^(${YEAR})\\s*${SEP}\\s*(${YEAR}|\\d{2})$`, 'u')
const CATALOGUE_CONTEXT_END_RE = /^\s*(?:\(?\s*(?:no|nr|number)\.?\s*\d{1,3}\s*\)?|[-/,，]\s*\d{1,3})?\s*[(（]\s*$/iu

const COMPOSITION_ERA_END: Array<[RegExp, number]> = [
  [/\bchopin\b|肖邦|蕭邦/iu, 1849],
  [/\bbeethoven\b|贝多芬|貝多芬/iu, 1827],
  [/\bmozart\b|莫扎特|莫札特/iu, 1791],
  [/\bschubert\b|舒伯特/iu, 1828],
  [/\bschumann\b|舒曼/iu, 1856],
  [/\bbrahms\b|勃拉姆斯/iu, 1897],
  [/\bbach\b|巴赫/iu, 1750],
  [/\bhandel\b|亨德[尔爾]/iu, 1759],
  [/\bhaydn\b|海[顿頓]/iu, 1809],
  [/\bscriabin\b|斯克里[亚亞雅]宾|斯克里[亚亞雅]賓/iu, 1915],
  [/\bdebussy\b|德彪西/iu, 1918],
  [/\bravel\b|拉威[尔爾]/iu, 1937],
  [/\bprokofiev\b|普罗科菲耶夫|普羅科菲耶夫/iu, 1953],
  [/\bshostakovich\b|肖斯塔科维奇|蕭斯塔科維奇/iu, 1975],
]

const NOT_RECORDING_DATE_RE =
  /(?:出版|发行|發行|上传|上傳|再版|重[制製]|[创創]作|作曲|remaster(?:ed)?|released?|reissue(?:d)?|published|written|composed|uploaded)(?:\s+(?:in|on))?\s*[:：(（\[]?\s*$/iu
const NOT_RECORDING_AFTER_RE =
  /^\s*(?:[)）\]]\s*)?(?:版(?:本)?|发行|發行|出版|再版|重[制製]|remaster|reissue|release)/iu
const TEMPO_RE =
  /(?<![\p{L}\d])(?:un\s+poco(?:\s+(?:sostenuto|allegro|adagio|andante|lento|presto|mosso|pi[uù]))?|poco\s+(?:a\s+poco|allegro|adagio|andante|mosso|pi[uù])|(?:molto|assai|quasi)\s+(?:allegro|adagio|andante|largo|presto|vivace|lento)|(?:allegro|adagio|andante|largo|presto|vivace|lento)\s+(?:non\s+troppo|con\s+brio|ma\s+non\s+troppo|assai|molto))(?!\p{L})/giu
const REVIEW_RE = /教[程學学]|(?:中字|熟肉).{0,80}[乐樂]章\s*[|｜]\s*Richard Atkinson\b|[谈談][论論]|[详詳]解|作品[里裡].{0,8}和弦|解[读讀]|[讲講]授|解析|解密|[讲講]堂|[课課]程|教你|解[释釋][：: ]*为什[么麼]|[数數一二三四五六七八九十\d]+[讲講](?![话話])|版本.{0,5}[盘盤][点點]|[录錄]音[盘盤][点點]|[纪紀][录錄]片|[说說]明[会會]|\b(?:speech by|introduces|documentary)\b/iu
const INDEPENDENT_RECORDING_RE = /演奏全部[录錄]像|母版唱片|[独獨]立[录錄]音/iu
const MIXED_PROGRAM_RE = /[录錄]音集|[录錄]音合集|附[带帶]?[讲講]解|[并並]演奏|[现現][场場][录錄]影|[录錄]音[与與和][访訪][谈談]/iu
const PERFORMANCE_PART_RE = /全曲演示|全曲演奏|^[^：:\n]{1,32}[：:].+|(?:18|19|20)\d{2}\s*\/\s*\p{L}|交[响響]|[协協]奏|奏[鸣鳴]曲/iu
const SPOKEN_PART_RE = /^\s*(?:on\s+|speech\b|[讲講][话話]|[访訪][谈談])|^.{1,8}[谈談].{2,}/iu
const VERSION_PART_RE = /\b(?:18|19|20)\d{2}\s*版/iu
const CATALOGUE_VOLUME_RE = /(?:全集|全[录錄]音).{0,50}\b(?:BWV|KV?|D|Hob)\.?\s*\d+\s*[-–~]\s*\d+/iu
const HARD_LECTURE_RE =
  /分析|讲解|講解|讲座|講座|大师课|大師課|聆[听聽]指南|导赏|導賞|赏析|賞析|乐评|樂評|主[导導][动動][机機]|[访訪][谈談]|采[访訪]|教[学學]|[败敗][笔筆]|\b(?:lecture|interview|tutorial|analysis|masterclass|open\s+lesson)\b/iu
const RECOMMENDATION_RE = /版本推[荐薦]|版本[挑拣選选]|最佳版本|唱片推[荐薦]/u
const RECORDING_EVIDENCE_RE =
  /演奏实录|演奏實錄|现场[录錄]音|現場[录錄]音|完整[录錄]音|完整演奏|全[录錄]音|\b(?:live recording|recorded live|complete performance|concert recording)\b/iu
const MARK_RANGE_RE = new RegExp(`^\\s*${SEP}\\s*\\d{1,4}(?![\\p{L}\\d])`, 'u')
const SLASH_LIST_RE = /^(?:\s*\/\s*\d{1,4}){2,}(?!\d)/u
const MARK_LIST_RE = /^\s*(?:[,，、&/]|\band\b)\s*\d{1,4}(?![\p{L}\d])/iu
const ENGLISH_MOVEMENT_RE = /(?<![\p{L}\d])(\d{1,2})(?:st|nd|rd|th)?\s*(?:mvt\.?|mov(?:ement)?\.?)(?!\p{L})/giu
const ENGLISH_MOVEMENT_REVERSED_RE = /(?<![\p{L}\d])(?:mvt\.?|mov(?:ement)?\.?)\s*(\d{1,2})(?![\p{L}\d])/giu
const CHINESE_MOVEMENT_RE = /第\s*([1-9]\d?|[一二三四五六七八九十])\s*[乐樂]章/gu
const ROMAN_MOVEMENT_RE =
  /^\s*(VIII|VII|III|VI|IV|IX|II|V|X|I)(?:\s*[.、:：)–—-]|\s*$|\s+(?=(?:allegro|adagio|andante|largo|presto|vivace|lento)\b))/giu
const TRAILING_ROMAN_MOVEMENT_RE = /(?:[,，:：;；–—-]\s*|\s+)(VIII|VII|III|VI|IV|IX|II|V|X|I)\.(?:\s|$)/giu
const ROMANS = ['I', 'II', 'III', 'IV', 'V', 'VI', 'VII', 'VIII', 'IX', 'X']

function movementMarkers(text: string): Array<{ start: number; end: number; ordinal: number }> {
  const out: Array<{ start: number; end: number; ordinal: number }> = []
  const regexes: Array<[RegExp, 'num' | 'roman' | 'cn']> = [
    [ENGLISH_MOVEMENT_RE, 'num'],
    [ENGLISH_MOVEMENT_REVERSED_RE, 'num'],
    [CHINESE_MOVEMENT_RE, 'cn'],
    [ROMAN_MOVEMENT_RE, 'roman'],
  ]
  for (const [re, kind] of regexes) {
    for (const m of findAllMatches(re, text)) {
      const marker = m.groups[0] || ''
      let n = /^\d+$/.test(marker) ? Number(marker) : 0
      if (!n && kind === 'roman') {
        n = ROMANS.indexOf(marker.toUpperCase()) + 1
      } else if (!n && kind === 'cn') {
        n = '一二三四五六七八九十'.indexOf(marker) + 1
      }
      if (n > 0) out.push({ start: m.start, end: m.end, ordinal: n })
    }
  }
  out.sort((a, b) => a.start - b.start)
  return out
}

function isCompositionDate(
  title: string,
  m: RegexSpanMatch,
  catalogues: Array<{ start: number; end: number }>,
): boolean {
  if (!PLAIN_YEAR_OR_RANGE_RE.test(m.value)) return false
  const firstMatch = findFirstMatch(YEAR_TOKEN_RE, m.value)
  if (!firstMatch) return false
  const first = Number(firstMatch.value)
  if (first < 1890) return true
  const chAfter = title[m.end]
  const trimmedAfterFirst = title.slice(m.end).trimStart()[0]
  if (chAfter !== ')' && chAfter !== '）' && trimmedAfterFirst !== ')' && trimmedAfterFirst !== '）') {
    return false
  }
  let previous: { start: number; end: number } | null = null
  for (const c of catalogues) {
    if (c.end - 1 < m.start) previous = c
  }
  if (!previous) return false
  const scope = title.slice(0, previous.start)
  const eras = new Set<number>()
  for (const [re, endYear] of COMPOSITION_ERA_END) {
    if (re.test(scope)) eras.add(endYear)
  }
  const era = eras.size === 1 ? [...eras][0] : null
  const latestPossibleComposition = era ?? 1925
  const yearMatches = findAllMatches(YEAR_TOKEN_RE, m.value)
  const lastPrintedYear = yearMatches.length > 0 ? Number(yearMatches[yearMatches.length - 1].value) : first
  return lastPrintedYear <= latestPossibleComposition && CATALOGUE_CONTEXT_END_RE.test(title.slice(previous.end, m.start))
}

function isLifetime(m: RegexSpanMatch): boolean {
  const range = PLAIN_RANGE_RE.exec(m.value)
  if (!range) return false
  const begin = Number(range[1])
  const label = range[2]
  const end = Number(label) + (label.length === 2 ? Math.floor(begin / 100) * 100 : 0)
  return end - begin > 35 || end < begin
}

function compositionDateMatches(title: string): RegexSpanMatch[] {
  const catalogues = findAllMatches(CATALOG_NUMBER_RE, title).map(c => ({ start: c.start, end: c.end }))
  return findAllMatches(DATE_RE, title).filter(
    m =>
      catalogues.every(c => m.start > c.end - 1 || m.end - 1 < c.start) &&
      isCompositionDate(title, m, catalogues),
  )
}

export const ClassicalTitleText = {
  movementOrdinal(text: string): number | null {
    const first = movementMarkers(text)[0]
    if (!first) return null
    let firstNonWs = -1
    for (let i = 0; i < text.length; i++) {
      if (!/\s/.test(text[i])) {
        firstNonWs = i
        break
      }
    }
    return first.start <= firstNonWs + 1 ? first.ordinal : null
  },

  hasNonInitialMovement(text: string): boolean {
    if (movementMarkers(text).some(m => m.ordinal !== 1)) return true
    return findAllMatches(TRAILING_ROMAN_MOVEMENT_RE, text).some(
      m => (m.groups[0] || '').toUpperCase() !== 'I',
    )
  },

  catalogueSuffix(text: string, mark: RegexSpanMatch): string {
    const child = catalogueChild(text, mark)
    return child ? text.slice(mark.end, mark.end + child.length) : ''
  },

  singleCatalogue(text: string): RegexSpanMatch | null {
    const mark = singleOrNull(findAllMatches(CATALOG_NUMBER_RE, text))
    if (!mark) return null
    const tail = text.slice(mark.end)
    const suffix = ClassicalTitleText.catalogueSuffix(text, mark)
    if (!suffix && (MARK_RANGE_RE.test(tail) || SLASH_LIST_RE.test(tail) || MARK_LIST_RE.test(tail))) {
      return null
    }
    return mark
  },

  isLecture(headings: string, scopedPart: string): boolean {
    // A mixed box set may include both recorded performances and interviews.
    // Only override the parent's label when this part has independent musical evidence.
    if (HARD_LECTURE_RE.test(scopedPart) || REVIEW_RE.test(scopedPart)) return true
    if (INDEPENDENT_RECORDING_RE.test(scopedPart)) return false
    if (HARD_LECTURE_RE.test(headings) || REVIEW_RE.test(headings)) {
      return !MIXED_PROGRAM_RE.test(headings) || SPOKEN_PART_RE.test(scopedPart) ||
        !(PERFORMANCE_PART_RE.test(scopedPart) || ClassicalTitleText.singleCatalogue(scopedPart))
    }
    if (!RECOMMENDATION_RE.test(headings)) return false
    if (VERSION_PART_RE.test(scopedPart) || CATALOGUE_VOLUME_RE.test(scopedPart)) return false
    return (
      ClassicalTitleText.singleCatalogue(scopedPart) === null &&
      headings.split('\n').every(line => ClassicalTitleText.singleCatalogue(line) === null) &&
      !RECORDING_EVIDENCE_RE.test(headings) &&
      !RECORDING_EVIDENCE_RE.test(scopedPart)
    )
  },

  printedRecordingDateMatch(title: string): RegexSpanMatch | null {
    const catalogues = findAllMatches(CATALOG_NUMBER_RE, title).map(c => ({ start: c.start, end: c.end }))
    const seen = new Set<string>()
    const matches: RegexSpanMatch[] = []
    for (const m of findAllMatches(DATE_RE, title)) {
      if (catalogues.some(c => m.start <= c.end - 1 && m.end - 1 >= c.start)) continue
      if (isCompositionDate(title, m, catalogues)) continue
      if (isLifetime(m)) continue
      const yTokens = findAllMatches(YEAR_TOKEN_RE, m.value)
      if (!yTokens.every(y => Number(y.value) >= 1890)) continue
      if (NOT_RECORDING_DATE_RE.test(title.slice(0, m.start))) continue
      if (NOT_RECORDING_AFTER_RE.test(title.slice(m.end))) continue
      if (!seen.has(m.value)) {
        seen.add(m.value)
        matches.push(m)
      }
    }
    return singleOrNull(matches)
  },

  printedRecordingDate(title: string): string | null {
    return ClassicalTitleText.printedRecordingDateMatch(title)?.value ?? null
  },

  compositionDates(title: string): string[] {
    return [...new Set(compositionDateMatches(title).map(m => m.value))]
  },

  compositionYearSpans(title: string): Array<{ start: number; end: number }> {
    return compositionDateMatches(title).map(m => ({ start: m.start, end: m.end }))
  },

  workExclusions(text: string): Array<{ start: number; end: number }> {
    return [
      ...findAllMatches(DATE_RE, text).map(m => ({ start: m.start, end: m.end })),
      ...findAllMatches(TEMPO_RE, text).map(m => ({ start: m.start, end: m.end })),
    ]
  },
}
