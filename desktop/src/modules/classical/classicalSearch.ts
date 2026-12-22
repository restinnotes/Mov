// Multilingual Classical Music Search & Explore Query Expansion.
// - Builds a bidirectional equivalence index from bootstrap.json (composers, performers, works, aliases),
//   classicalMetadataPeople, classicalMetadataLanguage, and common classical work aliases missing from bootstrap.
// - Supports smart tokenization (e.g. "舒曼op13" -> ["舒曼", "op13"]), diacritic/traditional folding,
//   cross-lingual local matching ("交响练习曲", "舒曼op13", "etudes symphoniques", "symphonic etudes", "肯普夫"),
//   and bounded async query expansion for Explore online search.

import type { TrackInfo } from '@/stores/player'
import { foldUtf16String, normalizeCatalogKey } from './catalogFold.ts'
import { classicalMetadataPeople } from './metadataPeople.ts'
import { CORE_COMPOSERS_TABLE, applyMetadataLanguage } from './metadataLanguage.ts'
import type { CompiledClassicalCatalog } from './smartPlaylists.ts'
import type { ClassicalDictionary, ClassicalDisplayFields } from './types.ts'
import { extractVideoTitle } from '../playback/biliParts.ts'

export interface ClassicalSearchConcept {
  id: string
  kind: 'composer' | 'performer' | 'work'
  enName: string
  zhName: string
  catalogue?: string
  composerId?: string
  aliases: string[] // display aliases
  keys: Set<string> // normalized catalog keys
}

