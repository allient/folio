---
title: Pages, page turning and PDF/EPUB import
description: How notebook pages are added, turned and deleted in Folio, and how a PDF or EPUB becomes a notebook.
---

Adding and moving between pages should need no menu. This page describes what the editor does and where the code lives.

## Turning and adding pages

In **Single Page** layout the page follows your finger.

- **Swipe left or right** to turn the page. The next or previous page slides in beside it with a grey gutter and a thin edge line, so the page limits are easy to see. A short fast flick also turns the page.
- **On the last page**, swipe left. The new blank page slides in from the right with a **Swipe to add page** hint; past about a quarter of the screen it changes to **Release to add page** with a vibration. Let go and the same page finishes sliding in. Let go early and the page springs back.
- **With "Write with finger" on**, one finger writes, so use **two fingers** to swipe. With it off, one finger swipes.
- **The `+` button** in the top bar replaces the `›` arrow on the last page and adds a page at the end.
- **Page+** shows each paper (Blank, Ruled, Grid, Daily planner) as a card with a preview.

Writing never adds pages on its own.

How it works: `InkCanvasView.onPageDrag` reports the horizontal drag in screen coordinates (the page view itself moves, so local coordinates cannot measure it). `NotebookEditor` shifts the canvas with an `Animatable`, shows the neighbour from a full-quality snapshot (`PageSnapshots.kt`, same renderer, ink engine and image size as the real canvas, so nothing changes when the real page lands) and warms the shared image cache so the landing page never flashes blank.

## New note

**+ → New notebook** and **+ → New infinite canvas** are two separate flows.

**New notebook (pages)** opens one sheet. At the top, a live preview of the first page and the name. Under it, one row of selects: **paper colour** (white, beige, dark gray), **size** (A3, A4, A5, B3, B4, B5) and **orientation**. They sit in one slim flat bar, a faint band with hairlines above and below: plain text triggers (swatch or page icon, the choice, a small triangle that turns over while open). One tap opens the menu with a check on the current choice. The touch targets are 48 dp tall; the bar scrolls sideways only if it cannot fit. Below, tabs over a grid of templates: Recommended, General, Learn, Planner, Write and Work and Art. The preview and every thumbnail follow the colour and the shape. **Create** is pinned in the header; on a phone the grid is two columns and the sheet scrolls.

Nothing new is stored. Vertical is the device's own portrait page (`Notebook.pageAspect` 0); horizontal is a wide page whose shape is the size's short side over its long side (`NewNotePage`), the same field a landscape PDF import sets. The sizes of one series share a proportion (A3 to A5 are all 1:1.414), so on screen they differ by label and millimetres, not by shape: the page is always as wide as the display allows. The colour is the page's `paperColor`, as described under Page colour.

**New infinite canvas** has its own sheet, built from the same frame as the notebook one (`SheetScaffold`: header, a page-shaped preview tile, the name and a one-line caption, the flat bar, a tab row with one tab, **Paper**, and the centred grid, all at the same positions): a live preview of the paper and the name, a flat bar with **paper colour** (white, beige, dark gray), **spacing** (1 to 8, hidden on blank paper) and **Opens at** (the zoom every canvas opens at, 1% to 500%), and a centred grid of the paper patterns (blank, graph, wide grid, line, dot, sheet) drawn with the chosen colour and spacing. It never shows page size, orientation, page templates or your own templates. The choice is the paper's own template string (`inf-<pattern>:<colour>:<spacing>`), so nothing new is stored and the editor's paper controls agree with it.

**Custom tab:** the first shelf holds your own templates. The dashed **Add your own** tile opens a sheet: **Camera**, **Gallery**, **PDF page** or **Cancel**.

- **Camera and Gallery** open an edit step: the picture full screen with a crop frame in the proportion of the page of the size and orientation you had chosen. Drag the frame to place it, pinch (or drag its corner) to resize, switch it between vertical and horizontal, then tick to keep it. The result is a page-shaped picture (1200 x 1920 vertical, 1920 wide horizontal) that fills the whole page: no paper colour shows behind it. A picture goes through the same checks as inserting an image in the editor (20 MB, a real picture); a camera photo is deleted from the cache once used.
- **PDF page** opens the system file picker, then a grid of every page (thumbnails are drawn one at a time on a worker, only for pages on screen). Tap pages to select them, **Select all** or **Clear**, then **Import n**: each chosen page becomes its own template, in page order, fitted on a white page of its own orientation (a landscape PDF page makes a horizontal template). The PDF import limits apply (1 GB, free storage, 500 pages), and a corrupt or encrypted file is refused with the usual message.
- The shelf lists the templates of the orientation chosen in the bar: with Vertical only vertical ones, with Horizontal only horizontal ones, newest first, all in the same tile size and columns after the **Add your own** tile. With none of that orientation it shows only that tile. Adding a template of the other orientation saves it and switches the bar to it, so it shows at once. A chosen template of the other orientation is dropped when you change the orientation.

