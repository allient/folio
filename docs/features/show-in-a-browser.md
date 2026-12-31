---
title: FolioDrop, notes in a browser
description: See your Folio notes and books in a browser on the same network, organise and search them, download them and upload files to the tablet.
---

**FolioDrop** shows notes from the Android device in Chrome or Edge on a computer, phone or tablet on the same network. Nothing passes through a server: the browser talks to the device directly.

## Using it

1. In Folio tap **+ → FolioDrop** (also in **Preferences**) for all notes, or a note's **Tools → Show in a browser** for that note only. There, a switch widens it to all notes. The window lists the steps. Its second tab is for the app on a computer: see [Folio for Mac and Windows](desktop-app.md).
2. On the other device open `folio.allient.io/view` and type the address Folio shows. Chrome asks once for access to devices on the local network.
3. Compare the six digits on both screens and tap **Same code**.

The browser can then follow the open note while it is written, zoom, go full screen and download the PDF. With all notes shared the browser shows the whole library:

- **Places**: Library, Recent, Favorites, Notebooks, Infinite canvas, Books and the folders, in a sidebar that becomes a drawer on a phone. The arrow beside a folder hides or shows the folders in it, and the one beside **Folders** all of them; the browser remembers it. As on the tablet, Library and a folder show what lies directly in them; search looks everywhere.
- **⋯ on a note, book or folder** (or a right click): open, download, favorites, rename, move, make a copy. **Select** does it for several.
- **A right click beside everything**: New folder, Upload files here, Select all, sorting, and grid or list. On the sidebar, New folder.
- **Dragging** notes, books and folders onto a folder, the sidebar or the path above the title. A closed folder of the sidebar opens while something is held over it. **Move** does the same by touch or keyboard. After a move, **Undo** (or Ctrl/⌘ Z) puts everything back where it was.
- **Selecting as with files**: Ctrl or ⌘ and a click, Shift for a row, a frame drawn with the mouse, Ctrl/⌘ A for all. The selection is dragged as one, or goes into a new folder with **Put in a new folder**. F2 renames.
- **Download** says what each file is for: a note as PDF or as a Folio file, a book as its original file. **Some pages** shows the pages of a notebook to tick (Shift for a row of them, **Select all**) and makes one PDF of them; it is also there with one note shared.
- **Upload** asks what the files become, and puts them in the folder that is open. Files up to 1 GB, chosen or dropped:
  - **Book**: PDF, EPUB, to read.
  - **Notebook**: PDF, EPUB, Word and PowerPoint; their pages become pages to write on. For Word and PowerPoint, **Exact look** keeps the design as a picture and **Editable text** the words.
  - **Folio file**: a notebook as `.folio` or `.knotes`. A backup of a whole library is refused with a hint to restore it on the tablet.

  A file that can't be what was picked becomes the one thing it can be: a Word file is always a notebook. Dropped on the page without the window, PDF and EPUB are books; dropped on a folder they go into that folder.

  A panel in the corner shows each file and all of them together, up to 100 %, while the library stays in use. 100 % means that the tablet has the file, not only that it was sent. A file that waits can be taken out, one that failed says why and can be tried again.
- **Connected or not**: a green dot with **Connected**, the tablet's name and when the notes were last synced are at the foot of the sidebar (under the search on a phone, and beside **Disconnect** in a note). When the connection ends, the dot turns red, what is on the page stays to be read, and **Connect again** asks the tablet again.
- **Language**: the page follows the browser's language. The globe (on the first screen, beside **Upload**, and in the drawer on a phone) picks one of Folio's eight; the browser remembers it, and the connection goes on.
- **Theme**: the page follows the computer's light or dark theme. The button beside the language picks one, and the browser remembers it. The paper of the notes stays as it is.

The browser can't delete anything, put it in Trash or change what is written on a page. Books are not read there, only listed and downloaded.

A sign at the bottom of Folio says that notes are being shown, with **Stop**. Nothing runs until you start it here. Sharing also ends when Folio is left or the screen goes off, after 10 minutes without a browser connected, and, for one note, when that note is closed. The code is asked every time.

**No internet?** in the dialog makes the device serve the page itself, at `http://<address>:8785`. It is off by default and warns on both sides: see below.

## How it works

- `packages/viewer` makes one self-contained page, `built/viewer/index.html`, with no requests to anywhere else. It is committed, because the Android build puts it into the app and the website copies it to `/view/`. After a change run `bun run make` there.
- `ViewServer` (`apps/mobile/link`) answers with a WebSocket at `/link`. `BrowserShare.kt` is the Android side: what may be seen, the pictures, and the dialog.
- The library is one JSON message (`Shared.list`; its fields are in `packages/viewer/src/model.ts`). Changes come back as a `CHANGE` question that `LibraryChange` (shared) reads, checks and applies to the notes, folders and books; `organise` saves the result the same way the library screen does.
- The page on the website and the Folio on a tablet can be of different ages. New fields and questions are only added: without `edit` in the list the page offers no changes, and it never asks an older Folio something new.
- A file comes with the `ADD` question: its size and JSON with `name`, `as` (`book`, `notebook`, `editable`, `folio`) and `folder`. The answer is 0 refused, 1 added, 2 a whole library. Only a Folio that says `add` in its list is asked; an older one gets books with `BOOK`.
- `FILE` asks for a download: the kind, the id and, for a PDF, optionally the numbers of the pages (`pdf\n<id>\n0,2,3`, counted from 0). A number the note does not have refuses the whole request. `THUMB` takes `<id>\n<page>` for the picture of one page. Only a Folio that says `pick` in its list is asked for either.
- A notebook with a cover has `cover` in the list: a mark that changes with the cover. The page then asks for `COVER` with the note's id, as for a book, and gets the whole book as a picture with see-through corners.
- Pages are drawn by the device with the code of the exports and sent as WebP, so ink looks the same everywhere. Only pages that changed and are on the browser's screen are sent.

## Security

- The handshake of the desktop link (P-256 with a commitment, a six-digit code, AES-256-GCM) runs inside the WebSocket, so the notes are encrypted on the network even though the address is `ws://`. The page brings its own cryptography, because browsers offer none to pages that came over `http://`.
- What protects the person is that the **page** comes from a place nobody on the network can change. `https://folio.allient.io` is such a place; a page from the tablet over `http://` is not: someone able to change traffic on that network could change the page itself. That is why it is off by default.
- `BrowserShare` checks every request against what is shared, never the browser: with one note shared, no other note, folder, search result or book gets through, and nothing can be changed. Changes are possible only with all notes shared, which the question on the device says; unknown ids, things in Trash, a folder into itself and empty or repeated folder names are refused.
- A file is taken only with all notes shared, goes through the same checks as **Import** on the tablet, never replaces anything, and never makes the tablet download a font.
- Five codes without a yes stop the answering until the dialog is opened again. Other websites are refused by their origin, and names that point to the device's address (DNS rebinding) by the host.

## Limits

Checked in Chrome 159 on a Mac. Safari and Firefox are not checked. The device must be awake with Folio open. No text editing yet.
