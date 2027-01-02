---
title: "PDF and EPUB reader"
description: "How Folio’s PDF and EPUB reader works: rendering, highlights and margin notes, search, OCR, bookmarks and export."
---

Android now has a Library for books and PDFs alongside notebooks. Books can be organized in the
same folders used by Knotes notebooks, and importing while a folder is selected files the new book
there. Book cards show a two-line title limit and reading percentage. Imported PDF files remain PDFs;
EPUB files are opened with Readium. Importing inside a notebook deliberately retains the existing
PDF-to-notebook-page conversion workflow. Older rasterized PDF imports cannot recover their original
text: reimport the original file into Books & PDFs.

## Engines and storage

- PDFium Android 2.0.3: native page rendering, selection geometry, text search. Visible page bitmaps are
  loaded on demand for single pages, vertical scrolling or two-page spreads, capped at 2560px wide and 4096px tall. Native documents/pages/text handles are closed.
- Readium Kotlin 3.4.0: established EPUB navigator, publication parsing, locator anchors, decoration
  highlights, table of contents, chapter search, reflow and reader preferences.
- PDFBox Android 2.0.27.0: background PDF annotation export only. Original text/vector content is retained;
  highlight, underline, ink and text comments are standard PDF annotations, not painted screenshots.
- ML Kit bundled Latin recognition 16.0.1: explicit on-device recognition of scanned PDF pages.
  OCR word boxes are bounded in memory to three pages; saved highlight geometry persists independently.
- Existing SQLite infrastructure: separate versioned reader database with WAL, indexed annotation rows,
  foreign keys and atomic writes. A process-wide ordered queue allows accepted writes to finish after
  an Activity closes. Room has not been added as an unused dependency or forced migration.
- Shared Kotlin document/annotation presentation models live in `apps/mobile/shared/.../reader`.

Originals are copied into private app storage with SHA-256 identities. Duplicate imports reuse the
library record. Import limits: 1 GiB per original (with a free-storage check before copying); Import as notebook uses the same 1 GiB limit and storage check (`NotebookFiles.copyForImport`); EPUB archive limits: 20,000 entries, 64 MiB per
resource and 512 MiB expanded. EPUB path traversal is rejected. Reader documents and annotations
influence the automatic backup signature. Library backups keep reader titles, content hashes, source URI
references, Knotes folder assignments, reading positions, bookmarks and annotations, but never
include PDF/EPUB bytes or covers. Restored books appear as unavailable until their original is
reimported; a matching content hash reconnects it to saved annotations, folder and progress.

### Memory and speed with heavy annotation

A book can hold thousands of ink strokes, each stored as one annotation row whose anchor is a JSON string with every point. To keep the reader fast and inside the heap:

- `ReaderAnnotation.page` is read once from the anchor text; nothing parses an anchor as JSON to find its page.
- `ReaderViewModel` updates its annotation list in memory after a save or removal, and saving the reading position does not re-read the book's annotations.
- When a page opens, `PdfReaderSession.projectAll` maps all of its marks with one page open and one transform, `JetpackInkEngine.prepare` builds each stroke's native object on a worker, and the page image is shown together with its marks.
- The reader loads the notebook library (for study mode) only when it is used.
- An `OutOfMemoryError` while rendering a page or opening a book is shown as a message and keeps the notes untouched.

## Features

