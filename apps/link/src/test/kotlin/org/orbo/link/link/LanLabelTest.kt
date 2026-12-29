package org.orbo.link.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.orbo.link.server.LanAddress

class LanLabelTest {
    @Test
    fun lanStatusTextShowsAddressOrPortOnly() {
        assertEquals("LAN: 192.168.1.20:47821", LanAddress.statusText(47821, "192.168.1.20"))
        assertEquals("LAN: port 47821", LanAddress.statusText(47821, null))
    }

    @Test
    fun addsOrboLinkPrefix() {
        assertEquals("Orbo Link Pixel 7", LinkProtocol.lanServiceLabel("Pixel 7"))
        assertEquals("Orbo Link Phone", LinkProtocol.lanServiceLabel("   "))
        assertEquals("Orbo Link Phone", LinkProtocol.lanServiceLabel("\u0001\u0002"))
    }

    @Test
    fun stripsControlsAndTrims() {
        assertEquals("Orbo Link My Phone", LinkProtocol.lanServiceLabel("  My\u0007 Phone  "))
    }

    @Test
    fun capsAt63Utf8Bytes() {
        val long = "A".repeat(120)
        val label = LinkProtocol.lanServiceLabel(long)
        assertTrue(label.toByteArray(Charsets.UTF_8).size <= 63)
        assertTrue(label.startsWith("Orbo Link "))
        assertEquals(63, label.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun neverSplitsAMultiByteCodePoint() {
        // 4-byte emoji repeated: 10 bytes prefix + 13 emoji = 62 bytes; the 14th adds 4 -> 66 > 63.
        val label = LinkProtocol.lanServiceLabel("\uD83D\uDE00".repeat(30))
        val bytes = label.toByteArray(Charsets.UTF_8).size
        assertTrue("bytes=$bytes", bytes <= 63)
        assertEquals(62, bytes)
        // Must still be valid UTF-8 (no broken surrogate halves).
        assertEquals(label, String(label.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertFalse(label.contains('\uFFFD'))
    }
}
