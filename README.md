# Tacoma Tow Monitor — 2019 Tacoma + ELM327 + Android Auto

Phone dashboard + trip logger for towing with your 2019 Tacoma V6 (A/T),
built around the same Toyota-enhanced PIDs Torque Pro users rely on —
since Toyota doesn't expose trans temp on the cluster and Torque doesn't
ship it by default.

**What you get**
- Big tow-first gauges on the phone: **trans pan, converter-out, coolant, oil**
  + RPM / speed, adapter voltage, WARN/CRIT coloring, demo mode.
- **You pick the gauges.** Settings → Gauges is an ordered list of every
  channel the truck can publish; it drives the phone layout, the head-unit
  tiles and what the adapter is actually asked for.
- ELM327 over **Bluetooth Classic SPP** (OBDII / ELM327 / VGate-SPP clones)
  **and Bluetooth LE** (the plug-ins Torque shows as `odbble` — VGate iCar,
  Veepeak BLE and clones — which have no classic socket at all).
  Auto init (`ATZ E0 L0 S0 H1 SP0`), per-PID header switching.
- **Tow-trip CSV logging** to app files (`tow-logs/`), one file per trip.
- **Android Auto gauge screen** with the same 4 temps drawn as tiles with
  threshold bands, plus a template pane for developer head units —
  installation is unusual and documented below.
- **Self-healing bus watchdog.** A dongle that holds the link open but stops
  answering the truck — the cheap-clone wedge, where `AT I` still replies and
  every vehicle request returns `NO DATA` — is reset in place: a warm start
  (`AT WS`), then a cold one (`AT Z`) if that fails, so you never walk back to
  the OBD port to unplug it. Both are announced in the adapter log. It stands
  down while the dongle is handed off, and it does not fire when the adapter's
  own voltage reading says the engine is off and the ECUs are asleep.

## The PIDs (why Torque "doesn't share it")

| Gauge | Mode+PID | Header | Equation | Notes |
|---|---|---|---|---|
| Trans pan | `221627` | `701` | `(A*459/255)+(B*1.6/255)-40` (°F) | Owner-verified on 2016+ Tacoma V6 A/T |
| Converter-out | `221628` | `701` | same as above (°F) | Runs hotter than pan under load |
| Coolant | `0105` | default | `A-40` (°C) → °F | Standard SAE |
| Engine oil | `015C` → `221F5C` → `2210F6` | default → `700` | `A-40` (°C) → °F | The 2GR-FKS has no oil sender and ignores `015C`; the app falls back to Toyota's modelled oil temperature at header `700`, and only says NO DATA if neither DID answers |
| RPM / speed | `010C` / `010D` | default | `(A*256+B)/4`, `A` km/h → mph | Standard SAE |

These trans PIDs are community-verified (TacomaWorld Torque thread), not a
Toyota publication. Celsius variant: `((A*459/255)+(B*1.6/255)-72)*5/9`.
Leave Torque diagnostic start/stop blank; scale ×1. This app has them
preloaded — no manual PID entry.

**Observed on this truck (2026-11-16).** 2019 TRD Off-Road, 3.5L V6 A/T, with a
working BLE adapter: pan **103 °F**, converter-out **115 °F** against coolant
160 °F at 25 mph / 1682 rpm. Both gauges populate from `221627` / `221628` at
header `701`.

That closes the question this project spent days on: the same build returned
nothing but `NO DATA` / `CAN ERROR` from an ODBBLE clone reporting
`ELM327 V2.1`, while basic mode 01 data streamed normally from it. The DID was
never wrong and the truck always published it — the clone's CAN layer could not
carry a manufacturer request and lock up quietly rather than answering with a
refusal (`7F`).

**Two checks that turn "plausible" into "verified".**

- *Cold soak.* Park overnight, ignition on before starting, read the pan before
the engine runs. It should sit within a couple of degrees of ambient air
temperature. That validates scale and offset far better than any warm reading.
- *Load.* A long climb should push converter-out clearly above pan, then let
them converge at steady cruise. If they behave the other way round, the two
DIDs are mapped to the wrong gauges.

