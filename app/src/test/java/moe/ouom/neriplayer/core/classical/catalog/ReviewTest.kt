package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    private val seed = bootstrapFixture()
    private val dict = object : Dictionary by seed {
        override fun composer(id: String) =
            if (id == "local:kreisler") Composer(id, "Fritz Kreisler") else seed.composer(id)
    }
    private fun take(i: Int) = RecordingRecognition(
        ContentKind.PERFORMANCE,
        PlayableSource("bilibili:test:$i", "bilibili:test", "Recital", "Kreisler", partIndex = i),
        composer = Composer("wrong","Wrong"),
        performers = listOf(checkNotNull(seed.performer("local:kempff"))),
        works = listOf(Work("w","Wrong work","wrong")),
    )

    @Test fun addedRoleAndDependentWorkArePreviewedWithoutChangingOriginals() {
        val batch = reviewBatch(listOf(take(1),take(2)),0)
        assertFalse(batch.prompt.contains("bilibili:test"))
        val rows = reviewPreview(batch,"""{"batch":"${batch.id}","changes":[[1,2,"-c","Wrong","wrong author"],[1,2,"+c","Fritz Kreisler","author"]]}""",dict)
        assertEquals(2,rows.size)
        rows.forEach {
            assertTrue(it.errors.isEmpty())
            assertEquals("local:kreisler", it.updated.composer?.id)
            assertEquals(it.original.performers,it.updated.performers)
            assertTrue(it.updated.works.isEmpty())
            assertEquals(1,it.original.works.size)
            assertEquals(it.updated,applyReview(it.original,it.fields,dict))
        }
    }

    @Test fun malformedAndStaleRepliesAreRejected() {
        val batch = reviewBatch(listOf(take(1)),3)
        val id = batch.id
        assertNotEquals(id,reviewBatch(listOf(take(2)),3).id)
        assertNotEquals(id,reviewBatch(listOf(take(1)),4).id)
        for (invalid in listOf(
            """{"batch":"other","changes":[]}""",
            """{"batch":"$id","changes":[[1,2,"+p","Nobody","why"]]}""",
            """{"batch":"$id","changes":[[1,1,"delete","all","why"]]}""",
            """{"batch":"$id","changes":[[1,1,"-c","Wrong","why"],[1,1,"+c","Wrong","why"]]}""",
        )) assertTrue(runCatching { reviewPreview(batch, invalid, dict) }.isFailure)
        val unknown = reviewPreview(batch,"""{"batch":"$id","changes":[[1,1,"+p","https://invalid","why"]]}""",dict)
        assertTrue(unknown.single().errors.isNotEmpty())
    }

    @Test fun missingNamesAreFlaggedAndSurviveLocalReload() {
        val batch = reviewBatch(listOf(take(1)),0)
        val row = reviewPreview(batch,"""{"batch":"${batch.id}","changes":[[1,1,"+p","Georges Janzer","credit"]]}""",dict).single()
        assertEquals(listOf("Georges Janzer"),row.localNames)
        assertTrue(row.errors.isEmpty())
        assertEquals("Georges Janzer",row.updated.performers.last().name)
        assertEquals(row.updated,applyReview(row.original,org.json.JSONObject(row.fields.toString()),dict))
    }

    @Test fun extractsJsonFromConversationalWrapper() {
        val batch = reviewBatch(listOf(take(1)), 0)
        val fenced = """
            好的，整理结果如下：
            ```json
            {"batch":"${batch.id}","changes":[[1,1,"+p","Georges Janzer","含{花括号}"]]}
            ```
            希望有帮助！
        """.trimIndent()
        val prose = """说明 {注}：{"batch":"${batch.id}","changes":[[1,1,"+p","Georges Janzer","credit"]]} 完成。"""
        val unclosed = """注意 { 这是结果 {"batch":"${batch.id}","changes":[[1,1,"+p","Georges Janzer","credit"]]} 完毕"""
        for (reply in listOf(fenced, prose, unclosed)) {
            val row = reviewPreview(batch, reply, dict).single()
            assertTrue(row.errors.isEmpty())
            assertEquals("Georges Janzer", row.updated.performers.last().name)
        }
        assertTrue(runCatching { reviewPreview(batch, "没有结果", dict) }.isFailure)
    }

    @Test fun biographyAndProductionAreNotCommonCredits() {
        assertEquals("Cello – Paul Szabo",biliDescriptionCredits("Producer – Michel Bernstein\nCello – Paul Szabo\n音乐会补充了三首贝多芬作品。",1))
    }

    @Test fun addWorkResolvesCatalogWorkAndComposerScopedCustomWork() {
        val workDict = object : Dictionary by seed {
            private val bach = Composer("local:bach", "Johann Sebastian Bach")
            private val beethoven = Composer("wd:Q255", "Ludwig van Beethoven")
            private val goldberg = Work("local:bach-bwv988", "Goldberg Variations, BWV.988", bach.id, catalogue = "BWV 988")
            private val sym5a = Work("local:beethoven-op67", "Symphony no. 5 in C minor, op. 67", beethoven.id)
            private val sym5b = Work("local:mahler-sym5", "Symphony no. 5 in C sharp minor", "local:mahler")
            override fun composer(id: String) = when (id) {
                bach.id -> bach
                beethoven.id -> beethoven
                else -> seed.composer(id)
            }
            override fun work(id: String) = when (id) {
                goldberg.id -> goldberg
                sym5a.id -> sym5a
                sym5b.id -> sym5b
                else -> seed.work(id)
            }
            override fun alias(key: String) = when (key) {
                CatalogKeys.normalize("Johann Sebastian Bach") -> listOf(AliasRef(bach.id, "composer"))
                CatalogKeys.normalize("Goldberg Variations, BWV 988") -> listOf(AliasRef(goldberg.id, "work"))
                CatalogKeys.normalize("Symphony No. 5") -> listOf(AliasRef(sym5a.id, "work"), AliasRef(sym5b.id, "work"))
                else -> seed.alias(key)
            }
        }
        val bare = RecordingRecognition(
            ContentKind.PERFORMANCE,
            PlayableSource("bilibili:unk:1", "bilibili:unk", "Recital", "Goldberg", partIndex = 1),
            composer = null,
            performers = emptyList(),
            works = emptyList(),
        )
        val batch = reviewBatch(listOf(bare), 0)
        assertTrue(batch.prompt.contains("+w/-w"))

        val direct = reviewPreview(
            batch,
            """{"batch":"${batch.id}","changes":[[1,1,"+w","Goldberg Variations, BWV 988","work"],[1,1,"+c","Johann Sebastian Bach","composer"]]}""",
            workDict,
        ).single()
        assertTrue(direct.errors.isEmpty())
        assertEquals("local:bach-bwv988", direct.updated.works.single().id)
        assertEquals(direct.updated, applyReview(direct.original, org.json.JSONObject(direct.fields.toString()), workDict))

        val ambig = reviewPreview(
            batch,
            """{"batch":"${batch.id}","changes":[[1,1,"+w","Symphony No. 5","ambiguous"]]}""",
            workDict,
        ).single()
        assertTrue(ambig.errors.isNotEmpty())

        val badUrl = reviewPreview(
            batch,
            """{"batch":"${batch.id}","changes":[[1,1,"+w","https://evil.example/work","url"]]}""",
            workDict,
        ).single()
        assertTrue(badUrl.errors.isNotEmpty())

        val localW = reviewPreview(
            batch,
            """{"batch":"${batch.id}","changes":[[1,1,"+c","Johann Sebastian Bach","composer"],[1,1,"+w","Well-Tempered Clavier, Book II, No. 9, BWV 878","missing"]]}""",
            workDict,
        ).single()
        assertTrue(localW.errors.isEmpty())
        assertEquals(listOf("Well-Tempered Clavier, Book II, No. 9, BWV 878"), localW.localNames)
        assertEquals(localW.updated, applyReview(localW.original, org.json.JSONObject(localW.fields.toString()), workDict))
        assertEquals("local:bach", localW.updated.works.single().composerId)
    }
}
