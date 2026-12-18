# OmniTAK Android Auto — Build Plan (merge-targeted)

Companion to `tak-android-auto-concept.md`. The concept doc is the *what/why*; this is the
*how/in-what-order*, optimized for **landing upstream in `engindearing-projects/OmniTAK-Android`**,
not for a private sideload fork.

**Guiding constraint:** minimal, additive diff. The TAK protocol core, CoT/track stores,
Meshtastic, MapLibre rendering, and the foreground service all already exist in the repo.
The only genuinely new thing is an Android Auto *surface* on top of them. We add files;
we do not refactor the phone app.

---

## 0. Repo facts this plan is built on (verified)

- **Pure Kotlin/Compose**, no Rust/JNI. Package `soy.engindearing.omnitak.mobile`.
- **minSdk 26, compile/target 35**, Kotlin 2.0.x, AGP 8.x, JDK 17. Android Studio Ladybug+.
- **App-scoped singletons** in `OmniTAKApp : Application` — reachable from a `CarAppService`
  (same process, outside the Activity) with zero refactor:
  - `OmniTAKApp.contactStore` (`OmniTAKApp.kt:281`) — live unified track/contact state.
  - `OmniTAKApp.serverManager` (`OmniTAKApp.kt:624`) — connection + `sendCoT` path.
  - `SelfPositionBroadcaster`, `CotBuilders`, `ContactStore`, `MeshtasticManager` — all present.
- **Map** = MapLibre `org.maplibre.gl:android-sdk:11.8.0`, today rendered via an Android
  `MapView` inside Compose (`MapScreen.kt`, 2,487 lines — do NOT reuse/refactor this).
- **CI** (`.github/workflows/ci.yml`): `assembleDebug` + `testDebugUnitTest` on every PR.
  Debug builds work without `keystore.properties`, without `CESIUM_ION_TOKEN`, and without
  the ~750 MB gitignored `jniLibs/` overlay. **So a contributor's debug loop has no secrets.**
- **No product flavors** today — only `debug`/`release` build types. (Relevant to Phase 0.)
- **Contribution rules** (`CONTRIBUTING.md`): issue-first for features; Compose for new UI;
  `data/`/`domain/`/`ui/` layout; no `!!`; no wildcard imports; coroutines+Flow; new
  networking/CoT logic needs a unit test; PR checklist = assembleDebug + unit tests +
  `lintDebug` clean + no orphan TODOs + manifest-permission changes explained + dep licenses noted.
- **Parity culture** (`PARITY.md`): iOS and Android are tracked to converge. Android Auto has
  **no iOS parity** (CarPlay is its counterpart) — this is a sanctioned divergence that must
  be declared, not slipped in.

---

## Phase 0 — Maintainer alignment (DO THIS FIRST, before any code)

CONTRIBUTING.md mandates an issue for a feature this size. A 40-file PR dropped cold will not
merge regardless of quality. Open a **proposal issue** that pre-resolves the things that would
otherwise kill the PR in review. Three are genuine blockers:

### Blocker decisions to settle in the issue

1. **Play Store review exposure (the big one).** Adding a `CarAppService` with
   `androidx.car.app.category.NAVIGATION` to the *shipped* manifest makes the app an
   Android-Auto app in Google's eyes → triggers **Auto-specific Play review on their
   production listing**. Meshtastic-Android's AA manifest was rejected at least once (per
   concept §13). The maintainer must choose:
   - **(a) Product flavor** — an `auto` flavor that includes the `CarAppService`; the Play
     `release` build excludes it. Keeps the listing clean; AA users build/sideload `auto`.
     *Lowest risk to their existing release. Recommended default.*
   - **(b) Ship it in the main manifest** and pursue Google Auto approval (makes it a real
     first-class feature, but puts their release on the line).
   - **(c) `tools:node="remove"` / manifest-placeholder toggle** — lighter than a flavor,
     same effect.
   - This single decision reshapes Phase 0's gradle/manifest work. **Get the answer before PR 1.**

2. **Parity stance.** Confirm Android Auto is an accepted Android-only divergence, with
   **CarPlay logged as the iOS counterpart** in `PARITY.md` (new gap ID, e.g. `GAP-1xx`,
   unchecked on iOS). Prevents "this breaks our parity model" as a review objection.

3. **Core vs. plugin.** The repo has a plugin SDK (`plugins/plugin-sdk`). A `CarAppService`
   is a manifest-level, app-process concern and **cannot** cleanly be a drop-in plugin
   (plugins can't inject a host-facing service into the app manifest, and need the app's live
   stores). Propose it as a **first-party `…mobile.car` package in `:app`**, and get the
   maintainer to agree it's core, not plugin.

