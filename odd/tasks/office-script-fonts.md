Office import renders every writing system: fonts for scripts the bundled renderer lacks (issue #9, Hindi slide).
Branch: fix/open-office-and-finger-gestures · Delivery: single-pr · Tests: `:shared:testAndroidHostTest`, `:androidApp:assembleDebug :androidApp:lintDebug`, headless Chrome render of `scratchpad/hindi/hindi.pptx`

## Specs
- S1 Issue #9 comment: "the font 😢 is not taking correctly" (Devanagari slide imported from .pptx shows dotted circles, broken conjuncts, overlapping lines). Hindi text in .docx/.pptx imports renders correctly.
- S2 "phone fonts first, then download, then the bundled Devanagari" (user: "yes"): the renderer gets fonts for the scripts the document uses, from (a) the phone's `/system/fonts`, (b) a font downloaded on demand when the phone lacks it, (c) a bundled Noto Sans Devanagari as the last backup.
- S3 "if import a docuemtn the app detected languages and text on docx and just doaload also fonton demand": detect the scripts in the document's text at import; download only missing fonts. Free fonts only (Noto, OFL).
- S4 Offline: import still completes with the fonts available; nothing about the document leaves the device. Privacy policy names the font download.

## Tasks
- T1 S1-S2a,S2c inline: renderer accepts host fonts (`./fonts/index.json` → `createFontSource` → `openPresentation({ fonts })`, plus `@font-face` for docx); Android detects scripts (shared, pure) and serves matching system fonts, else the bundled Devanagari. Status: done. Headless Chrome before/after (`scratchpad/hindi/before.png`, `after.png`); MNP1095 import of `folio-hindi-test.pptx` renders shaped Devanagari.
- T2 S2b,S3,S4 inline: on-demand download through Android Downloadable Fonts (Google Play services) for scripts the phone lacks; privacy policy, About text (7 languages) and docs. Status: done; `missingFontDownloadsFromGoogleFonts` ran (not skipped) on the MNP1095. Not done: an in-app notice when a script has no font offline (the import completes; text uses the system fallback).

## Log
- L1 (2026-11-30) User: "yes" to: phone fonts first → download if missing → bundled Devanagari as last backup.
- L2 Reproduced in headless Chrome with the current bundle (`scratchpad/hindi/before.png`): dotted circles and broken conjuncts, same as the issue. Cause: `@pptx-editor.dev/core` shapes with HarfBuzz over its own faces only (bundled Latin substitutes + Noto Arabic/Math/Symbols/Emoji); no Devanagari face. Its per-character fallback (`fallbackFace`) tries every loaded face, so one added face covers every run whatever font it names.
- L3 Second cause found: `exportSlideSvg` writes one `x` per character; the browser draws separately positioned characters one by one, so marks detach even with the right font. Fix: `shapeRuns` keeps the first `x` of runs in shaped scripts. `openPresentation({ fonts })` takes face records `{ family, bold, italic, bytes, origin }`, not the editor's `FontSource`.
- L4 Checks: `:shared:testAndroidHostTest` 67 tests 0 failures; `:androidApp:assembleDebug :androidApp:lintDebug` 0 errors; `OfficeImportTest` 7/7 on MNP1095 (incl. Hindi offline render, Latin needs no fonts, Google Fonts download).
- L5 (2026-11-30) User: "no need ios compile" / "just android".
