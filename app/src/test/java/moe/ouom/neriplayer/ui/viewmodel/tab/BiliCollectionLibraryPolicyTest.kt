package moe.ouom.neriplayer.ui.viewmodel.tab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliCollectionLibraryPolicyTest {
    private val folder = BiliPlaylist(17L, 9L, 23L, "钢琴", 3, "")
    private val collection = folder.copy(kind = BiliPlaylistKind.COLLECTION)

    @Test
    fun playlistTitleAndKindAloneDoNotEstablishOwnership() {
        assertEquals(BiliCollectionLibraryStatus.UNKNOWN, resolveBiliCollectionLibraryStatus(true, 24L, folder, null))
        assertEquals(BiliCollectionLibraryStatus.EXTERNAL, resolveBiliCollectionLibraryStatus(true, 24L, folder, false))
    }

    @Test
    fun createdFoldersUseOwnerIdAndCollectedItemsUseAccountMembership() {
        assertEquals(BiliCollectionLibraryStatus.ACCOUNT_COLLECTION, resolveBiliCollectionLibraryStatus(true, 23L, folder, null))
        assertEquals(BiliCollectionLibraryStatus.ACCOUNT_COLLECTION, resolveBiliCollectionLibraryStatus(true, 24L, collection, true))
        assertEquals(BiliCollectionLibraryStatus.UNKNOWN, resolveBiliCollectionLibraryStatus(true, 23L, collection, null))
    }

    @Test
    fun missingAccountIdentityOrUnverifiedLookupCannotUnlockSave() {
        assertEquals(BiliCollectionLibraryStatus.UNKNOWN, resolveBiliCollectionLibraryStatus(true, null, collection, true))
        assertEquals(BiliCollectionLibraryStatus.UNKNOWN, resolveBiliCollectionLibraryStatus(true, 23L, collection, null))
        assertEquals(BiliCollectionLibraryStatus.UNKNOWN, resolveBiliCollectionLibraryStatus(false, null, collection.copy(mediaId = 0), null))
        assertEquals(BiliCollectionLibraryStatus.EXTERNAL, resolveBiliCollectionLibraryStatus(false, null, collection, null))
    }

    @Test
    fun accountMembershipMatchesExactIdAndCollectionTypeNotTitleOrFolderAlias() {
        assertTrue(matchesBiliAccountCollection(collection, 17L, true))
        assertTrue(matchesBiliAccountCollection(folder, 17L, false))
        assertFalse(matchesBiliAccountCollection(collection, 17L, false))
        assertFalse(matchesBiliAccountCollection(collection, 9L, true))
        assertFalse(matchesBiliAccountCollection(folder, 17L, true))
        assertFalse(matchesBiliAccountCollection(collection.copy(kind = BiliPlaylistKind.SERIES), 17L, true))
    }
}
