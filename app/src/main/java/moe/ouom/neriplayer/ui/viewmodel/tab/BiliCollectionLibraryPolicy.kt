package moe.ouom.neriplayer.ui.viewmodel.tab

internal enum class BiliCollectionLibraryStatus {
    ACCOUNT_COLLECTION,
    EXTERNAL,
    UNKNOWN
}

internal fun resolveBiliCollectionLibraryStatus(
    signedIn: Boolean,
    accountMid: Long?,
    collection: BiliPlaylist,
    foundInAccount: Boolean?
): BiliCollectionLibraryStatus {
    if (collection.mediaId <= 0L) return BiliCollectionLibraryStatus.UNKNOWN
    if (!signedIn) return BiliCollectionLibraryStatus.EXTERNAL
    if (accountMid == null || accountMid <= 0L) return BiliCollectionLibraryStatus.UNKNOWN

    // The numeric owner identifies a created folder, not an arbitrary authored series.
    if (collection.kind == BiliPlaylistKind.CREATED_FAVORITE && collection.mid == accountMid) {
        return BiliCollectionLibraryStatus.ACCOUNT_COLLECTION
    }
    return when (foundInAccount) {
        true -> BiliCollectionLibraryStatus.ACCOUNT_COLLECTION
        false -> BiliCollectionLibraryStatus.EXTERNAL
        null -> BiliCollectionLibraryStatus.UNKNOWN
    }
}

internal fun matchesBiliAccountCollection(
    collection: BiliPlaylist,
    mediaId: Long,
    isVideoCollection: Boolean
): Boolean = mediaId > 0L && collection.mediaId == mediaId && when (collection.kind) {
    BiliPlaylistKind.CREATED_FAVORITE, BiliPlaylistKind.COLLECTED_FAVORITE -> !isVideoCollection
    BiliPlaylistKind.COLLECTION -> isVideoCollection
    // The Bilibili favorites endpoint lists folders and video collections, not series.
    BiliPlaylistKind.SERIES -> false
}
