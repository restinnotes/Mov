// Exact TypeScript port of Android BiliDescriptionCredits.kt and BiliPartCatalogue.kt.

import { CATALOG_NUMBER_RE, ClassicalTitleText, findFirstMatch } from './classicalTitleText.ts'

const PART_HEADING_RE =
  /^\s*(?:(?:\[|【|\(|（)\s*(?:(?:分\s*)?P\s*)?(\d{1,3})\s*[\]】\)）]|第\s*(\d{1,3})\s*P(?!\d)|(?:分\s*P|P|disc|cd|part|track)\s*(\d{1,4})(?!\d)(?=$|[\s:：.、)–—-]|\p{Script=Han})|0?(\d{1,3})[.、\)）](?!\d))[\s:：.、)–—-]*/iu

const CREDIT_RE =
  /(?:作曲(?!家)|演奏|指[挥揮]|[录錄]音|改[编編]|[钢鋼]琴|來源|来源|原始[录錄]音|原始演出[档檔]案[号號]|档案号|檔案號|录音编号|錄音編號|矩阵号|矩陣號|小提琴|大提琴|中提琴|羽管[键鍵]琴|管[风風]琴|[长長]笛|雙簧管|双簧管|[单單]簧管|[圆圓]号|[乐樂][团團]|[团團](?=\s*$|[\s:：/])|[独獨][奏唱]|[男女][高中低]音|合唱|四重奏|三重奏|五重奏|六重奏|室内[乐樂]|室內[乐樂]|管弦|交[响響]|[爱愛][乐樂]|[乐樂][队隊]|伴奏|[协協]奏|演唱|[现現][场場]|[实實][况況]|音乐会|音樂會|唱片|[专專][辑輯]|[厂廠]牌|\b(?:matrix|take|recording|recordings|rec|performer|performed|piano|pianist|conductor|conducted|orchestra|orchester|orchestre|philharmonic|philharmoniker|philharmonia|symphony|symphoniker|sinfonieorchester|violin|violinist|cello|cellist|source|soprano|baritone|tenor|bass|alto|quartet|quartett|quatuor|quintet|trio|ensemble|choir|chorus|harpsichord|harpsichordist|organ|organist|viola|violist|flute|flutist|oboe|oboist|clarinet|clarinetist|horn|trumpet|soloist|singer|vocal|dir|cond|pf|vn|vc|vla|live|recorded|concert|recital|enregistrement|aufnahme|venue|label|album|cd|disc|track)\b)/iu

const PROSE_BIO_RE =
  /(?:师从|師從|弟子|学生包括|學生包括|门生|門生|创立|創立|出生于|出生於|生于\d|生於\d|逝世|去世|相较于|相較於|相比之下|媲美|影响包括|影響包括|简介中|簡介中|有人提到|乐评|樂評|誉为|譽為|灵魂人物|靈魂人物|艺术成就|藝術成就|艺术根基|藝術根基|生涯中|堪称|堪稱|值得一听|值得一聽|studied\s+with|pupil\s+of|pupils\s+includ|students\s+includ|born\s+in\s+\d|died\s+in\s+\d|compared\s+to|influenced\s+by|biography|\b(?:was|is)\s+an?\s+(?:german|french|russian|hungarian|polish|austrian|italian|british|american|czech|dutch|swiss|soviet|japanese|chinese|spanish|romanian|swedish|norwegian|finnish|belgian|canadian|australian|classical)\b|founded\s+in\s+\d|one\s+of\s+the\s+(?:greatest|most\s+famous|most\s+celebrated))/iu

const PROSE_ENGLISH_SENTENCES_RE = /\.\s+[A-Z]/u

const CHATTER_NOISE_RE =
  /(?:一键三连|一鍵三連|欢迎关注|歡迎關注|求关注|投币|点赞|點讚|转发|轉發|下载自|下載自|搬运自|搬運自|侵删|侵刪|https?:\/\/|www\.|bv1[0-9a-z]{9})/iu

