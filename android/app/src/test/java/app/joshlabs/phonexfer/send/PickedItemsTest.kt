package app.joshlabs.phonexfer.send

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileKeyTest {
    @Test
    fun sameUriSameKey() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fa.pdf"
        assertEquals(fileKey(uri), fileKey(uri))
    }

    @Test
    fun differentUrisDiffer() {
        assertNotEquals(fileKey("content://x/1"), fileKey("content://x/2"))
    }

    /** MediaStore ids are positive, so document keys must never look like one. */
    @Test
    fun neverCollidesWithMediaStore() {
        val keys = (1..200).map { fileKey("content://x/$it") }
        assertTrue(keys.all { it < 0L })
        assertEquals(keys.size, keys.toSet().size)
    }
}
