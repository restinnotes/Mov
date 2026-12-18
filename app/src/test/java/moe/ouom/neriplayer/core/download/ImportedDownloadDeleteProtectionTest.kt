package moe.ouom.neriplayer.core.download

import java.io.File
import java.net.URI
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ImportedDownloadDeleteProtectionTest {
    @Test fun `removing a separate download leaves identical imported bytes and blocks a shared file`() {
        val base = Files.createTempDirectory("mov-ownership").toFile()
        try {
            val import = File(base, "import/a.flac").apply { parentFile.mkdirs(); writeText("audio") }
            val file = File(base, "download/a.flac").apply { parentFile.mkdirs(); writeText("audio") }
            val shared = File(base, "one physical file.flac").apply { writeText("mine") }
            fun plan(f: File): ManagedDownloadSongDeletePlan {
                val song = DownloadedSong(42, "Same title", "Same artist", "", f.path, f.length(), 1)
                return ManagedDownloadSongDeletePlan(song, setOf(f.path), setOf(f.path))
            }
            val ordinary = plan(file)
            val sharedPlan = plan(shared)
            val (blocked, safe) = partitionImportedDownloadDeletes(listOf(ordinary, sharedPlan),
                sequenceOf(import.path, shared.toURI().toString())) { raw ->
                    setOf(if (raw.startsWith("file:")) File(URI(raw)).canonicalPath else File(raw).canonicalPath)
                }
            assertEquals(listOf(sharedPlan), blocked)
            assertEquals(listOf(ordinary), safe)
            val deleted = safe.flatMap { it.requestedReferences }.filter { File(it).delete() }.toSet()
            val result = resolveDownloadedSongDeleteResult(safe, deleted)
            assertEquals(listOf(ordinary.song), result.deletedSongs)
            assertFalse(file.exists())
            assertEquals("audio", import.readText())
            assertEquals("mine", shared.readText())
            assertEquals(listOf(sharedPlan.song), mergeDownloadedSongsAfterDelete(
                emptyList(), listOf(ordinary.song, sharedPlan.song), result.deletedSongs, blocked.map { it.song }))
        } finally { base.deleteRecursively() }
    }
}