### Also in the issue (non-blocking, but align early)
- Scope of the **first** merge = display-first MVP (see PR roadmap). Routing is explicitly
  out of v1 (concept §5).
- Confirm **`HostValidator`** policy: `ALLOW_ALL_HOSTS_VALIDATOR` for debug, real allowlist
  for any shipped flavor.
- Offer the staged-PR plan below so they review in small pieces, not one mega-PR.

**Deliverable:** one well-scoped issue linking the concept doc. Wait for a 👍 on approach +
the Play-exposure decision before writing Phase-0 code.

---

## Architecture — the additive footprint

New first-party package: **`app/src/main/kotlin/soy/engindearing/omnitak/mobile/car/`**

| File | Role |
|---|---|
| `OmniTakCarAppService.kt` | `CarAppService` entry point + `createHostValidator()` + `onCreateSession()` |
| `OmniTakSession.kt` | `Session` lifecycle; bound to head-unit connect/disconnect; returns root screen |
| `DashMapScreen.kt` | Root `NavigationTemplate`; 4-button action strip (Recenter / Zoom+ / Zoom− / Menu); registers the `SurfaceCallback` |
| `CarSurfaceRenderer.kt` | **The spike.** `SurfaceCallback` → MapLibre **render-to-surface** + contact overlay, reading `OMniTAKApp.contactStore` |
| `NodeListScreen.kt` | `MapWithContentTemplate` + contact `ItemList` (distance-sorted, throttled); row → selection |
| `NodeActionsScreen.kt` | Contextual list (Details / Send Message / [later] Route To) |
| `CannedMessages.kt` | CoT-shaped canned status sends via existing `CotBuilders` + `ServerManager.sendCoT` |
| `CarCamera.kt` | Own follow / fit-to-bounds math (templates don't provide it); animate on phone clock |

**Edits to existing files — only two:**
1. `app/build.gradle.kts` — add deps: `androidx.car.app:app` + `androidx.car.app:app-projected`
   (Auto host; *not* `app-automotive`). Pin latest stable (≈1.4.x at time of writing — confirm).
   Note license (Apache-2.0) in the PR per checklist.
2. `app/src/main/AndroidManifest.xml` (or the `auto`-flavor manifest, per Phase-0 decision) —
   `<service .car.OmniTakCarAppService>` with the `androidx.car.app.CarAppService` action +
   `androidx.car.app.category.NAVIGATION` category; `androidx.car.app.minCarApiLevel`
   metadata; `com.google.android.gms.car.application` → new `@xml/automotive_app_desc`.
   Explain the manifest change in the PR (checklist item).

Plus one new resource: `app/src/main/res/xml/automotive_app_desc.xml` (`<uses name="template"/>`).

**The phone app is untouched.** Concept §11 "copilot mode" = the existing unmodified UI
running while AA projects. No work item; it's a property of not breaking anything.

**Why a separate renderer, not reuse `MapScreen`:** AA hands you a bare `Surface`, not a
View, so the 2,487-line Compose `MapScreen` can't attach to it anyway; and the repo's own
god-file smell makes touching it a review liability. The car surface is its own small,
testable renderer.

---

## Phase 1 — The spike (de-risk gate, before committing to the full feature)

One throwaway question decides everything: **can MapLibre 11.8.0 render to an AA `Surface`
at acceptable frame rate?** (Concept §13: naive offscreen-bitmap blit ≈ 8 fps; render-to-
surface ≈ acceptable.)

- Build only `OmniTakCarAppService` + `OmniTakSession` + `DashMapScreen` + a `CarSurfaceRenderer`
  that draws **base map tiles only** (no overlays) to the surface.
- Reference: `maplibre/MapLibre-Android-Auto-Sample` (render-to-surface path, not bitmap blit).
- Run under **DHU** (Desktop Head Unit) against a physical phone.
- **Gate:** smooth pan/zoom via the discrete buttons → proceed. Janky/8fps → solve the render
  path (or escalate to maintainer) *before* building UX on top.

This spike is also literally PR 1's core, so it isn't wasted if it passes.

---

## Staged PR roadmap (small, reviewable, each independently green)

Each PR: `assembleDebug` ✓, `testDebugUnitTest` ✓, `lintDebug` clean, conventional commits,
no orphan TODOs, doc touch where relevant. New CoT/messaging logic ships with unit tests.

| PR | Scope | Key files | Tests / acceptance |
|---|---|---|---|
| **PR 1 — AA scaffold + base-map surface** | Gradle dep, manifest/flavor, `automotive_app_desc`, CarAppService, Session, `DashMapScreen` with action strip, `CarSurfaceRenderer` drawing **base map only**. Self-position follow camera. | `car/OmniTakCarAppService`, `OmniTakSession`, `DashMapScreen`, `CarSurfaceRenderer`, `CarCamera` | DHU shows a moving map centered on self; zoom buttons work. Renderer math unit-tested where extractable. |
| **PR 2 — contact overlay** | Draw `contactStore` tracks as typed icons + staleness greying on the surface. Reuse symbology logic, not `MapScreen`. | `CarSurfaceRenderer` (overlay), small icon mapper | Live tracks appear on the dash; stale nodes grey. Icon-mapping + staleness unit-tested. Overlaps issues #178/#180. |
| **PR 3 — node list + selection** | `MapWithContentTemplate`; distance-sorted (throttled) `ItemList`; row = callsign/distance/last-seen/transport; tap → `NodeActionsScreen` (Details only). Fit-to-bounds camera on select. | `NodeListScreen`, `NodeActionsScreen`, `CarCamera` | Menu button opens list; selecting frames self+target. Distance-sort + throttle unit-tested. |
| **PR 4 — canned messaging** | CoT-shaped canned status sends (en route / on station / SITREP / RTB / need-QRF) via `CotBuilders` + `ServerManager.sendCoT`; transport auto-pick (TAK when up, else mesh) reuses existing relay; confirm step on consequential sends; voice escape hatch. | `CannedMessages`, `NodeActionsScreen` | Sending fires a correctly-typed CoT (unit-tested per CONTRIBUTING). Benign sends direct, QRF confirmed. |
| **PR 5 — dash view-state polish** | Day/night, declutter, source filter (All/Mesh/TAK/Favorites) in the dash Menu (live view-state only; config stays on phone). Idle/active chrome via `onVisibleAreaChanged`. | `DashMapScreen`, `NodeListScreen` | Filters apply live; chrome hides when idle. |
| **PR 6 — (later, optional) routing** | A* + `NAVIGATING` mode + route camera. Explicitly **deferred**; separate proposal. | `car/routing/*` | Out of v1 scope; own issue. |

**Sequencing note:** PRs 1–2 can stack on one feature branch but should be *split for review*.
Don't bundle messaging (PR 4) into the map PRs — manifest + send-path changes want their own
review surface.

---

## Conventions checklist (match the repo, every PR)

- [ ] `data/` / `domain/` / `ui/`(+ new `car/`) layout respected; new UI is Compose where it's
      phone-side; car-side is Car App Library templates (no Compose on the surface).
- [ ] No `!!`, no wildcard imports, 4-space indent, coroutines+Flow.
- [ ] `assembleDebug` + `testDebugUnitTest` + `lintDebug` green.
- [ ] New CoT/messaging/parsing logic has a unit test.
- [ ] Manifest change explained in PR body; new dep (`androidx.car.app:*`, Apache-2.0) license noted.
- [ ] Conventional-commit subjects, imperative ≤72 chars, body explains *why* (e.g.
      `feat(car): render MapLibre to the Android Auto surface`).
- [ ] `PARITY.md` updated with the AA/CarPlay divergence gap.
- [ ] No secrets; HostValidator allowlist for any shipped flavor.

---

## Open decisions / risks

- **R1 — surface render perf** (Phase 1 gate). Highest risk; settle first.
- **R2 — Play review exposure** (Phase 0 blocker #1). Flavor vs. main manifest; maintainer's call.
- **R3 — store thread-safety from the car process.** `contactStore`/`serverManager` are read
  from a second lifecycle (the Session). Confirm their Flows are safe to collect there
  (they're app-scoped singletons, so almost certainly yes — verify, don't assume).
- **R4 — minCarApiLevel vs. `MapWithContentTemplate`.** That template needs a recent Car API
  level; set `minCarApiLevel` to what the templates actually require and degrade gracefully.
- **R5 — DHU vs. real head unit.** Connect/disconnect lifecycle is the one thing DHU can't
  fully prove; confirm once in a vehicle before calling it done (concept §12).

## Dev/test loop (your PC)

Clean clone **outside** `~/alpine` (Syncthing) → Android Studio Ladybug+ / JDK 17 / SDK 35 →
`./gradlew assembleDebug` (no secrets needed) → install on a **physical phone** with Android
Auto dev mode → `adb forward tcp:5277 tcp:5277` → launch DHU. AVD-with-Play is fine for
phone-side UI iteration; physical phone + DHU for the car surface.

---

*Plan tracks the concept doc; both revise as the Phase-1 spike validates the render path and
as the maintainer responds to the Phase-0 proposal.*