- Open a folder’s options → **Edit folder** → **Mosaic**, then save. This general folder style shows a 2×2 mosaic of up to four recent items: All mixes notebook pages, canvases and book covers; Notes, Canvas and Books show their matching types. The editor previews the actual items, or sample tiles before items are added. Empty folders retain their artwork; deleted items are excluded. The style is saved per folder and works in grid and list views.
- PDF/EPUB filtering, clearable title/author search, shared folder organization, covers, and cover-level reading progress.
- PDF page navigation by horizontal swipe, page arrows, or page jump; pinch zoom and pan, text-range selection, highlights and underlines. Swipes only turn pages in Read mode at normal zoom so selection, ink, and zoomed panning retain their gestures.
- PDF/EPUB Contents uses chapter titles and nested, expandable subchapters when provided by the document. PDF outline destinations drive page navigation and the footer chapter label. PDFs without an outline explicitly fall back to page browsing. Tap outside Contents to dismiss it.
- Browser-style open-book tabs appear with the reader controls; **More → Show book tabs** saves their visibility preference. The pinned "N ▾" button opens a drop-down with Hide tab bar, Close other tabs and every open book (switch, or close from its "⋯" menu). Tabs remember opened books, switch without returning to the library, and can be closed without deleting a book. Reading positions and annotations remain saved.
- Gestures has two groups. **Reading**: tap zones, tapping to turn pages, swiping, pinch zoom and holding a word (PDF), the swipe up from the bottom, hiding the system bars, and Back. **Writing** (PDF): write with finger, taps with two and three fingers, straight highlighter, hiding the bar and the pen buttons. A tap in the middle always shows the controls; with Back off, Back opens Gestures instead of closing the book.
- PDF display adjustments: Embolden and Sharpen Img (0–5), Watermark Bleaching and Dark Color Enhancement (0–100), and Image Smoothing. Adjustments are saved on the device, processed on workers, and do not change originals, OCR text or exports. Reset restores neutral display settings.
- The reading footer shows local time, battery percentage, chapter when available, and page/progress position instead of the full book title. It updates with system time and battery broadcasts while visible.
- Selection actions use a compact two-row icon toolbar anchored near the selected text, above when space permits and below otherwise, clamped within screen margins: mark styles and remove above; copy, note, translate, web, listen, in-book search, dictionary, card and link below. PDFs and EPUBs have the same ones.
- PDF ink, notes at a location, bookmarks, annotation list, editing/deleting note comments.
- EPUB selection menu for highlights/notes, persistent locator-based decorations and bookmarks.
- EPUB font size, line spacing, continuous/paged reading, light/sepia/dark themes.
- EPUB page turns by horizontal swipe in paged mode, with arrows retained as an accessible alternative; continuous mode remains vertically scrollable.
- Study view splits reading from the full Knotes notebook editor. It creates a saved notebook for the current book and seeds its page with the book title, page/progress reference, and selected passage when available.
- Search within a document with cancellable queries and bounded result lists.
- **Listen** in the bar for PDF and EPUB with the device's offline voices ([details](/features/scan-listen-and-transcribe/)).
- Markdown note export and annotated PDF sharing.
- Android Open With handling for PDF/EPUB content URIs (Word and PowerPoint files from Open With, including legacy .doc/.ppt, become notebooks instead).

## Verification

Build: `./gradlew :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest :shared:testAndroidHostTest`

Instrumentation: `ReaderTest` exercises originals/deduplication, selection/search, persistence across
reading-position updates, annotated PDF export preserving text, EPUB import/anchors, archive traversal
rejection and full library backup/restore. `InkCanvasViewTest` covers pencil movement, small-selection
hit targets, resizing, cancellation, layer safety and pressure cutoff.

Run device tests on a disposable emulator. Gradle's `leaveApksInstalledAfterRun` is set to preserve
installations, but verify runner behavior before using any device with valuable local data. For
manual test runs, install app/test APKs with `adb install -r`, then invoke the instrumentation runner
without an uninstall or clear step.

## Remaining release work

This is an Android implementation. The iOS target remains the pre-existing starter shell: integrate
PDFKit and Readium Swift with a matching persistence adapter before advertising iOS reader support.
DRM/Kindle formats and password-protected PDF opening are not supported in this iteration. OCR is
Latin-script only, invoked per page; OCR text is not embedded back into the original PDF. PDF navigation
is single-page; tiled deep zoom is a future enhancement. Saved ink can be erased stroke by stroke or
removed from the annotation list. Existing external
PDF annotations are rendered, but importing/editing their semantic records is not implemented.

