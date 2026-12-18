package moe.ouom.neriplayer.core.classical.manuscript

import org.json.JSONArray
import org.json.JSONObject

internal enum class TitleLanguage {
    EN,
    ZH,
    ORIGINAL,
}

internal enum class ItemKind {
    ALBUM,
    COLLECTION,
    WORK,
    MOVEMENT,
    TRACK,
}

internal data class TitleRow(
    val id: String,
    val page: Int?,
    val cid: Long?,
    val kind: ItemKind,
    val quote: String,
    val en: String,
    val zh: String,
    val second: Int?,
) {
    fun title(language: TitleLanguage) =
        when (language) {
            TitleLanguage.EN -> en
            TitleLanguage.ZH -> zh
            TitleLanguage.ORIGINAL -> quote
        }
}

internal data class Credited(
    val sourceId: String,
    val page: Int?,
    val role: String,
    val name: String,
    val evidence: String,
)

internal data class ManuscriptResult(val rows: List<TitleRow>, val credits: List<Credited>) {
    fun headline(id: String, lang: TitleLanguage): String? =
        if (lang == TitleLanguage.ORIGINAL) null else rows.singleOrNull { it.id == id }?.title(lang)
}

private val figures = Regex("""\p{Nd}+""")
private val catalogue =
    Regex("""(?i)(?<![A-Z])(?:op(?:us)?|bwv|woo|kv?|hob|rv|hwv|d|s|sz|b)\.?\s*\d+(?:[./:-]\d+)*""")
private val prohibited = Regex("""https?://|www\.|[\p{Cc}\p{Cf}<>]""", RegexOption.IGNORE_CASE)
// Guard common additions that a model may know but an uploader never supplied. Translation is
// not a discography lookup: these aliases are vetoes only, never used to populate a title.
private val protectedNames =
    listOf(
        listOf("beethoven", "贝多芬", "貝多芬"),
        listOf("mozart", "莫扎特", "莫札特"),
        listOf("bach", "巴赫"),
        listOf("chopin", "肖邦", "蕭邦", "萧邦"),
        listOf("schubert", "舒伯特"),
        listOf("schumann", "舒曼"),
        listOf("brahms", "勃拉姆斯", "布拉姆斯"),
        listOf("liszt", "李斯特"),
        listOf("cortot", "科尔托", "科爾托", "柯尔托"),
        listOf("schnabel", "施纳贝尔", "施納貝爾"),
        listOf("rachmaninov", "rachmaninoff", "拉赫玛尼诺夫", "拉赫曼尼諾夫"),
    )
private val generic =
    Regex(
        """(?i)^(?:p(?:art)?|track|disc|cd|未知|未命名|无题|分p|音轨|片段|video|untitled|unknown)[\s._#-]*\d*$"""
    )

private fun normalizeCatalogue(s: String) =
    s.lowercase().replace(Regex("""[\s.]|us(?=\d)"""), "").replace("opus", "op")

// Tone and nicknames are particularly easy to hallucinate from an opus number alone. Veto
// added keys/subtitles; translating an explicitly printed one remains fine.
private val keyEn =
    Regex("""(?i)(?<![a-z])([a-g])(?:[\s-]*(flat|sharp|♯|♭|#))?[-\s]*(major|minor)\b""")
private val keyZh = Regex("""([升降]?)([A-Ga-g])(?:[\s-]*)([大小])调""")

private fun keys(s: String): Set<String> = buildSet {
    keyEn.findAll(s).forEach { m ->
        add(
            m.groupValues[1].uppercase() +
                when (m.groupValues[2].lowercase()) {
                    "flat",
                    "♭" -> "b"
                    "sharp",
                    "♯",
                    "#" -> "#"
                    else -> ""
                } +
                if (m.groupValues[3].equals("minor", true)) "-" else "+"
        )
    }
    keyZh.findAll(s.replace('調', '调')).forEach { m ->
        add(
            m.groupValues[2].uppercase() +
                when (m.groupValues[1]) {
                    "降" -> "b"
                    "升" -> "#"
                    else -> ""
                } +
                if (m.groupValues[3] == "小") "-" else "+"
        )
    }
}

private val nicknames =
    listOf(
        listOf("moonlight", "月光"),
        listOf("pathétique", "pathetique", "悲怆", "悲愴"),
        listOf("appassionata", "热情", "熱情"),
        listOf("funeral march", "葬礼进行曲", "葬禮進行曲"),
        listOf("winter wind", "冬风", "冬風"),
        listOf("revolutionary", "革命"),
        listOf("waldstein", "瓦尔德施泰因", "华尔斯坦"),
    )

private fun supportedTitle(value: String, quote: String): Boolean {
    if (!keys(quote).containsAll(keys(value))) return false
    if (
        (protectedNames + nicknames).any { aliases ->
            aliases.any { value.contains(it, true) } && aliases.none { quote.contains(it, true) }
        }
    )
        return false
    if (value.isBlank() || value.length > 200 || prohibited.containsMatchIn(value)) return false
    val seen = figures.findAll(quote).map { it.value.trimStart('0') }.toSet()
    if (figures.findAll(value).any { it.value.trimStart('0') !in seen }) return false
    val codes = catalogue.findAll(quote).map { normalizeCatalogue(it.value) }.toSet()
    return catalogue.findAll(value).all { normalizeCatalogue(it.value) in codes }
}

