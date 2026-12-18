package moe.ouom.neriplayer.core.classical.manuscript

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal data class ManuscriptPart(
    val page: Int,
    val cid: Long,
    val title: String,
    val seconds: Int,
)

internal data class ManuscriptSource(
    val bv: String,
    val title: String,
    val description: String,
    val parts: List<ManuscriptPart>,
) {
    init {
        require(
            Regex("BV[A-Za-z0-9]{1,20}").matches(bv) &&
                parts.isNotEmpty() &&
                parts.all { it.page > 0 && it.cid > 0 } &&
                parts.distinctBy { it.cid }.size == parts.size &&
                parts.distinctBy { it.page }.size == parts.size
        )
    }

    val signature: String by lazy {
        digest(
            JSONArray()
                .put(bv)
                .put(title)
                .put(description)
                .put(
                    JSONArray().also { a ->
                        parts.forEach {
                            a.put(
                                JSONArray().put(it.page).put(it.cid).put(it.seconds).put(it.title)
                            )
                        }
                    }
                )
                .toString()
        )
    }
}

internal data class SourceLine(
    val id: String,
    val page: Int?,
    val text: String,
    val second: Int? = null,
)

internal data class OfficialCue(val cid: Long, val second: Int, val label: String)

internal class ManuscriptLimit : Exception()

internal class ManuscriptInvalid : Exception()

internal fun digest(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") {
        "%02x".format(it)
    }

private val pageTag = Regex("""(?i)(?<![\p{L}\d])P\s*0*(\d{1,4})(?!\d)|第\s*0*(\d{1,4})\s*[pP]""")
private val coordinates =
    Regex("""(?<![\d:])(?:(\d{1,3}):([0-5]\d):([0-5]\d)|(\d{1,3}):([0-5]\d))(?![\d:])""")
private val contacts =
    Regex(
        """(?i)https?://\S+|\S+@\S+\.\S+|(?<!\S)@[\p{L}\d_.-]+|(?:SESSDATA|MUSIC_U|bili_jct|Authorization)\s*[:=]\s*\S+|(?:sk-|Bearer\s+)[a-zA-Z0-9_.-]{12,}"""
    )

private fun clean(s: String) =
    s.replace(contacts, " ").replace(Regex("""[\p{Cc}\p{Cf}]+"""), " ").trim()

private fun clock(m: MatchResult): Int =
    if (m.groupValues[1].isNotEmpty())
        m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()
    else m.groupValues[4].toInt() * 60 + m.groupValues[5].toInt()

internal class ManuscriptEvidence(
    val source: ManuscriptSource,
    val selected: List<ManuscriptPart>,
    val lines: List<SourceLine>,
) {
    val byId = lines.associateBy { it.id }
    /** Flat rows keep a 200-part run compact. Nothing from account, playback history or library. */
    val packet: String by lazy {
        JSONObject()
            .put("bv", source.bv)
            .put(
                "p_cid_seconds",
                JSONArray().also { a ->
                    selected.forEach { a.put(JSONArray().put(it.page).put(it.cid).put(it.seconds)) }
                },
            )
            .put(
                "evidence_id_page_text",
                JSONArray().also { a ->
                    lines.forEach {
                        a.put(JSONArray().put(it.id).put(it.page ?: JSONObject.NULL).put(it.text))
                    }
                },
            )
            .toString()
    }
    val fingerprint: String by lazy {
        digest("mov-manuscript-v1:" + source.signature + ":" + packet)
    }
}

internal fun collectEvidence(
    source: ManuscriptSource,
    range: IntRange?,
    commentBodies: List<String> = emptyList(),
    pasted: String = "",
    official: List<OfficialCue> = emptyList(),
): ManuscriptEvidence {
    val allPages = source.parts.associateBy { it.page }
    val selected = source.parts.filter { range == null || it.page in range }
    if (selected.isEmpty() || selected.size > 250) throw ManuscriptLimit()
    val selectedIds = selected.map { it.page }.toSet()
    val lines = mutableListOf<SourceLine>()
    clean(source.title)
        .take(400)
        .takeIf { it.isNotBlank() }
        ?.let { lines += SourceLine("t", null, it) }
    for (p in selected) clean(p.title)
        .take(400)
        .takeIf { it.isNotBlank() }
        ?.let { lines += SourceLine("p" + p.page, p.page, it) }
    fun block(raw: String, prefix: String, timedOnly: Boolean) {
        var explicitPage: Int? = null
        var invalidScope = false
        raw.take(24000).lineSequence().take(550).forEachIndexed { n, original ->
            val line = clean(original)
            if (line.isEmpty()) {
                explicitPage = null
                invalidScope = false
                return@forEachIndexed
            }
            val tags =
                pageTag
                    .findAll(line)
                    .map { (it.groups[1] ?: it.groups[2])!!.value.toInt() }
                    .distinct()
                    .toList()
            if (tags.isNotEmpty()) {
                explicitPage = tags.singleOrNull()?.takeIf { it in allPages }
                invalidScope = explicitPage == null
            }
            if (invalidScope) return@forEachIndexed
            val scope = explicitPage ?: source.parts.singleOrNull()?.page
            if (scope != null && scope !in selectedIds) return@forEachIndexed
            val normalized = line.replace('：', ':')
            val matches = coordinates.findAll(normalized).toList()
            // A line containing multiple positions is not a safe chapter boundary.
            val one = matches.singleOrNull()
            if (timedOnly && (one == null || scope == null)) return@forEachIndexed
            if (one != null && scope == null)
                return@forEachIndexed // communal timestamps have no implicit P1
            if (line.length > 400) return@forEachIndexed
            val second =
                one?.let(::clock)?.takeIf { s ->
                    scope != null && s >= 0 && s < (allPages[scope]?.seconds ?: 0)
                }
            if (one != null && second == null) return@forEachIndexed
            val label =
                if (one == null) line
                else
                    normalized
                        .removeRange(one.range)
                        .replace(pageTag, "")
                        .trim(' ', '-', '|', ':', '：', '｜', '•', '[', ']')
            if (label.isBlank() || !label.any(Char::isLetter)) return@forEachIndexed
            lines += SourceLine(prefix + n, scope, label, second)
        }
    }
    block(source.description, "d", false)
    commentBodies.take(20).forEachIndexed { i, text -> block(text, "c${i}_", true) }
    block(pasted, "m", true)
    selected.forEach { p ->
        official
            .asSequence()
            .filter { it.cid == p.cid && it.second in 0 until p.seconds }
            .take(150)
            .forEachIndexed { i, cue ->
                clean(cue.label).take(400).takeIf(String::isNotBlank)?.let {
                    lines += SourceLine("o${p.page}_$i", p.page, it, cue.second)
                }
            }
    }
    val e = ManuscriptEvidence(source, selected, lines)
    if (e.packet.toByteArray().size > 100_000) throw ManuscriptLimit()
    return e
}
