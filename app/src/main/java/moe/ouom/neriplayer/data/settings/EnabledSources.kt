package moe.ouom.neriplayer.data.settings

import moe.ouom.neriplayer.data.search.ClassicalAggregateSource
import moe.ouom.neriplayer.data.search.ClassicalDefaultSearchMode
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource

enum class AudioPlatform(val key: String) {
    BILIBILI("bilibili"),
    NETEASE("netease"),
    QQ("qq"),
    YOUTUBE("youtube")
}

data class EnabledSources(
    val bilibili: Boolean = true,
    val netease: Boolean = true,
    val qq: Boolean = true,
    val youtube: Boolean = true
) {
    val enabledCount: Int
        get() = listOf(bilibili, netease, qq, youtube).count { it }

    fun isEnabled(platform: AudioPlatform): Boolean = when (platform) {
        AudioPlatform.BILIBILI -> bilibili
        AudioPlatform.NETEASE -> netease
        AudioPlatform.QQ -> qq
        AudioPlatform.YOUTUBE -> youtube
    }

    fun isEnabled(source: ClassicalAggregateSource): Boolean = when (source) {
        ClassicalAggregateSource.BILIBILI -> bilibili
        ClassicalAggregateSource.NETEASE -> netease
        ClassicalAggregateSource.QQ -> qq
        ClassicalAggregateSource.YOUTUBE -> youtube
    }

    fun isEnabled(source: SearchSource): Boolean = when (source) {
        SearchSource.BILIBILI -> bilibili
        SearchSource.NETEASE -> netease
        SearchSource.QQ -> qq
        SearchSource.YOUTUBE_MUSIC -> youtube
        SearchSource.LINK_RECOGNITION -> true
    }

    fun isEnabled(mode: ClassicalDefaultSearchMode): Boolean = when (mode) {
        ClassicalDefaultSearchMode.AGGREGATE -> enabledCount > 0
        ClassicalDefaultSearchMode.BILIBILI -> bilibili
        ClassicalDefaultSearchMode.NETEASE -> netease
        ClassicalDefaultSearchMode.QQ -> qq
        ClassicalDefaultSearchMode.YOUTUBE -> youtube
    }

    fun canDisable(platform: AudioPlatform): Boolean =
        !isEnabled(platform) || enabledCount > 1

    fun withEnabled(platform: AudioPlatform, enabled: Boolean): EnabledSources {
        if (!enabled && !canDisable(platform)) return this
        val next = when (platform) {
            AudioPlatform.BILIBILI -> copy(bilibili = enabled)
            AudioPlatform.NETEASE -> copy(netease = enabled)
            AudioPlatform.QQ -> copy(qq = enabled)
            AudioPlatform.YOUTUBE -> copy(youtube = enabled)
        }
        return if (next.enabledCount == 0) this else next
    }

    fun toAggregateSources(): Set<ClassicalAggregateSource> =
        ClassicalAggregateSource.entries.filterTo(linkedSetOf()) { isEnabled(it) }

    fun firstEnabledSearchSource(): SearchSource = when {
        bilibili -> SearchSource.BILIBILI
        netease -> SearchSource.NETEASE
        qq -> SearchSource.QQ
        youtube -> SearchSource.YOUTUBE_MUSIC
        else -> SearchSource.BILIBILI
    }

    fun firstEnabledDefaultSearchMode(): ClassicalDefaultSearchMode = when {
        bilibili -> ClassicalDefaultSearchMode.BILIBILI
        netease -> ClassicalDefaultSearchMode.NETEASE
        qq -> ClassicalDefaultSearchMode.QQ
        youtube -> ClassicalDefaultSearchMode.YOUTUBE
        else -> ClassicalDefaultSearchMode.AGGREGATE
    }
}

internal object EnabledSourcesGate {
    @Volatile
    private var current = EnabledSources()

    fun get(): EnabledSources = current

    fun update(sources: EnabledSources) {
        current = if (sources.enabledCount == 0) EnabledSources() else sources
    }
}
