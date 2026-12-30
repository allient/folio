# Backups tab, exact lasso, reader erasers and reading statistics
Objective: the requests in L1-L2. Branch `feat/ui-redesign`, delivery `single-pr` (work stays uncommitted until the user asks). Checks: `:shared:testAndroidHostTest`, focused device tests, `:androidApp:lintDebug`.

## Specs
- S1 "check on boxx how lasso works" and "an erase an improve folio". On BOOX Smart takes whole strokes and Free takes exactly what the loop holds. Folio: the free lasso takes the exact area (a stroke that crosses the loop is cut, what is outside stays); Smart is what the free lasso did before, and the default.
- S2 BOOX erasers: partial with sizes, stroke, lasso, clear. The notebook has them; the PDF reader gets partial (with size), stroke, lasso and clear page, and Undo brings erased ink back.
- S3 "check open issue sna dmake sure we have fixed them teh ones we can". No replies or closing without the user's word.
- S4 "implment some logic because on backend I want to be able to track on db have data to show some statictics", "no show views yet but have correct data to buld that apge". The picture shows: time today, books read, books finished, total time, annotations, time per day in the week with its average, finished books. On the device only, never in analytics (assumption, from the privacy rules).
- S5 "also on main page at bottom bar add anew tab to show on it buckups page".

## Tasks
- [x] T1 S5 Backups tab (inline)
- [x] T2 S4 reading statistics (inline)
- [x] T3 S1 exact lasso (inline)
- [x] T4 S2 reader erasers (inline)
- [x] T5 S3 issue 28 look, docs, checks (inline)

## Log
- L1 2026-12-30: "check on boxx how lasso works [Image #135] [Image #136] an erase an improve  folio later check open issue sna dmake sure we have fixed them teh ones we can https://github.com/allient/folio/issues. later make sure this was fixed" + two private emails (not copied here) + "and implment some logic because on backend I want to be able to track on db have data to show some statictics [Image #139] no show views yet but have correct data to buld that apge a s a future feature"
- L2 2026-12-30: "also on main page at bottom bar add anew tab to show on it buckups page"
- Decision: statistics live in a database of their own (`reading-statistics.db`), so the reader's live database needs no migration and backups keep their bytes.
- Evidence 2026-12-30 (not committed): host tests and lint 0 errors; 142 device tests (LassoPick, InkCanvasView, GroupSelection, LowZoomInk, StrokeIndex, InkMeshCache, ReaderInkEraser, ReadingStatisticsStore, Reader, ReaderPalmRejection, search in a PDF) OK; Backups tab looked at upright, landscape, phone width and dark; eraser panel, partial erase, undo and redo tried in a PDF.
- Issue #28: reproduced with a picture (an O at 15x is a polygon with outline tolerance .1); `OUTLINE_DETAIL` .04 draws it round. Not checked on the user's tablet.
- L3 2026-12-30: "teh calendar new feature no need to do yet.." (#52 stays out).
- Pending: tablet install (not connected), full suite and R8 build before a release.
