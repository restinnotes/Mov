package moe.ouom.neriplayer.core.classical.catalog

import android.content.Context
import moe.ouom.neriplayer.core.demo.MovDemoStub
import org.json.JSONArray

// Optional recording fixture lives in the isolated app directory, never in APK assets.
// Restore only title and classification data, using local IDs instead of account/source IDs.
internal fun MovDemoStub.reviewRecords(context: Context): List<RecordingRecognition> {
    check(enabled)
    val file = context.getExternalFilesDir(null)?.resolve("review-seed.json")
    if (file == null || !file.isFile) {
        return statsBundle(context)?.evidence?.values.orEmpty().map { r ->
            // The display stub uses invented IDs. Keep its credits resolvable after editing.
            r.copy(
                composer = r.composer?.let { it.copy(id = "review:${it.name}") },
                performers = r.performers.map { it.copy(id = "review:${it.name}") }
            )
        }
    }
    val rows = JSONArray(file.readText())
    fun JSONArray.names(key: Int): List<String> = getJSONArray(key).let { a ->
        List(a.length()) { a.getString(it) }
    }
    return List(rows.length()) { i ->
        val row = rows.getJSONArray(i)
        val composers = row.names(4).map { Composer("review:$it", it) }
        val title = row.getString(2)
        RecordingRecognition(
            kind = ContentKind.valueOf(row.getString(6)),
            source = PlayableSource(
                id = "demo:$i:$title", groupId = "demo:" + row.getInt(0),
                parentTitle = row.getString(7), partTitle = title,
                partIndex = row.optInt(1).takeIf { it > 0 }
            ),
            composer = composers.singleOrNull(),
            programComposers = composers.takeIf { it.size > 1 }.orEmpty(),
            performers = row.names(3).map { Performer("review:$it", it, emptySet()) },
            works = row.names(5).map { Work("demo:$it", it, composers.firstOrNull()?.id.orEmpty()) }
        )
    }
}