The library is a folder, `files/media/custom-templates` (inside `media` so thumbnails can load it), with one picture file per template. It is not in the notebook format and not in backups; the copy inside each note is. `CustomTemplates.kt` keeps it; `TemplateCropDialog.kt` is the edit step, `PdfTemplatePicker.kt` the page chooser (`NotebookFiles.PdfSession` draws the pages), and `PdfPageDialog.kt` the single-page chooser the editor uses.

Code: `NewNoteSheet.kt` (sheet), `NewNotePage.kt` (sizes, shapes, tabs), `NotebookTemplateCatalog.kt` (shelves), `CustomTemplates.kt` (library).

## Built-in templates

51 templates on seven shelves. Recommended picks from the others; **General** holds blank, ruled, margin ruled, wide ruled, grids, dots, graph and hexagonal paper; **Learn**: Cornell (ruled and square), lecture, reading log and journal, revision, vocabulary, lab report, math grid, error book, class schedule; **Planner**: to-do, daily to-do, daily, time blocking, weekly, monthly, yearly, habit tracker, priority matrix, task planner, time matrix; **Write**: English practice, legal ruled, essay paper, field grid, four-line writing; **Work**: meeting notes, meeting minutes, project planner, Kanban, SWOT; **Art**: isometric, music staff, guitar tab, storyboard, comic panels, mind map, sketch page, football pitch, basketball court, tennis court.

The ids are stored in the page's `template` field and never change. The newer ones (`PaperTemplates.kt`: `cornell-square`, `reading-journal`, `error-book`, `class-schedule`, `yearly`, `task-planner`, `time-matrix`, `legal-ruled`, `essay`, `field-grid`, `four-line`, `meeting-minutes`, `swot`, `guitar-tab`, `court-football`, `court-basketball`, `court-tennis`) are drawn from lines and boxes, with no printed words, so they need no translation and no font. They use the same renderer as the editor, thumbnails, PNG and PDF export, and draw light lines on dark paper. **A version of Folio that does not know an id draws plain ruled paper.** The three old `custom-grid`, `custom-ruled` and `custom-dots` ids still draw but are no longer listed.

## Templates in the editor

The **Template** tool opens a dialog in the language of the New note sheet. A flat bar holds **paper colour** and **applies to** (**Current page** or **All pages**); under it are the tabs **Custom**, **Recent**, **General**, **Learn**, **Planner**, **Write**, **Work** and **Art**, and a centred grid of tiles (four columns on a tablet, three on a phone) where only the grid scrolls. A built-in tile applies at once and closes the dialog; with **All pages**, if some pages have their own template picture, it asks first because that cannot be undone.

**Custom** lists every template of your library (see New note), whatever their orientation: tiles keep their own proportion, wide ones as wide as a tall one's column, top-aligned. **Add your own** starts the same Camera / Gallery / PDF flow as the New note sheet (crop step, page chooser) and the new template appears in the grid; a trash button deletes one after a confirmation. Choosing one puts a copy of it behind the current page, or all pages, on a locked layer named **Page**, so writing and erasing never touch it; the page that already has one shows it as chosen (for pages made after this version). **Remove your template** takes only that picture away (with **All pages** it asks first). A page that is an imported PDF, Word or PowerPoint page (a picture that fills it would hide the template) or already has 10 layers is left unchanged, and Folio says how many pages were.