## Choosing gauges

Settings → **Gauges** is the whole layout, not just a switch list. The order you
put them in is the order you see them: the **first two are the big cards** on
the phone, the rest sit in the strip four to a row, and the **car screen draws
the first four** in its 2×2 grid. Only selected gauges are polled, so a slow
clone is never asked for a number nobody looks at; the last one cannot be
switched off. Existing installs keep their old switches — the `mon_*` choices
are migrated into the new order once.

Beyond the tow set, the catalog offers Toyota `22106A@700` **oil pressure**
(kPa → psi, off until you pick it, held to a plausible range) and standard SAE
`0104` engine load, `010E` timing, `010F` intake air, `0111` throttle, `012F`
fuel level, `013C` catalyst temp, `0146` ambient air, `015E` fuel rate,
`0106`/`0108` fuel trims, plus adapter voltage (`ATRV`). The list lives in
`obd/GaugeCatalog.kt`: one entry and one decode adds another.

**Tow thresholds (defaults, editable in `TacomaPids.kt`)**
pan WARN 220 / CRIT 240 °F · converter WARN 230 / CRIT 250 °F ·
coolant WARN 223 / CRIT 235 °F · oil WARN 250 / CRIT 270 °F. Rule of thumb:
pan past 220 back off, past 240 stop and cool with the engine running.

## Build & run (you have everything on this machine)

Your SDK is at `C:/dev` (`local.properties` already points there) and
Android Studio is at `C:/dev/android-studio`.

1. Open this folder in **Android Studio** → let it sync
   (Gradle 9.3.1, AGP 8.13.1, Kotlin 2.2.21, compile/target 35, min 26),
   or build from the command line with `./gradlew assembleDebug`
   (APK lands in `app/build/outputs/apk/debug/`).
   Fresh clones need a `local.properties` with `sdk.dir` pointing at your
   SDK (e.g. `sdk.dir=C\:/dev`); Android Studio normally writes this for you.
2. Classic dongles: pair in **system Bluetooth** first (PIN `0000` or `1234`,
   names like `OBDII` / `ELM327` / `VGate`), ignition **ON** (engine running best).
   BLE dongles (`odbble` and friends): **no pairing** — open the app, tap
   Connect, hit **Scan for BLE adapters**, tap yours when it appears.
3. `Run ▶` the `app` config on your phone. Tap **Connect ELM327**,
   pick the paired dongle. First sweep takes ~5 s (header flips to `701`).
4. No adapter handy? Tap **Demo** — simulated tow climb to learn the UI.
5. **Tow mode** keeps temps and alarms on with the screen off (foreground service);
   **Log tow trip** writes `files/tow-logs/tacoma-tow-<stamp>.csv`.

If the app was NOT built on this machine yet there is no APK checked in —
open in Studio and Run; that produces the APK.

## Android Auto — what actually appears in the truck (please read)

One car entry point ships now: **the gauge screen** (`car/projection/`) draws
the four tow temps itself, on a Canvas, as a *projection* app. That is the only
kind that can appear in the truck.

The host-rendered template pane (`car/TowStatusScreen.kt`) used to be declared
alongside it. Because both were registered, Android Auto listed the app twice —
"Tacoma Tow Monitor" (template) and "Tacoma Tow Temps" (projection) — and a
template cannot render on a real head unit, so only the projection service is
declared now. The template classes stay in the tree, unregistered.

### Why it can't sit beside Maps

A projection app owns the whole display; Android Auto gives it no pane. The two
surfaces that share the screen are the **media card** — one visible session at a

time, taken by whatever is playing — and the **third dashboard tile**, which
belongs to Car App Library apps. AA registers those only when the install record
says the Play Store, so a sideloaded template build never appears at all:
measured on AA 18.2 at 800×480, the host's template-app enumeration lists Home
Assistant, IFTTT, Teams and Screen on Auto but never this app. Details in
`docs/NOTES.md`. The template code can still be built for that experiment with
`./gradlew assembleDebug -PtowTemplate`. That build still projects fine, it just
adds an entry AA ignores, so there is nothing to gain by installing it.

