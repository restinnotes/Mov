// Exact TypeScript port of Android core/classical/catalog/TitleWorkResolver.kt.

import { normalizeCatalogKey } from './catalogFold.ts'
import {
  CATALOG_NUMBER_RE,
  COUNTED_SET_RE,
  canonicalCatalogueTag,
  catalogueChild,
  chineseNumber,
  extractOrdinals,
  findAllMatches,
  findFirstMatch,
  isGenericSongSet,
  printedSongChild,
  singleOrNull,
} from './classicalTitleText.ts'
import type { AliasRef, CatalogSpan, ClassicalDictionary, Work } from './types.ts'

interface MarkSpan {
  start: number
  end: number
  tag: string
  number: string
}

const GENERIC_GENRES = new Set([
  '钢琴协奏曲', '钢琴奏鸣曲', '交响曲', '奏鸣曲', '协奏曲',
  'symphony', 'concerto', 'sonata', 'pianoconcerto', 'pianosonata',
])

// Some stage works are indexed only under their full catalogued titles.
const STAGE_TITLES = new Map([
  ['lohengrin', 'lohengrinwwv75'], ['tannhauser', 'tannhauserwwv70'], ['oberon', 'oberonj306'],
])
const EXCERPT_SOURCE_RE = /[(（]\s*from\s+([^()（）\n]+)[)）]/iu
const AMBIGUOUS_SOLO_WORK_ALIASES = new Set([
  'requiem', '安魂曲', 'chaconne', '恰空', '恰空舞曲', '热情', '悲怆', '小星星',
  'ballade', '叙事曲', 'nocturne', '夜曲', 'intermezzo', '间奏曲', 'scherzo', '诙谐曲',
  'impromptu', '即兴曲', 'overture', '序曲', 'fantasia', '幻想曲', 'prelude', '前奏曲',
  'partita', '帕蒂塔', 'suite', '组曲', 'mass', '弥撒', 'cantata', '康塔塔',
  'movement', 'lied', 'standchen', 'arioso', 'hoffnung', 'fantaisie', 'fantasy', 'dances', 'hungarian', 'chanson', 'concert', 'legend', 'carnaval', '狂欢节', '彩叶', 'siegfried', '齐格弗里德', 'parsifal', '帕西法尔',
])

const GENERIC_NUMBERED_ALIAS_RE =
  /^(?:symphony|concerto|pianoconcerto|violinconcerto|celloconcerto|keyboardconcerto|harpsichordconcerto|sonata|pianosonata|violinsonata|cellosonata|stringquartet|partita|suite|cellosuite|englishsuite|frenchsuite|brandenburgconcerto|nocturne|ballade|第[0-9一二三四五六七八九十百]+).*/u

const GENERIC_FORM_ALIAS_RE =
  /^(?:\d{1,2})?(?:fuga|fugue|capricci[oi]?|toccata|toccate|canzona|canzonas|corrente|correntes|courante|sarabande|allemande|gigue|minuet|menuet|gavotte|bourree|aria|arie|balletto|ricercar[e]?|passacaglia|ciaccona|gagliarda|preludio|praeludium|prelude|adagio|allegro|andante|largo|lento|presto|vivace|rhapsody|rhapsodie|romanze|romance|etude|etudes|waltz|valse|mazurka|polonaise|elegie|elegy|berceuse|barcarolle|humoresque|bagatelle|variation|variations|fantasia|fantasias|fantasien|fantasie|klavierstucke|intermezzo|intermezzi|intermezzos|sonatina|sinfonia|serenade|divertimento|cassation|notturno|messa|motet|madrigali?|pezzo|piece|pieces)(?:(?:in[a-g](?:flat|sharp)?(?:major|minor)?)|(?:nos?\d+(?:\d+)?)|(?:book\d+)|(?:prima|seconda|terza|quarta|quinta|sesta|settima|ottava|nona|decima|undecima|primo|secondo|terzo|quarto)|(?:for.+|per.+))?$/u