The open-source PDFBox Android port's latest published version is older than the rendering libraries;
keep it isolated to export, monitor upstream security changes and validate complex/encrypted PDFs
before release. No commercial SDK subscription, backend, cloud sync or tracking service was added.
Release builds should use AAB ABI delivery to avoid shipping every PDFium/ML Kit architecture to a device.

## PDF Format controls

The Format panel offers Single-page and Scrolling View, LTR/RTL two-page spreads with horizontal swipes, Zoom In/Out,
Marquee Zoom, Fit Screen, Fit Width, Marquee Crop, Reset, Margin (0–16) and Text Enhancement (0–17).
Draw a marquee to zoom into an area. Marquee Crop previews a rectangle with draggable
corners; Apply crop (checkmark) confirms it, while Cancel or Back leaves the saved crop
unchanged. While a confirmed crop is active, the Crop row shows only Marquee Crop and
Reset, including after reopening the reader. Reset restores the full page, normal zoom and
zero margin, and brings back Fit Screen and Fit Width. Crops affect only
the reading view; originals, annotation coordinates and exports remain unchanged.

LTR puts the earlier page on the left; RTL puts it on the right and reverses horizontal paging.
Single-page exits spreads; Scrolling View shows individual pages vertically.

PDF display, spread mode, direction, zoom, confirmed crop, margin, text enhancement, contrast, brightness
and split orientation are saved locally as reader-wide preferences and restored on reopening.
EPUB keeps its reflow controls. Scrolling View renders only visible PDF pages and retains
the current page when switching back to Single-page.

## Split View

Split View offers Current Doc (a second independently navigable view of the open PDF/EPUB),
Another Doc (choose a different library PDF/EPUB), Handwritten Notes (the saved study notebook),
and Text Notes (location-linked notes and a locally saved draft). Save note attaches text to the
primary reader’s current location. Close split view returns to one reader. Translation and AI Read
are not included.

Horizontal places panes side by side; Vertical stacks them, including on phones. Landscape left
and Landscape right lock the reader to that landscape direction; Auto follows device rotation.
The layout and orientation are saved, and an active split reopens with its original document.
Secondary navigation does not overwrite the main reader’s reading position.

A notebook beside a book keeps the page's full-screen shape (`NotebookEditor(inSplitView = true)`): it fills the pane's width and scrolls, and **Zoom → Fit to screen** shows the whole page. Up to 1.0.58 a pane in portrait squashed the page and saved the pane's shape as the full page's; such saved values are ignored (`PageFit.plausible`).

