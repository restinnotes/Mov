package moe.ouom.neriplayer.core.api.bili

import kotlinx.coroutines.CancellationException
import moe.ouom.neriplayer.core.api.bili.BiliClient.UploaderVideo
import org.json.JSONArray

internal data class RadarHistorySignal(
    val bvid: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
)

private val BVID_REGEX = Regex("""\b(BV[0-9A-Za-z]{10})\b""")
private val HISTORICAL_REGEX = Regex(
    """[历歷]史[录錄]音|珍[贵貴][录錄]音|老唱片|黑[胶膠]|[单單][声聲]道|\bmono\b|\b19[2-7]\d\b|historic(?:al)?\s+recording|archive\s+recording""",
    RegexOption.IGNORE_CASE,
)

private val RADAR_TASTE_TERMS: List<Pair<String, Regex>> = listOf(
    "beethoven" to Regex("""[贝貝]多芬|\bbeethoven\b""", RegexOption.IGNORE_CASE),
    "mozart" to Regex("""莫[扎札]特|\bmozart\b""", RegexOption.IGNORE_CASE),
    "bach" to Regex("""(?:^|[^迈邁])巴赫|\bbach\b""", RegexOption.IGNORE_CASE),
    "chopin" to Regex("""[肖蕭萧]邦|\bchopin\b""", RegexOption.IGNORE_CASE),
    "liszt" to Regex("""李斯特|\bliszt\b""", RegexOption.IGNORE_CASE),
    "tchaikovsky" to Regex("""柴可夫斯基|tchaikovsky""", RegexOption.IGNORE_CASE),
    "rachmaninoff" to Regex("""拉赫[玛瑪]尼|rachmanin(?:ov|off)""", RegexOption.IGNORE_CASE),
    "brahms" to Regex("""[勃布]拉姆斯|\bbrahms\b""", RegexOption.IGNORE_CASE),
    "bruckner" to Regex("""布[鲁魯]克[纳納]|\bbruckner\b""", RegexOption.IGNORE_CASE),
    "schubert" to Regex("""舒伯特|\bschubert\b""", RegexOption.IGNORE_CASE),
    "schumann" to Regex("""舒曼|\bschumann\b""", RegexOption.IGNORE_CASE),
    "debussy" to Regex("""德彪西|\bdebussy\b""", RegexOption.IGNORE_CASE),
    "mahler" to Regex("""[马馬]勒|\bmahler\b""", RegexOption.IGNORE_CASE),
    "vivaldi" to Regex("""[维維]瓦[尔爾]第|\bvivaldi\b""", RegexOption.IGNORE_CASE),
    "haydn" to Regex("""海[顿頓]|\bhaydn\b""", RegexOption.IGNORE_CASE),
    "shostakovich" to Regex("""[萧肖蕭]斯塔科[维維]奇|shostakovich""", RegexOption.IGNORE_CASE),
    "prokofiev" to Regex("""普[罗羅]科菲耶夫|prokofiev""", RegexOption.IGNORE_CASE),
    "ravel" to Regex("""拉威[尔爾]|\bravel\b""", RegexOption.IGNORE_CASE),
    "dvorak" to Regex("""德沃夏克|dvo[rř][aá]k""", RegexOption.IGNORE_CASE),
    "wagner" to Regex("""瓦格[纳納]|\bwagner\b""", RegexOption.IGNORE_CASE),
    "karajan" to Regex("""卡拉[扬揚]|\bkarajan\b""", RegexOption.IGNORE_CASE),
    "argerich" to Regex("""阿格[里丽麗]奇|\bargerich\b""", RegexOption.IGNORE_CASE),
    "horowitz" to Regex("""霍洛[维維]茨|\bhorowitz\b""", RegexOption.IGNORE_CASE),
    "furtwangler" to Regex("""富特文格勒|福特文格勒|furtw[aä]ngler""", RegexOption.IGNORE_CASE),
    "toscanini" to Regex("""托斯卡尼尼|\btoscanini\b""", RegexOption.IGNORE_CASE),
    "klemperer" to Regex("""克[伦倫]佩[勒雷]|\bklemperer\b""", RegexOption.IGNORE_CASE),
    "celibidache" to Regex("""切利比[达達]克|\bcelibidache\b""", RegexOption.IGNORE_CASE),
    "bernstein" to Regex("""伯恩斯坦|\bbernstein\b""", RegexOption.IGNORE_CASE),
    "kubelik" to Regex("""[库庫]贝利克|kubel[ií]k""", RegexOption.IGNORE_CASE),
    "richter" to Regex("""[里李]赫特|\brichter\b""", RegexOption.IGNORE_CASE),
    "gilels" to Regex("""吉列[尔爾]斯|\bgilels\b""", RegexOption.IGNORE_CASE),
    "rubinstein" to Regex("""[鲁魯][宾賓]斯坦|\brubinstein\b""", RegexOption.IGNORE_CASE),
    "heifetz" to Regex("""海菲茨|\bheifetz\b""", RegexOption.IGNORE_CASE),
    "oistrakh" to Regex("""奥伊斯特拉赫|\boistrakh\b""", RegexOption.IGNORE_CASE),
    "menuhin" to Regex("""梅[纽紐]因|\bmenuhin\b""", RegexOption.IGNORE_CASE),
    "gould" to Regex("""古[尔爾]德|\bgould\b""", RegexOption.IGNORE_CASE),
    "abbado" to Regex("""阿巴多|\babbado\b""", RegexOption.IGNORE_CASE),
    "mravinsky" to Regex("""穆拉文斯基|mravinsky""", RegexOption.IGNORE_CASE),
    "walter" to Regex("""布鲁诺.?瓦尔特|bruno walter""", RegexOption.IGNORE_CASE),
    "szell" to Regex("""塞尔|george szell""", RegexOption.IGNORE_CASE),
    "michelangeli" to Regex("""米开朗杰利|michelangeli""", RegexOption.IGNORE_CASE),
    "cortot" to Regex("""科尔托|\bcortot\b""", RegexOption.IGNORE_CASE),
    "kempff" to Regex("""肯普夫|\bkempff\b""", RegexOption.IGNORE_CASE),
    "pollini" to Regex("""波里尼|\bpollini\b""", RegexOption.IGNORE_CASE),
    "zimerman" to Regex("""齐默尔曼|\bzimerman\b""", RegexOption.IGNORE_CASE),
    "brendel" to Regex("""布伦德尔|\bbrendel\b""", RegexOption.IGNORE_CASE),
    "dupre" to Regex("""杜普蕾|du\s*pr[eé]""", RegexOption.IGNORE_CASE),
    "rostropovich" to Regex("""罗斯特罗波维奇|rostropovich""", RegexOption.IGNORE_CASE),
    "casals" to Regex("""卡萨尔斯|\bcasals\b""", RegexOption.IGNORE_CASE),
)

