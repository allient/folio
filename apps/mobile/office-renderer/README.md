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
- Other writing systems (Devanagari, Bengali, Thai…): the Android host lists fonts in `./fonts/index.json`
  (`[{ file, family, weight, style }]`, files at `./fonts/<file>`; see `OfficeFonts.kt`). `main.js` passes them to
  `openPresentation({ fonts })` as face records and declares them with `@font-face` for Word. A missing list means no
  extra fonts.
- `exportSlideSvg` gives each character its own `x`, and a browser draws separately positioned characters one by one,
  which breaks Indic, Thai, Hebrew and Arabic shaping (dotted circles, no conjuncts). `shapeRuns` keeps only the first
  `x` of runs in those scripts, so the browser shapes each run with the face the engine measured it with.

The built files in `androidApp/src/main/assets/office/` are committed, so Gradle builds don't need Bun. After changing
anything here, rebuild them:

```sh
bun install
bun run build   # or, from the repository root: just build-office-renderer
```

`bun run build` runs Vite and copies the licences of the bundled code and fonts to `assets/office/licenses/`.

Editable text (`?text=1`, `src/text-blocks.js`): after layout, the text is lifted off each printed page as blocks
(text with its line breaks as laid out, anchor, first baseline, line pitch and size as fractions of the page, alignment,
colour, bold/italic, and the ids of the font faces that drew it) and removed from the page, so the PDF keeps only the
design. Slides read the `exportSlideSvg` text frames (`g[data-pptx-text]`; rotated frames and gradient text stay in
the picture) with faces from `session.measurer.faces`; Word pages measure each paragraph's text grapheme by grapheme
(`Range`), keep reading order (right-to-left text isn't reversed) and make lifted paragraphs transparent (list
numbers drawn by `::before` stay in the picture). Each used font file goes to the host with `FolioOffice.face(id,
base64)` before `done(json)`, whose result adds `textPages` (blocks per printed page) and `faces`. Android builds
each notebook page from the picture on a locked "Page" layer and the blocks as `InkText` with those font files
(`NotebookFiles.importOfficePages`, `OfficeText.kt`).

To try a file in a desktop browser, serve `assets/office/` with the file at `/input/document` (and, optionally, fonts in
`/fonts/`) relative to `index.html` and open `index.html?kind=docx` (or `pptx`); the result is in `document.body.dataset.result`.
