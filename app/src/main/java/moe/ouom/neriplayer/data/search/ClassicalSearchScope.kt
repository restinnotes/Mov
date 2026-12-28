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

internal fun classicalSearchModeOptions(youtubeAvailable: Boolean): List<ClassicalDefaultSearchMode> =
    buildList {
        add(ClassicalDefaultSearchMode.AGGREGATE)
        add(ClassicalDefaultSearchMode.BILIBILI)
        add(ClassicalDefaultSearchMode.NETEASE)
        add(ClassicalDefaultSearchMode.QQ)
        if (youtubeAvailable) add(ClassicalDefaultSearchMode.YOUTUBE)
    }

internal fun classicalAggregateAvailableSources(youtubeAvailable: Boolean): Set<ClassicalAggregateSource> =
    if (youtubeAvailable) ClassicalAggregateSource.entries.toSet()
    else defaultClassicalAggregateSources + ClassicalAggregateSource.QQ

/** Gating a source must not erase its saved choice. Bilibili is always a safe fallback. */
internal fun resolveClassicalAggregateSources(
    preferred: Set<ClassicalAggregateSource>,
    available: Set<ClassicalAggregateSource>
): Set<ClassicalAggregateSource> =
    preferred.intersect(available).ifEmpty { linkedSetOf(ClassicalAggregateSource.BILIBILI) }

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
    youtubeAvailable: Boolean
): ClassicalDefaultSearchMode {
    val mode = ClassicalDefaultSearchMode.fromStorage(raw) ?: ClassicalDefaultSearchMode.BILIBILI
    if (mode == ClassicalDefaultSearchMode.YOUTUBE && !youtubeAvailable) {
        return ClassicalDefaultSearchMode.BILIBILI
    }
    return mode
}

internal data class ClassicalSearchSettings(
    val mode: ClassicalDefaultSearchMode,
    val aggregateSources: Set<ClassicalAggregateSource>
)
