# Library redesign: web app and desktop app

Objective: the library in the browser (`packages/viewer`) and in the desktop app looks and works like a library, in Folio's own style, and the browser can organise it.
Branch `feature/library-redesign` (from development). Delivery: merged locally when the user asks; nothing is pushed without their word. Tests: `bun run test` in `packages/viewer`; `./gradlew :link:test :shared:testAndroidHostTest :shared:jvmTest :desktopApp:test`; device test `BrowserShareTest`.

## Specs

- S1 "Add logo here": Folio's mark next to the name, web and desktop.
- S2 "allor to sepaarre notebooks inite ones and books": notebooks, infinite canvases and books are told apart, each in a section of its own and with a filter ("aff filters").
- S3 "here 3 dots with optiosn": a menu on every note, book and folder.
- S4 "allow show favoties ones, folders, allow rename move reorganize make favorite liek on android home copy reoganize folsers": favourites, folders (new, rename, move into each other), rename, move, copy, from the browser.
- S5 "use modla and drag and drop modals... more amigabel": dialogs for these, for sending books (drop area) and for downloads; notes, books and folders can be dragged onto a folder.
- S6 "make easier to undestand how donwload files": download says what the file is for, how far it is and where it went.
- S7 "the experience of book also can be betetr likae a library": covers standing on shelves, author, progress, favourites, download.
- S8 "no seeems responsive mobile friely and sidebar?": on a phone the sidebar is a drawer; one top row; nothing cut off at 360 px.
- S9 "teh ui mroe folio feeling .. smae desktop app shouls look betetr": brand colours, Geist, the folder drawing of the tablet; the desktop app follows the same design.
- S10 (safety, assumption): a browser that sees one note changes nothing. It can never delete or put in Trash. The question on the tablet says that it can organise. Old page with new tablet and new page with old tablet both work.
- S11 "thsi resizing of cards no looks great": every card of a section has the same frame, whatever the shape of the page; a landscape note lies whole inside the frame, on the tile ground. Cards are smaller on a phone, so several fit on one screen.
- S12 "me gustari que en la tablet yo le prenda si se apaga a tablet apagar no siemrpe encedido": sharing starts only on the tablet, ends with the screen off or Folio left, and after 10 minutes with nobody connected; it never starts by itself.

## Design

- Colours: the tokens of `FolioColors` (light and dark): Background `#FBF8F2`, Sidebar `#F6F1E6`, Surface `#FFFFFF`, Ink `#1E2B28`, Muted `#66716D`, Hairline `#E6E1D6`, Sage `#2F7A68`, AccentSoft `#E3EFEA`.
- Type: Geist only. Page title 28/600 with slight negative tracking, section heading 17/600, item title 15/600, details 13/400. Sentence case everywhere, no capitals, no middle dots as separators where a second line does.
- One bold idea: **things look like what they are**. A notebook has a bound left edge (a 7 px band of darker paper, square corners on the left, round on the right). A canvas is a wide sheet without edge, 4:3, on a dotted ground. A book is its cover, standing with its foot on a shelf board that runs the whole width of the row, with a thin progress line on the board. Folders use the tablet's folder drawing in their own colour (`FolderArtwork`). Everything else is quiet: no shadows on cards, one accent.
- Left aligned. Sidebar (248 px): logo, Library, Recent, Favorites, Folders (tree with + ), at the foot the tablet's name with its state. Main: search and the one filled button (Send books), title, filter row (All, Notebooks, Canvases, Books with counts), sort and grid/list, then Folders, Notebooks, Canvases, Books.

```
| F Folio     | [ Search            ]        [Send books] |
| Library     | Library                    Last edit v  # = |
| Recent      | (All) (Notebooks 12) (Canvases 5) (Books 3)|
| Favorites   | Folders    [Work] [Study] [+ New folder]   |
| Folders   + | Notebooks  |▯ |▯ |▯ |▯                    |
|   Work      | Canvases   [ : : ] [ : : ]                 |
| * My tablet | Books      ▮ ▮ ▮ ▮  _____________________ |
```

- Reviewed against the brief: cream and sage are the brand's, not a default; the shelf is only for books, so it says something; the grid is not one identical card repeated.