### Why the "Unknown sources" switch does nothing

Android Auto classifies every car component by type, and that developer
switch only admits MEDIA, NAVIGATION (legacy), NOTIFICATION, SMS, SERVICE,
OEM and native apps. It excludes **TEMPLATE** and **PROJECTION**. The pane
is TEMPLATE and the gauge screen is PROJECTION, so the switch changes
nothing for either, however it is set.

What Android Auto checks for a projection app is the **install record**:

| Field | Must read |
|---|---|
| `initiatingPackageName` | `com.google.android.packageinstaller` |
| `installerPackageName` | `com.android.vending` |

`adb install`, a file manager tap, or this app installing its own update
leaves the initiator as the shell (or Package Installer/Package Installer)
and the app never appears. `pm set-installer` cannot repair it on Android
13+.

### Installing it, once

1. Install **KingInstaller** (free):
   <https://github.com/fcaronte/KingInstaller>.
2. Install the APK **through KingInstaller**, classic method first, no
   switches. If the app is already on the phone from the DHU loop (`adb
   install`), **uninstall it first**: an update does not rewrite
   `installerPackageName`, so the record stays `com.android.shell` and Android
   Auto keeps hiding the app. Uninstalling also clears the saved adapter and
   thresholds. If the record still comes out wrong, install **Shizuku** (free)
   and use KingInstaller's Shizuku method. On OnePlus/OPPO/Realme also enable
   *Disable permission monitoring* in developer options, or the privileged
   install silently falls back to the wrong record.
3. Check both fields — KingInstaller's **Check and Reinstall App** shows them
   on the phone as *Initiating Installer* and *Installing Installer* — or from
   a PC: `adb shell dumpsys package com.tacomatow.monitor.debug | grep -E
   "installerPackageName|initiatingPackageName"`.
4. Force-stop Android Auto so it rebuilds its app list (`adb shell am
   force-stop com.google.android.projection.gearhead`), then Android Auto →
   **Customize launcher**: *Tacoma Tow Temps* is listed. That is the proof,
   and it needs no car.
5. Plug into the truck and open it. It starts the OBD loop itself, so the
   phone can stay in your pocket. **The first time, open the phone app once and
   tap Allow** on the Bluetooth prompt — the head unit cannot ask for you, and
   without it the screen can only say "not connected".

### The update rule

**Every update goes through KingInstaller.** Any other install path rewrites
the record and the gauge screen disappears from the car. That is why the
in-app updater only points at the release page: it downloads nothing and
installs nothing, and you fetch that APK and install it with KingInstaller. If the app vanishes anyway (a phone-side reinstall, a cleaner
app, a factory reset), re-check step 3 and reinstall the same way.

Mount the phone when you want the full dashboard; the car screen is the
glanceable version of the same four numbers.

### Testing it indoors (Desktop Head Unit, no truck)

The Desktop Head Unit counts as a developer head unit, so it skips the install
record entirely — the car screen can be exercised at the desk. `adb install` is
fine for this loop; only the truck wants KingInstaller.

Once on the phone: **Settings → Connected devices → Android Auto → tap Version
10 times → ⋮ → Developer settings → enable “Add new cars to Android Auto”**. The
phone must be **unlocked**.

Android Auto 18.x **removed the “Start head unit server” item** (its
`DeveloperHeadUnitNetworkService` is still in the APK but not exported), so the
ADB tunnel has nothing to connect to. Use USB accessory mode instead, which
needs no server:

```bash
tools/dhu.sh --usb      # build + adb install + USB DHU + frame grab
```

USB mode hands the cable to the DHU, so adb drops off USB for the duration;
install over wireless adb if you need it at the same time. It also needs a
WinUSB driver bound to the phone's accessory interface (Zadig); without one the
DHU logs `Couldn't find/access compatible USB device` and gives up.

