---
title: Sync folder
description: Keep Folio notes in step between Android devices through a folder that Syncthing or another program copies.
---

**Preferences → Sync folder** writes each note as a `.folio` file into a folder you choose, and takes in the notes other devices wrote there. Folio does not send anything itself: a program such as [Syncthing](https://syncthing.net) copies the folder between the devices. It is off until you turn it on, and Android only.

## Using it

1. On each device install Syncthing, or another program that copies a folder between devices, and share one folder with it.
2. In Folio, on each device, turn on **Sync notes with a folder** and choose that folder.
3. Write as usual. Folio writes to the folder about 20 seconds after the last change (at most 3 minutes into steady writing) and when you leave the app. It looks for new versions when it opens, when you come back to it, when you close a note and with **Sync now**.

The screen shows the last sync, how many notes wait and which files could not be used, with the reason.

## What to expect

- **A note changed on two devices becomes two notes**, the second titled "… (other version)". Nothing is lost. When only the name, folder or favourite mark changed on both, the version in the folder wins.
- **Deleting is never carried over.** A note in Trash here stays on the other devices, its file stays in the folder and does not bring the note back. A file deleted from the folder never removes a note; it is written again if the note is still here.
- **An open note waits.** A newer version of the note you have open, or are recording into, is taken in once you close it.
- **Folders** are found by their names, or made. Their colours, styles and exam days are not synced; a cover color you gave a notebook is.
- **Not synced:** books (PDF and EPUB) with their marks, live boards, preferences, your own templates and which page was open.
- **The files are not encrypted.** Anyone who can open the folder can read the notes.

## Limits

- A file keeps the title its note had first; the id in brackets is what matters. Don't rename the files.
- Other files in the folder are ignored, also `.folio` files exported by hand (import those with **+**). An older version put back with Syncthing's file versioning is not taken over the newer note: import it with **+** too.
- Syncthing's `.sync-conflict-` files are read once and left in the folder. You can delete them.
- A damaged file, or one from a newer Folio, is named on the screen and never replaced. Delete a damaged file to have the note written again.
- Choosing another folder starts afresh: notes deleted here come back if that folder has them.
- Reinstalling Folio, moving to a new device or restoring a backup can leave an extra copy of a note, never one fewer. So can a clock that was set back, or a tablet that lost its last changes when the power went.
- While a change can't be saved on the device (storage full, for example), nothing is synced; Folio tries again every 30 seconds.
- If a power cut makes the tablet forget a whole note it had just stored, that note counts as deleted there. Its file stays in the folder.
- While someone writes without a pause on a page with thousands of strokes, syncing waits for a pause.
- Removing only a tag or an attachment can be undone if Folio is closed by the system before the next sync.

## How it works

The rules are in shared code (`FolderSync.kt`, `FolderSyncNotes.kt`), so another platform can use them; Android supplies the folder (`FolderSyncFiles.kt`), the library (`FolderSyncLibrary.kt`), the memory (`SyncDatabase.kt`, `folder-sync.db`) and the schedule (`FolderSyncModel.kt`).

- **Which version is newer** is told by a version vector in each file's manifest (`sync.clock`: a number per device that changed the note), not by dates. Digests alone cannot tell an older file from a newer one, which matters with programs that deliver files late or out of order.
- **What changed here** is told by two digests: `body` (pages, attachments, tags) and `meta` (title, folder names, favourite). The note is streamed into the digest; opening a note or turning to another page changes neither. A quick mark per note, kept in `folder-sync.db`, avoids reading everything again after a start, and the exact digest is worked out before a note is replaced.
- **Only what is stored counts.** A pass reads the library through `NotebookViewModel.storedForSync`, which answers only when everything shown is in `knotes.db`, and a change taken in is recorded once `changeForSync` says it is stored.
- **A note that differs from the record without a sign of an edit** (its date is no later than the record, and this process never saw it as it was) is not published over the file. If it is what the note was before the last version, the newer one is taken again; otherwise both are kept.
- **Two devices never share a name.** `folder-sync.db` is in `noBackupFilesDir` and holds a mark of this install and of the file itself; a copy of it on another device finds another mark, forgets the records and takes a new device id. If two devices write under one id all the same, their numbers tell them apart (a count and 20 random bits, and each remembers the last 64 it gave a note): both versions are kept and the device that notices takes a new id.
- **Copies converge.** The id of a second version comes from the note's id and the content's digest, so every device makes the same note of it and no copies of copies appear.
- **Writing:** the file is made in the cache, copied under a name starting with `~syncthing~` (which Syncthing does not send), checked, and only then given its name. The old file is moved aside first and looked at again; if another version arrived in that moment it is put back and the write is called off.
- **Reading** goes through the import checks for untrusted archives. A change is applied on the main thread through `NotebookViewModel.changeForSync` only if the note is still the one that was compared, and counts only once it is stored. A pass stopped while its change waits for the main thread calls the change off, or leaves its media files alone if it was made. The old version's media files stay on the disk.
- Each step is recorded so that a pass can stop anywhere. `FolderSyncTest` simulates two to four devices with random edits, delays, lost files, conflict files and stopped passes, and checks that all end up with the same notes and that no text is lost. Another 5,000 worlds add devices sharing one id, saves that fail until the process dies, passes killed at every step and disks that lose their last save: whatever was stored once must be in a live note at the end.
