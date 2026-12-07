package com.tacomatow.monitor.car.projection

import com.tacomatow.monitor.obd.GaugeCatalog
import com.tacomatow.monitor.obd.ObdUiState
import com.tacomatow.monitor.obd.PidDef
import com.tacomatow.monitor.obd.TacomaPids

/**
 * Everything the car screen draws, worked out without touching Android.
 *
 * The head unit gets a Canvas, so the layout maths and every string have to be
 * settled before `onDraw` runs: no formatting, no threshold decisions and no
 * staleness judgement inside the draw pass. Keeping it here also means the
 * tow-critical behaviour — which tile is red, when the numbers stop being
 * trustworthy — is unit-tested instead of eyeballed in a car.
 */
enum class Tone { OK, WARN, CRIT, IDLE }

/**
 * How old the newest reading is.
 *
 * A gauge that keeps showing 218 °F after the adapter died is the failure that
 * actually costs a transmission, so age is a first-class part of the screen
 * rather than something the driver has to infer.
 */
sealed interface Staleness {
    data object Fresh : Staleness

    /** [seconds] since the newest reading; the screen says so out loud. */
    data class Stale(val seconds: Int) : Staleness

    data object Dead : Staleness
}

data class Tile(
    val id: String,
    val label: String,
    /** "218", or "—" when there is nothing current to show. */
    val value: String,
    val unit: String,
    /** Where the value sits on its band, 0..1. Negative when unknown. */
    val bandFraction: Float,
    /** Zone edges on the same 0..1 scale; negative when the gauge has none. */
    val warnFraction: Float,
    val critFraction: Float,
    val tone: Tone,
    /** Plain-language state under the number: "ease off 220", "no data". */
    val note: String,
)

data class Banner(val text: String, val tone: Tone)

data class Screen(
    val banner: Banner,
    val tiles: List<Tile>,
    val staleness: Staleness,
)

object GaugeLayout {

    const val STALE_AFTER_MS = 10_000L
    const val DEAD_AFTER_MS = 60_000L

    /** Bottom of the drawn band: below this the bar is simply empty. */
    private const val BAND_FLOOR_F = 100f

    /** Headroom past CRIT so a pegged reading still has somewhere to sit. */
    private const val BAND_HEADROOM_F = 20f

    fun screen(state: ObdUiState, nowMs: Long): Screen {
        val staleness = staleness(nowMs, state.lastUpdateMs)
        return Screen(
            banner = banner(state, staleness),
            tiles = tiles(state, staleness),
            staleness = staleness,
        )
    }

    fun staleness(nowMs: Long, lastUpdateMs: Long): Staleness {
        if (lastUpdateMs <= 0L) return Staleness.Dead
        val age = (nowMs - lastUpdateMs).coerceAtLeast(0L)
        return when {
            age <= STALE_AFTER_MS -> Staleness.Fresh
            age <= DEAD_AFTER_MS -> Staleness.Stale((age / 1000L).toInt().coerceAtLeast(1))
            else -> Staleness.Dead
        }
    }

    fun tiles(state: ObdUiState, staleness: Staleness): List<Tile> {
        val pan = state.readings["trans_pan"]?.valueF
        val current = staleness !is Staleness.Dead
        // The driver's order, first four fit the 2×2 grid. Empty state is the
        // pre-connect / test case: draw the app's tow defaults.
        val ids = (state.gauges.ifEmpty { GaugeCatalog.defaultIds() })
            .take(GaugeCatalog.MAX_CAR_TILES)
        return ids.mapNotNull { id -> GaugeCatalog.byId(id)?.def }.map { def ->
            val reading = state.readings[def.id]
            val value = reading?.valueF
            val known = current && value != null
            Tile(
                id = def.id,
                label = labelFor(def.id),
                value = if (known) "%.0f".format(value) else "—",
                unit = if (known) def.unit else "",
                bandFraction = if (known) bandFraction(def, value!!) else -1f,
                warnFraction = thresholdFraction(def, def.warnF),
                critFraction = thresholdFraction(def, def.critF),
                tone = if (!current) Tone.IDLE else toneFor(reading?.status),
                note = noteFor(
                    def = def,
                    status = reading?.status,
                    value = value,
                    pan = pan,
                    known = known,
                    staleness = staleness,
                ),
            )
        }
    }

    fun banner(state: ObdUiState, staleness: Staleness): Banner {
        val statuses = state.readings.values.mapNotNull { it.status }
        // Adapter voltage is not the truck talking, so it never counts as live.
        val live = state.readings.values.any { it.pidId != "voltage" && it.valueF != null }
        return when {
            statuses.contains("CRIT") -> Banner("Stop — cool down", Tone.CRIT)
            statuses.contains("WARN") -> Banner("Ease off — watch the climb", Tone.WARN)
            !live -> Banner(
                when {
                    state.demoMode -> "Demo pull — no dongle attached"
                    state.connected -> "Waiting for the truck — ignition on?"
                    else -> "Not connected — open Tacoma Tow Monitor on the phone"
                },
                Tone.IDLE,
            )
            staleness is Staleness.Dead -> Banner("No fresh data — adapter not answering", Tone.IDLE)
            staleness is Staleness.Stale ->
                Banner("Stale ${staleness.seconds}s — adapter not answering", Tone.IDLE)
            state.demoMode -> Banner("Demo pull — inside the bands", Tone.OK)
            else -> Banner("All clear — keep pulling", Tone.OK)
        }
    }

    private fun labelFor(id: String): String = when (id) {
        "trans_pan" -> "Trans pan"
        "trans_conv" -> "Converter out"
        "coolant" -> "Coolant"
        "oil" -> "Engine oil"
        else -> GaugeCatalog.carLabel(id)
    }

    private fun toneFor(status: String?): Tone = when (status) {
        "CRIT" -> Tone.CRIT
        "WARN" -> Tone.WARN
        "NO DATA" -> Tone.IDLE
        else -> Tone.OK
    }

    private fun bandFraction(def: PidDef, value: Float): Float {
        if (def.warnF == null || def.critF == null) return -1f
        return fractionOf(def, value)
    }

    private fun thresholdFraction(def: PidDef, threshold: Float?): Float {
        if (threshold == null || def.critF == null) return -1f
        return fractionOf(def, threshold)
    }

    /** Shared so a zone edge in the bar and the value tick use one scale. */
    private fun fractionOf(def: PidDef, value: Float): Float {
        val crit = def.critF ?: return -1f
        val floor = def.minF ?: BAND_FLOOR_F
        val span = (crit + BAND_HEADROOM_F) - floor
        if (span <= 0f) return -1f
        return ((value - floor) / span).coerceIn(0f, 1f)
    }

    private fun noteFor(
        def: PidDef,
        status: String?,
        value: Float?,
        pan: Float?,
        known: Boolean,
        staleness: Staleness,
    ): String {
        if (status == "NO DATA") {
            return if (def.id == "oil") "no data · no oil PID answered" else "no data"
        }
        if (status == "CRIT") return "stop ${def.critF?.let { "%.0f".format(it) } ?: ""}".trim()
        if (status == "WARN") return "ease off ${def.warnF?.let { "%.0f".format(it) } ?: ""}".trim()
        if (def.id == "trans_conv" && known && value != null && pan != null) {
            return "%+.0f° over pan".format(value - pan)
        }
        return when (staleness) {
            is Staleness.Stale -> "stale ${staleness.seconds}s"
            Staleness.Dead -> "no current reading"
            Staleness.Fresh -> if (known) "ok" else "no current reading"
        }
    }
}
