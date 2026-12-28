import type { BiliMusicUpdateItem } from '@/stores/movWorkspace'

export interface RadarHistorySignal {
  bvid?: string
  title?: string
  artist?: string
  album?: string
}

const BVID_RE = /\b(BV[0-9A-Za-z]{10})\b/
const HISTORICAL_RE =
  /[历歷]史[录錄]音|珍[贵貴][录錄]音|老唱片|黑[胶膠]|[单單][声聲]道|\bmono\b|\b19[2-7]\d\b|historic(?:al)?\s+recording|archive\s+recording/i

const TASTE_TERMS: Array<[string, RegExp]> = [
  ['beethoven', /[贝貝]多芬|\bbeethoven\b/i],
  ['mozart', /莫[扎札]特|\bmozart\b/i],
  ['bach', /(?:^|[^迈邁])巴赫|\bbach\b/i],
  ['chopin', /[肖蕭萧]邦|\bchopin\b/i],
  ['liszt', /李斯特|\bliszt\b/i],
  ['tchaikovsky', /柴可夫斯基|tchaikovsky/i],
  ['rachmaninoff', /拉赫[玛瑪]尼|rachmanin(?:ov|off)/i],
  ['brahms', /[勃布]拉姆斯|\bbrahms\b/i],
  ['bruckner', /布[鲁魯]克[纳納]|\bbruckner\b/i],
  ['schubert', /舒伯特|\bschubert\b/i],
  ['schumann', /舒曼|\bschumann\b/i],
  ['debussy', /德彪西|\bdebussy\b/i],
  ['mahler', /[马馬]勒|\bmahler\b/i],
  ['vivaldi', /[维維]瓦[尔爾]第|\bvivaldi\b/i],
  ['haydn', /海[顿頓]|\bhaydn\b/i],
  ['shostakovich', /[萧肖蕭]斯塔科[维維]奇|shostakovich/i],
  ['prokofiev', /普[罗羅]科菲耶夫|prokofiev/i],
  ['ravel', /拉威[尔爾]|\bravel\b/i],
  ['dvorak', /德沃夏克|dvo[rř][aá]k/i],
  ['wagner', /瓦格[纳納]|\bwagner\b/i],
  ['karajan', /卡拉[扬揚]|\bkarajan\b/i],
  ['argerich', /阿格[里丽麗]奇|\bargerich\b/i],
  ['horowitz', /霍洛[维維]茨|\bhorowitz\b/i],
  ['furtwangler', /富特文格勒|福特文格勒|furtw[aä]ngler/i],
  ['toscanini', /托斯卡尼尼|\btoscanini\b/i],
  ['klemperer', /克[伦倫]佩[勒雷]|\bklemperer\b/i],
  ['celibidache', /切利比[达達]克|\bcelibidache\b/i],
  ['bernstein', /伯恩斯坦|\bbernstein\b/i],
  ['kubelik', /[库庫]贝利克|kubel[ií]k/i],
  ['richter', /[里李]赫特|\brichter\b/i],
  ['gilels', /吉列[尔爾]斯|\bgilels\b/i],
  ['rubinstein', /[鲁魯][宾賓]斯坦|\brubinstein\b/i],
  ['heifetz', /海菲茨|\bheifetz\b/i],
  ['oistrakh', /奥伊斯特拉赫|\boistrakh\b/i],
  ['menuhin', /梅[纽紐]因|\bmenuhin\b/i],
  ['gould', /古[尔爾]德|\bgould\b/i],
  ['abbado', /阿巴多|\babbado\b/i],
  ['mravinsky', /穆拉文斯基|mravinsky/i],
  ['walter', /布鲁诺.?瓦尔特|bruno walter/i],
  ['szell', /塞尔|george szell/i],
  ['michelangeli', /米开朗杰利|michelangeli/i],
  ['cortot', /科尔托|\bcortot\b/i],
  ['kempff', /肯普夫|\bkempff\b/i],
  ['pollini', /波里尼|\bpollini\b/i],
  ['zimerman', /齐默尔曼|\bzimerman\b/i],
  ['brendel', /布伦德尔|\bbrendel\b/i],
  ['oistrakh_d', /大卫.?奥伊斯特拉赫/i],
  ['dupre', /杜普蕾|du\s*pr[eé]/i],
  ['rostropovich', /罗斯特罗波维奇|rostropovich/i],
  ['casals', /卡萨尔斯|\bcasals\b/i],
]