const JOINED_PEOPLE_RE = /^\s*(?:[/、&]|and|和|与|與)\s*$/iu
const SUB_SLASH_RE = /(?<=\d)\s*\/\s*(?=\d)/gu
const NUMBERED_PIECE_RE = /^\s*(?:no|nr)\.?\s*\d+\b/iu
const OPUS_RANGE_RE = /^\s*[-–—~]\s*(\d{1,4})(?![a-zA-Z0-9])/u
const CONTINUED_RE = /^(?:(?:\s*[,&、;或和]\s*|\s+)\d{1,4}(?![a-zA-Z0-9]))+/u
const SLASH_SET_RE = /^(?:\s*\/\s*\d{1,3}){2,}(?!\d)/u
const DIGITS_RE = /\d+/gu
const PITCH_RE = /\b([A-G])(?:\s*[- ]?\s*(flat|sharp|[#♭♯b]))?\s+(major|minor)\b/iu
const GERMAN_PITCH_RE = /\b([a-h])([ie]s|is|s)?\s*-\s*(dur|moll)\b/iu

export function isGenericForm(key: string): boolean {
  return GENERIC_FORM_ALIAS_RE.test(key)
}

function escapeRegExp(s: string): string {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function tonalKey(text: string): string | null {
  const m = findFirstMatch(PITCH_RE, text)
  if (!m) {
    const german = findFirstMatch(GERMAN_PITCH_RE, text)
    if (!german) return null
    const n = (german.groups[0] || '').toUpperCase()
    const accidental = (german.groups[1] || '').toLowerCase()
    const note = n === 'H' ? 'B' : n
    const acc = n === 'B' || accidental === 'es' || accidental === 's' ? 'b' : accidental === 'is' ? '#' : ''
    const mode = (german.groups[2] || '').toLowerCase() === 'dur' ? 'major' : 'minor'
    return `${note}${acc}${mode}`
  }
  const rawAcc = (m.groups[1] || '').toLowerCase()
  const acc =
    rawAcc === 'flat' || rawAcc === '♭' || rawAcc === 'b'
      ? 'b'
      : rawAcc === 'sharp' || rawAcc === '♯' || rawAcc === '#'
        ? '#'
        : ''
  return `${(m.groups[0] || '').toUpperCase()}${acc}${(m.groups[2] || '').toLowerCase()}`
}

function prettyTag(tag: string): string {
  if (tag === 'op') return 'Op.'
  if (tag.startsWith('hob')) {
    const rest = tag.slice(3).toUpperCase()
    return `Hob.${rest ? ` ${rest}:` : ''}`
  }
  return tag.toUpperCase()
}

export function prefixOwnerOf(tag: string): string | null {
  if (tag === 'bwv') return 'local:bach'
  if (tag.startsWith('hob')) return 'local:haydn'
  if (tag === 'wab') return 'local:bruckner'
  if (tag === 'rv') return 'local:vivaldi'
  if (tag === 'hwv') return 'local:handel'
  return null
}

const BARE_STANDARD_FORM_RE =
  /\b(string\s+quartet|piano\s+sonata|violin\s+sonata|cello\s+sonata|piano\s+concerto|violin\s+concerto|cello\s+concerto|symphony)\b|弦乐四重奏|钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响曲/giu

const BARE_FORM_LABELS: Record<string, string> = {
  'string quartet': 'String Quartet',
  '弦乐四重奏': 'String Quartet',
  'piano sonata': 'Piano Sonata',
  '钢琴奏鸣曲': 'Piano Sonata',
  'violin sonata': 'Violin Sonata',
  '小提琴奏鸣曲': 'Violin Sonata',
  'cello sonata': 'Cello Sonata',
  '大提琴奏鸣曲': 'Cello Sonata',
  'piano concerto': 'Piano Concerto',
  '钢琴协奏曲': 'Piano Concerto',
  'violin concerto': 'Violin Concerto',
  '小提琴协奏曲': 'Violin Concerto',
  'cello concerto': 'Cello Concerto',
  '大提琴协奏曲': 'Cello Concerto',
  symphony: 'Symphony',
  '交响曲': 'Symphony',
}

function bareFormInClause(text: string, markRange: { start: number; end: number }): string | null {
  const hits: string[] = []
  for (const m of findAllMatches(BARE_STANDARD_FORM_RE, text)) {
    if (!sameClause(text, { start: m.start, end: m.end }, markRange)) continue
    const label = BARE_FORM_LABELS[m.value.replace(/\s+/g, ' ').toLowerCase()]
    if (label && !hits.includes(label)) hits.push(label)
  }
  return singleOrNull(hits)
}

function tonalKeyAliasPhrase(key: string): string {
  const letter = key[0].toLowerCase()
  const rest = key.slice(1)
  const acc = rest.startsWith('#') ? 'sharp' : rest.startsWith('b') ? 'flat' : ''
  const mode = rest.replace(/^[#b]+/, '')
  return `${letter}${acc}${mode}`
}

function preferredFamily(cid: string, tag: string): boolean {
  if (prefixOwnerOf(tag) === cid) return true
  if (cid === 'local:schubert' && tag === 'd') return true
  if (cid === 'wd:Q254' && tag === 'k') return true
  return tag === 'op' && !new Set(['wd:Q254', 'local:bach', 'local:haydn', 'local:scarlatti', 'local:mahler']).has(cid)
}

function extractMarks(t: string): MarkSpan[] {
  const out: MarkSpan[] = []
  for (const m of findAllMatches(CATALOG_NUMBER_RE, t)) {
    const tag = canonicalCatalogueTag(m.groups[0] || '')
    const startNumStr = (m.groups[1] || '').toLowerCase()
    out.push({ start: m.start, end: m.end, tag, number: startNumStr })
    const tail = t.slice(m.end)
    if (catalogueChild(t, m) !== null) continue
    const rangeMatch = tag === 'op' ? findFirstMatch(OPUS_RANGE_RE, tail) : null
    const startInt = /^\d+$/.test(startNumStr) ? Number(startNumStr) : null
    const endInt = rangeMatch?.groups[0] && /^\d+$/.test(rangeMatch.groups[0]) ? Number(rangeMatch.groups[0]) : null
    if (
      rangeMatch &&
      startInt !== null &&
      endInt !== null &&
      endInt > startInt &&
      endInt - startInt <= 6 &&
      (endInt < 1500 || endInt > 2100)
    ) {
      const st = m.end + rangeMatch.start
      const en = m.end + rangeMatch.end
      for (let num = startInt + 1; num <= endInt; num++) {
        out.push({ start: st, end: en, tag, number: String(num) })
      }
      continue
    }
    const cont = findFirstMatch(SLASH_SET_RE, tail) ?? findFirstMatch(CONTINUED_RE, tail)
    if (!cont) continue
    for (const n of findAllMatches(DIGITS_RE, cont.value)) {
      const numVal = Number(n.value)
      if (numVal >= 1500 && numVal <= 2100) break
      const st = m.end + n.start
      out.push({ start: st, end: st + n.value.length, tag, number: n.value })
    }
  }
  return out
}

function sameClause(s: string, a: { start: number; end: number }, b: { start: number; end: number }): boolean {
  const from = Math.min(a.end, b.end)
  const to = Math.max(a.start, b.start)
  return to <= from || (to - from <= 96 && !/[;；\n]/.test(s.slice(from, to)))
}

function distinctRefs(refs: AliasRef[]): AliasRef[] {
  const seen = new Set<string>()
  const out: AliasRef[] = []
  for (const r of refs) {
    const k = `${r.kind}:${r.id}`
    if (!seen.has(k)) {
      seen.add(k)
      out.push(r)
    }
  }
  return out
}

function distinctWorksById(works: Work[]): Work[] {
  const seen = new Set<string>()
  const out: Work[] = []
  for (const w of works) {
    if (!seen.has(w.id)) {
      seen.add(w.id)
      out.push(w)
    }
  }
  return out
}

export class TitleWorkResolver {
  private readonly dict: ClassicalDictionary

  constructor(dict: ClassicalDictionary) {
    this.dict = dict
  }

  resolve(
    texts: string[],
    named: CatalogSpan[],
    composers: CatalogSpan[],
    includeParentWorks: boolean,
    candidates: Set<string>,
  ): { works: Work[]; composerHint: string | null } {
    const out = new Map<string, Work>()
    // Multiple dictionary entries can establish authorship without identifying one work.
    const composerHints = new Set<string>()
    const idsOf = (hit: CatalogSpan) => [...new Set(hit.refs.filter(r => r.kind === 'composer').map(r => r.id))]
    const global = [...new Set(composers.flatMap(idsOf))]

    const broadScope = (field: number, p: number): string | null => {
      if (global.length === 1) return global[0]
      const text = texts[field] || ''
      const sliceBefore = text.slice(0, p)
      let start = 0
      for (let i = sliceBefore.length - 1; i >= 0; i--) {
        if ('，,;；\n'.includes(sliceBefore[i])) {
          start = i + 1
          break
        }
      }
      const inClause = composers.filter(c => c.field === field && c.end <= p && c.start >= start)
      const seenKeys = new Set<string>()
      const distinctInClause: CatalogSpan[] = []
      for (const c of inClause) {
        const k = idsOf(c).join(',')
        if (!seenKeys.has(k)) {
          seenKeys.add(k)
          distinctInClause.push(c)
        }
      }
      const last = distinctInClause[distinctInClause.length - 1]
      if (last) {
        let before: CatalogSpan | null = null
        for (const c of composers) {
          if (c.field === field && c.end <= last.start && c.start >= start) before = c
        }
        if (before && JOINED_PEOPLE_RE.test(text.slice(before.end, last.start))) return null
        return singleOrNull(idsOf(last))
      }
      let prior: CatalogSpan | null = null
      for (const c of composers) {
        if (c.field === field && c.end <= p) prior = c
      }
      if (!prior) return null
      if (/[;；\n]/.test(text.slice(prior.end, p))) return null
      let previous: CatalogSpan | null = null
      for (const c of composers) {
        if (c.field === field && c.end <= prior.start) previous = c
      }
      if (previous && JOINED_PEOPLE_RE.test(text.slice(previous.end, prior.start))) return null
      return singleOrNull(idsOf(prior))
    }

    const lookup = (key: string): AliasRef[] =>
      this.dict.possible(key) ? distinctRefs(this.dict.alias(key).filter(r => r.kind === 'work')) : []
    const forNum = (cid: string, tag: string, n: string) => lookup(normalizeCatalogKey(`${cid}|${tag}${n}`))
    const canonical = (hit: AliasRef) => this.dict.work(hit.id)

    for (let field = 0; field <= 1; field++) {
      const text = texts[field] || ''
      if (!text) continue
      if (
        field === 1 &&
        (!includeParentWorks || out.size > 0 || (NUMBERED_PIECE_RE.test(texts[0] || '') && extractMarks(text).length > 1))
      ) {
        continue
      }
      const heads = extractOrdinals(text)
      const marks = extractMarks(text)
      const usedPositions: Array<{ start: number; end: number }> = []
      const contradictions: Array<{ start: number; end: number }> = []
      const record = (w: Work, span: { start: number; end: number }) => {
        out.set(w.id, w)
        usedPositions.push(span)
      }

      const setTitle = findFirstMatch(COUNTED_SET_RE, text)
      if (
        setTitle &&
        marks.length >= 3 &&
        marks.every(m => m.tag === 'op') &&
        new Set(marks.map(m => m.number)).size === marks.length
      ) {
        const total = chineseNumber(setTitle.groups[0] || setTitle.groups[1] || '')
        if (total !== null) {
          const options = marks.map(m => this.dict.publishedSets('nocturne', `${m.tag}${m.number}`))
          const firstComposerIds = [...new Set(options[0].map(o => o.work.composerId))]
          const declaredCandidates = firstComposerIds
            .map(id => {
              const sets = options.map(group => singleOrNull(group.filter(x => x.work.composerId === id)))
              if (sets.some(s => s === null) || (global.length > 0 && !global.includes(id))) return null
              const nonNull = sets as NonNullable<(typeof sets)[number]>[]
              return nonNull.reduce((sum, item) => sum + item.count, 0) === total ? nonNull : null
            })
            .filter((x): x is NonNullable<typeof x> => x !== null)
          const declared = singleOrNull(declaredCandidates)
          if (declared) {
            for (const item of declared) out.set(item.work.id, item.work)
            continue
          }
        }
      }

      for (const mark of marks) {
        const { start, end, tag, number } = mark
        const range = { start, end }
        const scoped = broadScope(field, start)
        const prefixOwner = prefixOwnerOf(tag)
        const sameFieldScoped = composers.some(c => c.field === field && c.end <= start)
        const owner =
          prefixOwner !== null && (scoped === null || (!sameFieldScoped && field === 0))
            ? prefixOwner
            : scoped ?? prefixOwner
        if (owner !== null && prefixOwner !== null && prefixOwner !== owner) {
          contradictions.push(range)
          continue
        }
        const near = singleOrNull(heads.filter(h => sameClause(text, h, range)))

        const exactMarkAtStart = (): ReturnType<typeof findFirstMatch> => {
          const found = findFirstMatch(CATALOG_NUMBER_RE, text, start)
          return found && found.start === start && found.end === end ? found : null
        }

        const fromCatalog = (cid: string): Work[] => {
          const refs = forNum(cid, tag, number)
          const all = refs.map(canonical).filter((w): w is Work => w !== null && w.composerId === cid)
          if (all.length !== refs.length) return []
          const exactM = exactMarkAtStart()
          const suffix = exactM ? catalogueChild(text, exactM)?.number ?? null : null
          const subRe = new RegExp(`${escapeRegExp(tag + number)}(?:no|nr|number|之)([0-9]+)`, 'u')
          const subOf = (w: Work): string | null => {
            const normalized = normalizeCatalogKey((w.catalogue || w.name).replace(SUB_SLASH_RE, 'no'))
            return subRe.exec(normalized)?.[1] ?? null
          }
          if (suffix !== null) {
            const direct = singleOrNull(all.filter(w => subOf(w) === suffix))
            if (direct) return [direct]
            const detail = forNum(cid, tag, `${number}no${suffix}`)
            if (detail.length === 1) {
              const w = canonical(detail[0])
              if (w && w.composerId === cid) return [w]
            }
            if (detail.length === 0) {
              if (all.length === 1) {
                return all.filter(w => w.catalogue && normalizeCatalogKey(w.catalogue) === tag + number)
              }
              return []
            }
            return []
          }
          if (refs.length <= 1) return all.filter(w => subOf(w) === null)
          if (field === 0 && prefixOwner === cid && all.length > 1) composerHints.add(cid)
          candidates.add(`${tag}.${number}`)
          return []
        }

        if (owner !== null) {
          const known = singleOrNull(fromCatalog(owner))
          if (known) {
            if (near) {
              const nearWorks = lookup(normalizeCatalogKey(`${near.name}No${near.number}`))
                .map(canonical)
                .filter((w): w is Work => w !== null && w.composerId === owner)
              if (nearWorks.length > 0 && nearWorks.every(w => w.id !== known.id)) {
                contradictions.push(range)
                continue
              }
            }
            const exactM = exactMarkAtStart()
            const songChild =
              isGenericSongSet(known.name) && exactM ? printedSongChild(text, exactM) : null
            if (songChild) {
              const [label, child] = songChild
              record(
                {
                  ...known,
                  id: `title:${owner}:${tag}${number}no${child.number}`,
                  name: label,
                  catalogue: `${prettyTag(tag)} ${number} No. ${child.number}`,
                },
                range,
              )
            } else {
              record(known, range)
            }
            continue
          }

          const family = forNum(owner, tag, number)
          const exactM = exactMarkAtStart()
          const suffix = exactM ? catalogueChild(text, exactM)?.number ?? null : null
          const familySingle = singleOrNull(family)
          const familyCanon = familySingle ? canonical(familySingle) : null
          const fullSetOnly =
            familyCanon?.catalogue != null && normalizeCatalogKey(familyCanon.catalogue) === tag + number
          if (
            (scoped !== null || prefixOwner !== null) &&
            preferredFamily(owner, tag) &&
            this.dict.composer(owner) !== null &&
            (family.length === 0 || (suffix !== null && fullSetOnly))
          ) {
            const code = `${prettyTag(tag)} ${number}${suffix !== null ? ` No. ${suffix}` : ''}`
            const printedChild = exactM ? printedSongChild(text, exactM) : null
            const label = near
              ? `${near.name} No. ${near.number}, ${code}`
              : printedChild?.[0] ?? code
            const claimId = `${tag}${number}${suffix !== null ? `no${suffix}` : ''}`
            const workId = `title:${owner}:${claimId}${near ? `:${normalizeCatalogKey(near.name)}${near.number}` : ''}`
            record(
              {
                id: workId,
                name: label,
                composerId: owner,
                genre: near?.genre ?? 'catalogue',
                catalogue: code,
              },
              range,
            )
            if (near) usedPositions.push({ start: near.start, end: near.end })
          }
        } else if (global.length === 0 && near !== null && tonalKey(text) !== null && prefixOwner === null) {
          const forms =
            near.name === 'Sonata' ? ['Sonata', 'Piano Sonata', 'Violin Sonata', 'Cello Sonata'] : [near.name]
          const candidatesByTitle = distinctRefs(
            forms.flatMap(f => lookup(normalizeCatalogKey(`${f}No${near.number}`))),
          )
          const loaded = candidatesByTitle.map(canonical).filter((w): w is Work => w !== null)
          if (loaded.length !== candidatesByTitle.length) continue
          const targetKey = tonalKey(text)
          const matches = distinctWorksById(
            loaded.filter(w => singleOrNull(fromCatalog(w.composerId))?.id === w.id && tonalKey(w.name) === targetKey),
          )
          const onlyMatch = singleOrNull(matches)
          if (onlyMatch) record(onlyMatch, range)
        } else if (global.length === 0 && near === null && tonalKey(text) !== null && prefixOwner === null) {
          const bareForm = bareFormInClause(text, range)
          const targetKey = tonalKey(text)
          if (!bareForm || !targetKey) continue
          const keyWord = tonalKeyAliasPhrase(targetKey)
          const rawRefs: AliasRef[] = []
          for (let n = 1; n <= 40; n++) {
            rawRefs.push(...lookup(normalizeCatalogKey(`${bareForm}No${n}`)))
          }
          rawRefs.push(...lookup(normalizeCatalogKey(`${bareForm}in${keyWord}${tag}${number}`)))
          const candidatesByTitle = distinctRefs(rawRefs)
          const loaded = candidatesByTitle.map(canonical).filter((w): w is Work => w !== null)
          if (loaded.length !== candidatesByTitle.length) continue
          const matches = distinctWorksById(
            loaded.filter(w => singleOrNull(fromCatalog(w.composerId))?.id === w.id && tonalKey(w.name) === targetKey),
          )
          const onlyMatch = singleOrNull(matches)
          if (onlyMatch) record(onlyMatch, range)
        }
      }

      // On an aria track, “(from <opera>)” outranks individual lyric words.
      // A shorter song with the same title is not evidence of the opera's composer.
      const excerpt = EXCERPT_SOURCE_RE.exec(text)
      const sourceKey = excerpt && normalizeCatalogKey(excerpt[1])
      if (excerpt && sourceKey && global.length === 0 && out.size === 0) {
        const key = STAGE_TITLES.get(sourceKey) ?? sourceKey
        const stage = lookup(key).map(canonical).filter((w): w is Work =>
          !!w && ['stage', 'opera'].includes(w.genre?.toLowerCase() ?? ''))
        if (stage.length === 1) record(stage[0], { start: excerpt.index, end: excerpt.index + excerpt[0].length })
        else for (const w of stage) composerHints.add(w.composerId)
      }
      for (const h of named.filter(n => n.field === field)) {
        if (excerpt && (h.start < excerpt.index || h.key !== sourceKey)) continue
        const span = { start: h.start, end: h.end }
        if (contradictions.some(c => sameClause(text, c, span))) continue
        const outComposers = [...new Set([...out.values()].map(w => w.composerId))]
        const scope =
          broadScope(field, h.start) ?? (global.length === 0 ? singleOrNull(outComposers) : null)
        if (scope === null) {
          if (
            global.length === 0 &&
            !GENERIC_GENRES.has(h.key) &&
            !AMBIGUOUS_SOLO_WORK_ALIASES.has(h.key) &&
            h.refs.every(r => r.kind !== 'composer' && r.kind !== 'performer') &&
            !GENERIC_NUMBERED_ALIAS_RE.test(h.key) &&
            !isGenericForm(h.key)
          ) {
            const unique = distinctWorksById(
              h.refs
                .filter(r => r.kind === 'work')
                .map(canonical)
                .filter((w): w is Work => w !== null),
            )
            const single = singleOrNull(unique)
            if (excerpt && single?.genre?.toLowerCase() === 'vocal') continue
            if (single && !single.id.startsWith('title:')) record(single, span)
            if (field === 0 && unique.length > 1 && unique.length === h.refs.length && h.key.length >= 10) {
              for (const w of unique) composerHints.add(w.composerId)
            }
          }
          continue
        }
        const alias = GENERIC_GENRES.has(h.key)
          ? lookup(normalizeCatalogKey(`${scope}|title|${h.key}`))
          : h.refs.filter(r => r.kind === 'work')
        const fits = distinctWorksById(
          alias.map(canonical).filter((w): w is Work => w !== null && w.composerId === scope),
        )
        const onlyFit = singleOrNull(fits)
        if (onlyFit) record(onlyFit, span)
      }

      for (const head of heads) {
        const headSpan = { start: head.start, end: head.end }
        if (contradictions.some(c => sameClause(text, c, headSpan))) continue
        if (usedPositions.some(u => u.start <= headSpan.end - 1 && u.end - 1 >= headSpan.start)) continue
        const scoped = broadScope(field, head.start)
        if (!scoped) continue
        if (this.dict.composer(scoped) === null) continue
        const ref = lookup(normalizeCatalogKey(`${head.name} No. ${head.number}`))
        const confirmed = distinctWorksById(
          ref.map(canonical).filter((w): w is Work => w !== null && w.composerId === scoped),
        )
        const onlyConfirmed = singleOrNull(confirmed)
        if (onlyConfirmed) {
          record(onlyConfirmed, headSpan)
          continue
        }
        if (head.name === 'Sonata') {
          const instrumentFits = distinctWorksById(
            ['Piano Sonata', 'Violin Sonata', 'Cello Sonata'].flatMap(inst =>
              lookup(normalizeCatalogKey(`${inst} No. ${head.number}`))
                .map(canonical)
                .filter((w): w is Work => w !== null && w.composerId === scoped),
            ),
          )
          const onlyInst = singleOrNull(instrumentFits)
          if (onlyInst) {
            record(onlyInst, headSpan)
            continue
          }
        }
        if (
          ref.some(r => canonical(r) === null) ||
          confirmed.length > 0 ||
          marks.some(m => sameClause(text, m, headSpan))
        ) {
          continue
        }
        if (global.length === 1 || composers.some(c => c.field === field && c.end <= head.start)) {
          const workId = `title:${scoped}:${head.genre}:${normalizeCatalogKey(head.name)}:${head.number}`
          record(
            {
              id: workId,
              name: `${head.name} No. ${head.number}`,
              composerId: scoped,
              genre: head.genre,
            },
            headSpan,
          )
        }
      }
    }

    return { works: [...out.values()], composerHint: singleOrNull([...composerHints]) }
  }
}