The frame lands in `build/dhu/dhu.png`, and the script prints the DHU log plus
the phone's last crash. Open *Tacoma Tow Temps* in the DHU window. Demo mode in
the phone app is the quickest way to see the gauges move; letting Demo stop is
how the `stale` path shows up.
If you want a pixel mirror of the phone instead, that's a separate
screen-mirroring-app path (Fermata / Screen2Auto style), outside Play
policy and outside this codebase.

## Troubleshooting

- **Clone won't connect:** kill Torque (it holds the connection), ignition ON.
  Classic: unpair/re-pair in system Bluetooth. BLE (`odbble`): don't pair — scan
  from inside the app; if the scan finds nothing, the dongle may still be
  connected to Torque or your radio, so force-close those first.
- **The phone asks to pair with the dongle:** it should not. A BLE pick never
  opens an SPP socket, and the classic transport skips an unpaired device, so
  pairing only ever happens in Android's Bluetooth settings (PIN `0000`/`1234`).
  That prompt came from the app trying classic on a BLE dongle.
- **Connected but every gauge says No data:** the adapter answers AT, the truck
  does not. On a dual-mode dongle one radio can carry ELM text and no CAN
  traffic; the app now tries the other radio before settling, and accepts a
  silent link only when the adapter reads engine-off volts (< 12.9 V). If it
  still sits blank with the engine running, share the adapter log.
- **Trans shows NO DATA but coolant works:** header/ECU mismatch. Confirm the
  dongle answers `AT SH 701` + `221627` in a terminal app; some 4-cyl / manual
  trucks never supported these PIDs.
- **Oil always NO DATA:** the 2GR-FKS has no oil temperature sender and
  ignores the standard `015C`, so the app walks Toyota's Mode 22 requests
  (`221F5C@700`, then `2210F6@700`) and only says NO DATA when none answer. If
  it stays blank on a working adapter, share the adapter log — the `oil:` lines
  name each candidate it tried, and a reply that decodes to an impossible
  temperature is logged and ignored rather than drawn.
- **AA says "Tacoma Tow Monitor has encountered an unexpected error":** fixed
  in 0.9.37, where the tow service crashed the process when Bluetooth had never
  been granted. Reinstall through KingInstaller, then open the phone app once
  and allow Bluetooth before using the head unit.
- **AA icon missing in the car:** `unknown sources` never helps here. Check the
  install record (`dumpsys package … | grep installer`) reads Play Store /
  Package Installer, then reinstall with KingInstaller. Verify in the DHU first.
- **Installed with KingInstaller and still no entry in Android Auto:** the usual
  cause is installing *over* the `adb` build the DHU loop leaves behind. An
  update keeps the old `installerPackageName` (`com.android.shell`), so only the
  initiator ends up right and Android Auto still denies the package. Uninstall,
  install once more with KingInstaller, force-stop Android Auto, then look in
  **Customize launcher**. `adb logcat | grep CAR.VALIDATOR` prints the actual
  reason (`Package DENIED; …`). `tools/aa-doctor.sh` prints both record fields,
  the Android Auto version and the validator lines in one read-only pass.
- **Poll slow:** normal — ~120 ms between PIDs + 600 ms sweep pause to keep
  the ELM bus stable with header flips.

## Files

```
app/.../obd/TacomaPids.kt      PID table + thresholds
app/.../obd/Elm327Client.kt    SPP socket, ATZ init, header flips, parsers
app/.../obd/ObdRepository.kt   poll loop, WARN/CRIT, CSV logging, demo mode
app/.../MainActivity.kt        phone dashboard (Compose) + BT picker
app/.../car/                   AA service + 5 s Pane screen
app/.../car/projection/        head-unit gauge screen (Canvas) + activity
```

Tow safe. Watch the pan on long grades — that A/T will thank you.

## Self-updates

On launch the app asks GitHub for the latest release of this repository and, if
the tag is newer than the installed `versionName`, shows an **UPDATE AVAILABLE**
card with one button: **Release page**. That is the whole updater. Nothing is
downloaded into app storage and nothing is installed from inside the app,
because an install from here writes the wrong install record and the gauge
screen disappears from the head unit — you fetch the APK from the release and
install it with KingInstaller. A release with no `.apk` asset is reported as a
failed check instead of sending you to a page with nothing to install.

