package moe.ouom.neriplayer.ui.screen.tab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicalSearchRowTextTest {
    @Test fun ignoresCasePunctuationEnumerationAndAudioFileExtensions() {
        assertTrue(isRedundantSubtitle(" P1. Sonata, Op. 111.wav", "Ｉ．SONATA OP 111.FLAC"))
        assertTrue(isRedundantSubtitle("Live: Piano Sonata No. 32", "Piano Sonata No. 32"))
        assertTrue(isRedundantSubtitle("Intermezzo in A Minor, Op. 116 No. 2", "No. 2, Intermezzo in A Minor"))
        assertEquals("Chopin, Op. 9", classicalSearchDisplayText("Chopin, Op. 9.m4a"))
        assertEquals("Beethoven Op. 111", classicalSearchDisplayText("Beethoven Op. 111"))
    }

    @Test fun shortOrDifferentWorkSubtitlesAreNotHidden() {
        assertFalse(isRedundantSubtitle("Sonata", "Beethoven plays ten piano sonatas"))
        assertFalse(isRedundantSubtitle("Piano Sonata No. 1", "Piano Sonata No. 10"))
        assertFalse(isRedundantSubtitle("Prelude", "Fugue"))
        assertFalse(isRedundantSubtitle("P1.", ""))
    }

    @Test fun containmentUsesSixtyFivePercentInclusiveInBothDirections() {
        val short = "abcdefghijklm"
        val long = short + "nopqrst"
        assertTrue(isRedundantSubtitle(short, long))
        assertTrue(isRedundantSubtitle(long, short))
        assertFalse(isRedundantSubtitle(short, long + "u"))
    }

    @Test fun normalizerFieldsKeepCreditsAndProviderWithoutRepeatingTheRawUpload() {
        val raw = "Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)"
        assertEquals(
            "Ferdinand Grossmann 指挥 · 1957 · B 站",
            classicalSearchSubtitleLine("莫扎特 · 安魂曲", raw, "Ferdinand Grossmann 指挥 · 1957", raw, "B 站"),
        )
        assertEquals(
            "Edwin Fischer · 1954.7.28 · B 站 · Beethoven recordings",
            classicalSearchSubtitleLine(
                "Piano Sonata No. 32", "Piano Sonata No. 32 1954.7.28",
                "Edwin Fischer · 1954.7.28", "Beethoven recordings", "B 站",
            ),
        )
    }
}