Pages added next to such a page (the top-bar **+**, a swipe past the end, **Insert before/after**) copy the picture, and **Duplicate** does too. Picking a built-in template takes only that picture away. The picture is the one on the layer with the stacking value `-1000`; anything else you put on that layer stays. The notebook format is unchanged: the layer is an ordinary one with the id `template-page`, which is what makes new pages repeat it (an imported document's own **Page** layer is not repeated). The file goes through the same checks as inserting an image (20 MB) or importing a PDF (1 GB, free storage, at most 500 pages).

## Page colour

**Template →** the paper colour in the bar makes the current page, or all pages, white, beige or dark gray (the infinite canvas's colours). It shows on screen, in thumbnails and in PNG and PDF exports; new, inserted and duplicated pages keep it. Ruled templates draw lighter lines on dark paper. On a dark page, only the app's default dark ink (the default pens' and the default shape and text colour, `#232927` and `#252525`) is written light, and only where the stroke, shape or text starts on bare paper: over a picture (the template and imported page pictures included), a sticky note, a table or a link card it stays dark. Any colour you pick, black included, is kept as it is; the pencils' graphite greys are not converted, so they are faint on dark paper. The pen bar still shows the pen's own colour. Nothing already on the page is changed, so dark ink written before a page turned dark stays dark, and light ink stays light if the page turns white again. Table header fills and borders keep their colours.

The colour is stored as the page's optional `paperColor` (`beige` or `dark`), only when set, so other notes are unchanged. **Older versions of Folio ignore it and drop it when they save the note**: the page turns white there, and light ink written on dark paper is then hard to see.

## Page manager

Open it from the page counter. Cards are small (about four per row on a tablet). **Select** (or a long press on a page) switches to selection mode: tick pages, **Select all**, then **Delete** after a confirmation. A notebook always keeps at least one page.

**Reorder:** drag the six dots on a page (top-left of a card in the grid, left of a row in the list); the pages scroll near the top and bottom edges, and the new order is saved when you let go. **Move earlier / Move later** do the same from the page's ⋯ menu, which also has **Insert page before** and **Insert page after** (same paper as that page). Grips are hidden while selecting. PDF books are not affected.

A long notebook has a handle on the right of the grid and the list: it appears while the pages move, dragging it jumps through them and shows "page / total", and it fades when left alone. The same handle is in the continuous scroll layout of notebooks and PDF books.

## Drag images in from another app

With Folio and another app in split screen, long-press an image in the other app (Google Images in Chrome, Photos, Files) and drop it on a notebook page. It lands where you let go, at half the page width with its own proportions, and is selected right away so you can move, resize or rotate it. The drop goes through the same import as **Insert → Image**, so Folio keeps its own copy and Undo works. Drops are refused on a hidden or locked layer, and an app that drags only a link (no image file) is ignored. The PDF reader doesn't take drops yet.

In split screen a page keeps the shape it has full screen and scrolls (two fingers, the Pan tool, or one finger with finger drawing off) instead of being squashed into the smaller window.

![Chrome and Folio in split screen: a cat photo dragged from Google Images onto a notebook page](../../apps/docs/src/assets/screenshots/drag-and-drop.png)

Code: `InkCanvasView.handleImageDrag` (drop target), `NotebookViewModel.mergeEditorImport` (placement), `ViewUtils.isReducedWindow` and `InkCanvasView.documentAspect` (page shape in split screen).

## Import a PDF, EPUB, Word or PowerPoint file as a notebook

**+ → Import as notebook** (PDF, EPUB, Word, PowerPoint) bypasses the reader.

| | PDF | EPUB |
|---|---|---|
| Result | One notebook page per PDF page, shown as a picture you write over | Pages of typed text; each chapter starts a new page |
| Kept | The page exactly as rendered (up to 1200×1920 px; 1920 px wide for landscape pages) | Text only, in a reading font |
| Left out | Selectable text and search | Images, fonts and layout |
| Limits | 1–500 pages (a longer PDF gets a message suggesting it be imported as a book), up to 1 GB with a free-storage check | DRM books are rejected; at most 600 pages; up to 1 GB |

**Page orientation:** the first page decides the notebook's page shape. A portrait document makes normal pages; a landscape one (a slide deck, a landscape PDF) makes a notebook of **wide pages** with the document's own shape (`Notebook.pageAspect`, set by `NotebookFiles.importPdfPages`), which each page fills. Other pages are fitted inside that shape, and pages added later (blank pages, **Insert PDF**) take it too. Wide pages are shown across the screen in portrait (centred, on the grey desk) and as large as fits in landscape; thumbnails, page-turn previews and PDF/PNG export (1920 px wide) keep the shape. Ink on a wide page uses the page's own height in ink units (`JetpackInkEngine.heightUnits`), so pen tips stay round.

**Word (.docx) and PowerPoint (.pptx), experimental:** Folio first asks how to import (`OfficeImportDialog`, tags `office-import-editable`, `office-import-static`, `office-import-cancel`): **Picture** (exact copy) makes each page or slide one picture with its text, like a PDF; **Editable text** (below) keeps the design and makes the text editable. A narrow centred sheet: two stacked option cards (icon, name, two-word hint), Picture first and selected by default, then a full-width Import button (`office-import-confirm`) and Cancel. Cancel imports nothing; the font question, if any, comes after this choice. A PowerPoint file (.pptx) also offers **Portrait** or **Landscape** radio buttons below the cards (`office-import-portrait`, `office-import-landscape`), starting at the file's own orientation (`NotebookFiles.pptxIsLandscape`, the slide size in `ppt/presentation.xml`; no choice is shown if it cannot be read). Portrait puts each slide across a normal notebook page, centred, with room to write above and below; Landscape makes wide pages. The choice is not stored beyond the notebook's usual `pageAspect`. Word and legacy .ppt files are not asked. With **Editable text**, each page or slide keeps its exact design and its text stays editable. The file is rendered on the device in an offline WebView (`OfficeRenderer`, bundled in `assets/office`); the renderer lifts the text off every page (`office-renderer/src/text-blocks.js`) and prints only the design to a PDF, so nothing is uploaded. Each notebook page gets three layers: **Page** (the design picture, locked), **Text** (one editable text block per text box or paragraph, at its original position, size, colour, bold/italic and alignment, with the line breaks as laid out) and **Layer 1** for writing, which is where the pen starts (`startLayer`). Text blocks draw with the document's own fonts: the renderer's metric-compatible substitutes (Carlito for Calibri, Liberation for Arial and Times…), fonts embedded in the file and the Noto fonts for other scripts are copied into the notebook's media as `font-<sha256>.ttf` (`InkText.fontFiles`, carried by `.folio` exports), so lines break as in the original. Rotated text boxes, gradient-filled text, charts, SmartArt and list numbers stay in the picture; EMF images may show as placeholders. If the renderer's page count doesn't match the PDF, the file imports as pictures with the text in them.

**Writing systems the bundled fonts lack** (Hindi and the other Indic scripts, Thai, Hebrew, Armenian, Georgian, Ethiopic, Khmer, Lao, Myanmar, Sinhala, Tibetan; issue #9): before rendering, `OfficeFonts` scans the file's XML for those scripts (shared `writingSystemsIn`) and hands the renderer one Noto font per script: the phone's own (`/system/fonts`), else a download through Android's Downloadable Fonts (Google Play services fetches the free Noto font from Google Fonts and caches it; only the font name is sent), else the bundled Noto Sans Devanagari (`assets/fonts`). The download asks first: when a script has neither a phone font nor a bundled one (`OfficeFonts.downloadsNeeded`; Devanagari always has the bundled one), the import waits on a **Download fonts?** dialog naming the scripts (`FontDownloadDialog`, tags `font-download-dialog`, `font-download-accept`, `font-download-decline`). **Download** imports with the download allowed, **Import without** imports with the fonts the phone has, and dismissing the dialog cancels the import. The renderer serves them at `./fonts/` and passes them to the slide engine (`openPresentation({ fonts })`) and to Word layout (`@font-face`). Offline, a script with no font still imports, with that text drawn by the system fallback. Chinese, Japanese and Korean are not handled (their fonts are 15–25 MB).

**Legacy Word (.doc) and PowerPoint (.ppt) 97–2003:** imported as typed-text pages, like an EPUB: the text is read on the device without any library (shared `LegacyOffice.kt`: the OLE compound file, Word's piece table, PowerPoint's slide text atoms through the persist directory), and each slide starts a new page. Formatting, pictures and charts are left out; password-protected files and Word 95 or older are rejected with a message.

**Open with:** choosing Folio for a PDF or EPUB in a file manager opens it in the reader; a `.docx`, `.pptx`, `.doc` or `.ppt` is imported as a new notebook (`MainActivity.openViewIntent`). File managers that send a generic type (`application/octet-stream`, `application/zip`) still list Folio: a second intent filter matches the file name, and `openViewIntent` reads the display name to choose reader or notebook. **Share:** Folio is also in the share sheet for PDF, EPUB, Word and PowerPoint files (`ACTION_SEND`, `ACTION_SEND_MULTIPLE` with `EXTRA_STREAM`; only these types, never `*/*`), so a file in Telegram, WhatsApp, Gmail or a file manager can be shared to Folio: Word and PowerPoint become notebooks (after the import choice), PDF and EPUB open in the reader, several files import one by one. Telegram's "open" link (`content://org.telegram.messenger.provider/…/Telegram Documents/<name>`) carries the file name, so it matches the Open with filters even with a generic type.

The EPUB conversion reads the spine, turns each document into paragraphs (`epubParagraphs`), wraps them with Android's `StaticLayout` and fills pages (`paginateChapterLines`). The two pure helpers live in `shared/commonMain` with tests. EPUBs stay readable in the reader, where you can highlight and annotate them.
