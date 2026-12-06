Edits whose save failed must never be lost, and no save may delete or overwrite what it did not change (S7 of streaming-backup.md).
Branch: fix/unsaved-edits · Delivery: commits only, no push/merge/tag · Tests: `./gradlew :androidApp:assembleDebug :androidApp:lintDebug :shared:testAndroidHostTest`, `ANDROID_SERIAL=emulator-5554 ./gradlew :androidApp:connectedDebugAndroidTest -PversionCode=99`.

## Specs
User's words: "Unsaved edits lost after a failed save".
- S1 A library reload never replaces unsaved notebooks with the database copy.
- S2 A failed save survives the closing of the model that made it (reader study mode, a second activity) and is retried.
- S3 A save writes only what this instance changed. It never deletes a row it did not itself delete (permanent delete of an item it last saw in Trash).
- S4 Nothing is saved from a state that failed to load; a failed load followed by a good one loses nothing (blocker 1 of 790791b).
- S5 A stale or closing instance never overwrites newer data (blocker 2 of 790791b).
- S6 Conflicting changes to one notebook keep both sides (the unsaved one as a copy).
- S7 Imports, restore, trash and permanent delete in between stay correct.
- S8 Disk full and OutOfMemoryError during a save keep the edits and tell the user.
- S9 The stored format is unchanged.

## Hazards
- `save` rewrote the whole library and deleted every row not in the list.
- `load` cleared the storage's memory of the rows before it could fail.
- Another writer (reader model, second MainActivity, restore) can commit between this instance's load and save.
- An edit made while a reload reads must not be paired with the newer baseline (it would rewrite everything with old objects).
- Page ids are a global primary key: `replace` can steal another notebook's page.
- Retrying a conflicted notebook on every stroke must not create a copy per stroke.

## Chosen design
All writers are in one process, so no stored change is needed (S9).
- `NotebookStorage` keeps a baseline: for each notebook the object it last read or wrote, and its revision. Revisions are process-wide, in memory, bumped by every commit; loads and writes share one process lock.
- `saveChanges` compares the list with the baseline. Equal notebooks are not touched. Changed ones are written in place only if their revision is unchanged; only their own page rows are removed.
- Revisions count content only: opening a notebook (openedAt, lastViewedPageId), or writing it again just to store made-up ids or a migrated canvas, does not change them. A write keeps the latest openedAt, and the stored page unless this instance moved. A page is skipped only if its row exists, because instances make up different ids for pages without one.
- Revision changed (or stored row gone): my version is written as a copy "<title> (unsaved copy)" with new ids; later changes go to that same copy until the model reloads. A change of only openedAt/lastViewedPageId is dropped instead.
- Deletion needs all of: in the baseline, absent from the list, last seen by this instance in Trash, revision unchanged. Anything else is kept. An empty or wrong list therefore cannot delete live notebooks.
- Folders and downloads are merged as a delta (baseline to mine) over the stored value. A folder field is applied only while the stored field is still the baseline one; a folder removed elsewhere stays removed. Folder removal needs Trash too.
- A page id already used by another notebook gets a new id instead of replacing that row.
- A failed load leaves the baseline as it was.
- `NotebookWriter` holds an instance's latest unsaved state. Unsaved writers stay in a process-wide registry after their model closes (trimmed to the changed notebooks to save memory). Every save, reload and model start first retries all of them.
- A reload reads only when this instance has nothing unsaved; otherwise the list in memory stays and the save error shows. A reload that overlaps an edit is discarded and repeated, and one that finds an edit still waiting to be saved runs after it. The loaded baseline is adopted only together with the list.
- The user is told with the existing save-error banner and Retry, also when the unsaved edits belong to a closed model.
- `NotebookStorage.save` (whole-library replacement) stays for tests only; the app calls `saveChanges`.

## What remains lost
- Process death (kill, crash, reboot) while a save is failing: unsaved edits are only in memory.
- Backups read the database, so they do not include unsaved edits.
- Undo history in an open editor still holds the pages from before a reload; Undo after a conflict can put an older page over the newer one (as before this change).
- A rename, move or Trash of a notebook that changed elsewhere also becomes a copy.
- A permanent delete is refused (the item comes back) when it changed elsewhere, or when moving it to Trash was never seen by this instance.
- After a library activity is recreated while a save is failing, the new screen shows the stored version until the retry succeeds.

## Tasks
- T1 S1-S9 tests first, implementation, docs (inline) — done; evidence in L2

## Log
- L1 User: "Unsaved edits lost after a failed save".
- L2 (T1) RED: 14 of 16 `UnsavedEditsTest` cases failed on 7375d4e (the failed-load and trash-while-failing guards already passed). A 17th case (a page given a new id survives the next save) was found by reading the code; it fails with the fix removed. GREEN: assembleDebug, lintDebug, testAndroidHostTest pass; 281 device tests, 0 failures, 1 skipped on emulator-5554. Not verified: real disk full and process death (disk full is simulated with a failing SQLite trigger, OutOfMemoryError by throwing), the screens by hand, two real activities, a release (R8) build.
- L3 Independent review of a4c1447: no loss or deletion found. Fixed: view-only and rewrite-only writes caused needless copies; a stale folder retry overwrote newer fields; a reload was dropped when an edit was only waiting to be saved. RED: 6 new cases failed on a4c1447. A page without a stored id would also have been lost by only keeping the revision, hence the row check. GREEN: assembleDebug, lintDebug, testAndroidHostTest pass; 287 device tests, 0 failures, 1 skipped on emulator-5554.