internal fun radarPattern(rules: String): Regex = Regex(
    rules.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("|"),
    RegexOption.IGNORE_CASE,
)

internal fun parseRadarVideos(
    items: JSONArray,
    pattern: Regex,
    exclusionPattern: Regex? = null,
    requireGotoAv: Boolean = true,
): List<UploaderVideo> = buildList {
    for (index in 0 until items.length()) {
        val item = items.optJSONObject(index) ?: continue
        if ((requireGotoAv && item.optString("goto") != "av") || !item.isNull("ad_info")) continue
        val bvid = item.optString("bvid").trim()
        val aid = item.optLong("id", item.optLong("aid"))
        val rawTitle = item.optString("title").trim()
        val translatedTitle = item.optString("translated_title").trim().takeIf { it.isNotEmpty() }
        if (!bvid.startsWith("BV") || aid <= 0 || rawTitle.isEmpty() || item.isNull("title")) continue
        val matchesExclusion = exclusionPattern != null && (
            exclusionPattern.containsMatchIn(rawTitle) ||
                (translatedTitle != null && exclusionPattern.containsMatchIn(translatedTitle))
            )
        if (matchesExclusion) continue
        val owner = item.optJSONObject("owner")
        val author = owner?.optString("name").orEmpty().trim()
        val matchesPattern = pattern.containsMatchIn(rawTitle) ||
            (translatedTitle != null && pattern.containsMatchIn(translatedTitle)) ||
            pattern.containsMatchIn(author)
        if (!matchesPattern) continue
        val (title, originalTitle) = BiliLocale.preferTranslated(translatedTitle, rawTitle)
        val pic = item.optString("pic")
        add(
            UploaderVideo(
                aid = aid,
                bvid = bvid,
                title = title,
                coverUrl = if (pic.startsWith("//")) "https:$pic" else pic.replaceFirst("http://", "https://"),
                durationSec = item.optInt("duration").coerceAtLeast(0),
                uploaderMid = owner?.optLong("mid") ?: 0L,
                uploaderName = author,
                play = item.optJSONObject("stat")?.optLong("view"),
                pubdate = item.optLong("pubdate").takeIf { it > 0L },
                originalTitle = originalTitle,
            )
        )
    }
}

