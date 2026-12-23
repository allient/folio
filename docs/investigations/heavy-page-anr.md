---
title: "ANRs on pages with a lot of ink"
description: "Why Folio stops responding on pages with months of ink, what other drawing apps and Google recommend, the R-tree that now answers hit tests, and the tiles still to come."
---

2026-12-14

## Summary

Google Play reported five ANRs ("Application Not Responding": the main thread blocked for more than 5 s) on Folio 1.0.38, all on MediaTek tablets with Mali GPUs (for example Honor Pad 9, Android 14). None is a crash: in each one the main thread was busy with ink on a page that holds a lot of it.

The cost is per page, not per notebook: a notebook view draws one page (the Scroll layout draws the pages on screen, the page manager every thumbnail). An infinite canvas is one very large page, so months of ink pile up on it and it is the worst case.

## Status

| Step | State |
|---|---|
| Spatial index (traces 3 and 4) | **Done** in 1.0.39: an R-tree, see [The R-tree](#the-r-tree) |
| Tiles drawn on worker threads (traces 1, 2 and 5) | Possible future feature, design in [Ink tiles](/roadmap/ink-tiles/) |
| Page thumbnails drawn off the main thread | Done (`ThumbnailCache.render`) |

## The five traces

| # | Main thread stuck in | Cause |
|---|---|---|
| 1 | `NaturalMediaRenderer` spray, while `CompletedInkPageCache` records the page | Spray paints 12 circles per dab, dabs spaced at 8 % of the width: a long spray stroke is tens of thousands of `drawCircle`. `SPRAY_DAB_BUDGET` (100,000 dabs, 1.2 million circles) was far too high: Play kept reporting `draw$spray` ANRs up to 1.0.47 (34 events, 14 users). Now 10,000, and past it a dab has 2 circles at 4 times the spacing (a twenty-fourth of the cost). Still open: it bounds the cost, not the main thread; tiles are the real fix. |
| 2 | The same spray code, from `NotebookPageThumbnail` (`NotebookPanels.kt`) | Page manager and library thumbnails drew the whole page inside Compose's draw pass (every stroke builds a native Ink mesh: `Stroke.<init>` in the 1.0.48 ANRs). Fixed: `NotebookPageThumbnail` shows the paper and `ThumbnailCache.render` draws the page on a worker (2 at a time), then the tile shows the cached picture. |
| 3 | `InkGeometry.erase` → `boundsFor`, while erasing | `boundsFor` keeps its own LRU cache of about 40,000 points; on a big page it thrashes, and every eraser move walks the points of every stroke five times. `InkStroke.bounds` (computed once per stroke) is not used there. |
| 4 | `StickyConnectors.follow`, while dragging lassoed shapes | Every move rebuilds a map of every stroke (`associateBy`) and visits all of them, though almost none is a line or arrow. |
| 5 | Jetpack Ink `StrokeNative.createWithBrushAndInputs` during drawing | Stroke meshes are built on the main thread (the open item "building meshes off the main thread" in the issue 22 notes). |

## Root cause

All work on finished ink runs on the main thread and grows with the whole page, not with what is on screen: recording the page (every stroke, every spray dot, every mesh), drawing thumbnails, and every hit test (erase, lasso, connectors, snapping) on each pointer move. Fixing each hot spot separately helps, but the next heavy brush or the next tool that scans the page brings the ANR back.

## What others do

- **Spatial index.** tldraw 4.4 moved brush selection, scribble selection and erasing from checking every shape to an R-tree (RBush), O(log n), to stay fast with thousands of shapes. Excalidraw has an open proposal for a quadtree for culling and hit testing. (The note in AGENTS.md that "Excalidraw and tldraw scan boxes linearly" was true for both when issue 22 was fixed; it is no longer true for tldraw.)
- **Tiles drawn off the main thread.** Chromium moved rasterisation to tiles (about 256 × 256 px in software) on a pool of worker threads, because painting on the main thread could exceed 300 ms; tiles are binned by urgency (visible first) and get memory in that order. MyPaint stores its canvas in fixed-size tiles; drawing apps on Metal draw tiles progressively so panning does not redraw everything.
- **Xournal++** keeps an image per page and redraws it when the zoom changes by more than a threshold; its bug reports show memory growing 4 times for every doubling of the zoom, so a memory budget is required. **Rnote** separated its engine from the UI and marks asynchronous rendering as done.
- **Google (Android).** Never block the main thread; move long work to workers. For ordinary views Google advises against bitmap caches and recommends drawing straight into the hardware canvas, caching geometry instead; for a page with thousands of strokes that is exactly the main-thread recording that causes the ANR. `RenderNode` recording belongs to the UI thread and `HardwareRenderer.createHardwareBitmap` is hidden API, so the safe way to draw off the main thread is a software `Canvas(bitmap)` on a worker. Jetpack Ink supports it (it falls back to path rendering, which Folio already forces). Ink's split between wet ink (the stroke being written, low latency) and dry ink (finished strokes, drawn by the app) is the boundary the tiles need.
- No public documentation was found for GoodNotes, Notability or Procreate internals.

## Options compared

Quadtree and R-tree are two forms of the same thing, a **spatial index**: they make "which strokes are near this point or inside this box" cheap. That fixes the hit-testing traces (3, 4) and speeds up culling, but it does not make drawing cheaper. **Tiles** fix the drawing traces (1, 2, 5). They are complementary, not alternatives.

| | Uniform grid (hashed cells) | Quadtree | R-tree | Tiles off the main thread |
|---|---|---|---|---|
| Solves | Hit testing, culling | Hit testing, culling | Hit testing, culling | Drawing, thumbnails, meshes |
| Fits strokes of very different sizes | Fair (big strokes go in many cells or a separate list) | Fair (a stroke crossing a split stays in the parent) | Best | n/a |
| Unbounded infinite canvas | Yes, with a hash map of cells | Needs a root that grows | Yes | Yes |
| Insert / remove on every edit | Trivial | Simple | Moderate (rebalancing) | Invalidate the tiles a stroke touches |
| Concurrency | None | None | None | Worker threads, stale tiles, cancellation |
| Effort | About 150 lines | About 250 lines | About 300 lines, or port RBush | Several sessions |
| Risk | Low | Low | Low to medium | High (memory, races, invalidation after undo, layers, zoom) |

## Plan

1. **Spatial index.** Done, as an R-tree rather than the grid first planned: a ported RBush is a few hundred lines with tests against a linear scan, works the same for notebook pages and the infinite canvas (where a grid needs a cell size for every zoom), and is what tldraw uses. Details below.
2. **TODO: dry-ink tiles drawn on worker threads** with a software `Canvas(bitmap)`: visible tiles first, a memory budget like `PdfPageCache`, redraw when the zoom changes past a threshold, the previous tile scaled until the new one is ready. Thumbnails come from the same worker. The stroke being written stays on Ink's wet layer as today.
3. The small patches: `InkGeometry` uses `InkStroke.bounds` (done, with the R-tree); thumbnails drawn on a worker (done).

Measure each step with `HeavyInfiniteCanvasTest`, `StrokeIndexProbe` and a heavy spray page; no automatic test catches a performance regression.

## The R-tree

- **Module.** `apps/mobile/spatial` (Kotlin Multiplatform, no dependencies): `RTree<T>`, a port of RBush 4 (MIT) with quickselect (ISC). No Kotlin package fitted: Spatial K's R-tree takes only GeoJSON, rtree2 is immutable (every edit copies a path), and the Android ports found have no licence. Each item's box is stored in the tree when it is added. Host tests check every operation against a linear scan.
- **Strokes.** `StrokeIndex` (`androidApp`) keeps one page view's strokes, boxed by `InkStroke.bounds`. Building the tree for a big page costs about 0.1 s (10,000 strokes, MNP1095, Dev build), more than one walk over the page, so `prepare` builds it on a worker from the page's immutable list, from 256 strokes, and hands it to the main thread; until then (`ready` false) tools walk the page as before, so opening a page never waits for it. Once built, `sync` compares the new list with the last one by reference from both ends and edits only the strokes in between (0.4 ms after a new stroke); a page that changed by more than half is built again.
- **Who asks it.** The eraser (each move), the connectors of a dragged shape (once per drag, `DragPlan`, instead of on every move), closing the lasso, Fill (each move), scribble to erase, taps on ink and the ink resting on a dragged sticky note. `near(strokes, box, padding)` returns the strokes in page order, so "the topmost" still means the same; each tool pads the box with the reach its own test uses (the eraser's radius plus the widest stroke, the Fill tool's width padding, the scribble's tolerance), and `StrokeIndexTest` checks each against a full scan, including a test that fails when `sync` forgets a removal.
- **Measured** (MNP1095, Dev build, 10,000 strokes of 60 points, `StrokeIndexProbe`, median per move):

| | 1.0.38 | Boxes only | R-tree |
|---|---|---|---|
| Eraser move | 103 ms | 10.4 ms | 6.5 ms (the tree query itself: 0.16 ms) |
| Drag move with connectors | 4.6 ms | | 0.06 ms |
| Closing a lasso | 34 ms | | 29 ms |

Most of the eraser's gain came from the boxes (1.0.38's cache held 40,000 points and was emptied on every move); the tree removes the walk over the page that was left, and its share grows with the page. The lasso gains little because its cost is the geometry of the strokes inside it. Drawing is untouched: recording still walks the strokes of the window on the main thread (`CompletedInkPageCache`), which is what tiles will fix; culling there already uses the boxes, and a tree would save little next to the drawing itself.

## Sources

- [tldraw v4.4 release (R-tree)](https://tldraw.dev/releases/v4.4.0), [tldraw SDK 4.4](https://tldraw.dev/blog/tldraw-sdk-4.4), [tldraw performance](https://tldraw.dev/sdk-features/performance)
- [Excalidraw issue 10063](https://github.com/excalidraw/excalidraw/issues/10063)
- [Chromium impl-side painting](https://chromium.org/developers/design-documents/impl-side-painting), [How cc works](https://chromium.googlesource.com/chromium/src/+/main/docs/how_cc_works.md), [Tiling and rasterization notes](https://grida.co/docs/wg/research/chromium/tiling-and-rasterization)
- [MyPaint canvas backend](https://odysseywestra.github.io/mypaint-website/en/docs/backend/canvas), [Tile rendering in Metal (Apple forums)](https://developer.apple.com/forums/thread/726481)
- [Xournal++ issue 2515](https://github.com/xournalpp/xournalpp/issues/2515), [Xournal++ issue 3487](https://github.com/xournalpp/xournalpp/issues/3487), [Rnote releases](https://github.com/flxzt/rnote/releases)
- [Keep your app responsive](https://developer.android.com/training/articles/perf-anr), [Diagnose and fix ANRs](https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs), [Find the unresponsive thread](https://developer.android.com/topic/performance/anrs/find-unresponsive-thread), [Slow rendering](https://developer.android.com/topic/performance/issues/render), [RenderNode](https://developer.android.com/reference/android/graphics/RenderNode), [Migrate from RenderScript](https://developer.android.com/guide/topics/renderscript/migrate)
- [Jetpack Ink: draw a stroke](https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/ink-api-draw-stroke)
