# Plan — Android Auto projection gauges

Design: `docs/superpowers/specs/2026-12-07-android-auto-projection-design.md`
(approved 2026-12-07, route B, live on plug-in).

Rules while executing: one phase per commit; `./gradlew assembleDebug` and
`./gradlew testDebugUnitTest` after each code phase that touches Kotlin or
Gradle; no truck claims without a truck; README/NOTES/CHANGELOG updated once,
at the end, from what actually shipped.

---

## Phase 0 — the legacy SDK, and nothing else

Goal: prove `aauto.aar` loads into this build before writing a line against it.

- [ ] Put `aauto.aar` (v4.7, `martoreto/aauto-sdk` via JitPack artifact, or
      the `cupral` fork build) at `app/libs/aauto.aar`.
- [ ] `app/build.gradle.kts`: `implementation(files("libs/aauto.aar"))`,
      one comment line saying why it is a file and not a coordinate
      (JitPack POM drags pre-AndroidX `com.android.support:*:21.0.3`).
- [ ] Read the AAR's public API before using it:
      `unzip -l app/libs/aauto.aar` → `classes.jar` →
      `javap -classpath classes.jar com.google.android.apps.auto.sdk.CarActivityService`
      and `...CarActivity`. Confirm the exact signatures for
      `getCarActivity()`, the `setContentView` inheritance and any
      `CarUiEntry` requirement. **Write down what `javap` printed** — the
      2018 API is undocumented and guessing costs a build cycle.
- [ ] `./gradlew assembleDebug` — must still pass with zero code changes.

**Stop condition:** if the AAR will not load (manifest merger, duplicate
classes, missing `android.support` supertypes), stop and report; do not paper
over it with exclusions. The fallback then becomes AAWireless developer mode,
which is a different purchase decision for the owner.

## Phase 1 — declarations

- [ ] `res/xml/automotive_app_desc.xml`: add
      `<uses name="projection" tools:ignore="InvalidUsesTagAttribute" />`
      next to the existing template entry.
- [ ] `AndroidManifest.xml`: add the second descriptor meta-data
      `com.google.android.gms.car.application` → `@xml/automotive_app_desc`,
      keeping the existing `androidx.car.app.metadata` entry.
- [ ] `AndroidManifest.xml`: add
      `.car.projection.TowProjectionService`, exported, labelled
      `@string/car_service_name` (new string), with intent-filter
      `android.intent.action.MAIN` + `CATEGORY_PROJECTION` +
      `CATEGORY_PROJECTION_OEM`. Comment why both categories.
- [ ] `./gradlew assembleDebug`, then confirm the merged manifest contains the
      service and both meta-data entries
      (`app/build/intermediates/merged_manifests/debug/.../AndroidManifest.xml`).

## Phase 2 — pure layout maths, tested first

New file `app/src/main/java/com/tacomatow/monitor/car/projection/GaugeLayout.kt`,
no Android imports:

- [ ] `data class Tile(id, label, valueText, unitText, bandFraction, status,
      note)` built from `ObdUiState.readings` + thresholds.
- [ ] `fun builder(state: ObdUiState, nowMs: Long): List<Tile>` — four tiles in
      fixed order (trans_pan, trans_conv, coolant, oil), converter carries
      `+N° over pan`, oil keeps its tile with `no data`.
- [ ] `fun staleness(nowMs, newestMs): Staleness` — `FRESH` (≤10 s),
      `STALE(seconds)` (>10 s, ≤60 s), `DEAD` (>60 s).
- [ ] `fun banner(state, staleness): Banner(text, level)` — CRIT / WARN / all
      clear / waiting / stale / not connected, in that precedence.
- [ ] `app/src/test/java/.../GaugeLayoutTest.kt`: threshold edges, band
      fraction at/below/above thresholds, converter delta with pan missing,
      staleness at 10/11/60/61 s, banner precedence, oil-no-data.
- [ ] `./gradlew testDebugUnitTest`.

## Phase 3 — the drawing