This reads the public GitHub API, so **the repository has to be public** for the
check to work. On a private repository the API answers `404` and the app says so
in a single muted line instead of failing silently. There is no embedded token,
by design: a token shipped in an APK is not a secret.

## Where the data comes from (and what this is not)

This project is independent. It is not affiliated with, endorsed by, sponsored
by, or derived from Toyota or any commercial diagnostic product, and it ships no
third-party table, database or extracted asset.

**What it does.** It talks to the owner's own vehicle over the standard
diagnostic connector using published standards: SAE J1979 for modes 01 and 09,
and the ISO 15765 / ISO 14229 service families for the Toyota local-identifier
reads (`21 <LID>`) used by the customize explorer. No protection measure is
circumvented and no system the owner does not own is accessed. The current
build is read-only: it sends no write to the truck (`WritePolicy` still
refuses dangerous commands typed into the raw console; the retired write
experiment is recorded in docs/superpowers/specs/write-path.md).

**Where mappings come from.** A block is read, the owner changes one setting
using whatever they already have (the factory radio's own customization menu, a
dealer tool, or a phone app they paid for), the block is read again, and the two
are diffed. The artefact is the owner's measurement of their own property: a
plain-text note of what was changed, an ECU address, a byte index, and the values either side. Every entry is
stamped with model year, trim and calibration so another owner can judge whether
it applies to their truck.

**What is deliberately absent.** No vendor software was decompiled, no vendor
database was extracted, and no proprietary table is reproduced here — not in the
source, not in the build, not in the release notes. There is no built-in list
of settings anywhere in the app: the name of a change is whatever the owner
types, in their own wording.

**For contributors.** Only first-hand observations of a vehicle you have access
to, with the year, trim and calibration recorded. Do not paste a vendor's table,
screenshots of a vendor's UI, or anything extracted from vendor software; those
pull requests are declined, not cleaned up. There is no built-in list of
settings to pick from: the name of a change is whatever the owner types, so a
checklist can never pass off a guess as a fact.

Product and company names remain the property of their owners and are used, when
at all, only to describe compatibility.

## Releases — do this for every user-visible change

The in-app updater only ever sees GitHub releases, so a version that is built but
not released simply never reaches the phone. That makes releasing part of
finishing the work, not an optional extra. Every user-visible change ships:

1. Bump `versionCode` (always +1) and `versionName` in `app/build.gradle.kts`.
   The `versionCode` must increase every time or Android refuses the install.
2. Build: `./gradlew assembleDebug`. Never release a build that did not compile.
3. Copy the APK out as `TacomaTowMonitor-vX.Y.Z-debug.apk`.
4. `git add` the sources and `app/build.gradle.kts` — **not** the APK. The APK is
   a release asset, never a file in the tree.
5. Commit with a message that says why it changed, then `git push origin main`.
6. `gh release create vX.Y.Z --title "vX.Y.Z — <one line>" --target main` with
   notes and the APK attached; include the APK's SHA-256 in the notes so the
   download can be checked by hand (`sha256sum`), since the app no longer does it.
7. Verify the exact endpoint the app calls:
   `curl -s https://api.github.com/repos/iairj84/TacomaTowMonitor/releases/latest`
   must return the new tag **and** an `.apk` asset. A release without an asset is
   an update the user cannot install.

## Sharing the adapter log

The adapter log card has **Copy** and **Share** buttons. Both produce the same
text: app version and build, phone model and Android version, adapter name and
connection state, protocol, adapter voltage, then the log lines verbatim. A bare
`NO DATA` line is useless without that header, so the context travels with it.

## Contributing

**A bug report is only as good as its log.** Tap **Share** on the adapter log card
and paste the result. Raw replies (`NO DATA`, `7F 22 31`, `SEARCHING...`) are
the difference between a diagnosis and a guess — see "The PIDs" above for why.