On Android 16 and later, the reader follows display rotation and disables app-level landscape locks. Keep the
reader adaptive: opting into `PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` letterboxes
its entire window on portrait tablets. Devices on Android 15 and earlier retain landscape left/right locks. See [Android’s large-screen behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16#large-screens).

### Text selection gestures

In PDF Read mode, holding text activates selection before the finger lifts; subsequent movement extends the range without panning or turning pages. Ordinary swipes retain navigation. Both selection handles can be dragged while the non-modal toolbar stays open. A tap on an existing mark opens the toolbar for it. Scans require Recognize text first.

Underline variants are stored as the optional `underlineStyle` field (`dashed`, `wavy`; older marks may say `solid`) in the anchor JSON, light text on color and covers as `markStyle` (`inverse`, `cover`). Missing values retain solid rendering. Wavy lines export as standard Squiggly annotations; dashed lines use Underline with dashed border styling (external PDF readers may render these as solid). Selection geometry and exports retain original page coordinates under zoom and crop. EPUB keeps Readium selection handles; the styles Readium lacks are decoration templates (`epubMarkTemplates`). Readium finds a mark by its words and those around them, so in text that repeats itself it can draw it at an earlier place, and it reports a tap on a mark from a thread of its own.

`ReaderSelectionTest` checks hold-then-drag, adjusting the range with a handle, and removing only intersecting text marks. `ReaderTest` verifies that all three underline styles survive storage reopening and export as editable PDF annotations without changing the original. Colors and actions occupy separate toolbar rows so actions remain immediately reachable on phones.

`ReaderSplitViewTest` verifies that a Current Doc split restores both PDF views and the
full-display sizing despite saved landscape settings after recreation on Android 16 tablets.

Reader Normal mode has neither fit control selected. Fit Screen and Fit Width detect the
visible PDF content on a worker and trim blank margins (including scanned pages). Fit Screen
fits that content within the viewport; Fit Width fills its width. Reset clears fitting and
manual crop and returns to Normal. Reset Zoom clears zoom while retaining crop/fit settings.

Scrolling View opens with the whole page on screen, also in landscape, and remembers the last zoom you used there,
apart from the zoom of single pages. Pinch or **Zoom In** for bigger text; **Fit Width** fills the width.

## PDF ink with notebook pens

The drawing bar uses the notebook's shared brush presets (`editor` preferences, `BrushPresetBar`,
`BrushSettings`), so pens added or changed in either place appear in both. The reader remembers its last
pen as `reader-selected-brush` in `reader-preferences`. An ink annotation's anchor keeps the legacy keys
(`page`, `points` as `[x, y]` pairs, `width`, `normalizedWidth`) and, for brush ink, adds `brush` (brush
type name), `engine`, `variant`, `texture`, `grain`, `angle`, `sensitivity`, `pressures` (one value in 0–1 per point) and `times` (milliseconds since pen-down, one per
point, so the saved stroke replays exactly like the live one). The annotation colour is the pen colour. Anchors without `brush` are legacy ink and render
as a plain polyline, unchanged; no database migration is needed. Annotated PDF export flattens brush ink to
plain PDF Ink annotations (colour and width only). Each stroke is thinned to the points that shape it (0.25 pt tolerance), and each stroke's appearance is drawn into the document's shared stream (PDFBox gives every annotation it draws its own 400 KB buffer), because PDFBox keeps an object for every number and a book with a lot of ink could run the app out of memory; if memory still runs out, the export shows a message instead of crashing.

## Page cache and preloading

Scrolling used to show each new page blank until Pdfium finished rendering it, and a page that left the screen was rendered again on return. `PdfPageCache` (androidApp) keeps finished pages, and `PdfPagePreloader` prepares the pages ahead of the reading position.

- **Cache:** one `LruCache` of at most 64 MB and a tenth of the heap limit. The key is session, page, render width rounded to a multiple of 16 px, and a signature of the image adjustments that change the pixels (embolden, sharpen, watermark bleaching, dark colour enhancement). Contrast, brightness and smoothing are drawing filters and stay out of the key. A page larger than half the cap is shown but not cached. A cache hit is shown before `scheduleRender` returns.
- **Preload:** after 120 ms without scrolling, up to 2 pages ahead and 1 behind are rendered one at a time (Pdfium is serialized, so a visible render waits at most one page). Scrolling, a pinch or dragging the fast-scroll handle cancels it. Widths come from `PdfRenderSize.kt`, the same functions `bounds()` uses.
- **Memory rules:** no preload on low-RAM devices, when the system reports low memory, or with less than 48 MB of free heap. `onTrimMemory`, `onLowMemory` and closing the document empty the cache. An `OutOfMemoryError` while preloading clears it silently.
- **Ownership:** a bitmap from the cache is never recycled by a view; the garbage collector frees it after eviction.
- **Fit Width in the continuous list:** each page's slot height follows its trimmed content (`fitWidthSlotHeight`), so pages are no longer cut at the joins.
- **No placeholder:** a low-resolution preview shown until the sharp page arrives was tried and removed, because the two renders differ in size and the words jumped when the real page replaced it. A page that is not ready stays blank.

Measured in the emulator (150-page book, steady scroll): with preload 66 of 85 pages were already drawn when they appeared, against none before. On a tablet with a 342-page book the total memory grew by about the same amount with and without the cache (126 MB against 141 MB after 40 scrolls), most of it Pdfium and graphics memory that exists without the cache.

