Imported documents keep their page orientation: a landscape PowerPoint, Word or PDF file becomes a notebook with wide pages.
Branch: feature/landscape-pages · Delivery: single-pr · Tests: `:androidApp:assembleDebug :androidApp:lintDebug`, `NotebookStorageTest`, `NotebookFilesTest`, `OfficeImportTest` on MNP1095 (Android only)

## Specs
- S1 Issue #7 comment: "suggestion: orientation option when opening a ppt (landscape/ portrait). currently it is opened in portrait only."
- S2 User: "add thsi feature. to deetct orientation of docuemnta and impota based on that or ask to user". Chosen: detect it, no extra question. The first page decides: a landscape first page makes every page of the notebook that shape; other pages are fitted inside it.
- S3 Assumption: wide pages behave like normal pages everywhere they appear (editor in portrait and landscape, Scroll layout, page turn, thumbnails, library tile, PDF/PNG export, `.folio` export/import, new pages added later). Pen and highlighter strokes keep their round shape on a wide page.
- S4 Assumption: existing notebooks and portrait imports are unchanged (old ink renders the same); older app versions open a wide notebook as a normal portrait one (the page picture is stretched there, nothing is lost).

## Tasks
- T1 S1-S4 inline: `Notebook.pageAspect` (height/width, 0 = the device's portrait page; JSON `pageAspect`, written only when set); `importPdfPages` sets it from a landscape first page and fills the page; editor, Scroll layout and snapshots use it; ink units follow it (`JetpackInkEngine.heightUnits`, `NaturalMediaRenderer`, `FrontBufferedInkController`); thumbnails, library tile and export follow it; schema and docs. Risk: item 1 (persisted notebook format, new optional field), item 6 (ink rendering on wide pages has no automated check). Status: done (inline); checks in L4.

## Log
- L1 (2026-12-01) User forwarded issue #7: "Well that's called perfection. Fonts are perfect now. Thank you so much for this. suggestion: orientation option when opening a ppt (landscape/ portrait). currently it is opened in portrait only."
- L2 (2026-12-01) User: "add thsi feature. to deetct orientation of docuemnta and impota based on that or ask to user".
- L3 Map: page shape lives only in editor preferences (`page-aspect-portrait`); ink uses a fixed 600×960 unit page scaled non-uniformly (`JetpackInkEngine`), so a wide page needs its own height units or strokes flatten; imports, export and thumbnails assume 1200×1920.
- L4 Checks: `:androidApp:assembleDebug :androidApp:assembleDebugAndroidTest :androidApp:lintDebug` 0 errors; NotebookStorageTest + NotebookFilesTest + OfficeImportTest 39 tests, 0 failures, 1 skipped (Google Fonts download) on the Tab_API33 emulator (MNP1095 disconnected). New tests: `widePageShapeIsSavedAndPortraitNotebooksWriteNone`, `landscapePdfBecomesWidePagesThatItsPagesFill`, `portraitPdfKeepsPortraitPages`, `pptxImportsOnePicturePerSlide` now expects 9:16 pages. RED not observed: tests were written after the code. On screen (emulator): a 16:9 .pptx imports as wide pages filling the screen in landscape, full width and centred in portrait; a drawn circle has even thickness; page manager cards and the library tile show the wide page.
