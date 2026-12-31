---
title: "Local storage and portable backups"
description: "Where Folio keeps notebooks and books on the device, how Trash and smart backups work, and the limits on importing files."
---

Folio stores notes on the Android device. It has no application account and no storage of its own on a server. **Sync folder** (off by default) writes notes to a folder the person chooses, which another program may copy to other devices: see [Sync folder](../features/folder-sync.md). What it remembers is in `folder-sync.db` in `noBackupFilesDir`, apart from the notes, never in backups and tied to this install (a copy on another device starts afresh); it can be deleted without losing a note. The manifest sets `android:allowBackup="false"` to disable Android's ordinary automatic app backup; manual `.folio` exports provide the portable backup workflow. Device transfer behavior can also depend on the Android version and manufacturer.

## Saved data

| Location | Contents |
| --- | --- |
| App-private database `databases/knotes.db` | Notebook metadata, ordered page records, and migration state. Each page payload contains vector strokes, layers, typed text, image references, template, and outline. Notebook metadata contains tags and attachment references. |
| App-private `files/media/` | Copied images and attachments, rendered PDF page images, imported backup assets, and microphone recordings. |
| App-private preferences `editor` | Pressure profile, threshold, curve control points, finger-writing preference, and toolbar side. |
| App-private preferences `home-preferences` | Library look and behaviour: `accent`, `corners`, `view_mode`, `sort`, `start_fullscreen` and `trash_retention_days` (7, 30, or 0 for never). Unknown values fall back to the defaults. |
| App-private `cache/exports/` | Temporary PDF, PNG, and `.folio` export files before saving or sharing. Android may clear cache files. |
| App-private `cache/pdf-import-*.pdf` | Bounded temporary copy of a selected PDF, providing the seekable descriptor required by Android's PDF renderer. Deleted after import, including failure. |
| App-private preferences `study` | The study summary (when cards are due, what was open last) for the reminder and the widget, and the reminder's time. |
| App-private preferences `backup-password` | The key made from the backup password, wrapped by a key in the Android Keystore. Never the password itself. |
| Legacy `files/knotes-notebooks.json` | Earlier library imported once into SQLite. Migration is transactional and leaves this original file in place. The database migration marker prevents reimporting it. |

`NotebookViewModel` retains in-memory notebooks across activity recreation. One background executor loads and writes local data. Edits enqueue immutable snapshots; the save queue replaces superseded pending snapshots and commits the newest one. SQLite transactions keep note/page updates together. The editor reports saving while the latest write is pending and exposes write errors.

Completed stroke segments and other page edits trigger saves. A live stroke is not durable until its segment has been committed to the model and the queued database write has completed. Undo/redo history and the lasso clipboard remain in memory.

A save writes only what this model changed (`NotebookStorage.saveChanges`). A notebook that another writer (reader study mode, a second activity) changed or removed meanwhile is not overwritten: the unsaved version is added as "<title> (unsaved copy)". Opening a notebook is not a change: it neither makes a copy nor causes one elsewhere. A row is deleted only for an item this model last saw in Trash and nobody else changed since; otherwise it stays. Folder changes are merged over the stored folders field by field, and never replace a value changed elsewhere.

A failed save (full disk, out of memory) stays queued in `NotebookWriter`, also after its screen closes, and every later save, reload and screen start retries it. A reload waits while this model has unsaved changes, and the library shows the save error with Retry. Unsaved changes live only in memory: they are lost if the process dies, and backups do not include them.

If loading fails or legacy data is malformed, Knotes exposes an error and blocks saves rather than replacing the library with a newly created empty one. Unreferenced media is currently retained after deleting a notebook, image, or attachment; no media garbage collector runs yet. Clearing Android app data or uninstalling the app removes app-private notes and media.

## Trash

Deleting a notebook, folder or book from the library is a soft delete. Nothing is removed from disk; the item gets a `deletedAt` time (milliseconds) and is hidden from the library, search, Recent, Favorites, folder counts, editor note links and reader study notes.

| Item | Where `deletedAt` is stored |
| --- | --- |
| Notebook | The notebook JSON payload in `knotes.db` (`notebooks.payload`), next to `createdAt`. Pages and media stay in place. |
| Folder | The folder entry in the `library` row of the `settings` table. |
| Book | The document JSON payload in `knotes-reader.db` (`documents.payload`), next to `favorite` and `createdAt`. Annotations and the original file stay in place. |

