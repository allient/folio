# AGENTS.md

Engineering guide for Folio, for human contributors and coding agents. Read it before changing code. The user-facing overview is in [README.md](README.md); in-depth notes are Markdown files in [`docs/`](docs), also published on the docs site (`just docs`).

## Product facts

| | |
|---|---|
| App | Folio: handwritten notes, infinite canvas, PDF and EPUB reader |
| Platforms | **Android only** (phones and tablets). iOS is planned; shared code must stay iOS-compatible |
| Application ID / package | `com.allient.folio` (release). Debug builds are **`com.allient.folio.dev`**, named "Folio Dev", and install next to the store app |
| Store title | `Folio: Notes & PDF Reader` (Google Play allows 30 characters) |
| Privacy | Content never leaves the device. No account or ads. Anonymous usage statistics via Google Analytics (`AppAnalytics`), on by default with an off switch; consent first in EU/EEA, UK and CH. Only runtime permission: `RECORD_AUDIO` |
| Reference devices | Android tablet emulator (API 36, 1200×1920), XPPen MagicNotePad MNP1095 (Android 14), phone-size emulator (~411 dp wide) |
| License | Apache 2.0 |

## Repository map

Bun workspaces and Turborepo: apps in `apps/`, shared packages in `packages/`.

Use Bun 1.4.4 or later (the minimum patched version for CVE-2026-111497). The root
`packageManager` field pins the version installed by the docs GitHub Actions workflow.

```
apps/mobile/                 Gradle root (Kotlin Multiplatform)
  androidApp/                Android app: activities, editor, ink, storage, files, reader, OCR, updates
  shared/                    KMP library: commonMain (home UI, models, brand, pure utils), androidMain, iosMain
  iosApp/                    Xcode shell with a placeholder screen
  fastlane/                  Google Play lanes and store listing (metadata/android/<locale>)
  artifacts/                 Demo books and local release builds (release/ is git-ignored)
apps/docs/                   Astro + Starlight site: landing, /privacy/, developer docs; deployed to Cloudflare
packages/brand/              Brand kit v1.0 (logo, icons, Android launcher resources, guide)
.argent/flows/               Recorded UI automation flows
.github/workflows/docs.yml   The only CI workflow (docs deploy)
justfile                     Common tasks (`just` lists them)
```

Key Android files (`apps/mobile/androidApp/src/main/kotlin/com/allient/folio/`):

| File | Role |
|---|---|
| `MainActivity.kt` | Launcher, library host, "Open with" and Share for PDF/EPUB/Word/PowerPoint (`openViewIntent`), in-app update hook |
| `NotebookEditor.kt`, `NotebookViewModel.kt` | Editor UI, editor state and the autosave queue |
| `InkCanvasView.kt` | Canvas input, erasers, lasso, shapes, zoom |
| `JetpackInkEngine.kt`, `FrontBufferedInkController.kt`, `NaturalMediaRenderer.kt` | Ink geometry and rendering, low-latency wet ink, pencil/chalk/spray/paint |
| `NotebookStorage.kt` | SQLite storage and the notebook JSON format |
| `NotebookFiles.kt`, `LocalBackup.kt` | Export, import, `.folio` archives, smart backups |
| `ReaderActivity.kt`, `PdfReaderEngine.kt`, `EpubReaderEngine.kt`, `ReaderStore.kt`, `ReaderExport.kt` | PDF/EPUB reader, annotations, OCR, export |
| `AppUpdates.kt` | Google Play in-app updates |
| `HandwritingRecognizer.kt` | ML Kit Digital Ink: lasso → Convert to text, recent-language chips and searchable language list, model download on first use |
| `LiveBoardActivity.kt`, `PressureFilteringWebView.kt`, `PenPressureMapper.kt`, `LiveBoardStore.kt` | Live boards: Excalidraw in a WebView with Folio's pen filter, boards on disk (see `docs/features/live-boards.md`) |
| `ViewUtils.kt` | Android view helpers (`dp()`, `ReaderChromeBands`, window and page-shape helpers, `rememberEnglishResources`) |
| `AppLocales.kt`, `UserMessages.kt` | App language (per-app locale, `Locale.setDefault`), translated user-facing errors |

## Commands

| Task | Command |
|---|---|
| Install workspace deps | `bun install` |
| Build and install debug on a device | `just install-debug [serial]` |
| Build, sign with the debug key and install release | `just install-release <serial>` (`FOLIO_TABLET` sets the default) |
| Lint | `cd apps/mobile && ./gradlew :androidApp:lintDebug` |
| Shared tests | `bun run test:android` (`:shared:testAndroidHostTest`) |
| iOS compatibility of shared code | `cd apps/mobile && ./gradlew :shared:compileKotlinIosSimulatorArm64` |
| Device tests | `just test-device [serial]` (`:androidApp:connectedDebugAndroidTest`) |
| Crash log | `just crashlog <serial>` |
| Mirror a tablet | `just mirror` (scrcpy) |
| Docs site | `just docs`, `just build-docs`, `just deploy-docs` |
| Signed release bundle | `just aab` |
| Play uploads | `just play-internal`, `just play-beta`, `just play-production`, `just play-promote`, `just play-metadata` |

With several devices connected, pass the serial (`adb -s <serial> …`).

## Architecture standards

### Kotlin Multiplatform
1. **Platform-free logic goes in `shared/commonMain`**: models, validation, sorting, search, text and geometry helpers. `commonMain` must not import `android.*` or `java.*`.
2. **Platform services sit behind small interfaces** (or `expect`/`actual`). Never pass `Context` or Android types through common APIs.
3. **Keep the iOS targets compiling.** Run `:shared:compileKotlinIosSimulatorArm64` after any change in `shared`.
4. The planned order for moving code to common (models and `kotlinx.serialization`, storage, files with Okio, ViewModels; ink and reader stay native behind interfaces) is in `docs/architecture/modules.md`.