## Contents panel and toolbar

The Contents panel (TOC, Pages for a PDF, Bookmarks, Annotations, Handwriting) stays open while you pick a chapter, page, bookmark or note, so you can browse; tapping the page closes it. Its header reverses the order, switches between side panel and full width, and (for books with sections) opens or closes every section. One filter field searches the tab you are on: chapter titles, bookmark titles, note and quoted text, or the words of your handwriting.

- **Annotations** are one line each with the marked words, the date and the page; long text is cut at three lines (eight in full width).
- **Bookmarks** are titled with the chapter they are in; the pencil renames one, and an empty name goes back to the chapter.
- **Handwriting** is a lazy grid of page thumbnails with your ink drawn over each, so a book with ink on hundreds of pages renders only what is on screen. Typing a word reads the ink on device with ML Kit Digital Ink (the model Convert to text uses; it downloads once) and keeps the text in a cache outside backups, one file per book (`reader-ink-text`), read again only for pages whose ink changed.
- **Bars:** two rows above the page (where you are; then the pens of a PDF and the tools for the book: Select, Note, Listen, Notebook, Laser, Gestures) and one below it (Contents, the page slider, the page number, Display). More → Customize toolbar hides and reorders those tools; hidden ones are in More, where every export and the other books always are. The pages of an EPUB cannot be written on: **Notebook** opens a notebook of its own beside the book, for handwriting.
- **Display** is a card over the bottom bar with Page (one page, scrolling, two pages, fit, crop), Colors (page theme, contrast, brightness, bolder text) and Split view, so the page stays in sight while it changes.

Single-page reading also preloads: once a page shows, `PdfPageReaderView.prerenderNeighbours` renders two pages ahead and one behind in the direction of the last turn, one at a time, at the width and crop their own view will ask for; a new page cancels the rest. A swipe then finds the page in the cache instead of showing a blank one.

## Sharp pages when zoomed

A page is kept as one picture of at most 2560 px. When the zoom shows more pixels than that, the reader draws only the part on screen again at its real size, shortly after the page stops moving, and lays it over the picture. While a pinch or a pan runs, the last part and the softer picture show. The extra memory is never more than one screen.

## Moving through a book

