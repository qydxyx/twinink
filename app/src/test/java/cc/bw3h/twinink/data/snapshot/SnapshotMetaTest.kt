package cc.bw3h.twinink.data.snapshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotMetaTest {
    @Test
    fun roundTripJson() {
        val meta = SnapshotMeta(
            roomCode = "AB23CD",
            updatedAt = 1_700_000_000_000L,
            strokeCount = 4,
            inSession = true,
        )
        val parsed = SnapshotMeta.fromJson(meta.toJson())
        assertEquals(meta, parsed)
    }

    @Test
    fun missingFieldsDefault() {
        val parsed = SnapshotMeta.fromJson("{}")
        assertEquals("", parsed.roomCode)
        assertEquals(0L, parsed.updatedAt)
        assertEquals(0, parsed.strokeCount)
        assertFalse(parsed.inSession)
    }
}

class InkColorsTest {
    @Test
    fun parseRgb() {
        assertEquals(0xFFE85D4C.toInt(), parseColorArgb("#E85D4C"))
        assertEquals(0xFFE85D4C.toInt(), parseColorArgb("E85D4C"))
    }

    @Test
    fun parseArgb() {
        assertEquals(0x80FFFFFF.toInt(), parseColorArgb("#80FFFFFF"))
    }

    @Test
    fun fallbackOnBadLength() {
        assertEquals(0xFFE8E4D9.toInt(), parseColorArgb("#FFF"))
    }

    @Test
    fun defaultInkIsOpaque() {
        assertTrue(parseColorArgb("#FFF2EDE6").ushr(24) == 0xFF)
    }
}
