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
Joseph Haydn|约瑟夫·海顿|Haydn|海顿|約瑟夫·海頓
Michael Haydn|米夏埃尔·海顿|J. M. Haydn|J.M.海顿|迈克尔·海顿
George Frideric Handel|乔治·弗里德里希·亨德尔|Handel|Händel|亨德尔
Franz Liszt|弗朗茨·李斯特|Liszt|李斯特
Richard Wagner|理查德·瓦格纳|Wagner|瓦格纳|華格納|理查·華格納
Gustav Mahler|古斯塔夫·马勒|Mahler|马勒|古斯塔夫·馬勒
Claude Debussy|克洛德·德彪西|Debussy|德彪西
Maurice Ravel|莫里斯·拉威尔|Ravel|拉威尔|莫里斯·拉威爾
Pyotr Ilyich Tchaikovsky|彼得·伊里奇·柴可夫斯基|Tchaikovsky|柴可夫斯基
Sergei Rachmaninoff|谢尔盖·拉赫玛尼诺夫|Rachmaninoff|Rachmaninov|拉赫玛尼诺夫|拉赫马尼诺夫
Jean Sibelius|让·西贝柳斯|Sibelius|西贝柳斯
Antonio Vivaldi|安东尼奥·维瓦尔第|Vivaldi|维瓦尔第
Anton Bruckner|安东·布鲁克纳|Bruckner|布鲁克纳
Antonín Dvořák|安东宁·德沃夏克|Dvořák|德沃夏克
Edvard Grieg|爱德华·格里格|Grieg|格里格|愛德華·葛利格
Sergei Prokofiev|谢尔盖·普罗科菲耶夫|Prokofiev|普罗科菲耶夫
Dmitri Shostakovich|德米特里·肖斯塔科维奇|Shostakovich|肖斯塔科维奇
Percy Grainger|帕西·格兰杰|Grainger|珀西·格兰杰|格兰杰|帕西葛人杰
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
    // Core simplified Chinese composer spellings take precedence over generic people table
    const merged = new Map<string, LocalizedName>(people)
    for (const [k, v] of core.entries()) merged.set(k, v)
    cachedComposers = merged
  }
  return cachedComposers
}

