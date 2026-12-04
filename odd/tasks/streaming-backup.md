Streaming, verified backup and restore with low memory, for Folio 1.0.25 (Play reports OutOfMemoryError at the 512 MB heap on 1.0.23/1.0.24).
Branch: release/1.0.25 (worktree) · Delivery: direct to development/main, no PR · Tests: `:androidApp:assembleDebug :androidApp:lintDebug :shared:testAndroidHostTest`, device tests on emulator-5554 only.

## Specs
- S1 "impmente best parctices on saving progresive or chuncked... save on bakcuos": library backup (`exportLibraryBackup`), single notebook export (`exportBackup`) and the size estimate write/measure page by page, compressing straight into the archive. No whole notebook or library is ever held as a JSONObject tree, one String or one byte array. Reuse `PageJson.write` and the `writeNote` metadata (see `NotebookStorage.digestNotebook`) so the JSON content stays the same.
- S2 "ans use few memeory": restore (`importLibraryBackup`, `importBackup`) reads page by page with a streaming JSON reader (reuse the loader's `PageReader`/`JsonReader` approach), including legacy `.knotes`, plain JSON and uncompressed `.json` entries, which keep importing.
- S3 User answered "yes" (2026-12-04) to: raise the 32 MiB notebook JSON limit (today applied to all notebooks together) to the existing 2 GiB `MAX_BACKUP_BYTES` cap, enforced while streaming. Other safety rules stay: entry count, 128 MiB per attachment, zip-slip rejection, unexpected/duplicate entries rejected, imports never erase existing data. A bound must remain against hostile input (for example per page or per metadata size).
- S4 "the best that warranty backcups is doen correctly": a backup counts as successful (signature stored, older versions pruned) only after the written archive is read back and verified readable: every notebook present with the expected page, stroke and point counts, every referenced attachment present. Write to a temporary file first. Any failure keeps the previous backups and reports a failure.
- S5 The `.folio` layout is unchanged: backups made by 1.0.24 still restore, and a new backup under 32 MiB still restores on 1.0.24. (Assumption: a backup above 32 MiB is only restorable on 1.0.25 or later; the user accepted this.)
- S6 Evidence: a library whose JSON is well above 32 MiB (about 1.2 million points) backs up, verifies and restores equal on the 512 MB emulator.
- S7 Unsaved edits must not be lost after a failed save: a library reload (`NotebookViewModel.reload`) must not replace newer unsaved notebooks with the database copy, and closing the reader must not drop a save that failed.
- S8 Measure the Java heap with a large library (all pages load at startup) on the 512 MB emulator, to explain OutOfMemoryError reports with no Folio frames. Measurement and findings only: do not build lazy page loading without the user's approval.
- S9 Issue #8: "when other tools like laser or read mode is active in pdf, pressing primary button should switch to pen but currently it doesn't." Reproduce the PDF reader Read mode case (the pen is a Bluetooth device sending Page Down as its primary button, action "switch pen and eraser"), then fix it.

## Tasks
- T1 S1,S3,S5 streaming export (delegated: long parent context) — done, 71deb30
- T2 S2,S3,S5 streaming restore (delegated) — done, 71deb30
- T3 S4 verification before success (delegated) — done, 71deb30
- T4 S6 device evidence; docs (`docs/architecture/local-storage.md`, `docs/architecture/portable-format.md`, `AGENTS.md`) (delegated) — done, 71deb30
- T5 S7 (delegated) — pending
- T6 S8 measurement only (delegated) — pending
- T7 S9 (delegated) — pending

## Log
- L1 (2026-12-04) User: "impmente best parctices on saving progresive or chuncked... save on bakcuos the best that warranty backcups is doen correctly ans use few memeory"
- L2 Parent asked whether to raise the 32 MB limit (older versions would refuse bigger backups). User: "yes". Then, about releasing it as 1.0.26 versus now: "yes o =n version 25" (ships in 1.0.25).
- L3 Findings: `NotebookFiles.exportLibraryBackup` sums `totalJsonBytes` over all notebooks against `MAX_JSON_BYTES`; it builds `JSONObject(serializeNotebook(note))` and byte arrays; `importLibraryBackup`/`importBackup` build whole trees. `LocalBackup.kt` already compares a SHA-256 of the copied file with the archive. Memory still holds the loaded `Notebook` objects (out of scope: lazy page loading).
- L4 (2026-12-04) T1-T4 in one commit (71deb30): export, restore and verification share one format path. RED: on v1.0.24 a 1.2 million point library fails with "Library notebook data exceeds the 32 MiB backup limit". GREEN: 83/83 device tests on emulator-5554; the heavy library is 68,474,894 JSON bytes (2,911,636 byte archive) with a 512 MiB heap. assembleDebug, lintDebug (0 errors) and testAndroidHostTest pass; `shared` untouched.
- L5 Interop (temporary tests, not committed): archives written by v1.0.24 restore on the new code, and new small archives restore on v1.0.24.
- L6 Found by the new verification: changing the ZIP deflate level between entries corrupts archives on Android. Notebook entries are compressed to a temporary file and added as stored entries, as before.
- L7 Limits kept in memory: `library.json` (folders and reader metadata, at most 32 MiB) and the loaded notebooks. Not verified: reader metadata beyond parsing, the restore out-of-memory message, the manual export screen flow, a release (R8) build.
- L8 (2026-12-04) User: "not create release yet first fix all issue andn implemnt and later buidl 25 relese", then "yes" to taking S7-S9 into 1.0.25.
- L9 Independent verification of T1-T4: one blocker (long non-Latin title export), fixed in 77e98fe. Advisories left open: verification does not check manifest version, library schema or reader folder references; no cancellation check during export; leftover scratch after process death; failed manual export leaves the bad file at the destination.
