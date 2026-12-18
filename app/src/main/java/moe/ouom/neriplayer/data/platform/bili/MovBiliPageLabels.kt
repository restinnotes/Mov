package moe.ouom.neriplayer.data.platform.bili

import android.content.Context

/** Official CID → P labels only. Never part of an album, history key, queue or resume lookup.
 * Call from IO. Small bounded cache, independently disposable; no migration or network request. */
internal object MovBiliPageLabels {
    private const val PREFS = "mov_bili_display_pages_v1"
    private const val LIMIT = 64
    private val validBv = Regex("BV[A-Za-z0-9]{1,20}")

    @Synchronized
    fun record(context: Context, bv: String, pages: Map<Long, Int>) {
        if (!validBv.matches(bv)) return
        val encoded = pages.entries.asSequence().filter { it.key > 0 && it.value > 0 }
            .take(2048).joinToString(",") { "${it.key}:${it.value}" }
        if (encoded.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val order = prefs.getString("_keys", "").orEmpty().split(',').filter(String::isNotEmpty)
        if (order.lastOrNull() == bv && prefs.getString(bv, null) == encoded) return
        val updated = order.filterNot { it == bv } + bv
        val editor = prefs.edit()
        updated.dropLast(LIMIT.coerceAtMost(updated.size)).forEach(editor::remove)
        editor.putString("_keys", updated.takeLast(LIMIT).joinToString(",")).putString(bv, encoded).apply()
    }

    fun read(context: Context, bv: String): Map<Long, Int> {
        if (!validBv.matches(bv)) return emptyMap()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(bv, null) ?: return emptyMap()
        return raw.split(',').mapNotNull { item ->
            val cid = item.substringBefore(':').toLongOrNull()
            val page = item.substringAfter(':', "").toIntOrNull()
            if (cid != null && cid > 0 && page != null && page > 0) cid to page else null
        }.toMap()
    }
}
