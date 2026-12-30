package moe.ouom.neriplayer.data.search

/** Order in the picker is independent of the fresh-install default (Bilibili). */
enum class ClassicalDefaultSearchMode {
    BILIBILI,
    AGGREGATE,
    YOUTUBE,
    NETEASE,
    QQ;

    internal fun storageName(): String = name

    companion object {
        internal fun fromStorage(raw: String?): ClassicalDefaultSearchMode? =
            entries.firstOrNull { it.name == raw }
    }
}

enum class ClassicalAggregateSource {
    BILIBILI,
    NETEASE,
    QQ,
    YOUTUBE
}

/** Default aggregate search covers Bilibili and NetEase; YouTube stays opt-in. */
internal val defaultClassicalAggregateSources: Set<ClassicalAggregateSource> =
    linkedSetOf(ClassicalAggregateSource.BILIBILI, ClassicalAggregateSource.NETEASE)

internal fun decodeClassicalAggregateSources(stored: Set<String>?): Set<ClassicalAggregateSource> =
    ClassicalAggregateSource.entries
        .filterTo(linkedSetOf()) { it.name in stored.orEmpty() }
        .ifEmpty { defaultClassicalAggregateSources }

internal fun classicalSearchModeOptions(
    youtubeAvailable: Boolean,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get()
): List<ClassicalDefaultSearchMode> =
    buildList {
        if (enabledSources.enabledCount > 0) add(ClassicalDefaultSearchMode.AGGREGATE)
        if (enabledSources.bilibili) add(ClassicalDefaultSearchMode.BILIBILI)
        if (enabledSources.netease) add(ClassicalDefaultSearchMode.NETEASE)
        if (enabledSources.qq) add(ClassicalDefaultSearchMode.QQ)
        if (youtubeAvailable && enabledSources.youtube) add(ClassicalDefaultSearchMode.YOUTUBE)
    }

internal fun classicalAggregateAvailableSources(
    youtubeAvailable: Boolean,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get()
): Set<ClassicalAggregateSource> =
    ClassicalAggregateSource.entries.filterTo(linkedSetOf()) { source ->
        enabledSources.isEnabled(source) && (source != ClassicalAggregateSource.YOUTUBE || youtubeAvailable)
    }

/** Gating a source must not erase its saved choice. Falls back to the first available source. */
internal fun resolveClassicalAggregateSources(
    preferred: Set<ClassicalAggregateSource>,
    available: Set<ClassicalAggregateSource>
): Set<ClassicalAggregateSource> =
    preferred.intersect(available).ifEmpty {
        available.firstOrNull()?.let { linkedSetOf(it) } ?: linkedSetOf(ClassicalAggregateSource.BILIBILI)
    }

internal fun canToggleClassicalAggregateSource(
    source: ClassicalAggregateSource,
    selected: Set<ClassicalAggregateSource>,
    available: Set<ClassicalAggregateSource>
): Boolean = source in available && (source !in selected || selected.size > 1)

internal fun toggleClassicalAggregateSource(
    preferred: Set<ClassicalAggregateSource>,
    available: Set<ClassicalAggregateSource>,
    source: ClassicalAggregateSource
): Set<ClassicalAggregateSource> {
    val selected = resolveClassicalAggregateSources(preferred, available)
    if (!canToggleClassicalAggregateSource(source, selected, available)) return preferred
    val updated = if (source in selected) selected - source else selected + source
    return (preferred - available) + updated
}

internal fun normalizeDefaultSearchMode(
    raw: String?,
    youtubeAvailable: Boolean,
    enabledSources: moe.ouom.neriplayer.data.settings.EnabledSources = moe.ouom.neriplayer.data.settings.EnabledSourcesGate.get()
): ClassicalDefaultSearchMode {
    val mode = ClassicalDefaultSearchMode.fromStorage(raw) ?: ClassicalDefaultSearchMode.BILIBILI
    val availableModes = classicalSearchModeOptions(youtubeAvailable, enabledSources)
    if (mode !in availableModes) {
        return availableModes.firstOrNull { it != ClassicalDefaultSearchMode.AGGREGATE }
            ?: availableModes.firstOrNull()
            ?: ClassicalDefaultSearchMode.AGGREGATE
    }
    return mode
}

internal data class ClassicalSearchSettings(
    val mode: ClassicalDefaultSearchMode,
    val aggregateSources: Set<ClassicalAggregateSource>
)