internal fun extractRadarBvid(signal: RadarHistorySignal): String? {
    for (field in listOf(signal.bvid, signal.album, signal.title)) {
        if (field.isNullOrBlank()) continue
        val match = BVID_REGEX.find(field)
        if (match != null) return match.groupValues[1]
    }
    return null
}

internal fun extractRadarSeedBvids(history: List<RadarHistorySignal>, limit: Int = 12): List<String> {
    val seeds = ArrayList<String>(limit.coerceAtLeast(0))
    val seen = LinkedHashSet<String>()
    for (entry in history) {
        val bvid = extractRadarBvid(entry) ?: continue
        if (seen.add(bvid)) {
            seeds += bvid
            if (seeds.size >= limit) break
        }
    }
    return seeds
}

internal fun rankRadarVideos(
    candidates: List<UploaderVideo>,
    history: List<RadarHistorySignal>,
): List<UploaderVideo> {
    if (candidates.size <= 1 || history.isEmpty()) return candidates

    val listenedBvids = HashSet<String>()
    val termWeights = HashMap<String, Int>()
    val authorWeights = HashMap<String, Int>()
    var historicalHits = 0

    val sample = history.take(120)
    sample.forEachIndexed { index, entry ->
        extractRadarBvid(entry)?.let { listenedBvids += it }
        val recency = if (index < 15) 2 else 1
        val text = "${entry.title} ${entry.artist} ${entry.album}"
        if (HISTORICAL_REGEX.containsMatchIn(text)) historicalHits += recency
        for ((key, regex) in RADAR_TASTE_TERMS) {
            if (regex.containsMatchIn(text)) {
                termWeights[key] = (termWeights[key] ?: 0) + recency
            }
        }
        val artist = entry.artist.trim().lowercase()
        if (artist.length >= 2 && artist != "bilibili") {
            authorWeights[artist] = (authorWeights[artist] ?: 0) + recency
        }
    }

    val prefersHistorical = historicalHits >= 2
    return candidates.mapIndexed { index, video ->
        var score = 0
        if (video.bvid in listenedBvids) score -= 120
        val haystack = "${video.title} ${video.uploaderName}"
        for ((key, regex) in RADAR_TASTE_TERMS) {
            val weight = termWeights[key] ?: 0
            if (weight > 0 && regex.containsMatchIn(haystack)) {
                score += weight.coerceAtMost(6) * 5
            }
        }
        val authorWeight = authorWeights[video.uploaderName.trim().lowercase()] ?: 0
        if (authorWeight > 0) score += authorWeight.coerceAtMost(5) * 6
        if (HISTORICAL_REGEX.containsMatchIn(haystack)) {
            score += if (prefersHistorical) 18 else 4
        }
        if (video.durationSec >= 300) score += 4
        else if (video.durationSec in 1..89) score -= 5
        Triple(video, score, index)
    }.sortedWith(compareByDescending<Triple<UploaderVideo, Int, Int>> { it.second }.thenBy { it.third })
        .map { it.first }
}

// A scan advances even when the page contains no matches. Retry only a failed page.
internal class BiliRadarSession {
    private var nextPage = 1
    private val recent = linkedSetOf<String>()

    suspend fun scan(load: suspend (Int) -> List<UploaderVideo>): List<UploaderVideo> {
        val batch = mutableListOf<UploaderVideo>()
        for (attempt in 1..3) {
            val page = try {
                load(nextPage)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (batch.isEmpty()) throw error
                break
            }
            nextPage++
            for (video in page) {
                if (recent.add(video.bvid)) batch += video
            }
            if (batch.size >= 6) break
        }
        while (recent.size > 180) recent.remove(recent.first())
        return batch
    }
}
