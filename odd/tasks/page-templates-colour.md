Your own page template and page colour (GitHub issue #19).
Branch: feature/page-templates-colour · Delivery: one commit per feature, no push/merge/tag/version bump · Tests: `./gradlew :androidApp:assembleDebug :androidApp:lintDebug :shared:testAndroidHostTest`, `ANDROID_SERIAL=emulator-5554 ./gradlew :androidApp:connectedDebugAndroidTest -PversionCode=99`.

## Specs
- S1 "Your own template (simple version): choose a PDF page or an image, it becomes a locked background layer you write on; new pages added after such a page copy it. Reuse the existing locked "Page" layer approach used by Office/PDF imports. NO stored format change. Not a saved template library. Imported files are untrusted: reuse the existing import validation and size limits."
- S2 "Page colour: notebook pages can be a colour (offer a small set matching the infinite canvas: white, beige, dark), per page, shown on screen, thumbnails, PNG/PDF export. Optional field written only when set, so old notes are unchanged byte for byte. Must round-trip through storage, `PageJson` (byte-identical to the other writer; see PageJsonTest), .folio backup/restore, duplicate/insert page, and the schema. Dark paper needs readable ruling and default ink (do not rewrite existing strokes). Note that older app versions drop the field on re-save; say so in docs."
- S3 Change detection of `saveChanges` is not weakened; new page fields count as content.

## Tasks
- T1 S1, S3 inline: done; evidence in L2
- T2 S2, S3 inline: done; evidence in L3

## Log
- L1 User approved the plan quoted in S1 and S2; "Test first where a RED is possible. Check visually on emulator-5554 at tablet and phone width". A physical tablet is connected: never touch it.
- L2 (T1) `OwnTemplateTest` (6 cases) written before the code (RED by missing functions, not run), then passed with `PageTemplateTest` and `NotebookFilesTest`. Checked on emulator-5554: tablet (choose PDF page 2, add page copies it) and phone-width sheet.
- L3 (T2) `PageColourTest` and `PagePaperTest` written before the code (RED by missing field, not run). Checked on emulator-5554: phone-width sheet and dark page written on; tablet page, new page and page manager thumbnails. Decisions: near-black = every channel at most 0x60; key `paperColor`; existing ink never rewritten.
- L4 Final: assembleDebug, lintDebug (0 errors), testAndroidHostTest (80, 0 failures) and 300 device tests (0 failures, 1 skipped) on emulator-5554. A first full run had 31 UiAutomation 'not connected' failures while an Argent session was open on the emulator; it passed after that session was stopped. T1 is commit 9c239c8; T2 is the commit holding this line.
- L5 Review fixes (from the coordinator): ink is lightened only for the default inks `#232927`/`#252525` and only where the stroke, shape or text starts on bare paper (pictures incl. the template, sticky notes, tables, cards, light filled shapes are surfaces); black stays black. A1 the template picture is marked by `z = -1000` and only it is removed, replaced or copied. A2 "All pages" asks before removing own templates. A3 pages with an import-fitted full-page picture take no template and are counted. A4 no 11th layer. RED first: 6 of 24 cases in `DarkPaperInkTest`, `OwnTemplateTest` failed and `PagePaperTest` (host) failed before the code.
- L6 Full run after L5 on emulator-5554 only: assembleDebug, lintDebug (0 errors), testAndroidHostTest 80/0, device tests 311 run, 0 failures, 1 skipped.