### Reuse
- Search before writing a helper. Pure helpers live in `shared/commonMain/.../TextUtils.kt`; Android view helpers in `androidApp/.../ViewUtils.kt`.
- Extract code that appears three times or more. Don't add one-off wrappers.
- Constants that two places must agree on (for example the reader chrome bands) are defined once.

### Lifetimes and memory
- ViewModels hold the `Application`, never an Activity, View or Compose state holder.
- Anything that registers a listener unregisters it (`onDestroy`, `onCleared`, `onDetachedFromWindow`).
- Views cancel their coroutine scopes when detached and recreate them when re-attached.
- Native handles (Pdfium documents, `ParcelFileDescriptor`, `MediaRecorder`, Readium publications, cursors) are closed by their owner, with `use {}` where possible.
- Bitmaps are bounded (PDF renders are capped at 2560×4096) and recycled by their owner.

### Threading and performance
- Main thread: layout, drawing and input only. Storage, JSON, PDF rendering, OCR and file I/O run on workers or `Dispatchers.IO`.
- Rethrow `CancellationException`; never swallow it in a generic `catch`.
- Judge performance on a release build (`just install-release`). Debug builds on ART are several times slower.
- `NotebookStorage.load` streams each page from SQLite (`PageReader`, 256K-character substr chunks) through `JsonReader`, reading stroke points into primitive arrays (`PointArrays`) and building one `NotebookPage` at a time; it keeps no serialized copy of pages (`savedPages` holds the page objects). Never parse a whole page or notebook with `JSONObject` at startup: a day of heavy writing ran devices out of memory (`OutOfMemoryError` on every launch). An `OutOfMemoryError` while loading becomes a load error (saving blocked) instead of a crash, a torn read (the reader's own connection writing mid-load) gets one retry, and pages whose elements had no stored id are written again on the first save so generated ids stay stable. The app uses `largeHeap`.
- **Wide pages:** a notebook's `pageAspect` (0.25–1, written only when set) makes every page that shape. Ink works in 600 × `JetpackInkEngine.heightUnits` units: 960 for every portrait page (drawn non-uniformly, as always, so old ink is unchanged) and 600 × the page's shape on a wide page, picked from the size a page is drawn at (`heightUnits(width, height)`: height < width means wide). Never draw a portrait page into a box wider than tall, or its ink is laid out as a wide page.
- Saving writes each page straight to JSON text (`PageJson`): a `JSONObject` per point ran large pages out of memory on save (1.0.23). It must stay identical to the `JSONObject` writer used for exports and backups (`writeNote`): change both together; `PageJsonTest` compares them byte for byte. An `OutOfMemoryError` while saving shows a message instead of crashing. The smart-backup fingerprint feeds the same bytes to the digest one page at a time (`NotebookStorage.digestNotebook`), and a backup that runs out of memory is reported as failed.
- Stroke points are stored with 5 decimals (`NotebookStorage.compact`). Keep it: full float precision doubled page size and made startup parsing slow.
- Reader memory and speed (same rules as notebooks): `ReaderAnnotation.page` is read once from the anchor (`readerAnchorPage`), so never parse an anchor with `JSONObject` just to find its page: a brush stroke's anchor holds thousands of numbers, and doing it for every annotation on every page change or stroke was the reader's biggest spike. `PdfReaderSession.projectAll` opens the page once and maps points with one affine transform instead of a native call per point; `JetpackInkEngine.prepare` builds a stroke's native object on the worker, and the page image waits for its marks so they appear together. `ReaderViewModel.write` updates `annotations` in memory (`save`, `remove`) and `position()` no longer re-reads the book's annotations. The reader creates its `NotebookViewModel` only when study mode needs the notebook library. `OutOfMemoryError` while rendering a page or opening a book becomes an error message, not a crash.
- While Ink's front-buffered layer shows the stroke being written, `InkCanvasView` does not redraw the page on each move (it invalidates only a 1-pixel `framePump` child so the window still draws a frame: without one, the Galaxy Tab S6 Lite on One UI 5 showed the stroke only on pen lift, issue #4), and `CompletedInkPageCache` flattens the page below and above the live stroke into compositing layers (not when zoomed in): a dense page of textured ink (pencil, spray) used to be replayed every frame and made new strokes lag. On the infinite canvas the layer is rasterised at the current zoom (`layerScale`, at most 4096 px a side and twice the view's area, else the commands are replayed), and during a pinch the page stays recorded at the zoom the pinch started at (`InkCanvasView.pinchZoom`) and is only scaled, then re-recorded sharp when the fingers lift. The infinite canvas zooms out to 1 % (`MIN_INFINITE_ZOOM`, issue #11); pages stop at 25 %. The Zoom panel (`ZoomControls.kt`) uses a logarithmic slider and quick levels (`CanvasZoomLevels` 1/12/50/100/200/500 %, `PageZoomLevels` for pages); on the infinite canvas it also sets the zoom every canvas opens at (`canvas-opening-zoom` in the `editor` preferences, 100 % by default, issue #14; a canvas that opens on a pin uses the pin's zoom; the same setting is **Opens at** on the new-canvas screen).
- Known hot spots: all pages load at startup, `NotebookEditor` is one large composable, `InkCanvasView.onDraw` allocates per frame, and thumbnails aren't cached. Details are in `modules.md`.

### UI
- Follow the brand kit: sage `#2F7A68`, ink `#1E2B28`, cream `#F6F1E6`, Geist (`FolioBrand`, `folioTypography()`). The editor keeps its fixed light colours.
- **Theme and dialogs:** the accent colour and corner style from Preferences reach every screen through `FolioTheme` (`shared/.../FolioTheme.kt`), which builds the `MaterialTheme` colour scheme and shapes and provides `LocalHomeStyle`. Read `MaterialTheme.colorScheme` / `MaterialTheme.shapes` (or `LocalHomeStyle`), never a hardcoded accent. Custom dialogs use `FolioDialogSurface`; `AlertDialog`, menus and sheets follow the theme by default, so don't set their `containerColor`. The notebook editor canvas keeps its fixed light colours.
- Support phones (~360–411 dp) and tablets. Touch targets are at least 48 dp. Dialogs and sheets scroll, and long text ellipsizes.
- Notebook editors share the compact tab strip with the reader. **More → Show recent note tabs** saves visibility in `editor` preferences; tabs are on by default and were turned back on once for everyone (`noteTabsShownAgain`) when the bar stopped showing the notebook title. Tabs show the current note plus up to 11 recent notebooks/canvases; closing tabs never deletes notes, and switching flushes ink. Tabs keep their position when selected (`stableDocumentTabOrder`, saved as `noteTabOrder`); new tabs go to the end. The "N ▾" button opens a drop-down with Hide tab bar, Close other tabs and per-tab options. The common `recentDocumentTabs` helper filters Trash/closed items.
- Dialog, selection and search state survives rotation (`rememberSaveable`).
- **Split screen, freeform windows and landscape:** a notebook page is a portrait sheet with the shape it has full screen in portrait (`page-aspect-portrait` and `page-width-portrait` in the `editor` preferences, recorded while Folio fills a portrait display; estimated from the display until then). In landscape the page keeps its portrait width on screen (`InkCanvasView.pageWidthPx`, a default zoom below 1), centred on a grey desk, and scrolls down for the rest. In a smaller window the page is not squashed to fit: `InkCanvasView.documentAspect` keeps it taller than the view and it scrolls (two fingers, the Pan tool, or one finger with finger drawing off); the Scroll layout makes each page that tall. In the Scroll layout, pages (not the infinite canvas) share one zoom (issue #13): each page item is its page height × the zoom, every `InkCanvasView` gets the zoom and horizontal offset from the editor (`documentZoom`, `applyDocumentViewport`), and a two-finger drag's vertical shift goes to the page list (`takeDocumentShift` → `PinchListAnchor`) instead of moving the page inside its box. The PDF reader's continuous scroll shares one zoom the same way (`PdfPageReaderView.documentZoom`, `applyDocumentViewport`); while zoomed, vertical drags scroll the list and sideways drags pan every page. **A pinch there never zooms page by page**: `Modifier.documentPinch` (`DocumentPinch.kt`) scales the whole list as one picture while the fingers move and applies the zoom once when they lift (`zoomAround`), and the page views ignore their own scale gesture. Resizing and redrawing every page on each frame froze heavy documents (issue #13). In that layout each page is a sheet on the grey desk (1 dp side margins, none on the side touching the tool rail, whose divider already edges the page; a 2 dp gap, a thin frame that turns darker with **Page boundary line**, which used to draw a 3 dp divider); the page height is scaled to the narrower width, so its shape is unchanged. The Scroll layout passes tables and sticky notes (`blocks`) to every page view; it once did not, so they vanished there (issue #15). Squashing it distorted images and ink, because page coordinates are fractions of the page's width and height.
- **Layers panel** (`NotebookPanels.kt`): each row has a six-dot grip on its left; dragging it lifts the row, which follows the finger and swaps with the row under it (tracked on the list, not the row, like the pen bar); drags that start elsewhere scroll the panel. Move up / Move down stay in the row's ⋯ menu.
- **Focus-mode toolbar** (`NoteToolbox.kt`): pens reorder by long press and drag exactly as on the top bar (tracked on the strip; both strips pin their scroll while pens swap), in the toolbox's own order; its tools behave like the side rail's (Laser opens the same options, Lasso and Shapes the same modes); dragged by its grip, it floats where dropped, or sticks to an edge when the finger is within 56 dp of it (`dockAt`): upright on the left and right, flat at the top and bottom. A pulsing outline and a tick show the target; dragging it away undocks it. The place is saved in the `note-toolbox` preferences (`dock`, `x`, `y`, `vertical`).
- The notebook's **Insert** panel lists Table, Stickers and Sticky note only when the side rail doesn't already show them (or in focus mode, which has no rail).
- **Insert → Take photo** (`CameraCapture.kt`): the system camera writes into the cache through the FileProvider (no `CAMERA` permission; don't declare one, or the intent would then require it), and the photo is turned upright, limited to 2560 px and saved as JPEG quality 70 before it is imported. It lands half the page wide (at most 0.6 tall) in the middle of the view, not full page. **Image** still picks an existing file from media or storage.
- **Laser pointer** (`LaserPointer.kt`, notebooks): a button on the side rail (and an optional focus-mode tool); its menu skips `penPressureFilter`, which swallows a pen's lift and with it the click. Tap turns it on, tap again for six fluorescent colours, line or dot, and the fade time (0.5/1/2/4 s); a pen or the eraser turns it off. It is a Compose layer over the page area that takes the pen (and the finger when it writes) on the initial pass; marks are never saved. Choices live in the `editor` preferences (`laserColor`, `laserDot`, `laserFade`).
- The PDF reader has the same laser (button after the eraser, same saved choices). While it is on the bar stays in the page's own window, as with pens, because the controls window would take its strokes; Back, Read, a pen or the eraser turn it off.
- **Side rail order** (`ReorderableRail.kt`): a long press on a rail button starts reorder mode (grips, drag with auto-scroll, **Done** or Back to leave); More stays at the bottom. The order is saved as `railOrder` in the `editor` preferences, with English ids; new buttons slot in after their default neighbour. **More → Customize Toolbar** shows or hides every rail tool (Laser included, added once with `toolbarLaserAdded`) and lists them in the rail's order; dragging a row's ⠿ there reorders the rail (`ReorderableToolList`).
- **Notebook pen bar** (`BrushPresetBar`, issue #12): the pens take the free space next to the eraser; when they scroll, faded edges and ‹ › buttons show it. A long press lifts a pen: let go without moving to pick it and open its settings (as in the reader), or drag it to reorder; the drag is tracked on the strip (the pen under the finger swaps), not on the pen, whose own coordinates jump as it moves. The back button is an exit arrow (`InkIcon.HomeBack`, Lucide's square-arrow-left-exit, drawn as a Folio path because the bundled Lucide has no such icon). A divider after it marks where the pens start. The bar shows no notebook title, so the pens get that room (the tab and the library name the notebook; **More → Rename notebook** renames it). A sticky note's selection bar has **Text** (`CanvasAction.TextSize`, `StickyTextControls`): a preview of the note's words, any size from 6 to 96 (− / +) plus quick sizes 10/12/16/22/30; new notes start at 12, five inks and a custom colour (`BrushColorPicker`); the ink is `InkBlock.textColor` (JSON `textColor`, written only when set, 0 = the default dark ink). Edit opens one Sticky note panel (`StickyNoteEditor`: the note itself, editable, then note colour, size and ink, Move to page and Save). A note moves to another page with that panel's Previous/Next, or in Scroll layout by pushing it against the page's top or bottom edge until a sage bar shows there and letting go (`InkCanvasView.onBlockPastEdge`, `moveNoteToPage`); the ink, text and pictures resting on it go with it, both pages change in one save, and touches never arrive from outside the page's visible part, so the trigger is the edge itself.
- Notebook pages are added without the Page+ sheet: on the last page the top-bar next arrow becomes a **+** (`action-add-page`); in Single Page layout the page follows a sideways drag (`onPageDrag`; one finger with finger drawing off, two fingers otherwise) and turns or, past the last page, slides the new blank page in under a "Release to add page" hint (one finger with finger drawing off, two fingers otherwise). In Scroll layout, dragging up past the end of the last page (one finger with finger drawing off, two fingers otherwise) pulls up the same hint from the bottom; letting go once it reads "Release to add page" adds a page and scrolls to it (`scrollPages`, `releaseScrollPull`; the canvas reports the end of its finger scroll with `onVerticalFingerScrollEnd`). Writing never adds pages on its own. **+ → Import as notebook** (PDF, EPUB, Word, PowerPoint) bypasses the reader and, like New notebook and Import book, puts the result in the folder being viewed (root if that folder was deleted meanwhile): each PDF page becomes a notebook page with the page as a picture (a landscape first page makes a notebook of wide pages, `Notebook.pageAspect`, which the pictures fill); a Word or PowerPoint file asks Editable text or Picture (`OfficeImportDialog`); editable keeps the design as a locked picture with its text as editable blocks in the document's own fonts (`InkText.fontFiles`, `docs/features/pages-and-import.md`); an EPUB is converted to typed-text pages (`NotebookFiles.importEpubPages`, shared `epubParagraphs`/`paginateChapterLines`; chapters start a new page, DRM books are rejected, at most 600 pages). The page manager selects several pages (**Select** or long-press) and deletes them after a confirmation; a notebook always keeps at least one page.
- Folders nest: `NoteFolder.parentId` (optional, written only when set) places a folder inside another, and **New folder** creates it in the folder being viewed. `parentOf`/`folderTree` (shared `HomeModels.kt`) treat a missing, trashed or looping parent as the root; Back and "move out" go one level up; the sidebar and move lists show the tree. Folders move with **Move** in their details or the selection Move (`moveFolders`, which never moves a folder into itself or its subfolders and keeps a selected subfolder inside its moved parent).
- **Ink selection**: the bar under a lasso selection starts with Convert to text (`CanvasAction.ToText`), shrinks and shifts to stay on screen, and **More** opens only what the bar lacks as grouped tiles (`ToolTile`: Cut, Move, Larger, Smaller; front/back) and rows (layer, tag, deselect).
- **Handwriting layout** (`HandwritingLayout.kt`): Convert to text reads one written line at a time and keeps the breaks; the size (12–200) measures the recognized words in the chosen face so they take about the room the writing did: the line's height, leaning towards its length, using the page's drawn shape (`InkCanvasView.pageShape`). Page text only breaks at `\n`, so conversion and the Text box editor write word breaks into long lines to keep them inside the page.
- **Beautify handwriting** (`HandFonts.kt`): lasso → Convert to text offers two selector rows: **Language** (the last one chosen; recents and search; ML Kit's `-x-gesture` models are never listed, they read marks, not words; after reading, ML Kit language-id (on device) switches to the text's language when it is confident and the text has 3+ words, shown as "(detected)", never after a manual pick) and **Font** (`FontSelector`/`FontChoice`, shared with the Text box editor, which shows the face in use, a document's own as **Original**, and a preview, picked from a dialog with a name search; a grid of specimen cards showing the words being styled, grouped as Yours, Handwritten and Typed; Sans, Serif, Mono or ten handwritten faces: Excalifont, Caveat, Patrick Hand, Kalam, Architects Daughter, Indie Flower, Shadows Into Light, Gochi Hand, Handlee, Dancing Script; each shown in itself; all OFL, in `assets/fonts/hand` with their licences; Excalifont is Excalidraw's web font unpacked to TTF). The chosen font is copied to `files/media/hand-fonts` and set as the block's `InkText.fontFiles`, so no format change and backups carry it. The box is sized to the font; the choice is saved as `handwritingFont`/`convertFont`; text sizes go up to 96. Scripts a face lacks use Android's fallback.
- **Beautify while writing** (`LiveBeautify.kt`, prototype, off by default): the **Beautify** rail button (hideable in Customize Toolbar; `liveBeautify` in `editor`): a tap turns it on, another offers the font (the full font picker, with search and Add font) and the way off. After 0.6 s of pen rest, ink written since it was turned on is read one line per change with the saved language and font and replaced by text; each replacement is one undo step, and strokes that were already there, undone back or not handwriting (shapes, highlighter, taller than 96 units) stay. It never downloads a language model.
- **User fonts** (`UserFonts.kt`): **Add font** at the foot of the font picker opens the system file picker (no permission). A font file is untrusted input: only TrueType/OpenType up to 20 MB with an in-bounds table directory that Android can load is copied to `files/media/user-fonts/<safe name>__<hash>.ttf`; web fonts and collections are refused, and the picked name is never used as a path. Removing only hides it (a `.hidden` mark), because notes keep using the file. Backups carry the fonts notes use; after a restore they show as **Original**, and unused fonts are not backed up.
- **Pen buttons** (`PenButtons.kt`, settings block `PenButtonsSettings.kt` in the notebook's and the reader's Gestures settings, stored in the `editor` preferences and shared by both): a **click** of the primary or secondary button (pressed and let go within `PenButtonSettings.CLICK_MS`, 400 ms, while the pen touches or hovers) runs an action (switch pen and eraser by default, previous tool, lasso, undo, redo, pen settings); a button **held** as the pen touches down makes that stroke erase (default) or lasso (`PenButtonTracker` tells the two apart; the reader has no lasso); Bluetooth pens that send their buttons as keys run the **Bluetooth pen** actions (page turns by default, or any click action) in every pen state: `KEYCODE_STYLUS_BUTTON_*` (Android 14+) and, from a device that is not a full keyboard (stylus source, a name with "pen"/"stylus", or a non-alphabetic keyboard type; the Redmi Smart Pen is one), Page Down as the primary and Page Up as the secondary button (`penKey`); the Lenovo Tab Pen Plus (one button) sends vendor keys 600 (single click), 601 (double click) and 603 (long press, a third **Long press (Bluetooth pen)** setting, off by default) as key-up only, so they act on release; Page Up/Down from a real keyboard still just turn pages (`handlePenAwayKey`: `MainActivity.onKeyDown` → `PenAwayKeys` for the open notebook, `ReaderActivity.dispatchKeyEvent` for PDFs). Passive (EMR) pens only report their buttons near the screen. The hidden test screen (About → long press on the version, `PenButtonTestActivity`) lists what a pen sends. Two traps for these keys: Page Up/Down are navigation keys, so Android swallows the key-down that leaves touch mode (right after a tap) and `handlePenAwayKey` acts on a key-up whose key-down never arrived; and the reader's controls are a `Dialog` window with key focus in Read mode, so that window's callback forwards keys too (`ReaderPenKeyTest`, issue #8).
- In grid view, a folded library section (the **All** tab folds sections when several have items) is one row that scrolls sideways through all its items (`section-row-<key>`); **Unfold** still shows the whole section as a grid.
- The folder editor offers **Mosaic** (`NoteFolder.style = "mosaic"`), saved per folder. It shows up to four live notebook, canvas or book thumbnails matching the active tab; All mixes these types. Empty folders retain folder artwork.
- Reader Contents preserves PDF/EPUB chapter hierarchy with expandable groups and a page fallback for PDFs without outlines. Compact open-book tabs include a pinned scrollable-list picker; tabs and gesture switches are saved in `reader-preferences`; closing a tab never deletes content.
- PDF reader pens sit directly in the reader top bar (no "Notes" step): `readerBrushes` offers every saved notebook pen in the saved order (`rememberBrushPresetsState` over the `editor` preferences), so colours, widths and several highlighters carry over; `ReaderBrushButtons` scrolls them in their own strip (3 visible on a phone, 5 on a tablet) so the eraser, undo and the rest stay in place. `ReaderBrushButtons` draws them in the compact `ReaderAction` style; the pen in use is sage, one tap picks a pen and starts writing, tapping the selected pen again or long-pressing any pen (or **More → Pen settings**) opens `BrushSettings`, and the always-visible eye (`ReaderReadAction`, marked while reading; thin `ReaderBarDivider` lines frame the pens section) or Back returns to reading. Picking a pen keeps the top bar open (`drawingBarShown` true) with Undo/Redo active; with **Hide the bar while writing** on (`hideBarWhileWriting`, off by default) it hides on pick and a short finger tap in the middle of the page (`onDrawingTap`, `drawingTapToggles`; a stylus tap stays a dot) shows or hides it. Tapping the eraser again leaves drawing (`stopDrawing` sets `chromeVisible`); for a pen, Back does. The eraser opens with the bar shown for its popup. The bar is one scrolling row after the back arrow (Doc included); OCR is not in it (More → Recognize scanned page). EPUBs keep a **Notes** button for highlights and notes. The reader's last pen is `reader-selected-brush` in `reader-preferences`. Brush ink adds `brush`, `engine`, `variant`, `texture`, `grain`, `angle`, `sensitivity` and a `pressures` array to the ink anchor; legacy anchors without `brush` render as before. Annotated PDF export flattens brush ink to plain Ink annotations, thinning each stroke to the points that shape it (`simplifyInk`, shared; 0.25 pt tolerance) and draws each ink appearance into the document's shared stream (PDFBox gives every annotation it draws its own 400 KB buffer), because PDFBox keeps an object for every number and a book with a lot of ink ran out of memory (1.0.23); an `OutOfMemoryError` there shows a message (`reader_error_export_memory`) instead of crashing.
- Reader top and bottom action bars use the compact `ReaderAction` (50 dp tall, 22 dp icon over a 10.5 sp label). It has an `InkIcon` overload and a Lucide `ImageVector` overload (`ReaderAction(Lucide.FileText, "Doc") {}`); use the Lucide one for reader controls without a custom Folio glyph.
- Reader selection toolbars follow projected PDF selection bounds or the EPUB navigator selection rectangle, prefer above/below the passage, and stay inside screen margins. The toolbar is one compact row (grip, highlight, underline with a style menu, color, copy, note, a More menu and close). Drag the grip to move it (`draggedToolbarPosition`); its automatic position keeps 40 dp clear of the selection handles. The mark editor (`ReaderMarkEditor.kt`) and the selection toolbar share one colour palette, `ReaderColors` (11 swatches plus a custom picker built on `BrushColorPicker`); the first four colours are the original palette, so saved marks keep their swatch. A finished pen stroke stays visible as a pending preview (`PendingInk` in `PdfPageReaderView`) until its saved copy is projected, so lifting the pen never flashes. A long press never opens the mark editor: it selects the word, and the toolbar shows an **Edit highlight** (palette) button when the selection overlaps a saved mark. Selection handles are a stem plus a 13 dp dot (40 dp grab radius, `handleDrop`/`handleRadius` in `PdfPageReaderView`). A long press selects the pressed word (the handles extend it), not the whole line. Nothing is drawn unless a pen was picked: in Read mode a stylus selects and pans like a finger (the old "Stylus for writing" auto-pen is gone, its toggle removed from Gestures; `gestureToolOverride` only keeps a handle drag from drawing). **Write with finger** (`FingerDrawing`, shared by notebooks and the reader in the `editor` preferences, on by default) is turned off once by the first pen touch on a device, with a notice. With it off, the reader passes only the pen to the page (`PdfPageReaderView.dispatchTouchEvent`, the same palm rules as `PressureFilteringWebView`), and a finger in a pen tool pans and zooms (`gestureToolOverride = "Pan"`). Palm rejection also applies with finger writing on, in notebooks and the reader: a finger gesture starting while the pen is near is ignored (shared `PenProximity`: within 250 ms of the last hover event, 300 ms of the last contact for pens that report hover, 700 ms for pens that never hover; hover used to restart the 700 ms window on every event, so an active pen held near the glass blocked finger swipes, issue #9); finger ink still being drawn when the pen lands is dropped; small finger marks that ended up to 500 ms before the pen lands are taken back (`InkCanvasView.dropPalmStrokes`); and a pointer Android marks `FLAG_CANCELED` on `ACTION_POINTER_UP` only drops that pointer, never the pen stroke in progress. A short touch while writing is a dot, never a page tap (`onPageTap` runs only for Read/Select), and brush ink stores per-point `times` so the saved stroke replays exactly like the live one.
- Reader Contrast offers saved PDF display adjustments (embolden, sharpen, watermark bleaching, dark color enhancement and smoothing); process pixel filters on workers, preserve originals/exports, and keep the footer limited to time, battery, chapter and position.
- Icons: generic actions use Lucide (`com.composables:icons-lucide-cmp`), drawn through `LucideGlyph` (shared) at a 1.5 stroke so they match Folio's custom ones. Library icons go through `HomeSymbol`/`Symbol`, editor and reader icons through `InkSymbol`/`InkIcon.lucide`. Folio-specific tools (pens, erasers, lasso, reader underline styles, split view, page fitting, brush glyphs) keep their custom paths.
- The About screen (`AboutScreen` in `shared/.../home/HomeScreens.kt`) shows the version, a short privacy summary, links (documentation site, GitHub star, issues, privacy policy, license; addresses in `FolioLinks.kt`) and the open-source libraries. Keep its privacy text in step with the privacy policy.
- Every icon-only control has a `contentDescription`. Keep existing test tags stable; flows and tests depend on them.
- **Preferences and Backup settings** use grouped rows (`PreferenceGroup`, `PreferenceRow`, `PreferenceSelect`, `PreferenceSwitch` in `shared/.../home/HomeScreens.kt`): a select (dropdown) for choices, a switch for on/off, a chevron for screens of their own; no radio lists or checkboxes. Backup settings open with a status panel (state, last backup, Back up now, errors).
- **Languages:** English (default), Spanish, Brazilian Portuguese, French, German, Hindi and Simplified Chinese (`values-zh`, used for every Chinese locale). The language picker shows each language in its own name with a flag (`AppLanguage.flag`), and a phone icon for the device language. No UI text is hard-coded: shared UI uses Compose Multiplatform resources (`shared/src/commonMain/composeResources/values*/strings*.xml`, `stringResource(Res.string.…)`), `androidApp` uses Android resources (`res/values*/strings_<area>.xml`: `strings_editor`, `strings_tools`, `strings_reader`, `strings_errors`), with `<plurals>` for counts (es/pt also need `many`) and placeholders instead of concatenation. The app follows the device language, else English (`AppLanguages.resolve`, shared); Preferences → Language and Android 13's per-app setting are the same value (`AppLocales`: `LocaleManager` on 33+, the `app-language` preference plus `attachBaseContext` wrapping before). `AppLocales.wrap` also sets `Locale.setDefault`, because Compose resources and number/date formatting read the JVM default locale. Stored values (preference values, brush names, toolbox tool ids, layer names, template and accent ids) stay English and are mapped to a label when shown. Components that build test tags from their label (`InkToolButton`, `DrawingChoice`, `ToolDialog`, reader actions, home icon buttons, sidebar items) take a separate English `tag`; in the editor use `rememberEnglishResources()`. In composables read strings with `stringResource` or `LocalResources.current` (lint fails on `LocalContext.current.getString`). Play language splits are off (`bundle.language.enableSplit = false`) so an in-app choice always has its strings. **Adding a language:** add `values-<tag>` copies of every strings file in both places, then add it to `AppLanguages.supported`; the build generates the Android locale list. User content (titles, typed text, OCR) is never translated.

## Data invariants

- Databases: `knotes.db` (notebooks, pages, settings; notebook JSON version 2) and `knotes-reader.db` (reader, WAL). **Never rename them**; they're private and renaming a live database risks the library.
- A pixel-erased filled shape becomes `fill-cut-v1` polygons, painted in one colour: when its border and fill differ it is stored as two (the fill, then the border). Their contours are wound by nesting so holes stay holes.
- Stroke engines are versioned (`jetpack-ink-v1`, `jetpack-ink-v2`, `shape-v1`, `fill-cut-v1`, …). Old ink must render unchanged; add a new version rather than changing an old one. `jetpack-ink-v5` (current) draws translucent single-coat strokes in passes split at direction reversals (`InkPassSplitter`, shared), so a marker darkens where it crosses itself, live and saved alike; v4 and earlier stay flat.
- `.folio` archives: ZIP with `manifest.json` and Zstandard-compressed JSON, format ID `application/vnd.folio.archive+zip`. Legacy `.knotes` archives and `Knotes-Backup-*.knotes` files must keep importing. JSON schemas are in `apps/docs/public/schemas`.
- The smart backup reads `NotebookStorage.openBackupSnapshot`, a private copy of `knotes.db` whose notebooks load each page on every access: go through `pages` as few times as possible and never keep them. Don't load the whole library or hold a transaction on the live database for a backup, and never open a connection that attaches it with Android's default error handler (it deletes the database on corruption). A new table or column must be added to `copyDatabase`.
- Backups and restores stream notebook JSON a page at a time (`NotebookStorage.writeNotebookJson` and `readNotebook`, limits in `BackupLimits`); never build a whole notebook or library as one `JSONObject`, string or byte array. A library backup counts only after `NotebookFiles.verifyLibraryBackup` reads it back. A new element that holds a file path must be added to `assetPaths` and to the path rewriting in `NotebookFiles`. Don't change the ZIP deflate level between entries: it corrupts archives on Android. A restore check that can refuse an archive belongs in the helpers verification shares (`requireLibraryManifest`, `libraryFolderIds`, `requireReaderFolders`, `requireUniquePageIds`). Long loops call `checkActive`. Temporary files in the cache are claimed in `ScratchFiles`, which removes a killed process's leftovers. A failed manual export deletes only a document the picker made for it (`NotebookFiles.saveBackup`).
- Imports must reject unsafe archive paths (zip-slip) and must never erase existing data.
- `library.json` holds every reader annotation: write, verify and restore it piece by piece (`ReaderSnapshot`, `LibraryJson`), never as one JSON tree, string or byte array. `ReaderSnapshot.writeJson` without folder ids must keep producing the bytes the backup signature was always made from. Restoring reader data stays one transaction.
- Live boards live in `files/liveboards/` (`index.json`, `<id>.json` with Excalidraw's own `elements`/`appState` strings, `<id>.jpg` preview). Keep Excalidraw's JSON untouched so boards stay openable in Excalidraw.
- Android cloud backup stays off (`allowBackup="false"`).
- Schema changes follow `docs/architecture/sqlite-migrations.md`.

## Platform pitfalls

- **Jetpack Ink mesh crash (Android 14, MNP1095):** keep `CanvasStrokeRenderer.create(forcePathRendering = true)` in `JetpackInkEngine.kt` when upgrading Ink. See `investigations/mnp1095-mesh-crash.md`.
- **R8:** release builds are minified. Keep rules for JNI and reflection libraries (Pdfium, zstd, Ink, PDFBox, Readium, ML Kit) are in `androidApp/proguard-rules.pro`. After adding or upgrading a library, test the release build: OCR silently broke until ML Kit's rules were added.
- **Analytics rules:** log through `AppAnalytics` only. Event parameters are short identifiers (`kind=pdf`), never user text: no note or book content, titles, file names or search text. The advertising ID and Privacy Sandbox ad permissions are removed in the manifest; keep it that way. Any new kind of collected data needs the privacy policy and the Play Data safety form updated first.
- **Two apps on one device:** debug = `com.allient.folio.dev` (`applicationIdSuffix`, name in `src/debug/res`), release = `com.allient.folio`. Different IDs mean different signing keys never clash. Dev builds never use Firebase (no Analytics or Crashlytics), whatever `google-services.json` contains. Code that needs the ID uses `context.packageName` / `${applicationId}`, never a hard-coded string.
- **Firebase config:** `androidApp/google-services.json` comes from the Firebase console and is git-ignored. The Google Services and Crashlytics plugins are applied only when it exists, so builds without it work and Firebase stays inactive. Analytics and Crashlytics share one user switch (`AppAnalytics`); report handled errors with `AppAnalytics.recordError(error, where)` (no user text), or `recordFailure` when the message may hold a file name or other user text (only the type and stack are sent).
- **Website analytics:** Cloudflare Web Analytics (cookieless), enabled when `PUBLIC_CF_BEACON_TOKEN` is set at build time (repository variable or secret `CF_BEACON_TOKEN`; the bare token or the whole snippet both work).
- **Permissions:** after adding a dependency, check the merged release manifest (`build/intermediates/merged_manifest/release/`) for new permissions or exported components.
- **Stale Gradle outputs** from the project's old folder name can break dex merging. `./gradlew clean` fixes it.
- **Office renderer fonts (`OfficeFonts.kt`, `office-renderer/src/main.js`):** the slide engine shapes text only with the faces it is given, and `exportSlideSvg` positions every character, which breaks Indic, Thai, Hebrew and Arabic shaping in the browser. Keep both halves: `OfficeFonts` hands the renderer a Noto font per script the document uses (phone `/system/fonts`, else Downloadable Fonts from Google Fonts via Play services, else the bundled Noto Sans Devanagari), and `shapeRuns` keeps one `x` per shaped run. Details in `office-renderer/README.md`.
- **Live boards (WebView + Excalidraw):** give the WebView `MATCH_PARENT` (Compose's default `WRAP_CONTENT` collapses the page); keep `currentItemStrokeVariability = "variable"` or Excalidraw ignores pen pressure; every pen down sent to the page needs an up/cancel or later strokes become pinch-zoom; capture previews with `PixelCopy` (`View.draw` can't see the GPU canvas). Details in `docs/features/live-boards.md`.

## Testing

Before you finish a change:
1. `./gradlew :androidApp:assembleDebug :androidApp:lintDebug`. Lint must have 0 errors.
2. `./gradlew :shared:testAndroidHostTest :shared:compileKotlinIosSimulatorArm64` if you touched `shared`.
3. The relevant device tests (`InkCanvasViewTest`, `NotebookStorageTest`, `NotebookFilesTest`, `LocalBackupTest`, `ReaderTest`, `NaturalBrushTest`, `TrashTest`). They keep app data on the device (`leaveApksInstalledAfterRun`).
4. For visible changes, check the screen on a tablet and at phone width. For releases, smoke-test the R8 build: library, editor, PDF with search and OCR, EPUB, export.

Known: 5 `InkCanvasViewTest` cases (selection drag, sparse shape erase, fill-cut) fail on `main` since the selection-bar and shape changes and need updating.

## Releases (Google Play)

Builds and uploads run on the maintainer's machine with fastlane. **Don't add app build or release workflows to GitHub Actions.**

- Store listing (`en-US`, `es-419`), icon, feature graphic and screenshots: `apps/mobile/fastlane/metadata/android/`.
- Signing: `apps/mobile/keystore.properties` (git-ignored) or the `FOLIO_UPLOAD_*` environment variables. Never commit keystores, passwords or `play-service-account.json`.
- Version code: highest code on any Play track + 1 (computed by fastlane). Version name: `FOLIO_VERSION_NAME`.
- In-app updates: flexible by default; immediate for update priority 4–5 or versions more than 30 days old (`UPDATE_PRIORITY=4 just play-production`).
- First-time setup (Play Console forms, data safety, service account, first manual upload): `docs/publishing/google-play.md`.
- Builds from before 2026-10-19 used `com.example.knotes` and install as a separate app.

## Website and CI

- `apps/docs` is deployed to Cloudflare Workers Static Assets (`apps/docs/wrangler.jsonc`, one environment, observability on) by `.github/workflows/docs.yml` on pushes to `main`. Pull requests only build. Each run posts to Slack `#eventos`.
- Repository secrets: `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`, `SLACK_WEBHOOK_URL`.
- **SEO and agent discovery:** shared facts (keywords, FAQ, crawler policy) live in `apps/docs/src/site.ts`. The build writes `robots.txt` (with Content Signals and AI crawler groups), `sitemap.xml`, `/.well-known/ai-catalog.json`, and, in `scripts/agent-files.mjs`, a Markdown copy of every page, `llms.txt`, `llms-full.txt` and the agent skills index (with SHA-256 digests). `worker/index.ts` runs in front of the assets: it returns the Markdown for `Accept: text/markdown`, adds Link headers and allows cross-origin reads of the agent files. `public/webmcp.js` registers WebMCP tools. Give every doc a `description` in its frontmatter (it becomes the meta description and the llms.txt line). Agent skills go in `public/.well-known/agent-skills/<name>/SKILL.md`.
- The privacy policy at `/privacy/` (`src/pages/privacy.astro`) is linked from the Play listing. Update it whenever permissions or data handling change.
- Landing page layout primitives live in `apps/docs/src/components/ui` (`Box`, `Stack`, `Grid`, `Container`, `Tablet`); design tokens in `src/styles/tokens.css`.

## Documentation index

Sources: [`docs/`](docs). Each file needs a `title` in its frontmatter; the website builds them under the same paths.

| Document | Topic |
|---|---|
| `architecture/modules.md` | Module rules, performance notes, iOS port order |
| `architecture/local-storage.md` | On-device storage, Trash, backup and import limits |
| `architecture/portable-format.md` | `.folio` archive format (and legacy `.knotes`) |
| `architecture/sqlite-migrations.md` | Database migration rules |
| `architecture/reader.md` | PDF and EPUB reader |
| `architecture/jetpack-ink-implementation.md` | Jetpack Ink integration |
| `architecture/ink-rendering-research.md` | Rendering performance research |
| `investigations/mnp1095-mesh-crash.md` | Android 14 mesh crash: analysis and fix |
| `features/pages-and-import.md` | Swipe to turn or add pages, page manager, PDF/EPUB as a notebook |
| `features/reader-writing-and-marks.md` | Reader pens, selection toolbar, word and stylus selection, mark editor |
| `features/live-boards.md` | Live boards: Excalidraw with Folio's pen filter, storage, pitfalls, limits |
| `features/languages.md` | The seven languages, how the app picks one, where the text lives, adding a language |
| `features/handwriting.md` | Convert to text: language detection, lines, handwritten fonts |
| `features/*.md` | Feature reviews (BOOX coverage, canvas tools, ruler and zoom window, tables and stickers) |
| `roadmap/*.md` | Planned preferences (themes, languages), responsive improvements |
| `testing/validation.md`, `testing/mirroring.md` | Test results, UI flow replays, device mirroring |
| `publishing/google-play.md` | Play Store setup and release process |
| `publishing/play-console-answers.md` | Copy-ready listing text and every Play Console form answer |
| `brand.md` | Brand kit and where the app uses it |

## Conventions

- Kotlin official code style. Match the surrounding code: naming, comment density and idioms.
- Commit messages: one short sentence in the imperative or descriptive style used in `git log` (for example "Table bar next to the table"). No prefixes.
- Keep docs in step with code. If behaviour, a command or a data format changes, update this file, the relevant docs page and the README if users would notice.
- Never commit secrets, signing material, device backups (`artifacts/recovery`) or screenshots of other apps.

### Reader Format preferences

PDF display preferences live in `reader-preferences` SharedPreferences. Confirm marquee
crops before saving; Cancel must preserve the prior crop. Crops transform the reading view
only; keep annotations in original normalized page coordinates and exports unchanged.
An applied crop hides Fit Screen/Fit Width until Reset; derive this from the persisted crop.

Split View uses `ReaderSplitPane.kt` for an independently owned secondary PDF/EPUB session.
Close its native session and remove its EPUB fragment on disposal. Horizontal means side-by-side;
Vertical means stacked. Reader landscape locks and split layout persist in `reader-preferences`.

ReaderActivity follows display orientation on API 36+ devices; do not add restricted-
resizability compatibility properties, which letterbox the reader. Landscape locks remain
available on Android 15 and earlier.

PDF Read mode supports hold-then-drag text selection and draggable range handles. Keep its selection toolbar non-modal so handles remain reachable. PDF underline variants live in the optional anchor JSON `underlineStyle` field; missing values mean solid.

Reader Normal mode has neither fit control selected. Fit Screen and Fit Width detect the
visible PDF content on a worker and trim blank margins (including scanned pages). Fit Screen
fits that content within the viewport; Fit Width fills its width. Reset clears fitting and
manual crop and returns to Normal. Reset Zoom clears zoom while retaining crop/fit settings.
