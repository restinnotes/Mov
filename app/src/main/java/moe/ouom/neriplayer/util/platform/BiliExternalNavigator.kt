package moe.ouom.neriplayer.util.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.settings.BiliExternalAppPreference
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylist
import moe.ouom.neriplayer.ui.viewmodel.tab.BiliPlaylistKind

sealed class BiliExternalTarget {
    abstract val webUrl: String

    data class Video(
        val bvid: String? = null,
        val aid: Long? = null,
        val cid: Long? = null,
        val page: Int? = null,
        val progressMs: Long? = null
    ) : BiliExternalTarget() {
        val cleanBvid: String? = bvid?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAid: Long? = aid?.takeIf { it > 0L }
        val cleanCid: Long? = cid?.takeIf { it > 0L }
        val cleanPage: Int? = page?.takeIf { it > 0 }
        val cleanProgressMs: Long? = progressMs?.takeIf { it >= 1_000L }

        val videoIdSegment: String?
            get() = cleanBvid ?: cleanAid?.toString()

        override val webUrl: String
            get() {
                val pathSegment = cleanBvid ?: cleanAid?.let { "av$it" } ?: return "https://www.bilibili.com/"
                val query = buildList {
                    if (cleanPage != null && cleanPage > 1) add("p=$cleanPage")
                    if (cleanProgressMs != null) add("t=${cleanProgressMs / 1_000L}")
                }
                return buildString {
                    append("https://www.bilibili.com/video/")
                    append(pathSegment)
                    if (query.isNotEmpty()) {
                        append("/?")
                        append(query.joinToString("&"))
                    }
                }
            }
    }

    data class DynamicPost(val dynamicId: String) : BiliExternalTarget() {
        val cleanId: String = dynamicId.trim()
        override val webUrl: String = "https://t.bilibili.com/$cleanId"
    }

    data class Space(val mid: Long) : BiliExternalTarget() {
        override val webUrl: String = "https://space.bilibili.com/$mid"
    }

    data class FavoriteList(val mediaId: Long, val mid: Long = 0L) : BiliExternalTarget() {
        override val webUrl: String = "https://www.bilibili.com/medialist/detail/ml$mediaId"
    }

    data class Collection(
        val mid: Long,
        val seasonId: Long,
        val isSeries: Boolean = false
    ) : BiliExternalTarget() {
        override val webUrl: String =
            if (isSeries) {
                "https://space.bilibili.com/$mid/lists/$seasonId?type=series"
            } else {
                "https://space.bilibili.com/$mid/lists/$seasonId?type=season"
            }
    }

    companion object {
        fun fromSong(
            song: SongItem,
            queue: List<SongItem> = emptyList(),
            progressMs: Long? = null
        ): Video? {
            val bvid = song.biliBvidOrNull()
            val isBili = song.channelId.equals("bilibili", ignoreCase = true) ||
                song.album.startsWith(PlayerManager.BILI_SOURCE_TAG) ||
                bvid != null
            if (!isBili) return null
            val aid = song.id.takeIf { it > 0L }
            if (bvid == null && aid == null) return null
            val cid = song.biliCidOrNull()
            val page = resolvePageNumber(song, queue, bvid, aid, cid)
            return Video(
                bvid = bvid,
                aid = aid,
                cid = cid,
                page = page,
                progressMs = progressMs
            )
        }

        fun fromPlaylist(playlist: BiliPlaylist): BiliExternalTarget? {
            return when (playlist.kind) {
                BiliPlaylistKind.CREATED_FAVORITE,
                BiliPlaylistKind.COLLECTED_FAVORITE -> {
                    val id = playlist.mediaId.takeIf { it > 0L } ?: playlist.fid.takeIf { it > 0L } ?: return null
                    FavoriteList(mediaId = id, mid = playlist.mid)
                }
                BiliPlaylistKind.COLLECTION -> {
                    val sid = playlist.mediaId.takeIf { it > 0L } ?: playlist.fid.takeIf { it > 0L } ?: return null
                    val mid = playlist.mid.takeIf { it > 0L } ?: return null
                    Collection(mid = mid, seasonId = sid, isSeries = false)
                }
                BiliPlaylistKind.SERIES -> {
                    val sid = playlist.mediaId.takeIf { it > 0L } ?: playlist.fid.takeIf { it > 0L } ?: return null
                    val mid = playlist.mid.takeIf { it > 0L } ?: return null
                    Collection(mid = mid, seasonId = sid, isSeries = true)
                }
            }
        }

        private fun resolvePageNumber(
            song: SongItem,
            queue: List<SongItem>,
            bvid: String?,
            aid: Long?,
            cid: Long?
        ): Int? {
            if (queue.isEmpty()) return null
            val sameVideoParts = queue.filter { item ->
                val sameBvid = bvid != null && item.biliBvidOrNull() == bvid
                val sameAid = aid != null && item.id == aid && (
                    item.channelId.equals("bilibili", ignoreCase = true) ||
                        item.album.startsWith(PlayerManager.BILI_SOURCE_TAG)
                    )
                sameBvid || sameAid
            }
            if (sameVideoParts.size <= 1) return null
            val index = if (cid != null) {
                sameVideoParts.indexOfFirst { it.biliCidOrNull() == cid }
            } else {
                sameVideoParts.indexOfFirst { it.album == song.album }
            }
            return if (index >= 0) index + 1 else null
        }
    }
}