// High-frequency classical works & genre terms supplementing bootstrap.json
const SUPPLEMENTAL_WORK_CONCEPTS: Array<{
  id: string
  enName: string
  zhName: string
  catalogue?: string
  composerTokens?: string[]
  aliases: string[]
}> = [
  {
    id: 'sup:schumann-op13',
    enName: 'Études symphoniques',
    zhName: '交响练习曲',
    catalogue: 'Op. 13',
    composerTokens: ['schumann', '舒曼'],
    aliases: [
      'Études symphoniques',
      'Etudes symphoniques',
      'Symphonic Etudes',
      'Symphonic Studies',
      'Sinfonische Etüden',
      'Sinfonische Etuden',
      '交响练习曲',
      '交響練習曲',
      'Op. 13',
    ],
  },
  {
    id: 'sup:schumann-op17',
    enName: 'Fantasie in C major',
    zhName: 'C大调幻想曲',
    catalogue: 'Op. 17',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Fantasie in C major', 'Fantasy in C', 'C大调幻想曲', '幻想曲', 'Op. 17'],
  },
  {
    id: 'sup:schumann-op15',
    enName: 'Kinderszenen',
    zhName: '童年情景',
    catalogue: 'Op. 15',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Kinderszenen', 'Scenes from Childhood', '童年情景', '梦幻曲', 'Träumerei', 'Traumerei', 'Op. 15'],
  },
  {
    id: 'sup:schumann-op16',
    enName: 'Kreisleriana',
    zhName: '克莱斯勒偶记',
    catalogue: 'Op. 16',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Kreisleriana', '克莱斯勒偶记', 'Op. 16'],
  },
  {
    id: 'sup:schumann-op12',
    enName: 'Fantasiestücke',
    zhName: '幻想曲集',
    catalogue: 'Op. 12',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Fantasiestücke', 'Fantasiestucke', 'Fantasy Pieces', '幻想曲集', 'Op. 12'],
  },
  {
    id: 'sup:bach-bwv232',
    enName: 'Mass in B minor',
    zhName: 'B小调弥撒',
    catalogue: 'BWV 232',
    composerTokens: ['bach', '巴赫'],
    aliases: ['Mass in B minor', 'Messe in h-Moll', 'Messe h-moll', 'B小调弥撒', 'B小调弥撒曲', 'b小调弥撒', 'BWV 232'],
  },
  {
    id: 'sup:bach-bwv988',
    enName: 'Goldberg Variations',
    zhName: '哥德堡变奏曲',
    catalogue: 'BWV 988',
    composerTokens: ['bach', '巴赫'],
    aliases: ['Goldberg Variations', 'Goldberg-Variationen', '哥德堡变奏曲', '戈德堡变奏曲', 'BWV 988'],
  },
  {
    id: 'sup:bach-wtc',
    enName: 'The Well-Tempered Clavier',
    zhName: '平均律钢琴曲集',
    catalogue: 'BWV 846',
    composerTokens: ['bach', '巴赫'],
    aliases: ['Well-Tempered Clavier', 'Das Wohltemperierte Klavier', 'WTC', '平均律', '平均律钢琴曲集', '平均律键盘曲集'],
  },
  {
    id: 'sup:beethoven-op106',
    enName: 'Hammerklavier',
    zhName: '槌子键琴奏鸣曲',
    catalogue: 'Op. 106',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Hammerklavier', '槌子键琴', '第29钢琴奏鸣曲', 'Piano Sonata No. 29', 'Op. 106'],
  },
  {
    id: 'sup:beethoven-op53',
    enName: 'Waldstein',
    zhName: '华尔斯坦奏鸣曲',
    catalogue: 'Op. 53',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Waldstein', '黎明', '华尔斯坦', '瓦尔德施泰因', '第21钢琴奏鸣曲', 'Piano Sonata No. 21', 'Op. 53'],
  },
  {
    id: 'sup:beethoven-op57',
    enName: 'Appassionata',
    zhName: '热情奏鸣曲',
    catalogue: 'Op. 57',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Appassionata', '热情', '热情奏鸣曲', '第23钢琴奏鸣曲', 'Piano Sonata No. 23', 'Op. 57'],
  },
  {
    id: 'sup:beethoven-op27-2',
    enName: 'Moonlight Sonata',
    zhName: '月光奏鸣曲',
    catalogue: 'Op. 27 No. 2',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Moonlight', 'Mondschein', '月光', '月光奏鸣曲', '第14钢琴奏鸣曲', 'Piano Sonata No. 14', 'Op. 27 No. 2'],
  },
  {
    id: 'sup:beethoven-op13',
    enName: 'Pathétique',
    zhName: '悲怆奏鸣曲',
    catalogue: 'Op. 13',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Pathétique', 'Pathetique', '悲怆', '悲怆奏鸣曲', '第8钢琴奏鸣曲', 'Piano Sonata No. 8', 'Op. 13'],
  },
  {
    id: 'sup:schubert-d960',
    enName: 'Piano Sonata in B-flat major',
    zhName: '降B大调钢琴奏鸣曲',
    catalogue: 'D. 960',
    composerTokens: ['schubert', '舒伯特'],
    aliases: ['Piano Sonata No. 21', 'D. 960', 'D960', '降B大调钢琴奏鸣曲'],
  },
  {
    id: 'sup:schubert-d911',
    enName: 'Winterreise',
    zhName: '冬之旅',
    catalogue: 'D. 911',
    composerTokens: ['schubert', '舒伯特'],
    aliases: ['Winterreise', 'Winter Journey', '冬之旅', 'D. 911', 'D911'],
  },
]

