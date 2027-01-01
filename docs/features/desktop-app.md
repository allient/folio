---
title: Folio for Mac and Windows
description: See the notes on your Android tablet live on a Mac or Windows computer, keep an encrypted copy to read and search, save PDFs, send files to the tablet and connect an AI assistant that reads notes and book highlights and suggests additions.
---

**Folio for Mac and Windows** shows the notes on your Android device on your computer. It reads notes and does not edit them. Download it at [folio.allient.io/desktop](https://folio.allient.io/desktop/).

| Computer | Installer | State |
|---|---|---|
| Mac with Apple silicon, macOS 11 or later | `…-mac-apple-silicon.dmg` | Signed, checked by Apple |
| Mac with Intel, macOS 11 or later | `…-mac-intel.dmg` | Signed, checked by Apple |
| Windows 10 or 11, 64-bit | `…-windows.exe` | Beta, not signed yet: Windows warns before it opens (**More info → Run anyway**) |

## Connecting

1. Put the computer and the Android device on the same Wi-Fi.
2. In Folio on the device tap **+ → FolioDrop → Mac or Windows app → Show my notes** (Folio 1.0.61 or later; also **Preferences → Show on a computer**).
3. In Folio on the computer click **Get notes from tablet** and choose the device. If it is not in the list, type the address it shows.
4. The first time, compare the six digits and say yes on both screens. Later connections need no code.

New computers are let in only while that screen is open on the device. Once connected you can leave it and write: a sign with **Stop** stays on screen, and leaving Folio ends the connection.

## What it does

- **Follow**: the note open on the tablet opens on the computer, and each stroke shows when the pen lifts.
- **Library**: folders, notebooks and infinite canvases, as a grid or a list, with recent notes and favorites. Notebooks show the covers chosen on the tablet (Folio 1.0.65 or later on both).
- **Theme**: the computer's, light or dark, with the button beside the name in the sidebar or **View → Theme**. The paper of your notes stays as it is.
- **Language**: the computer's, or one of the eight, with the button beside the theme or **View → Language**.
- **Search**: titles, tags, typed text and page outlines. Handwriting too, once **Preferences → Search handwriting** is on in the tablet.
- **Save as PDF**: a whole notebook or the pages you choose. Each page is a picture, so its text can't be selected.
- **Upload files**: PDF and EPUB as books; PDF, EPUB, Word and PowerPoint as notebooks; `.folio` notebooks. They are added to the tablet. A card in the corner shows each file and all of them together, up to 100 %. Files dropped on a folder go into it, and a right click on a folder, or beside everything, has **Upload files here**. Folders are made and notes moved on the tablet, or in the browser with FolioDrop.
- **Open a Folio file**: a `.folio` notebook or library backup, without a tablet.

It can't change, move or delete a note, and it doesn't show recordings, attached files or books. What you marked in your books comes along for [assistants](#assistants), without the books themselves.

## The copy on the computer

The notes stay on the computer to be read without the tablet, and catch up at the next connection: what you delete on the tablet goes away there too. The copy is encrypted (AES-256-GCM) with a key made on that computer, kept in the Mac's Keychain or protected by the Windows account. macOS may ask whether Folio may use that key; **Always Allow** answers it for good. **Remove from this computer** deletes the copy and its key.

The computer also keeps earlier versions of your notes, in the same encrypted copy: at most one every 10 minutes while connected, the last 20 of each note, and 500 versions or 200 MB in all. They go away with the note. An assistant can read them; they can't be put back on the tablet.

The two devices talk directly over your network, encrypted. Nothing passes through a server.

## Assistants

**Connect an assistant** lets Claude, Codex and other apps that speak MCP work with your notes on this computer. It has three switches, all off until you turn them on:

- **Read notes**: your notes and their earlier versions, and the highlights, underlines, notes and bookmarks in your books, with the pages that have handwriting.
- **Use Folio**: open notes, save PDFs and add files to the tablet.
- **Suggest additions**: propose a text or a sticky note for a page of a note.

A suggestion changes nothing by itself. The tablet shows the computer's name, the note, the page and the whole text, with **Add** and **Don't add**. Only **Add** puts it on the page, in free space, and you can delete it from the page, or undo it when that page is open. When the text is longer than the screen, the tablet says how many lines it has, and **Add** works once you have scrolled to the end. A text with invisible characters or long empty gaps is refused before you are asked. Folio has to be open on the tablet with the library or a note in front; without an answer in two minutes nothing is added. After three suggestions in a row that you don't add, the tablet takes no more until you share again; those the computer takes back count too. Turning **Suggest additions** off on the computer takes back one that is still waiting.

An assistant can never change or delete what is in a note. What it reads goes to the company that runs it; Folio itself sends nothing anywhere and uses no AI service. Books' marks and suggestions need a version later than 1.0.62 on both devices; older ones still connect, without them.

## Updates

Folio asks GitHub once a day whether there is a new version, and says so. Nothing is downloaded before you ask for it. **Check for Updates…** is in the Folio menu on a Mac and in **Help** on Windows, where the daily question can be turned off.