internal data class BiliLaunchCandidate(
    val uri: String,
    val packageName: String?
)

object BiliExternalNavigator {
    val BILIBILI_PACKAGES: List<String> = listOf(
        "tv.danmaku.bili",
        "com.bilibili.app.in",
        "tv.danmaku.bilibilihd"
    )

    val PILIPLUS_PACKAGES: List<String> = listOf(
        "com.example.piliplus",
        "com.lemontea.piliplus",
        "com.example.piliplus.dev",
        "com.lemontea.piliplus.dev",
        "com.example.piliplus.debug",
        "com.lemontea.piliplus.debug"
    )

    private val PILIPLUS_DISCOVERY_URIS: List<String> = listOf(
        "bilibili://video/BV1xx411c7mD",
        "https://www.bilibili.com/video/BV1xx411c7mD"
    )

    fun packagesFor(preference: BiliExternalAppPreference): List<String> = when (preference) {
        BiliExternalAppPreference.BILIBILI -> BILIBILI_PACKAGES
        BiliExternalAppPreference.PILIPLUS -> PILIPLUS_PACKAGES
        BiliExternalAppPreference.BROWSER -> emptyList()
    }

    internal fun isPiliPlusCandidate(
        packageName: String,
        activityName: String? = null,
        label: String? = null
    ): Boolean {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty() || cleanPkg in BILIBILI_PACKAGES) return false
        if (cleanPkg in PILIPLUS_PACKAGES) return true
        return cleanPkg.contains("piliplus", ignoreCase = true) ||
            activityName?.contains("piliplus", ignoreCase = true) == true ||
            label?.contains("piliplus", ignoreCase = true) == true
    }

    fun findInstalledPackages(
        context: Context,
        preference: BiliExternalAppPreference
    ): List<String> {
        if (preference == BiliExternalAppPreference.BROWSER) return emptyList()
        val pm = context.packageManager
        val matched = packagesFor(preference)
            .filterTo(mutableListOf()) { isPackageInstalled(pm, it) }
        if (preference == BiliExternalAppPreference.PILIPLUS) {
            val discovered = discoverInstalledPiliPlusPackages(pm, selfPackageName = context.packageName)
            for (pkg in discovered) {
                if (pkg !in matched) {
                    matched += pkg
                }
            }
        }
        return matched
    }

    fun findInstalledPackage(
        context: Context,
        preference: BiliExternalAppPreference
    ): String? = findInstalledPackages(context, preference).firstOrNull()

    fun isInstalled(
        context: Context,
        preference: BiliExternalAppPreference
    ): Boolean = findInstalledPackage(context, preference) != null

    internal fun buildAppUris(
        target: BiliExternalTarget,
        preference: BiliExternalAppPreference
    ): List<String> {
        return when (target) {
            is BiliExternalTarget.Video -> buildVideoAppUris(target, preference)
            is BiliExternalTarget.DynamicPost -> {
                if (target.cleanId.isEmpty()) return emptyList()
                when (preference) {
                    BiliExternalAppPreference.PILIPLUS -> listOf(
                        target.webUrl,
                        "bilibili://following/detail/${target.cleanId}",
                        "bilibili://opus/${target.cleanId}"
                    )
                    BiliExternalAppPreference.BILIBILI -> listOf(
                        "bilibili://following/detail/${target.cleanId}",
                        "bilibili://opus/${target.cleanId}",
                        target.webUrl
                    )
                    BiliExternalAppPreference.BROWSER -> listOf(target.webUrl)
                }
            }
            is BiliExternalTarget.Space -> {
                if (target.mid <= 0L) return emptyList()
                when (preference) {
                    BiliExternalAppPreference.BILIBILI,
                    BiliExternalAppPreference.PILIPLUS -> listOf(
                        "bilibili://space/${target.mid}",
                        target.webUrl
                    )
                    BiliExternalAppPreference.BROWSER -> listOf(target.webUrl)
                }
            }
            is BiliExternalTarget.FavoriteList -> {
                if (target.mediaId <= 0L) return emptyList()
                when (preference) {
                    BiliExternalAppPreference.BILIBILI -> listOf(
                        target.webUrl,
                        "bilibili://medialist/${target.mediaId}"
                    )
                    BiliExternalAppPreference.PILIPLUS,
                    BiliExternalAppPreference.BROWSER -> listOf(target.webUrl)
                }
            }
            is BiliExternalTarget.Collection -> {
                if (target.mid <= 0L || target.seasonId <= 0L) return emptyList()
                listOf(target.webUrl)
            }
        }.distinct()
    }

    private fun buildVideoAppUris(
        target: BiliExternalTarget.Video,
        preference: BiliExternalAppPreference
    ): List<String> {
        val segment = target.videoIdSegment ?: return emptyList()
        val schemeQuery = buildList {
            target.cleanCid?.let { add("cid=$it") }
            if (preference == BiliExternalAppPreference.BILIBILI && target.cleanPage != null && target.cleanPage > 1) {
                add("page=${target.cleanPage - 1}")
            }
            target.cleanProgressMs?.let { add("start_progress=$it") }
        }
        val schemeUri = buildString {
            append("bilibili://video/")
            append(segment)
            if (schemeQuery.isNotEmpty()) {
                append("?")
                append(schemeQuery.joinToString("&"))
            }
        }
        return when (preference) {
            BiliExternalAppPreference.BILIBILI -> listOf(schemeUri, target.webUrl)
            BiliExternalAppPreference.PILIPLUS -> {
                // PiliPlus's bilibili://video handler uses cid directly; when cid is absent
                // and a specific part (?p=) is requested, webUrl routes through videoPush(part=p).
                if (target.cleanCid != null || target.cleanPage == null || target.cleanPage <= 1) {
                    listOf(schemeUri, target.webUrl)
                } else {
                    listOf(target.webUrl, schemeUri)
                }
            }
            BiliExternalAppPreference.BROWSER -> listOf(target.webUrl)
        }
    }

    internal fun resolveMatchingPackages(
        preference: BiliExternalAppPreference,
        installedPackages: Collection<String>
    ): List<String> {
        if (preference == BiliExternalAppPreference.BROWSER) return emptyList()
        val installedSet = installedPackages.toSet()
        val orderedKnown = packagesFor(preference).filter { it in installedSet }
        if (preference != BiliExternalAppPreference.PILIPLUS) return orderedKnown
        val extraDiscovered = installedPackages.filter { pkg ->
            pkg !in orderedKnown && isPiliPlusCandidate(pkg)
        }
        return (orderedKnown + extraDiscovered).distinct()
    }

    internal fun buildLaunchCandidates(
        target: BiliExternalTarget,
        preference: BiliExternalAppPreference,
        installedPackages: Set<String>
    ): List<BiliLaunchCandidate> {
        val matchedPackages = resolveMatchingPackages(preference, installedPackages)
        return buildLaunchCandidatesForPackages(target, preference, matchedPackages)
    }

    internal fun buildLaunchCandidatesForPackages(
        target: BiliExternalTarget,
        preference: BiliExternalAppPreference,
        matchedPackages: List<String>
    ): List<BiliLaunchCandidate> {
        val candidates = mutableListOf<BiliLaunchCandidate>()
        if (preference != BiliExternalAppPreference.BROWSER && matchedPackages.isNotEmpty()) {
            val uris = buildAppUris(target, preference)
            for (pkg in matchedPackages) {
                for (uri in uris) {
                    candidates += BiliLaunchCandidate(uri = uri, packageName = pkg)
                }
            }
        }
        candidates += BiliLaunchCandidate(uri = target.webUrl, packageName = null)
        return candidates
    }

    fun open(
        context: Context,
        target: BiliExternalTarget,
        preference: BiliExternalAppPreference
    ): Boolean {
        val pm = context.packageManager
        val matchedPackages = findInstalledPackages(context, preference)
        val candidates = buildLaunchCandidatesForPackages(target, preference, matchedPackages)
        val preferredClientRequested = preference != BiliExternalAppPreference.BROWSER
        val preferredClientInstalled = matchedPackages.isNotEmpty()

        for (candidate in candidates) {
            val intent = buildViewIntent(context, candidate.uri, candidate.packageName)
            val canLaunch = candidate.packageName == null || intent.resolveActivity(pm) != null
            if (!canLaunch) continue
            try {
                context.startActivity(intent)
                if (preferredClientRequested && candidate.packageName == null && !preferredClientInstalled) {
                    val clientName = context.getString(preference.displayNameRes())
                    Toast.makeText(
                        context,
                        context.getString(R.string.bili_external_fallback_toast, clientName),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return true
            } catch (_: ActivityNotFoundException) {
                // Try the next candidate.
            } catch (_: SecurityException) {
                // Try the next candidate.
            }
        }

        Toast.makeText(context, R.string.bili_external_open_failed, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun discoverInstalledPiliPlusPackages(
        pm: PackageManager,
        selfPackageName: String
    ): List<String> {
        val found = LinkedHashSet<String>()
        for (probeUri in PILIPLUS_DISCOVERY_URIS) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(probeUri))
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        intent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }
            }.getOrDefault(emptyList())
            for (info in resolved) {
                val activityInfo = info.activityInfo ?: continue
                val pkg = activityInfo.packageName ?: continue
                if (pkg == selfPackageName || pkg in BILIBILI_PACKAGES) continue
                val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                if (isPiliPlusCandidate(pkg, activityInfo.name, label)) {
                    found += pkg
                }
            }
        }
        return found.toList()
    }

    private fun buildViewIntent(
        context: Context,
        uriString: String,
        packageName: String?
    ): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            if (!packageName.isNullOrBlank()) {
                setPackage(packageName)
            }
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}

@StringRes
fun BiliExternalAppPreference.displayNameRes(): Int = when (this) {
    BiliExternalAppPreference.BILIBILI -> R.string.settings_bili_external_app_bilibili
    BiliExternalAppPreference.PILIPLUS -> R.string.settings_bili_external_app_piliplus
    BiliExternalAppPreference.BROWSER -> R.string.settings_bili_external_app_browser
}

@StringRes
fun BiliExternalAppPreference.openActionLabelRes(): Int = when (this) {
    BiliExternalAppPreference.BILIBILI -> R.string.bili_open_in_bilibili
    BiliExternalAppPreference.PILIPLUS -> R.string.bili_open_in_piliplus
    BiliExternalAppPreference.BROWSER -> R.string.bili_open_in_browser
}

@Composable
fun rememberBiliExternalAppPreference(): BiliExternalAppPreference {
    val pref by AppContainer.settingsRepo.biliExternalAppFlow.collectAsStateWithLifecycle(
        initialValue = BiliExternalAppPreference.BILIBILI
    )
    return pref
}

@Composable
fun biliOpenActionLabel(preference: BiliExternalAppPreference): String =
    stringResource(preference.openActionLabelRes())
