package moe.ouom.neriplayer.ui.screen.source

/**
 * Timestamp links inside Bilibili comments, e.g. "12:34" or "1:02:15".
 * Pure parsing: projection only, never a filter — every normal comment renders.
 */
data class TimestampLink(
    /** Start offset (inclusive) in the original message. */
    val start: Int,
    /** End offset (exclusive) in the original message. */
    val endExclusive: Int,
    val positionMs: Long
)

// Match a whole clock token, never a valid-looking suffix of a malformed or out-of-range one.
private val TimestampPattern = Regex("""(?<![0-9])(?<![0-9]:)([0-9]{1,4}):([0-9]{2})(?::([0-9]{2}))?(?![0-9]|:[0-9])""")

private const val MAX_SECONDS = 24L * 60 * 60

fun parseTimestampLinks(message: String): List<TimestampLink> {
    if (message.isEmpty()) return emptyList()
    val out = ArrayList<TimestampLink>(2)
    for (match in TimestampPattern.findAll(message)) {
        val first = match.groupValues[1].toLong()
        val second = match.groupValues[2].toLong()
        val third = match.groups[3]?.value?.toLong()
        val totalSec = if (third == null) {
            if (second > 59L) continue
            first * 60L + second
        } else {
            if (match.groupValues[1].length > 2 || second > 59L || third > 59L) continue
            first * 3600L + second * 60L + third
        }
        if (totalSec > MAX_SECONDS) continue
        out += TimestampLink(
            start = match.range.first,
            endExclusive = match.range.last + 1,
            positionMs = totalSec * 1000L
        )
    }
    return out
}
