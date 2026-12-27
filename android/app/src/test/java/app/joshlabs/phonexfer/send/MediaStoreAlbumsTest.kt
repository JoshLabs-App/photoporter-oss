package app.joshlabs.phonexfer.send

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStoreAlbumsTest {
    @Test
    fun groupsByBucketNewestFirst() {
        val albums = groupAlbums(
            listOf(
                AlbumEntry(11L, "Camera", 3L),
                AlbumEntry(22L, "Screenshots", 2L),
                AlbumEntry(11L, "Camera", 1L),
            ),
        )
        assertEquals(listOf(11L, 22L), albums.map { it.id })
        assertEquals(listOf(2, 1), albums.map { it.count })
        assertEquals(3L, albums.first().coverId)
    }

    @Test
    fun skipsMissingBucket() {
        val albums = groupAlbums(listOf(AlbumEntry(0L, "", 9L)))
        assertEquals(emptyList<Album>(), albums)
    }
}