const STRUCTURED_CREDIT_RE = /(?:[:：/|–—]|\s-\s|[\[(（【]\s*(?:19|20)\d{2})/u

function isProseLine(trimmed: string): boolean {
  if (PROSE_BIO_RE.test(trimmed)) return true
  if (trimmed.length > 160 && (trimmed.includes('。') || PROSE_ENGLISH_SENTENCES_RE.test(trimmed))) return true
  return false
}

function firstPartNum(groups: (string | undefined)[]): number | null {
  for (const g of groups) {
    if (g && /^\d+$/.test(g)) return Number(g)
  }
  return null
}

export function biliPartDescriptionHeading(description: string, partIndex: number | null): string {
  if (partIndex === null || !description) return ''
  const lines = description.slice(0, 16384).split(/\r?\n/).slice(0, 200)
  for (const line of lines) {
    const marker = findFirstMatch(PART_HEADING_RE, line)
    if (!marker) continue
    if (firstPartNum(marker.groups) === partIndex) {
      const rest = line.slice(marker.end).trim()
      if (rest.length > 0 && !isProseLine(rest)) return rest.slice(0, 512)
    }
  }
  return ''
}

export function biliDescriptionCredits(description: string, partIndex: number | null): string {
  if (!description) return ''
  const common: string[] = []
  const selected: string[] = []
  let section: number | null = null
  const lines = description.slice(0, 16384).split(/\r?\n/).slice(0, 200)
  for (const raw of lines) {
    const trimmed = raw.trim()
    if (!trimmed) continue
    const marker = findFirstMatch(PART_HEADING_RE, raw)
    if (marker) {
      section = firstPartNum(marker.groups)
      const body = raw.slice(marker.end).trim()
      if (section !== null && section === partIndex && body.length > 0 && !isProseLine(body)) {
        selected.push(body)
      }
    } else if (!isProseLine(trimmed) && !CHATTER_NOISE_RE.test(trimmed)) {
      if (section === partIndex && partIndex !== null && trimmed.length <= 160) {
        selected.push(trimmed)
      } else if (
        section === null &&
        (CREDIT_RE.test(trimmed) || (trimmed.length <= 96 && STRUCTURED_CREDIT_RE.test(trimmed)))
      ) {
        common.push(trimmed)
      }
    }
  }
  const local = selected.slice(0, 24)
  const global = common.slice(0, Math.max(0, 24 - local.length))
  return [...new Set([...local, ...global])].join('\n').slice(0, 3000)
}

// --- BiliPartCatalogue ---

const NUMBERED_PIECE_RE = /^\s*(?:no|nr)\.?\s*(\d{1,2})\b/iu
const FIRST_PIECE_RE = /\b(op\.?\s*\d{1,3})\s*[,，]?\s*(?:no|nr)\.?\s*1\b/iu

/** Inherit only a catalogue marker, never an earlier P's performer, date or recording identity. */
export function biliPartCatalogue(
  title: string,
  index: number,
  titlesByPage: () => Map<number, string> | Record<number, string>,
): string {
  if (index < 2 || findFirstMatch(CATALOG_NUMBER_RE, title) !== null) return ''
  const getPage = (pages: Map<number, string> | Record<number, string>, p: number): string | undefined =>
    pages instanceof Map ? pages.get(p) : pages[p]

  const numMatch = findFirstMatch(NUMBERED_PIECE_RE, title)
  const num = numMatch?.groups[0] ? Number(numMatch.groups[0]) : null
  if (num !== null) {
    if (num < 2 || num > index) return ''
    const pages = titlesByPage()
    const first = index - num + 1
    for (let offset = 1; offset < num - 1; offset++) {
      const previous = getPage(pages, first + offset)
      if (previous === undefined) return ''
      const prevNumMatch = findFirstMatch(NUMBERED_PIECE_RE, previous)
      const prevNum = prevNumMatch?.groups[0] ? Number(prevNumMatch.groups[0]) : null
      if (prevNum !== offset + 1 || findFirstMatch(CATALOG_NUMBER_RE, previous) !== null) return ''
    }
    const anchor = getPage(pages, first)
    if (anchor === undefined) return ''
    if (ClassicalTitleText.singleCatalogue(anchor) === null) return ''
    return findFirstMatch(FIRST_PIECE_RE, anchor)?.groups[0] ?? ''
  }

  const movement = ClassicalTitleText.movementOrdinal(title)
  if (movement === null || movement < 2 || movement > index) return ''
  const pages = titlesByPage()
  const first = index - movement + 1
  for (let page = first + 1; page < index; page++) {
    const previous = getPage(pages, page)
    if (previous === undefined) return ''
    if (
      ClassicalTitleText.movementOrdinal(previous) !== page - first + 1 ||
      findFirstMatch(CATALOG_NUMBER_RE, previous) !== null
    ) {
      return ''
    }
  }
  const anchor = getPage(pages, first)
  if (anchor === undefined) return ''
  if (ClassicalTitleText.hasNonInitialMovement(anchor)) return ''
  const mark = ClassicalTitleText.singleCatalogue(anchor)
  if (!mark) return ''
  return mark.value + ClassicalTitleText.catalogueSuffix(anchor, mark)
}
