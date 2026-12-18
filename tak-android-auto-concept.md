# TAK Android Auto Client — Design Concept

A standalone, offline-capable TAK display client for Android Auto head units, with a
full-featured phone-side companion. Vehicle-borne situational awareness for the driver,
a complete tactical workstation for the passenger.

---

## 1. Concept in One Paragraph

A standalone Android app — **not** an ATAK plugin — that connects directly to a TAK
Server and renders a tactical map on an Android Auto head unit. The dash view is a
deliberately stripped, glance-and-tap interface bound by Android Auto's template rules.
The same app, running on the phone, is a full tactical client unconstrained by those
rules, intended for a passenger. Map data is open-source (OSM via MapLibre), usable
offline or streamed. Contacts/nodes can be sourced from both TAK and Meshtastic networks
and treated as unified, messageable, routable entities. The whole thing is built to be
sideloaded and run in Android Auto developer mode, ideally on GrapheneOS.

---

## 2. Goals and Non-Goals

### Goals
- Standalone TAK client with its own server connection; no runtime ATAK dependency.
- Display-first tactical map on the Android Auto head unit.
- Offline open-source map data (OSM/MapLibre/PMTiles) **or** live-streamed tiles.
- No Google Maps base layer required (Google base map optional, not assumed).
- Simplified, type-based icon set (not full MIL-STD-2525 in v1).
- Unified contact model spanning TAK and Meshtastic entities.
- Role-split UX: limited driver dash view + full passenger phone view.
- Sideload + dev-mode deployment, privacy-respecting (GrapheneOS-friendly).

### Non-Goals (v1)
- Public Google Play distribution of the car experience.
- Full MIL-STD-2525 / APP-6 symbology rendering.
- On-dash marker authoring, free typing, or deep configuration.
- Streaming video (FMV/drone feeds) to the head unit.
- Continental-scale routing with Contraction Hierarchies (state-scale A* is enough).

---

## 3. Why Standalone (Not an ATAK Plugin)

- Decouples from ATAK's lifecycle and footprint; ATAK is a heavy interactive workstation,
  the dash wants a lightweight consumer.
- Lets the vehicle act as its own EUD with its own callsign while the dismounted ATAK
  EUD goes dark — better battery and emissions than running two full apps.
- Independent server connection means the app stands alone if ATAK isn't installed.

The cost: the app must implement the TAK protocol itself (TLS + client-cert auth from a
data package, CoT streaming, a track store). That protocol client is the core engineering
mass of the project.

---

## 4. Base Map Strategy

Two viable base-map paths; they are different code paths, not a single flag:

- **OSM / MapLibre (preferred):** offline PMTiles or live-streamed vector tiles, full
  custom cartography, and a drawing surface the app fully owns for compositing overlays.
  Routing (A*) is the app's own. No Google satellite (license + storage problem).
- **Google base map (optional):** Google tiles/satellite/traffic for free, but the app
  draws through Google's SDK rather than owning the surface, and depends on connectivity.

**Decision lean:** OSM/MapLibre, for sovereignty, offline capability, and full overlay
control. Satellite imagery, if wanted offline, is a separate sourcing problem (licensed
imagery such as Esri/Maxar, or self-supplied) and is storage-heavy.

### Two Independent Datasets
- **Routing graph** — small (tens of MB per state), feeds A*; only needed if routing.
- **Display tiles** — larger (hundreds of MB per state as vector/PMTiles); feeds the map.

