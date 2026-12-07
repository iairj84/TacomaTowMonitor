package com.tacomatow.monitor.car.projection

import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/**
 * Projection entry point: Android Auto binds this service and launches the
 * activity it returns, in place of the template screens in
 * `car/TacomaCarAppService`.
 *
 * Two app types live in this one APK on purpose — the template pane stays for a
 * developer head unit, and this draws the gauges — because both read the same
 * ELM327 session and one dongle cannot serve two processes.
 *
 * The activity it returns is hosted in this app's process, not Android Auto's:
 * the projection SDK calls back with live `Service` objects (which cannot cross a
 * binder), so `ObdHolder` and `ObdForegroundService` here are the same instances
 * the phone UI uses. Nothing may be moved into a separate `android:process`
 * without breaking the shared ELM327 session.
 */
class TowProjectionService : CarActivityService() {

    private var hostReady = false

    /**
     * The SDK builds its host by loading `DynamicApiFactory` out of the Android
     * Auto APK when this service is created. If that load fails, `super`
     * throws — and an exception from `Service.onCreate` is fatal to the whole
     * process, which is also the phone app. Fail this service instead: the car
     * screen stays empty, everything else keeps working.
     */
    override fun onCreate() {
        hostReady = try {
            super.onCreate()
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Projection host unavailable — car screen disabled", e)
            false
        }
        if (!hostReady) stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (hostReady) super.onBind(intent) else null

    override fun getCarActivity(): Class<out CarActivity> = TowGaugeActivity::class.java

    private companion object {
        const val TAG = "TowProjection"
    }
}
