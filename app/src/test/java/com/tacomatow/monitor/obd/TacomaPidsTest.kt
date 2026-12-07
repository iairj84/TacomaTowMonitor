package com.tacomatow.monitor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TacomaPidsTest {

    @Test
    fun `defFor keeps the 21-82 formula into polling`() {
        // The same bytes decoded 57 °F at detection and 14 °F while polling,
        // because polling always applied the 1627 equation.
        val candidate = TacomaPids.TransCandidate("7E0", "21", "82", "82", "21/82@7E0")
        val def = TacomaPids.defFor(candidate, "trans_pan", "Trans Pan", 220f, 240f)
        val bytes = byteArrayOf(0x10, 0x27, 0x00, 0x00)
        assertEquals(TacomaPids.decodeTrans("82", bytes), TacomaPids.decode(def, bytes))
        assertNotEquals(TacomaPids.decodeTrans("1627", bytes), TacomaPids.decode(def, bytes))
    }

    @Test
    fun `oil falls back from the standard PID to Toyota mode 22 DIDs`() {
        // The 2GR-FKS never answers 015C; these are the published requests that
        // do carry the modelled oil temperature.
        assertEquals("015C", TacomaPids.command(TacomaPids.OIL_CANDIDATES[0]))
        assertEquals("221F5C", TacomaPids.command(TacomaPids.OIL_CANDIDATES[1]))
        assertEquals("700", TacomaPids.OIL_CANDIDATES[1].header)
        assertEquals("2210F6", TacomaPids.command(TacomaPids.OIL_CANDIDATES[2]))
        assertEquals("700", TacomaPids.OIL_CANDIDATES[2].header)
    }

    @Test
    fun `every oil candidate decodes the same A minus 40 byte`() {
        // 0x78 = 120 -> 80 °C -> 176 °F, whichever request produced it.
        val bytes = byteArrayOf(0x78)
        assertEquals(176f, TacomaPids.decode(TacomaPids.OIL, bytes)!!, 0.01f)
        for (def in TacomaPids.OIL_CANDIDATES) {
            assertEquals(176f, TacomaPids.decode(def, bytes)!!, 0.01f)
        }
    }

    @Test
    fun `1627 default still decodes`() {
        val bytes = byteArrayOf(0x0A, 0x1C)
        assertEquals(
            TacomaPids.decodeTrans("1627", bytes),
            TacomaPids.decode(TacomaPids.TRANS_PAN, bytes),
        )
    }
}
