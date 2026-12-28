package moe.ouom.neriplayer.ui.screen

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.core.classical.listening.loadClassicalListeningProfile
import moe.ouom.neriplayer.data.stats.TrackStat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClassicalListeningLocalSourceTest {
    @Test fun recordedProviderAndOriginalBiliParentFeedTheOnDeviceOfflineRecognitionPath() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val now = System.currentTimeMillis()
        fun stat(id: Long, key: String, name: String, album: String, artist: String, downloaded: Boolean = false) = TrackStat(
            id, name, artist, album, coverUrl=null,durationMs=180_000L,totalListenMs=60_000L,
            playCount=1,lastPlayedAt=now,firstPlayedAt=now-60_000L,mediaUri=null,localFilePath=if(downloaded) "/cache/audio" else null,
            localFileName=null,customName=null,customArtist=null,customCoverUrl=null,identityKey=key)
        val profile = loadClassicalListeningProfile(context, listOf(
            stat(3101, "3101|bilibili|", "勃拉姆斯第二钢琴协奏曲 matrix: AB-124-1",
                "Bilibili|38111|BV1StatFixture|Carl Friedberg 演奏选集", "霍洛维茨"),
            stat(3102, "3102|bilibili|", "Carl Friedberg 勃拉姆斯第二钢琴协奏曲 matrix: AB-124-1",
                "Bilibili|38112|BV2StatFixture|另一稿件", "霍洛维茨"),
            stat(3103, "3103|youtube_music|https://music.youtube.com/watch?v=fixture", "肖邦 Op.22",
                "Downloaded", "霍洛维茨", downloaded=true),
            stat(3104, "3104|netease|", "肖邦 Op.22", "Album", "Arthur Rubinstein")
        ), emptyList(), now)
        assertEquals(240_000L, profile.listenedMsBySource.values.sum())
        assertEquals(setOf("local:friedberg","local:arthur-rubinstein"),profile.performerScores.keys)
        assertEquals(listOf(120_000L),profile.listenedMsByRecording.values.toList())
    }
}
