# Gauge picker — design

## Intent

The app shipped a fixed four-tile tow screen and a short Settings switch list
(coolant, oil, RPM, speed, adapter voltage). The owner wants the gauge set to be
his, not the app's: add the numbers the truck can actually publish, and choose
which ones are big, which sit in the strip, and which four the head unit draws.

## Goals

- One ordered list of gauges, chosen in Settings, persisted across launches.
- Phone dashboard follows it: first two are the big cards, the rest the strip.
- Head-unit screen follows it: first four tiles, in that order.
- Polling follows it too, so a slow clone is not asked for gauges nobody sees.
- The set the app already showed stays the first-run default; old `mon_*`
  switches migrate instead of being reset.

## Non-goals

- No custom PID editor (mode/PID/formula by hand). That was option C and is not
  in this change.
- No per-gauge thresholds; only pan, converter, coolant and oil have bands.
- No change to the CSV schema: trip logs keep their fixed columns.
- Selected gauges are not reordered by data; the list is the layout.

## Approaches

- **A. More Settings switches only.** Cheapest, but the car screen and the big
  cards stay fixed — does not answer "pick them".
- **B. Ordered picker driving both screens (chosen).** One catalog, one stored
  order, repository publishes it in `ObdUiState.gauges`, and both surfaces read
  it. Adds a few files and a Settings rewrite, but no new dependency.
- **C. B plus a custom PID editor.** Deferred: power-user surface, easy to point
  at the wrong byte, and the oil-temperature work showed a published DID is
  worth more than a guessed one.

## Design

- `obd/GaugeCatalog.kt` holds the catalog (`PidDef` + phone label + group +
  first-run default) and `GaugeSelection`, which stores the ordered ids as one
  comma-separated preference (`gauge_order_v1`). Load migrates the legacy
  `mon_<id>` booleans on first run and drops ids a later build no longer knows.
- `TacomaPids` gains the new definitions and decodes: Toyota `22106A@700` oil
  pressure (kPa → psi), plus standard `0104`, `0106`, `0108`, `010E`, `010F`,
  `0111`, `012F`, `013C`, `0146`, `015E`. Adapter voltage stays a sentinel
  entry read with `ATRV`.
- `ObdRepository` keeps the ordered id list, mirrors it into
  `ObdUiState.gauges`, and builds each sweep from it. Transmission detection
  runs only when a transmission gauge is selected; the oil candidate walk is
  unchanged. Demo mode simulates every catalog gauge.
- `GaugeLayout.tiles` draws `state.gauges` (up to four), so the car screen and
  the tests share one source of truth.
- Settings lists the selected gauges in order with up/down, then the remaining
  catalog grouped by system. Removing the last gauge is refused.
- `HeroGauge` takes nullable thresholds and the gauge's own unit, so a pick like
  RPM can be a big card without a temperature band.

## Risks

- Extra PIDs cost sweep time on a slow adapter. Defaults do not change, so this
  only happens when the driver asks for it, and each new gauge is one request.
- A DID that answers junk is worse than NO DATA: oil pressure gets the same
  plausibility gate as oil temperature (finite, 0–150 psi).
- The 2×2 car grid holds four; a fifth selected gauge is polled and shown on the
  phone but not in the truck, and Settings says so.
