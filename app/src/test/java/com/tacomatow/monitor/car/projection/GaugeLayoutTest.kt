package com.tacomatow.monitor.car.projection

import com.tacomatow.monitor.obd.GaugeReading
import com.tacomatow.monitor.obd.ObdUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugeLayoutTest {

    private fun reading(
        id: String,
        value: Float?,
        status: String? = null,
        label: String = id,
    ) = GaugeReading(pidId = id, label = label, valueF = value, unit = "°F", status = status)

    private fun state(
        connected: Boolean = true,
        demo: Boolean = false,
        lastUpdateMs: Long = 1_000L,
        readings: Map<String, GaugeReading> = emptyMap(),
    ) = ObdUiState(
        connected = connected,
        demoMode = demo,
        lastUpdateMs = lastUpdateMs,
        readings = readings,
    )

    private fun tilesFor(vararg readings: GaugeReading, lastUpdateMs: Long = 1_000L): List<Tile> {
        val st = state(readings = readings.associateBy { it.pidId }, lastUpdateMs = lastUpdateMs)
        return GaugeLayout.tiles(st, GaugeLayout.staleness(lastUpdateMs + 500L, lastUpdateMs))
    }

    @Test
    fun `four tow tiles in a fixed order`() {
        val tiles = tilesFor(reading("trans_pan", 200f))
        assertEquals(
            listOf("trans_pan", "trans_conv", "coolant", "oil"),
            tiles.map { it.id },
        )
        assertEquals(listOf("Trans pan", "Converter out", "Coolant", "Engine oil"), tiles.map { it.label })
    }

    @Test
    fun `oil keeps its tile when the ecu has no data`() {
        val oil = tilesFor(reading("oil", null, status = "NO DATA")).last()
        assertEquals("—", oil.value)
        assertEquals(Tone.IDLE, oil.tone)
        assertTrue(oil.note.contains("no data"))
        assertTrue(oil.note.contains("no oil PID"))
    }

    @Test
    fun `car tiles follow the picked order and stop at four`() {
        val ids = listOf("rpm", "coolant", "speed", "oil", "iat", "load")
        val st = ObdUiState(
            connected = true,
            lastUpdateMs = 1_000L,
            gauges = ids,
            readings = ids.associateWith { id ->
                GaugeReading(pidId = id, label = id, valueF = 150f, unit = "°F")
            },
        )
        val tiles = GaugeLayout.tiles(st, Staleness.Fresh)
        assertEquals(listOf("rpm", "coolant", "speed", "oil"), tiles.map { it.id })
        assertEquals(listOf("RPM", "Coolant", "Speed", "Engine oil"), tiles.map { it.label })
    }

    @Test
    fun `a gauge without thresholds draws no band`() {
        val st = ObdUiState(
            connected = true,
            lastUpdateMs = 1_000L,
            gauges = listOf("rpm"),
            readings = mapOf(
                "rpm" to GaugeReading(pidId = "rpm", label = "RPM", valueF = 2100f, unit = "rpm"),
            ),
        )
        val tile = GaugeLayout.tiles(st, Staleness.Fresh).single()
        assertEquals(-1f, tile.bandFraction, 0.001f)
        assertEquals("2100", tile.value)
        assertEquals(Tone.OK, tile.tone)
    }

    @Test
    fun `converter note carries the delta over pan`() {
        val conv = tilesFor(reading("trans_pan", 218f), reading("trans_conv", 236f))[1]
        assertEquals("+18° over pan", conv.note)
        assertEquals("236", conv.value)
    }

    @Test
    fun `band fraction maps floor to zero and crit headroom to one`() {
        // pan: floor 100, crit 240, ceiling 260 -> span 160
        val low = tilesFor(reading("trans_pan", 100f))[0]
        val mid = tilesFor(reading("trans_pan", 218f))[0]
        val hot = tilesFor(reading("trans_pan", 300f))[0]
        assertEquals(0f, low.bandFraction, 0.001f)
        assertEquals((218f - 100f) / 160f, mid.bandFraction, 0.001f)
        assertEquals(1f, hot.bandFraction, 0.001f)
    }

    @Test
    fun `status drives tone and names the threshold`() {
        val warn = tilesFor(reading("trans_pan", 225f, status = "WARN"))[0]
        val crit = tilesFor(reading("trans_conv", 255f, status = "CRIT"))[1]
        assertEquals(Tone.WARN, warn.tone)
        assertEquals("ease off 220", warn.note)
        assertEquals(Tone.CRIT, crit.tone)
        assertEquals("stop 250", crit.note)
    }

    @Test
    fun `staleness boundaries`() {
        assertEquals(Staleness.Fresh, GaugeLayout.staleness(11_000L, 1_000L))
        assertEquals(Staleness.Stale(11), GaugeLayout.staleness(12_000L, 1_000L))
        assertEquals(Staleness.Stale(60), GaugeLayout.staleness(61_000L, 1_000L))
        assertEquals(Staleness.Dead, GaugeLayout.staleness(61_001L, 1_000L))
        assertEquals(Staleness.Dead, GaugeLayout.staleness(5_000L, 0L))
    }

    @Test
    fun `dead readings blank the tiles and say so`() {
        val st = state(readings = mapOf("trans_pan" to reading("trans_pan", 218f)), lastUpdateMs = 1_000L)
        val screen = GaugeLayout.screen(st, nowMs = 90_000L)
        assertEquals(Staleness.Dead, screen.staleness)
        assertEquals("—", screen.tiles[0].value)
        assertEquals("", screen.tiles[0].unit)
        assertEquals(-1f, screen.tiles[0].bandFraction, 0.001f)
        assertTrue(screen.banner.text.startsWith("No fresh data"))
    }

    @Test
    fun `stale readings keep the number but flag the age`() {
        val st = state(readings = mapOf("trans_pan" to reading("trans_pan", 218f)), lastUpdateMs = 1_000L)
        val screen = GaugeLayout.screen(st, nowMs = 15_000L)
        assertEquals(Staleness.Stale(14), screen.staleness)
        assertEquals("218", screen.tiles[0].value)
        assertEquals("stale 14s", screen.tiles[0].note)
        assertTrue(screen.banner.text.startsWith("Stale 14s"))
    }

    @Test
    fun `banner precedence`() {
        val crit = GaugeLayout.screen(
            state(readings = mapOf(
                "trans_pan" to reading("trans_pan", 245f, status = "CRIT"),
                "coolant" to reading("coolant", 224f, status = "WARN"),
            )),
            nowMs = 1_500L,
        )
        assertEquals(Tone.CRIT, crit.banner.tone)

        val warn = GaugeLayout.screen(
            state(readings = mapOf("coolant" to reading("coolant", 224f, status = "WARN"))),
            nowMs = 1_500L,
        )
        assertEquals(Tone.WARN, warn.banner.tone)

        val clear = GaugeLayout.screen(
            state(readings = mapOf("trans_pan" to reading("trans_pan", 200f))),
            nowMs = 1_500L,
        )
        assertEquals(Tone.OK, clear.banner.tone)
        assertEquals("All clear — keep pulling", clear.banner.text)

        val asleep = GaugeLayout.screen(state(demo = false), nowMs = 1_500L)
        assertTrue(asleep.banner.text.contains("Waiting for the truck"))

        val off = GaugeLayout.screen(state(connected = false), nowMs = 1_500L)
        assertTrue(off.banner.text.contains("Not connected"))
    }

    @Test
    fun `demo data is labelled as demo`() {
        val st = state(demo = true, readings = mapOf("trans_pan" to reading("trans_pan", 200f)))
        assertTrue(GaugeLayout.screen(st, nowMs = 1_500L).banner.text.contains("Demo"))
    }
}
