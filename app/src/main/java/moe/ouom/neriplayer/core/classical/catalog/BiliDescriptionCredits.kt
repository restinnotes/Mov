package moe.ouom.neriplayer.core.classical.catalog

private val partHeading = Regex(
    """(?i)^\s*(?:(?:\[|【|\(|（)\s*(?:(?:分\s*)?P\s*)?(\d{1,3})\s*[\]】\)）]|第\s*(\d{1,3})\s*P(?!\d)|(?:分\s*P|P|disc|cd|part|track)\s*(\d{1,4})(?!\d)(?=$|[\s:：.、)–—-]|\p{IsHan})|0?(\d{1,3})[.、\)）](?!\d))[\s:：.、)–—-]*"""
)

private val credit = Regex(
    """(?i)(?:^(?:(?:recorded|recording|matrix|take|rec\.?|conducted|performed)\b|[录錄]音|指[挥揮]|演奏)|(?:[钢鋼]琴|[小中大]提琴|[乐樂][团團]|[乐樂][队隊]|合唱[团團]|指[挥揮]|\b(?:piano|violin|cello|conductor|orchestra|philharmonic|quartet|trio|ensemble|choir|soprano|tenor|baritone|bass))$)"""
)

private val proseBio = Regex(
    """(?i)(?:师从|師從|弟子|学生包括|學生包括|门生|門生|创立|創立|出生于|出生於|生于\d|生於\d|逝世|去世|相较于|相較於|相比之下|媲美|影响包括|影響包括|简介中|簡介中|有人提到|乐评|樂評|誉为|譽為|灵魂人物|靈魂人物|艺术成就|藝術成就|艺术根基|藝術根基|生涯中|堪称|堪稱|值得一听|值得一聽|studied\s+with|pupil\s+of|pupils\s+includ|students\s+includ|born\s+in\s+\d|died\s+in\s+\d|compared\s+to|influenced\s+by|biography|\b(?:was|is)\s+an?\s+(?:german|french|russian|hungarian|polish|austrian|italian|british|american|czech|dutch|swiss|soviet|japanese|chinese|spanish|romanian|swedish|norwegian|finnish|belgian|canadian|australian|classical)\b|founded\s+in\s+\d|one\s+of\s+the\s+(?:greatest|most\s+famous|most\s+celebrated))"""
)

private val proseEnglishSentences = Regex("""\.\s+[A-Z]""")

private val chatterNoise = Regex(
    """(?i)(?:一键三连|一鍵三連|欢迎关注|歡迎關注|求关注|投币|点赞|點讚|转发|轉發|下载自|下載自|搬运自|搬運自|侵删|侵刪|https?://|www\.|bv1[0-9a-z]{9})"""
)

private val structuredCredit = Regex(
    """(?:[:：/|–—]|\s-\s|[\[(（【]\s*(?:19|20)\d{2})"""
)

private fun isProseLine(trimmed: String): Boolean {
    if (proseBio.containsMatchIn(trimmed)) return true
    if (trimmed.length > 160 && (trimmed.contains('。') || proseEnglishSentences.containsMatchIn(trimmed))) return true
    return false
}

internal fun biliPartDescriptionHeading(description: String, partIndex: Int?): String {
    if (partIndex == null) return ""
    return description.take(16384).lineSequence().take(200).firstNotNullOfOrNull { line ->
        val marker = partHeading.find(line) ?: return@firstNotNullOfOrNull null
        if (marker.groupValues.drop(1).firstNotNullOfOrNull(String::toIntOrNull) == partIndex)
            line.substring(marker.range.last + 1).trim().takeIf { it.isNotEmpty() && !isProseLine(it) }?.take(512)
        else null
    }.orEmpty()
}

private val production = Regex("""^(?:producer|engineer|制作人|製作人)\s*[:：–—-]""", RegexOption.IGNORE_CASE)
internal fun biliDescriptionCredits(description: String, partIndex: Int?): String {
    val common = mutableListOf<String>()
    val selected = mutableListOf<String>()
    var section: Int? = null
    description.take(16384).lineSequence().take(200).forEach { raw ->
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@forEach
        val marker = partHeading.find(raw)
        if (marker != null) {
            section = marker.groupValues.drop(1).firstNotNullOfOrNull(String::toIntOrNull)
            val body = raw.substring(marker.range.last + 1).trim()
            if (section != null && section == partIndex && body.isNotEmpty() && !isProseLine(body)) {
                selected += body
            }
        } else if (!isProseLine(trimmed) && !chatterNoise.containsMatchIn(trimmed)) {
            if (section == partIndex && partIndex != null && trimmed.length <= 160) {
                selected += trimmed
            } else if (section == null && !production.containsMatchIn(trimmed) &&
                (partIndex == null || (trimmed.length <= 96 && trimmed.none { it in "。！？" })) &&
                (credit.containsMatchIn(trimmed) || (trimmed.length <= 96 && structuredCredit.containsMatchIn(trimmed)))) {
                common += trimmed
            }
        }
    }
    // Common credits live before the numbered sections. Unknown or missing part numbers must
    // never import performers from another member of the same anthology.
    val local = selected.take(24)
    val global = common.take(24 - local.size)
    return (local + global).distinct().joinToString("\n").take(3000)
}
