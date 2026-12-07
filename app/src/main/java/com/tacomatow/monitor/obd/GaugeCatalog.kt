package com.tacomatow.monitor.obd

import android.content.Context

/**
 * Every gauge the app can show, in the order they are offered.
 *
 * This replaces the old stock list: the driver picks which entries are polled
 * and in what order, and that one list drives the phone dashboard (first two
 * big, rest in the strip) and the head-unit tiles (first four). Transmission
 * pan and converter stay ordinary entries — they can be turned off like
 * anything else — but they remain the default because they are what the app is
 * for.
 *
 * [defaultOn] is only the first-run selection. It matches the set the app
 * shipped before the picker existed, so an update does not silently start
 * polling extra PIDs on a slow clone.
 */
object GaugeCatalog {

    data class Item(
        val group: String,
        /** Phone-side name; the car tile uses the shorter [PidDef.label]. */
        val label: String,
        val def: PidDef,
        val defaultOn: Boolean,
    )

    val ITEMS = listOf(
        Item("Transmission", "Transmission pan", TacomaPids.TRANS_PAN, true),
        Item("Transmission", "Converter out", TacomaPids.TRANS_CONVERTER, true),
        Item("Engine", "Coolant", TacomaPids.COOLANT, true),
        Item("Engine", "Engine oil", TacomaPids.OIL, true),
        Item("Engine", "Oil pressure", TacomaPids.OIL_PRESSURE, false),
        Item("Engine", "Intake air", TacomaPids.IAT, false),
        Item("Engine", "Ambient air", TacomaPids.AMBIENT, false),
        Item("Engine", "Engine load", TacomaPids.LOAD, false),
        Item("Engine", "Throttle", TacomaPids.THROTTLE, false),
        Item("Engine", "Timing advance", TacomaPids.TIMING, false),
        Item("Engine", "Catalyst temp B1S1", TacomaPids.CAT_TEMP, false),
        Item("Fuel", "Fuel level", TacomaPids.FUEL_LEVEL, false),
        Item("Fuel", "Fuel rate", TacomaPids.FUEL_RATE, false),
        Item("Fuel", "Short fuel trim", TacomaPids.STFT, false),
        Item("Fuel", "Long fuel trim", TacomaPids.LTFT, false),
        Item("Drivetrain", "RPM", TacomaPids.RPM, true),
        Item("Drivetrain", "Speed", TacomaPids.SPEED, true),
        Item("Electrical", "Adapter voltage", TacomaPids.ADAPTER_VOLTAGE, true),
    )

    private val indexed: Map<String, Item> = ITEMS.associateBy { it.def.id }

    /** How many tiles the head unit's 2×2 grid holds. */
    const val MAX_CAR_TILES = 4

    fun byId(id: String): Item? = indexed[id]

    fun phoneLabel(id: String): String = indexed[id]?.label ?: id

    /** Short label for a car tile; upper-cased at draw time. */
    fun carLabel(id: String): String = indexed[id]?.def?.label ?: id

    fun defaultIds(): List<String> = ITEMS.filter { it.defaultOn }.map { it.def.id }

    /** Adapter voltage is read with ATRV, not as a PID. */
    fun isPid(id: String): Boolean = indexed[id]?.def?.mode?.isNotEmpty() == true
}

/**
 * The driver's gauge list, in display order, persisted as one comma-separated
 * string. Small enough that a preferences string beats a database, and it
 * survives a reinstall of the same package.
 */
object GaugeSelection {

    private const val PREFS = "tacoma"
    private const val KEY = "gauge_order_v1"

    /** Gauges the old Settings switches could turn off; pan/converter were fixed. */
    private val LEGACY_OPTIONAL = setOf("coolant", "oil", "rpm", "speed", "voltage")

    /**
     * Stored order, or a first-run list that carries over the old
     * `mon_<id>` switches. An unknown id (a gauge removed in a later build) is
     * dropped rather than left to poll nothing.
     */
    fun load(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null)
        if (raw != null) {
            val ids = raw.split(",").map { it.trim() }.filter { GaugeCatalog.byId(it) != null }
            if (ids.isNotEmpty()) return ids.distinct()
        }
        val migrated = GaugeCatalog.ITEMS.filter { item ->
            val id = item.def.id
            if (id in LEGACY_OPTIONAL) prefs.getBoolean("mon_$id", true) else item.defaultOn
        }.map { it.def.id }
        return migrated.ifEmpty { GaugeCatalog.defaultIds() }
    }

    fun save(context: Context, ids: List<String>) {
        val clean = ids.filter { GaugeCatalog.byId(it) != null }.distinct()
        if (clean.isEmpty()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, clean.joinToString(",")).apply()
    }
}
