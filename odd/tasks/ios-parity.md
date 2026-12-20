# iOS parity: every Folio screen and function on iPad and Android

Branch `feature/ios-port`; delivery: ask-on-risk; runner: `bun run test:android`, `:shared:iosSimulatorArm64Test`, device tests (`just test-affected`), Xcode simulator build.

## Specs
- S1: "si crea todas las mistas de tal mera que ambos ios ay android porte toda la fucnionaidad que folio aready have" (create all the views so that both iOS and Android have all the functionality Folio already has). Same design as the Android app (brand kit, existing Compose screens): screens move to `shared/commonMain`; ink, PDF/EPUB engines and system services stay native behind interfaces.
- S2 (assumption): Android keeps working and its stored data and file formats do not change.

## Tasks
- P1 (S1) Library on iPad. Done: common SQLite storage, `NotebookHome`, folders, saved preferences, thumbnails with paper and ink, PDF/PNG export. Pending: native dialogs, localised native strings.
- P2 (S1) Notebook editor, core. Done: PencilKit, pages (add, reorder, duplicate, delete), all page templates and paper colours from shared code. Pending: infinite canvas, own templates, page tabs.
- P3 (S1) Objects and tools. Started: typed text and pictures (add, move, resize, delete; same fields as Android). Pending: fonts and styles, tables, sticky notes, shapes, lasso on objects, stickers, stamps, laser, recordings, study covers.
- P4 (S1) Reader. Done: PDF import, reading, search, saved page, contents, bookmarks, highlight and underline in Android's anchor format. Pen annotations (PencilKit per page, Android anchor fields) and annotated-copy sharing done. Pending: notes, covers, display adjustments, EPUB.
- P5 (S1) Files. Done: PDF/PNG export; `.folio` notebook export and import, and import of a library backup (notebooks and folders), checked both ways with Android. Books and marks of a library backup are restored, and a book gets its file back when the same PDF is imported. Whole-library export. Pending: automatic backups, import of Word/PDF as notebook, open-with.
- P6 (S1) Live boards, handwriting recognition and Beautify, Office import, analytics, updates. Pending.