- **The way back.** Every jump (a chapter, the slider, a page typed or picked, a search result, a bookmark, a link) first notes where the person was: `leavePlace()` in `ReaderActivity`, kept in `ReadingTrail` (shared, 30 places) per book by `ReadingPlaces` in `ReaderViewModel`, only while the reader is open. A new way to jump in a PDF goes through `goToPage`; one in an EPUB calls `leavePlace()` before `navigator.go`. Turning a page is no jump.
- **What it looks like.** After a jump, `ReaderWay` floats over the page with one or two buttons that say where they go (**Back to page 11**, **Forward to page 21**; an EPUB says the part read). The foot bar shows the chapter and the page number over the slider; a tap on the chapter opens Contents, a tap on the number asks for a page.
- **No blank page at a turn.** The next pages are rendered ahead for the size they will be shown at. `PdfPageReaderView.arrange` sets the page, its margins and its fit together and asks for the picture once, so what was prepared is found; a page whose margins are not measured yet waits for them. If a page is still not ready, the one before stays in sight (`leaving`), never a blank one. The adjustments under **Colors** are part of preparing a page, so they have to be quick (`PixelFilter`): at a second a page they made every fast turn blank.
- **Pages** (`PagesGrid`) is a tab of Contents with every page in small, open at the one being read. Its cells and their cache are those of Handwriting (`PageCell`). Over the whole width, picking a page closes the panel.
- **Your own order.** Hold a page in Pages and drag it to where it should stand; **Original order** puts all of them back. The file is not changed: the book keeps a list of its pages (`pageOrder`, written only when it has one), and `ReadingOrder` says which page stands at which place. Marks, bookmarks, links and the reading position name the page of the file, so they stay on their page. Turning pages, two pages, the scroll, the slider, search, Listen and the page numbers follow your order, and so does an exported PDF. Chapters keep their names, and the desktop app and assistants count the pages of the file. The iPad app keeps the order but shows the file's.
- **Read by parts** (Display → Page, PDF): `PageParts` (shared) divides what the page holds (its content box, or the crop) into columns and rows and gives their order. Article is two by two down the columns, Comic two by two along the rows from the right, Custom has any division and order. Each opens `PartsDialog`, where the page is seen with its parts numbered: the frame around what is read is dragged by its edges and corners, and the lines inside it by themselves. The frame (`PageParts.area`) is kept with the book for every page, or in Custom apart for odd and even pages (`evenArea`); until one is dragged, each page is read by its own content. `PageParts.steps` makes the screens: a part fills the width, and one taller than the view is read in windows that overlap by 8 % (up to a quarter taller it is shown whole, a little smaller). The page view gets the step as its crop, not clipped, with a dashed line around it (`partOutline`). `turnPage` is the one way a page is turned: a side tap, a swipe or a pen key goes to the next part and after the last one to the next page. The division is kept per book (`parts.<id>` in `reader-preferences`), and it works on one page at a time: the scrolling and two-page views put it aside.
- **Screen by screen** (`ScreenSteps`, shared; `PageScreens`, `PdfScreens.kt`): a single page that is enlarged (Fit Width or zoomed in) is read to its end before it turns. A turn (tap, swipe, pen button) moves down by a screen that starts at the line the last one cut; the page ends above that line with a dashed line, so no line shows in part. The last screen stops at the end of the page, and there the dashed line stands where the reading goes on. Going back walks the same screens, and the page before opens at its last one. A page moved by hand is shown as it is until the next step. `PdfPageReaderView.step` does it and `turnPage` asks it first; the arrows and the slider still move by whole pages. `Landing` says where a page opens: its top, its end, or a line (a word found, the sentence read aloud), and it is kept until the page's measured content has arrived. In the scrolling view, pages taller than the screen move by a screen (`scrollScreen`). The cut goes through no line of any column. A page without text (a scan) has its lines found in its picture (`linesOfInk`, shared; `inkRows`); where there are none, 5 % of the last screen stays in sight.
- **Words at the top:** the page starts right under the edge of the screen (`readerPageTop`: only what a camera or a window's title bar needs), and a trimmed page is fitted above the line with the time and the page. In an EPUB, Readium's space over and under the page is 8 dp instead of 40 (`reader_dimens.xml`), the foot keeps clear of that line, and **Display → Page → Margin** (`epubMargins` in `reader-preferences`) sets the space beside the words.
- **Search** (`BookSearch`, `ReaderSearchUi.kt`): the search is kept in `ReaderViewModel`, so it outlives a turned screen. Opening a result closes the list and shows `BookSearchBar` over the page (all matches, previous, next, close), which stays with the bars hidden until it is closed. `SearchFollower` takes the book to the result and marks it, in whichever view is on (the scrolling view moves to its line, reading by parts to its part); the mark is painted, never stored, and `tapMark` ignores it. Going through the results is one jump for the way back. At most 300 results.
- **Tap zones** (`TapZones`, shared; `ReaderTapZonesUi.kt`; Gestures): no squares is Folio's own way, which must stay as it is (a strip of 20 % at each side turns the page, the middle shows the bars); the others are nine squares, saved as nine letters (`gestureTapZones` in `reader-preferences`). One square always shows the bars, or there would be no way to them. Folio's zones follow a book read from the right; a person's own stay where they were put. `handlePageTap` is the only reader of them.
- **Two pages** (`Spreads`, shared): which pages stand together. **Cover alone** leaves the first page by itself and is kept per book (`cover.<id>`). A tap is measured on the pair, not on each page, and the empty place beside a cover takes taps too.
- **Another book** (`BooksPanel`): the title, a tap on the open tab, **Books** in the bar or **More → Open another book** list the other books, the last ones read first.
