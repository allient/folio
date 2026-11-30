Issue #9 follow-up: legacy Word/PowerPoint import, Open With for every importable file, finger swipe/zoom reliability.
Branch: fix/open-office-and-finger-gestures · Delivery: single-pr · Tests: `:shared:testAndroidHostTest`, `:androidApp:assembleDebug :androidApp:lintDebug`

## Specs
- S1 "do 1": support legacy `.doc` and `.ppt` (the binary formats) as notebook imports. Assumption: text only, like EPUB (one page flow per document, each slide starts a new page); formatting and images are left out.
- S2 "on 2 add import as notebook (PDF, Epub, Doc, pptx)": Folio appears in file managers' Open With for PDF, EPUB, DOC/DOCX and PPT/PPTX even when the file manager sends a generic type; the create-menu label lists the formats.
- S3 "analize and debug and fix the issue detected": finger swipe and zoom "unresponsive at times" (issue #9, Redmi Pad 2 + Redmi Smart Pen, 1.0.16).

## Tasks
- T1 S1 inline: `LegacyOffice.kt` (shared, CFB + Word 97 piece table + PowerPoint records) with host tests on real fixtures; wired into `NotebookViewModel.readImportedNotebook`. Status: done (5 host tests on real textutil.doc / PowerPoint .ppt fixtures). Not committed.
- T2 S2 inline: manifest filters (types + extension patterns for generic types), picker types, label in 7 languages ("PDF, EPUB, DOC/DOCX, PPT/PPTX"). Status: done; MNP1095 `cmd package query-activities` resolves Folio for octet-stream + .doc/.ppt/.pdf names, not for extension-less octet-stream. Not committed.
- T3 S3 inline: palm grace refreshed by every hover event; blocked gesture never recovers on second finger; page drags dropped while `pageTurning`. Status: code done (shared `PenProximity`, 4 tests; turn counter in NotebookEditor). Pending: on-device check with an active hover pen.

## Log
- L1 (2026-11-30) User: "do 1, on 2 add import as notebook (PDF, Epub, Doc, pptx). analize and debug and fix the issue detected"
- L2 Explorer findings for S3: hover ENTER/MOVE/EXIT all refresh `lastPenTime` (InkCanvasView.onHoverEvent, PdfPageReaderView.dispatchGenericMotionEvent, PressureFilteringWebView); a finger DOWN inside 700 ms blocks the whole gesture including a second finger; `NotebookEditor.onPageDrag` returns while `pageTurning`. No touch-size classification.
- L3 Checks: `:shared:testAndroidHostTest` 64 tests 0 failures; `:shared:compileKotlinIosSimulatorArm64`, `:androidApp:assembleDebug`, `:androidApp:lintDebug` 0 errors. Debug APK installed on MNP1095; UI import test blocked by the tablet's PIN lock.
- L4 Not done: two-finger gesture recovery after a blocked start (palms also give several pointers), FLAG_CANCELED page-drag reset. Nothing committed; the branch already held uncommitted Open With work in the same files.
