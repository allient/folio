# iOS parity: every Folio screen and function on iPad and Android

Branch `feature/ios-port`; delivery: ask-on-risk; runner: `bun run test:android`, `:shared:iosSimulatorArm64Test`, device tests (`just test-affected`), Xcode simulator build.

## Specs
- S1: "si crea todas las mistas de tal mera que ambos ios ay android porte toda la fucnionaidad que folio aready have" (create all the views so that both iOS and Android have all the functionality Folio already has). Same design as the Android app (brand kit, existing Compose screens): screens move to `shared/commonMain`; ink, PDF/EPUB engines and system services stay native behind interfaces.
- S2 (assumption): Android keeps working and its stored data and file formats do not change.

## Tasks
- P1 (S1) Library on iPad: common SQLite storage, `NotebookHome`, create/rename/move/trash notebooks and folders, settings. Inline. Pending.
- P2 (S1) Notebook editor, core: pages, pens, eraser, undo, page templates and colours over PencilKit. Pending.
- P3 (S1) Notebook editor, objects and tools: text, images, tables, notes, shapes, lasso, stickers, stamps, laser, recordings. Pending.
- P4 (S1) Reader: PDF screens and annotations over PDFKit; EPUB over Readium Swift. Started: PDF import (system picker), library Books tab, native reader with page controls, search and saved page, verified on the iPad simulator. Pending: annotations, contents, bookmarks, covers, book preferences, EPUB.
- P5 (S1) Files: import/export, `.folio` archives, backups, share and open-with. Pending.
- P6 (S1) Live boards, handwriting recognition and Beautify, Office import, analytics, updates (iOS equivalents where they exist). Pending.

## Log
- L1 2026-12-19: "si crea todas las mistas de tal mera que ambos ios ay android porte toda la fucnionaidad que folio aready have"
- Size: about 29k lines of Android-only code against 11k shared; this spans several sessions.
- L2 2026-12-19: "en ui respecta look and fee de ios native compoentes"; user chose the mix: Compose content, native navigation, tool picker and reader ("prefiero al opciond e mexcla"). "contunua y acaba de protar todo".
