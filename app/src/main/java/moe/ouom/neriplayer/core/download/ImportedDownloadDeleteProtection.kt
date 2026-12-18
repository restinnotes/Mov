package moe.ouom.neriplayer.core.download

/** Gate the existing root-constrained managed-file deleter without changing any library membership. */
internal fun partitionImportedDownloadDeletes(
    plans: List<ManagedDownloadSongDeletePlan>,
    imports: Sequence<String>,
    physicalKeys: (String) -> Set<String>
): Pair<List<ManagedDownloadSongDeletePlan>, List<ManagedDownloadSongDeletePlan>> {
    val keysByTarget = plans.flatMap { it.requestedReferences }.distinct().associateWith(physicalKeys)
    if (keysByTarget.isEmpty()) return emptyList<ManagedDownloadSongDeletePlan>() to plans
    val targetKeys = keysByTarget.values.flatten().toHashSet()
    val protectedKeys = imports.flatMap { physicalKeys(it).asSequence() }.filter(targetKeys::contains).toHashSet()
    return plans.partition { plan ->
        plan.requestedReferences.any { ref -> keysByTarget[ref].orEmpty().any(protectedKeys::contains) }
    }
}
