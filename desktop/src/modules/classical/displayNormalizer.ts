// Exact TypeScript port of Android core/classical/catalog/ClassicalDisplayNormalizer.kt.

import { normalizeCatalogKey } from './catalogFold.ts'
import {
  CATALOG_NUMBER_RE,
  ClassicalTitleText,
  canonicalCatalogueTag,
  catalogueChild,
  findAllMatches,
  findFirstMatch,
  isGenericSongSet,
  matchEntire,
  singleOrNull,
} from './classicalTitleText.ts'
import { applyMetadataLanguage } from './metadataLanguage.ts'
import type {
  ClassicalDisplayFields,
  ClassicalDisplayLevel,
  ClassicalMetadataLanguage,
  RecordingRecognition,
} from './types.ts'

const DISPLAY_WORDS_RE = /[\p{L}\p{M}]+|\d+/gu

export function sameDisplayText(text: string, candidate: string): boolean {
  const token = normalizeCatalogKey(candidate)
  if (!token) return false
  if ([...candidate].some(ch => ch >= '\u3400' && ch <= '\u9fff')) {
    return normalizeCatalogKey(text).includes(token)
  }
  const words = findAllMatches(DISPLAY_WORDS_RE, text).map(m => normalizeCatalogKey(m.value))
  for (let start = 0; start < words.length; start++) {
    let joined = ''
    for (let i = start; i < words.length; i++) {
      joined += words[i]
      if (!token.startsWith(joined)) break
      if (joined === token) return true
    }
  }
  return false
}

export function isNormalizedDisplay(fields: ClassicalDisplayFields): boolean {
  return fields.level !== 'ORIGINAL'
}

export function displayListTitle(fields: ClassicalDisplayFields): string {
  if (fields.composer && !sameDisplayText(fields.headline, fields.composer)) {
    return `${fields.composer} · ${fields.headline}`
  }
  return fields.headline
}

export function displaySecondaryLine(
  fields: ClassicalDisplayFields,
  uploader?: string | null,
  includeCatalogue = true,
): string {
  const parts: string[] = []
  const add = (value?: string | null) => {
    const candidate = value?.trim()
    if (!candidate) return
    const key = normalizeCatalogKey(candidate)
    if (parts.every(p => normalizeCatalogKey(p) !== key)) parts.push(candidate)
  }
  add(fields.performer)
  if (includeCatalogue && fields.catalogue && !sameDisplayText(displayListTitle(fields), fields.catalogue)) {
    add(fields.catalogue)
  }
  add(fields.recordingDate)
  if (fields.note) {
    for (const seg of fields.note.split(' · ')) add(seg)
  }
  if (!fields.performer || !uploader || !sameDisplayText(fields.performer, uploader.trim())) {
    add(uploader)
  }
  return parts.join(' · ')
}

export function createDisplayFields(
  partial: Partial<ClassicalDisplayFields> & Pick<ClassicalDisplayFields, 'headline' | 'rawTitle'>,
): ClassicalDisplayFields {
  return {
    catalogue: null,
    performer: null,
    recordingDate: null,
    movementNote: null,
    level: 'ORIGINAL',
    composer: null,
    note: null,
    ...partial,
  }
}

// --- Normalizer rules (exact port of ClassicalDisplayNormalizer object) ---

const NON_PERFORMANCE_KINDS = new Set(['LECTURE', 'NON_CLASSICAL'])
const AUDIO_EXTENSION_RE = /\.(?:wav|m4a|flac|mp3|opus|ogg|aac|aiff|alac|wma)$/iu
const PLACEHOLDER_RE = /(?:(?:cd|disc|track|part|分?p)\s*\d+|\d+|(?:rec|audio)\d[\d_-]*|视频|視頻|音频|音頻)/iu
const ANTHOLOGY_RE = /全集|合集|合[辑輯]|[选選]集|演奏集|\b(?:anthology|collection|complete recordings)\b/iu
const WRAPPERS_RE = /【([^【】]+)】|\[([^\[\]]+)\]/gu
const PROMOTIONAL_RE =
  /搬运|搬運|搬[运運]自.*|转载|轉載|自制|自製|音[频頻]|高音[质質]|[无無][损損]|高[清]|中[字文]|[双雙][语語]字幕|待重[制製]|整[轨軌]|爆演|神演|珍[贵貴]录音|珍[贵貴]錄音|珍[稀惜][录錄]音|mqms|版本推[荐薦]|版本(?:挑[选選]|挑拣|[选選])|最佳版本|唱片推[荐薦]|曲[谱譜]同步|乐[谱譜]同步|樂譜同步|[带帶][谱譜]/iu
