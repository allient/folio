# Desktop app

Objective: a first Folio for Mac and Windows that opens Folio files and shows the notes read-only. Branch `feature/desktop-app`, worktree `../folio-desktop`, from `development` 5c42afc. Delivery: `ask-on-risk`; nothing is pushed without the user's word.
Tests: `:shared:jvmTest`, `:shared:testAndroidHostTest`, `:desktopApp:test`. Design notes: `docs/roadmap/desktop-app.md`.

## Specs

- S1 "work on the folio desktop app": Kotlin with Compose Multiplatform for desktop, sharing Folio's code (the choice recommended to the user on 2026-12-23).
- S2 Opens a `.folio` file (one notebook or a library backup), old `.knotes` files too, by a button or by dropping it on the window. A damaged or unsafe file shows a message and changes nothing.
- S3 Shows the notebooks with their folders and first pages, and finds them by title, tag and typed text.
- S4 Shows a notebook read-only: every page kind and object of the format, pages turned with keys and buttons, zoom; an infinite canvas can be moved and zoomed.
- S5 Pages look as on the tablet. Pencil, chalk, spray and paint brush use the same drawing as Android; the Jetpack Ink pens are approximated, because Ink has no Windows build.
- S6 Drawing uses the GPU (Skia).
- S7 "keep an encrypted copy": the computer keeps the notes encrypted, with the key in the system's own store, shows them at the next start, and has a button that removes them. In the clear they are only in a temporary folder while Folio runs.
- S8 Texts in the seven languages.
- S9 "contineu with misisnf task on te app": the tablet sends its library to the computer over the same network, encrypted, after the person compares a code once; only while its screen is open. (The plan in the design notes, agreed on 2026-12-23: same network, no cloud.)
- Out of scope now: sending only changes, sending books, live view, MCP, editing, signing the installers.

- S10 (web app, first to ship; user, 2026-12-23): "quiero que la webapp sea la misma qpero brindar dos opciones la reocmendada usando la pagina de folio y la otras cuando no tengan conexiona internet." "I think wthis webapp will be first than desktop app the desktop app is teh ppleted version'" "trabaja e a webapp no es importane el mcp por ahora" "the webapp debe ser resonsive.. y contener la sfeature que si s epeude crear".

## Tasks

- [x] T1 S1 S2: JVM target for `shared`, archive reader shared by iPad and desktop. Inline. 289 tests on the desktop, 291 on Android, iPad code compiles.
- [x] T2 S4 S5 S6: page renderer in `desktopApp` with tests. Inline. 8 tests read the pixels back.
- [x] T3 S2 S3 S4 S7 S8: the app window. Inline. 5 flow tests; 10,000 strokes at 60 frames a second on Metal (`:desktopApp:measureFrames`).
- [x] T4 S5: compare a page with Android's own drawing; docs. Inline.
- [x] T5 S2: icon, Mac installer, opening with a double click. Inline. The packaged app opened a file cold and while running, and left nothing after quitting.
- [x] T6 S7: encrypted copy, key in the Keychain or DPAPI, remove button. Inline. Risk item 2. 21 tests; the packaged app brought the notes back after a restart with the file deleted. DPAPI not run (no Windows here).
- [x] T7 S9: `:link`, the Android screen and the desktop dialog. Inline. Risk items 2 and 3 (a new permission). 12 link tests, 24 desktop tests, 2 device tests; a real library went from an emulator to the Mac. Not run: a physical tablet, Android 17's permission, finding a tablet with mDNS from Android.
- [x] T8 S10: `packages/viewer`, `ViewServer`, `BrowserShare.kt`, `/view/` on the website. Inline. Risk items 2 and 3. 9 server tests, 3 page tests, 5 device tests; real Chrome against an emulator: codes, library, search, live writing (0.26 s), PDF, book, phone and tablet widths, and the page from the tablet over plain `http://`. Not run: Safari, Firefox, Android 17's permission, a physical tablet. `/view/` is not published.

## Log

- L1 2026-12-23: "ok can you work on the folio desktop app meanwhile".
- The user's Xcode archives from the main checkout, so all work happens in this worktree.
- 2026-12-23: compared with Android's drawing of the same strokes (`DesktopReferenceTest`, emulator): 0 % different for pencil, chalk, spray and paint brush, 2 to 6 % for the Ink pens. That comparison found the capsule tip, the nib angle of its own and the see-through old pencils.
- Checks: desktopApp 15 tests, shared 289 on the desktop and 291 on Android, iPad code and tests compile, Android lint 0 errors. Not done: Windows, a real notebook from a tablet, installers, iPad tests run.
- Next, with the user: whether notes are stored on the computer, then connecting to the tablet.
- L2 2026-12-23: "no mentioned ipdad yet continue with desktop app" (the iPad is not mentioned on the published site yet).
- L3 2026-12-23: "keep an encrypted copy.  are notes encrypten on tablet? how they can be desencrypted?" S7 rewritten; it used to say nothing is kept.
- L4 2026-12-23: "contineu with misisnf task on te app".
- 2026-12-23, independent review of T7: two blockers. A caller could see the code and hang up, unseen, until codes matched (now five calls without a yes stop new computers); cancelling on the computer left the old question on the tablet for two minutes (now withdrawn at once). Both have tests. Smaller points fixed: answers belong to one question, whole-greeting deadline, address follows the network, one file opened after another, an older kept copy stays removable. Left: sending has no timeout of its own; leaving the screen ends it.
- 2026-12-23, web app: the browser compares a code every time and only one browser is shown at a time. **Show on a computer** appears in dev builds only until the desktop app ships.
- 2026-12-23, independent review of T8: three blockers, fixed and tested. A double tap on **Same code** also approved the next caller (a yes now counts only after its question was there for a second); turning the reader ended the sharing; a book with a name over 100 characters lost its ending and was refused. Also fixed: the sign with Stop shows in the reader too, a caller that never reads can't hold the place of the next, six connections per address, pings on their own thread, files of broken-off transfers are removed.
- L5 2026-12-23: "pidele a otro agente que contienu trabajando con la desktop app porque siento que flatan fucnioanlidades solicidas" (work continues on `feature/desktop-app-next`).
