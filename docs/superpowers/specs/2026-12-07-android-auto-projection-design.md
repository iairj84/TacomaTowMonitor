# Android Auto gauges — projection route

Date: 2026-12-07
Status: **approved** 2026-12-07 (owner approved the route, the vendored `aauto.aar`, and chose A — live on plug-in)
Owner: iairj84

## 1. What this is, and why

The truck's tow temperatures should be readable on the 2019 Tacoma's Android
Auto head unit, not just on a phone jammed into a vent mount. Today they are
not: `TacomaCarAppService` declares the Car App Library **IOT** category and
renders one `PaneTemplate`, which Android Auto refuses to launch on a real head
unit unless the app came from the Play Store.

Constraints from the owner, in their words: no money — the project is a pet
project and the OBD dongle was already $35 — and licensing of borrowed
technique is not a concern for a free GitHub app. So the route must be
**zero-cost and sideloadable**, and it must not depend on a Play developer
account, a paid dongle, or root.

## 2. Goals

- Real gauges — dials or bands with big numerals — drawn by this app on the
  head unit, not text rows.
- Same four readings that matter while towing: trans pan, converter-out,
  coolant, oil, plus the WARN/CRIT state carried by colour *and* words.
- Zero recurring or one-time cost. Free tooling only.
- Works on the owner's phone + truck, sideloaded, no root.
- Honest on screen when the data is stale or missing. A gauge that lies is
  worse than no gauge.
- The existing phone dashboard and template pane keep working unchanged.

## 3. Non-goals

- No Play Store listing, no internal test track, no developer account.
- No screen mirroring of the phone (that is a different app class and a
  different risk profile).
- No write path to the truck. This stays read-only, as `AGENTS.md` requires.
- No CarPlay, no Automotive OS (AAOS) build.
- Not a general gauge editor: the four tow readings and their thresholds are
  the product.

## 4. Anti-goals — what would make this a failure even if it runs

- It becomes a distraction: animation, needle sweep, or a busy layout that
  pulls eyes off the road. Redraws must be calmer than the phone, not busier.
- It shows a number confidently when the adapter died. Stale data must be
  visually obvious (see §7.4).
- It works once and silently disappears after an app update, with the driver
  discovering it at the bottom of a grade.
- It makes the existing template pane stop working.

## 5. Constraints and facts this design rests on

Established from decompiled Android Auto 17.7 / 18.0 (2026), the aa-torque
project's measurements, and KingInstaller's source:

- Android Auto classifies each car component by type: OEM, NOTIFICATION,
  MEDIA, NAVIGATION, SERVICE, **PROJECTION**, SMS, **TEMPLATE**, MESSAGING,
  NATIVE_APP.
- The head unit's custom-UI list is built from services with
  `android.intent.action.MAIN` + category
  `com.google.android.gms.car.category.CATEGORY_PROJECTION_OEM`, each validated
  as type **PROJECTION**.
- The developer "Unknown sources" switch admits only MEDIA, NAVIGATION,
  NOTIFICATION, SMS, SERVICE, OEM and native apps. **It excludes PROJECTION and
  TEMPLATE.** This is why the current IOT pane is invisible in the truck and why
  the README's "internal test track" advice is the only thing that ever worked.
- For a PROJECTION app the decisive check is the **install record**, read as
  `getInstallSourceInfo(pkg).getInitiatingPackageName()`. If that is
  `com.google.android.packageinstaller`, AA trusts
  `getInstallingPackageName()`, and `com.android.vending` passes.
- A plain `adb install`, a file-manager tap, or the app installing its own
  update leaves the initiator as `com.android.shell` (or Package
  Installer/Package Installer) and the app stays invisible. `pm set-installer`
  cannot repair it on Android 13+.
- **KingInstaller** (free, open source) opens the system installer naming the
  Play Store as installer, which produces exactly Package Installer as
  initiator and Play Store as installer. Its "classic" method works on some
  devices; its Shizuku method (Shizuku is free) works on more, no root. Reported
  working on Samsung/Android 16/AA 18.0 and OnePlus/Android 16/AA 17.9.
- A **developer head unit** (Google Desktop Head Unit, AAWireless developer
  mode) skips all installer checks. DHU is free and already used by this
  project for testing.
- The custom-draw API is the **2018-era unofficial SDK** (`aauto.aar`,
  martoreto/cupral `aauto-sdk`): a `CarActivityService` returning a
  `CarActivity` (an Activity subclass), which sets a normal Android view
  hierarchy that the head unit renders. aa-torque is built this way and draws
  its own gauges with it.
- The capability descriptor is read through meta-data
  **`com.google.android.gms.car.application`** — Google's contract for every
  app type, template apps included, and what aa-torque declares. This repo
  declares `androidx.car.app.metadata` instead (§7.1). Which one this phone's
  host actually reads is unverified, and a miss denies the app with
  `Uses for PROJECTION not defined` and no visible error.
