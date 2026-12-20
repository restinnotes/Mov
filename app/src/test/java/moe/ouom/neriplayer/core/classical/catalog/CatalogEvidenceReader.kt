package moe.ouom.neriplayer.core.classical.catalog

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Black-box adapter. The predictor sees only inputs, never expectations or comparison pairs. */
internal object CatalogEvidenceReader {
    fun predict(row: JSONObject, engine: RecognitionEngine): JSONObject {
        val sid = row.getString("source_id")
        val r =
            engine.recognize(
                PlayableSource(
                    sid,
                    sid,
                    row.optString("title"),
                    row.optString("part"),
                    row.optString("uploader"),
                    row.optString("description"),
                )
            )
        fun only(kind: YearKind): Any =
            r.years.filter { it.kind == kind }.map { it.year }.distinct().singleOrNull()
                ?: JSONObject.NULL
        return JSONObject()
            .put("id", row.optString("id"))
            .put("status", if (r.kind == ContentKind.LECTURE) "COMMENTARY" else r.kind.name)
            .put("composer_ids", JSONArray(r.composers.map { it.id }))
            .put("work_ids", JSONArray(r.works.map { it.id }))
            .put("performer_ids", JSONArray(r.performers.map { it.id }))
            .put("arranger_ids", JSONArray(r.arrangers.map { it.id }))
            .put("unknown_orchestra", r.unknownOrchestra)
            .put("recording_year", only(YearKind.RECORDING))
            .put("release_year", only(YearKind.REISSUE))
            .put(
                "composition_years",
                JSONArray(r.years.filter { it.kind == YearKind.COMPOSITION }.map { it.year }),
            )
            .put("cluster_id", r.deDuplicationKey)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val engine = RecognitionEngine(bootstrapFixture())
        // 'benchmark.py --inputs' produces JSON lines; stdout contains only the recognizer output.
        generateSequence(::readlnOrNull).filter(String::isNotBlank).forEach {
            println(predict(JSONObject(it), engine))
        }
    }
}

class CatalogEvidenceReaderTest {
    @Test
    fun independentBuilderGoldCorpus() = checkSuite("recognition-cases.json")

    @Test
    fun thirtyDayDeviceTitleCorpus() = checkSuite("device-title-cases.json")

    private fun checkSuite(name: String) {
        val f =
            listOf(
                    File("src/test/resources/classical", name),
                    File("app/src/test/resources/classical", name),
                )
                .first(File::isFile)
        val suite = JSONObject(f.readText())
        val engine = RecognitionEngine(bootstrapFixture())
        val predictions = mutableMapOf<String, JSONObject>()
        for (case in suite.getJSONArray("cases").objects()) {
            val id = case.getString("id")
            val prediction = CatalogEvidenceReader.predict(case.getJSONObject("input"), engine)
            predictions[id] = prediction
            val expected = case.getJSONObject("expect")
            for (key in expected.keys()) {
                val value = expected.get(key)
                val got = prediction.get(key)
                if (value is JSONArray)
                    assertEquals(
                        id + "/" + key,
                        (0 until value.length()).map { value.get(it).toString() }.sorted(),
                        (0 until (got as JSONArray).length())
                            .map { got.get(it).toString() }
                            .sorted(),
                    )
                else assertEquals(id + "/" + key, value, got)
            }
            val never = case.optJSONObject("never")
            if (never != null)
                for (key in never.keys()) {
                    assertTrue(
                        id + "/" + key,
                        prediction
                            .getJSONArray(key)
                            .texts()
                            .intersect(never.getJSONArray(key).texts().toSet())
                            .isEmpty(),
                    )
                }
        }
        for (pair in suite.getJSONArray("cluster_comparisons").objects()) {
            val (a, b) = pair.getJSONArray("ids").texts()
            assertEquals(
                a + " / " + b,
                pair.getBoolean("same"),
                predictions.getValue(a).getString("cluster_id") ==
                    predictions.getValue(b).getString("cluster_id"),
            )
        }
    }
}
