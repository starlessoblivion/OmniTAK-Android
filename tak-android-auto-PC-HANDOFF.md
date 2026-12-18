# OmniTAK Android Auto — Handoff Brief for PC Claude

You are picking up a feature already scaffolded by another Claude instance (on a
Raspberry Pi with no Android SDK). Your job: **build it, fix compile issues, run
it under the Desktop Head Unit (DHU), and confirm it renders.** You have the
toolchain it didn't.

## Mission
Validate the feasibility of an Android Auto "dash mode" for OmniTAK — a TAK
(Team Awareness Kit) client. The spike is committed to the fork on branch
`feature/android-auto`. Build it, make it run, judge whether MapLibre renders to
the car surface smoothly. That single question is the whole point.

## Hard constraints (non-negotiable)
- **Commit + push to `origin` (the fork) ONLY. Never push upstream. No PR. No
  issues. Do NOT contact the upstream maintainer (engindearing-projects).**
- **Git identity:** the machine's *global* git config is a stale username. Set
  local config for this repo before committing:
  ```
  git config user.name "marshallumsted"
  git config user.email "103327170+marshallumsted@users.noreply.github.com"
  ```
  Verify with `git config user.email` before each commit.

## Context you're missing (you weren't in the design chat)
- OmniTAK-Android: standalone, non-ATAK TAK client. Kotlin + Jetpack Compose,
  Apache-2.0, MapLibre native map. Well-engineered (792 unit tests, CI).
- We forked `engindearing-projects/OmniTAK-Android` → `marshallumsted/OmniTAK-Android`.
- The dash is a **minimal additive layer**: a new `…mobile.car` package + 2 small
  edits. The phone app is untouched. The TAK protocol core, CoT/track store,
  Meshtastic, and self-position already exist — the dash just reads them.
- Render approach (the de-risked part): the AA host gives a bare `Surface`; we
  back a `VirtualDisplay` + `Presentation` with it and host a hardware-layer
  MapLibre `MapView`, so MapLibre renders *natively* onto the surface — NOT the
  slow ~8fps offscreen-bitmap blit. Adapted from
  `maplibre/MapLibre-Android-Auto-Sample`.
- Optional deeper design docs (in the Syncthing copy at
  `~/alpine/documents/brain/github/OmniTAK-Android/`, NOT in your build clone):
  `tak-android-auto-concept.md`, `tak-android-auto-buildplan.md`. Read for the
  full vision/roadmap; not required to build the spike.

## Environment setup
- Android Studio Ladybug or later, JDK 17, Android SDK Platform 35.
- **Clone fresh, OUTSIDE any Syncthing folder** (avoid build-artifact churn):
  ```
  git clone https://github.com/marshallumsted/OmniTAK-Android.git ~/dev/OmniTAK-Android
  cd ~/dev/OmniTAK-Android
  git checkout feature/android-auto
  ```
- **Debug builds need NO secrets** — no `keystore.properties`, no
  `CESIUM_ION_TOKEN`, no ~750 MB `jniLibs/` overlay. It builds clean.

## What's already on `feature/android-auto`
New package `app/src/main/kotlin/soy/engindearing/omnitak/mobile/car/`:
- `OmniTakCarAppService` — `CarAppService` entry; `HostValidator` allow-all on debug
- `OmniTakCarSession` — `Session` → returns `DashMapScreen`
- `DashMapScreen` — `NavigationTemplate` + action strips (Recenter/Menu, PAN/Zoom±)
- `CarMapRenderer` — `SurfaceCallback`; `VirtualDisplay`+`Presentation` → MapLibre on the surface
- `CarMapContainer` — `MapView`, inline dark CartoDB raster style, live contact
  overlay (GeoJSON circle layer from `contactStore`), self-follow camera
Resources: `res/xml/automotive_app_desc.xml`, `res/values/car_app.xml` (host
allowlist), 4 vector drawables `ic_car_{zoom_in,zoom_out,recenter,menu}.xml`.
Edits to existing files (only 2): `app/build.gradle.kts`
(`androidx.car.app:app` + `app-projected:1.4.0`) and `AndroidManifest.xml`
(car permissions + service + `minCarApiLevel`/`automotive_app_desc` meta-data).

