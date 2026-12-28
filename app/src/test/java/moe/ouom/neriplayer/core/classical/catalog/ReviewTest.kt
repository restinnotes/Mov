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

    @Test fun biographyAndProductionAreNotCommonCredits() {
        assertEquals("Cello – Paul Szabo",biliDescriptionCredits("Producer – Michel Bernstein\nCello – Paul Szabo\n音乐会补充了三首贝多芬作品。",1))
    }
}