export function extractBvidFromSignal(signal: RadarHistorySignal): string | null {
  for (const field of [signal.bvid, signal.album, signal.title]) {
    if (!field) continue
    const match = BVID_RE.exec(field)
    if (match) return match[1]
  }
  return null
}

export function extractRadarSeedBvids(history: RadarHistorySignal[], limit = 12): string[] {
  const seeds: string[] = []
  const seen = new Set<string>()
  for (const entry of history) {
    const bvid = extractBvidFromSignal(entry)
    if (!bvid || seen.has(bvid)) continue
    seen.add(bvid)
    seeds.push(bvid)
    if (seeds.length >= limit) break
  }
  return seeds
}

export function rankRadarVideos(
  candidates: BiliMusicUpdateItem[],
  history: RadarHistorySignal[],
): BiliMusicUpdateItem[] {
  if (candidates.length <= 1 || !history.length) return candidates

  const listenedBvids = new Set<string>()
  const termWeights = new Map<string, number>()
  const authorWeights = new Map<string, number>()
  let historicalHits = 0

  const sample = history.slice(0, 120)
  for (let i = 0; i < sample.length; i++) {
    const entry = sample[i]
    const bvid = extractBvidFromSignal(entry)
    if (bvid) listenedBvids.add(bvid)

    const recency = i < 15 ? 2 : 1
    const text = `${entry.title || ''} ${entry.artist || ''} ${entry.album || ''}`
    if (HISTORICAL_RE.test(text)) historicalHits += recency
    for (const [key, re] of TASTE_TERMS) {
      if (re.test(text)) {
        termWeights.set(key, (termWeights.get(key) || 0) + recency)
      }
    }
    const artist = (entry.artist || '').trim().toLowerCase()
    if (artist.length >= 2 && artist !== 'bilibili') {
      authorWeights.set(artist, (authorWeights.get(artist) || 0) + recency)
    }
  }

  const prefersHistorical = historicalHits >= 2
  const scored = candidates.map((item, index) => {
    let score = 0
    if (listenedBvids.has(item.bvid)) score -= 120

    const haystack = `${item.title || ''} ${item.author || ''}`
    for (const [key, re] of TASTE_TERMS) {
      const weight = termWeights.get(key)
      if (weight && re.test(haystack)) {
        score += Math.min(weight, 6) * 5
      }
    }

    const authorKey = (item.author || '').trim().toLowerCase()
    const authorWeight = authorWeights.get(authorKey)
    if (authorWeight) score += Math.min(authorWeight, 5) * 6

    if (HISTORICAL_RE.test(haystack)) {
      score += prefersHistorical ? 18 : 4
    }

    const durationMs = item.durationMs || 0
    if (durationMs >= 300_000) score += 4
    else if (durationMs > 0 && durationMs < 90_000) score -= 5

    return { item, score, index }
  })

  scored.sort((a, b) => b.score - a.score || a.index - b.index)
  return scored.map(entry => entry.item)
}

// Keep recommendation order, including across sparse pages. A failed page is retried next time.
export class BiliRadarSession {
  private nextPage = 1
  private readonly recent = new Set<string>()

  async scan(load: (page: number) => Promise<BiliMusicUpdateItem[]>) {
    const batch: BiliMusicUpdateItem[] = []
    for (let i = 0; i < 3 && batch.length < 6; i++) {
      let page: BiliMusicUpdateItem[]
      try {
        page = await load(this.nextPage)
      } catch (error) {
        if (!batch.length) throw error
        break
      }
      this.nextPage++
      for (const video of page) {
        if (this.recent.has(video.bvid)) continue
        this.recent.add(video.bvid)
        batch.push(video)
      }
    }
    for (const bvid of this.recent) {
      if (this.recent.size <= 180) break
      this.recent.delete(bvid)
    }
    return batch
  }
}