- Play would not accept this: the policy text requires the modern
  `androidx.car.app` library and a permitted category, and there is no gauge
  template. That is irrelevant here — there is no Play listing and no
  dollar cost in staying off it.

## 6. Approaches considered

**A. Play internal app sharing / internal test track of a `GridTemplate`.**
The policy-clean route: upgrade the pane to `GridTemplate` tiles with
colour-per-status, upload to internal sharing, install from Play. *Rejected:
Google's developer account is a one-time $25, which the owner has ruled out.*
It also still gives host-drawn text/colour tiles, not gauges.

**B. Legacy PROJECTION variant + KingInstaller install record. ← chosen**
Add a `CarActivityService` (type PROJECTION) that draws the four tow gauges
with a `Canvas`, keep the template service, install through KingInstaller
(free) so AA records Play as the installer. *Chosen:* the only route that
gives real gauges at $0, proven in the field by aa-torque and Fermata, no root,
and the drawing code is our own.

**C. AAWireless dongle in developer mode.**
Makes the head unit claim DHU identity, skipping every installer check, and is
the most robust answer. *Rejected: hardware costs money, the original AAWireless
is discontinued, and dev-mode support on the TWO/TWO+ is unverified.*

**D. Mirroring / app-patching (AAAnything, Fermata Mirror, Screen2Auto).**
Free and quick, but it projects the phone's screen or a patched copy of an app.
*Rejected:* a towing-critical readout on a mirrored, scaled phone UI is the
worst of both — small, dim, and dependent on another app's lifecycle. Kept only
as the emergency fallback if B turns out to be blocked on the owner's phone.

**E. Notification or media card.**
Free and admitted by "Unknown sources", but AA shows notifications briefly and
media cards are a fixed layout. *Rejected:* it is a notification, not a
dashboard.

## 7. The design

### 7.1 One APK, two car app types

Both services ship in the single existing APK — no product flavour, no second
application id:

- `TacomaCarAppService` (existing, TEMPLATE/IOT) — untouched.
- `TowProjectionService` (new, PROJECTION) — the gauge screen.

`res/xml/automotive_app_desc.xml` gains `<uses name="projection"/>` alongside
`<uses name="template"/>`. Capability is checked per type, so declaring both
hides neither.

The manifest also gains the standard descriptor entry. Today it names the
descriptor `androidx.car.app.metadata`; Google's documented contract for every
app type, template apps included, is `com.google.android.gms.car.application`.
Both entries can coexist and both will, pointing at the same resource, so
neither host-side lookup can miss. This may also be why the pane has never been
seen on a head unit or in the DHU — unverified either way, and cheap to fix
now.

Rationale for one APK: the OBD loop, `ObdHolder`, and the ELM327 connection
already live in this process; a second package would need its own connection to
the same dongle and one radio cannot hold both. One APK also means one install
record to maintain.

This also means the existing template pane becomes visible in the truck for the
first time once the install record is right — a useful side effect, not a
requirement.

### 7.2 The projection service and activity

```
com.tacomatow.monitor.car.projection/
  TowProjectionService.kt   CarActivityService → TowGaugeActivity
  TowGaugeActivity.kt       CarActivity; hosts the gauge view; survives
                            start/stop; reads ObdHolder.repository.state
  TowGaugeView.kt           View + Canvas draw; no allocation in onDraw
  GaugeLayout.kt            pure layout/format maths (unit-tested, no Android)
```

Manifest service:

```xml
<service android:name=".car.projection.TowProjectionService"
         android:exported="true" android:label="@string/car_service_name">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="com.google.android.gms.car.category.CATEGORY_PROJECTION" />
        <category android:name="com.google.android.gms.car.category.CATEGORY_PROJECTION_OEM" />
    </intent-filter>
</service>
```

`CarActivity` is an Activity, so the screen is plain Android drawing: no
templates, no host-imposed row layout, no 5 s throttle. Refresh is driven by the
repository's `StateFlow` and capped at **2 Hz** with a value-change check — fast
enough to watch a climb, slow enough not to flicker.

### 7.3 The car screen

Four tiles in a 2×2 grid plus a one-line status banner, inherited from the phone
dashboard's approved visual language (segmented threshold bands, plain-language
ticks, sentence case). Text sketch:

```
┌──────────────────────────────────────────────────────────┐
│  ● Ease off — converter running hot                      │
├───────────────────────────────┬──────────────────────────┤
│ TRANS PAN              218 °F │ CONVERTER OUT      236 °F│
│ ▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁  │ ▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁▁ │
│ 180        220 ease off  240  │ +18° over pan            │
├───────────────────────────────┼──────────────────────────┤
│ COOLANT                203 °F │ ENGINE OIL       no data │
│ OK                            │ 2GR-FKS often silent     │
└───────────────────────────────┴──────────────────────────┘
```