const NUMBERED_TITLE_RE =
  /^(Piano Sonata|Violin Sonata|Cello Sonata|Keyboard Concerto|Piano Concerto|Violin Concerto|Cello Concerto|Symphonic Piano Concerto|Solo Concerto|Symphony|String Quartet|Piano Trio|Brandenburg Concerto|English Suite|French Suite|Prelude and Fugue|Prelude & Fugue|Toccata and Fugue|Toccata & Fugue|Fantasia and Fugue|Fantasia & Fugue|French Overture|Partita|Sonata|Suite|Concerto|Ballade|Scherzo|Impromptu|Nocturne|Waltz|Mazurka|Polonaise|Etude|Rhapsody|Intermezzo|Capriccio|Fantasia|Toccata|Prelude|Fugue|Overture|Allemande)(?:\s+no\.?\s*(\d{1,3}))?(?:\s+for\s+Solo\s+(Violin|Cello|Piano|Keyboard))?(?:\s+in\s+([A-G])(?:\s*[- ]\s*(flat|sharp))?\s+(major|minor))?(?:\s+["“]([^"”]+)["”])?$/iu

const CHINESE_NUMBERED_TITLE_RE =
  /^(?:(升|降)?([A-Ga-g])\s*([大小])调\s*)?(?:第\s*([0-9一二三四五六七八九十百零〇]{1,5})\s*(?:号|首)?)?(钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|键盘协奏曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响钢琴协奏曲|独奏协奏曲|交响曲|弦乐四重奏|钢琴三重奏|勃兰登堡协奏曲|英国组曲|法国组曲|前奏曲与赋格|托卡塔与赋格|幻想曲与赋格|法国序曲|帕蒂塔|奏鸣曲|组曲|协奏曲|叙事曲|谐谑曲|即兴曲|夜曲|圆舞曲|玛祖卡|波兰舞曲|练习曲|狂想曲|间奏曲|随想曲|幻想曲|托卡塔|前奏曲|赋格|序曲|阿勒曼德舞曲)(?:\s*[「《“]([^」》”]+)[」》”])?$/u

const GENRES: LocalizedName[] = [
  { en: 'Piano Sonata', zh: '钢琴奏鸣曲' },
  { en: 'Violin Sonata', zh: '小提琴奏鸣曲' },
  { en: 'Cello Sonata', zh: '大提琴奏鸣曲' },
  { en: 'Keyboard Concerto', zh: '键盘协奏曲' },
  { en: 'Piano Concerto', zh: '钢琴协奏曲' },
  { en: 'Violin Concerto', zh: '小提琴协奏曲' },
  { en: 'Cello Concerto', zh: '大提琴协奏曲' },
  { en: 'Symphonic Piano Concerto', zh: '交响钢琴协奏曲' },
  { en: 'Solo Concerto', zh: '独奏协奏曲' },
  { en: 'Symphony', zh: '交响曲' },
  { en: 'String Quartet', zh: '弦乐四重奏' },
  { en: 'Piano Trio', zh: '钢琴三重奏' },
  { en: 'Brandenburg Concerto', zh: '勃兰登堡协奏曲' },
  { en: 'English Suite', zh: '英国组曲' },
  { en: 'French Suite', zh: '法国组曲' },
  { en: 'Prelude and Fugue', zh: '前奏曲与赋格' },
  { en: 'Prelude & Fugue', zh: '前奏曲与赋格' },
  { en: 'Toccata and Fugue', zh: '托卡塔与赋格' },
  { en: 'Toccata & Fugue', zh: '托卡塔与赋格' },
  { en: 'Fantasia and Fugue', zh: '幻想曲与赋格' },
  { en: 'Fantasia & Fugue', zh: '幻想曲与赋格' },
  { en: 'French Overture', zh: '法国序曲' },
  { en: 'Partita', zh: '帕蒂塔' },
  { en: 'Sonata', zh: '奏鸣曲' },
  { en: 'Suite', zh: '组曲' },
  { en: 'Concerto', zh: '协奏曲' },
  { en: 'Ballade', zh: '叙事曲' },
  { en: 'Scherzo', zh: '谐谑曲' },
  { en: 'Impromptu', zh: '即兴曲' },
  { en: 'Nocturne', zh: '夜曲' },
  { en: 'Waltz', zh: '圆舞曲' },
  { en: 'Mazurka', zh: '玛祖卡' },
  { en: 'Polonaise', zh: '波兰舞曲' },
  { en: 'Etude', zh: '练习曲' },
  { en: 'Rhapsody', zh: '狂想曲' },
  { en: 'Intermezzo', zh: '间奏曲' },
  { en: 'Capriccio', zh: '随想曲' },
  { en: 'Fantasia', zh: '幻想曲' },
  { en: 'Toccata', zh: '托卡塔' },
  { en: 'Prelude', zh: '前奏曲' },
  { en: 'Fugue', zh: '赋格' },
  { en: 'Overture', zh: '序曲' },
  { en: 'Allemande', zh: '阿勒曼德舞曲' },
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
  { en: 'Dorian', zh: '多利亚' },
  { en: 'Great', zh: '大' },
  { en: "St. Anne's", zh: '圣安妮' },
  { en: 'St. Anne', zh: '圣安妮' },
  { en: 'Wedge', zh: '楔形' },
  { en: 'Cathedral', zh: '大教堂' },
  { en: 'Emperor', zh: '皇帝' },
  { en: 'Eroica', zh: '英雄' },
  { en: 'Pastoral', zh: '田园' },
  { en: 'Fate', zh: '命运' },
  { en: 'New World', zh: '自新大陆' },
  { en: 'Italian', zh: '意大利' },
  { en: 'Scottish', zh: '苏格兰' },
  { en: 'Trout', zh: '鳟鱼' },
  { en: 'Death and the Maiden', zh: '死神与少女' },
  { en: 'Spring', zh: '春天' },
  { en: 'Kreutzer', zh: '克罗采' },
  { en: 'Tempest', zh: '暴风雨' },
  { en: 'Les Adieux', zh: '告别' },
  { en: 'Funeral March', zh: '葬礼进行曲' },
]

const STANDARD_TITLES: LocalizedName[] = [
  { en: 'Requiem', zh: '安魂曲' },
  { en: 'Requiem in D minor', zh: 'D 小调安魂曲' },
  { en: 'Ein deutsches Requiem', zh: '德意志安魂曲' },
  { en: 'A German Requiem', zh: '德意志安魂曲' },
  { en: 'Mass in B minor', zh: 'B 小调弥撒' },
  { en: 'Missa Solemnis', zh: '庄严弥撒' },
  { en: 'St Matthew Passion', zh: '马太受难曲' },
  { en: 'Passion According to St. Matthew', zh: '马太受难曲' },
  { en: 'St. Matthew Passion', zh: '马太受难曲' },
  { en: 'Matthäus-Passion', zh: '马太受难曲' },
  { en: 'St John Passion', zh: '约翰受难曲' },
  { en: 'Passion According to St. John', zh: '约翰受难曲' },
  { en: 'St. John Passion', zh: '约翰受难曲' },
  { en: 'Johannes-Passion', zh: '约翰受难曲' },
  { en: 'Christmas Oratorio', zh: '圣诞清唱剧' },
  { en: 'Well-Tempered Clavier', zh: '平均律键盘曲集' },
  { en: 'The Well-Tempered Clavier', zh: '平均律键盘曲集' },
  { en: 'Goldberg Variations', zh: '哥德堡变奏曲' },
  { en: 'Diabelli Variations', zh: '迪亚贝利变奏曲' },
  { en: 'The Musical Offering', zh: '音乐的奉献' },
  { en: 'Musical Offering', zh: '音乐的奉献' },
  { en: 'The Art of Fugue', zh: '赋格的艺术' },
  { en: 'Art of Fugue', zh: '赋格的艺术' },
  { en: 'Fantasia in G minor', zh: 'G 小调幻想曲' },
  { en: 'Barcarolle', zh: '船歌' },
  { en: 'Ballade', zh: '叙事曲' },
  { en: 'Nocturne', zh: '夜曲' },
  { en: 'Le carnaval des animaux', zh: '动物狂欢节' },
  { en: 'Carnaval', zh: '狂欢节' },
  { en: 'Études symphoniques', zh: '交响练习曲' },
  { en: 'Etudes symphoniques', zh: '交响练习曲' },
  { en: 'Symphonic Etudes', zh: '交响练习曲' },
  { en: 'Kinderszenen', zh: '童年情景' },
  { en: 'Kreisleriana', zh: '克莱斯勒偶记' },
  { en: 'Davidsbündlertänze', zh: '大卫同盟舞曲' },
  { en: 'Fantasiestücke', zh: '幻想曲集' },
  { en: 'Schwanengesang', zh: '天鹅之歌' },
  { en: 'Winterreise', zh: '冬之旅' },
  { en: 'Die schöne Müllerin', zh: '美丽的磨坊女' },
  { en: 'Dichterliebe', zh: '诗人之恋' },
  { en: 'Frauenliebe und -leben', zh: '女人的爱与生活' },
  { en: 'Variations sérieuses', zh: '庄严变奏曲' },
  { en: 'Variations sérieuses in D minor', zh: 'D 小调庄严变奏曲' },
  { en: 'Variations on a Theme by Haydn', zh: '海顿主题变奏曲' },
  { en: 'Das Lied von der Erde', zh: '大地之歌' },
  { en: 'Der Ring des Nibelungen', zh: '尼伯龙根的指环' },
  { en: 'Das Rheingold', zh: '莱茵的黄金' },
  { en: 'Die Walküre', zh: '女武神' },
  { en: 'Siegfried', zh: '齐格弗里德' },
  { en: 'Götterdämmerung', zh: '诸神的黄昏' },
  { en: 'Tristan und Isolde', zh: '特里斯坦与伊索尔德' },
  { en: 'Parsifal', zh: '帕西法尔' },
  { en: 'Die Meistersinger von Nürnberg', zh: '纽伦堡的名歌手' },
  { en: 'Lohengrin', zh: '罗恩格林' },
  { en: 'Tannhäuser', zh: '唐豪瑟' },
  { en: 'Der fliegende Holländer', zh: '漂泊的荷兰人' },
  { en: 'Country Gardens', zh: '乡村花园' },
  { en: "Shepherd's Hey", zh: '牧羊人的嘿' },
  { en: 'Preludes', zh: '前奏曲集' },
  { en: 'Etudes', zh: '练习曲集' },
  { en: 'Waltzes', zh: '圆舞曲集' },
  { en: 'Mazurkas', zh: '玛祖卡舞曲集' },
  { en: 'Nocturnes', zh: '夜曲集' },
  { en: 'Impromptus', zh: '即兴曲集' },
  { en: 'Ballades', zh: '叙事曲集' },
  { en: 'Scherzos', zh: '谐谑曲集' },
  { en: 'Minuet', zh: '小步舞曲' },
]

const EXACT_TITLES = new Map<string, LocalizedName>()
for (const item of STANDARD_TITLES) {
  const enK = normalizeCatalogKey(item.en)
  const zhK = normalizeCatalogKey(item.zh)
  if (!EXACT_TITLES.has(enK)) EXACT_TITLES.set(enK, item)
  if (!EXACT_TITLES.has(zhK)) EXACT_TITLES.set(zhK, item)
}

const QUALIFIER_RE =
  /\s+(?=·\s|(?:\d{1,2}(?:st|nd|rd|th)\s+mvt\.?|mvt\.?|movement|arr\.?|live|现场|紙帶|纸带|广播录音|\([上中下]\)|（[上中下]）)(?:\s|$|[.:：]))/iu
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
    const soloInstRaw = (m.groups[2] || '').toLowerCase()
    const soloInst =
      soloInstRaw === 'violin' ? '无伴奏小提琴'
      : soloInstRaw === 'cello' ? '无伴奏大提琴'
      : soloInstRaw === 'piano' ? '钢琴独奏'
      : soloInstRaw === 'keyboard' ? '键盘独奏'
      : ''
    const pitch = (m.groups[3] || '').toUpperCase()
    const rawAcc = (m.groups[4] || '').toLowerCase()
    const accidental = rawAcc === 'flat' ? '降' : rawAcc === 'sharp' ? '升' : ''
    const mode = (m.groups[5] || '').toLowerCase() === 'major' ? '大' : '小'
    const nick = m.groups[6]?.trim() || null
    let out = ''
    if (pitch) out += `${accidental}${pitch} ${mode}调`
    if (n !== null) out += `第${chineseOrdinal(n)}`
    if (soloInst) out += soloInst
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
