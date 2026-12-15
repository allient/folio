Objective: an R-tree spatial index as its own reusable module, used where the 1.0.38 ANRs scanned whole pages (eraser, sticky connectors, shape snapping) and by the other ink tools that look for strokes.
Branch: `rtree-spatial-index` (from `development`). Delivery: ask-on-risk. Tests: `:spatial:testAndroidHostTest` (host), `InkCanvasViewTest` (device).

## Specs

- S1 "vamos por R-tree busca si exite algun paquete ready to us eon kotlin o revisa un proyetco opensource como isnpiracion para implmentar." Decision: no ready Kotlin package fits (Spatial K's RTree only takes GeoJSON; rtree2 is immutable); port RBush (MIT) with quickselect (ISC), keeping their licence notices.
- S2 "vas a crear com un paquete trata de hacerlo modular reusabel": a separate Gradle module `:spatial` (Kotlin Multiplatform, Android and iOS targets), no dependencies and nothing Folio-specific; generic `RTree<T>` with `load`, `insert`, `remove`, `search`, `collides`, `all`, `clear`, `size`.
- S3 Eraser (ANR #3): `InkGeometry.erase` only looks at strokes the index returns near the eraser segment; output identical to the full scan. `InkGeometry` uses `InkStroke.bounds` instead of its LRU of boxes.
- S4 Sticky connectors (ANR #4): the connectors attached to a drag are found once per drag (through the index), not on every move; output identical to before.
- S5 Shape snapping in the same drag uses `InkStroke.bounds` instead of walking every shape's points on every move.
- S6 "los mosaicos quedan como todo para luego": tiles stay a TODO in `docs/investigations/heavy-page-anr.md`.
- S7 "pruébalo" / "ai" / "si": measure on the tablet whether it is faster (10,000 strokes): `StrokeIndexProbe`.
- S8 "implementa este arbol reusable en otras funcionalidades que mejoraria la interaccion de tinta. luego construye y finalmente termina la documentacion de todo": lasso close, Fill, scribble to erase, taps on ink and the ink on a dragged sticky note ask the index, with results identical to a full scan; the tree is built on a worker so no tool waits for it; build, then docs.

## Tasks

- [x] T1 S1 S2 `:spatial` module, RTree port, host tests against a linear scan, licences, About entry, README. Route: inline. Evidence: `:spatial:testAndroidHostTest` 8/8.
- [x] T2 S3 S5 `StrokeIndex` in androidApp, eraser and snapping through it. Route: inline. Evidence: `StrokeIndexTest`, `InkCanvasViewTest` 56/56 on the MNP1095.
- [x] T3 S4 Connector plan once per drag. Route: inline. Evidence: `StrokeIndexTest.connectorsFound…`, manual drag on the tablet.
- [x] T5 S7 Measurement probe; boxes stored in tree entries; no tree build inside a drag. Route: inline. Evidence: eraser move 103 → 6.5 ms, drag move 4.6 → 0.06 ms.
- [x] T6 S8 Background build (`prepare`), reference diff `sync`, `near(strokes, box, padding)` in page order; lasso, Fill, scribble, taps, notes through it. Route: inline. Evidence: `StrokeIndexTest` 5/5 (mutation of `sync` caught), `ProfessionToolsDeviceTest` 8/8, `InkCanvasViewTest` 56/56, assembleDebug + lint 0 errors.
- [x] T4 S6 Docs (AGENTS.md, heavy-page-anr.md, modules.md, spatial README, About list in 7 languages). Route: inline.
- Commits: none yet (waiting for the user).

## Log

- L1 (2026-12-14) "vamos por R-tree busca si exite algun paquete ready to us eon kotlin o revisa un proyetco opensource como isnpiracion para implmentar. los mosaicos quedan como too para luego"
- L2 (2026-12-14) "perotu dijistes que son solo 300 lineas ... vas a crear com un paquete trata de hacerlo modular reusabel"
- L3 Research: RBush (mourner/rbush, MIT, used by tldraw) is the model; Spatial K (maplibre) has a Kotlin port tied to GeoJSON; davidmoten/rtree2 is immutable (O(n) worst-case updates); cnvandev/Android-R-Tree has no licence.
- L4 (2026-12-14) "pruebalo … en dodne mas se pued eusar rtree?" Manual test on the MNP1095: connectors follow a dragged shape, pixel eraser cuts; no crash.
- L5 (2026-12-14) "funciono rtreee que hizo?" / "ai" / "si": probe on the tablet. Found: building the tree took 347 ms because it read boxes on every comparison (fixed: boxes kept in entries, ~100 ms); attach would build the tree inside a drag (fixed); erase rebuilt the page with a map of every stroke (fixed).
- L6 (2026-12-14) "ok implmenta este arblk reusable en otras fucnioanlidad que mejoraria la interaccion de tinta. luego cosntyute y finalmente temrinals la codumentaciond e todo". Decision: build on a worker so one-off queries never pay for a build; `CompletedInkPageCache` culling left as is (box tests already, drawing dominates; tiles will replace it). Lasso measured 34 → 29 ms: the geometry dominates.
