package com.tacomatow.monitor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GaugeCatalogTest {

    @Test
    fun `first run keeps the gauges the app shipped with`() {
        assertEquals(
            listOf("trans_pan", "trans_conv", "coolant", "oil", "rpm", "speed", "voltage"),
            GaugeCatalog.defaultIds(),
        )
    }

    @Test
    fun `every catalog id is unique and resolvable`() {
        val ids = GaugeCatalog.ITEMS.map { it.def.id }
        assertEquals(ids.size, ids.distinct().size)
        ids.forEach { assertNotNull(it, GaugeCatalog.byId(it)) }
    }

    @Test
    fun `every pid-backed gauge decodes a reply`() {
        val bytes = byteArrayOf(0x78, 0x30, 0x00, 0x00)
        GaugeCatalog.ITEMS.filter { it.def.mode.isNotEmpty() }.forEach { item ->
            assertNotNull("${item.def.id} decode", TacomaPids.decode(item.def, bytes))
        }
    }

    @Test
    fun `standard extras decode to documented values`() {
        assertEquals(176f, TacomaPids.decode(TacomaPids.IAT, byteArrayOf(0x78))!!, 0.01f)
        assertEquals(100f, TacomaPids.decode(TacomaPids.LOAD, byteArrayOf(0xFF.toByte()))!!, 0.01f)
        assertEquals(0f, TacomaPids.decode(TacomaPids.TIMING, byteArrayOf(0x80.toByte()))!!, 0.01f)
        assertEquals(0f, TacomaPids.decode(TacomaPids.STFT, byteArrayOf(0x80.toByte()))!!, 0.01f)
        assertEquals(
            0f,
            TacomaPids.decode(TacomaPids.LTFT, byteArrayOf(0x80.toByte(), 0x00))!!,
            0.01f,
        )
        // 100 raw / 20 = 5 L/h -> 1.321 gal/h
        assertEquals(
            1.321f,
            TacomaPids.decode(TacomaPids.FUEL_RATE, byteArrayOf(0x00, 0x64))!!,
            0.01f,
        )
        // 4000 raw / 10 = 400 C - 40 = 360 C -> 680 F
        assertEquals(
            680f,
            TacomaPids.decode(TacomaPids.CAT_TEMP, byteArrayOf(0x0F, 0xA0.toByte()))!!,
            0.01f,
        )
        // 4000 raw * 10 / 128 = 312.5 kPa -> 45.3 psi
        assertEquals(
            45.3f,
            TacomaPids.decode(TacomaPids.OIL_PRESSURE, byteArrayOf(0x0F, 0xA0.toByte()))!!,
            0.1f,
        )
    }
}