## Repo facts you'll rely on
App-scoped singletons on `OmniTAKApp : Application` (no DI framework). Reach them
from car code with `(carContext.applicationContext as OmniTAKApp).<x>`:
- `contactStore: ContactStore` → `.contacts: StateFlow<Map<String, CoTEvent>>`
- `locationProvider: LocationProvider` → `.fix: StateFlow<SelfFix?>`, `.start()`
- `serverManager: ServerManager` → `.sendCoT(...)` (for a later messaging PR)
- `CoTEvent`: `uid, type, lat, lon, hae, ce, le, timeIso?, staleIso?, callsign?, remarks, rawXml?` (key=uid; freshness via `staleIso`/`timeIso`, not a `receivedAtMs` field)
- `SelfFix`: `lat, lon, altitudeM, speedKmh, accuracyM, timeMs`
- Map: `org.maplibre.gl:android-sdk:11.8.0`
Conventions (CONTRIBUTING.md): Kotlin 2.0.x, Compose for phone UI only,
`data/`/`domain/`/`ui/`(+`car/`) layout, no `!!`, no wildcard imports,
coroutines+Flow. New CoT/networking logic needs a unit test.

## Build it
```
./gradlew assembleDebug
```
**This code has never been compiled** (no SDK on the authoring machine). Expect
a few API-name fixes. Likely spots, fix minimally without changing the design:
- `androidx.car.app:app` / `app-projected` version — confirm `1.4.0` resolves;
  bump if Studio offers newer, keep both equal.
- MapLibre 11.8 API used in `CarMapContainer.kt`: `Style.Builder().fromJson`,
  `style.getSourceAs<GeoJsonSource>(id)`, `CircleLayer(...).withProperties(PropertyFactory.*)`,
  `GeoJsonSource(id)`/`setGeoJson`, `Feature.fromGeometry`/`FeatureCollection.fromFeatures`/
  `Point.fromLngLat` (`org.maplibre.geojson.*`), `LatLng`
  (`org.maplibre.android.geometry`), `CameraPosition`/`CameraUpdateFactory`
  (`org.maplibre.android.camera`), `MapLibreMap.setZoom(zoom, PointF, durMs)`,
  `scrollBy`, `animateCamera`, `MapLibreMapOptions.createFromAttributes(ctx)`.
- `CarMapRenderer`: `carContext.getCarService(AppManager::class.java)`,
  `SurfaceContainer.{surface,width,height,dpi}`, `Presentation`+`VirtualDisplay`.
Commit fixes to `feature/android-auto`, push to `origin`. Conventional commit,
imperative subject ≤72 chars, trailer `Co-Authored-By: <your model> <noreply@anthropic.com>`.

## Run it under the DHU
1. SDK Manager → SDK Tools → install **Android Auto Desktop Head Unit Emulator**.
2. On a **physical phone** (smoother than AVD): install the Android Auto app;
   enable Developer Mode (tap AA version 10×); in AA dev settings enable
   "Unknown sources" + "Start head unit server".
3. Install the build: `./gradlew installDebug` (or Run from Studio).
4. `adb forward tcp:5277 tcp:5277`
5. Launch DHU: `cd $ANDROID_SDK/extras/google/auto && ./desktop-head-unit`
6. Open OmniTAK in the DHU launcher; grant location permission on the phone.

## Success criteria — confirm and report back
1. **The dark map renders on the car screen and pans/zooms smoothly** via the PAN
   and zoom buttons (no rubber-banding, not single-digit fps). *This is the
   feasibility verdict.*
2. Own position shows as a **cyan dot** and the camera follows it; Recenter works.
3. If connected to a TAK server / Meshtastic with live contacts, they appear as
   **amber dots**.
4. Report: did it build (and what you fixed), does it render smoothly, screenshots
   if possible. If janky, note symptoms/fps — that's the signal to revisit the
   surface path before building more on top.

## Do NOT
- Open a PR or contact `engindearing-projects`. Fork only.
- Refactor the phone app or the 2,487-line `MapScreen.kt`. The dash is a separate
  renderer by design.
- Wire the feature into a Play release path. (Play Auto-review is handled later
  via an `auto` product flavor — out of scope for the spike.)
