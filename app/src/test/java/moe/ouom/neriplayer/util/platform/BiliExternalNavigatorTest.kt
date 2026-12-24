package moe.ouom.neriplayer.util.platform

import moe.ouom.neriplayer.core.api.bili.buildBiliSongAlbum
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.settings.BiliExternalAppPreference
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliExternalNavigatorTest {
    @Test
    fun videoLaunchCandidates_targetInstalledOfficialBilibiliBeforeWebFallback() {
        val target = BiliExternalTarget.Video(
            bvid = "BV1xx411c7m9",
            aid = 170001L,
            cid = 279786L,
            page = 2,
            progressMs = 45_000L
        )
        val candidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.BILIBILI,
            installedPackages = setOf("com.bilibili.app.in", "com.example.piliplus")
        )

        assertEquals(
            listOf(
                BiliLaunchCandidate(
                    uri = "bilibili://video/BV1xx411c7m9?cid=279786&page=1&start_progress=45000",
                    packageName = "com.bilibili.app.in"
                ),
                BiliLaunchCandidate(
                    uri = "https://www.bilibili.com/video/BV1xx411c7m9/?p=2&t=45",
                    packageName = "com.bilibili.app.in"
                ),
                BiliLaunchCandidate(
                    uri = "https://www.bilibili.com/video/BV1xx411c7m9/?p=2&t=45",
                    packageName = null
                )
            ),
            candidates
        )
    }

    @Test
    fun videoLaunchCandidates_targetPiliPlusWithCidDirectly() {
        val target = BiliExternalTarget.Video(
            bvid = "BV1xx411c7m9",
            cid = 279786L,
            page = 3,
            progressMs = 12_500L
        )
        val candidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.PILIPLUS,
            installedPackages = setOf("tv.danmaku.bili", "com.example.piliplus.dev")
        )

        assertEquals("com.example.piliplus.dev", candidates.first().packageName)
        assertEquals(
            "bilibili://video/BV1xx411c7m9?cid=279786&start_progress=12500",
            candidates.first().uri
        )
        assertEquals(null, candidates.last().packageName)
        assertEquals("https://www.bilibili.com/video/BV1xx411c7m9/?p=3&t=12", candidates.last().uri)
    }

    @Test
    fun videoLaunchCandidates_forPiliPlusWithoutCidPreferWebUrlForMultiPart() {
        val target = BiliExternalTarget.Video(
            bvid = "BV1xx411c7m9",
            page = 4
        )
        val candidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.PILIPLUS,
            installedPackages = setOf("com.example.piliplus")
        )

        assertEquals(
            BiliLaunchCandidate(
                uri = "https://www.bilibili.com/video/BV1xx411c7m9/?p=4",
                packageName = "com.example.piliplus"
            ),
            candidates.first()
        )
    }

    @Test
    fun launchCandidates_browserModeSkipsClientPackages() {
        val target = BiliExternalTarget.DynamicPost("987654321")
        val candidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.BROWSER,
            installedPackages = setOf("tv.danmaku.bili", "com.example.piliplus")
        )

        assertEquals(
            listOf(BiliLaunchCandidate(uri = "https://t.bilibili.com/987654321", packageName = null)),
            candidates
        )
    }

    @Test
    fun launchCandidates_fallsBackToWebWhenPreferredClientMissing() {
        val target = BiliExternalTarget.Space(mid = 208259L)
        val candidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.PILIPLUS,
            installedPackages = setOf("tv.danmaku.bili")
        )

        assertEquals(
            listOf(BiliLaunchCandidate(uri = "https://space.bilibili.com/208259", packageName = null)),
            candidates
        )
    }

    @Test
    fun fromSong_extractsBvidCidAndQueuePartNumber() {
        val part1 = SongItem(
            id = 12345L,
            name = "Part 1",
            artist = "Uploader",
            album = buildBiliSongAlbum(bvid = "BV1Ab411c7m9", cid = 1001L, videoTitle = "Suite"),
            albumId = 0L,
            durationMs = 120_000L,
            coverUrl = null,
            channelId = "bilibili"
        )
        val part2 = SongItem(
            id = 12345L,
            name = "Part 2",
            artist = "Uploader",
            album = buildBiliSongAlbum(bvid = "BV1Ab411c7m9", cid = 1002L, videoTitle = "Suite"),
            albumId = 0L,
            durationMs = 130_000L,
            coverUrl = null,
            channelId = "bilibili"
        )

        val target = BiliExternalTarget.fromSong(
            song = part2,
            queue = listOf(part1, part2),
            progressMs = 30_000L
        )
        assertEquals(
            BiliExternalTarget.Video(
                bvid = "BV1Ab411c7m9",
                aid = 12345L,
                cid = 1002L,
                page = 2,
                progressMs = 30_000L
            ),
            target
        )
    }

    @Test
    fun fromSong_returnsNullForNonBilibiliTrack() {
        val neteaseSong = SongItem(
            id = 999L,
            name = "Symphony",
            artist = "Orchestra",
            album = "Album",
            albumId = 1L,
            durationMs = 100_000L,
            coverUrl = null,
            channelId = "netease"
        )
        assertNull(BiliExternalTarget.fromSong(neteaseSong))
    }

    @Test
    fun fromPlaylist_mapsFavoriteAndCollection() {
        val fav = BiliPlaylist(
            mediaId = 5566L,
            fid = 5566L,
            mid = 7788L,
            title = "Classical",
            count = 10,
            coverUrl = "",
            kind = BiliPlaylistKind.CREATED_FAVORITE
        )
        val favTarget = BiliExternalTarget.fromPlaylist(fav)
        assertTrue(favTarget is BiliExternalTarget.FavoriteList)
        assertEquals("https://www.bilibili.com/medialist/detail/ml5566", favTarget?.webUrl)

        val collection = fav.copy(kind = BiliPlaylistKind.COLLECTION)
        val colTarget = BiliExternalTarget.fromPlaylist(collection)
        assertTrue(colTarget is BiliExternalTarget.Collection)
        assertEquals("https://space.bilibili.com/7788/lists/5566?type=season", colTarget?.webUrl)
    }

    @Test
    fun videoLaunchCandidates_targetsLemonTeaAndCustomPiliPlusForkPackages() {
        val target = BiliExternalTarget.Video(
            bvid = "BV1xx411c7m9",
            cid = 279786L,
            progressMs = 15_000L
        )

        val lemonTeaCandidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.PILIPLUS,
            installedPackages = setOf("tv.danmaku.bili", "com.lemontea.piliplus")
        )
        assertEquals("com.lemontea.piliplus", lemonTeaCandidates.first().packageName)
        assertEquals(
            "bilibili://video/BV1xx411c7m9?cid=279786&start_progress=15000",
            lemonTeaCandidates.first().uri
        )

        val customForkCandidates = BiliExternalNavigator.buildLaunchCandidates(
            target = target,
            preference = BiliExternalAppPreference.PILIPLUS,
            installedPackages = setOf("tv.danmaku.bili", "org.community.piliplus.nightly")
        )
        assertEquals("org.community.piliplus.nightly", customForkCandidates.first().packageName)
    }

    @Test
    fun isPiliPlusCandidate_matchesPackageActivityOrLabelAndExcludesOfficialBilibili() {
        assertTrue(BiliExternalNavigator.isPiliPlusCandidate("com.lemontea.piliplus"))
        assertTrue(
            BiliExternalNavigator.isPiliPlusCandidate(
                packageName = "com.custom.client",
                activityName = "com.example.piliplus.MainActivity"
            )
        )
        assertTrue(
            BiliExternalNavigator.isPiliPlusCandidate(
                packageName = "com.custom.client",
                label = "PiliPlus Mod"
            )
        )
        assertFalse(BiliExternalNavigator.isPiliPlusCandidate("tv.danmaku.bili", label = "PiliPlus"))
        assertFalse(BiliExternalNavigator.isPiliPlusCandidate("com.android.chrome", label = "Chrome"))
    }
}
