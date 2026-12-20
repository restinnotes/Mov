package moe.ouom.neriplayer.core.classical.catalog

private val partHeading = Regex(
    """(?i)^\s*(?:(?:\[|【)\s*(?:分\s*)?P\s*(\d{1,4})\s*[\]】]|(?:分\s*P|P|disc|cd|part)\s*(\d{1,4})(?!\d)(?=$|[\s:：.、)–—-]|\p{IsHan})|0?(\d{1,3})[.、](?!\d))[\s:：.、)–—-]*"""
)

private val credit = Regex(
    """(?ix)(?:作曲(?!家)|演奏|指[挥揮]|[录錄]音|改[编編]|[钢鋼]琴|來源|来源|原始[录錄]音|原始演出[档檔]案[号號]|档案号|檔案號|录音编号|錄音編號|矩阵号|矩陣號|小提琴|大提琴|中提琴|羽管[键鍵]琴|管[风風]琴|[长長]笛|雙簧管|双簧管|[单單]簧管|[圆圓]号|[乐樂][团團]|[团團](?=\s*$|[\s:：/])|[独獨]奏|[男女][高中低]音|合唱|\b(?:matrix|take|recording|rec|performer|piano|pianist|conductor|orchestra|philharmonic|philharmoniker|symphony|violin|cello|source|soprano|baritone|tenor|bass|alto|quartet|ensemble|choir|chorus|harpsichord|organ|viola|flute|oboe|clarinet|horn|trumpet|dir|cond|pf|vn|vc|vla|live|recorded|venue|label|album|cd|disc|track)\b)"""
)

internal fun biliPartDescriptionHeading(description: String, partIndex: Int?): String {
    if (partIndex == null) return ""
    return description.take(16384).lineSequence().take(200).firstNotNullOfOrNull { line ->
        val marker = partHeading.find(line) ?: return@firstNotNullOfOrNull null
        if (marker.groupValues.drop(1).firstNotNullOfOrNull(String::toIntOrNull) == partIndex)
            line.substring(marker.range.last + 1).trim().takeIf { it.isNotEmpty() }?.take(512)
        else null
    }.orEmpty()
}

internal fun biliDescriptionCredits(description: String, partIndex: Int?): String {
    val common = mutableListOf<String>()
    val selected = mutableListOf<String>()
    var section: Int? = null
    description.take(16384).lineSequence().take(200).forEach { raw ->
        val marker = partHeading.find(raw)
        if (marker != null) {
            section = marker.groupValues.drop(1).firstNotNullOfOrNull(String::toIntOrNull)
            val body = raw.substring(marker.range.last + 1).trim()
            if (section != null && section == partIndex && body.isNotEmpty()) selected += body
        } else if (credit.containsMatchIn(raw)) {
            if (section == null) common += raw.trim()
            else if (section == partIndex) selected += raw.trim()
        }
    }
    // Common credits live before the numbered sections. Unknown or missing part numbers must
    // never import performers from another member of the same anthology.
    val local = selected.take(24)
    val global = common.take(24 - local.size)
    return (local + global).distinct().joinToString("\n").take(3000)
}
