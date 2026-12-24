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
- Out of scope now: MCP, editing, signing the installers, publishing.

- S10 (web app, first to ship; user, 2026-12-23): "quiero que la webapp sea la misma qpero brindar dos opciones la reocmendada usando la pagina de folio y la otras cuando no tengan conexiona internet." "I think wthis webapp will be first than desktop app the desktop app is teh ppleted version'" "trabaja e a webapp no es importane el mcp por ahora" "the webapp debe ser resonsive.. y contener la sfeature que si s epeude crear".
- S11 "wants live view of tablet drawing on the PC, MCP, sending books, GPU rendering", "same network only, no cloud; no pen on PC; first version read-only (page/PDF), editing with text blocks Excalidraw-style later" (notes of 2026-12-23), and "the desktop app is teh ppleted version'": the desktop app does at least what the web app does.
  - S11.1 Live view: with the tablet connected, the computer shows the note open there as it is written, follows its page (**Follow**) and marks the note. The person writes meanwhile: sharing goes on without its screen, with a sign and **Stop**. A paired computer needs no code.
  - S11.2 Only what changed is sent, and the kept encrypted copy follows, deletions and Trash included. A broken-off update never damages that copy.
  - S11.3 PDF and EPUB files dropped or chosen go to the tablet's reader library, with progress and a result, without opening there. `.folio` and `.knotes` files still open.
  - S11.4 A notebook or one page is saved as PDF with the system's dialog, also without the tablet.
  - S11.5 Full screen, folders, search, keyboard, dark theme and small windows, as in the web app.

## Tasks

- [x] T1 S1 S2: JVM target for `shared`, archive reader shared by iPad and desktop. Inline. 289 tests on the desktop, 291 on Android, iPad code compiles.
- [x] T2 S4 S5 S6: page renderer in `desktopApp` with tests. Inline. 8 tests read the pixels back.
- [x] T3 S2 S3 S4 S7 S8: the app window. Inline. 5 flow tests; 10,000 strokes at 60 frames a second on Metal (`:desktopApp:measureFrames`).
- [x] T4 S5: compare a page with Android's own drawing; docs. Inline.
- [x] T5 S2: icon, Mac installer, opening with a double click. Inline. The packaged app opened a file cold and while running, and left nothing after quitting.
- [x] T6 S7: encrypted copy, key in the Keychain or DPAPI, remove button. Inline. Risk item 2. 21 tests; the packaged app brought the notes back after a restart with the file deleted. DPAPI not run (no Windows here).
- [x] T7 S9: `:link`, the Android screen and the desktop dialog. Inline. Risk items 2 and 3 (a new permission). 12 link tests, 24 desktop tests, 2 device tests; a real library went from an emulator to the Mac. Not run: a physical tablet, Android 17's permission, finding a tablet with mDNS from Android.
- [x] T8 S10: `packages/viewer`, `ViewServer`, `BrowserShare.kt`, `/view/` on the website. Inline. Risk items 2 and 3. 9 server tests, 3 page tests, 5 device tests; real Chrome against an emulator: codes, library, search, live writing (0.26 s), PDF, book, phone and tablet widths, and the page from the tablet over plain `http://`. Not run: Safari, Firefox, Android 17's permission, a physical tablet. `/view/` is not published.
- [x] T9 S11.1 S11.2: `LinkSession` in `:link` (connection that stays, `FOLIOLINK2`), `LibraryFeed` in `shared` (what to tell, names by content), `TabletMirror` and `KeptNotes` on the desktop, `ComputerLink` sharing at app level. Inline. Risk items 2, 3 and 4. `LinkTest`, 5 feed tests, desktop flow tests against a real `LinkServer`, 4 device tests. The desktop code against Folio on an emulator: code, library, a pen stroke seen 0.07 s after it ended, a PDF sent and opened there, **Stop** from the reader. Not run: a physical tablet, Android 17's permission, Windows, a big library over real Wi-Fi.
- [x] T13 S11.1 S11.2 S11.3 (T9 and T10 reopened: an independent review found five blockers): see the log. Inline. Risk items 2, 3 and 4.
- [x] T10 S11.3: books over the same connection; `ReceivedBooks` shared with the browser. Inline. Risk item 2. Tested with T9.
- [x] T11 S11.4: `NotePdf`, its own small writer: Skiko has no PDF support. Pages are pictures, so their text can't be selected. Inline. Risk: none. 3 tests; macOS opens the files.
- [x] T12 S11.5: full screen, Ctrl/Command F, dates and the live mark on the cards, folders behind a button under 720 dp. Inline. Risk: none. Flow tests at 1180 and 480 dp.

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
- 2026-12-23, T9 to T12: the backup file that was sent whole each time is gone; both sides need this version (`FOLIOLINK2`), pairings stay valid. An infinite canvas follows what is written, not the tablet's zoom and position. The stroke under the pen shows when it is lifted, as in the web app. MCP waits ("no es importane el mcp por ahora").
- 2026-12-23, independent review of T9 to T12: five blockers and smaller points. Every test below failed on the code before, unless it says otherwise.
  - The computer took any device that answered to a tablet's name and accepted at once: a waiting book went to it and it replaced the kept notes. Now a person says **Same code** on the computer too (`aFalseTabletGetsNothingWithoutAYesHere`; `nothingHappensBeforeAYesOnTheComputerEither` and `anAnnouncementNeverHidesAnotherTabletOfThatName` need the new code and have no failing run).
  - **Forget** compared names, so a renamed computer stayed connected, and one that was calling still got in (`forgettingAComputerThatChangedItsNameCutsItOff`, `aComputerForgottenWhileItCallsIsNotLetIn`; `forgettingCutsOffTheComputerWhateverItsNameIsNow` needs the new code).
  - About 64 changes during one slow answer ended the call (`writingALotDuringOneSlowAnswerKeepsTheCall`; the limit for the computer's requests stays, `aComputerThatAsksForTooMuchAtOnceIsLetGo`, which passed before too).
  - Live boards had no sign (`LiveBoardSharingTest`, seen failing with the strip switched off; looked at on a tablet and at phone width).
  - A missing, damaged or unwritable kept picture was never asked for again, or silently not kept (`aPictureComesEvenIfItsNoteWasInTrashMeanwhile`, `aDamagedKeptPictureIsAskedForAgain`, `aFullDiskIsSaidAndLeavesTheKeptNotesWhole`).
  - Also: a transfer of over a minute ended the call (`oneThingThatTakesLongerThanTheSilenceAllowedStillArrives`), stop and start again lost track of leaving Folio (`stoppingAndSharingAgainStillEndsWithLeavingFolio`), deep JSON overflowed the stack (`hostileNestingIsAnOrdinaryRefusal`), an ended sharing could touch the next (`whatAStoppedSharingStillSaysIsNotHeard`, a guard: the race was not reproduced), a PDF is written beside its target and then moved (`aFailureLeavesThePdfThatWasThere`, a guard).
  - Left as known limits: the list in `docs/roadmap/desktop-app.md`. The review's advisories 3 and 6 were not passed on with their text, so they are not in it.