const INFORMATIVE_LABEL_RE =
  /企鹅三星带花|企鵝三星帶花|历史录音|歷史錄音|纸带|紙帶|CD\s*自抓|母带|母帶|转录|轉錄|首版/iu
const ESSENTIAL_TITLE_NOTE_RE =
  /[\p{Script=Han}]{0,12}(?:重奏版|管弦[乐樂]版|[改編编]版|改[编編]版|布改)|\b(?:arr\.|arranged by|transcr(?:ibed by|\.)|version for)\s*[^,，;；|（）()]*|\b\d{1,2}(?:st|nd|rd|th)\s+(?:mvt\.?|movement)(?!\p{L})|[（(][上下中][）)]|第[一二三四五六七八九十\d]+[乐樂]章/giu
const PERFORMANCE_NOTE_RE =
  /纸带|紙帶|黑[胶膠]|[现現][场場](?:[录錄]音)?|[实實][况況]|[广廣]播[录錄]音|\blive\b|\bbroadcast\b/giu
const REISSUE_DETAIL_RE =
  /[(（][^()（）]*(?:remaster|reissue|重[制製]|再版)[^()（）]*[)）]|\b(?:remastered|reissued)\s+(?:in\s+)?(?:19|20)\d{2}/giu
const LEAD_NOTE_RE = /^(纸带|紙帶|CD\s*自抓)(?=[\s:：·-])\s*[:：·-]?\s*/iu
const HASH_SPACE_RE = /\s*#\s*(?=\d)/gu
const HISTORY_SPACE_RE = /(?<=[\dsyS])(?=历史录音|歷史錄音)/gu
const SPACES_RE = /\s{2,}/gu
const RECORDING_INTRODUCER_RE = /(?:\s|[(（·])(?:rec(?:orded)?\.?|录音|錄音)\s*(?:[：:·]\s*)?$/iu
const TRAILING_LABEL_RE =
  /^\s*((?:tahra|pristine|arbiter|melodiya|testament|naxos|doremi|EMI|RCA|DG|DECca|HMV|Columbia|Urania|APR)(?:\s+CD\s*\d+)?)[.)）]?\s*$/iu
const SEPARATOR_RE = /\s*(?:--+|——+|\s[–—-]\s|[|｜])\s*/u
const BARE_TRACK_ORDINAL_RE = /^(?:\d{1,3}\.?|[IVX]{1,5}\.?|(?:CD|Disc|Track|Part|P)\s*\d{1,3})$/iu
const WRAP_PERF_RE = /^(?:【([^】]+)】|\[([^\]]+)\])\s*(.+)$/u
const PERFORMER_ROLE_RE = /^(.+?)\s*(指[挥揮]|[弹彈]奏|演[奏唱])\s*(.+)$/u

const COMPOSER_WORDS =
  '(?:Johann Sebastian Bach|J\\.?\\s*S\\.?\\s*Bach|Johannes Brahms|Ludwig van Beethoven|Wolfgang Amadeus Mozart|Franz Schubert|Robert Schumann|Frédéric Chopin|Frederic Chopin|Percy Grainger|Anton Bruckner|Antonín Dvořák|Antonin Dvorak|Edvard Grieg|Sergei Prokofiev|Dmitri Shostakovich|Felix Mendelssohn|Alexander Scriabin|Igor Stravinsky|Béla Bartók|Bela Bartok|Camille Saint-Saëns|Gabriel Fauré|Edward Elgar|Giuseppe Verdi|Giacomo Puccini|Gioachino Rossini|Bach|Beethoven|Brahms|Mozart|Schubert|Schumann|Chopin|Haydn|Handel|Liszt|Wagner|Mahler|Debussy|Ravel|Tchaikovsky|Rachmaninov|Rachmaninoff|Sibelius|Vivaldi|Bruckner|Dvořák|Dvorak|Grieg|Prokofiev|Shostakovich|Mendelssohn|Scriabin|Stravinsky|Bartók|Bartok|Grainger|巴赫|贝多芬|貝多芬|勃拉姆斯|布拉姆斯|莫扎特|莫札特|舒伯特|舒曼|肖邦|蕭邦|海顿|海頓|亨德尔|韓德爾|李斯特|瓦格纳|華格納|马勒|馬勒|德彪西|拉威尔|拉威爾|柴可夫斯基|拉赫玛尼诺夫|西贝柳斯|维瓦尔第|布鲁克纳|德沃夏克|格里格|普罗科菲耶夫|肖斯塔科维奇|门德尔松|斯克里亚宾|斯特拉文斯基|巴托克|帕西·格兰杰|珀西·格兰杰|格兰杰)'