- Value first, label small, so a glance reads the number.
- Status is carried by the banner dot and the band fill — colour is never the
  only signal; the banner says it in words.
- Converter keeps the "+N° over pan" delta, which is the climb signal.
- Oil keeps its tile when the ECU reports nothing, with "no data" and the known
  reason, so the absence is a fact rather than a bug.
- Night/day: follow `CarUiEntry`'s mode if available, else a dark surface with
  high-contrast numerals. No animations, no needle sweeps.

### 7.4 Honest staleness

Every draw stamps the age of the newest reading. If the newest value is older
than **10 s**, numerals dim and a line appears: `stale 14s — adapter not
answering`. Past 60 s the tiles show `—`. This is a hard requirement, not
polish: a frozen 218 °F is the failure mode that actually hurts a transmission.

### 7.5 Dependency: the legacy SDK

`aauto.aar` is not on Maven Central. JitPack does serve
`com.github.martoreto:aauto-sdk:v4.7`, but its POM drags in
`com.android.support:support-v4:21.0.3`, `appcompat-v7:21.0.3`,
`recyclerview-v7:21.0.3` and `play-services-base:11.4.0` — pre-AndroidX
libraries that collide head-on with this project's AndroidX/Compose stack.
Fixing that with exclusions and Jetifier is more fragile than the thing the one
working reference project does.

**Decision: vendored AAR.** Commit `app/libs/aauto.aar` (built from
`cupral/aauto-sdk`, the fork aa-torque uses) and add one line to
`app/build.gradle.kts`:

```kotlin
implementation(files("libs/aauto.aar"))
```

A local AAR has no transitive dependencies, so nothing old enters the
classpath. Cost: a 2018-era Google binary lands in the tree, unaudited, and the
README's "no supply chain to trust" line needs one honest sentence about it.
This is the only dependency change the work needs, and `AGENTS.md` says to ask
before one.

### 7.6 Install and update path (the part that actually makes it appear)

Every command and instruction below names **`com.tacomatow.monitor.debug`**,
because that is the package the release flow actually ships
(`TacomaTowMonitor-vX.Y.Z-debug.apk`; the `release` build type has no signing
config, so a release APK cannot be installed at all today). Nothing in this
design changes that.

Install, once, on the phone:

1. Install **KingInstaller** from its GitHub releases (free).
2. Install the APK through KingInstaller, classic method first, no switches.
   If the record is wrong, install **Shizuku** (free), enable the Shizuku
   method, install again.
3. Confirm the record: `adb shell dumpsys package com.tacomatow.monitor.debug |
   grep -E "installerPackageName|initiatingPackageName"` must show
   `com.android.vending` and `com.google.android.packageinstaller`.
4. Android Auto → Customize launcher should now list the app. That is the
   proof, and it needs no car.

**Consequence for the self-updater.** Tapping an APK install writes Package
Installer/Package Installer, which AA rejects — so the in-app updater must stop
being an installer for this build. Change: when a newer release is found, the
card keeps the version and SHA-256 but its button becomes **Open release page**,
with one line: "install with KingInstaller, or the car screen disappears".
`UpdateChecker.install()` drops out of the call path; the download and hash
verification stay, since a hash-checked file is still what KingInstaller
installs from. The `FileProvider` and `REQUEST_INSTALL_PACKAGES` are left in the
manifest untouched for now — removing a permission or a file is a separate
change to ask for, not a side effect of this one. This behaviour change belongs
in the same PR as the gauge screen.

Every future update goes through KingInstaller. A phone reset, a phone-side
"reinstall", or an OEM cleaner app can also reset the record — the README gets
a one-paragraph "if it vanishes" section pointing at step 3.

### 7.7 Degraded states

| State | Screen |
|---|---|
| No adapter connected | "Open Tacoma Tow Monitor on the phone and connect the ELM327" + last known values greyed |
| Adapter connected, first sweep not done | "Warming up — first sweep takes a few seconds" |
| Values arriving, newest > 10 s old | dim numerals + `stale Ns` |
| Oil NO DATA | tile kept, `no data`, reason shown |
| AA host detached | activity stops, no background drawing |

## 8. What is left to the builder

- Exact `CarUiEntry` / action-bar handling (whether to show the SDK's drawer at
  all — likely no: one screen, no menu).
- Compose vs plain `View`/`Canvas` inside `CarActivity`. Plain `Canvas` is the
  low-risk default (aa-torque does it); Compose in a legacy Activity is
  unproven here and would need its own lifecycle. **Builder's call: Canvas.**
- Whether `GaugeLayout` should round to whole °F or keep one decimal (default:
  whole, matching the phone).