## Tasks

- [x] T1 (S1, S2, S3, S5-S9) web app: design, sections, menus, dialogs, drag and drop, drawer, downloads. Inline.
- [x] T2 (S4, S6, S7, S10) tablet side: books, favourites and changes for the browser. Inline. High risk (stored data, contract): independent verifier.
- [x] T3 (S1, S2, S3, S9) desktop app library. Delegated: independent surface (`apps/mobile/desktopApp`), runs in parallel.
- [x] T4 docs, AGENTS.md, checks, Folio Dev on the tablet.
- [x] T5 the right side of the web app ("esta parte ui d ela derecha no s eve bien ... no esta distirbuido corrretcamente espacios y horizontal pading") and a language picker ("make it multilnaguage too"; "use sam elanguage kipu is compatible": Kipu, checked, has English only, so Folio's seven). Inline. Checks: 9 unit tests; Chrome with a stand-in tablet from 390 to 2560 px, seven languages at three widths.
- [x] T6 uploading a book to the tablet failed; the connection cards centred in the web app, on the tablet and in the desktop app ("center improv eui also on app ... falla caragr pdf o enviar un book a la tablet"; "no diga enviar a la tabet mejro algo como garca": the actions now say Upload / Cargar). Inline.
- [x] T7 "allow compress and expand folders tree ... useras can habe a lot of folders" (web, Android and iPad sidebar, desktop); "why they do nto have same height" (book covers); "name it just Canvas", then "infinite canvas". Inline.
- [x] T8 "do this just alow seelct epub + pdf? do they also allow to open docx as notbeook or import notebooks [Image #102] or power poitns ad notebooks maybe we can have 32 optiono 3 [Image #103] .also on thsi modal on android At bottom i wan the Follio drop that oepn modla and user select folio drop is the open in browser or usign desktop app ooe an big modal to show how do it for now hide usign app because app is not completed yet just hide it as option and remove from here [Image #104]", "FolioDrop". Inline.
- [x] T9 "based on last changes do a recheck also of desktop app and improve it after taht install it on my pc". Inline.
- [x] T10 the lasso takes dots inside a box (issue #36, a reply there). Inline. d9586aa.
- [x] T11 only some pages of a notebook as PDF (issue #37), on Android, in the browser and in the desktop app. Inline. 134fa4e.
- [x] T12 docs, README and landing page with FolioDrop. Inline. Not published: it goes live with the release that has FolioDrop.
- [x] T13 MCP server in the desktop app, with instructions to copy, and desktop installers in the release workflow. Inline. Tested on Mac; the workflow and Windows have not run yet.
- [x] T14 (L7) connected or disconnected, with a dot and the time of the last sync, on desktop and web. Inline.
- [x] T15 (L8) the tablet's reading of handwriting goes to the computer, for its search and for assistants. Inline.
- [x] T16 (L9) updates of the desktop app. Inline. High risk (installer): independent verifier.
- [x] T17 (L10) a shorter welcome, and a quiet screen while kept notes open. Inline.
- [x] T18 (L11) holding the picture of FolioDrop for 3 seconds opens Show on a computer, in every build, told nowhere in the app. Inline.
- [x] T19 (L11) release.yml builds a .dmg and an .exe, also by hand from any branch without a release. Inline. High risk (delivery).
- [x] T20 (L11) one Folio at a time on a computer, and the three open points of T16. Inline. High risk (kept notes, installer).
- [x] T21 (L11) 1.0.58 ready: version, changelogs, docs, website without iPad or desktop, whole suite. Tag and push only with the user's word.

## Log

- L1 (2026-12-23, user): "merge to main and later improve thsi Add logo here [Image #87] , for lib of books also impove the ui /frontend-design [Image #88] use modla and drag and drop modals... more amigabel also allor to sepaarre notebooks inite ones and books... make easier to undestand how donwload files... here 3 dots with optiosn [Image #89] aff filters ... nmore ui and ux intuitive like a library also improve thsi [Image #90] allow show favoties ones, folders, allow rename move reorganize make favorite liek on android home copy reoganize folsers the experience of book also can be betetr likae a library ... teh ui mroe folio feeling .. smae desktop app shouls look betetr"
- L2 (user): "no seeems responsive mobile friely [Image #91] and sidebar?"
- Only the web page itself went to main (cb0a01d, live at /view): a whole merge would have published the iPad text of the privacy policy.
- L3 (user): "thsi resizing of cards no looks great [Image #92]" (a landscape note made a short card beside tall ones). Added S11.
- L4 (user): "otra cosa que me preocupo el cloal server esta siempre encendido??" and "me gustari que en la tablet yo le prenda si se apaga a tablet apagar no siemrpe encedido en al tablet yo le active". Added S12 (`IdleStop`, also for the computer link).
- T2 checks: `LibraryChangeTest` 8, `BrowserShareTest` 13 on the emulator. With a real Chrome against Folio Dev on the emulator: folder, copy, rename, drag, move, favourite, two downloads; all still there after a restart. Screen off ends the server (HTTP 200, then no answer, also after opening Folio again).
- T1 checks: 8 unit tests; a scripted run of every menu, dialog, drag, filter, sort, search, keyboard and phone width (360 px; de, hi, fr) with a stand-in tablet; an older Folio gets no new questions.
- Independent review (2026-12-23): no lost ink and nothing beyond the shared note. One blocker, fixed with a test seen failing first: a browser that left while another one's question was showing was still taken for watching, so sharing did not end. Also fixed: writing within a frame of a browser's rename could take it back (`keepingChangesSince`), the book list asked the disk again on every stroke, a name could be cut through an emoji. Left open: a note edited in the reader's study mode and from a browser at once becomes an "(unsaved copy)"; a failed save of a book change shows only on the tablet; **Show on a computer** does not end by itself while its own screen is open.
- T3 checks: 49 desktop tests with a simulated tablet; pictures at 1280, 900 and 480 dp in both themes. Not tried in a real window with a real tablet, nor on Windows.
- T6 (2026-12-24): `WebSocket.kt` refused frames with a 64-bit length. Every full 64 KB piece of a book needs one, so any book of 64 KB or more ended the connection; the old test sent 60,000 bytes at a time and the first check only used a stand-in tablet. The test now sends the biggest message and was seen failing first. The web app also sends 32 KB pieces, which an older Folio accepts. Real Chrome against Folio Dev on the emulator: PDFs of 20 KB, 3 MB and 60 MB, a broken file refused, and a PDF downloaded there and uploaded again (same bytes), all on one connection. The slip with the code is shared (`LinkSlip.kt`).
- T7 (2026-12-24): folding is kept per browser and in the tablet's home preferences. Covers share one 5:7 frame; portrait ones fill it (sides or ends cut a little), lying ones are shown whole.
- T8 (2026-12-24): the web app uploads files as a book, a notebook or a Folio file (new question `ADD`; an older Folio still gets books). **FolioDrop** in the library's **+** opens a window with numbered steps; the Preferences row has the same name; **Show on a computer** is hidden. Checked: 11 web tests, scripted runs with a stand-in tablet in seven languages at three widths, 23 device tests, and real Chrome against Folio Dev on the emulator: PDF, Word, PowerPoint (both looks), EPUB, a downloaded `.folio` sent back, damaged files refused; all landed in the open folder.
- T9 (2026-12-24): the desktop app uploads files in the same three ways as the web app (`FOLIOLINK3`: an older Folio Dev and this app no longer connect), speaks seven languages, remembers order, view, folded folders and window size, and its welcome screen is centred. **Show on a computer** stays hidden; in Folio Dev a long press on FolioDrop's title opens it. Checked: 52 desktop and 33 link tests, 23 device tests, lint, shared tests, iOS compile, and the desktop code against Folio Dev on the emulator with real files (PDF, EPUB, Word, PowerPoint as text; damaged ones refused; all in the open folder and shown back here).
- T9, later (2026-12-24, "maybe should show + green button as on tablet"): **Upload** moved from the sidebar to a green + at the bottom right; the key is read from the Keychain once per run, since macOS asked at every read.
- L5 (2026-12-24, user): "I want you to update docs and landing also tell thsi foliodrop feature. check this request [About the lasso, could you tell us a bit more? inside a big box i had many dots iwanted to select the dots but every time i try to apply lasso on dots it select the whole box, you can try it out on you own. i did it with finger] also do thsi https://github.com/allient/folio/issues/37 on the app also on webapp and desktop alow this kind https://github.com/allient/folio/issues/37"
- T10: three tests seen failing first; causes: a loop inside a filled shape always hit its fill, and a tap took the shape by its box. 135 device tests ran together (canvas, index, groups, connectors, FolioDrop, page manager); all passed but one new page manager test, whose own taps were wrong; it passes since.
- T11: 10 checks in Chrome with a stand-in tablet (an older Folio is never asked), `BrowserShareTest` and `PageManagerScrollTest` on the emulator, 55 desktop tests, and by hand on the emulator: pages 1 and 3 of 3 gave a PDF of two. The iPad app has no PDF of selected pages yet.
- L6 (2026-12-24, user): "implment mcp serve ron desktop app allow read and allow operacion now you cna on desktop also include isntructions how install mcp server or command or isntructions that can be copied ans users paste on agents so they know how install mcp server on desktop app", "also condifure cic cd"
- L7 (2026-12-24, user): "I think desktop and webapp need to have a label and connecte dor diconneted with  color and a point red or green analso last synced at .. .. so it is mor eintutive"
- L8 (2026-12-24, user): "improve thsi too", about: "the tablet can already turn handwriting into text for its own search (Search handwriting), but that text isn't sent to the Mac yet."
- L9 (2026-12-24, user): "Somehting important is how i cna manage folio app updates when a new desktop aversion is launched can have automatic or a button to [picture of Ghostty's app menu with Check for Updates...] and it allow donwloasd nad how install or manage updates  also a lebel when new aupdated availbale .."
- T14-T16: desktop, shared and web tests, 27 device tests on the emulator, 11 checks in Chrome with a stand-in tablet. The updater swapped a small app from a disk image in a test, and a copy of the real app showed the menu item and asked GitHub; no release has desktop installers yet, so a whole update of the real app has not run. Nothing ran on Windows.
- T16 check: an independent verifier found 3 blockers (a file that is not Folio could still be opened by hand, a cancelled download could not be started again, releases past the first 30 were not seen) and a cleanup that followed links; all fixed with tests, and its recheck passed. 76 desktop tests pass. Open, minor: the cleanup of old downloads stops at a folder it cannot read; Download does nothing while the daily check is running; any failure to open the disk image, such as a full disk, is told as "not the Folio that was published". Not run: Windows, and a whole update of the real app from a published release.
- L10 (2026-12-24, user): "improve thsi ui it is too verbose", with a picture of the desktop welcome shown faded while the kept notes opened. The welcome has one line and two actions; the Wi-Fi and the steps are in the next dialog. While notes open only the mark and "Opening your notes…" show. 77 desktop tests pass.
- L11 (2026-12-24, user): "lets do somehting on the app on  drop modal add a featire if i press long on top image for 3 second swithch to connetc with computer. so ithsi is not availble fr all just for me and so on app user do not know about desktop app. on cic allow build exe and dmg so i cna test it and install it also allow the upgarde version of desktop app too work andprepare 58 version to ve deployed and released. is it clear"
  - T18: tried on the emulator with real touches (2.5 s nothing, on the title nothing, 3.5 s opens it). No automatic test: the app has no Compose test library.
  - T19/T20: independent check, no blockers (12 starts at once, 160 random orders of the updater, all event and input combinations of release.yml, actionlint clean). Two of its advisories fixed: a file asked for while the first Folio closes or starts is not lost, and a dry run keeps no installer. Then not run: anything on Windows, and the workflow on GitHub.
  - T21: Android results in docs/testing/validation.md. Installer runs on GitHub: 51674829404 passed on Windows (tests, .exe, the built app answers MCP); nobody has opened its window on a PC. Found there and fixed: an assistant's question waited for the connection to close, which Windows sometimes does not tell, and the window tests ran on several threads. No Mac machine was free on GitHub in four of the runs; the .dmg was built and checked on the maintainer's Mac.
  - 2026-12-24, user: "do tagging now". A .dmg GitHub cannot build is added to the Release from the maintainer's Mac, built from the tag.