const BARE_COMPOSER_RE = new RegExp(`^${COMPOSER_WORDS}$`, 'iu')
const SEPARATED_COMPOSER_RE = new RegExp(`^(${COMPOSER_WORDS})\\s*[:：·｜|]\\s*(.+)$`, 'iu')
const COLON_MOVEMENT_TAIL_RE =
  /(?:,\s*(?:Pt|Part)\.?\s*\d+\s*)?:\s*((?:(?:No|Nr)\.?\s*\d+|(?:VIII|VII|III|VI|IV|IX|II|V|X|I)\.\s*|\d{1,3}\.\s*|Variation\s+\d+|Var\.?\s*\d+|Part\s+\d+|Act\s+\d+|Scene\s+\d+|(?:Aria|Recit(?:ative|ativo)?|Chorus|Chorale|Finale|Allegro|Adagio|Andante|Largo|Presto|Vivace|Scherzo|Menuetto|Minuet|Lento|Moderato|Poco|Maestoso)\b).+)$/iu
const QUOTED_WORK_RE = new RegExp(`^(${COMPOSER_WORDS})\\s*[《〈]([^》〉]+)[》〉](?:\\s*)$`, 'iu')
const ASCII_COMPOSER_RE = new RegExp(`^(${COMPOSER_WORDS})\\s+(?=\\S)(.+)$`, 'iu')
const CHINESE_COMPOSER_PREFIX_RE = new RegExp(`^(${COMPOSER_WORDS})(?=\\p{Script=Han})(.+)$`, 'u')

const TITLE_CUE_RE =
  /奏[鸣鳴]曲|交[响響]曲|弥撒|彌撒|安魂曲|[协協]奏曲|[四三五]重奏|小品|变奏曲|變奏曲|幻想曲|作品|[组組]曲|前奏曲|夜曲|赋格|賦格|室[内內][乐樂]|\b(?:sonata|sonate|symphony|concerto|quartet|trio|quintet|chamber works|requiem|mass|variations|fantasia|suite|prelude|nocturne|fugue|works)\b/iu
const ENSEMBLE_RE =
  /\b(?:quartet|orchestra|orchester|philharmonic|symphony orchestra|choir|ensemble)\b|[四三五]重奏|[乐樂][团團]|\b(?:NDR|NWDR|VSO|LSO)\b/iu
const LATIN_PERSON_RE =
  /(?:\p{Lu}[\p{L}\p{M}’'\-]+|\p{Lu}\.)(?:\s+(?:(?:von|van|de|del|la|der)\s+)?\p{Lu}[\p{L}\p{M}’'\-]*)+/gu
