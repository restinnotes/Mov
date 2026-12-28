package moe.ouom.neriplayer.core.classical.catalog

/** Catalogue identities never replace titles/credits in the synchronised SongItem. */
data class Composer(val id: String, val name: String, val period: String? = null)

data class Performer(
    val id: String,
    val name: String,
    val roles: Set<String>,
    val birth: Int? = null,
    val death: Int? = null,
    val creditOnly: Boolean = false,
)

data class Work(
    val id: String,
    val name: String,
    val composerId: String,
    val genre: String? = null,
    val period: String? = null,
    /** Verified instrumentation only, for disambiguating explicitly named solo credits. */
    val soloRole: String? = null,
    val catalogue: String? = null,
)

data class PerformanceCluster(val id: String)

data class PlayableSource(
    val id: String,
    val groupId: String,
    val parentTitle: String,
    val partTitle: String,
    val uploader: String = "",
    val description: String = "",
    /** Verified source-side performer credit, never a Bilibili uploader/channel display name. */
    val artistCredit: String = "",
    val partIndex: Int? = null,
    /** Catalogue mark from a contiguous numbered sequence in the same Bili submission. */
    val partCatalogue: String = "",
)

enum class ContentKind {
    PERFORMANCE,
    LECTURE,
    NON_CLASSICAL,
    UNKNOWN,
}

enum class YearKind {
    COMPOSITION,
    RECORDING,
    REISSUE,
    UNRESOLVED,
}

data class YearEvidence(val year: Int, val kind: YearKind)

data class RecordingRecognition(
    val kind: ContentKind,
    val source: PlayableSource,
    val composer: Composer? = null,
    val works: List<Work> = emptyList(),
    val performers: List<Performer> = emptyList(),
    val performanceCluster: PerformanceCluster? = null,
    val unknownOrchestra: Boolean = false,
    /** Plausible, unconfirmed names: must not be ranked or displayed as confirmed credits. */
    val candidates: List<String> = emptyList(),
    val arrangers: List<Performer> = emptyList(),
    val years: List<YearEvidence> = emptyList(),
    /**
     * Fetches are bounded; an incomplete dictionary is not evidence that a person does not exist.
     */
    val catalogueIssues: Set<String> = emptySet(),
    /** A whole recital may explicitly name two composers. Do not pick the first or double its listening time. */
    val programComposers: List<Composer> = emptyList(),
) {
    val composers: List<Composer> get() = composer?.let(::listOf) ?: programComposers

    /**
     * Unknown takes remain distinct by source; this fallback is not a positive cross-source match.
     */
    val deDuplicationKey: String
        get() = performanceCluster?.id ?: ("source:" + source.id)
}

internal data class AliasRef(val id: String, val kind: String)

internal data class HistoricalRecording(
    val id: String,
    val workId: String,
    val performerIds: Set<String>,
    val year: Int?,
    val orchestraId: String?,
    val sourceIds: Set<String> = emptySet(),
    val referenceCodes: Set<String> = emptySet(),
    val begin: String? = null,
    val end: String? = null,
)

/** A verified, complete numbered publication, not a count inferred from the local catalogue size. */
internal data class PublishedSet(val work: Work, val count: Int)

internal interface Dictionary {
    fun publishedSets(genre: String, catalogue: String): List<PublishedSet> = emptyList()

    fun possible(key: String): Boolean

    fun alias(key: String): List<AliasRef>

    fun composer(id: String): Composer?

    fun performer(id: String): Performer?

    fun work(id: String): Work?

    fun recordings(workId: String): List<HistoricalRecording>
}
