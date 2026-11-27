# Office renderer (experimental)

Offline renderer that lets Folio import Word (`.docx`) and PowerPoint (`.pptx`) files as notebooks. It is not an
editor: the file is laid out once, printed to a PDF, and the PDF imports like any other PDF (one picture per page or
slide).

How it runs on the device:

1. `OfficeRenderer.kt` opens an off-screen WebView on
   `https://appassets.androidplatform.net/assets/office/index.html?kind=docx|pptx` (`WebViewAssetLoader`). Every
   request outside the bundled assets and the input file gets an empty response, so nothing leaves the device.
2. `src/main.js` fetches the file from `./input/document`, renders it, loads every font the text uses, and calls
   `FolioOffice.done(json)` with the page size.
3. Android prints the WebView to a PDF (`android/print/PdfPrinter.kt`) and `NotebookFiles.importPdfPages` turns each
   page into a notebook page.

Engines:

- DOCX: [`docx-preview`](https://github.com/VolodymyrBaydalka/docxjs) (Apache-2.0). Pages follow Word's saved page
  breaks; fonts embedded in the file are used.
- PPTX: [`@pptx-editor.dev/core`](https://pptx-editor.dev) (Apache-2.0), read-only: `openPresentation` and
  `exportSlideSvg`, one SVG per slide, text shaped with HarfBuzz.
- Fonts: metric-compatible substitutes from `@docx-editor.dev/fonts` (OFL, GUST): Calibri → Carlito,
  Cambria → Caladea, Times New Roman → Liberation Serif, Arial/Helvetica → Liberation Sans,
  Courier New → Liberation Mono, Segoe UI → Selawik, Century Gothic → TeX Gyre Adventor.

The built files in `androidApp/src/main/assets/office/` are committed, so Gradle builds don't need Bun. After changing
anything here, rebuild them:

```sh
bun install
bun run build   # or, from the repository root: just build-office-renderer
```

`bun run build` runs Vite and copies the licences of the bundled code and fonts to `assets/office/licenses/`.

To try a file in a desktop browser, serve `assets/office/` with the file at `/input/document` relative to
`index.html` and open `index.html?kind=docx` (or `pptx`); the result is in `document.body.dataset.result`.