All three are fields inside existing JSON payloads, so no SQLite schema migration was needed: both databases stay at version 1. Older payloads without the fields read as "not deleted".

- **Restore** clears `deletedAt`. A notebook or book keeps its folder.
- **Folders:** a deleted folder does not take its contents with it. Its notebooks and books keep their `folderId` but show in the main library, unfiled, while the folder is in Trash; restoring the folder puts them back inside. This way deleting a folder never starts a purge timer on notes the user did not delete. Deleting the folder permanently unfiles its contents for good.
- **Delete permanently** removes only items that are already in Trash. For notebooks it removes the database rows; as before, unreferenced media files are kept (there is no media garbage collector yet). For books it removes the document and its annotations; the content-addressed original in `files/media/reader/` is kept, as before.
- **Auto-delete:** when the app starts, after both databases load, items whose `deletedAt` is older than the retention setting (default 30 days) are deleted permanently. With "Never auto-delete" nothing is purged.
- **Backups:** `.folio` library backups (manual export and smart folder backups) include items in Trash with their `deletedAt`, so a backup taken after deleting something still contains it. On restore, these items are added to Trash again, with `deletedAt` set to the restore time so they get a full retention period instead of being purged at the next start. A single-notebook import is never placed in Trash.

## Exporting and importing

### Smart backups

Smart backups (Settings → Smart backups) copy the whole library to a folder the user picks through the Storage Access Framework. The folder may be on the device or belong to a cloud app such as Google Drive, which then does the uploading; the picker always opens on the device (`LocalBackupStore.initialFolder`), with the other places in its ☰ menu. Folio itself uses no storage permission and no network. Implementation: `LocalBackup.kt`.

**When a backup runs.** A WorkManager one-time job, unique name `folio-local-backup-change`:

- Every queued library save (`NotebookViewModel.saveNotes`) and every reader write (`ReaderStore`: documents, positions, annotations) calls `LocalBackupScheduler.changed`. It records the first change since the last backup (`firstUnbackedChange`) and, at most once a minute, enqueues the job with policy KEEP and a 15-minute delay. A long editing session therefore gets one backup at most every 15 minutes.
- Leaving a notebook (back to home or to another notebook, observed in `MainActivity` from `openNotebookId`), returning from the reader, and the app going to the background (`ProcessLifecycleOwner` ON_STOP) call `LocalBackupScheduler.soon`. If there are unbacked changes it enqueues the same job with policy REPLACE and a 2-minute delay, which supersedes the 15-minute one.
- A periodic job every 6 hours (`folio-local-backup-periodic`) is a safety net for missed triggers. **Back up now** uses `folio-local-backup-now` and always writes a new version. The old `knotes-local-backup-daily` job is cancelled when backups are enabled.

The worker computes a SHA-256 signature of all notebooks, folders, template selections and the reader snapshot. If it matches the last successful backup (and the last run had no error), nothing is written and the pending-change marker is cleared.

**Time.** Android stops ordinary background work after about ten minutes, which a library of several gigabytes can exceed. **Back up now** therefore runs as a foreground service (type `dataSync`) with a notification and goes on after leaving Folio. Google Play allows this only for what the person starts, so automatic backups never do; when Android stops one, Backup settings says so and points to **Back up now**.

**One consistent copy.** A smart backup never loads a second copy of the library. It first copies `knotes.db` into `cache/backup-snapshot-<id>/` one row per statement, only reading the live database, so a save waits for one row at most. Rows saved meanwhile are noted (`ChangedRows`, filled by every writer under the storage lock) and copied again; saves wait only while the last few of them are copied, so the copy is the library at that moment even for someone who never stops writing. The signature, the archive and its verification then read the copy a page at a time, and the copy is deleted. A page that cannot be read fails the backup. The snapshot connection uses its own error handler, because Android's default one deletes the files of attached databases on corruption. Without room for the copies (the size of both databases plus 16 MB) the backup is skipped as low on space.

Reader data is copied the same way into its own `cache/backup-snapshot-<id>/`, by a single statement over `documents` and `annotations`. `knotes-reader.db` is in WAL mode, so that statement sees one moment of both tables while the user keeps annotating, without waiting or restarting. The signature, `library.json` and its verification read the copy one row at a time; rows larger than Android's 2 MB cursor window are read in pieces, as the reader itself now does. A manual export makes the same copy.

