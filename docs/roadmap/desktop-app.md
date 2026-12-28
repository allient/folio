---
title: Desktop app
description: An early first version opens Folio files read-only. Connected to the tablet it shows notes live, stays up to date, uploads files and saves PDFs. Assistants such as Claude can read the notes and the marks in books, and suggest additions, through MCP.
---

# Desktop app

**Status: released with Folio 1.0.61** for Mac (Apple silicon and Intel) and Windows (beta). For people who use it: [Folio for Mac and Windows](../features/desktop-app.md). This page is how it works, and the plan it came from.

## What works now

`apps/mobile/desktopApp`, run with `just desktop`:

- Opens a `.folio` or `.knotes` file (a notebook or a whole library backup) with the button, by dropping it on the window or, once installed, with a double click. A damaged or unsafe file shows a message and changes nothing.
- **Get notes from tablet**: connects to an Android device on the same network whose **Show on a computer** screen is open, and shows its notes, live. It opens from the **Mac or Windows app** tab of **FolioDrop** and from Preferences. See [Connected to the tablet](#connected-to-the-tablet).
- **Follow**: the note open on the tablet opens here and its page is followed, while it is written. Turning a page, scrolling or opening another note stops that; the **Follow** button starts it again. The library marks the open note.
- **Upload files** (`Upload.kt`), with the green **+** at the bottom right as on the tablet, or Ctrl / Command U: a window asks whether they become a book (PDF, EPUB), a notebook (also Word and PowerPoint, with their exact look or as editable text) or are a Folio file; then the system's dialog chooses them. They go to the folder that is open, one after the other, with progress and a result. Files dropped on the window skip the question: PDF and EPUB become books, Word and PowerPoint notebooks, and a Folio file is opened here. A backup of a whole library is refused with the way to restore it on the tablet. Without a connection it asks for the tablet first.
- **Save as PDF**: the notebook, the page on the screen or chosen pages (`PagesDialog.kt`; Shift takes a row of them), with the system's dialog, also from the kept copy. Each page is a picture 2400 pixels wide, because Skiko has no PDF support: its text can't be selected. An infinite canvas is one page.
- **Library** (`LibraryScreen`, `LibrarySideBar`, `NoteCards`; what shows is worked out in `LibraryShelves`): the sidebar has Library, Recent (what was opened on the tablet, the last first), Favorites, the folder tree in the folders' own drawing and colour, the actions, and at its foot whose notes these are and whether the tablet is connected. In a window under 720 dp it is a drawer; Escape or a click beside it closes it.
- The folders inside the current one come first, then notebooks and canvases in sections of their own, with a filter (All, Notebooks, Canvases, with counts), an order (Last edit, Date created, Name) and a grid or a list. The order, grid or list, the folded folders and the size of the window are remembered (`ViewSettings`, a small file beside the kept copy that holds no names of notes); the filter lasts until Folio closes. A folder also shows what the folders inside it hold. A notebook has a bound left edge, a canvas is a wide sheet on a dotted ground. Every card of a section has the same frame: a wide page lies whole inside it.
- Every note has a menu, on its three dots or a right click: **Open**, **Save as PDF**, **Choose pages for a PDF…** and, when it is in a folder that is not the one showing, **Show in folder**. Nothing here renames, moves or marks a note: the tablet's notes are only read.
- The search looks at titles, tags, typed text and page outlines, inside the place that shows, and at the names of folders.
- Shows pages and infinite canvases read-only. Keys: Page Up / Page Down or the arrows turn and scroll, Ctrl or Command with + − 0 or the wheel zooms, F11 (Control Command F on a Mac) is full screen, Ctrl or Command F searches, Esc goes back.
- Keeps the last library, opened or received, on the computer, encrypted, and shows it at the next start. **Remove from this computer** deletes the copy and its key.
- **Connected or not**: a green or a red dot with its word, the tablet's name and when the notes were last the same as on the tablet, at the foot of the sidebar; the dot and the word also show above an open note and in a narrow window. Kept notes say when they were last synced, and a button there connects again.
- **Handwriting is searched** once the tablet has read it: with **Preferences → Search handwriting** on there, the text goes to the computer with the list of pages (an optional field, so older versions still connect), and is kept encrypted with the notes.
- **Updates**: see [Updates](#updates).
- **Connect an assistant**: a local MCP server for Claude, Codex and others, off until it is turned on. See [MCP](#mcp).
- Speaks the eight languages of Folio, following the computer (`desktopApp/src/main/composeResources/values*`).
- In the clear, notes are only in a private temporary folder while Folio runs; it is removed on closing, or by the next start after a crash.

The kept copy (`KeptLibrary`, `EncryptedFile`) is in the app's data folder: one file, `library.enc`, for an opened file, or the folder `notes` for a tablet (`KeptNotes`: one file for each page and picture, named with a keyed hash, and an index replaced at once after them, so a broken-off update leaves the old library whole). Both are AES-256-GCM in 64 KB pieces, each tied to its place, so a changed or cut-off file is refused. The key is random, made on this computer, read once while Folio runs (`ReadOnceVault`), and lives in the macOS login keychain or, on Windows, in a file protected by the Windows account (DPAPI). So the person's login opens the notes, and there is no password to forget. A copy whose key is gone cannot be read, by anyone; the original on the tablet is untouched and is opened again. It protects a lost disk, a copied file or another account, not a computer where someone is already logged in as the person.

Installers: `just desktop-dmg` makes the Mac one (80 MB, with its own Java) in `desktopApp/build/compose/binaries/main/dmg`. It is not signed (only the release workflow signs), so another Mac refuses it, and macOS asks, after each new build, whether Folio may read its key in the Keychain (**Always Allow**); the kept notes show once that is answered. The Windows one (`:desktopApp:packageMsi`) has to be built on Windows. A version tag builds both on GitHub and adds them to its Release (`.github/workflows/release.yml`, job `desktop`) when `desktopApp/` or `link/` changed since the tag before. `./gradlew :desktopApp:sampleLibrary` writes a library with one of everything to try. After adding a dependency, run `:desktopApp:suggestRuntimeModules` and update `modules(…)`, or the installed app may lack a part of Java that `just desktop` has.

How it draws: each page is recorded once on a worker (`PagePictures`) and replayed by the GPU at any zoom; an R-tree in the recording skips what is off the screen. On an Apple silicon Mac (Metal), 10,000 strokes move at 60 frames a second (`./gradlew :desktopApp:measureFrames`). `AndroidLookTest` compares every pen with a picture Android drew: pencil, chalk, spray and paint brush are the same; the pens drawn by Jetpack Ink on Android differ in 2 to 6 % of their ink, mostly at the edges.

Not there yet: editing, books of a backup (it holds no book files), recordings, study mode, signing, and any test on Windows. Typed text uses the computer's nearest font to Android's, so line widths can differ a little.

## What it is for

1. See and search every note on the computer, read-only at first.
2. Send books (PDF, EPUB) from the computer to Folio by dropping them on the window.
3. Watch on the computer, live, what is drawn on the tablet.
4. Let an assistant such as Claude read the notes through MCP.

## Decided so far

- Mac and Windows first; Linux perhaps.
- Both devices are on the **same network**. No account, no server, no cloud.
- **No pen on the computer.** Handwriting is made on the tablet.
- The first version does **not edit**. Notes are shown read-only, as a page or a PDF. Editing with text blocks and shapes, in the style of Excalidraw, may come later.
- Drawing must use the GPU.

## Technology

**Proposed: Compose Multiplatform for desktop.** It reuses Folio's Kotlin: models, notebook JSON, search, templates, themes and the library screens in `shared/commonMain`. A Rust app (gpui, iced, egui) would have to write all of that again and keep two readers of the format in step.

GPU: Compose for desktop draws with Skia through Skiko, which has Direct3D (Windows), Metal (macOS) and OpenGL (Linux) back ends, with software drawing as a fallback. Rust is not needed for that.

The iPad branch (`feature/ios-port`) should be merged first: it already moved the storage rules, the JSON reader and more of the library to common code.

**Jetpack Ink is not enough on the desktop**, so the app draws the pens itself (`InkOutline.kt`). As of 1.1.0-alpha14 its JVM build has native libraries for Linux and macOS on Apple silicon, none for Windows, and `ink-rendering` has no JVM artifact.

## Showing the notes

| Way | For | Against |
|---|---|---|
| **The tablet sends each page ready to show** (PDF, or a picture of its ink) | Looks as on the tablet; small work; right for read-only | Bigger transfers; made again when the page changes |
| The computer draws the strokes itself | Sharp at any zoom; needed for editing and for a sharp live view | Pencil, chalk and spray need their own renderer that looks the same |

Start with the first. DOCX is possible only for typed text: ink and shapes would be pictures in it, so PDF is the better read-only form.

## Connected to the tablet

- New computers are let in only while **Show on a computer** is open. With one connected the person can leave that screen and write: a sign with **Stop** shows on every screen (above a live board, not on it), and leaving Folio ends it. The device is announced with mDNS (`_folio._tcp`); where a network blocks that, the address on the tablet's screen is typed on the computer. `./gradlew :desktopApp:findTablets` lists what a computer finds.
- The first time, both show the same six digits and the person agrees on both, because any device can announce a tablet's name: before the yes on the computer nothing is asked for, sent or kept. On either side a yes counts only a second after the question came up. The two then share a secret, so later calls need no code. **Forget** on the tablet ends that, and a connection that is on, whatever the computer is called by then. When a tablet with the name of a paired one does not know the computer, the dialog warns that it may be another device and asks for the code; two tablets that announce the same name are listed with their addresses.
- Everything after the greeting is encrypted (P-256 key agreement, AES-256-GCM, new keys for every call). Each side commits to its key before the digits are known, so somebody in the middle has one guess in a million per call, and after five calls without a yes the tablet answers no new computer until sharing starts again. The greeting itself shows the two device names to the network.
- **What travels** (`LibraryFeed`, `LinkSession`, `TabletMirror`): the tablet names every page after its content and tells the folders, the notes, their pages' names, and what is open. The computer asks for the pages, pictures and fonts it lacks, the open note first. A stroke sends one page; a note in Trash or deleted goes away. Recordings, attached files and books stay on the tablet; of the books only what is marked in them travels (`BookMarks`), named after its content like a page.
- The computer can send files to add, and suggest a text or sticky note for a page (`Suggestion`), and nothing else: it cannot change or delete a note. A suggestion is added only by a yes in the tablet's own dialog, which shows all of it (`SuggestionDesk`); **Add** works once its end has been on the screen. Text that hides something (invisible characters, more than 16 spaces or 2 blank lines in a row) is refused on both sides. `LinkAsk.WITHDRAW` takes a waiting question back when the switch is turned off.
- **Older versions:** a 1.0.62 computer ignores unknown fields but hangs up on an unknown kind of news, and a 1.0.62 tablet answers an unknown ask with `NONE`. So `MAGIC` stayed: the tablet says in optional fields that it has books and takes suggestions, the computer asks only then, and the outcome of a suggestion goes only to the computer that made it.
- What a file becomes travels with it, as from the browser, and both go through the same checks and imports (`AddedFile`). The tablet checks every request against the notes that are not in Trash; a peer never names a file by its path.
- One computer at a time: the one that was allowed last.
- A side that says nothing for a minute is gone; while something big is on its way, each piece that leaves counts.
- A picture that was missing, damaged in the kept copy or refused is asked for again when its note changes and at the next connection. When the kept copy can't be written (a full disk) the computer says so, the older copy stays whole, and the notes go on live.
- Known limits: one new computer is asked about at a time, for up to two minutes, and others wait; the codes must be agreed on within that time; what is written is shown when the pen lifts; a picture missing on the tablet too is asked for again with each change; a computer keeps the pairing of a tablet that forgot it.
- Android 17 asks for the local network permission on that screen; macOS asks once too.

## Connecting the two: the plan

- The devices find each other on the local network (mDNS) and are paired once with a QR code or a short code.
- Everything between them is encrypted, and only paired devices are answered.
- The tablet serves its notes only while Folio is open, or while the person has turned sharing on. Android limits background work, so this has to be tested early.
- First version: notes go from tablet to computer, books from computer to tablet. One direction each, so nothing can conflict.
- Editing on both sides needs more first: a version per page, a record of deletions and rules for conflicts. Today a notebook has one `updatedAt`. Never lose ink: a conflict keeps both, as `NotebookStorage.saveChanges` does.

## Live view: draw on the tablet, see it on the computer

Built for finished strokes: the page travels again after each one and is drawn by the computer. The stroke under the pen, before it is lifted, does not show yet. What was planned:

| | Send the strokes | Send video of the screen |
|---|---|---|
| Picture | Sharp at any size | Compressed |
| Data | Very little | Much more |
| What is shared | Only the note, never notifications or other apps | The whole screen, with Android's permission each time |
| Needs | A renderer on the computer | A video encoder and player |

Send the strokes: points while the pen moves, then the finished stroke, page changes and the position of the view. A simple line can stand for the live stroke until the exact picture of the page arrives. Useful for classes, meetings and recording. A pointer on the computer could follow the laser.

A cheaper first test: the tablet serves a small web page and the computer opens it in a browser, with a code. It needs no desktop app and would show whether people use it.

## Updates

Built (`Updates.kt`, `UpdateDialog.kt`, `MacMenu.kt`). **Check for Updates…** is in the Folio menu on a Mac and in **Help** everywhere. Folio also looks by itself when it opens and then once a day, unless **Look for updates automatically** is off. When there is a newer version, **Update available** shows in the sidebar until it is installed. Nothing is downloaded before the person asks.

- **Source:** the releases of `allient/folio` on GitHub. The newest one that has an installer for this computer counts, as many releases are of the Android app alone. The request holds nothing about the person or the notes.
- **Checks:** the address is built from the version and is never taken from the answer. The file must have the size and the SHA-256 that GitHub gives for it. On a Mac the app in it must also have Folio's bundle id, the promised version and a whole signature, and the same maker once Folio is signed; a file that fails any of this is deleted and never offered.
- **Mac:** the new app is unpacked beside the old one. **Restart to update** closes Folio, changes their places and opens the new one; if that fails, the old one is put back. When Folio runs from the disk image or can't write there, it opens the installer and says what to do.
- **Windows:** **Restart to update** is **Close Folio and install** there: it opens the installer, which replaces the old version; the person opens Folio again. Not tested on Windows yet; if an assistant is using Folio (`Folio --mcp`), the installer may ask to close that too.
- **Windows** starts the app again for each double-clicked file: that one hands the file to the Folio that is open and ends (`OneFolio`), so two never use the same kept notes.
- **Until Folio is signed**, the hash comes from the same place as the file, so it finds a damaged download but not a break-in at GitHub. After an update macOS also asks again for the key of the kept notes, as the new app counts as another one.
- A version gets here when a tag is released whose `desktopApp/` or `link/` changed. The first version with this can't be updated to by older ones: they have to be replaced by hand.

### Building the installers

A release makes an installer only when `apps/mobile/desktopApp` or `apps/mobile/link` (without their tests) changed since the last release that has that installer: a release of the Android app alone makes none, and one that failed is made again by the next release, without the others. The job `desktop` tests the desktop app and builds `Folio-Desktop-X.Y.Z-mac-apple-silicon.dmg`, `…-mac-intel.dmg` and `…-windows.exe`, without any secret. Each is built on a machine of its own kind, because it holds Java and Skia for that machine; GitHub has Intel Macs (`macos-15-intel`) until about August 2027. They join the same GitHub Release, `SHA256SUMS.txt` and attestation. A published release can't be changed, so the release stays a draft until the job `publish` has put every installer in it. Google Play does not wait for that: `production` can be approved at once. When an installer failed or GitHub had no machine for it, **Re-run failed jobs** builds what is missing and then publishes. That works within a week and only once the run has ended, so approve `production` first. Don't cancel the run while `release` works and don't use **Re-run all jobs** after it: both would upload to Google Play again. To go without an installer, publish the draft by hand and correct its notes.

**The Mac installers are signed** by the job `sign-mac` with `scripts/sign-mac-installer.sh`: every program and library in it, also those inside `.jar` files, then Apple checks it (notarization) and its answer is put into the app and the `.dmg`. It signs both on an Intel Mac, whatever they are for. The job runs no build and never the app, as both hold code of others; `check-mac` then opens each result on another machine of its kind, without secrets, and only what passes there is published. Its secrets are in the GitHub environment `desktop-signing`, which needs an approval and takes only `main`, `development` and `v*` tags:

| Secret | What it is |
|---|---|
| `MAC_CERTIFICATE_BASE64`, `MAC_CERTIFICATE_PASSWORD` | The **Developer ID Application** certificate with its private key (`.p12`, `base64 -i`) and its password. Only the Account Holder of the Apple team can make one. The present one ends on 24 January 2028; what it signed before keeps opening |
| `APPLE_API_KEY_BASE64`, `APPLE_API_KEY_ID`, `APPLE_API_ISSUER_ID` | An App Store Connect **team** key (`.p8`, role Developer), for Apple's check |

A new certificate has to be of the same Apple team: Folio refuses an update of another maker.

**To try the installers without a release:** Actions → Release → Run workflow, `desktop_only` on. It builds them as version 1.0.0, publishes nothing and keeps them as artifacts of the run for a week. On `main` and `development` the Mac ones are signed too, after an approval; on other branches they stay unsigned (`unsigned-mac-…`; the signed ones that passed are `checked-mac-…`). To try the script alone: `scripts/sign-mac-installer.sh in.dmg out.dmg -` signs without a certificate.

**The Windows installer is not signed yet**, so Windows warns before opening it.

## MCP

Built (`Mcp.kt`, `AssistantTools.kt`, `Assistants.kt`, `AssistantDialog.kt`). **Connect an assistant** (sidebar and File menu) has three switches, all off at first:

| Switch | Tools |
|---|---|
| **Read notes** | `list_notes` (also finds by words, folder and favorites), `list_folders`, `read_note` (typed text, sticky notes, code), `view_page` (a picture of a page or of a part of it), `get_open_note`, `list_versions` and `read_version` (earlier versions of a note), `list_books` and `read_book_marks` (what is marked in the tablet's books) |
| **Use Folio** | `open_note`, `save_pdf` (always a new file in Downloads), `add_to_tablet` (a book, notebook or Folio file, to the connected tablet) |
| **Suggest additions** | `suggest_addition` (a text of at most 2,000 characters or a sticky note of at most 600, 40 lines, for one page; it waits for the person's answer on the tablet and says whether it was added) |

Nothing changes, moves or deletes what is in a note: the computer cannot do that either.

**Versions** (`KeptNotes`): when a note changes, the list of its pages before the change is kept, at most one per 10 minutes and 20 per note, 500 and 200 MB in all, the oldest going first. Pages are files named after their content, so a version costs only the pages that changed since. They go with the note, and with **Remove from this computer**. Opening another Folio file is not offered, because it replaces the kept copy.

**Setting it up:** the dialog has instructions to paste into any assistant, which then adds Folio itself, the commands for Claude Code and Codex, and the JSON for Claude Desktop and other apps. By hand, with the installed Mac app:

```sh
claude mcp add --scope user folio -- /Applications/Folio.app/Contents/MacOS/Folio --mcp
codex mcp add folio -- /Applications/Folio.app/Contents/MacOS/Folio --mcp
```

- **How it works:** the assistant starts `Folio --mcp` (`McpBridge`), which has no window and reads no notes. It speaks MCP over its standard input and output and hands each call to the open Folio through a socket file, `assistants/folio.sock` in the app's data folder, which only the person's account can enter. There is no network port. With Folio closed or the switch off, every tool answers how to turn it on.
- **Protocol:** written by hand, only tools: version 2026-07-28 (`server/discover`, a version with each request) and those with `initialize` back to 2024-11-05.
- **Handwriting** is searched and read as text where the tablet has read it (**Search handwriting** there), and says on which pages a word is. That reading can be wrong, so `view_page` still shows the page itself. When the tablet sent no text, `list_notes` says so and how to turn it on.
- **Privacy:** what an assistant reads leaves the computer for the company that runs it, and the dialog says so. It shows what was read last. Any program run by the same person can use the socket while the switch is on.
- **Untrusted text:** a note can hold text written to steer an assistant. The server tells assistants to treat notes as content, and the tools limit what such text could do: no deleting, no replacing of files.
- `.folio` files get new note ids each time they are opened; notes from a tablet keep theirs.
- Not there: a choice of folders, a full list of what was read, putting an earlier version back.

## Privacy

Folio says that notes never leave the device. Sending them to the person's own computer changes that sentence, so the privacy policy, the store listing and the Data safety form are reviewed before release. The policy must also say that the desktop app asks GitHub for new versions. The policy must also say what happens when the person connects an assistant (MCP).

## Phases

1. **Prove the risky parts:** pairing and transfer between a tablet and a Windows and a Mac computer, and a page shown the same on both.
2. **Read-only app:** library, search, pages, sending books (done).
3. **MCP** (done).
4. **Live view** (done, stroke by stroke).
5. **Perhaps later:** editing with text blocks and shapes, after two-way sync.

## Open questions

- The Windows installer has to be signed: it needs a certificate.
- Which name and price, if any, the desktop app has.
