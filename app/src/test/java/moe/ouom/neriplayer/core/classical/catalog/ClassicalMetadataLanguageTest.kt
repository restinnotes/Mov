package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicalMetadataLanguageTest {
    @Test
    fun defaultAndStableStorageValues() {
        assertEquals(ClassicalMetadataLanguage.ENGLISH, ClassicalMetadataLanguage.fromStorage(null))
        assertEquals(ClassicalMetadataLanguage.ENGLISH, ClassicalMetadataLanguage.fromStorage("unknown"))
        for (language in ClassicalMetadataLanguage.entries) {
            assertEquals(language, ClassicalMetadataLanguage.fromStorage(language.storageValue))
        }
    }

    @Test
    fun chorusUsesReviewExampleAndPreservesSourceAndNumber() {
        val source = "Wilhelm Furtwängler | Beethoven: Symphony no. 9 in D minor, Op. 125 “Choral”"
        val fields = ClassicalDisplayNormalizer.normalize(source)
        assertEquals("Op. 125", fields.catalogue)
        val zh = ClassicalDisplayNormalizer.localized(fields, ClassicalMetadataLanguage.CHINESE)
        assertEquals("路德维希·范·贝多芬", zh.composer)
        assertEquals("D 小调第九交响曲「合唱」", zh.headline)
        assertEquals("威廉·富特文格勒", zh.performer)
        assertEquals(source, zh.rawTitle)
        assertEquals("Op. 125", zh.catalogue)
        assertEquals("Franz-van-Chopin", zh.secondaryLine(uploader = "Franz-van-Chopin",
            includeCatalogue = false).substringAfterLast(" · "))
    }

    @Test
    fun englishDefaultUsesOnlyReliableDisplayTranslations() {
        val fields = ClassicalDisplayFields(
            composer = "巴赫",
            headline = "第四键盘协奏曲",
            performer = "阿马德乌斯四重奏",
            catalogue = "BWV 1055",
            rawTitle = "投稿原题",
            recordingDate = "1948.10.25",
            note = "现场",
            level = ClassicalDisplayLevel.CREDITED,
        )
        val en = ClassicalDisplayNormalizer.localized(fields, ClassicalMetadataLanguage.ENGLISH)
        assertEquals("Johann Sebastian Bach", en.composer)
        assertEquals("Keyboard Concerto No. 4", en.headline)
        assertEquals("Amadeus Quartet", en.performer)
        assertEquals(fields.recordingDate, en.recordingDate)
        assertEquals(fields.note, en.note)
        assertEquals(fields.rawTitle, en.rawTitle)
        assertEquals(fields.catalogue, en.catalogue)
    }

    @Test
    fun unknownWorkOrPerformerAndOriginalRecordingRemainIntact() {
        val original = ClassicalDisplayFields(
            headline = "贝多芬  (现场原题)",
            rawTitle = "贝多芬  (现场原题)",
        )
        assertEquals(original, ClassicalDisplayNormalizer.localized(original, ClassicalMetadataLanguage.ENGLISH))
        val normalized = original.copy(
            headline = "Improvisation on an Unknown Tune", performer = "J. Q. Anonymous",
            level = ClassicalDisplayLevel.CREDITED
        )
        assertEquals(normalized, ClassicalDisplayNormalizer.localized(normalized, ClassicalMetadataLanguage.CHINESE))
    }

    @Test
    fun keepsArrangementMovementAndCreditRolesVerbatim() {
        val fields = ClassicalDisplayFields(
            headline = "Piano Sonata No. 32 in C minor 1st mvt.",
            performer = "Wilhelm Furtwängler 指挥",
            movementNote = "I. Maestoso",
            rawTitle = "演奏投稿",
            level = ClassicalDisplayLevel.CREDITED,
        )
        val local = ClassicalDisplayNormalizer.localized(fields, ClassicalMetadataLanguage.CHINESE)
        assertEquals("C 小调第三十二钢琴奏鸣曲 1st mvt.", local.headline)
        assertEquals("威廉·富特文格勒 指挥", local.performer)
        assertEquals(fields.movementNote, local.movementNote)
    }
}
