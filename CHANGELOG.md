# Changelog

- 0.9.42: Gauges are picked, not fixed. Settings → Gauges is an ordered list of
  every channel the truck can publish — the tow set, Toyota oil pressure
  (`22106A@700`) and the standard SAE extras (load, timing, intake/ambient air,
  throttle, fuel level/rate, fuel trims, catalyst temp, adapter voltage) — and
  that one list drives polling, the phone layout (first two big, rest in the
  strip) and the car screen's first four tiles. Existing `mon_*` switches are
  migrated on first run, and the default set is unchanged so an update does not
  start polling extra PIDs on a slow clone.

- 0.9.41: Engine oil temperature now reads on the 2GR-FKS. The truck has no oil
  sender and never answers SAE `015C`, so the oil card sat at NO DATA for good;
  the poll loop now falls back to Toyota's modelled value at `221F5C@700`
  (OBDb's 2013-2023 Tacoma signal set) and then ScanGauge's published
  `2210F6@700`, rejects a decode outside -40…400 °F instead of drawing it, and
  keeps the card on screen as NO DATA if every request goes unanswered. Demo
  mode shows the oil gauge too.

- 2026-12-07: Added `tools/aa-doctor.sh`: one read-only adb pass that prints the phone's Android Auto version, both install-record fields for the app and the `CAR.VALIDATOR` decisions, so "no entry in Android Auto" is reported with evidence instead of guesses. Checked on the API 34 emulator: an `adb install` there records `installerPackageName=null` / `initiatingPackageName=com.android.shell`, which Android Auto denies.
- 2026-12-07: Documented the half-record trap behind "installed it with KingInstaller and there is still no Tacoma entry in Android Auto": installing over the `adb` build from the DHU loop keeps `installerPackageName` at `com.android.shell`, so only the initiator is repaired and Android Auto still denies the package. Uninstall first, install fresh with KingInstaller, force-stop Android Auto, then check Customize launcher; `adb logcat | grep CAR.VALIDATOR` names the failed check.
- 2026-12-07: measured the "temps beside Maps" question on the DHU (AA 18.2, 800×480). No third card: AA never registers a sideloaded Car App Library service (not in `GH.AppIconFactory`'s template-app list, no `CarAppService` resolution for our package), and the media slot is single-occupancy. Rig kept opt-in as `./gradlew assembleDebug -PtowTemplate`; findings in `docs/NOTES.md`.
- 0.9.40: fix the projection crash — the bundled 2018 SDK's `CarActivityHostImpl` is compiled against support-v4 fragments, and this app is AndroidX-only, so `com.google.android.gms.car.e.<clinit>` died with `NoClassDefFoundError: android.support.v4.app.FragmentManager` the moment a head unit hosted the activity. `android.enableJetifier=true` rewrites the SDK's support-library references, and `androidx.fragment:fragment:1.8.2` puts the rewritten classes on the runtime classpath. Crash trace taken from the phone (`adb logcat -b crash`).
- 2026-12-07: `tools/dhu.sh --usb` — USB accessory mode for the Desktop Head Unit, because Android Auto 18.x removed “Start head unit server” from its developer settings (the service is still in the APK, unexported, and the 2018 SDK's `DynamicApiFactory` is still present). README now says to use USB instead of the ADB tunnel.

- 2026-12-07: Added `tools/dhu.sh` and `tools/dhu-shot.ps1` so the car screen can be tested at the desk: build, install over adb, forward 5277, start the Desktop Head Unit and grab a frame, with the phone's crash buffer printed after. `adb install` is deliberate for this loop — the DHU skips the installer-record gate; the truck still needs KingInstaller.

- 2026-12-07: One Android Auto entry instead of two. The Car App Library template service was still declared, so the truck listed both "Tacoma Tow Monitor" (host-rendered pane) and "Tacoma Tow Temps" (projection gauges); a template cannot render on a real head unit, so it is no longer declared and only the projection screen remains. The template classes stay in the tree, unregistered.

- 2026-12-07: The phone's **Tow mode** button now says what it is missing. With Bluetooth permission denied it used to start the service anyway — which either crashed the process (0.9.36) or quietly stopped itself (0.9.37). It now checks first, shows a notice with the Settings path, re-asks for the permission, and only starts the service when it can actually keep a foreground slot.

- 2026-12-07: Fixed the crash behind Android Auto's "Tacoma Tow Monitor has encountered an unexpected error". The head-unit screen started the tow foreground service before any Bluetooth runtime permission existed, `startForeground` threw `SecurityException` for the `connectedDevice` type on API 34+, and the app process died — taking the phone dashboard with it. The screen now checks the permission first and tells the driver to open the app, and the service gives up its own foreground slot instead of throwing, so a missing permission can never kill the process again. Reproduced on an API 34 emulator before and after.

- 2026-12-07: Head-unit gauge screen — the four tow temps drawn on a Canvas through the legacy projection SDK, with threshold bands, "+N° over pan", and numbers that dim to "stale Ns" at 10 s and blank at 60 s. It brings the OBD loop up by itself on plug-in, both car descriptor names are declared, and the updater becomes a read-only release check: no APK download, no hashing and no install permission, because a self-install rewrites the install record Android Auto checks and hides the screen. The gauge activity was confirmed to run in this app's own process (the projection SDK hands the service live objects, so views and the OBD loop share one session). Installed with KingInstaller; build and unit tests pass, DHU/truck not yet exercised. Design: `docs/superpowers/specs/2026-12-07-android-auto-projection-design.md`.

- 2026-11-19: Fixed blank gauges plus pairing prompts on connect. The picker's BLE flag was being discarded, so a BLE pick opened an SPP socket first — that is what made Android ask to pair — and `connect()` accepted any session that answered AT, so a dual-mode dongle's classic bridge that carries no CAN traffic won and the BLE radio was never tried. A BLE pick now stays on BLE, the last working radio is tried first, an unbonded device is skipped instead of prompting, the secure-socket fallback is gone, and a session that never hears the truck hands over to the other radio (unless the adapter reads engine-off volts). The tow banner also stops claiming "All clear" over empty gauges.

- 2026-11-18: Retired the write path — the app is read-only again (`3B` send deleted from client and repository, writable-list UI gone, entry buried in Diagnostics → Advanced). Settings changes are quicker in a dedicated customize app; the explorer stays for reference only.

- 2026-11-18: Vehicle-matched writable list with full safeguards, starting with the safest single-bit setting (750/0x40 0x14 byte 0 bit 3 feedback lights): same-patch matching, observed-values-only, 0x11 lock/unlock held with its matrix reason, single-frame 3B with 7B/7F-3B-NRC parsing, engine-off reread + RPM/speed/volts checks, backup-first, cooldown, audit log, typed-LID + ack. 192 tests.

- 2026-11-18: Guarded write-path design doc from the 12-setting mapping (shared-byte and allowlist risks, missing proofs, phase order). No write code; reads only.

- 2026-11-18: Notes record the first full mapping pass (12 settings, 2019 TRD Off-Road cal 896): shared bytes in 750/0x40 0x14 and 0x11, whole-block rewrite risk, and the 0xAB/0x81 allowlist gap. No code change; reads only.

- 2026-11-18: Scan 3 of there-and-back re-reads only the scan-2 movers plus scan-2 dropouts instead of all 100+ blocks; unasked blocks ride scan 2 forward so they can neither confirm nor false-confirm, and the banked baseline is never shrunk by the narrowed re-read.

- 2026-11-18: Shared there-and-back report shows only the confirmed block with all three payloads, then one compressed line each for one-time movers and drift; baseline timestamp on the card no longer reads 1970 for a restored snapshot.

- 2026-11-18: Scan for change is now there-and-back (baseline, changed, put-back): only a block that returns to its baseline byte counts, one-time movers hide behind Details.

- 2026-11-18: Customize explorer names the answer itself — top-ranked mover in one card with Save / Not-this instead of per-block Record-or-Skip triage; rescans never block on unresolved movers.

- 2026-11-17: The trans gauges now carry a marker for the current temperature on the band. The old bar showed only the zones, so it read as a fill with no "you are here"; the tick labels were also evenly spaced and did not line up with the zone edges, which is what made the gauge hard to read.
- 2026-11-17: Dashboard visual pass — sentence-case labels, tow-status banner with plain-language guidance, segmented threshold bars on the trans gauges with converter delta over pan, single telemetry strip instead of mini-card grid, slimmer connection row with Log trip as the primary action.