const GENRE_SYNONYM_GROUPS: string[][] = [
  ['symphony', 'symphonie', 'sinfonie', '交响曲', '交响'],
  ['piano sonata', 'klaviersonate', '钢琴奏鸣曲', '钢奏'],
  ['violin sonata', 'violinsonate', '小提琴奏鸣曲', '小奏'],
  ['cello sonata', 'cellosonate', '大提琴奏鸣曲', '大奏'],
  ['piano concerto', 'klavierkonzert', '钢琴协奏曲', '钢协'],
  ['violin concerto', 'violinkonzert', '小提琴协奏曲', '小协'],
  ['cello concerto', 'cellokonzert', '大提琴协奏曲', '大协'],
  ['string quartet', 'streichquartett', '弦乐四重奏', '四重奏'],
  ['sonata', 'sonate', '奏鸣曲'],
  ['concerto', 'konzert', '协奏曲'],
  ['etude', 'etudes', 'etuden', '练习曲'],
  ['variations', 'variationen', '变奏曲'],
  ['prelude', 'preludes', 'praludium', '前奏曲'],
  ['fugue', 'fuge', '赋格'],
  ['nocturne', 'nocturnes', '夜曲'],
  ['ballade', 'ballades', '叙事曲'],
  ['scherzo', 'scherzos', '谐谑曲', '诙谐曲'],
  ['impromptu', 'impromptus', '即兴曲'],
  ['fantasie', 'fantasy', 'fantasia', '幻想曲'],
  ['mass', 'messe', '弥撒', '弥撒曲'],
  ['requiem', '安魂曲'],
  ['suite', 'suites', '组曲'],
  ['partita', 'partitas', '帕蒂塔', '古组曲'],
  ['overture', 'ouvertüre', '序曲'],
  ['waltz', 'waltzes', 'valse', '圆舞曲'],
  ['mazurka', 'mazurkas', '玛祖卡', '马祖卡'],
  ['polonaise', 'polonaises', '波兰舞曲'],
  ['intermezzo', 'intermezzi', '间奏曲'],
  ['rhapsody', 'rhapsodie', '狂想曲'],
  ['chaconne', '恰空'],
  ['cantata', 'kantate', '康塔塔'],
  ['passion', '受难曲'],
]

const CATALOGUE_TOKEN_RE = /^(bwv|op|kv|k|d|hob|rv|woo|wab|s|hwv|twv|wq|mwv|sz|trv|fp|l)\.?\s*(\d+[a-z]?)$/iu

function isHanText(s: string): boolean {
  return /[\u3400-\u9fff]/.test(s)
}

