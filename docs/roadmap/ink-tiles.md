---
title: Ink tiles
description: A possible future feature, not started. Finished ink kept as small pictures drawn on worker threads, so very full pages move and zoom without waiting.
---

# Ink tiles

**Status: possible future feature, not planned for a version** (decided 2026-12-23, left out of 1.0.56). The traces and the research behind it are in [the heavy-page investigation](/investigations/heavy-page-anr/).

## The problem

The page's finished ink is recorded on the main thread, the one that also reads the pen. The R-tree already finds which strokes are in view, but each of them still has to be drawn there. On the MNP1095, the first frame of dragging a shape on a canvas with 5,000 strokes takes about 66 ms (one frame at 60 Hz is 16.7 ms); later frames take about 3 ms.

## Two things called tiles

| | Keep finished work | Share out each frame's work |
|---|---|---|
| Example | WebRender (Firefox), online maps | Vello |
| What a tile is | A picture that stays in memory between frames | A piece of the calculation of one frame |
| When nothing changes | Nothing is drawn again; pictures are only placed | Vello itself keeps no picture between frames |
| Cost | Memory, and knowing which tiles are out of date | GPU work every frame |
| Good for | Content that seldom changes | Content that changes all the time |

Folio would do the first. Finished ink almost never changes, scrolling only moves pictures, and an idle page costs no battery. The second would mean a new GPU engine to replace Jetpack Ink's look (pencil, chalk, spray), and old ink must keep rendering unchanged.

## Design

- **Grid:** fixed squares in page coordinates, keyed by column, row and zoom level. Moving the page moves pictures; it must never change what is in a tile. Firefox redrew almost the whole screen when scrolling to fractions of a pixel changed every glyph ([bug 1642308](https://bugzilla.mozilla.org/show_bug.cgi?id=1642308)).
- **What to draw:** the strokes the R-tree returns for the square, padded by the widest stroke. A stroke is never split in the data: each tile draws the whole stroke and keeps its part.
- **What to redo:** the tiles under a changed stroke's box, before and after the change, all shown in the same frame.
- **Order:** visible tiles first, then the neighbours in the direction of movement.
- **Memory:** a byte budget and least-recently-used eviction, as in `PdfPageCache`.
- **Zoom:** the old tile is stretched until the sharp one is ready.
- **Stale work:** each result carries the page version it was drawn from and is dropped if the page has changed.
- **Live ink:** stays in its own layer until the tiles that hold the stroke are ready.

## Where it would help

| Page | Expected gain |
|---|---|
| Infinite canvas with thousands of strokes | Large, mostly when moving and zooming |
| Very full notebook page | Medium: the page is bounded |
| Few strokes | None; it could use more memory. Keep today's path there |

## Risks

Seams between tiles, texture that does not match across an edge, erased ink that stays or new ink that blinks (issue #33 was a hand-over of this kind), and memory on small devices.

## If it is started

1. Measure first with `HeavyInfiniteCanvasTest` and the probes, on a tablet and a release build.
2. Infinite canvas only, above a number of strokes, behind a switch that goes back to today's drawing.
3. Compare tiled and direct pictures pixel by pixel for every brush, as `LowZoomInkTest` does.