private val roleLabels =
    mapOf(
        "performer" to Regex("""(?i)perform|演奏|独奏|獨奏|主奏|演出|played by|interpr[ée]t"""),
        "piano" to Regex("""(?i)piano|pianist|钢琴|鋼琴|klavier"""),
        "violin" to Regex("""(?i)violin|violon|小提琴|geige"""),
        "cello" to Regex("""(?i)cello|violoncelle|大提琴"""),
        "conductor" to Regex("""(?i)conduct|指挥|指揮|dirig"""),
        "ensemble" to Regex("""(?i)orchestra|quartet|trio|ensemble|orchester|乐团|樂團|重奏团|重奏團"""),
        "voice" to Regex("""(?i)soprano|baritone|tenor|singer|vocal|演唱|声乐|聲樂"""),
    )
private val uploader = Regex("""(?i)\bup\s*主|投稿|上传者|上傳者|uploader|转载|轉載|搬运|搬運""")

/**
 * No model-supplied BV/CID/index or second ever becomes a player target. Only local evidence IDs
 * do.
 */
internal fun validateReply(raw: String, e: ManuscriptEvidence): ManuscriptResult {
    if (raw.length > 512_000) throw ManuscriptLimit()
    val json =
        try {
            JSONObject(raw)
        } catch (_: Exception) {
            throw ManuscriptInvalid()
        }
    val items = json.optJSONArray("items") ?: throw ManuscriptInvalid()
    val credits = json.optJSONArray("credits") ?: throw ManuscriptInvalid()
    if (items.length() > 1300 || credits.length() > 300) throw ManuscriptLimit()
    val parts = e.selected.associateBy { it.page }
    val year = Regex("""(?<!\d)(?:17|18|19|20)\d\d(?!\d)""")
    val yearsByScope =
        e.lines
            .groupBy { it.page }
            .mapValues { (_, sources) ->
                sources
                    .flatMap { line -> year.findAll(line.text).map { it.value }.toList() }
                    .toSet()
            }
    val validated =
        buildList {
                for (i in 0 until items.length()) {
                    val row = items.optJSONArray(i) ?: continue
                    if (row.length() != 5 || (0..4).any { row.opt(it) !is String }) continue
                    val s = e.byId[row.getString(0)] ?: continue
                    val quote = row.getString(1).trim()
                    val kind =
                        ItemKind.entries.firstOrNull { it.name == row.getString(2) } ?: continue
                    val en = row.getString(3).trim()
                    val zh = row.getString(4).trim()
                    if (
                        generic.matches(quote) ||
                            quote.length !in 2..400 ||
                            !s.text.contains(quote) ||
                            !quote.any(Char::isLetter) ||
                            !supportedTitle(en, quote) ||
                            !supportedTitle(zh, quote)
                    )
                        continue
                    // Never choose between competing years. Leave the raw title available instead.
                    if (
                        (year.containsMatchIn(en) || year.containsMatchIn(zh)) &&
                            (yearsByScope[s.page].orEmpty() + yearsByScope[null].orEmpty()).size > 1
                    )
                        continue
                    val page = s.page?.let(parts::get)
                    add(TitleRow(s.id, page?.page, page?.cid, kind, quote, en, zh, s.second))
                }
            }
            .distinct()
            .groupBy { it.id to it.quote }
            .values
            .mapNotNull { it.singleOrNull() }
    val marked =
        buildList {
                for (i in 0 until credits.length()) {
                    val r = credits.optJSONArray(i) ?: continue
                    if (r.length() != 4 || (0..3).any { r.opt(it) !is String }) continue
                    val s = e.byId[r.getString(0)] ?: continue
                    val quote = r.getString(1).trim()
                    val name = r.getString(2).trim()
                    val role = r.getString(3)
                    val labels = roleLabels[role] ?: continue
                    if (
                        quote.length !in 3..240 ||
                            !s.text.contains(quote) ||
                            name.length !in 2..100 ||
                            !name.any(Char::isLetter) ||
                            !quote.contains(name) ||
                            !labels.containsMatchIn(quote) ||
                            uploader.containsMatchIn(quote) ||
                            prohibited.containsMatchIn(name)
                    )
                        continue
                    // A work called “Piano Sonata by Beethoven” is not a performance credit. The
                    // explicit role and named musician must be immediate neighbours with a credit
                    // separator.
                    val roleQuote = quote.replace(name, "§")
                    if (
                        labels.findAll(roleQuote).none { hit ->
                            val pos = roleQuote.indexOf('§')
                            val gap =
                                if (pos < hit.range.first)
                                    roleQuote.substring(pos + 1, hit.range.first)
                                else roleQuote.substring(hit.range.last + 1, pos)
                            gap.length <= 8 &&
                                gap.all { it.isWhitespace() || it in "：:,，·—–-()（）/|" }
                        }
                    )
                        continue
                    add(Credited(s.id, s.page, role, name, quote))
                }
            }
            .distinct()
    return ManuscriptResult(validated, marked)
}

/**
 * Respect official chapters wholesale. For fallback, disagreeing labels at the same coordinate are
 * suppressed.
 */
internal fun derivedChapters(
    result: ManuscriptResult,
    e: ManuscriptEvidence,
    cid: Long,
    language: TitleLanguage,
): List<Pair<Int, String>> {
    val part = e.selected.singleOrNull { it.cid == cid } ?: return emptyList()
    val byTime =
        e.lines.filter { it.page == part.page && it.second != null }.groupBy { it.second!! }
    return result.rows
        .filter { it.cid == cid && it.page == part.page && it.second != null }
        .groupBy { it.second!! }
        .toSortedMap()
        .mapNotNull { (time, rows) ->
            if (byTime[time].orEmpty().map { it.text.trim().lowercase() }.distinct().size != 1)
                return@mapNotNull null
            rows.map { it.title(language) }.distinct().singleOrNull()?.let { time to it }
        }
}

internal fun arrStrings(vararg strings: String): JSONArray =
    JSONArray().also { a -> strings.forEach { a.put(it) } }
