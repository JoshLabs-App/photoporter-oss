package app.joshlabs.phonexfer.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    @Test
    fun roundTrip() {
        val pairing = Pairing("aaaaaaaaaaaaaaaa", "192.168.1.8", 17412)
        assertEquals(pairing, Pairing.parse(pairing.encode()))
    }

    @Test
    fun rejectsBad() {
        assertNull(Pairing.parse("http://example"))
        assertNull(Pairing.parse("phonexfer/1/zz/192.168.1.8/17412"))
        assertNull(Pairing.parse("phonexfer/1/0123456789abcdef/192.168.1.8/99999"))
    }
}

class NamesTest {
    @Test
    fun uniqueSuffix() {
        val existing = setOf("a.jpg", "a-2.jpg")
        assertEquals("a-3.jpg", uniqueName(existing, "a.jpg"))
        assertEquals("b.jpg", uniqueName(existing, "b.jpg"))
    }

    @Test
    fun stripsPath() {
        assertEquals("x.jpg", safeFileName("../x.jpg"))
    }

    @Test
    fun fallbackFollowsWhatIsBeingSent() {
        assertEquals(FALLBACK_PHOTO_NAME, safeFileName(""))
        assertEquals(FALLBACK_FILE_NAME, safeFileName("", FALLBACK_FILE_NAME))
    }

    @Test
    fun fileMimeKnownOrOpaque() {
        assertEquals("application/pdf", fileMimeFromName("report.PDF"))
        assertEquals("video/mp4", fileMimeFromName("clip.mp4"))
        assertEquals("image/jpeg", fileMimeFromName("a.jpg"))
        assertEquals(OCTET_STREAM, fileMimeFromName("archive.7z"))
        assertEquals(OCTET_STREAM, fileMimeFromName("noextension"))
    }

    /** The extension is all the receiver gets to route photo from video by. */
    @Test
    fun videoKnownByExtension() {
        assertTrue(isVideoName("clip.mp4"))
        assertTrue(isVideoName("CLIP.MOV"))
        assertTrue(isVideoName("a.3gp"))
        assertFalse(isVideoName("a.jpg"))
        assertFalse(isVideoName("a.heic"))
        assertFalse(isVideoName("mp4"))
        assertFalse(isVideoName(""))
    }

    @Test
    fun videoMimeKnownOrMp4() {
        assertEquals("video/quicktime", videoMimeFromName("a.MOV"))
        assertEquals("video/mp4", videoMimeFromName("a.m4v"))
        assertEquals("video/mp4", videoMimeFromName("a.whatever"))
    }

    @Test
    fun albumKeepsNameDropsTraversal() {
        assertEquals("AdobeLightroom", safeAlbumName("AdobeLightroom"))
        assertEquals("微信", safeAlbumName("微信"))
        assertEquals("album", safeAlbumName("../.."))
        assertEquals("album", safeAlbumName(""))
        assertEquals("passwd", safeAlbumName("../../etc/passwd"))
    }
}

class DateTakenTest {
    @Test
    fun blankFallsBackToNow() {
        assertEquals(99L, parseExifDateTaken(null, nowMillis = 99L))
        assertEquals(99L, parseExifDateTaken("", nowMillis = 99L))
        assertEquals(99L, parseExifDateTaken("short", nowMillis = 99L))
        assertEquals(99L, parseExifDateTaken("not-a-date-at-all!!", nowMillis = 99L))
    }

    @Test
    fun readsExifLocalTime() {
        val millis = parseExifDateTaken("2024:03:15 08:30:00", nowMillis = 1L)
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        assertEquals(2024, cal.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.MARCH, cal.get(java.util.Calendar.MONTH))
        assertEquals(15, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(8, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun ignoresSubsecondsSuffix() {
        val a = parseExifDateTaken("2024:03:15 08:30:00", nowMillis = 1L)
        val b = parseExifDateTaken("2024:03:15 08:30:00.123", nowMillis = 1L)
        assertEquals(a, b)
    }
}

class PingBodyTest {
    @Test
    fun readsDeviceName() {
        assertEquals("Pixel_XL", deviceFromPing("""{"ok":true,"device":"Pixel_XL"}"""))
    }

    @Test
    fun olderReceiverHasNoName() {
        assertEquals("", deviceFromPing("""{"ok":true}"""))
        assertEquals("", deviceFromPing("""{"ok":true,"device":""}"""))
    }

    @Test
    fun sanitisesWhatItIsGiven() {
        assertEquals("a_b", deviceFromPing("""{"device":"a/b"}"""))
    }
}

class NetworkPolicyTest {
    @Test
    fun wifiAllowed() {
        assertTrue(networkAllowed(hasWifi = true, hasCellular = false))
    }

    /** A hotspot host reads as cellular, and its subnet is where the receiver is. */
    @Test
    fun cellularAllowed() {
        assertTrue(networkAllowed(hasWifi = false, hasCellular = true))
    }

    @Test
    fun noLinkBlocked() {
        assertFalse(networkAllowed(hasWifi = false, hasCellular = false))
    }
}
