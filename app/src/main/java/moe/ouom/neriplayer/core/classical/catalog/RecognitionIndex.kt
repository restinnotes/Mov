package moe.ouom.neriplayer.core.classical.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sidecar index entries are replaceable, not synced library records. Keep one per playable source;
 * a changed title, part, uploader, credit, dictionary revision or filled shard invalidates the row.
 */
internal class RecognitionIndex(private val disk: BytesKv) {
    private data class Key(val source: PlayableSource, val dictionary: String)

    private val recent = Lru<Key, RecordingRecognition>(192)

    fun clearMemory() {
        recent.clear()
    }

    private fun identity(s: PlayableSource) = CatalogKeys.sha256(s.id.toByteArray())

    private fun fingerprint(s: PlayableSource, version: String): String {
        val fields =
            listOf(
                version,
                s.id,
                s.groupId,
                s.parentTitle,
                s.partTitle,
                s.uploader,
                s.description,
                s.artistCredit,
                s.partIndex.toString(),
                s.partCatalogue,
            )
        return CatalogKeys.sha256(
            fields.joinToString("") { it.length.toString() + ":" + it }.toByteArray()
        )
    }

    fun find(s: PlayableSource, version: String): RecordingRecognition? {
        val key = Key(s, version)
        recent[key]?.let {
            return it
        }
        val b = disk.read("recognition:v2", identity(s)) ?: return null
        return try {
            val obj = JSONObject(String(b, Charsets.UTF_8))
            if (obj.getString("fingerprint") != fingerprint(s, version)) return null
            val value =
                RecordingRecognition(
                    ContentKind.valueOf(obj.getString("kind")),
                    s,
                    obj.optJSONObject("composer")?.let(::composerOf),
                    obj.optJSONArray("works").objects().mapNotNull(::workOf),
                    obj.optJSONArray("performers").objects().mapNotNull(::performerOf),
                    obj.str("cluster")?.let(::PerformanceCluster),
                    obj.getBoolean("unknownOrchestra"),
                    obj.optJSONArray("candidates").texts(),
                    obj.optJSONArray("arrangers").objects().mapNotNull(::performerOf),
                    obj.optJSONArray("years").objects().map {
                        YearEvidence(it.getInt("year"), YearKind.valueOf(it.getString("kind")))
                    },
                    obj.optJSONArray("catalogueIssues").texts().toSet(),
                    obj.optJSONArray("composers").objects().mapNotNull(::composerOf).takeIf { it.size > 1 }.orEmpty(),
                )
            recent[key] = value
            value
        } catch (_: org.json.JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun put(r: RecordingRecognition, version: String) {
        val s = r.source
        fun person(p: Performer) =
            JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("roles", JSONArray(p.roles.toList()))
                .put("birth", p.birth)
                .put("death", p.death)
        val obj =
            JSONObject()
                .put("fingerprint", fingerprint(s, version))
                .put("kind", r.kind.name)
                .put(
                    "composer",
                    r.composer?.let {
                        JSONObject().put("id", it.id).put("name", it.name).put("period", it.period)
                    },
                )
                .put(
                    "works",
                    JSONArray(
                        r.works.map {
                            JSONObject()
                                .put("id", it.id)
                                .put("name", it.name)
                                .put("composer_id", it.composerId)
                                .put("genre", it.genre)
                                .put("period", it.period)
                                .put("solo_role", it.soloRole)
                                .put("catalog", it.catalogue)
                        }
                    ),
                )
                .put("composers", JSONArray(r.composers.map {
                    JSONObject().put("id", it.id).put("name", it.name).put("period", it.period)
                }))
                .put("performers", JSONArray(r.performers.map(::person)))
                .put("arrangers", JSONArray(r.arrangers.map(::person)))
                .put("cluster", r.performanceCluster?.id)
                .put("candidates", JSONArray(r.candidates))
                .put("unknownOrchestra", r.unknownOrchestra)
                .put(
                    "years",
                    JSONArray(
                        r.years.map { JSONObject().put("year", it.year).put("kind", it.kind.name) }
                    ),
                )
                .put("catalogueIssues", JSONArray(r.catalogueIssues.toList()))
        disk.write("recognition:v2", identity(s), obj.toString().toByteArray())
        recent[Key(s, version)] = r
    }
}
