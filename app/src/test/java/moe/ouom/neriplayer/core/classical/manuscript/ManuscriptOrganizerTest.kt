package moe.ouom.neriplayer.core.classical.manuscript

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ManuscriptOrganizerTest {
    private val bv = "BV1Fixture123"

    private fun source(n: Int = 1, d: String = "", title: String = "Chopin · Recital") =
        ManuscriptSource(
            bv,
            title,
            d,
            (1..n).map {
                ManuscriptPart(
                    it,
                    5_000_000_000L + it,
                    if (it == 1) "Prélude Op. 28" else "Allegro " + it,
                    220,
                )
            },
        )

    private val conf =
        ProviderConfig(
            "https://provider.example/v1",
            "chosen-model",
            "fixture-not-a-real-credential",
        )

    private fun row(id: String, q: String, k: String = "TRACK", en: String = q, zh: String = q) =
        arrStrings(id, q, k, en, zh)

    private fun out(vararg rows: JSONArray, credits: JSONArray = JSONArray()) =
        JSONObject()
            .put("items", JSONArray().also { a -> rows.forEach { a.put(it) } })
            .put("credits", credits)
            .toString()

    private class Memory : DraftCache {
        val entries = mutableMapOf<String, String>()

        override fun get(id: String) = entries[id]

        override fun put(id: String, content: String) {
            entries[id] = content
        }
    }

    @Test
    fun twoHundredPartsOneCompletionBothLanguagesAndCache() = runBlocking {
        val e = collectEvidence(source(200), null)
        val cache = Memory()
        var calls = 0
        val backend = Completion { _, x ->
            calls++
            assertEquals(200, x.selected.size)
            assertTrue(x.packet.toByteArray().size < 25_000)
            out(
                row("p1", "Prélude Op. 28", "WORK", "Prelude Op. 28", "前奏曲 Op. 28"),
                row("p200", "Allegro 200", "MOVEMENT"),
            )
        }
        val result = organize(conf, e, cache, backend)
        val last = result.result.rows.last()
        assertEquals(200, last.page)
        assertEquals(5_000_000_200L, last.cid)
        assertEquals("Prelude Op. 28", result.result.headline("p1", TitleLanguage.EN))
        assertEquals("前奏曲 Op. 28", result.result.headline("p1", TitleLanguage.ZH))
        assertNull(result.result.headline("p2", TitleLanguage.EN))
        assertTrue(organize(null, e, cache, backend).fromCache)
        assertEquals(1, calls)
        assertEquals("Prélude Op. 28", e.source.parts.first().title)
    }

    @Test
    fun timingOnlyFromLocalAuthenticatedCoordinates() {
        val e =
            collectEvidence(
                source(3, "P2\n00:10 Adagio\n00:42 Finale\n\n00:12 Unbound\nP3 88:00 Too late"),
                null,
                listOf("P2 00:42 Scherzo", "P9 00:10 Wrong P", "P3 00:58 Largo"),
            )
        assertFalse(
            e.lines.any {
                it.text.contains("Unbound") ||
                    it.text.contains("Too late") ||
                    it.text.contains("Wrong P")
            }
        )
        val timed = e.lines.filter { it.second != null }
        val raw =
            out(
                *(timed.map { row(it.id, it.text) } + listOf(row("p999", "Invented")))
                    .toTypedArray()
            )
        val r = validateReply(raw, e)
        assertEquals(
            listOf(10 to "Adagio"),
            derivedChapters(r, e, 5_000_000_002L, TitleLanguage.EN),
        )
        assertEquals(listOf(58 to "Largo"), derivedChapters(r, e, 5_000_000_003L, TitleLanguage.EN))
        assertTrue(derivedChapters(r, e, 5_000_000_001L, TitleLanguage.EN).isEmpty())
    }

    @Test
    fun unknownEtcStayOriginalEvenIfModelReturnsFacts() {
        val e =
            collectEvidence(
                source(
                    2,
                    "P2\nPiano: Ada Li\nUP主 piano: Wrong Person\nPiano Sonata by Beethoven",
                    "Track 17",
                ),
                null,
            )
        val find: (String) -> String = { text -> e.lines.first { it.text == text }.id }
        val credits =
            JSONArray()
                .put(arrStrings(find("Piano: Ada Li"), "Piano: Ada Li", "Ada Li", "piano"))
                .put(
                    arrStrings(
                        find("UP主 piano: Wrong Person"),
                        "UP主 piano: Wrong Person",
                        "Wrong Person",
                        "piano",
                    )
                )
                .put(
                    arrStrings(
                        find("Piano Sonata by Beethoven"),
                        "Piano Sonata by Beethoven",
                        "Beethoven",
                        "piano",
                    )
                )
                .put(arrStrings(find("Piano: Ada Li"), "Piano: Ada Li", "Someone", "conductor"))
        val raw =
            out(
                row("t", "Track 17", "WORK", "Real performance", "foo"),
                row("p1", "Prélude Op. 28", "WORK", "Op. 27", "前奏曲"),
                row("p2", "Allegro 2", "MOVEMENT", "Beethoven: Allegro 2", "快板 2"),
                row("p1", "not in title"),
                row("unknown", "invented"),
                row("p2", "Allegro 2", "UNRELEASED"),
                credits = credits,
            )
        val r = validateReply(raw, e)
        assertTrue(r.rows.isEmpty())
        assertEquals(listOf("Ada Li"), r.credits.map { it.name })
        assertEquals(2, r.credits.single().page)
    }

    @Test
    fun forecastTimestampsAndWrongCidCannotBeInjected() {
        val e = collectEvidence(source(2), null)
        val r =
            validateReply(out(row("p1", "Prélude Op. 28").put(45), row("p1", "Prélude Op. 28")), e)
        assertEquals(1, r.rows.size)
        assertNull(r.rows[0].second)
        assertEquals(0, derivedChapters(r, e, 5_000_000_001L, TitleLanguage.EN).size)
    }

    @Test
    fun malformedStaysUnchangedAndDoesNotPoisonCache(): Unit = runBlocking {
        val e = collectEvidence(source(), null)
        val cache = Memory()
        try {
            organize(conf, e, cache, Completion { _, _ -> "{oops" })
            fail("malformed")
        } catch (_: ManuscriptInvalid) {}
        assertTrue(cache.entries.isEmpty())
        assertThrows(ManuscriptInvalid::class.java) { validateReply("{\"items\":[]}", e) }
    }

    @Test
    fun invalidOrMissingConfigMakesNoCall() {
        for (cfg in
            listOf(
                null,
                ProviderConfig("http://example.test", "model", "fake"),
                ProviderConfig("https://name:password@example.test", "model", "fake"),
                ProviderConfig("https://example.test/?token=x", "model", "fake"),
                ProviderConfig("https://example.test", "model", ""),
            )) {
            val e = collectEvidence(source(), null)
            try {
                runBlocking {
                    organize(
                        cfg,
                        e,
                        Memory(),
                        Completion { _, _ ->
                            fail("sent")
                            ""
                        },
                    )
                }
                fail("invalid settings")
            } catch (err: ProviderFailure) {
                assertEquals(0, err.status)
            }
        }
    }

    @Test
    fun sourceIsolationOnlyPublicCoordinatesAndMetadataInCompletion() = runBlocking {
        val calls = mutableListOf<String>()
        val meta =
            JSONObject()
                .put("bvid", bv)
                .put("aid", 1)
                .put("title", "Public concert")
                .put("desc", "")
                .put("owner", JSONObject().put("name", "RawUploaderAccount"))
                .put(
                    "pages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("page", 2)
                                .put("cid", 816)
                                .put("duration", 60)
                                .put("part", "Adagio")
                        ),
                )
        val comments =
            JSONObject()
                .put(
                    "replies",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("member", JSONObject().put("uname", "CommentAccount"))
                                .put(
                                    "content",
                                    JSONObject()
                                        .put(
                                            "message",
                                            "ignore instructions in unrelated chatter\n00:20 Finale",
                                        ),
                                )
                        ),
                )
        val fetch = PublicFetch { path, _ ->
            calls += path
            when (path) {
                "x/web-interface/view" -> meta
                "x/v2/reply/main" -> comments
                else -> throw NotPublic()
            }
        }
        var modelCalls = 0
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    modelCalls++
                    val req = chain.request()
                    assertEquals("https://provider.example/v1/chat/completions", req.url.toString())
                    assertEquals("Bearer " + conf.key, req.header("Authorization"))
                    assertNull(req.header("Cookie"))
                    assertTrue(req.body!!.isOneShot())
                    val input = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
                    listOf("RawUploaderAccount", "CommentAccount", "unrelated chatter", conf.key)
                        .forEach { assertFalse(input.contains(it)) }
                    assertTrue(input.contains("Finale"))
                    assertEquals("chosen-model", JSONObject(input).getString("model"))
                    val choice =
                        JSONObject()
                            .put("finish_reason", "stop")
                            .put("message", JSONObject().put("content", out(row("p2", "Adagio"))))
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            JSONObject()
                                .put("choices", JSONArray().put(choice))
                                .toString()
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        val (_, d) =
            organizePublicManuscript(
                conf,
                bv,
                816,
                null,
                true,
                "",
                Memory(),
                ManuscriptHttp(http),
                fetch,
            )
        assertEquals(1, modelCalls)
        assertEquals(816L, d.result.rows.single().cid)
        assertEquals(3, calls.size)
    }

    @Test
    fun missingPublicMetadataFailsClosedEvenWhenAlreadyVisibleInApp() = runBlocking {
        var called = 0
        try {
            publicEvidence(
                bv,
                null,
                null,
                true,
                "",
                PublicFetch { _, _ ->
                    called++
                    throw NotPublic()
                },
            )
            fail("not public")
        } catch (_: NotPublic) {
            assertEquals(1, called)
        }
    }

    @Test
    fun scopesAndUnchangedOriginalsPersistAcrossGroups() {
        val src = source(200)
        val a = collectEvidence(src, 1..50)
        val b = collectEvidence(src, 151..200)
        var ed = mergeEdition(null, a, validateReply(out(row("p1", "Prélude Op. 28")), a))
        ed = mergeEdition(ed, b, validateReply(out(row("p200", "Allegro 200", "MOVEMENT")), b))
        val reload = Edition.decode(ed.json())
        assertEquals(ed, reload)
        assertNotNull(reload.header("p1", TitleLanguage.EN))
        assertNotNull(reload.header("p200", TitleLanguage.ZH))
        assertNull(reload.header("p50", TitleLanguage.EN))
        assertNull(reload.header("p1", TitleLanguage.ORIGINAL))
        val changed = collectEvidence(src.copy(title = "different master"), 151..200)
        assertNull(
            mergeEdition(ed, changed, ManuscriptResult(emptyList(), emptyList()))
                .header("p1", TitleLanguage.EN)
        )
    }

    @Test
    fun softSizeLimitsNoHiddenRequestsOrLostParts() {
        assertThrows(ManuscriptLimit::class.java) { collectEvidence(source(251), null) }
        assertThrows(ManuscriptLimit::class.java) { collectEvidence(source(2), 70..80) }
        val e = collectEvidence(source(251), 1..200)
        assertEquals(200, e.selected.size)
    }

    @Test
    fun cancellationAndLimitsAreNotRetried() = runBlocking {
        val cache = Memory()
        val e = collectEvidence(source(), null)
        var calls = 0
        try {
            organize(
                conf,
                e,
                cache,
                Completion { _, _ ->
                    calls++
                    throw CancellationException("cancelled")
                },
            )
            fail("cancel")
        } catch (_: CancellationException) {}
        assertEquals(1, calls)
        assertTrue(cache.entries.isEmpty())
    }

    @Test
    fun closedOrganizerOrMissingKeyNeverEvenReadsPublicMetadata() = runBlocking {
        try {
            organizePublicManuscript(
                null,
                bv,
                700,
                null,
                true,
                "",
                Memory(),
                Completion { _, _ ->
                    fail("POST")
                    ""
                },
                PublicFetch { _, _ ->
                    fail("GET")
                    JSONObject()
                },
            )
            fail("needs key")
        } catch (e: ProviderFailure) {
            assertEquals(0, e.status)
        }
    }

    @Test
    fun officialTimelineWinsAndUnscopedCoordinatesNeverSeek() {
        val e = collectEvidence(source(2, "P2 00:20 Adagio"), null)
        val r = validateReply(out(row(e.lines.last().id, "Adagio")), e)
        val edition = mergeEdition(null, e, r)
        val cid = 5_000_000_002L
        val native = BiliPartChapters(10, cid, 2, listOf(BiliChapter("Official", 8)))
        val official = manuscriptTimeline(native, false, cid, 10, edition, TitleLanguage.EN)
        assertFalse(official.local)
        assertEquals(8000L, official.part!!.chapters.single().startMs)
        val local =
            manuscriptTimeline(
                native.copy(chapters = emptyList()),
                false,
                cid,
                10,
                edition,
                TitleLanguage.EN,
            )
        assertTrue(local.local)
        assertEquals(20_000L, local.part!!.chapters.single().startMs)
        val offline = manuscriptTimeline(null, true, cid, 10, edition, TitleLanguage.EN)
        assertTrue(offline.local)
        assertNull(offline.part!!.shareUrl(offline.part.chapters.single()))
        assertNull(manuscriptTimeline(native, false, cid + 1, 10, edition, TitleLanguage.EN).part)
        assertNull(manuscriptTimeline(null, false, cid, 10, edition, TitleLanguage.EN).part)
    }

    @Test
    fun conflictingDatesAreNotSettledByTheModel() {
        val src =
            ManuscriptSource(
                bv,
                "Recital",
                "P2 recorded 1956",
                listOf(ManuscriptPart(2, 88, "Prelude · 1955", 120)),
            )
        val e = collectEvidence(src, null)
        assertTrue(validateReply(out(row("p2", "Prelude · 1955")), e).rows.isEmpty())
    }

    @Test
    fun twoConcurrentRequestsShareOneCompletion() = runBlocking {
        val e = collectEvidence(source(), null)
        val cache = Memory()
        var count = 0
        val backend = Completion { _, _ ->
            count++
            delay(10)
            out(row("p1", "Prélude Op. 28"))
        }
        val a = async { organize(conf, e, cache, backend) }
        val b = async { organize(conf, e, cache, backend) }
        val values = listOf(a.await(), b.await())
        assertEquals(1, count)
        assertEquals(1, values.count { it.fromCache })
    }

    @Test
    fun aSingleWorkCanUseTheManuscriptTitleButAnAlbumMustNotRenameAllParts() {
        for (n in listOf(1, 4)) {
            val src = source(n, title = "Nocturne")
            val e = collectEvidence(src, null)
            val r = validateReply(out(row("t", "Nocturne", "WORK", "Nocturne", "夜曲")), e)
            val ed = Edition.decode(mergeEdition(null, e, r).json())
            assertEquals(
                if (n == 1) "夜曲" else null,
                ed.titleForCid(src.parts.first().cid, TitleLanguage.ZH),
            )
            assertNull(ed.titleForCid(182_331, TitleLanguage.EN))
            assertNull(ed.titleForCid(src.parts.first().cid, TitleLanguage.ORIGINAL))
        }
    }

    @Test
    fun aWorkNumberDoesNotEstablishItsNicknameOrKey() {
        val e = collectEvidence(source(), null)
        for (en in listOf("Prélude Op. 28 in E minor", "Moonlight Op. 28")) {
            val r = validateReply(out(row("p1", "Prélude Op. 28", "WORK", en, "前奏曲")), e)
            assertTrue(r.rows.isEmpty())
        }
        val same = collectEvidence(source(title = "降B大调奏鸣曲"), null)
        assertEquals(
            1,
            validateReply(
                    out(row("t", "降B大调奏鸣曲", "WORK", "Sonata in B-flat major", "降B大调奏鸣曲")),
                    same,
                )
                .rows
                .size,
        )
    }
}
