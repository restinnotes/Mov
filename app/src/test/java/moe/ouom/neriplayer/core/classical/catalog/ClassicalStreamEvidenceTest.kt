package moe.ouom.neriplayer.core.classical.catalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalStreamEvidenceTest {
    @Test fun fullDurationForTheExactPage() {
        assertTrue(classicalFullStream(0, false, 178999L, 180, true))
        assertTrue(classicalFullStream(0, false, 26000L, 26, true))
    }
    @Test fun previewsMissingUrlsAndUnavailableAreNotEvidence() {
        assertFalse(classicalFullStream(0, true, 180000L, 180, true))
        assertFalse(classicalFullStream(0, false, 30000L, 180, true))
        assertFalse(classicalFullStream(0, false, 0L, 0, true))
        assertFalse(classicalFullStream(0, false, null, 180, true))
        assertFalse(classicalFullStream(-404, false, 180000L, 180, true))
        assertFalse(classicalFullStream(0, false, 180000L, 180, false))
    }
}
