package moe.ouom.neriplayer.ui.screen.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPlaylistDetailRowMetadataTest {
    @Test fun placeholderUsesTheHumanReadableParentAndRespectsEdits() {
        assertEquals("Fischer plays Bach", smartPlaylistTrackTitle("视频", "Fischer plays Bach", null))
        assertEquals("视频", smartPlaylistTrackTitle("视频", "Fischer plays Bach", "视频"))
        assertEquals("II. Arietta", smartPlaylistTrackTitle("II. Arietta", "Fischer plays Beethoven", null))
    }

    @Test fun hidesExactTitleAndHeaderRepeatsWithoutHidingPerformers() {
        assertEquals(
            listOf("Edwin Fischer"),
            smartPlaylistDetailRowMetadata(
                "  Arietta ", listOf("Arietta", "Edwin Fischer", "EDWIN  FISCHER"),
                "Piano Sonata No. 32", listOf("Piano Sonata No. 32"),
            ),
        )
    }

    @Test fun hidesParentWhenItIsAlreadyAnExplicitTitleField() {
        assertEquals(
            listOf("Edwin Fischer"),
            smartPlaylistDetailRowMetadata(
                "Beethoven: Sonata No. 32 · II. Arietta", listOf("Edwin Fischer"),
                "beethoven: sonata no. 32", emptyList(),
            ),
        )
    }

    @Test fun preservesASeparateRecordingEditionAndDoesNotUseSubstringMatching() {
        assertEquals(
            listOf("Edwin Fischer", "Piano Sonata No. 3"),
            smartPlaylistDetailRowMetadata(
                "Piano Sonata No. 32", listOf("Edwin Fischer", null),
                "Piano Sonata No. 3", listOf("Beethoven"),
            ),
        )
        assertEquals(
            listOf("Carl Friedberg", "Visions from the Golden Age"),
            smartPlaylistDetailRowMetadata(
                "Hungarian Dance No. 2, in D Minor", listOf("Carl Friedberg"),
                "Visions from the Golden Age", listOf("Carl Friedberg"),
            ),
        )
    }
}
