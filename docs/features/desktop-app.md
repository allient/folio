---
title: Folio for Mac and Windows
description: See the notes on your Android tablet live on a Mac or Windows computer, keep an encrypted copy to read and search, save PDFs, send files to the tablet and connect an AI assistant.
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
- **Library**: folders, notebooks and infinite canvases, as a grid or a list, with recent notes and favorites.
- **Search**: titles, tags, typed text and page outlines. Handwriting too, once **Preferences → Search handwriting** is on in the tablet.
- **Save as PDF**: a whole notebook or the pages you choose. Each page is a picture, so its text can't be selected.
- **Upload files**: PDF and EPUB as books; PDF, EPUB, Word and PowerPoint as notebooks; `.folio` notebooks. They are added to the tablet.
- **Open a Folio file**: a `.folio` notebook or library backup, without a tablet.

It can't change, move or delete a note, and it doesn't show recordings, attached files or books.

## The copy on the computer

The notes stay on the computer to be read without the tablet, and catch up at the next connection: what you delete on the tablet goes away there too. The copy is encrypted (AES-256-GCM) with a key made on that computer, kept in the Mac's Keychain or protected by the Windows account. macOS may ask whether Folio may use that key; **Always Allow** answers it for good. **Remove from this computer** deletes the copy and its key.

The two devices talk directly over your network, encrypted. Nothing passes through a server.

## Assistants

**Connect an assistant** lets Claude, Codex and other apps that speak MCP read your notes on this computer. It is off until you turn it on, has a second switch for opening notes, saving PDFs and adding files, and never lets an assistant change or delete a note. What an assistant reads goes to the company that runs it.

## Updates

Folio asks GitHub once a day whether there is a new version, and says so. Nothing is downloaded before you ask for it. **Check for Updates…** is in the Folio menu on a Mac and in **Help** on Windows, where the daily question can be turned off.
