package app.joshlabs.phonexfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeersTest {
    private val pixel = Peer("978a873b3e79a316", "Pixel_XL", "192.168.1.5", 17412)
    private val tab = Peer("aaaaaaaaaaaaaaaa", "Test_Tablet", "192.168.1.9", 17412)

    @Test
    fun roundTrips() {
        assertEquals(listOf(pixel, tab), decodePeers(encodePeers(listOf(pixel, tab))))
    }

    @Test
    fun emptyStringHasNoPeers() {
        assertTrue(decodePeers("").isEmpty())
    }

    @Test
    fun skipsBrokenLines() {
        val raw = "not-a-peer\n" + encodePeers(listOf(pixel))
        assertEquals(listOf(pixel), decodePeers(raw))
    }

    @Test
    fun sameTokenUpdatesInPlaceAndMovesToFront() {
        val moved = pixel.copy(host = "10.0.0.7")
        val list = upsertPeer(listOf(pixel, tab), moved)
        assertEquals(listOf(moved, tab), list)
    }

    @Test
    fun unknownNameStaysEmptyInsteadOfAPlaceholder() {
        val nameless = pixel.copy(name = "")
        assertEquals("", decodePeers(encodePeers(listOf(nameless))).first().name)
    }

    @Test
    fun keepsKnownNameWhenTheNewOneIsBlank() {
        val nameless = pixel.copy(name = "")
        assertEquals("Pixel_XL", upsertPeer(listOf(pixel), nameless).first().name)
    }

    @Test
    fun rescanSameHostReplacesOldTokenAndKeepsName() {
        val retokened = Peer("deadbeefdeadbeef", "", pixel.host, pixel.port)
        val list = upsertPeer(listOf(pixel, tab), retokened)
        assertEquals(1, list.count { it.host == pixel.host })
        assertEquals("deadbeefdeadbeef", list.first().token)
        assertEquals("Pixel_XL", list.first().name)
        assertEquals(tab, list[1])
    }

    @Test
    fun sameLearnedNameCollapsesToNewest() {
        val ghost = Peer("aaaaaaaaaaaaaaaa", "Test_MacBook", "192.168.2.10", 17412)
        val current = Peer("bbbbbbbbbbbbbbbb", "Test_MacBook", "192.168.2.48", 17412)
        assertEquals(listOf(current), upsertPeer(listOf(ghost), current))
    }

    @Test
    fun decodeCompactsDuplicateNamesFromOlderScans() {
        val raw = encodePeers(
            listOf(
                Peer("bbbbbbbbbbbbbbbb", "Test_MacBook", "192.168.2.48", 17412),
                Peer("aaaaaaaaaaaaaaaa", "Test_MacBook", "192.168.2.10", 17412),
            ),
        )
        assertEquals(
            listOf(Peer("bbbbbbbbbbbbbbbb", "Test_MacBook", "192.168.2.48", 17412)),
            decodePeers(raw),
        )
    }
}