`app/src/main/java/com/tacomatow/monitor/car/projection/TowGaugeView.kt`:

- [ ] `View` subclass; `onDraw` uses `GaugeLayout` output only — no allocation,
      no `format` in the draw path (formatting happens in `GaugeLayout`).
- [ ] Layout: banner strip, 2×2 tiles, value dominant, label small, segmented
      band with a position tick, night-safe dark background, no animation.
- [ ] `onSizeChanged` recomputes the geometry once.
- [ ] Degraded rendering from `Staleness`/`Banner` (dim + `stale Ns`, `—` when
      dead).
- [ ] No new dependencies: `Canvas`/`Paint` only.

## Phase 4 — the car activity and service

- [ ] `TowProjectionService : CarActivityService` → `TowGaugeActivity::class.java`
      (exact signature from Phase 0's `javap`).
- [ ] `TowGaugeActivity : CarActivity`:
  - [ ] `setContentView(TowGaugeView)`; collect
    `ObdHolder.repository.state` on the main thread, redraw capped at 2 Hz and
    only when the rendered values changed.
  - [ ] **Live on plug-in:** on start, if no session, start
    `ObdForegroundService` and set a `car_started` flag
    (`getSharedPreferences("tacoma")`); trigger the same auto-reconnect path
    `MainActivity` uses for the remembered MAC. Refusal is caught and logged,
    and the screen shows the degraded state.
  - [ ] On stop/destroy: cancel the collector; stop the service only when it
    was `car_started` and Tow mode was not enabled by hand.
  - [ ] No interaction while moving: no buttons, no menus, nothing to tap.
- [ ] `./gradlew assembleDebug` + `testDebugUnitTest`.

## Phase 5 — the updater stops installing

- [ ] `MainActivity`: the update card's install action opens the release page
      (`https://github.com/iairj84/TacomaTowMonitor/releases/latest`) with one
      line: "Install with KingInstaller, or the car screen disappears."
- [x] Cut the rest of the step: `download(...)`, `install(...)`,
      `parseSha256(...)` and `sha256Hex(...)` are gone, `REQUEST_INSTALL_PACKAGES`
      is out of the manifest, and `@xml/update_paths` no longer exposes
      `cache/updates`. The `FileProvider` stays for the mapping export.
- [x] `UpdateCheckerTest` covers `isNewer` (the hash tests went with the hash
      code); nothing tests the button.
- [ ] `./gradlew testDebugUnitTest`.

## Phase 6 — verify what can be verified here

- [ ] `./gradlew assembleDebug` → APK at
      `app/build/outputs/apk/debug/app-debug.apk`.
- [ ] DHU pass (developer head unit, so installer checks are skipped):
      `adb install -r`, `adb forward tcp:5277 tcp:5277`, run the DHU, open the
      app, Demo mode, confirm the gauge screen draws and updates, then confirm
      the stale path by watching Demo stop.
- [ ] Record exactly what ran: DHU version, phone, AA version. If the DHU is
      not installed on this machine, say so instead of skipping silently.

## Phase 7 — docs and release

- [ ] `README.md`: rewrite the "Android Auto — honest limits" section — the
      real gate (install record, two fields), KingInstaller + Shizuku steps, the
      "every update goes through KingInstaller" rule, what is still unsupported
      (templates, unknown sources), DHU for testing. One sentence on the
      vendored 2018 AAR in the licence/dependencies paragraph.
- [ ] `docs/NOTES.md`: append what shipped and what the `javap`/DHU runs showed.
- [ ] `CHANGELOG.md`: replace the design-only line with the shipped entry.
- [ ] Version `0.9.36` / `versionCode 89`; release per the README checklist,
      with the KingInstaller instruction in the release notes.
- [ ] Do not commit the APK, keystores or `local.properties`.

---

## Definition of done

- Builds and unit tests pass locally.
- The gauge screen renders and refreshes in the DHU with the stale path proven.
- The template pane still exists and is unaffected.
- README tells a future owner how to install and update without breaking the
  record, and states plainly that the head unit was not available here if that
  is the case.
