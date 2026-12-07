# Notes

## 2026-12-07 — Pickable gauges

Until 0.9.42 the layout was the app's: pan and converter were hard-wired as the
two big cards, the strip was a fixed four, and the head-unit screen always drew
`TOW_DASHBOARD`. Settings could only switch five extras on or off. The owner
asked to pick the gauges instead.

Design: `docs/superpowers/specs/2026-12-07-gauge-picker-design.md`. The short
version:

- `obd/GaugeCatalog.kt` is the single list. Each entry is a `PidDef` plus a
  phone label, a group and a first-run default; `GaugeSelection` stores the
  picked ids in display order under `gauge_order_v1` and migrates the old
  `mon_<id>` booleans once. Unknown ids are dropped on load rather than polled.
- `ObdRepository` publishes the order in `ObdUiState.gauges` and builds every
  sweep from it. That is deliberate: the car screen draws from repository
  state, so an order kept in the Activity would drift from what the truck is
  actually reading. Transmission detection now runs only when a transmission
  gauge is selected.
- The phone dashboard reads the same list: first two big, the rest in the strip
  (chunked four per row), and `HeroGauge` accepts nullable thresholds so RPM or
  oil pressure can be a big card without a temperature band.
- Adapter voltage is a catalog entry but not a PID: it is read with `ATRV` and
  published as a normal reading, with two guards. It is excluded from the
  "is the powertrain bus alive" checks (the watchdog must never treat the
  adapter's own ADC as proof the truck answered), and the bottom-right voltage
  label hides when the gauge is in the strip so it is not shown twice.
- New PIDs and decodes: Toyota `22 106A @ 700` oil pressure (16-bit kPa → psi,
  plausibility-gated to 0–150 psi like oil temperature is to -40…400 °F), and
  SAE `0104`, `0106`, `0108`, `010E`, `010F`, `0111`, `012F`, `013C`, `0146`,
  `015E`. Oil pressure comes from the same OBDb Tacoma signal set as the oil
  temperature DID and is off by default: it has not been seen on this truck.
- The car grid still holds four. A fifth selected gauge is polled and shown on
  the phone but not in the truck, and Settings says so instead of silently
  dropping it.

## 2026-12-07 — Engine oil temperature on the 2GR-FKS

The oil card never left NO DATA. Two facts explain it:

- The 2GR-FKS has no oil temperature sender. Toyota's own service data calls
  the parameter "Engine oil temperature (estimated …)", and TacomaWorld owners
  who pulled the engine spec confirm there is no sensor. The PCM models it.
- The PCM does not answer SAE mode 01 PID `5C`, which is the only request the
  app made. Two clean misses then removed the card entirely, so the gauge looked
  broken rather than unsupported.

Where the value actually lives — both 11-bit header `700` (PCM, reply `708`),
both reporting `A-40` °C in the first byte after the echo, so the existing
`oil` decode needed no change:

- OBDb `Toyota-Tacoma` (`signalsets/v3/default.json`): `22 1F5C` → "Engine oil
  temperature, variation 2", offset 0, add `-40`, year filter 2013-2023.
- ScanGauge's public X-Gauge "Engine Oil Temperature (°F) 2015+ 3.5L": TXD
  `07002210F6`, MTH `00090005FFD8`, i.e. °F = A*9/5 − 40 — the same byte and the
  same formula, from a second independent publisher.

So `TacomaPids.OIL_CANDIDATES` is `015C` → `221F5C@700` → `2210F6@700`, and the
poll loop advances one step after two definitive misses. A decode outside
-40…400 °F is logged and ignored: the wrong byte in a reply is not a cold
engine, and a tow gauge must never show a plausible-looking guess. Each probe
transition writes an `oil:` line to the adapter log, so a blank card on a
working dongle still names what was tried.

Nothing here is a vendor table or a write: both requests are published by the
sources above and only read the PCM.

## 2026-12-07 — Projection gauges built

What shipped: `car/projection/` — `TowGaugeActivity` (a legacy `CarActivity`)
drawing `TowGaugeView` from `GaugeLayout`, plus `TowProjectionService` with
`CATEGORY_PROJECTION`/`CATEGORY_PROJECTION_OEM`, in the same APK as the
template pane.

Things learned doing it:
- The vendored `aauto.aar` (2018) does not compile under aapt2 as published:
  its `res/values/ids.xml` is apktool output (`<item type="id" name="x">false</item>`),
  which AGP rejects in `mergeDebugResources`. Repacked with the 14 ids as
  self-closing `<item/>`, everything else untouched. Worth remembering before
  blaming anything else for that failure.
- The AAR also bundles the AA-internal `com.google.android.gms.car.*` classes
  and carries no transitive dependencies, which is exactly why it is a local
  file rather than the JitPack coordinate (that POM pulls pre-AndroidX
  `com.android.support:*:21.0.3`).
- `Paint.ascent()`/`descent()` are API 29; the draw code uses
  `paint.fontMetrics` so the screen still works on minSdk 26.
- Descriptor declared twice on purpose: `com.google.android.gms.car.application`
  (what AA reads for every type) and the repo's original
  `androidx.car.app.metadata`. Both point at `@xml/automotive_app_desc`.
- Live on plug-in (owner's choice): the activity starts
  `ObdForegroundService` and reconnects the remembered adapter, using
  `ble_chan_<mac>` to stay on BLE. It never stops the service afterwards — a
  foreground poll with an alarm is what Tow mode is, and killing it on
  unplug would be the wrong default. A refused foreground start is logged and
  leaves the screen on the "open the phone app" state.
- The `car_started_loop` flag went before release: the activity never stops the
  service, so nothing read it. The design doc's "only stop what we started"
  rule (§13) is now satisfied by the activity not stopping anything at all.
- Crash on the truck's head unit (0.9.36): AA drew its "unexpected error"
  card and the phone app died at the same time, because both are one process.
  `TowGaugeActivity` started the tow service on plug-in before any Bluetooth
  runtime permission existed; on API 34+ a `connectedDevice` service is refused
  without one and `startForeground` throws `SecurityException` **inside
  `onCreate`**, which is fatal to the process. Reproduced by revoking
  `BLUETOOTH_CONNECT` on the API 34 emulator and starting the service: the
  crash buffer names `ObdForegroundService.promote` → `onCreate`. Fix is two
  guards — the screen checks `bluetoothAllowed()` before starting anything, and
  `promote()` catches the refusal, stops itself and reports false so `onCreate`
  returns instead of throwing. Nothing about the install record was involved:
  AA had already admitted the app. The phone's **Tow mode** button got the same
  check on the way in: with no permission it now names what is missing and
  re-asks, instead of starting a service that either crashes or gives up.
- Two launcher entries on the truck (0.9.39): "Tacoma Tow Monitor" was the
  template `CarAppService` and "Tacoma Tow Temps" the projection service. Both
  were declared on purpose for DHU testing, but a real head unit offers both
  and only the projection one can render, so the template service is no longer
  registered and the descriptor declares `projection` alone. `TacomaCarAppService`
  and `TowStatusScreen` are now dead code; deleting them is a separate change.
- The updater only reports. `check()` reads the latest release and the card
  offers the release page; `download()`, `install()`, `parseSha256()` and
  `sha256Hex()` are gone with the three hash tests, `REQUEST_INSTALL_PACKAGES`
  is gone from the manifest, and `@xml/update_paths` no longer exposes
  `cache/updates`. The `FileProvider` stays because `CustomizeActivity` shares
  the mapping export through the same authority.
- The gauge activity runs in this app's own process, checked in
  `app/libs/aauto.aar` rather than assumed. `CarActivityService` builds a
  `CarActivityServiceProxy` through `DynamicApiFactory` and calls
  `proxy.onCreate(this, this)` with the live `Service` and callbacks; the proxy
  then instantiates the `HostedCarActivity` class it is handed and reads
  `CarActivityHost.getWindow()`/`setContentView()`. Live objects cannot cross a
  process boundary, so the views, `ObdHolder` and `ObdForegroundService` are all
  ours and share one ELM327 session. The base is a `ContextWrapper`, not an
  `Activity`, so the screen must stay on context APIs — no `Activity`-only
  calls such as results, `window`, or `runOnUiThread`.

Verified: `./gradlew assembleDebug` and `./gradlew testDebugUnitTest` pass
(0.9.36 / 89), including 10 `GaugeLayoutTest` cases and the updater's
version-comparison tests. **Not** verified: the DHU render and the truck — no
head unit was driven this session, so the screen has been compiled and
unit-tested, not seen. The in-process answer above comes from the AAR's own
bytecode; it was not confirmed on a live head unit either.

## 2026-12-07 — Why the car screen needs a projection build

Why: the IOT `PaneTemplate` never appears in the truck. The gate is not the
category or the "Unknown sources" switch — it is the install record, and
templates are excluded from that switch entirely.

Decisions (design: `docs/superpowers/specs/2026-12-07-android-auto-projection-design.md`):
- AA validates a custom-UI app as type PROJECTION, found via services with
  `android.intent.action.MAIN` + `CATEGORY_PROJECTION_OEM`. "Unknown sources"
  admits MEDIA/NAV/SMS/NOTIFICATION/SERVICE/OEM/native only, so it can never
  help a TEMPLATE or PROJECTION app.
- What decides it is `initiatingPackageName == com.google.android.packageinstaller`
  with `installerPackageName == com.android.vending`. KingInstaller (free)
  writes exactly that; a plain sideload, a file-manager tap, or our own
  self-updater writes the wrong initiator and the app stays invisible.
- Chosen route: keep the template pane, add a legacy `CarActivityService`
  (2018 `aauto.aar` SDK) that draws the four tow gauges on a Canvas, one APK,
  installed through KingInstaller. No Play account ($25), no AAWireless, no
  root — the owner ruled out spending money on a pet project.
- The self-updater must stop installing APKs and point at the release page
  instead, otherwise every update erases the install record.
- Consequence recorded for the README: its "sideloading never unlocks AA"
  claim is wrong as written, and DHU remains the free way to test rendering
  before touching the truck.

## 2026-11-17 — Dashboard visual pass

Why: the phone dashboard read as a generic Material card kit — every section
had the same border, every label shouted in all caps, and the two trans
gauges were identical fills with no sense of where WARN/CRIT sit on the
needle. Glanceability at a dash mount matters more than decoration.

Decisions:
- One memorable element: the tow-status banner ("All clear / Ease off /
  Stop — cool down") with a single color dot, instead of a status pill on
  every card.
- Trans gauges show their working band as three segments (ok / ease off /
  stop) over 100–crit+20 °F, with plain-language ticks ("Ease off 220")
  instead of WARN/CRIT codes. Converter shows its delta over pan
  ("+12° over pan"), the signal that matters on a climb.
- Secondary readings (coolant, rpm, oil, speed) collapsed into one divided
  telemetry strip — one card, not four.
- Sentence case everywhere except the brand line; tightened label tracking
  in Theme (1.4→0.4sp) so captions stop shouting.
- Log trip is now the filled primary button; Tow mode is outlined. Helper
  copy shortened to one line.
- Numbers moved from accent-colored to on-surface with a medium-weight
  display face, so a WARN/CRIT state is carried by the banner, pill, and
  band — not by the whole numeral changing color at a glance.

Follow-up (same day, v0.9.24): the band as shipped had no marker, so it read as
an unfilled progress bar — "196 °F" next to a mostly-green bar says nothing
about how close that is to a limit. Added a tick at the value's position and
replaced the evenly spaced 100 / Ease off / Stop ticks, which implied
positions the zone edges do not have (SpaceBetween, not the real fractions),
with one caption naming both thresholds. Verified with
`./gradlew assembleDebug` and `./gradlew testDebugUnitTest` (both pass,
offline).

## 2026-11-18 — Explorer answers instead of triaging

Why: five movers and five Record/Skip decisions put the work on the driver —
the app already ranks movers (single-bit first), so it should just say which
one is yours.

Decisions:
- Step 3 shows one answer card (top-ranked mover) with Save + "Not this"
  cycling to the next candidate; other movers listed as truck state.
- Removed resolved-keys, pending-change guards, Skip-all: rescans and
  handoffs never block. Baseline still rolls forward every scan.
- Saving writes records for the shown answer only, stamped with the Step 3
  label and the truck profile.

## 2026-11-18 — There-and-back confirm

Why: with the engine running the body ECUs never sit still, so one before/after
read always shows a dozen movers and the learned noise mask never catches up.

Decisions:
- Scan for change is three taps: baseline (A), changed (B, held not banked),
  reverted (C). `confirmToggle(A,B,C)` keeps only blocks where the same byte
  moved A->B and returned to the exact baseline byte B->C.
- Save is gated on a confirmed block; one-time movers and idle noise sit
  behind a Details expander, never in the headline answer.
- Mid-flight state (B) lives in memory only; banking still happens on C so
  the next setting chains. Handoff return resets the toggle.
- Sharing a confirmed result uses `describeToggle`, not the two-leg diff:
  the diff still warns "3 modules changed" and lists every mover, which is
  the noise the confirmed card removed. Confirmed first with baseline /
  changed / reverted payloads, then one line per group for the rest.
- First real truck run (2019 TRD, engine running): auto relock 120 -> 60 =
  0x14 @ 750/0x40 byte 1, 66 -> 65 (bits 0-1), returning to 9A 66 20. 22
  other blocks moved once; none returned.
- Scan 3 narrows to `narrowConfirmPlan` (movers + dropouts): only a block
  that moved A->B can confirm, so re-asking the ~90 quiet blocks buys nothing
  but minutes. Dropouts are re-asked rather than assumed, and `carryForward`
  pins unasked blocks to their scan-2 values so they cannot false-confirm.
  The narrowed re-read is never banked — the baseline stays the full sweep.

## 2026-11-18 — First full mapping pass (12 settings, 2019 TRD Off-Road cal 896)

Why: the owner mapped almost every radio-configurable setting in ~15 minutes
with the there-and-back flow (change one setting, confirm, revert). This is
what the data says about a future write path — no code changed, read-only
still holds.

Observed (13 entries, 1 exact duplicate 66->65 + one `::` typo = 12 unique):
- 750/0x40 LID 0x14 byte 1 holds TWO settings: relock timer (66->65 bits 0-1,
  66->64 bit 1, 66->60 bits 1-2) and two-press unlock (66->26 bit 6). A write
  to the timer must preserve bit 6 and vice versa — bit-level, not byte-level.
- 750/0x40 LID 0x11 byte 1 holds lock AND unlock as one enum (06->0A/02 lock,
  06->05/04 unlock, XORs 0xC/0x4/0x3/0x2 from the same base). Only 4 combos
  from base 06 are known; the full matrix (e.g. by-speed + by-driver-door)
  is unmapped. This LID is the most dangerous to write today.
- Same LID, two bytes: 0x14 byte 0 is feedback lights (9A->92 bit 3) while
  byte 1 is relock/two-press above. `3B` rewrites the whole block, so a
  byte write must carry the other byte's current value — stale-copy risk.
- Singles: 750/0x40 0x15 byte 3 headlamp timer 40->80 (bits 6-7), 7C4 0x81
  byte 0 auto-AC 00->40 (bit 6), 750/0x40 0xAB byte 0 doors-to-unlock 06->05.
- Policy gap by design: `WritePolicy.ALLOWED_LIDS` is 0x01..0x3F, so 0xAB
  (171) and 0x81 (129) are currently refused. Widening needs each block
  proven as stored settings (no idle drift) first — not a range bump.
- Missing for any write: full block payloads (to prove single-frame 3B,
  payload <= 5 bytes) and the 0x11 full matrix. Owner picked the design doc:
  `docs/superpowers/specs/write-path.md` now spells out the shared-byte
  risks (0x14 bit-level, 0x11 full-matrix hold), the 0xAB/0x81 allowlist
  refusals, and the phase order. Owner picked option A; v0.9.31 implements
  phase 1: vehicle-matched writable list, observed-values-only, 0x11 held
  with its matrix reason shown in-app, single-frame 3B (7B vs 7F 3B NRC),
  engine-off reread with live RPM/speed/volts checks, backup-first,
  cooldown, audit log, typed-LID + ack — starting with the safest
  single-bit setting (750/0x40 0x14 byte 0 bit 3).

## 2026-11-18 — Write path retired, explorer buried

Why: a free off-the-shelf app (Car Scanner ELM OBD2) already does every
settings change, so maintaining our own `3B` sender buys risk for no benefit —
and the tow monitor is the part nothing else does set-and-forget.

Decisions:
- Deleted, not disabled: `Elm327Client.writeGatewayLid` +
  `ObdRepository.writeKnownByte` + `WritableCatalog`/`WriteStores`/
  `WriteOutcome` + the WritableCard UI and its tests. No `3B` transmit
  remains anywhere in the tree. `WritePolicy` stays because the raw console
  in Diagnostics still routes typed commands through its refusal list.
- The explorer itself stays (reads only) but leaves the dashboard: entry is
  now Diagnostics → Advanced → "Open customize explorer (read-only)".
- `docs/superpowers/specs/write-path.md` is marked retired; the mapping
  table in it stays as the record of what was observed.

## No third card: AA ignores sideloaded template apps (2026-12-07)

Question: can the tow temps sit beside Maps, the way a music app does?
Answer: not with this app, and not with a templated one from a sideload.

Two routes were ruled out by measurement on the DHU, AA 18.2, 800x480 —
the Tacoma head unit's resolution.

1. **Media card.** AA shows one media card; newer builds let you swipe between
   *active* sessions but still show one. Music playing takes the card, so temps
   would be hidden behind a swipe. It is an either/or slot, not a second pane.
2. **Templated app** (`app/src/towTemplate/`, opt-in with `-PtowTemplate`). The
   third dashboard tile belongs to Car App Library apps, and AA 18.2 simply
   never registers ours:
   - `GH.AppIconFactory` enumerates the template apps it knows — Home Assistant,
     IFTTT, Teams, `idv.lzn.screenonauto` — and `TacomaCarAppService` is not among
     them anywhere in a full session log.
   - No `CarAppService` resolution for `com.tacomatow.monitor.debug` appears at
     all, with either no category or `androidx.car.app.category.IOT`.
   - The host does hand template apps an 800x400 virtual display on an 800x480
     screen, i.e. a pane, not a tile beside Maps.

That matches the SDK's own rule: Car App Library apps are installer-verified,
and sideloading (adb or KingInstaller) does not satisfy it. A Play listing would
be the only way in, which is out of scope for a pet project.

So the rig stays in `app/src/towTemplate/` as a measurement, **not** as a
shipping path, and it is merged only with `-PtowTemplate`. The template build
itself connects fine — the projection link and the gauge screen still work with
it installed, AA simply never lists the template app.

Separately, the DHU does not survive back-to-back sessions on this PC: after a
session ends, the next connect dies with `Out of sync with phone` / `-251` until
the USB cable is unplugged and replugged. That red herring cost a handful of
runs — it looks exactly like "the app broke AA" but is the phone's stale
accessory state. Also: run exactly one DHU instance; two fight over the cable
and produce the same errors.

Also seen while testing: `idv.lzn.screenonauto` (Screen on Auto) is installed on
the phone. That is the screen-mirroring route — the phone's own gauge, mirrored
onto the head unit. It still takes the whole display, so it does not solve
"beside Maps" either.

## The projection crash, solved (2026-12-07)

The crash buffer on the Pixel 8 had it the whole time:

```
FATAL EXCEPTION: main
Process: com.tacomatow.monitor.debug
java.lang.NoClassDefFoundError: Failed resolution of: Landroid/support/v4/app/FragmentManager;
    at com.google.android.gms.car.e.<clinit>
    at com.google.android.gms.car.internal.CarActivityHostImpl.T
    at com.google.android.gms.car.internal.CarActivityHostImpl.y
```

The 2018 `aauto.aar` was built against the old support library, not AndroidX.
Eight classes in it name `android.support.v4.*` (fragments, `NotificationCompat`,
`SimpleArrayMap`, `ContextCompat`, `LoaderManager`), and the host loads
`FragmentManager` at class-init, before our code runs — so the process died on a
head unit no matter what the activity did. Nothing to do with the service being
in another process or with install records; the earlier symptoms ("one entry
errors, the other kills the phone app") were this.

Fix, and why both halves are needed:
- `android.enableJetifier=true` rewrites the AAR's support-v4 references to
  `androidx.fragment`/`androidx.core`. AGP then logs
  `No mapping for: android/support/car/CarNotConnectedException` — harmless,
  that package has no AndroidX twin and is only referenced in error paths.
- `androidx.fragment:fragment:1.8.2` — Jetifier renames references, it does not
  supply classes, and nothing else in the graph pulls fragments in. Without it
  the NoClassDefFoundError simply changes name.

The `android/support/v4/app/INotificationSideChannel` and
`android/support/v4/media/*` strings still in the dex are AndroidX's own
compat classes kept under legacy names for binder/parcel compatibility. Not gaps.

Android Auto 18.2 note: it still ships `DynamicApiFactory`, `CarActivityHostImpl`
and `newCarActivityServiceProxy`, so the projection API is alive; it no longer
offers "Start head unit server" (`DeveloperHeadUnitNetworkService` is in the APK,
unexported), so the Desktop Head Unit has to use USB accessory mode instead of
the ADB tunnel.
