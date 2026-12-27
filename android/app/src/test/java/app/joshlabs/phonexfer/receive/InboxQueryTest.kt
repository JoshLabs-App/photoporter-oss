package app.joshlabs.phonexfer.receive

import org.junit.Assert.assertEquals
import org.junit.Test

class InboxQueryTest {
    @Test
    fun labelFromRelativePath() {
        assertEquals(
            "SM-S918W/AdobeLightroom",
            inboxFolderLabel("Pictures/PhoneInbox/SM-S918W/AdobeLightroom/", false),
        )
    }

    @Test
    fun labelFromLegacyFilePath() {
        assertEquals(
            "SM-S918W/相册 测试",
            inboxFolderLabel("/storage/emulated/0/Pictures/PhoneInbox/SM-S918W/相册 测试/a.jpg", true),
        )
    }

    /** Two top folders, one label: a video rejoins the album its photos went to. */
    @Test
    fun videoUnderMoviesSharesTheAlbumLabel() {
        assertEquals(
            "SM-S918W/Camera",
            inboxFolderLabel("Movies/PhoneInbox/SM-S918W/Camera/", false),
        )
        assertEquals(
            inboxFolderLabel("Pictures/PhoneInbox/SM-S918W/Camera/", false),
            inboxFolderLabel("Movies/PhoneInbox/SM-S918W/Camera/", false),
        )
    }

    @Test
    fun skipsPathsOutsideInbox() {
        assertEquals("", inboxFolderLabel("Pictures/Camera/", false))
        assertEquals("", inboxFolderLabel("/storage/emulated/0/Pictures/PhoneInbox/a.jpg", true))
    }
}
