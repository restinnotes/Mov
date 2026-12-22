// Exact TypeScript port of Android core/classical/catalog/ClassicalMetadataLanguage.kt.

import { normalizeCatalogKey } from './catalogFold.ts'
import { findAllMatches, findFirstMatch, matchEntire } from './classicalTitleText.ts'
import { classicalMetadataPeople } from './metadataPeople.ts'
import type { ClassicalDisplayFields, ClassicalMetadataLanguage } from './types.ts'

interface LocalizedName {
  en: string
  zh: string
}

function inLang(name: LocalizedName, language: ClassicalMetadataLanguage): string {
  return language === 'zh' ? name.zh : name.en
}

function buildNameIndex(table: string): Map<string, LocalizedName> {
  const candidates = new Map<string, Map<string, LocalizedName>>()
  for (const rawLine of table.split('\n')) {
    const line = rawLine.trim()
    if (!line) continue
    const names = line.split('|')
    if (names.length < 2) continue
    const display: LocalizedName = { en: names[0], zh: names[1] }
    const displayKey = `${display.en}|${display.zh}`
    for (const alias of names) {
      const k = normalizeCatalogKey(alias)
      if (!k) continue
      let set = candidates.get(k)
      if (!set) {
        set = new Map()
        candidates.set(k, set)
      }
      set.set(displayKey, display)
    }
  }
  const result = new Map<string, LocalizedName>()
  for (const [k, set] of candidates.entries()) {
    if (set.size === 1) result.set(k, [...set.values()][0])
  }
  return result
}

export const CORE_COMPOSERS_TABLE = `
Johann Sebastian Bach|约翰·塞巴斯蒂安·巴赫|Bach|J. S. Bach|巴赫
Ludwig van Beethoven|路德维希·范·贝多芬|Beethoven|贝多芬
Johannes Brahms|约翰内斯·勃拉姆斯|Brahms|勃拉姆斯|布拉姆斯
Wolfgang Amadeus Mozart|沃尔夫冈·阿马德乌斯·莫扎特|Mozart|莫扎特|莫札特
Franz Schubert|弗朗茨·舒伯特|Schubert|舒伯特
Robert Schumann|罗伯特·舒曼|Schumann|舒曼
Frédéric Chopin|弗雷德里克·肖邦|Chopin|肖邦
Joseph Haydn|约瑟夫·海顿|Haydn|海顿
Michael Haydn|米夏埃尔·海顿|J. M. Haydn|J.M.海顿|迈克尔·海顿
George Frideric Handel|乔治·弗里德里希·亨德尔|Handel|Händel|亨德尔
Franz Liszt|弗朗茨·李斯特|Liszt|李斯特
Richard Wagner|理查德·瓦格纳|Wagner|瓦格纳|華格納
Gustav Mahler|古斯塔夫·马勒|Mahler|马勒
Claude Debussy|克洛德·德彪西|Debussy|德彪西
Maurice Ravel|莫里斯·拉威尔|Ravel|拉威尔
Pyotr Ilyich Tchaikovsky|彼得·伊里奇·柴可夫斯基|Tchaikovsky|柴可夫斯基
Sergei Rachmaninoff|谢尔盖·拉赫玛尼诺夫|Rachmaninoff|Rachmaninov|拉赫玛尼诺夫
Jean Sibelius|让·西贝柳斯|Sibelius|西贝柳斯
Antonio Vivaldi|安东尼奥·维瓦尔第|Vivaldi|维瓦尔第
Anton Bruckner|安东·布鲁克纳|Bruckner|布鲁克纳
Antonín Dvořák|安东宁·德沃夏克|Dvořák|德沃夏克
Edvard Grieg|爱德华·格里格|Grieg|格里格
Sergei Prokofiev|谢尔盖·普罗科菲耶夫|Prokofiev|普罗科菲耶夫
Dmitri Shostakovich|德米特里·肖斯塔科维奇|Shostakovich|肖斯塔科维奇
`.trim()

let cachedPeople: Map<string, LocalizedName> | null = null
let cachedComposers: Map<string, LocalizedName> | null = null

function getPeople(): Map<string, LocalizedName> {
  if (!cachedPeople) cachedPeople = buildNameIndex(classicalMetadataPeople)
  return cachedPeople
}

function getComposers(): Map<string, LocalizedName> {
  if (!cachedComposers) {
    const core = buildNameIndex(CORE_COMPOSERS_TABLE)
    const people = getPeople()
    // Kotlin: index(core) + people -> people overwrites colliding keys, preserving core keys
    const merged = new Map<string, LocalizedName>(core)
    for (const [k, v] of people.entries()) merged.set(k, v)
    cachedComposers = merged
  }
  return cachedComposers
}