function splitSmartTokens(raw: string): string[] {
  const folded = foldUtf16String(raw).trim()
  if (!folded) return []
  // Insert spaces between Han <-> Latin/Digits and before catalogue prefixes like 舒曼op13 / 巴赫bwv232
  const spaced = folded
    .replace(/([\u3400-\u9fff])([a-z0-9])/giu, '$1 $2')
    .replace(/([a-z0-9])([\u3400-\u9fff])/giu, '$1 $2')
    .replace(/\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv)\.\s*(\d)/giu, '$1 $2')
    .replace(/\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv)(\d)/giu, '$1 $2')
    .replace(/[，,、；;：:·•/\\|()（）\[\]【】《》「」"'`]+/gu, ' ')
    .trim()

  const rawParts = spaced.split(/\s+/).filter(Boolean)
  // Re-glue catalogue prefix + number (e.g. ["op", "13"] -> ["op 13"])
  const merged: string[] = []
  for (let i = 0; i < rawParts.length; i++) {
    const cur = rawParts[i]
    const next = rawParts[i + 1]
    if (
      next &&
      /^(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|no|nr)$/i.test(cur) &&
      /^\d+[a-z]?$/i.test(next)
    ) {
      merged.push(`${cur} ${next}`)
      i += 1
    } else {
      merged.push(cur)
    }
  }
  return merged
}

export interface ClassicalSearchIndex {
  conceptsByKey: Map<string, ClassicalSearchConcept[]>
  conceptsById: Map<string, ClassicalSearchConcept>
  genreSynonyms: Map<string, string[]>
  allConcepts: ClassicalSearchConcept[]
  dictionary: ClassicalDictionary | null
}

const indexCache = new WeakMap<CompiledClassicalCatalog, ClassicalSearchIndex>()
let fallbackIndex: ClassicalSearchIndex | null = null

function addConceptToMap(map: Map<string, ClassicalSearchConcept[]>, key: string, concept: ClassicalSearchConcept) {
  if (!key || key.length < 2) return
  let list = map.get(key)
  if (!list) {
    list = []
    map.set(key, list)
  }
  if (!list.includes(concept)) list.push(concept)
}

export function getClassicalSearchIndex(compiled: CompiledClassicalCatalog | null): ClassicalSearchIndex {
  if (compiled) {
    const cached = indexCache.get(compiled)
    if (cached) return cached
  } else if (fallbackIndex) {
    return fallbackIndex
  }

  const conceptsByKey = new Map<string, ClassicalSearchConcept[]>()
  const conceptsById = new Map<string, ClassicalSearchConcept>()
  const allConcepts: ClassicalSearchConcept[] = []

  const registerConcept = (concept: ClassicalSearchConcept) => {
    conceptsById.set(concept.id, concept)
    allConcepts.push(concept)
    for (const a of concept.aliases) {
      const k = normalizeCatalogKey(a)
      if (k) {
        concept.keys.add(k)
        addConceptToMap(conceptsByKey, k, concept)
      }
    }
    if (concept.catalogue) {
      const ck = normalizeCatalogKey(concept.catalogue)
      if (ck) {
        concept.keys.add(ck)
        // Catalogue alone can be ambiguous across composers (Op. 13 = Beethoven OR Schumann),
        // so store it on concept.keys but only index unambiguous catalogues (BWV/K/KV/D/RV/WAB/Hob) globally.
        if (/^(bwv|kv|hob|rv|wab|woo)\d+/i.test(ck)) {
          addConceptToMap(conceptsByKey, ck, concept)
        }
      }
    }
  }

  // 1. Load bootstrap.json composers, performers, works, and aliases
  if (compiled?.raw) {
    const raw = compiled.raw
    const aliasByEntity = new Map<string, string[]>()
    for (const [aliasText, refs] of Object.entries(raw.alias || {})) {
      const name = aliasText.trim()
      if (!name || !Array.isArray(refs)) continue
      for (const ref of refs) {
        const eid = ref?.id
        if (!eid) continue
        let list = aliasByEntity.get(eid)
        if (!list) {
          list = []
          aliasByEntity.set(eid, list)
        }
        list.push(name)
      }
    }

    for (const c of Object.values(raw.composer || {})) {
      const aliases = Array.from(new Set([c.name, ...(aliasByEntity.get(c.id) || [])].filter(Boolean)))
      const zhName = aliases.find(isHanText) || c.name
      const surname = c.name.trim().split(/\s+/).pop() || ''
      if (surname.length >= 4 && !aliases.includes(surname)) aliases.push(surname)
      registerConcept({
        id: c.id,
        kind: 'composer',
        enName: c.name,
        zhName,
        aliases,
        keys: new Set(),
      })
    }

    for (const p of Object.values(raw.performer || {})) {
      const aliases = Array.from(new Set([p.name, ...(aliasByEntity.get(p.id) || [])].filter(Boolean)))
      const zhName = aliases.find(isHanText) || p.name
      const surname = p.name.trim().split(/\s+/).pop() || ''
      if (surname.length >= 4 && !aliases.includes(surname)) aliases.push(surname)
      registerConcept({
        id: p.id,
        kind: 'performer',
        enName: p.name,
        zhName,
        aliases,
        keys: new Set(),
      })
    }

    for (const w of Object.values(raw.work || {})) {
      const aliases = Array.from(new Set([w.name, ...(aliasByEntity.get(w.id) || [])].filter(Boolean)))
      const zhName = aliases.find(isHanText) || w.name
      registerConcept({
        id: w.id,
        kind: 'work',
        enName: w.name,
        zhName,
        catalogue: w.catalog || undefined,
        composerId: w.composer_id || undefined,
        aliases,
        keys: new Set(),
      })
    }
  }

  // 2. Merge CORE_COMPOSERS_TABLE & classicalMetadataPeople (ensuring ZH/TW/EN composer & performer spellings always link)
  const mergePeopleTable = (table: string, defaultKind: 'composer' | 'performer') => {
    for (const line of table.split(/\r?\n/)) {
      const names = line.split('|').map(s => s.trim()).filter(Boolean)
      if (names.length < 2) continue
      const enName = names[0]
      const enKey = normalizeCatalogKey(enName)
      const zhName = names.find(isHanText) || enName
      const existing = conceptsByKey.get(enKey)?.find(c => c.kind === defaultKind)
        || conceptsByKey.get(enKey)?.[0]
      if (existing) {
        if (!isHanText(existing.zhName) && isHanText(zhName)) existing.zhName = zhName
        for (const n of names) {
          if (!existing.aliases.includes(n)) existing.aliases.push(n)
          const k = normalizeCatalogKey(n)
          if (k) {
            existing.keys.add(k)
            addConceptToMap(conceptsByKey, k, existing)
          }
        }
      } else {
        const aliases = [...names]
        const surname = enName.split(/\s+/).pop() || ''
        if (surname.length >= 4 && !aliases.includes(surname)) aliases.push(surname)
        registerConcept({
          id: `${defaultKind}:${enKey}`,
          kind: defaultKind,
          enName,
          zhName,
          aliases,
          keys: new Set(),
        })
      }
    }
  }
  mergePeopleTable(CORE_COMPOSERS_TABLE, 'composer')
  mergePeopleTable(classicalMetadataPeople, 'performer')

  // 3. Register supplemental famous classical works
  for (const sw of SUPPLEMENTAL_WORK_CONCEPTS) {
    let composerId: string | undefined
    for (const ct of sw.composerTokens || []) {
      const hit = conceptsByKey.get(normalizeCatalogKey(ct))?.find(c => c.kind === 'composer')
      if (hit) {
        composerId = hit.id
        break
      }
    }
    registerConcept({
      id: sw.id,
      kind: 'work',
      enName: sw.enName,
      zhName: sw.zhName,
      catalogue: sw.catalogue,
      composerId,
      aliases: sw.aliases,
      keys: new Set(),
    })
  }

  // 4. Build genre synonym map
  const genreSynonyms = new Map<string, string[]>()
  for (const group of GENRE_SYNONYM_GROUPS) {
    const normKeys = Array.from(new Set(group.map(normalizeCatalogKey).filter(Boolean)))
    for (const k of normKeys) {
      genreSynonyms.set(k, normKeys)
    }
  }

  const built: ClassicalSearchIndex = {
    conceptsByKey,
    conceptsById,
    genreSynonyms,
    allConcepts,
    dictionary: compiled?.dictionary ?? null,
  }
  if (compiled) indexCache.set(compiled, built)
  else fallbackIndex = built
  return built
}

function lookupExactConcepts(token: string, index: ClassicalSearchIndex): ClassicalSearchConcept[] {
  const key = normalizeCatalogKey(token)
  if (!key || key.length < 2) return []
  const direct = index.conceptsByKey.get(key)
  if (direct?.length) return direct

  // Fall back to full offline catalog dictionary (18.6k composers, 62k performers, 25k works, 165k aliases)
  if (index.dictionary && index.dictionary.possible(key)) {
    const refs = index.dictionary.alias(key)
    if (refs.length > 0) {
      const fromDict: ClassicalSearchConcept[] = []
      const seen = new Set<string>()
      for (const ref of refs) {
        if (seen.has(`${ref.kind}:${ref.id}`)) continue
        seen.add(`${ref.kind}:${ref.id}`)
        if (ref.kind === 'composer') {
          const c = index.dictionary.composer(ref.id)
          if (c) {
            const keys = new Set([key, normalizeCatalogKey(c.name)].filter(Boolean))
            fromDict.push({
              id: c.id,
              kind: 'composer',
              enName: c.name,
              zhName: isHanText(token) ? token : c.name,
              aliases: [c.name, token],
              keys,
            })
          }
        } else if (ref.kind === 'performer') {
          const p = index.dictionary.performer(ref.id)
          if (p) {
            const keys = new Set([key, normalizeCatalogKey(p.name)].filter(Boolean))
            fromDict.push({
              id: p.id,
              kind: 'performer',
              enName: p.name,
              zhName: isHanText(token) ? token : p.name,
              aliases: [p.name, token],
              keys,
            })
          }
        } else if (ref.kind === 'work') {
          const w = index.dictionary.work(ref.id)
          if (w) {
            const keys = new Set([key, normalizeCatalogKey(w.name)].filter(Boolean))
            fromDict.push({
              id: w.id,
              kind: 'work',
              enName: w.name,
              zhName: isHanText(token) ? token : w.name,
              catalogue: w.catalogue || undefined,
              composerId: w.composerId || undefined,
              aliases: [w.name, token],
              keys,
            })
          }
        }
        if (fromDict.length >= 6) break
      }
      if (fromDict.length > 0) return fromDict
    }
  }
  return []
}

function findConceptsForToken(token: string, index: ClassicalSearchIndex): ClassicalSearchConcept[] {
  const exact = lookupExactConcepts(token, index)
  if (exact.length) return exact
  const key = normalizeCatalogKey(token)
  if (!key || key.length < 2) return []

  // Partial match for longer tokens (e.g. "交响练习" matching "交响练习曲", "symphoniqu" matching "etudessymphoniques")
  if (key.length >= 3) {
    const hits: ClassicalSearchConcept[] = []
    for (const c of index.allConcepts) {
      for (const ck of c.keys) {
        if (ck.includes(key) || (key.length >= 5 && key.includes(ck) && ck.length >= 4)) {
          hits.push(c)
          break
        }
      }
      if (hits.length >= 6) break
    }
    return hits
  }
  return []
}

function tokenEquivalenceKeys(
  token: string,
  allQueryTokens: string[],
  index: ClassicalSearchIndex,
): string[] {
  const key = normalizeCatalogKey(token)
  if (!key) return []
  const out = new Set<string>([key])

  // Catalogue normalization (e.g. "op 13" / "op13" -> "op13", plus matching works if composer is in query!)
  const catMatch = token.match(CATALOGUE_TOKEN_RE)
  if (catMatch) {
    const catKey = normalizeCatalogKey(`${catMatch[1]}${catMatch[2]}`)
    out.add(catKey)
    // If another query token identifies a composer (e.g. "舒曼" + "op13"), include that composer's work aliases!
    const queryComposerIds = new Set<string>()
    for (const qt of allQueryTokens) {
      if (qt === token) continue
      for (const c of findConceptsForToken(qt, index)) {
        if (c.kind === 'composer') queryComposerIds.add(c.id)
      }
    }
    if (queryComposerIds.size > 0) {
      for (const c of index.allConcepts) {
        if (c.kind === 'work' && c.composerId && queryComposerIds.has(c.composerId) && c.catalogue) {
          if (normalizeCatalogKey(c.catalogue) === catKey) {
            for (const wk of c.keys) out.add(wk)
          }
        }
      }
    }
  }

  // Genre synonyms
  const genreHit = index.genreSynonyms.get(key)
  if (genreHit) {
    for (const g of genreHit) out.add(g)
  }

  // Concept aliases (composer / performer / work across EN / ZH / DE / FR)
  const concepts = findConceptsForToken(token, index)
  for (const c of concepts) {
    for (const ck of c.keys) {
      if (ck.length >= 2) out.add(ck)
    }
    if (c.catalogue) {
      const ck = normalizeCatalogKey(c.catalogue)
      if (ck) out.add(ck)
    }
  }

  return Array.from(out)
}

/**
 * Matches a user search query against a track using multilingual classical normalization:
 * - "交响练习曲", "舒曼op13", "etudes symphoniques", "symphonic etudes", "肯普夫" all match!
 * - Also preserves plain substring & folded-text matching for non-classical tracks.
 */
export function matchesClassicalTrackQuery(
  rawQuery: string,
  track: TrackInfo,
  display: ClassicalDisplayFields | null,
  compiled: CompiledClassicalCatalog | null,
  extraTexts: Array<string | null | undefined> = [],
): boolean {
  const trimmed = rawQuery.trim()
  if (!trimmed) return true

  const enDisplay = display ? applyMetadataLanguage(display, 'en') : null
  const zhDisplay = display ? applyMetadataLanguage(display, 'zh') : null
  const parentTitle = extractVideoTitle(track)

  const haystackParts = [
    track.title,
    track.artist,
    track.album,
    parentTitle !== track.title ? parentTitle : '',
    display?.composer,
    display?.headline,
    display?.catalogue,
    display?.performer,
    display?.recordingDate,
    display?.note,
    enDisplay?.composer,
    enDisplay?.headline,
    enDisplay?.performer,
    zhDisplay?.composer,
    zhDisplay?.headline,
    zhDisplay?.performer,
    ...extraTexts,
  ].filter((s): s is string => Boolean(s && s.trim()))

  const joinedNorm = normalizeCatalogKey(haystackParts.join(' '))
  const wholeQueryNorm = normalizeCatalogKey(trimmed)
  if (wholeQueryNorm && joinedNorm.includes(wholeQueryNorm)) return true

  const tokens = splitSmartTokens(trimmed)
  if (tokens.length === 0) return true

  const index = getClassicalSearchIndex(compiled)

  // Also check if the ENTIRE query (or consecutive bigrams like "etudes symphoniques") maps to a known work concept
  if (tokens.length >= 2) {
    const wholeConcepts = findConceptsForToken(trimmed, index)
    if (wholeConcepts.length > 0) {
      for (const c of wholeConcepts) {
        let matchedWork = false
        for (const k of c.keys) {
          if (k.length >= 2 && joinedNorm.includes(k)) {
            matchedWork = true
            break
          }
        }
        if (matchedWork) return true
      }
    }
  }

  // Every token must match at least one of its cross-lingual equivalents in the track haystack
  for (const token of tokens) {
    const eqKeys = tokenEquivalenceKeys(token, tokens, index)
    const hit = eqKeys.some(k => k.length >= 1 && joinedNorm.includes(k))
    if (!hit) return false
  }
  return true
}

/**
 * Expands an Explore online search query into 1..3 complementary high-signal multilingual queries.
 * Example:
 *  - "舒曼 op13" -> ["舒曼 op13", "Schumann Études symphoniques Op. 13", "舒曼 交响练习曲 Op. 13"]
 *  - "肯普夫 交响练习曲" -> ["肯普夫 交响练习曲", "Wilhelm Kempff Schumann Études symphoniques Op. 13"]
 *  - Non-classical query -> [original] (zero extra API calls!)
 */
export function expandExploreClassicalQueries(
  rawQuery: string,
  compiled: CompiledClassicalCatalog | null,
  maxQueries = 3,
): string[] {
  const original = rawQuery.trim()
  if (!original) return []
  const tokens = splitSmartTokens(original)
  if (tokens.length === 0) return [original]

  const index = getClassicalSearchIndex(compiled)

  let matchedComposer: ClassicalSearchConcept | null = null
  let matchedPerformer: ClassicalSearchConcept | null = null
  let matchedWork: ClassicalSearchConcept | null = null
  let matchedCatalogue = ''
  const unmatchedTokens: string[] = []

  // First try whole-phrase work match (e.g. "etudes symphoniques", "mass in b minor", "goldberg variations")
  const wholeHit = lookupExactConcepts(original, index).find(c => c.kind === 'work')
  if (wholeHit) {
    matchedWork = wholeHit
    if (wholeHit.catalogue) matchedCatalogue = wholeHit.catalogue
    if (wholeHit.composerId) {
      matchedComposer = index.conceptsById.get(wholeHit.composerId) ?? null
    }
  }

  // Match individual tokens & consecutive bigrams (skip if wholeHit already consumed the entire query)
  for (let i = 0; !wholeHit && i < tokens.length; i++) {
    const tok = tokens[i]
    const catMatch = tok.match(CATALOGUE_TOKEN_RE)
    if (catMatch) {
      const prefix = catMatch[1].toLowerCase() === 'op' ? 'Op.' : catMatch[1].toUpperCase()
      matchedCatalogue = `${prefix} ${catMatch[2]}`
      continue
    }

    // Try bigram first (e.g. "etudes symphoniques", "piano sonata")
    if (i + 1 < tokens.length) {
      const bigram = `${tok} ${tokens[i + 1]}`
      const biHits = lookupExactConcepts(bigram, index)
      if (biHits.length) {
        const w = biHits.find(c => c.kind === 'work')
        const p = biHits.find(c => c.kind === 'performer')
        const c = biHits.find(c => c.kind === 'composer')
        if (w && !matchedWork) {
          matchedWork = w
          if (!matchedCatalogue && w.catalogue) matchedCatalogue = w.catalogue
          if (!matchedComposer && w.composerId) matchedComposer = index.conceptsById.get(w.composerId) ?? null
          i += 1
          continue
        }
        if (p && !matchedPerformer) { matchedPerformer = p; i += 1; continue }
        if (c && !matchedComposer) { matchedComposer = c; i += 1; continue }
      }
    }

    const hits = lookupExactConcepts(tok, index)
    if (hits.length) {
      const w = hits.find(c => c.kind === 'work')
      const c = hits.find(c => c.kind === 'composer')
      const p = hits.find(c => c.kind === 'performer')
      if (w && !matchedWork) {
        matchedWork = w
        if (!matchedCatalogue && w.catalogue) matchedCatalogue = w.catalogue
        if (!matchedComposer && w.composerId) matchedComposer = index.conceptsById.get(w.composerId) ?? null
        continue
      }
      if (c && !matchedComposer) { matchedComposer = c; continue }
      if (p && !matchedPerformer) { matchedPerformer = p; continue }
    }

    unmatchedTokens.push(tok)
  }

  // If we have composer + catalogue (e.g. "舒曼" + "Op. 13"), resolve the canonical work!
  if (matchedComposer && matchedCatalogue && !matchedWork) {
    const catKey = normalizeCatalogKey(matchedCatalogue)
    const workHit = index.allConcepts.find(
      c => c.kind === 'work' && c.composerId === matchedComposer!.id && c.catalogue && normalizeCatalogKey(c.catalogue) === catKey,
    )
    if (workHit) matchedWork = workHit
  }

  // Not a classical query -> no expansion
  if (!matchedComposer && !matchedPerformer && !matchedWork && !matchedCatalogue) {
    return [original]
  }

  const isSinglePersonOnly = !matchedWork && !matchedCatalogue && unmatchedTokens.length === 0 && (
    (matchedComposer && !matchedPerformer) || (!matchedComposer && matchedPerformer)
  )
  const composerEnTerm = matchedComposer
    ? (isSinglePersonOnly ? matchedComposer.enName : (matchedComposer.enName.split(/\s+/).pop() || matchedComposer.enName))
    : ''
  const composerZhTerm = matchedComposer ? matchedComposer.zhName : ''
  const performerEnTerm = matchedPerformer
    ? (isSinglePersonOnly ? matchedPerformer.enName : (matchedPerformer.enName.split(/\s+/).pop() || matchedPerformer.enName))
    : ''
  const performerZhTerm = matchedPerformer ? matchedPerformer.zhName : ''

  const workEn = matchedWork
    ? matchedWork.enName
      .normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '')
    : ''
  const workZh = matchedWork && isHanText(matchedWork.zhName) ? matchedWork.zhName : ''

  const extraTail = unmatchedTokens.filter(t => !/^no\.?\s*\d+$/i.test(t)).join(' ')
  const enVariant = [composerEnTerm, workEn, matchedCatalogue, performerEnTerm, extraTail]
    .filter(Boolean)
    .join(' ')
    .replace(/\s+/g, ' ')
    .trim()

  // 仅在输入的是单人中文名（如「富特文格勒」）时只扩展精准外文全名「Wilhelm Furtwängler」，
  // 不重复生成易产生噪声结果的中文异译/无点全名
  const zhVariant = isSinglePersonOnly && isHanText(original)
    ? ''
    : [composerZhTerm, workZh, matchedCatalogue, performerZhTerm]
      .filter(Boolean)
      .join(' ')
      .replace(/\s+/g, ' ')
      .trim()

  const candidates: string[] = [original]
  const origIsHan = isHanText(original)
  // Order complementary variants: cross-language first, then enriched same-language
  const ordered = origIsHan ? [enVariant, zhVariant] : [zhVariant, enVariant]
  const seen = new Set<string>([normalizeCatalogKey(original)])

  for (const cand of ordered) {
    const norm = normalizeCatalogKey(cand)
    if (!norm || seen.has(norm)) continue
    seen.add(norm)
    candidates.push(cand)
    if (candidates.length >= maxQueries) break
  }

  return candidates
}
