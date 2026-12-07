package com.tacomatow.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tacomatow.monitor.obd.GaugeCatalog
import com.tacomatow.monitor.obd.GaugeReading
import com.tacomatow.monitor.obd.GaugeSelection
import com.tacomatow.monitor.obd.ObdForegroundService
import com.tacomatow.monitor.obd.ObdHolder
import com.tacomatow.monitor.obd.TripSummaries
import com.tacomatow.monitor.obd.TripSummary
import com.tacomatow.monitor.obd.ObdUiState
import com.tacomatow.monitor.ui.LocalTowPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.tacomatow.monitor.ui.TacomaTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val btPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* user sees error text if denied */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ObdHolder.repository.attachLogDir(File(filesDir, "tow-logs"))
        requestBtPermissions()
        setContent {
            val systemDark = isSystemInDarkTheme()
            // 0 = follow system, 1 = force dark, 2 = force light
            var themeMode by rememberSaveable { mutableIntStateOf(0) }
            val dark = when (themeMode) {
                1 -> true
                2 -> false
                else -> systemDark
            }
            TacomaTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TowHome(
                        dark = dark,
                        onToggleTheme = { themeMode = if (dark) 2 else 1 },
                    )
                }
            }
        }
    }

    private fun requestBtPermissions() {
        val needs = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            needs += Manifest.permission.BLUETOOTH_CONNECT
            needs += Manifest.permission.BLUETOOTH_SCAN
            needs += Manifest.permission.POST_NOTIFICATIONS
        } else {
            needs += Manifest.permission.ACCESS_FINE_LOCATION
        }
        val missing = needs.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) btPermissionLauncher.launch(missing.toTypedArray())
    }

    /**
     * Re-asks for Bluetooth alone: Tow mode has no use for the notification
     * permission, and asking for it here reads as the wrong prompt.
     */
    private fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT < 31) return
        val missing = listOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
        ).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) btPermissionLauncher.launch(missing.toTypedArray())
    }

    /** The permission a `connectedDevice` tow service needs on this API level. */
    private fun hasBluetoothPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 31) {
            Manifest.permission.BLUETOOTH_CONNECT
        } else {
            Manifest.permission.BLUETOOTH
        }
        return ContextCompat.checkSelfPermission(this, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** Remembered adapter so the app can reconnect without a picker. */
    private val prefs by lazy { getSharedPreferences("tacoma", MODE_PRIVATE) }

    private fun rememberDevice(device: BluetoothDevice) {
        prefs.edit()
            .putString("last_mac", device.address)
            .putString("last_name", device.name ?: device.address)
            .apply()
    }

    @SuppressLint("MissingPermission")
    @Composable
    private fun TowHome(dark: Boolean, onToggleTheme: () -> Unit) {
        val state by ObdHolder.repository.state.collectAsState()
        var showPicker by remember { mutableStateOf(false) }
        var connectMsg by remember { mutableStateOf<String?>(null) }
        var report by remember { mutableStateOf<com.tacomatow.monitor.obd.AdapterReport?>(null) }
        var tripSummary by remember { mutableStateOf<TripSummary?>(null) }
        var checking by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val lastMac = remember { prefs.getString("last_mac", null) }
        val lastName = remember { prefs.getString("last_name", null) }
        var gentle by remember { mutableStateOf(prefs.getBoolean("gentle_session", false)) }
        LaunchedEffect(gentle) { ObdHolder.repository.setGentle(gentle) }
        var showSettings by remember { mutableStateOf(false) }
        var checkRan by remember { mutableStateOf(prefs.getBoolean("check_ran", false)) }
        // Refreshed each time Settings opens, so it always reflects storage.
        var rememberedCh by remember { mutableStateOf<String?>(null) }
        var checkHidden by remember { mutableStateOf(prefs.getBoolean("check_hidden", false)) }
        val appContext = LocalContext.current
        var vehicleYear by remember { mutableStateOf(com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext).year?.toString() ?: "") }
        var vehicleTrim by remember { mutableStateOf(com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext).trim) }
        var vehicleCal by remember { mutableStateOf(com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext).calibration) }
        var readingCal by remember { mutableStateOf(false) }
        var vehicleMsg by remember { mutableStateOf<String?>(null) }
        // One ordered list: polling, the phone layout and the car tiles all
        // follow it. Stored under gauge_order_v1, migrating the old mon_ switches.
        var gauges by remember { mutableStateOf(GaugeSelection.load(appContext)) }
        LaunchedEffect(gauges) { ObdHolder.repository.setGauges(gauges) }
        var autoTried by remember { mutableStateOf(false) }
        val context = LocalContext.current

        // Set-and-forget: once a real adapter connects, keep polling with the
        // screen off without asking. Demo mode is excluded (no hardware).
        // A disconnect stops the "Reading trans temps" notification again —
        // it used to linger after the session was gone.
        LaunchedEffect(state.connected, state.demoMode) {
            if (state.connected && !state.demoMode) {
                startForegroundService(Intent(this@MainActivity, ObdForegroundService::class.java))
            } else {
                stopService(Intent(this@MainActivity, ObdForegroundService::class.java))
            }
        }

        // Auto-reconnect to the dongle used last time, once, on launch.
        LaunchedEffect(lastMac) {
            val mac = lastMac ?: return@LaunchedEffect
            if (autoTried || state.connected || state.demoMode) return@LaunchedEffect
            // Handed off: the dongle belongs to the other app until the driver comes back.
            if (ObdHolder.repository.isHandoffArmed()) return@LaunchedEffect
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) return@LaunchedEffect
            autoTried = true
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
                ?: return@LaunchedEffect
            val device = try {
                adapter.getRemoteDevice(mac)
            } catch (_: IllegalArgumentException) {
                null
            } ?: return@LaunchedEffect
            ObdHolder.repository.connectAny(this@MainActivity, adapter, device) { ok, why ->
                connectMsg = if (ok) null else why
            }
        }

        // Check GitHub once per launch. A failure here must never get in the way
        // of connecting to the truck, so it degrades to a quiet line of text.
        var update by remember { mutableStateOf<com.tacomatow.monitor.update.AppRelease?>(null) }
        var updateMsg by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            when (val r = com.tacomatow.monitor.update.UpdateChecker.check(BuildConfig.VERSION_NAME)) {
                is com.tacomatow.monitor.update.CheckResult.Available -> update = r.release
                is com.tacomatow.monitor.update.CheckResult.Failed -> updateMsg = r.reason
                com.tacomatow.monitor.update.CheckResult.UpToDate -> Unit
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Header(
                dark = dark,
                onToggleTheme = onToggleTheme,
                onOpenSettings = {
                    rememberedCh = lastMac?.let { prefs.getString("ble_chan_$it", null) }
                    showSettings = true
                },
            )

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                update?.let { rel ->
                    UpdateBanner(
                        release = rel,
                        notes = rel.notes,
                        onOpenRelease = {
                            // Not an installer at all: an install from here
                            // writes the wrong install record and the gauge
                            // screen vanishes from the head unit. The release
                            // APK is installed with KingInstaller.
                            startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    android.net.Uri.parse(
                                        "https://github.com/iairj84/TacomaTowMonitor/releases/latest",
                                    ),
                                ),
                            )
                        },
                        onDismiss = { update = null },
                    )
                    Spacer(Modifier.height(10.dp))
                }

                updateMsg?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }

                ConnectionPanel(
                    state = state,
                    lastName = lastName,
                    onConnect = { showPicker = true },
                    onReconnect = {
                        val mac = lastMac ?: return@ConnectionPanel
                        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
                        if (adapter == null) {
                            connectMsg = "No Bluetooth adapter on this phone."
                            return@ConnectionPanel
                        }
                        val device = try {
                            adapter.getRemoteDevice(mac)
                        } catch (_: IllegalArgumentException) { null }
                        if (device == null) {
                            connectMsg = "Saved adapter is no longer available — pick another."
                            showPicker = true
                            return@ConnectionPanel
                        }
                        ObdHolder.repository.connectAny(this@MainActivity, adapter, device) { ok, why ->
                            connectMsg = if (ok) null else why
                        }
                    },
                    onDemo = { ObdHolder.repository.startDemo() },
                    onDisconnect = { ObdHolder.repository.disconnect() },
                )

                connectMsg?.let {
                    Spacer(Modifier.height(8.dp))
                    NoticeCard(it)
                }

                if (!checkHidden) {
                    Spacer(Modifier.height(10.dp))
                    AdapterVerdictPanel(
                        connected = state.connected,
                        checking = checking,
                        report = report,
                        canHide = checkRan || report != null,
                        onHide = {
                            checkHidden = true
                            prefs.edit().putBoolean("check_hidden", true).apply()
                        },
                        onRun = {
                            checking = true
                            report = null
                            scope.launch {
                                report = ObdHolder.repository.runAdapterCheck()
                                checking = false
                                checkRan = true
                                prefs.edit().putBoolean("check_ran", true).apply()
                            }
                        },
                    )
                }

                Spacer(Modifier.height(14.dp))
                GaugeCluster(state, onDemo = { ObdHolder.repository.startDemo() })

                if (state.refusals.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    RefusalCard(state.refusals)
                }

                Spacer(Modifier.height(14.dp))
                ActionRow(
                    state = state,
                    onStartTowMode = {
                        // Without Bluetooth the service refuses its foreground
                        // slot and stops itself (it used to crash the process),
                        // so the button has to say what is missing rather than
                        // look like it did nothing.
                        if (hasBluetoothPermission()) {
                            startForegroundService(
                                Intent(this@MainActivity, ObdForegroundService::class.java),
                            )
                            connectMsg = null
                        } else {
                            connectMsg = "Tow mode needs Bluetooth. Allow it when the prompt " +
                                "appears, or open Settings → Apps → Tacoma Tow Monitor → " +
                                "Permissions and allow Nearby devices."
                            Toast.makeText(
                                this@MainActivity,
                                "Tow mode needs Bluetooth permission to keep reading with " +
                                    "the screen off.",
                                Toast.LENGTH_LONG,
                            ).show()
                            requestBluetoothPermission()
                        }
                    },
                    onToggleLogging = { ObdHolder.repository.toggleLogging() != null },
                    onTripSummary = { tripSummary = it },
                )

                state.logging.let {
                    if (it) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Recording this pull to CSV in app storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                tripSummary?.let { summary ->
                    Spacer(Modifier.height(10.dp))
                    TripSummaryCard(
                        summary = summary,
                        onShare = { AdapterLogShare.share(context, summary.shareText()) },
                        onDismiss = { tripSummary = null },
                    )
                }

                state.error?.let {
                    Spacer(Modifier.height(10.dp))
                    NoticeCard(it)
                }

                if (state.triedConnect) {
                    Spacer(Modifier.height(10.dp))
                    AdapterLog(
                        lines = state.diagnostics,
                        shareText = {
                            AdapterLogShare.build(
                                versionName = BuildConfig.VERSION_NAME,
                                versionCode = BuildConfig.VERSION_CODE,
                                adapterName = state.deviceName,
                                connected = state.connected,
                                protocol = state.diagnostics
                                    .firstOrNull { it.startsWith("protocol:") }
                                    ?.removePrefix("protocol:")?.trim(),
                                voltage = state.voltage,
                                lines = state.diagnostics,
                            )
                        },
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            startActivity(Intent(this@MainActivity, DiagnosticsActivity::class.java))
                        },
                        enabled = state.connected,
                    ) {
                        Text("Diagnostics")
                    }
                }

                Spacer(Modifier.height(28.dp).navigationBarsPadding())
            }
        }

        if (showSettings) {
            SettingsDialog(
                gentle = gentle,
                onGentle = {
                    gentle = it
                    prefs.edit().putBoolean("gentle_session", it).apply()
                },
                gauges = gauges,
                onToggleGauge = { id ->
                    val next = if (gauges.contains(id)) {
                        // At least one gauge stays, or there is no dashboard.
                        if (gauges.size > 1) gauges - id else gauges
                    } else {
                        gauges + id
                    }
                    if (next != gauges) {
                        gauges = next
                        GaugeSelection.save(appContext, next)
                    }
                },
                onMoveGauge = { id, by ->
                    val from = gauges.indexOf(id)
                    val to = from + by
                    if (from >= 0 && to in gauges.indices) {
                        val next = gauges.toMutableList()
                        next.add(to, next.removeAt(from))
                        gauges = next
                        GaugeSelection.save(appContext, next)
                    }
                },
                showCheck = !checkHidden,
                checkEnabled = checkRan,
                rememberedLabel = rememberedCh?.let { raw ->
                    runCatching {
                        raw.split("|").joinToString(" / ") { it.take(8) }
                    }.getOrNull()
                },
                onForgetChannel = {
                    lastMac?.let { ObdHolder.repository.forgetChannel(it) }
                    rememberedCh = null
                },
                onShowCheck = {
                    checkHidden = !it
                    prefs.edit().putBoolean("check_hidden", !it).apply()
                },
                vehicleYear = vehicleYear,
                onVehicleYear = { t ->
                    vehicleYear = t.filter { it.isDigit() }.take(4)
                    val cur = com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext)
                    com.tacomatow.monitor.obd.VehicleProfileStore.save(appContext, cur.copy(year = vehicleYear.toIntOrNull()?.takeIf { it in 1980..2100 }))
                },
                vehicleTrim = vehicleTrim,
                onVehicleTrim = { t ->
                    vehicleTrim = t
                    val cur = com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext)
                    com.tacomatow.monitor.obd.VehicleProfileStore.save(appContext, cur.copy(trim = t))
                },
                vehicleCal = vehicleCal,
                onVehicleCal = { t ->
                    vehicleCal = t
                    val cur = com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext)
                    com.tacomatow.monitor.obd.VehicleProfileStore.save(appContext, cur.copy(calibration = t))
                },
                readingCal = readingCal,
                vehicleMsg = vehicleMsg,
                onReadCal = {
                    readingCal = true
                    scope.launch {
                        val cal = ObdHolder.repository.readCalibrationId()
                        if (cal != null) {
                            vehicleCal = cal
                            val cur = com.tacomatow.monitor.obd.VehicleProfileStore.load(appContext)
                            com.tacomatow.monitor.obd.VehicleProfileStore.save(appContext, cur.copy(calibration = cal))
                            vehicleMsg = "Calibration read from the ECU: $cal"
                        } else {
                            vehicleMsg = "This ECU didn't publish a CALID (09 04) - type it instead."
                        }
                        readingCal = false
                    }
                },
                connected = state.connected,
                onDismiss = { showSettings = false },
            )
        }

        if (showPicker) {
            BluetoothPicker(
                onPick = { device, ble ->
                    showPicker = false
                    val mgr = getSystemService(BluetoothManager::class.java)
                    val adapter: BluetoothAdapter? = mgr?.adapter
                    if (adapter == null) {
                        connectMsg = "No Bluetooth adapter on this phone."
                        return@BluetoothPicker
                    }
                    val done: (Boolean, String?) -> Unit = { ok, why ->
                        connectMsg = if (ok) null else (why ?: "Connect failed")
                        if (ok) rememberDevice(device)
                    }
                    ObdHolder.repository.connectAny(this@MainActivity, adapter, device, ble, done)
                },
                onDismiss = { showPicker = false },
            )
        }
    }

    @Composable
    private fun Header(dark: Boolean, onToggleTheme: () -> Unit, onOpenSettings: () -> Unit) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Tacoma tow · 2019 V6",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "Transmission monitor",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    imageVector = if (dark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    contentDescription = if (dark) "Switch to light theme" else "Switch to dark theme",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }

    @Composable
    private fun ConnectionPanel(
        state: ObdUiState,
        lastName: String?,
        onConnect: () -> Unit,
        onReconnect: () -> Unit,
        onDemo: () -> Unit,
        onDisconnect: () -> Unit,
    ) {
        val palette = LocalTowPalette.current
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (state.connected) palette.ok else palette.idle),
                )
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.connected) (state.deviceName ?: "Connected") else "No adapter",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        when {
                            state.demoMode -> "Demo data — no dongle attached"
                            state.connected -> "Live from the ELM327"
                            lastName != null -> "Last used: $lastName"
                            else -> "Ignition on, then connect"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.connected) {
                    OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                } else if (lastName != null) {
                    Button(onClick = onReconnect) { Text("Reconnect") }
                    Spacer(Modifier.size(8.dp))
                    OutlinedButton(onClick = onConnect) { Text("Change") }
                } else {
                    Button(onClick = onConnect) { Text("Connect") }
                    Spacer(Modifier.size(8.dp))
                    FilledTonalButton(onClick = onDemo) { Text("Demo") }
                }
            }
        }
    }

    @Composable
    private fun ActionRow(
        state: ObdUiState,
        onStartTowMode: () -> Unit,
        /** True when logging just started, false when it just stopped. */
        onToggleLogging: () -> Boolean,
        onTripSummary: (TripSummary?) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onStartTowMode,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Sync, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Tow mode")
            }
            Button(
                onClick = {
                    if (onToggleLogging()) {
                        onTripSummary(null)
                    } else {
                        scope.launch {
                            onTripSummary(ObdHolder.repository.readTripSummary())
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = if (state.logging) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Icon(
                    imageVector = if (state.logging) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(if (state.logging) "Stop log" else "Log trip")
            }
        }
            Spacer(Modifier.height(6.dp))
            Text(
                if (state.connected) "Tow mode is on — alarms keep running with the screen off." else "Tow mode starts on connect — alarms keep running with the screen off.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    /**
     * Plain-language diagnosis of the adapter. Answers the only question that
     * matters before spending money: can this dongle carry extended Toyota
     * traffic at all, or is the truck refusing the identifier?
     */
    @Composable
    private fun AdapterVerdictPanel(
        connected: Boolean,
        checking: Boolean,
        report: com.tacomatow.monitor.obd.AdapterReport?,
        canHide: Boolean,
        onHide: () -> Unit,
        onRun: () -> Unit,
    ) {
        val palette = LocalTowPalette.current
        val accent = when (report?.verdict) {
            com.tacomatow.monitor.obd.AdapterVerdict.EXTENDED_OK -> palette.ok
            com.tacomatow.monitor.obd.AdapterVerdict.ECU_REFUSED,
            com.tacomatow.monitor.obd.AdapterVerdict.ADAPTER_SEARCHING,
            com.tacomatow.monitor.obd.AdapterVerdict.ADAPTER_LOCKS_ON_MANUFACTURER -> palette.warn
            com.tacomatow.monitor.obd.AdapterVerdict.SESSION_REFUSED,
            com.tacomatow.monitor.obd.AdapterVerdict.ADAPTER_LIMITED,
            com.tacomatow.monitor.obd.AdapterVerdict.BASELINE_FAILED -> palette.crit
            else -> palette.idle
        }
        var showProbes by remember { mutableStateOf(false) }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Adapter check",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (canHide && !checking) {
                        TextButton(onClick = onHide) { Text("Hide") }
                    }
                    Button(onClick = onRun, enabled = connected && !checking) {
                        Text(if (checking) "Checking…" else if (report == null) "Run" else "Re-run")
                    }
                }

                if (report == null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Tests whether this dongle can read Toyota's extended data. Run it before " +
                            "buying another adapter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    return@Column
                }

                Spacer(Modifier.height(10.dp))
                Text(report.headline, style = MaterialTheme.typography.titleMedium, color = accent)
                Spacer(Modifier.height(4.dp))
                Text(
                    report.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (report.steps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "What to do",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    report.steps.forEachIndexed { index, step ->
                        Row(Modifier.padding(bottom = 4.dp)) {
                            Text(
                                "${index + 1}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = accent,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            Text(step, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                report.identity?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Seen as $it" + (report.protocol?.let { p -> " · protocol $p" } ?: ""),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                report.firmware?.let { fw ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                                                    "Chip",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        fw.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        fw.explanation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        (if (fw.reflashable) "Reflashable in principle — " else "Not reflashable — ") + fw.advice,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (fw.reflashable) palette.warn else palette.crit,
                    )
                }

                TextButton(onClick = { showProbes = !showProbes }) {
                    Text(if (showProbes) "Hide probe details" else "Show probe details")
                }
                if (showProbes) {
                    report.probes.forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                value ?: "—",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun NoticeCard(message: String) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                message,
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }

    // ---------- gauges ----------

    private fun statusWord(status: String?): String = when (status) {
        "CRIT" -> "Stop — cool down"
        "WARN" -> "Ease off"
        "HOLD" -> "Holding"
        "NO DATA" -> "No data"
        else -> "Normal"
    }

    private fun overallTowStatus(state: ObdUiState): Pair<String, String> {
        val all = state.readings.values.mapNotNull { it.status }
        // Adapter voltage is not the truck talking, so it never counts as live.
        val live = state.readings.values.any { it.pidId != "voltage" && it.valueF != null }
        val headline = when {
            all.contains("CRIT") -> "Stop — cool down" to
                "A temp is past its limit. Back off now, keep the engine running so the cooler keeps working."
            all.contains("WARN") -> "Ease off" to
                "Temps are climbing into the caution band. Drop speed, hold the gear, watch the pan."
            state.demoMode -> "Demo pull" to "Simulated climb — no dongle attached."
            // A link with no reading is not "all clear": this banner is what
            // sat green over four blank gauges.
            state.connected && !live -> "Waiting for the truck" to
                "The adapter is connected but no temperature has come back yet — check the ignition is on."
            state.connected -> "All clear — keep pulling" to "Pan and converter are inside their working bands."
            else -> "Not connected" to "Connect with the ignition on, or preview with demo data."
        }
        return headline
    }

    /** Large transmission gauge: the number you glance at while pulling. */
    @Composable
    private fun HeroGauge(
        g: GaugeReading?,
        title: String,
        warnF: Float?,
        critF: Float?,
        deltaF: Float? = null,
        unit: String = "°F",
    ) {
        val palette = LocalTowPalette.current
        val status = g?.status
        val value = g?.valueF
        val accent = when (status) {
            "CRIT" -> palette.crit
            "WARN" -> palette.warn
            "HOLD", "NO DATA" -> palette.idle
            else -> palette.ok
        }
        val surface = when (status) {
            "CRIT" -> palette.critSurface
            "WARN" -> palette.warnSurface
            "HOLD", "NO DATA" -> palette.idleSurface
            else -> palette.okSurface
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (status == null || status == "WARN" || status == "CRIT") {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                statusWord(status),
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                            )
                        }
                    } else {
                        Text(
                            statusWord(status),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = value?.let { "%.0f".format(it) } ?: "—",
                        style = MaterialTheme.typography.displayLarge,
                        color = if (value == null) palette.idle else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        g?.unit ?: unit,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp, bottom = 12.dp),
                    )
                    if (deltaF != null && value != null) {
                        Text(
                            if (deltaF >= 0) "+%.0f° over pan".format(deltaF) else "%.0f° under pan".format(deltaF),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (deltaF > 30) palette.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 10.dp, bottom = 16.dp),
                        )
                    }
                }
                // Bands and the ease-off caption only exist where a real
                // threshold does; RPM or oil pressure gets the number alone.
                if (warnF != null && critF != null) {
                    Spacer(Modifier.height(4.dp))
                    ThresholdBar(value = value, warnF = warnF, critF = critF)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "Mark sits where this temp is. Ease off at ${"%.0f".format(warnF)}°F, " +
                            "stop at ${"%.0f".format(critF)}°F.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    @Composable
    private fun ThresholdBar(value: Float?, warnF: Float, critF: Float) {
        val palette = LocalTowPalette.current
        val lo = 100f
        val hi = critF + 20f
        val span = hi - lo
        val warnFrac = ((warnF - lo) / span).coerceIn(0f, 1f)
        val critFrac = ((critF - lo) / span).coerceIn(0f, 1f)
        // Null value = no reading: show the empty band with no marker rather
        // than parking a tick at zero and implying a cold transmission.
        val valueFrac = value?.let { ((it - lo) / span).coerceIn(0f, 1f) }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(16.dp),
        ) {
            val barWidth = maxWidth
            // Three zones across the temperature range the gauge watches: the
            // colour under the marker is the verdict on where it sits.
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(50))
                    .background(palette.track),
            ) {
                Box(Modifier.weight(warnFrac.coerceAtLeast(0.001f)).fillMaxHeight().background(palette.ok.copy(alpha = 0.55f)))
                Box(Modifier.weight((critFrac - warnFrac).coerceAtLeast(0.001f)).fillMaxHeight().background(palette.warn.copy(alpha = 0.8f)))
                Box(Modifier.weight((1f - critFrac).coerceAtLeast(0.001f)).fillMaxHeight().background(palette.crit.copy(alpha = 0.8f)))
            }
            if (valueFrac != null) {
                Box(
                    Modifier
                        .offset(x = (barWidth - 4.dp) * valueFrac)
                        .align(Alignment.CenterStart)
                        .width(4.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface),
                )
            }
        }
    }

    @Composable
    private fun TelemetryStrip(readings: List<GaugeReading>) {
        if (readings.isEmpty()) return
        val palette = LocalTowPalette.current
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            // Four per row keeps each number readable however many gauges the
            // driver picked; a short row pads its empty columns.
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                readings.chunked(4).forEach { chunk ->
                    Row(Modifier.fillMaxWidth()) {
                        chunk.forEachIndexed { index, g ->
                            val accent = when (g.status) {
                                "CRIT" -> palette.crit
                                "WARN" -> palette.warn
                                "HOLD", "NO DATA" -> palette.idle
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Column(
                                Modifier.weight(1f).padding(horizontal = 14.dp),
                            ) {
                                Text(
                                    g.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(2.dp))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        g.valueF?.let {
                                            if (g.unit == "rpm") it.toInt().toString() else "%.0f".format(it)
                                        } ?: "—",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = if (g.valueF == null) palette.idle else accent,
                                    )
                                    Text(
                                        " ${g.unit}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 2.dp, start = 2.dp),
                                    )
                                }
                            }
                            if (index < chunk.lastIndex) {
                                Box(
                                    Modifier
                                        .width(1.dp)
                                        .height(38.dp)
                                        .align(Alignment.CenterVertically)
                                        .background(MaterialTheme.colorScheme.outlineVariant),
                                )
                            }
                        }
                        repeat(4 - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    @Composable
    private fun TowStatusBanner(state: ObdUiState) {
        val palette = LocalTowPalette.current
        val (title, subtitle) = overallTowStatus(state)
        val dot = when {
            state.readings.values.any { it.status == "CRIT" } -> palette.crit
            state.readings.values.any { it.status == "WARN" } -> palette.warn
            state.connected && state.readings.values.any { it.pidId != "voltage" && it.valueF != null } -> palette.ok
            else -> palette.idle
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    @Composable
    private fun GaugeCluster(state: ObdUiState, onDemo: () -> Unit) {
        if (!state.connected) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("Nothing connected", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Connect your ELM327 with the ignition on. Paired classic dongles appear first; " +
                            "BLE ones like odbble are found by scanning.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onDemo) { Text("Preview with demo data") }
                }
            }
            return
        }

        val selected = state.gauges.ifEmpty { GaugeCatalog.defaultIds() }
        // Nothing back from the truck yet: the session is waking up, not the
        // driver having picked nothing.
        if (state.readings.isEmpty()) {
            TransmissionWaiting(connected = state.connected, asleep = state.powertrainAsleep)
            return
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TowStatusBanner(state)
            // The driver's order decides the layout: two big cards, the rest in
            // the strip. Converter-out keeps its delta over pan when both show.
            val pan = state.readings["trans_pan"]?.valueF
            selected.take(2).forEach { id ->
                val g = state.readings[id]
                val item = GaugeCatalog.byId(id)
                val delta = if (id == "trans_conv" && g?.valueF != null && pan != null) {
                    g.valueF - pan
                } else {
                    null
                }
                HeroGauge(
                    g = g,
                    title = item?.label ?: id,
                    warnF = item?.def?.warnF,
                    critF = item?.def?.critF,
                    deltaF = delta,
                    unit = item?.def?.unit ?: "",
                )
            }

            // One quiet strip instead of a grid of look-alike cards.
            TelemetryStrip(selected.drop(2).mapNotNull { state.readings[it] })

            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Updated " + (state.lastUpdateMs.takeIf { it > 0 }
                        ?.let { android.text.format.DateFormat.format("HH:mm:ss", it) } ?: "—"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    // The strip already carries it when picked; this corner is
                    // only for the case where it was left out.
                    state.voltage?.takeIf { "voltage" !in selected }
                        ?.let { "Adapter %.1f V".format(it) } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    /**
     * The truck answered "7F" — it refused the identifier. Worth saying out
     * loud: an empty gauge reads as "the app is broken", while 7F 22 31 is
     * proof the request arrived and the calibration simply has no such data.
     */
    @Composable
    private fun SettingsDialog(
        gentle: Boolean,
        onGentle: (Boolean) -> Unit,
        gauges: List<String>,
        onToggleGauge: (String) -> Unit,
        onMoveGauge: (String, Int) -> Unit,
        showCheck: Boolean,
        checkEnabled: Boolean,
        onShowCheck: (Boolean) -> Unit,
        rememberedLabel: String?,
        onForgetChannel: () -> Unit,
        vehicleYear: String,
        onVehicleYear: (String) -> Unit,
        vehicleTrim: String,
        onVehicleTrim: (String) -> Unit,
        vehicleCal: String,
        onVehicleCal: (String) -> Unit,
        readingCal: Boolean,
        vehicleMsg: String?,
        onReadCal: () -> Unit,
        connected: Boolean,
        onDismiss: () -> Unit,
    ) {
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
            title = { Text("Settings") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Gauges",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Order is the layout: the first two are the big cards, the rest sit in the " +
                            "strip, and the car screen draws the first four. Only selected gauges are " +
                            "polled, so a slow dongle is not asked for numbers you never see.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    gauges.forEachIndexed { index, id ->
                        val item = GaugeCatalog.byId(id) ?: return@forEachIndexed
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                SwitchRow(
                                    item.label,
                                    "${item.group} · ${item.def.unit} · ${index + 1}",
                                    true,
                                ) { onToggleGauge(id) }
                            }
                            TextButton(onClick = { onMoveGauge(id, -1) }, enabled = index > 0) {
                                Text("↑")
                            }
                            TextButton(
                                onClick = { onMoveGauge(id, 1) },
                                enabled = index < gauges.lastIndex,
                            ) { Text("↓") }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Add a gauge",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GaugeCatalog.ITEMS.filter { it.def.id !in gauges }.forEach { item ->
                        SwitchRow(item.label, "${item.group} · ${item.def.unit}", false) {
                            onToggleGauge(item.def.id)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Session",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SwitchRow(
                        "Gentle session",
                        "One probe, no extended-session request, no protocol retry, slower polling. " +
                            "Use it when the truck has already stopped answering and you want the lightest possible touch.",
                        gentle,
                        onChange = onGentle,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Adapter check",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SwitchRow(
                        "Show adapter check",
                        if (checkEnabled) "Run once from the home screen, then hide it here."
                        else "Run the check from the home screen first — then you can hide it here.",
                        showCheck,
                        enabled = checkEnabled,
                        onChange = onShowCheck,
                    )
                    rememberedLabel?.let { label ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Remembered channel", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "$label — the channel this adapter proved. Forget it if " +
                                        "reconnects start landing on the wrong channel again.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(onClick = onForgetChannel) { Text("Forget") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Vehicle",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Stamped on every recorded change so an import can be checked against this truck.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = vehicleYear,
                            onValueChange = onVehicleYear,
                            label = { Text("Year") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = vehicleTrim,
                            onValueChange = onVehicleTrim,
                            label = { Text("Trim") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = vehicleCal,
                            onValueChange = onVehicleCal,
                            label = { Text("Calibration ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onReadCal, enabled = connected && !readingCal) {
                            Text(if (readingCal) "Reading..." else "Read")
                        }
                    }
                    vehicleMsg?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
    }

    @Composable
    private fun SwitchRow(
        title: String,
        subtitle: String?,
        checked: Boolean,
        enabled: Boolean = true,
        onChange: (Boolean) -> Unit,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                subtitle?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
        }
    }

    @Composable
    private fun RefusalCard(refusals: List<String>) {
        val palette = LocalTowPalette.current
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.idle),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    "Refused by the ECU",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.idle,
                )
                Spacer(Modifier.height(6.dp))
                refusals.forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "A 7F reply is an answer, not silence: your request reached the ECU and it " +
                        "said this identifier isn't supported. Another adapter will get the same " +
                        "reply, so this is the one case where new hardware cannot help.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    /**
     * Update prompt. Shown only when GitHub reports a higher version, so a
     * normal launch stays quiet.
     */
    @Composable
    private fun UpdateBanner(
        release: com.tacomatow.monitor.update.AppRelease,
        notes: String,
        onOpenRelease: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        val palette = LocalTowPalette.current
        val summary = remember(notes) {
            notes.lineSequence()
                .map { it.trim().removePrefix("-").trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?.take(160)
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.warn),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    "Update available · v${release.version}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.warn,
                )
                summary?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Install it with KingInstaller, or the car screen disappears.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenRelease) { Text("Release page") }
                    TextButton(onClick = onDismiss) { Text("Later") }
                }
            }
        }
    }

    @Composable
    private fun AdapterLog(lines: List<String>, shareText: () -> String) {
        var open by remember { mutableStateOf(false) }
        var copied by remember { mutableStateOf(false) }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Adapter log",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            AdapterLogShare.copy(this@MainActivity, shareText())
                            copied = true
                        },
                    ) {
                        Text(if (copied) "Copied" else "Copy")
                    }
                    TextButton(
                        onClick = { AdapterLogShare.share(this@MainActivity, shareText()) },
                    ) {
                        Text("Share")
                    }
                    OutlinedButton(onClick = { open = !open }) {
                        Text(if (open) "Hide" else "Show")
                    }
                }
                if (open) {
                    Spacer(Modifier.height(8.dp))
                    if (lines.isEmpty()) {
                        Text("Nothing recorded yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        lines.forEach { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    // ---------- adapter picker ----------

    private data class BleHit(val device: BluetoothDevice, val name: String?, val rssi: Int)

    private val OBD_KEYWORDS = listOf(
        "obd", "obd2", "elm", "vgate", "vlink", "veepeak", "odb", "odble",
        "kiwi", "plx", "lemur", "konnwei", "tonwon", "icar", "obdlink",
        "bafx", "vcheck", "foseal", "panlong", "vpeak",
    )

    private fun looksLikeObd(name: String?): Boolean {
        val n = name?.lowercase().orEmpty()
        return OBD_KEYWORDS.any { n.contains(it) }
    }

    private fun rssiBars(rssi: Int): String = when {
        rssi >= -55 -> "▂▄▆█"
        rssi >= -67 -> "▂▄▆"
        rssi >= -80 -> "▂▄"
        else -> "▂"
    }

    @SuppressLint("MissingPermission")
    @Composable
    private fun BluetoothPicker(onPick: (BluetoothDevice, Boolean) -> Unit, onDismiss: () -> Unit) {
        val mgr = getSystemService(BluetoothManager::class.java)
        val adapter: BluetoothAdapter? = mgr?.adapter
        val bonded: List<BluetoothDevice> = try {
            adapter?.bondedDevices?.toList().orEmpty()
        } catch (se: SecurityException) {
            emptyList()
        }
        var scanning by remember { mutableStateOf(false) }
        var bleHits by remember { mutableStateOf(listOf<BleHit>()) }
        var showAllBle by remember { mutableStateOf(false) }
        var scanMsg by remember { mutableStateOf<String?>(null) }
        val scanCallback = remember {
            object : android.bluetooth.le.ScanCallback() {
                @SuppressLint("MissingPermission")
                override fun onScanResult(type: Int, result: android.bluetooth.le.ScanResult) {
                    val d = result.device ?: return
                    val name = try {
                        result.scanRecord?.deviceName ?: d.name
                    } catch (se: SecurityException) { null }
                    val hit = BleHit(d, name, result.rssi)
                    bleHits = (bleHits.filterNot { it.device.address == d.address } + hit)
                        .sortedByDescending { it.rssi }
                }

                override fun onScanFailed(code: Int) {
                    scanMsg = "BLE scan failed ($code). Is Bluetooth on?"
                    scanning = false
                }
            }
        }
        fun stopScan() {
            try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
            scanning = false
        }

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Adapter",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("Choose your ELM327", style = MaterialTheme.typography.titleLarge)
                    }
                    IconButton(onClick = { stopScan(); onDismiss() }) {
                        Text("✕", style = MaterialTheme.typography.headlineSmall)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { SectionLabel("Paired · Bluetooth classic") }
                    if (bonded.isEmpty()) {
                        item {
                            Text(
                                "No paired devices. Pair the dongle in Android Bluetooth settings first (PIN 0000 or 1234), then reopen this screen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(bonded) { d ->
                            PickerRow(
                                title = d.name ?: "Unnamed device",
                                subtitle = d.address,
                                trailing = "PAIRED",
                                onClick = { stopScan(); onPick(d, false) },
                            )
                        }
                    }

                    item { Spacer(Modifier.height(6.dp)) }
                    item { SectionLabel("Nearby · Bluetooth LE") }
                    item {
                        Text(
                            "BLE dongles need no pairing. Scan and tap the one in your truck.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    bleHits = emptyList()
                                    scanMsg = null
                                    try {
                                        val s = adapter?.bluetoothLeScanner
                                        if (s == null) {
                                            scanMsg = "No BLE scanner — is Bluetooth on?"
                                        } else {
                                            s.startScan(
                                                null,
                                                android.bluetooth.le.ScanSettings.Builder()
                                                    .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY)
                                                    .build(),
                                                scanCallback,
                                            )
                                            scanning = true
                                            android.os.Handler(android.os.Looper.getMainLooper())
                                                .postDelayed({ stopScan() }, 12_000)
                                        }
                                    } catch (se: SecurityException) {
                                        scanMsg = "Bluetooth permission denied."
                                    }
                                },
                                enabled = !scanning,
                            ) { Text(if (scanning) "Scanning…" else "Scan") }
                            if (scanning) {
                                OutlinedButton(onClick = { stopScan() }) { Text("Stop") }
                            }
                        }
                    }
                    scanMsg?.let { msg ->
                        item {
                            Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    val likely = bleHits.filter { looksLikeObd(it.name) }
                    val other = bleHits.filterNot { looksLikeObd(it.name) }
                    if (bleHits.isNotEmpty() && likely.isEmpty()) {
                        item {
                            Text(
                                "No obvious OBD names nearby — listed strongest signal first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (likely.isNotEmpty()) {
                        item { SectionLabel("Likely OBD adapters") }
                    }
                    items(likely, key = { it.device.address }) { h ->
                        PickerRow(
                            title = h.name ?: "Unknown device",
                            subtitle = h.device.address,
                            trailing = "${rssiBars(h.rssi)}  ${h.rssi} dBm",
                            onClick = { stopScan(); onPick(h.device, true) },
                        )
                    }
                    if (other.isNotEmpty()) {
                        item {
                            OutlinedButton(onClick = { showAllBle = !showAllBle }) {
                                Text(
                                    if (showAllBle) "Hide ${other.size} other devices"
                                    else "Show ${other.size} other devices"
                                )
                            }
                        }
                    }
                    if (showAllBle) {
                        items(other, key = { it.device.address }) { h ->
                            PickerRow(
                                title = h.name ?: "Unknown device",
                                subtitle = h.device.address,
                                trailing = "${rssiBars(h.rssi)}  ${h.rssi} dBm",
                                onClick = { stopScan(); onPick(h.device, true) },
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }

    @Composable
    private fun PickerRow(title: String, subtitle: String, trailing: String, onClick: () -> Unit) {
        Card(
            onClick = onClick,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    trailing,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}


    @Composable
    private fun TripSummaryCard(
        summary: TripSummary,
        onShare: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Trip summary",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("Hide") }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${summary.dateLabel} · ${summary.samples} samples over " +
                        TripSummaries.fmtDur(summary.durationSec),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                TripSummaryRow(
                    "Trans pan",
                    summary.maxPanF,
                    summary.abovePanSec,
                    summary.thresholdF,
                )
                TripSummaryRow(
                    "Converter out",
                    summary.maxConvF,
                    summary.aboveConvSec,
                    summary.thresholdF,
                )
                TripSummaryRow("Coolant", summary.maxCoolantF, null, summary.thresholdF)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onShare) { Text("Share trip") }
            }
        }
    }

    @Composable
    private fun TripSummaryRow(label: String, maxF: Float?, aboveSec: Long?, thresholdF: Float) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                (maxF?.let { "max %.0f°F".format(it) } ?: "—") +
                    (aboveSec?.let { " · ${TripSummaries.fmtAbove(it)} above ${thresholdF.toInt()}°F" } ?: ""),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

/**
 * "Detecting…" must not be the last word for ever.
 *
 * A BLE dongle that was connected a minute ago can hand back a link that
 * accepts writes and never answers — indistinguishable from a slow scan — so
 * after a few seconds say what to do about it.
 */
@Composable
private fun TransmissionWaiting(connected: Boolean, asleep: Boolean) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(12_000)
        slow = true
    }
    val (text, emphasis) = when {
        // The adapter links off the battery long before the key is on, so
        // "connected" says nothing about the truck being awake.
        asleep -> "The adapter is connected, but nothing on the engine bus is answering. " +
            "Turn the ignition to RUN — at ACC the powertrain computers stay asleep. " +
            "The app keeps asking and picks the gauges up when they wake." to true
        !connected -> "Not connected — choose the adapter again." to false
        slow -> "No transmission replies yet. Rebuilding the adapter session automatically — " +
            "if it stays quiet, the dongle itself needs a power cycle (unplug it for 5 seconds)." to true
        else -> "Detecting the transmission temperature request…" to false
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (emphasis) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