const CJK_CREDIT_RE = /[\p{Script=Han}]{2,}(?:[·・﹒.\-－][\p{Script=Han}]{2,})+(?:\/[A-Z]{2,8})?/u
const TRAILING_PARENTHESIS_RE = /\s*[（(]([^()（）]+)[）)]\s*$/u
const SURNAME_RE = /\p{Lu}[\p{L}\p{M}’'\-]{2,}/u
const NON_NAME_PARENTHESIS_RE =
  /live|mono|stereo|remaster(?:ed)?|reissue|recording|broadcast|original|complete|excerpt|(?:[A-Z]-)?dur|moll|major|minor|piano|violin|organ|originalfassung|finale|allegro|adagio|andante|presto|vivace|lento|largo|moderato|sostenuto|sonata|sonate|aria|transcription|pathétique|pathetique|appassionata|waldstein|hammerklavier|tempest|moonlight|aurora|pastoral|elegy/iu
const EMBEDDED_BILINGUAL_CREDIT_RE =
  /\s+([\p{Script=Han}]{1,10}(?:[四三五]重奏|[乐樂][团團]))\s+((?:\p{Lu}[\p{L}\p{M}’'\-]+\s+){1,6}(?:Quartet|Trio|Orchestra|Orchester|Ensemble))\s*(?:演[奏唱]|[录錄]音)/u
const CATALOGUE_LIST_TAIL_RE = /^(?:\s*[,，、]\s*\d{1,4}(?:-\d{1,2})?)(?=\s*(?:[,，、)）.]|$))/u
const ENDING_MARKS_RE = /(?:\.{3,}|…+)\s*$/u
const LEADING_PIECE_ORDINAL_RE = /^(?:no|nr)\.?\s*(\d{1,3})\s*[,，.:：·–—-]\s*(.+)$/iu
const NUMBERED_SONG_CYCLE_TRACK_RE = /^\d{1,3}\.\s+\S.*$/u
const CHILD_NUM_CHECK_RE = /\b(?:no|nr)\.?\s*\d/iu
const NO_NUM_CHECK_RE = /\bno\.?\s*\d/iu
const INITIAL_SURNAME_RE = /^(\p{Lu})\.\s+(\p{Lu}[\p{L}\p{M}'’\-]+)$/u
const HAS_LETTER_RE = /\p{L}/u
const HAN_2_8_RE = /^[\p{Script=Han}]{2,8}$/u
const HAS_UPPER_RE = /\p{Lu}/u

function cleanEdge(text: string): string {
  return text
    .replace(/^[\s，,|｜:：·–—-]+|[\s，,|｜:：·–—-]+$/gu, '')
    .replace(SPACES_RE, ' ')
}

function unquote(text: string): string {
  const trimmed = text.trim()
  if (trimmed.startsWith('《') && trimmed.endsWith('》')) return trimmed.slice(1, -1)
  return trimmed
}

function parseComposer(text: string): [string, string] | null {
  const trimmed = text.trim()
  const sep = matchEntire(SEPARATED_COMPOSER_RE, trimmed)
  if (sep) return [sep.groups[0]!, unquote(sep.groups[1]!)]
  const quoted = matchEntire(QUOTED_WORK_RE, trimmed)
  if (quoted) return [quoted.groups[0]!, quoted.groups[1]!.trim()]
  for (const rule of [ASCII_COMPOSER_RE, CHINESE_COMPOSER_PREFIX_RE]) {
    const match = matchEntire(rule, trimmed)
    if (!match) continue
    const work = match.groups[1]!
    if (TITLE_CUE_RE.test(work) || ClassicalTitleText.singleCatalogue(work) !== null) {
      return [match.groups[0]!, unquote(work)]
    }
  }
  return null
}

function looksLikePerformer(text: string): boolean {
  const trimmed = text.replace(ENDING_MARKS_RE, '').trim()
  if (parseComposer(trimmed) !== null || (TITLE_CUE_RE.test(trimmed) && !ENSEMBLE_RE.test(trimmed))) {
    return false
  }
  if (trimmed.length < 3 || trimmed.length > 150) return false
  if (matchEntire(CJK_CREDIT_RE, trimmed)) return true
  if (matchEntire(LATIN_PERSON_RE, trimmed)) return true
  if (HAS_UPPER_RE.test(trimmed) && ENSEMBLE_RE.test(trimmed)) return true
  const parts = trimmed.split(/[,/、]/u)
  if (parts.length > 1) {
    return parts.every(credit => {
      const item = credit.trim()
      return (
        matchEntire(LATIN_PERSON_RE, item) !== null ||
        matchEntire(SURNAME_RE, item) !== null ||
        matchEntire(CJK_CREDIT_RE, item) !== null ||
        ENSEMBLE_RE.test(item)
      )
    })
  }
  return false
}

function sameInitialSurname(fullCredit: string, printed: string): boolean {
  const initial = matchEntire(INITIAL_SURNAME_RE, printed)
  if (!initial) return false
  const firstLetter = initial.groups[0]!.toLowerCase()
  const last = initial.groups[1]!
  return fullCredit.split(', ').some(name => name.toLowerCase().startsWith(firstLetter) && sameDisplayText(name, last))
}

interface CatalogueProjection {
  title: string
  code: string | null
  trailingSubtitle: string | null
}

function detachCatalogue(title: string): CatalogueProjection {
  const match = singleOrNull(findAllMatches(CATALOG_NUMBER_RE, title))
  if (!match) return { title, code: null, trailingSubtitle: null }
  const prefix = title.slice(0, match.start)
  const after = title.slice(match.end)
  const tag = canonicalCatalogueTag(match.groups[0] || '')
  let label: string
  if (tag === 'op') label = 'Op.'
  else if (tag === 'bwv') label = 'BWV'
  else if (tag === 'k') label = 'K.'
  else if (tag === 'd') label = 'D.'
  else if (tag === 'woo') label = 'WoO'
  else if (tag === 'hob') label = 'Hob.'
  else label = (match.groups[0] || '').toUpperCase()

  const numbers = [match.groups[1] || '']
  const sub = catalogueChild(title, match)
  let end = sub ? sub.length : 0
  if (!sub) {
    while (end < after.length) {
      const item = findFirstMatch(CATALOGUE_LIST_TAIL_RE, after.slice(end))
      if (!item) break
      numbers.push(item.value.trim().replace(/^[,，、]+/u, '').trim())
      end += item.value.length
    }
  }
  const code = `${label} ${numbers.join(', ')}${sub ? ` No. ${sub.number}` : ''}`
  const remainder = after.slice(end)
  const prefixTrimEnd = prefix.trimEnd()
  const remTrimStart = remainder.trimStart()
  const wholeWrapper =
    (prefixTrimEnd.endsWith('(') || prefixTrimEnd.endsWith('（')) &&
    (remTrimStart.startsWith(')') || remTrimStart.startsWith('）'))
  const barePrefix = wholeWrapper ? prefixTrimEnd.slice(0, -1) : prefix
  const bareRest = wholeWrapper ? remTrimStart.slice(1) : remainder

  const rest = bareRest.trimStart()
  const afterSeparator = rest.slice(1).trimStart()
  if (
    rest.length > 0 &&
    '-–/~'.includes(rest[0]) &&
    afterSeparator.length > 0 &&
    /\d/.test(afterSeparator[0]) &&
    !('-–'.includes(rest[0]) && NUMBERED_SONG_CYCLE_TRACK_RE.test(afterSeparator) && HAS_LETTER_RE.test(afterSeparator))
  ) {
    return { title, code: null, trailingSubtitle: null }
  }
  const cleanedPrefix = cleanEdge(barePrefix)
  const cleanedRest = cleanEdge(bareRest)
  const insideText = `${cleanedPrefix} ${cleanedRest}`
  const trailingSubtitle =
    cleanedPrefix.length > 0 &&
    cleanedRest.length > 0 &&
    !'"\'“‘(（[【'.includes(cleanedRest[0]) &&
    matchEntire(ESSENTIAL_TITLE_NOTE_RE, cleanedRest) === null &&
    HAS_LETTER_RE.test(cleanedRest)
      ? cleanedRest
      : null
  return { title: cleanEdge(insideText), code, trailingSubtitle }
}

function cleanWrapper(full: string, g1?: string, g2?: string): string {
  const label = g1 ?? g2 ?? ''
  const segments = label.split('/')
  const retained = segments.filter(seg => !matchEntire(PROMOTIONAL_RE, seg.trim()))
  if (retained.length === 0) return ' '
  if (retained.length === segments.length) return full
  return full[0] + retained.join('/') + full[full.length - 1]
}

function project(
  rawTitle: string,
  supplied: RecordingRecognition | null,
  parentTitle?: string | null,
): ClassicalDisplayFields {
  const trimmedNoExt = rawTitle.trim().replace(AUDIO_EXTENSION_RE, '').trimEnd()
  const title = trimmedNoExt || rawTitle
  const cleanedTitle =
    title.length <= 4096
      ? title.replace(WRAPPERS_RE, (full, g1, g2) => cleanWrapper(full, g1, g2)).trim() || title
      : title
  const original = createDisplayFields({
    headline: cleanedTitle,
    rawTitle,
    level: cleanedTitle !== rawTitle ? 'TITLE' : 'ORIGINAL',
  })

  if (
    title.length > 4096 ||
    matchEntire(PLACEHOLDER_RE, title) !== null ||
    (supplied && NON_PERFORMANCE_KINDS.has(supplied.kind)) ||
    (supplied?.kind !== 'PERFORMANCE' &&
      ClassicalTitleText.isLecture([parentTitle, title].filter((x): x is string => Boolean(x)).join('\n'), title))
  ) {
    return original
  }

  const trusted = supplied?.kind === 'PERFORMANCE' ? supplied : null
  const recognizedPerformerList: string[] = []
  const seenPerfKeys = new Set<string>()
  if (trusted) {
    for (const p of trusted.performers) {
      if (p.creditOnly) continue
      const name = p.name.trim()
      if (!name) continue
      const k = normalizeCatalogKey(name)
      if (!seenPerfKeys.has(k)) {
        seenPerfKeys.add(k)
        recognizedPerformerList.push(name)
      }
    }
  }
  const recognizedPerformer = recognizedPerformerList.length > 0 ? recognizedPerformerList.join(', ') : null

  const notes: string[] = []
  const addNote = (text: string) => {
    const value = text.trim().replace(HASH_SPACE_RE, ' #').replace(HISTORY_SPACE_RE, ' ').trim()
    if (value && notes.every(n => !sameDisplayText(n, value))) notes.push(value)
  }

  let display = cleanedTitle
  if (ANTHOLOGY_RE.test(title) || (trusted?.works.length ?? 0) > 1) {
    let anthologyPerformer: string | null = null
    if (ANTHOLOGY_RE.test(title)) {
      const latinMatches = findAllMatches(LATIN_PERSON_RE, title)
      for (let i = latinMatches.length - 1; i >= 0; i--) {
        const m = latinMatches[i]
        if (/^\s*(?:演奏)?\s*[选選]集/u.test(title.slice(m.end))) {
          anthologyPerformer = m.value
          break
        }
      }
    }
    const performer = recognizedPerformer ?? anthologyPerformer
    const date = ClassicalTitleText.printedRecordingDate(display)
    const finalPerformer =
      performer && normalizeCatalogKey(performer) !== normalizeCatalogKey(display) ? performer : null
    return {
      ...original,
      headline: display || title,
      performer: finalPerformer,
      recordingDate: date,
      level: finalPerformer || date ? 'CREDITED' : original.level,
    }
  }

  const lead = findFirstMatch(LEAD_NOTE_RE, display)
  if (lead) {
    addNote(lead.groups[0] || '')
    display = display.slice(lead.end)
  }

  const date = ClassicalTitleText.printedRecordingDateMatch(display)
  if (date) {
    const suffix = display.slice(date.end)
    const labelMatch = matchEntire(TRAILING_LABEL_RE, suffix)
    const label = labelMatch?.groups[0] ?? null
    const prefix = display.slice(0, date.start).trimEnd()
    if (label !== null || /^[\s)\]）】]*$/u.test(suffix)) {
      if (label !== null) addNote(label)
      const trimmedPrefix = prefix.replace(/[(（\[【]+$/u, '').trimEnd()
      display = cleanEdge(trimmedPrefix.replace(RECORDING_INTRODUCER_RE, ''))
    }
  }

  let performer: string | null = null
  let composer: string | null = null

  const roleMatch = matchEntire(PERFORMER_ROLE_RE, display)
  if (roleMatch) {
    const lhs = roleMatch.groups[0]!.trim()
    const rhs = roleMatch.groups[2]!
    if (parseComposer(rhs) !== null && lhs.length <= 100 && (looksLikePerformer(lhs) || HAN_2_8_RE.test(lhs))) {
      performer = `${lhs} ${roleMatch.groups[1]!}`
      display = rhs
    }
  }

  const wrapMatch = matchEntire(WRAP_PERF_RE, display)
  if (wrapMatch) {
    const credit = wrapMatch.groups[0] ?? wrapMatch.groups[1] ?? ''
    const next = wrapMatch.groups[2] ?? ''
    if ((parseComposer(next) !== null || TITLE_CUE_RE.test(next)) && looksLikePerformer(credit)) {
      performer = credit.trim()
      display = next
    }
  }

  const strippedWrappers = display
    .replace(WRAPPERS_RE, (full, g1, g2) => {
      const inner = g1 ?? g2 ?? ''
      addNote(INFORMATIVE_LABEL_RE.test(full) ? inner : full)
      return ' '
    })
    .trim()
  if (strippedWrappers) display = strippedWrappers

  const hasParent = Boolean(parentTitle?.trim() || trusted?.source.parentTitle.trim())
  const sepMatch = findFirstMatch(SEPARATOR_RE, display)
  if (sepMatch) {
    const left = display.slice(0, sepMatch.start).trim()
    const right = display.slice(sepMatch.end).trim()
    const leftIsKnownComposer =
      (trusted?.composer?.name ? sameDisplayText(left, trusted.composer.name) : false) ||
      matchEntire(BARE_COMPOSER_RE, left) !== null
    if (leftIsKnownComposer && right) {
      composer = left
      display = right
    } else if (looksLikePerformer(left) && (parseComposer(right) !== null || (hasParent && NUMBERED_SONG_CYCLE_TRACK_RE.test(right)))) {
      performer = left
      display = right
    } else if (left && !BARE_TRACK_ORDINAL_RE.test(left) && looksLikePerformer(right)) {
      performer = right.replace(ENDING_MARKS_RE, '').trim()
      display = left
    }
  }

  const bilingual = findFirstMatch(EMBEDDED_BILINGUAL_CREDIT_RE, display)
  if (bilingual) {
    if (parseComposer(display.slice(0, bilingual.start)) !== null) {
      performer = `${bilingual.groups[0]!} / ${bilingual.groups[1]!}`
      display = display.slice(0, bilingual.start)
    }
  }

  let specificPartCredit: string | null = null
  const paren = findFirstMatch(TRAILING_PARENTHESIS_RE, display)
  if (paren) {
    const credit = paren.groups[0]!.trim()
    const before = display.slice(0, paren.start)
    const inWorkTitle = ClassicalTitleText.singleCatalogue(before) !== null || TITLE_CUE_RE.test(before)
    if (
      inWorkTitle &&
      (looksLikePerformer(credit) ||
        (matchEntire(SURNAME_RE, credit) !== null &&
          matchEntire(NON_NAME_PARENTHESIS_RE, credit) === null &&
          (ClassicalTitleText.singleCatalogue(before) !== null || NO_NUM_CHECK_RE.test(before))))
    ) {
      specificPartCredit = credit
      display = before
    }
  }

  const parsedComp = parseComposer(display)
  if (parsedComp) {
    composer = parsedComp[0]
    display = parsedComp[1]
  }

  const printedMovementTail = findFirstMatch(COLON_MOVEMENT_TAIL_RE, display)?.groups[0]?.trim() || null
  const printedCatalogue = detachCatalogue(display)
  const leadingPiece = matchEntire(LEADING_PIECE_ORDINAL_RE, display.trim())
  const work = trusted ? singleOrNull(trusted.works) : null
  const canonical =
    work &&
    !work.id.startsWith('title:') &&
    work.name.trim().length > 0 &&
    !(isGenericSongSet(work.name) && printedCatalogue.code?.includes(' No. '))
      ? work
      : null
  const canonicalCatalogue = canonical ? detachCatalogue(canonical.name) : null
  const canonicalCode = canonicalCatalogue?.code ?? (canonical?.catalogue?.trim() ? canonical.catalogue : null)
  const canonicalHasChild =
    (canonicalCode ? CHILD_NUM_CHECK_RE.test(canonicalCode) : false) ||
    (canonical ? CHILD_NUM_CHECK_RE.test(canonical.name) : false)

  let headline = cleanEdge(printedCatalogue.title)
  let resolvedCatalogue =
    printedCatalogue.code ??
    canonicalCode ??
    (work?.catalogue &&
    ClassicalTitleText.movementOrdinal(display) !== null &&
    trusted?.source.partCatalogue.trim()
      ? work.catalogue
      : null)

  if (canonical) {
    const standard = canonicalCatalogue?.title || canonical.name
    let standardTitle = parseComposer(standard)?.[1] ?? standard
    const recognizedComposer = trusted?.composer?.name?.trim() || null
    if (recognizedComposer) {
      composer = recognizedComposer
      if (standardTitle.toLowerCase().startsWith(recognizedComposer.toLowerCase())) {
        const stripped = cleanEdge(standardTitle.slice(recognizedComposer.length))
        if (stripped) standardTitle = stripped
      }
    }
    const trailingChildTitle =
      printedCatalogue.trailingSubtitle &&
      !canonicalHasChild &&
      !sameDisplayText(standardTitle, printedCatalogue.trailingSubtitle) &&
      (printedCatalogue.code?.includes(' No. ') || NUMBERED_SONG_CYCLE_TRACK_RE.test(printedCatalogue.trailingSubtitle))
        ? printedCatalogue.trailingSubtitle
        : null
    const leadingChildNumber = leadingPiece?.groups[0] ?? null
    const leadingChildTitle = leadingPiece?.groups[1] ? cleanEdge(leadingPiece.groups[1]) || null : null
    let numberedTrack: string | null = null
    if (!trailingChildTitle && !leadingChildNumber && !canonicalHasChild && hasParent) {
      const m = matchEntire(NUMBERED_SONG_CYCLE_TRACK_RE, display.trim())
      const cleaned = m ? cleanEdge(m.value) : ''
      if (cleaned) {
        const stripped = cleaned.replace(/^\d{1,3}\.\s+/, '').trim()
        if (
          HAS_LETTER_RE.test(stripped) &&
          !sameDisplayText(standardTitle, stripped) &&
          !sameDisplayText(stripped, standardTitle)
        ) {
          numberedTrack = cleaned
        }
      }
    }
    if (trailingChildTitle) {
      headline = trailingChildTitle
    } else if (leadingChildNumber && !canonicalHasChild) {
      if (resolvedCatalogue && !CHILD_NUM_CHECK_RE.test(resolvedCatalogue)) {
        resolvedCatalogue = `${resolvedCatalogue} No. ${leadingChildNumber}`
      }
      headline = leadingChildTitle && !sameDisplayText(standardTitle, leadingChildTitle) ? leadingChildTitle : standardTitle
    } else if (numberedTrack) {
      headline = numberedTrack
    } else if (printedMovementTail && !sameDisplayText(standardTitle, printedMovementTail)) {
      headline = `${standardTitle} · ${printedMovementTail}`
    } else {
      headline = standardTitle
    }
  } else {
    composer = trusted?.composer?.name?.trim() || composer
    if (leadingPiece && !resolvedCatalogue) {
      const basePartCat = trusted?.source.partCatalogue.trim() || null
      const childNum = leadingPiece.groups[0]!
      const childTitle = cleanEdge(leadingPiece.groups[1]!)
      if (basePartCat && childTitle) {
        resolvedCatalogue = CHILD_NUM_CHECK_RE.test(basePartCat) ? basePartCat : `${basePartCat} No. ${childNum}`
        headline = childTitle
      }
    }
  }

  const movement = ClassicalTitleText.movementOrdinal(display) !== null ? display : null
  const catalogue = resolvedCatalogue
  if (canonical) {
    for (const mark of findAllMatches(ESSENTIAL_TITLE_NOTE_RE, display)) {
      const qualifier = mark.value.trim()
      if (!sameDisplayText(headline, qualifier)) headline = `${headline} ${qualifier}`
    }
    for (const mark of findAllMatches(PERFORMANCE_NOTE_RE, title)) {
      if (!sameDisplayText(headline, mark.value)) addNote(mark.value)
    }
    for (const mark of findAllMatches(REISSUE_DETAIL_RE, title)) addNote(mark.value)
    for (const compDate of ClassicalTitleText.compositionDates(title)) addNote(compDate)
  }

  const contextualCredit = recognizedPerformer ?? performer
  const roleTail = performer?.includes(' ') ? performer.slice(performer.lastIndexOf(' ') + 1) : null
  if (
    roleTail &&
    new Set(['指挥', '指揮', '弹奏', '彈奏', '演奏', '演唱']).has(roleTail) &&
    recognizedPerformer &&
    !recognizedPerformer.endsWith(roleTail)
  ) {
    addNote(roleTail)
  }

  let finalPerformer: string | null
  if (!specificPartCredit) {
    finalPerformer = contextualCredit
  } else if (!contextualCredit) {
    finalPerformer = specificPartCredit
  } else if (
    sameDisplayText(contextualCredit, specificPartCredit) ||
    sameInitialSurname(contextualCredit, specificPartCredit)
  ) {
    finalPerformer = contextualCredit
  } else {
    finalPerformer = `${contextualCredit}, ${specificPartCredit}`
  }

  const finalHeadline = headline || display || title
  let level: ClassicalDisplayLevel
  if (finalPerformer || date) level = 'CREDITED'
  else if (catalogue) level = 'CATALOGUED'
  else if (finalHeadline !== rawTitle || composer || movement || notes.length > 0) level = 'TITLE'
  else level = 'ORIGINAL'

  return {
    ...original,
    composer,
    headline: finalHeadline,
    catalogue,
    performer: finalPerformer,
    recordingDate: date?.value ?? null,
    movementNote: movement,
    note: notes.length > 0 ? notes.join(' · ') : null,
    level,
  }
}

export const ClassicalDisplayNormalizer = {
  isPlaceholderTitle(title: string): boolean {
    return matchEntire(PLACEHOLDER_RE, title) !== null
  },

  localized(fields: ClassicalDisplayFields, language: ClassicalMetadataLanguage): ClassicalDisplayFields {
    return applyMetadataLanguage(fields, language)
  },

  normalize(
    rawTitle: string,
    recognition?: RecordingRecognition | null,
    parentTitle?: string | null,
  ): ClassicalDisplayFields {
    const matched =
      recognition &&
      (rawTitle === recognition.source.partTitle ||
        (!recognition.source.partTitle.trim() && rawTitle === recognition.source.parentTitle))
        ? recognition
        : null
    return project(rawTitle, matched, parentTitle)
  },

  normalizeMatchingSource(rawTitle: string, recognition: RecordingRecognition): ClassicalDisplayFields {
    return project(rawTitle, recognition, recognition.source.parentTitle)
  },
}