**Writing safely.** Before writing, Folio estimates the archive size (notebook JSON plus each distinct media file). If free space, the smaller of app storage and the folder's volume when the provider reports it, is below max(2 × estimate, 200 MB), with the database copy counted on top for app storage, the backup is skipped and Settings shows an error. Existing backups are kept. Otherwise the archive is built in the app cache one page at a time, so no notebook is held as a whole JSON text. Before it counts, it is read back the way a restore reads it: every notebook must be there with the same page, stroke and point counts, every referenced file with the same size and CRC, and every reader book and annotation as copied. Verification also applies the checks a restore makes on the manifest version, the library schema version, folder IDs, page IDs, entry names and reader books' folders, so an archive a restore would refuse for those never counts. A book whose stored folder no longer exists (it shows as unfiled) is written as unfiled in the archive; the stored book is not changed. Then it is written to `Folio-Backup-yyyyMMdd-HHmmss-SSS.knotes.partial` in the folder. The copy is read back and checked: same size and SHA-256 as the source, a ZIP that reads to the end with valid CRCs and an intact end-of-central-directory record whose entry count matches, a library `manifest.json`, `library.json.zst`, and a notebook count that matches the snapshot. Only then is the file renamed to its final name. A failed or cancelled write deletes the temporary file, keeps the previous backups and reports a failure. Cancellation (disabling backups or changing the folder) also stops the size estimate, export and verification part way. Temporary files a killed process left in the cache (`restore-*` folders and `exports/<id>.partial` files) are removed by the next backup, export or restore; files in use are left alone. A manual full-library export is checked the same way, and the saved copy is read back and compared before it counts as a backup. If saving or comparing fails, the destination document is deleted only when the picker made it for this export (empty, and modified no earlier than the picker opened); a file that already existed, or one whose provider does not report size and time, is left in place.

**Deleting a backup.** Backup settings lists each kept version with Restore and Delete; deleting asks twice. Deleting the latest one makes the next backup write a new file even if nothing changed.

**Version retention.** Pruning runs only after a new backup has been verified. It keeps:

**Backups to keep** (Backup settings) is 2, 3, 10 or 22. The default is 2 (3 up to version 1.0.66; whoever had 3 keeps it); a folder chosen before the setting existed stays at 22, so updating deletes nothing. Below 22 Folio keeps the newest backup and the latest one of each earlier day that has one (with too few days, the next most recent). A newly chosen folder that already holds more than two backups (after a reinstall, say) starts at 22 unless you picked a number. Lowering the number deletes the extra files at the next backup. At 22:

- the 5 most recent backups;
- the newest backup of each of the last 7 calendar days (today included);
- the newest backup of each of the last 4 calendar weeks (weeks start on Monday);
- the newest backup of each of the last 6 calendar months.

Everything else is deleted, so at most 22 backups exist. There is no size cap: retention bounds the count. The newest backup is never deleted. Pruning only considers files named `Folio-Backup-<yyyyMMdd-HHmmss[-SSS]>.knotes` or the legacy `Knotes-Backup-…` form. Other files in the folder, including manual `Folio-Full-Library-…` exports, are never listed or touched. The app's own `.partial` files older than 24 hours (left by a crash) are removed.

**What a backup contains.** Notebooks, folders, template selections and notebook media (images, audio, attachments, rendered PDF page backgrounds), all from app-private storage. Reader books are metadata only: title, author, content hash, source URI, folder, position, and annotations. The `path` and `cover.path` fields are blank. PDF and EPUB originals, generated covers, thumbnails, render caches and temporary files are never included. JSON is Zstandard-compressed (level 3) and stored. Media that is already compressed (JPEG, PNG, WebP, GIF, HEIC, MP3, M4A, AAC, OGG/Opus, MP4, WebM, PDF, ZIP) is stored as is; other media is deflated. A media file used by several notebooks is stored once. The archive format is unchanged (`formatVersion` 1), so older backups stay importable.

**Restore.** Settings lists the kept versions with date and size. **Restore** imports the chosen file through the regular library import, which adds fresh copies and never erases the current library.