- Whether the projection activity starts and keeps `ObdForegroundService`
  alive so the gauges are live on plug-in without touching the phone. Open
  question for the owner (§13); the mechanics are small either way, because the
  service already exists for Tow mode.
- Night-mode detection: `CarUiEntry`'s ui mode if it works, else fixed dark.

## 9. Verification

1. `./gradlew assembleDebug` — compiles, APK produced.
2. `./gradlew testDebugUnitTest` — `GaugeLayout`/staleness tests green; existing
   transcript tests untouched.
3. **DHU** (free, developer head unit — skips installer checks): connect the
   phone, `adb forward tcp:5277 tcp:5277`, run the DHU, open the app in Demo
   mode, confirm the gauge screen renders and updates, and that pulling Demo
   mode triggers the stale path.
4. **Real truck**: KingInstaller install → Customize launcher shows the app →
   USB/wireless AA in the truck → open it with the engine running and confirm
   pan/converter/coolant match the phone dashboard within a few seconds.
5. Confirm the template pane still appears (one APK, two types) and that the
   phone dashboard is unaffected.
6. Report honestly which of these ran. A DHU pass is not a head-unit pass.

## 10. Risks, and how each one shows up

- **AA changes the gate server-side** (it is fetched, not in the APK). Symptom:
  the app disappears from the launcher without an app change. Mitigation: the
  DHU path and the template pane remain; this is a known, documented limitation.
- **The install record is fragile.** Any update outside KingInstaller erases it.
  Documented, and the updater is changed to not fight it.
- **OEM hostility.** Xiaomi/POCO/Redmi reportedly resist the Shizuku method;
  OnePlus/OPPO/Realme need "Disable permission monitoring" for it to work.
  Unknown for the owner's phone until tried — this is the one step that could
  block the whole route, and it is cheap to test first (§9 step 3 needs no
  truck).
- **The 2018 SDK breaks on a future Android.** Symptom: service binds, screen
  black. Mitigation: nothing but keeping the template pane; accepted.
- **Safety.** A gauge dashboard is driver-facing by nature. Kept static, one
  screen, no interaction while moving, no animation.

## 11. Documentation and release impact

- `README.md` "Android Auto — honest limits" is factually wrong today (it says
  sideloading never unlocks AA for this app class). Rewrite: what works
  (PROJECTION + KingInstaller record), what does not (Unknown sources), the two
  install-record fields, the update rule, and the DHU path for testing.
- `docs/NOTES.md`: dated entry recording the gate as measured and the choice.
- `CHANGELOG.md`: dated line for the gauge screen and the updater change.
- Version bump + release per the existing flow; release notes must repeat the
  "install with KingInstaller" instruction, because the updater no longer
  installs.

## 12. Decisions made while writing this (check these)

1. **One APK, both app types** — not a separate projection build. Avoids two
   OBD connections and keeps one install record.
2. **KingInstaller + Shizuku, not AAWireless, not a Play account** — the only
   zero-cost route to a PROJECTION app.
3. **The updater stops self-installing.** It has to: self-install breaks the
   install record, which is the whole mechanism.
4. **Legacy SDK over modern Car App Library** — the modern library cannot draw
   a dial outside navigation, and navigation permission is not obtainable.
5. **Canvas views, not Compose, in `CarActivity`.**
6. **2 Hz redraw cap with change detection**, and a hard staleness display at
   10 s / 60 s.
7. **Keep the template pane** rather than deleting it; it still works on a
   developer head unit and costs nothing.
8. **Vendored `aauto.aar`, not JitPack** — JitPack's POM pulls pre-AndroidX
   support libraries 21.0.3 into this build.
9. **Declare both descriptor meta-data names** — the repo's current one may not
   be the one the AA host reads; both cost nothing.
10. **The install target is the `.debug` package** — that is what the release
    flow ships and the only build that can install today.
11. **No deletions.** The updater stops installing; the FileProvider and
    `REQUEST_INSTALL_PACKAGES` stay until asked about separately.

## 13. Decision: live on plug-in (owner, 2026-12-07)

The owner chose **A**. Driven by the actual use: every trip you plug in and
drive with the phone in a pocket, so a car screen that waits for the phone app
would greet the driver with an instruction instead of a temperature.

What that commits us to:

- `TowProjectionActivity.onStart` starts `ObdForegroundService` when the
  repository has no live session, and the ELM327 auto-reconnect path runs from
  there — the phone app never has to be opened.
- The activity only stops what it started: a `car_started` flag distinguishes a
  loop the car screen brought up from Tow mode the driver turned on by hand, so
  finishing a drive never kills an alarm set deliberately.
- If the foreground-service start is refused (background-start restriction on
  some OEM builds), the screen degrades to the "open the app on the phone"
  state rather than pretending to be live. That path is logged, not silent.
