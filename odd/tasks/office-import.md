# Import Word and PowerPoint files as notebooks (experiment)

Objective: import `.docx` and `.pptx` files as notebooks (one picture per page or slide, written over like an imported PDF), rendered fully offline on the device. Experimental: prove quality before shipping.
Branch: `experiment/office-import-trial` (worktree `../folio-office`, from `experiment/office-import`). Delivery: single experiment branch, no release. Test runner: `./gradlew :androidApp:assembleDebug :androidApp:lintDebug`, device tests on `XCD1101AC825907421`.

## Specs

- S1: "allow this formats to import as notebooks not convert folio in power poitn or docx editor" — `.docx` and `.pptx` import as notebooks through the existing PDF-as-notebook path; no editing of Office files.
- S2: "crea a new branch for this experiemntal feature tahta allows import docx and pptx into notebooks" — experimental, on its own branch.
- S3 (from issue #7, the reporter): "please keep it in is fonts" — common Office fonts must look right: metric-compatible substitutes from `@docx-editor.dev/fonts` (Carlito for Calibri, Caladea for Cambria, Liberation for Times New Roman/Arial/Courier New, Selawik for Segoe UI, TeX Gyre Adventor for Century Gothic), plus fonts embedded in the file.
- S4 (product rule): content never leaves the device — rendering runs offline in a WebView with bundled assets, no network requests.
- S5 (assumption): same limits as PDF-as-notebook (1 GiB, free-storage check, page cap `NotebookFiles.MAX_PDF_PAGES`).

## Tasks

| ID | Specs | Route | Status | Commit |
|---|---|---|---|---|
| T1 | S1, S3, S4 | delegated (context backstop) | done (device tests green) | f3b2474 |
| T2 | S1, S3, S4 | delegated (context backstop) | done (device tests green) | f3b2474 |
| T3 | S1, S5 | inline | pending | |

- T1: Offline renderer bundle (Bun/Vite build to `androidApp/src/main/assets/office/`): DOCX via `docx-preview` (Apache-2.0) with `@docx-editor.dev/fonts` faces mapped by `@font-face`; WebView renders a picked file and Android prints it to PDF (`WebView.createPrintDocumentAdapter`), then `NotebookFiles.importPdfPages`. Proof with real `.docx` files on the tablet.
- T2: PPTX with the same pipeline: evaluate `@pptx-editor.dev/core` (Apache-2.0, uses the same fonts) vs `@aiden0z/pptx-renderer` (Apache-2.0, pulls echarts); pick one; one slide per page.
- T3: Entry point (+ → Import as notebook accepts `.docx`/`.pptx`), errors, docs, About licences (OFL/GUST/CC-BY fonts).

## Log

- L1 (2026-11-26, user): "right now there is a way to import a pdf as a notebook . is tehre a way we can do the same here allow this formats to import as notebooks not convert folio in power poitn or docx editor"
- L2 (2026-11-26, user): "crea a new branch for this experiemntal feature tahta allows import docx and pptx into notebooks"
- L3: Licences (npm): docx-preview 0.4.1 Apache-2.0; @aiden0z/pptx-renderer 1.4.0 Apache-2.0 (echarts dep); @pptx-editor.dev/core 0.8.0 Apache-2.0 (depends on @docx-editor.dev/fonts); @docx-editor.dev/fonts 2.41.0 Apache-2.0 AND OFL-1.1 AND CC-BY-4.0 AND GUST; pptxviewjs 1.1.9 MIT. docx-editor/pptx-editor Pro ($500/mo) gates their PDF export; we print with Android's WebView instead, so Pro is not needed.
- L4 (T1+T2, f3b2474): renderer in `apps/mobile/office-renderer` (Vite) builds to `androidApp/src/main/assets/office` (15 MB, committed). DOCX: docx-preview, follows Word's saved page breaks, embedded fonts on, `@font-face` maps Office families to the `@docx-editor.dev/fonts` substitutes. PPTX: `@pptx-editor.dev/core` read-only (`openPresentation` + `exportSlideSvg`), chosen over `@aiden0z/pptx-renderer` because it shapes text with HarfBuzz against the same substitute fonts and needs no echarts; it pulls the fonts package's fallback faces (emoji, math, symbols, Arabic, ~5 MB). `OfficeRenderer.kt` loads it off screen through `WebViewAssetLoader`, refuses every other request, prints with `android/print/PdfPrinter.kt`, then `NotebookFiles.importOfficePages` → `importPdfPages`. Library "Import as notebook" picker accepts .docx/.pptx. Evidence: RED (test did not compile without `importOfficePages`/`OfficeRenderer`) → GREEN: `OfficeImportTest` 4/4 and `NotebookFilesTest` 8/8 on XCD1101AC825907421; lint 0 errors; `assembleRelease` OK (PdfPrinter kept in `android.print`). Debug APK 140,118,359 → 150,614,241 bytes. Gaps: docx pages that overflow (no saved page breaks) continue on extra printed pages without top margin; mixed page sizes print at the first page's size; the too-many-pages message suggests opening as a book; editor "From PDF" insert does not take Office files yet (T3).