const NUMBERED_TITLE_RE =
  /^(Piano Sonata|Violin Sonata|Cello Sonata|Keyboard Concerto|Piano Concerto|Violin Concerto|Cello Concerto|Symphony|String Quartet|Piano Trio|Brandenburg Concerto|English Suite|French Suite)\s*(?:no\.?\s*(\d{1,3}))?(?:\s+in\s+([A-G])(?:\s+(flat|sharp))?\s+(major|minor))?(?:\s+["“]([^"”]+)["”])?$/iu

const CHINESE_NUMBERED_TITLE_RE =
  /^(?:(升|降)?([A-Ga-g])\s*([大小])调\s*)?(?:第\s*([0-9一二三四五六七八九十百零〇]{1,5})\s*(?:号|首)?)?(钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|键盘协奏曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响曲|弦乐四重奏|钢琴三重奏|勃兰登堡协奏曲|英国组曲|法国组曲)(?:\s*[「《“]([^」》”]+)[」》”])?$/u

const GENRES: LocalizedName[] = [
  { en: 'Piano Sonata', zh: '钢琴奏鸣曲' },
  { en: 'Violin Sonata', zh: '小提琴奏鸣曲' },
  { en: 'Cello Sonata', zh: '大提琴奏鸣曲' },
  { en: 'Keyboard Concerto', zh: '键盘协奏曲' },
  { en: 'Piano Concerto', zh: '钢琴协奏曲' },
  { en: 'Violin Concerto', zh: '小提琴协奏曲' },
  { en: 'Cello Concerto', zh: '大提琴协奏曲' },
  { en: 'Symphony', zh: '交响曲' },
  { en: 'String Quartet', zh: '弦乐四重奏' },
  { en: 'Piano Trio', zh: '钢琴三重奏' },
  { en: 'Brandenburg Concerto', zh: '勃兰登堡协奏曲' },
  { en: 'English Suite', zh: '英国组曲' },
  { en: 'French Suite', zh: '法国组曲' },
]

const NICKNAMES: LocalizedName[] = [
  { en: 'Choral', zh: '合唱' },
  { en: 'Unfinished', zh: '未完成' },
  { en: 'Pathétique', zh: '悲怆' },
  { en: 'Moonlight', zh: '月光' },
  { en: 'Appassionata', zh: '热情' },
  { en: 'Waldstein', zh: '华尔斯坦' },
  { en: 'Hammerklavier', zh: '槌子键琴' },
  { en: 'Quasi una fantasia', zh: '犹如幻想曲' },
]

const STANDARD_TITLES: LocalizedName[] = [
  { en: 'Requiem', zh: '安魂曲' },
  { en: 'Requiem in D minor', zh: 'D 小调安魂曲' },
  { en: 'Mass in B minor', zh: 'B 小调弥撒' },
  { en: 'St Matthew Passion', zh: '马太受难曲' },
  { en: 'Well-Tempered Clavier', zh: '平均律键盘曲集' },
  { en: 'Goldberg Variations', zh: '哥德堡变奏曲' },
  { en: 'Diabelli Variations', zh: '迪亚贝利变奏曲' },
  { en: 'Fantasia in G minor', zh: 'G 小调幻想曲' },
  { en: 'Barcarolle', zh: '船歌' },
  { en: 'Ballade', zh: '叙事曲' },
  { en: 'Nocturne', zh: '夜曲' },
  { en: 'Le carnaval des animaux', zh: '动物狂欢节' },
  { en: 'Carnaval', zh: '狂欢节' },
]

const EXACT_TITLES = new Map<string, LocalizedName>()
for (const item of STANDARD_TITLES) {
  EXACT_TITLES.set(normalizeCatalogKey(item.en), item)
  EXACT_TITLES.set(normalizeCatalogKey(item.zh), item)
}

const QUALIFIER_RE =
  /\s+(?=(?:\d{1,2}(?:st|nd|rd|th)\s+mvt\.?|mvt\.?|movement|arr\.?|live|现场|紙帶|纸带|广播录音|\([上中下]\)|（[上中下]）)(?:\s|$|[.:：]))/iu
const PERFORMER_SEPARATOR_RE = /[,，、]\s*|\s+[/／·]\s+/gu
const ROLE_RE = /\s*(?:指[挥揮]|[弹彈]奏|演[奏唱]|\s+conducting|\s+conductor)$/iu

const CHINESE_DIGITS = '零一二三四五六七八九'

function chineseOrdinal(num: number): string {
  if (num >= 1 && num <= 9) return CHINESE_DIGITS[num]
  if (num >= 10 && num <= 99) {
    let out = ''
    if (num >= 20) out += CHINESE_DIGITS[Math.floor(num / 10)]
    out += '十'
    if (num % 10 > 0) out += CHINESE_DIGITS[num % 10]
    return out
  }
  return String(num)
}

function arabicOrdinal(raw: string): number | null {
  if (/^\d+$/.test(raw)) {
    const n = Number(raw)
    return n >= 1 && n <= 999 ? n : null
  }
  for (let i = 1; i <= 99; i++) {
    if (chineseOrdinal(i) === raw) return i
  }
  return null
}

function localizeTitle(value: string, language: ClassicalMetadataLanguage): string {
  const exact = EXACT_TITLES.get(normalizeCatalogKey(value))
  if (exact) return inLang(exact, language)

  if (language === 'zh') {
    const m = matchEntire(NUMBERED_TITLE_RE, value)
    if (!m) return value
    const genre = GENRES.find(g => normalizeCatalogKey(g.en) === normalizeCatalogKey(m.groups[0] || ''))
    if (!genre) return value
    const n = m.groups[1] && /^\d+$/.test(m.groups[1]) ? Number(m.groups[1]) : null
    const pitch = (m.groups[2] || '').toUpperCase()
    const rawAcc = (m.groups[3] || '').toLowerCase()
    const accidental = rawAcc === 'flat' ? '降' : rawAcc === 'sharp' ? '升' : ''
    const mode = (m.groups[4] || '').toLowerCase() === 'major' ? '大' : '小'
    const nick = m.groups[5]?.trim() || null
    let out = ''
    if (pitch) out += `${accidental}${pitch} ${mode}调`
    if (n !== null) out += `第${chineseOrdinal(n)}`
    out += genre.zh
    if (nick) {
      const nickZh = NICKNAMES.find(x => normalizeCatalogKey(x.en) === normalizeCatalogKey(nick))?.zh ?? nick
      out += `「${nickZh}」`
    }
    return out
  }

  const m = matchEntire(CHINESE_NUMBERED_TITLE_RE, value)
  if (!m) return value
  const genre = GENRES.find(g => normalizeCatalogKey(g.zh) === normalizeCatalogKey(m.groups[4] || ''))
  if (!genre) return value
  const ordinal = m.groups[3] || ''
  const num = ordinal ? arabicOrdinal(ordinal) : null
  if (ordinal && num === null) return value
  const englishAccidental = m.groups[0] === '降' ? ' flat' : m.groups[0] === '升' ? ' sharp' : ''
  const pitch = (m.groups[1] || '').toUpperCase()
  const mode = m.groups[2] === '大' ? 'major' : 'minor'
  const nick = m.groups[5]?.trim() || null
  let out = genre.en
  if (num !== null) out += ` No. ${num}`
  if (pitch) out += ` in ${pitch}${englishAccidental} ${mode}`
  if (nick) {
    const nickEn = NICKNAMES.find(x => normalizeCatalogKey(x.zh) === normalizeCatalogKey(nick))?.en ?? nick
    out += ` “${nickEn}”`
  }
  return out
}

function localizeCredit(value: string, language: ClassicalMetadataLanguage): string {
  const suffix = findFirstMatch(ROLE_RE, value)
  const bare = suffix ? value.slice(0, suffix.start) : value
  const translation = getPeople().get(normalizeCatalogKey(bare))
  if (!translation) return value
  return inLang(translation, language) + (suffix ? suffix.value : '')
}

export function applyMetadataLanguage(
  fields: ClassicalDisplayFields,
  language: ClassicalMetadataLanguage | null | undefined,
): ClassicalDisplayFields {
  if (!language || fields.level === 'ORIGINAL') return fields
  const split = findFirstMatch(QUALIFIER_RE, fields.headline)
  const work = split
    ? localizeTitle(fields.headline.slice(0, split.start), language) + fields.headline.slice(split.start)
    : localizeTitle(fields.headline, language)

  const composer = fields.composer
    ? (() => {
        const hit = getComposers().get(normalizeCatalogKey(fields.composer))
        return hit ? inLang(hit, language) : fields.composer
      })()
    : null

  const performer = fields.performer
    ? (() => {
        const credit = fields.performer
        const splits = findAllMatches(PERFORMER_SEPARATOR_RE, credit)
        if (splits.length === 0) return localizeCredit(credit, language)
        let out = ''
        let start = 0
        for (const sp of splits) {
          out += localizeCredit(credit.slice(start, sp.start), language)
          out += sp.value
          start = sp.end
        }
        out += localizeCredit(credit.slice(start), language)
        return out
      })()
    : null

  return {
    ...fields,
    headline: work,
    composer,
    performer,
  }
}

export function localizeEntityName(name: string, language: ClassicalMetadataLanguage): string {
  if (!name) return name
  const hit = getComposers().get(normalizeCatalogKey(name))
  return hit ? inLang(hit, language) : name
}