**For a protocol bug, send a transcript instead.** Diagnostics → **Record
transcript** captures every command with the window it was sent with and the
exact reply, then shares it as text. Paste it into an issue and it becomes a
test: `app/src/test/resources/transcripts/` holds these files, and
`ReplayTransport` feeds one back through the real client, strictly, in order.
A bug that arrived as 'show me the reply' then stays fixed — every shape this
project got wrong (a 9-byte block read as 4, a packed `7F` taken as ours, `78`
ending a read) is exactly what such a file preserves.

One trimming step first. A live recording is the whole session — it starts
wherever Record was tapped, and it keeps every polling cycle after the reads
that matter. Because replay is one ordered stream, cut it down to the window
the test will drive: from the empty-line sync and `ATI` if the test calls
`connect()`, or from the first `AT SH`/`ATCEA` of the target under test. A file
that begins mid-poll will fail on its first entry rather than mislead anyone.

**Welcome:**

- **PID definitions for other years and engines.** Include the model year, cab
  and engine, the request, the raw reply, and the temperature it should have
  shown on a known-cold or known-hot transmission. A PID that "works" without a
  reference reading is not verified.
- **Adapter quirks.** If a dongle needed a different init order, a different
  write characteristic, or a protocol it refused, that is genuinely useful —
  this project exists because the descriptor tables and the marketing copy lie.
- **Parser fixes** where a documented formula and a real reply disagree. Include
the transcript that shows the shape; a reply reconstructed from memory is how
the same bug gets fixed twice.

**What the Customize explorer does now.** Three steps, top to bottom. Step 1
scans the C-BEST blocks (full scan once, re-scan after that). Step 2 learns
noise once: three scans with nothing changing, so bits that move on their own
are ignored from then on. Step 3 maps a setting: type what you are changing,
tap Scan for change to save the baseline (1/3), change that ONE setting on the factory radio (engine RUNNING, parked), Scan again (2/3), put it BACK, Scan a third time (3/3) — only the block that follows you there and back counts. That scan becomes the baseline for the next one, so you chain change, scan, repeat. The app names the confirmed mover in an answer card — tap Save, or Not this to try the next confirmed block. One-time movers stay hidden behind Details. Changes are saved as records
stamped with the truck in Settings (year/trim/calibration — set it there, not
on this screen) and exported as JSON. The name comes from your truck and your
note — the app learns the bytes from the diff, never from a list.

**Customize explorer: read-only, buried.** `CustomizeActivity` reads C-BEST blocks and nothing else — the v0.9.31 write experiment (one guarded send) was retired in v0.9.32: the send path is deleted, and settings changes are quicker in a dedicated customize app. The explorer stays for reference only, reached from Diagnostics → Advanced, not from the dashboard.

**Ground rules:**

- Say what you tested on. "Compiles" and "worked on my 2019 TRD Off-Road with a
  Kiwi 3" are different claims; only claim the second when it happened.
- No new dependency for something the platform already does — this app is
  `HttpURLConnection` and `org.json` on purpose, so a sideloaded build has no
  supply chain to trust.
- Keep feature PRs small and single-purpose. Refactors bundled into features
  will be asked to split.

**Build:** `./gradlew assembleDebug`. Debug builds carry a `.debug` application
id suffix, so they install alongside a release build without clobbering it.

## License

MIT — see [LICENSE](LICENSE). Do what you like with it, keep the notice.

Bundled libraries are AndroidX/Compose and the Car App Library, all Apache-2.0.
The car gauge screen additionally links `app/libs/aauto.aar`, a 2018 copy of the
unofficial Android Auto projection SDK, kept as a local file with one resource
file patched so modern AGP can compile it; it is not a remote dependency and
nothing in it talks to the network.

This project is not affiliated with Toyota, Elm Electronics or any adapter
vendor. The current build only reads standard and manufacturer diagnostic data — it sends no write
to the truck. Use at your own risk: no warranty, and no promise that a
PID decodes correctly on your truck.
