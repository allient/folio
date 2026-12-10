# Issue 22: freeze when opening an existing infinite canvas
Branch `development`. Tests: `HeavyInfiniteCanvasTest`, `CanvasMapTest`.

## Reported
"When I press to open an existing Infinity Canvas the screen freezes ... a window pops up saying that Folio isn't responding ... I can enter a brand new created Infinity canvas with no problem, however the ones that where created before and use don't open." (Folio 1.0.28, WebView 158.)

## Cause
`InfiniteCanvasNavigator` drew every segment of every stroke with `drawLine` on each draw. Reproduced with a canvas of 3000 strokes of 60 points: the main thread was blocked for 17 to 21 s; stack samples sat in that lambda (31 of 35). Three shapes failed before the fix (wide area, small area, far from the origin); all open now.

## Fix
The map draws `mapStrokes`: a reduced copy, remembered per stroke list. Other costs on opening (`StrokeNative.createWithBrushAndInputs`) are small by comparison and were not changed.

## Not verified
The reporter's own canvas, tablet and WebView; very large canvases beyond 3000 strokes.

## Update: the five optimizations (2026-12-09)
1. Viewport culling with a box kept per stroke, a recording window and detail levels (`CanvasCulling.kt`).
2. Tiny strokes drawn simply or not at all; a budget of full-detail strokes per recording.
3. Zoom no longer re-records everything: the real cost was the engine cache (about 150 strokes), now shared and sized by points.
4. Loading big pages in 2M-character chunks.
5. `worldContentBounds` from cached boxes.
Research (Excalidraw, tldraw, general infinite-canvas guidance): box culling, static/interactive split, memoisation by a change counter, screen-size level of detail; a spatial index only for far larger scenes.