Keep them versioned separately. The map's display tiles change cadence is different from
the road network's. Live-fetched tiles should write through to the on-device cache so a
streamed area becomes offline-available afterward ("stream when connected, fall back to
cached").

---

## 5. Routing (Optional, Deferred)

The app is display-first; routing is a later milestone, not a v1 blocker. When built:

- **Algorithm:** A* with a great-circle heuristic. State-scale graphs run in
  milliseconds to tens of ms on a Pi 5 / Steam Deck / phone — CPU is not the bottleneck.
- **Cost model:** edge weight = time (`length / speed`) for fastest-time; edge weight =
  `length` for fastest-distance. The user toggle just swaps the weight function.
- **Road hierarchy is emergent:** weighting by time makes fast roads cheap automatically;
  no need to explicitly "prefer highways."
- **The heuristic guides, never fences:** the straight line orders the search (explore
  toward the goal first) but never excludes routes. When the direct path is blocked
  (mountain, water), accumulated real cost (`g`) takes over and the frontier spills
  around the obstacle — correct routes guaranteed.
- **Admissibility:** for time-based routing, `h = straight_line_distance / max_speed`
  (divide by the fastest road's speed, never an average) to keep the estimate a valid
  lower bound.
- **Contraction Hierarchies** only become necessary at continental scale; don't build
  them first.

Preprocessing (PBF → graph, PMTiles generation) happens on a workstation/server; the
device never parses a raw PBF.

---

## 6. TAK ↔ Server Architecture

- **Local-first with graceful server augmentation.** The device always works from local
  data; the server is a bonus, never a crutch. Routing and display run on-device so the
  app survives a degraded link or EMCON.
- **What's worth offloading to TAK Server** (latency-tolerant, genuinely heavy): map/graph
  generation, continental routing, multi-vehicle deconfliction, terrain/concealment-
  weighted costing. Routine routing is *not* offloaded — A* locally is cheaper than the
  round trip.
- **OSM caching via existing TAK plumbing:**
  - **Data Packages / Mission Packages** — native bundle-push for static artifacts
    (routing graphs, PMTiles). Cut per AO, publish, EUDs pull their area.
  - **Data Sync / Mission API** — lazy fetch-on-demand: EUD requests an uncached area,
    server generates/serves the artifact, EUD caches it. First fetch online, then offline.
- **EMCON discipline:** pre-stage the AO's data under permissive conditions; avoid
  reactive tile-fetching mid-mission (transmit cost at the worst time).

---

## 7. Unified Entity Model (TAK + Meshtastic)

Treat a teammate as **one messageable/routable entity** regardless of transport.

- The same person can appear on **both** networks (a TAK UID and a Meshtastic node ID)
  with different identifiers, update rates, and even slightly different positions.
- Internal `Entity` = stable identity + display name/callsign + fused best-known position
  + last-seen + a set of **source bindings** (reachable via TAK UID X and/or Mesh node Y).
- **Correlation must be conservative.** Merge only on explicit mapping or matching
  identifiers; never auto-merge by position/time heuristic (would merge two people
  standing together — a tactical failure). Allow manual "link these two."
- **Position/last-seen fused** from the most recent (or a preferred) source.
- **Last-seen doubles as staleness display** — a node not heard from in N minutes renders
  greyed with a timestamp; staleness is operational information on a mesh.
- **Transport-agnostic actions:**
  - *Route To* — needs only a lat/lon; source-agnostic by nature.
  - *Send Message* — app picks the live transport: TAK Server (GeoChat) when connected,
    Meshtastic mesh (LoRa) when the server is unreachable. The user taps a *person* and a
    message; the pipe is chosen automatically. This is the off-grid resilience payoff.

**v1 simplification:** it's acceptable to show sources separately (a TAK section and a
Meshtastic section) first, then add correlation/fusion as v2. Transports must work before
fusing them means anything.

---

## 8. Android Auto Constraints (The Rules of the Glass)

Two separate gates, often confused:
- **Distribution gate** — "is this app allowed here?" Bypassed for you by **dev mode**
  (sideload your own car app without Play review).
- **Capability gate** — "what can any car app do on this surface?" Enforced by the host
  at runtime; **dev mode does NOT bypass this.**

Capability rules that shape the design:
- **Navigation category** grants a drawing **surface** (via `SurfaceCallback`) — the app
  renders its own map (MapLibre) onto it and composites CoT overlays. This is the key
  unlock; a custom tactical map *is* allowed for nav apps.
- **No media video** on the driving screen (FMV/drone feeds blocked) — but a live-drawn
  map surface is fine and is exactly the use case.
- **Templates, not free-form UI.** Build by filling `NavigationTemplate` /
  `MapWithContentTemplate`, with content panes from List / Grid / Pane / Message.
- **Task depth ~5 steps max** (stricter in some regions). All app flows fit in 2–4.
- **Map action strip = 4 buttons max.** The tightest real limit.
- **Surface gestures are gated.** Pinch/pan only work in **pan mode** (behind a PAN
  button); discrete buttons (zoom, recenter) are the always-available path.
- **Idle/active behavior is automatic** — the host hides chrome when untouched (more map)
  and restores it on touch, via `onVisibleAreaChanged` / `onStableAreaChanged`.

### Why Buttons Over Gestures (Head-Unit Lag)
The app renders on the phone; frames and input traverse the projection link (USB/wireless).
Continuous gestures (pinch/pan) are per-frame round trips → rubber-banding on laggy units.
A button tap is one discrete event → degrades gracefully. **Design discrete-control-first**,
and **animate the map locally on the phone's clock** so motion looks smooth regardless of
link quality.

---

## 9. Dash UX (Driver — Android Auto Head Unit)

### Layout
- **Base screen: the map**, centered on self, friendly tracks/nodes as icons.
- **Action strip (4 slots):** Recenter, Zoom +, Zoom −, **Menu**.
  - "Settings" becomes **Menu** — all *configuration* lives on the phone; the dash menu
    holds live *view-state* options only (day/night, declutter, source filter) and opens
    the node list.

### Screen Modes (single state variable drives template + camera)
| Mode | Template | Camera |
|---|---|---|
| `MAP_ONLY` | NavigationTemplate | follow / browse |
| `NODE_LIST` | MapWithContentTemplate + entity list | browse |
| `NODE_SELECTED` | MapWithContentTemplate + action list | fit self + target |
| `NAVIGATING` | NavigationTemplate | follow, heading-up, close zoom |

### Triggers (what the user physically does)
| Transition | Trigger |
|---|---|
| Full map → node list | Tap **Menu** button (surface can't be a tap target) |
| Node list → node selected | Tap a **node row** in the list |
| Node selected → navigating | Tap **Route To** row |
| Node selected → message | Tap **Send Message** row |
| Anything → full map | Tap back/Map, **or** timeout, **or** action completes |

Summoning the list is a **button** (the map surface is reserved for pan/zoom); everything
inside the list is **row-taps** (list rows are freely tappable).

### Node List
- Host-rendered content pane beside the map (map stays visible); placement/width is the
  host's call, not the app's.
- **Pre-sorted by phone preference** (distance / last-seen / favorites). Distance ordering
  recomputes live against GPS but is **throttled** (few-second cadence) so rows don't jump.
- Each row: callsign, distance, last-seen, transport indicator(s).
- **Filter** (All / Mesh / TAK / Favorites) is live view-state → belongs in the dash menu.
  **Sort criterion** is config → belongs on the phone.

### Contextual Quick Actions
"Tap node → quick options" replaces ATAK's radial ring with a **content-pane list**
(Route To / Send Message / Details). Same muscle memory, template-legal rendering.

### Messaging (Safe Pattern)
- **Canned messages** = selection, not composition (Android Auto's sanctioned safe-reply).
  Make them **context-aware CoT-shaped** (en route, on station, contact, SITREP, RTB,
  need QRF), each firing a properly-typed CoT event.
- **Voice** as the escape hatch for custom messages.
- **Confirm step** only on consequential sends (need QRF, CASEVAC); benign status pushes
  send directly. Keeps within tap budget while avoiding mis-fires.

### Camera Logic
- **Fit-to-bounds is the app's own math** — not provided by the template. Compute padded
  lat/lon bounding box of self + target, fit into the **visible** area (respect the pane-
  occluded region via `onVisibleAreaChanged`), animate locally.
- **Far-target rule:** cap zoom-out at a useful minimum; if target is beyond it, bias the
  camera toward it with an off-screen indicator/bearing rather than zooming uselessly far.
- **Route preview** frames the whole route (differs from the point-to-point box).
- **Recenter** always returns to the correct state's default framing.

### The Walkthrough (What the Driver Sees)
1. Plug in → map centered on self, team/nodes as icons, buttons fade when untouched.
2. Tap **Menu** → node list slides in beside the map, pre-sorted.
3. Tap a name → map glides to frame both of you; pane shows Route To / Send Message / Details.
4. **Route To** → route draws, screen flips to turn-by-turn nav.
5. **Send Message** → pick a canned message (or voice) → sends over whatever's connected.
6. Done → auto-returns to the map glance view.

Every interaction is a button tap or a list-row tap. No dragging, pinching, or hunting
tiny icons. Precise work (marker poking, typing, deep settings) is intentionally absent.

---

## 10. Tabs vs. Filtered List (Resolved)

`TabTemplate` exists (Favorites / Mesh / TAK as tabs is possible), but `TabTemplate` and
`MapWithContentTemplate` compete for the root slot — tabs as root means the map becomes
one tab and disappears when browsing nodes.

**Decision:** keep the **map always visible** (`MapWithContentTemplate` root) and treat
**source/favorites as a filter** on a single unified entity list, not literal tabs.
Benefits: map never vanishes, fewer layers, dedup falls out naturally (a bridged entity
appears under whichever filter matches without duplication), and Favorites is correctly a
cross-source *view* rather than a peer of two source tabs.

---

## 11. Copilot / Passenger Mode (Phone)

**Premise:** deployed use often has a passenger who can do real work while the driver gets
the limited dash view.

- The **phone screen is not locked** while Android Auto projects (Google Maps proves this).
  Head-unit template rules apply to the *car display*, **not** to the app on the *phone*.
- So the phone runs the **full unconstrained client** — hand-typed messaging, marker
  authoring, richer node interaction, OmniTAK-grade features — **simultaneously** with the
  stripped dash view, both fed by the same underlying client.
- **No gate is required** (the platform doesn't demand one; Maps has none). An
  "I'm not driving" attestation is **optional**, justified only by organizational
  liability/discipline, not by Google. If used, make it a soft per-session toggle, not a
  reflexive every-trip tap (which buys little real safety).
- **Distribution:** this role-split is fine for a sideloaded/dev-mode app; it is the kind
  of thing public Play review would flag — another reason the sideload route is the right home.

**The design win:** capability stripped from the dash for safety doesn't vanish — it moves
to the person who can safely use it. Better than "everything on the dash" (unsafe) or
"dash-only" (wastes the passenger).

### Three Role-Appropriate Surfaces (Same Client Underneath)
| Surface | User | Capability | Rules |
|---|---|---|---|
| Dash | Driver | Glance + 2-tap actions | Android Auto templates |
| Phone (copilot) | Passenger | Full client: typing, authoring, OmniTAK features | None (honor-gated, optional) |
| Phone (parked) | Anyone | Full config + settings + canned-message editing | None |

**Open scoping question:** is copilot mode a *complete* tactical workstation (marker
authoring, drawing, mission management) or an *enhanced-comms* view (full map + typing +
richer node interaction, no full authoring)? This decides how much of a full TAK client
the phone side must be.

---

## 12. Deployment & Environment

- **Sideload + Android Auto developer mode** = the app runs and projects without Play
  Store/review, indefinitely, on your own devices.
- **Requirements to project:** app declares navigation category + `ACCESS_SURFACE`;
  Android Auto dev mode on + unknown sources allowed; phone connected to head unit/DHU.
- **GrapheneOS:** Android Auto works via the **sandboxed Google Play** layer with granular
  toggles (wired/wireless/audio/call). Precondition: sandboxed Play present and AA enabled.
  Prove vanilla Maps projects first, then your sideloaded app is "just another car app."
  If isolating AA in a separate user profile, the app must live in **that** profile.
- **Privacy tradeoff:** fully degoogled (no sandboxed Play) = no Android Auto. There's a
  capability-vs-privacy choice baked in for a tactical device.
- **Dev workflow:** Android Studio + **Desktop Head Unit (DHU)** emulates the car screen;
  it needs an underlying device (a **physical phone** is smoother than an AVD for AA).
  Use the AVD for fast iteration on phone-side UI and a dev-only phone map harness; use
  phone + DHU for car-surface fidelity. Real connect/disconnect lifecycle is the one thing
  to confirm in an actual vehicle.

---

## 13. Prior Art / Build-vs-Extend

- **No TAK map on Android Auto exists** (confirmed). The bridge between a TAK client and
  the AA nav surface is the unbuilt, novel part — this project's core.
- **OmniTAK** (`engindearing-projects/omniTAK-mobile`, **Apache-2.0**) — standalone,
  non-ATAK TAK client in Rust + native UI. Already does multi-server TCP/TLS/mTLS,
  cert/QR/data-package enrollment, military symbology, satellite/topo/custom tiles, MBTiles
  import, **offline region download**, **Meshtastic**, and a Kotlin Android plugin system.
  Essentially "your standalone client minus the car screen." Strongest base to extend.
- **Meshtastic-Android** — now has **official Android Auto support** (google flavor only;
  not the degoogled fdroid build), plus active **TAK Server / TAK-Talk / CoT-over-mesh**
  integration. Its AA code is the closest working reference for the node-list + canned/
  voice-message pattern; its TAK-Talk code is a CoT-over-mesh reference. (Note: its AA
  manifest hit Play review rejection at least once — the "car apps reviewed harder" gate.)
- **MapLibre Android Auto sample** (`maplibre/MapLibre-Android-Auto-Sample`) — reference
  for rendering OSM onto the nav surface. Perf note: naive offscreen-bitmap blit is slow
  (~8 fps); render-to-surface patches do better (~88% acceptable frames). Plan for the
  performant surface path if smoothness matters.
- **Screen2Auto / custom-AA builds** — can project *any* app (full ATAK) onto the head
  unit by circumventing AA's capability gate, but Google blacklists it (requires package
  rename + self-sign to evade), is brittle across updates, and is philosophically wrong
  for a security-minded build. Treat as an experiment, not a deployable config.

**Recommendation:** evaluate OmniTAK's Android architecture for separability; if its
CoT/track layer and map renderer can cleanly feed an Android Auto `SurfaceCallback`,
**extend it** (add the AA surface, contribute back) rather than rebuild a TAK stack solo,
using Meshtastic-Android's AA implementation as the worked Kotlin example.

---

## 14. Suggested Build Order (Dependency-First)

1. **TAK client, headless** — TLS + client-cert from data package, ingest CoT stream,
   track store with stale handling. Prove by logging live tracks. No UI. (Highest-risk,
   least-visible, no fallback — do it first.)
2. **Phone map + overlay** — MapLibre + PMTiles, draw the track store as typed icons.
   Regular phone UI first (debugging on the dash is miserable). Doubles as the dev harness.
3. **Self-position publish** — outbound position CoT on a timer so the vehicle appears on
   the net.
4. **Android Auto surface** — port the working map+overlay onto the nav surface via
   `SurfaceCallback`; lifecycle tied to head-unit connect/disconnect (the natural
   mount/dismount trigger).
5. **Tile-source toggle** — offline/live abstraction + write-through cache.
6. **Unified entity model** — correlation/fusion of TAK + Meshtastic (start sectioned,
   then fuse).
7. **Copilot phone mode** — allow the full phone client during a session (optional gate).
8. **(Later) Routing** — A* + camera route states.

---

## 15. Open Decisions

- **Base map:** OSM/MapLibre (offline, sovereign) vs. Google (batteries-included, online).
  *Lean: OSM/MapLibre.*
- **Build vs. extend:** fork/extend OmniTAK vs. ground-up standalone. *Lean: assess
  OmniTAK first.*
- **Copilot scope:** full workstation vs. enhanced-comms view.
- **Foot/car handoff:** distinct UIDs + short stale times (decoupled, brief ghost) vs.
  shared UID (true single entity, more coupling). *Lean: distinct UIDs + stale discipline.*
- **Passenger gate:** none (Maps-like) vs. soft per-session attestation. *Lean: none or soft.*
- **Default glance pane:** when nothing is selected, show nearby nodes / recent messages /
  route info?

---

*Working concept document — captures the design discussion. Subject to revision as the
prototype validates assumptions, especially around head-unit connect/disconnect lifecycle
and OmniTAK separability.*