## Gaps (audit of 2026-12-20, each checked against the iOS sources; migrate one by one)
- [x] G1 Pinch zoom on notebook pages (single-page layout; the scrolling layout does not zoom yet). Seen on the simulator.
- [x] G2 Insert, Take photo (builds; not tried: the simulator has no camera).
- [x] G3 New note sheet: own templates shelf (camera, gallery, first page of a PDF; centre crop, no crop dialog; also listed in the page Paper sheet), remembered paper/size/orientation, custom paper colour (also in the page Paper sheet), app version on About.
- [ ] G4 Convert to text: language choice. Beautify while writing: font, text size, language, second language, keep letters as ink.
- [ ] G5 Move a sticky note to another page.
- [ ] G6 Focus mode and toolbar customization.
- [ ] G7 Reader marks: colour palette, note on a mark, underline styles.
- [ ] G8 Reader: recognize a scanned page (OCR).
- [ ] G9 Reader: fit screen/width, marquee crop, contrast adjustments, export the adjusted PDF. The current margin trim zooms and can cut text off.
- [ ] G10 Reader: open-book tabs, customize toolbar, hide the bar while writing, footer (time, battery, chapter), contents filter chips and reverse order, landscape lock.
- [ ] G11 Infinite canvas navigator (map and zoom level).
- Platform differences, not ported: Play in-app updates; pen pressure curves and saved pen presets (PencilKit tool picker); S Pen/stylus buttons (Pencil double tap is the system's). Firebase needs `GoogleService-Info.plist`.

## Log
- L1 2026-12-19: "si crea todas las mistas de tal mera que ambos ios ay android porte toda la fucnionaidad que folio aready have"
- Size: about 29k lines of Android-only code against 11k shared; this spans several sessions.
- L2 2026-12-19: "en ui respecta look and fee de ios native compoentes"; user chose the mix: Compose content, native navigation, tool picker and reader ("prefiero al opciond e mexcla"). "contunua y acaba de protar todo".
- L3 2026-12-19: "continuia hasta migrar todo". Templates moved to shared code; the Android output was compared pixel by pixel with the old renderer on the MNP1095 (every template, five papers, three sizes: identical).
- L4 2026-12-19: "commit and push and contineu". `.folio` added with `com.squareup.zstd:zstd-kmp-okio` (iOS only). Fixed before enabling import: saving ink on iPad rewrote every stroke of the page as a plain pen and ignored lasso moves and eraser cuts (`updatedFrom`, PencilKit transform and mask). Lasso move and pixel eraser on the simulator: not exercised.
- L5 2026-12-19: "commit and push and continue". Fixed iPad book records to match Android (SHA-256 content hash, `pdf`, `{"page":n}` locator). Library restore tested with an archive built by the shared writers, not with one exported by an Android device.
- L6 2026-12-19: the iPad library backup was restored on the MNP1095 (isolated files and databases): two notebooks, one book with page, bookmark and highlight.
- L7 2026-12-19: "temrina todo lo que queda no necesita spreguntarme continua". A PKCanvasView must not be its own delegate (endless recursion, crash on first stroke).
- L8 2026-12-19: sticky notes, tables, shapes and a basic EPUB reader done. Pending: EPUB highlights and search, audio, infinite canvas, stamps, study covers, laser, fonts, import as notebook, open-with, automatic backups, handwriting recognition, live boards, Office import, Swift localisation.
- L9 2026-12-19: "quiero que contineus hasta acabar todo no neceista pedir aprobacion temrina todo que en ios todas la features de android que existena ctualnetne tambien fucnonen". Added and pushed: stamps, study covers, code blocks, laser, timer, import as notebook, open-with, recordings, handwriting to text, library covers, infinite canvas, smart backups. Seen on the iPad simulator: all but code block, laser, timer, open-with and playback. Handwriting recognition returned nothing for drawn test strokes: not verified. The software keyboard shows on the simulator when a notebook toolbar menu opens (not investigated).
- Still missing on iPad: live boards, Office import, Beautify, handwriting search, EPUB highlights and search, reader display adjustments, split view and progress panel, lasso over objects, pen gestures, own templates, fonts, note tabs, dimension and label lines, snapping, recordings following ink, Swift localisation, analytics and crash reporting.
- L10 2026-12-19: added and pushed live boards, EPUB marks and search, PDF display options, pen gestures, library search over typed text and handwriting, and translations of the native screens. Seen on the iPad simulator: all of them in English, the Tools menu in Spanish; other languages not looked at, handwriting recognition still not verified with real writing, scribble erase does not strike out typed text.
- Still missing on iPad: Office import, Beautify, lasso over objects, own templates, fonts and clinical symbols, note tabs, dimension and label lines, snapping, recordings following ink, flashcard queue across pages, page colour for many pages, reader crop and split view, Pencil buttons, analytics and crash reporting.
- L11 2026-12-20: added own picture as page template and paper for all pages, review of due study cards across pages, clinical symbols and the handwritten fonts in typed text, every Android shape with drawing scale, dimension and label lines. Seen on the iPad simulator: template set and removed, a review of two cards, the symbol row, a note in Caveat.
- Still missing on iPad: Office import, Beautify, lasso over objects, user-added fonts, note tabs, snapping and connectors, recordings following ink, page colour for selected pages, reader crop, contrast and split view, Pencil buttons, analytics and crash reporting.
- L12 2026-12-20: added Word and PowerPoint import through the system renderer (books and notebooks) and user-added fonts. Seen: a docx imported as a book through "open with", text shown, table borders not drawn. Not tried: pptx, import as notebook from Office files, adding a font, dimension and label lines on screen.
- Still missing on iPad: editable Office import, Beautify, lasso over objects, note tabs, snapping and connectors, recordings following ink, page colour for selected pages, reader crop, contrast and split view, Pencil buttons, analytics and crash reporting.
- L13 2026-12-20: added note tabs, multi-page colour and delete, reader split view (second book read-only) and reader laser. Seen: tabs switching notes, split view with two books. Not tried: multi-page actions, reader laser. Pencil double tap is handled by the system tool picker (not tried: no Pencil here).
- Still missing on iPad: editable Office import, Beautify, lasso over objects, snapping and connectors, recordings following ink, replacing ink with converted text, reader crop and contrast, pen button settings, analytics and crash reporting (needs a Firebase iOS config and a privacy policy update).
- L14 2026-12-20: "contnua con todo lo que falta". Added replace writing (with undo), beautify while writing (Caveat, Vision), box selection of objects with group move and delete, snapping and connectors (StickyConnectors moved to shared commonMain), recording ink times and playback veil, Office import as editable text, reader darker text and trim margins. Checks: iOS and shared tests, Android assemble, lint, StrokeIndexTest and ProfessionToolsDeviceTest on an emulator. Seen on the simulator: box selection and group move, beautify toggle, trim margins. Not seen: an actual replacement (Vision read nothing from drawn lines), playback veil, Office choice dialog, snapping.
- Differences left: box selection covers objects, not pen ink (PencilKit's lasso does ink); editable Office text loses the design (Android keeps it as a picture); margin trim zooms rather than crops; Pencil double tap is left to the system; analytics and crash reporting need a Firebase iOS config and a privacy policy update.
- L15 2026-12-20: Firebase deferred by the user but fully wired on iPad: only GoogleService-Info.plist is missing. Checked once with a well-formed fake file (Release guard lifted in a local build): the app starts and asks for consent; no real event or crash upload was tried. Also turned on the first-run field question on iPad.
- L16 2026-12-20: canvas pins and opening zoom, insert page before/after, rename bookmark, notebook layers. iOS and Android host tests passed. Seen on the simulator: pin save and jump, add and lock a layer. Not tried: insert page, bookmark rename, opening zoom, layer hide, reorder, rename, delete (covered by tests where Kotlin).
- L17 2026-12-20: "asegurate de hacer una migrcion uno a uno de las featrs que actulmente existe en android a ios". Audit written above as G1-G11.
- L18 2026-12-20: scroll layout, tags, page outlines, find in notebook, PDF page slider and handwriting list. A lazy stack of canvases sized by aspect ratio loops in layout: pages get a fixed frame. Shared tests passed; seen on the simulator: scrolling, Pages sheet, slider, Contents tabs.
