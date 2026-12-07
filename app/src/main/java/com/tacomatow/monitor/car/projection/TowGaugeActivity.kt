package com.tacomatow.monitor.car.projection

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.apps.auto.sdk.CarActivity
import com.tacomatow.monitor.obd.ObdForegroundService
import com.tacomatow.monitor.obd.ObdHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The gauge screen on the head unit.
 *
 * Runs as a legacy projection activity: Android Auto starts it and renders
 * whatever this view hierarchy draws. It is the only reason the app declares a
 * `projection` capability, and the reason the README's install instructions care
 * which package installed us.
 *
 * Live on plug-in. Every tow starts with the phone in a pocket, so the screen
 * brings the OBD loop up itself instead of waiting for the phone app: it starts
 * [ObdForegroundService] (the same tow-mode service the phone button starts) and
 * reconnects the remembered adapter. If the phone has never been granted
 * Bluetooth permission, or the system refuses a background foreground-service
 * start, the screen stays honest and shows the "open the app" state — the
 * refusal is logged, never hidden behind plausible-looking gauges.
 */
class TowGaugeActivity : CarActivity() {

    private lateinit var gauges: TowGaugeView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gauges = TowGaugeView(this)
        setContentView(gauges)
        gauges.render(GaugeLayout.screen(ObdHolder.repository.state.value, System.currentTimeMillis()))
    }

    override fun onStart() {
        super.onStart()
        bringUpLoop()
        // 2 Hz, and the view drops frames whose content did not change. The
        // ticker also ages the reading while values sit still, which is how
        // "stale 14s" appears instead of a frozen 218 °F.
        ticker = scope.launch {
            while (isActive) {
                gauges.render(
                    GaugeLayout.screen(ObdHolder.repository.state.value, System.currentTimeMillis()),
                )
                delay(REDRAW_MS)
            }
        }
    }

    override fun onStop() {
        ticker?.cancel()
        ticker = null
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun bringUpLoop() {
        val repository = ObdHolder.repository
        val state = repository.state.value
        if (state.connected || state.demoMode) return

        // A connectedDevice foreground service throws inside startForeground
        // when no Bluetooth runtime permission has been granted yet, and that
        // kills the process on the phone and the head unit together. A fresh
        // install first opened from the car is exactly that case, so do not
        // start a service that cannot live — the banner tells the driver to
        // open the phone app once.
        if (!bluetoothAllowed()) {
            Log.w(TAG, "No Bluetooth permission yet; open the phone app once")
            return
        }

        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            startForegroundService(Intent(this, ObdForegroundService::class.java))
        } catch (e: Exception) {
            // Android 12+ can refuse a foreground-service start; the gauges then
            // stay on the "open the phone app" state rather than reading a dead
            // socket.
            Log.w(TAG, "Car screen could not start the tow service", e)
            return
        }
        reconnectRemembered(prefs)
    }

    @SuppressLint("MissingPermission")
    private fun reconnectRemembered(prefs: SharedPreferences) {
        val mac = prefs.getString("last_mac", null) ?: return
        // Handed off: the dongle belongs to the other app until the driver returns.
        if (ObdHolder.repository.isHandoffArmed()) return
        if (!bluetoothAllowed()) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val device = try {
            adapter.getRemoteDevice(mac)
        } catch (_: IllegalArgumentException) {
            null
        } ?: return
        // Same radio the phone used last time: a remembered BLE channel means
        // this dongle must not be opened over SPP.
        val bleOnly = prefs.getString("ble_chan_$mac", null) != null
        ObdHolder.repository.connectAny(this, adapter, device, bleOnly) { ok, why ->
            if (!ok) Log.w(TAG, "Car screen reconnect failed: ${why ?: "unknown"}")
        }
    }

    private fun bluetoothAllowed(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_CONNECT
        } else {
            Manifest.permission.BLUETOOTH
        }
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        const val TAG = "TowProjection"
        const val PREFS = "tacoma"
        const val REDRAW_MS = 500L
    }
}