**Reminder.** The home banner appears when changes have gone unbacked for 3 days: the last backup or manual export is more than 3 days old (or, with no backup at all, the first unbacked change is) while changes are pending. It offers **Export backup** and, while Smart backups are off, **Turn on**: a short guide (choose a folder such as `Documents/Folio`, then Allow) that opens the folder picker, enables Smart backups and starts the first backup. With Smart backups on but stale, the second button opens Settings.

**Preferences** (`backup` SharedPreferences): `enabled`, `folderUri`, `folderLabel`, `generation`, `lastSuccess`, `lastFile`, `signature`, `error`, `lastExport`, `lastExportFile`, `firstUnbackedChange`.

### Notebook and library exports


Use **Share & export → Save Knotes backup** for an editable notebook copy. From Settings, choose a user-visible folder once for smart backups (above), or export a timestamped full-library archive containing notebooks, folders, template selections, and referenced notebook media. Reader backups keep titles, selected-file URI references, folder assignments, reading positions, and annotations without including PDF/EPUB originals or generated covers. After restore, reimport each original to reconnect it by content hash. Android's Storage Access Framework persists access only to the folder the user selected; Knotes does not request broad storage access. The archive is a ZIP with `manifest.json`, Zstandard-compressed JSON, and `assets/` entries for notebook media. The whole-library archive can be imported from **+ → Import notebook or backup** in the library, or from **Backups → Restore from backup**; restore merges fresh copies and retains the current library.

Single-notebook imports receive new notebook, page, stroke, text, image, and attachment IDs, so importing the same backup twice does not replace existing notes. Whole-library imports also generate fresh folder IDs and remap notebook and reader-book folder references. Imported assets are copied into a new private media directory and JSON references are rewritten to those copies. Legacy ZIP exports with plain `notebook.json` remain importable. This format is specific to Knotes and does not read or write BOOX `.note` files.

PDF export includes all pages; PNG export includes the current page. Both use the same renderer as the editor, including visible layers, paper template, ink, images, and typed text. Hidden layers are excluded from these visual exports but remain in editable backups. Exports use a fixed 1200 × 1920 page.

Image import copies the selected image and places it proportionally within a page. PDF import accepts 1–500 pages, renders each page into a PNG background, and allows new Knotes content above it. The source PDF's editable text, links, annotations, and vector objects are not preserved as editable document structures.

## File access and safeguards

Android's Storage Access Framework lets the user choose files to import and destinations to save. Knotes copies imported content into its own storage and does not require broad filesystem permission or permanent access to the original document. The only runtime permissions are the microphone, for optional audio recording, and notifications (Android 13 and later), for the optional study reminder.

Sharing uses a non-exported FileProvider scoped to `files/media/` and `cache/exports/`. The receiving app gets temporary read access to the chosen file. Selecting a save destination or a share target delegates that user-selected file to Android and the chosen provider or receiving app.

Backup import rejects unexpected ZIP file entries, traversal names, duplicate media entries, and missing referenced assets. It limits entries to 20,000, each asset to 128 MiB, and all uncompressed notebook JSON and assets together to 2 GiB for a notebook and 16 GiB for a whole library. Notebook JSON is read page by page: one page may take up to 128 MiB, and a notebook's own fields, a manifest, or `library.json` without its reader annotations (folders and book details) up to 32 MiB. `library.json` is also read piece by piece: one annotation may take up to 16 Mi characters and one book's own fields up to 4 Mi, so annotations are bounded only by the 16 GiB total. Export applies the same limits. A library restore merges reader data last, in one database transaction, so a bad entry, lack of memory or a cancellation leaves the reader database unchanged; books are matched by content hash and existing annotations are never overwritten. Asset paths in imported JSON must refer to files supplied by the archive. Failed imports remove their staging directory. Copied attachments are capped at 128 MiB; a PDF or EPUB imported as a notebook may be up to 1 GiB (its temporary copy is deleted after the pages are made); failed image/PDF imports remove partially created media.

Exported files are ordinary unencrypted PDF, PNG, or `.folio` ZIP files, except library backups when **Protect backups with a password** is on. Private Android app storage protects the live library through the app sandbox; the application does not encrypt it again. **Lock Folio** keeps people out of the app but does not change what is stored. See [Folio portable format](/architecture/portable-format/) for protected files.
