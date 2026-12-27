package app.joshlabs.phonexfer.send

import app.joshlabs.phonexfer.Prefs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BucketSelectionTest {
    @Test
    fun noAlbumsMeansNoBucketFilter() {
        assertNull(bucketSelection("bucket_id", emptyList()))
    }

    @Test
    fun manyAlbumsBecomeInClause() {
        val filter = bucketSelection("bucket_id", listOf(-11L, 22L))
        assertEquals("bucket_id IN (?,?)", filter?.first)
        assertArrayEquals(arrayOf("-11", "22"), filter?.second)
    }

    @Test
    fun decodesStoredIds() {
        assertEquals(listOf(-11L, 22L), Prefs.decodeIds("-11,22"))
        assertEquals(emptyList<Long>(), Prefs.decodeIds(""))
    }
}
