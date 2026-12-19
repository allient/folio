# iOS port

Objective: run Folio on iOS by following `docs/architecture/modules.md` ("Order for an iOS port").
Branch `feature/ios-port` (from `development`), delivery `feature-branch-chain` (assumed: one long-lived branch, slices merged into it).
Tests: `just test-affected --run`, `:shared:testAndroidHostTest`, `:shared:compileKotlinIosSimulatorArm64`.

## Specs

- S1 Models and JSON format in `commonMain`: `.folio`, SQLite page payloads and the backup signature keep the same bytes; old notebooks keep loading.
- S2 Storage in common (SQLDelight or Room KMP), keeping database names, schema and migrations.
- S3 Files and backups on Okio, with a platform interface for the document picker and backup folder.
- S4 ViewModels in `commonMain` with storage injected.
- S5 Native iOS ink (PencilKit or Metal) behind an `InkSurface` interface; Android keeps Jetpack Ink; old ink renders unchanged.
- S6 Native iOS reader (PDFKit, Readium Swift) behind a `ReaderEngine` interface.

## Tasks

- T1 (S1) Notebook JSON writer in common, inline: done. `PageJsonTest` 10/10 on MNP1095 (fuzz + whole notebook + folder vs `LegacyNotebookJson`), host tests, iOS compile, lint OK. Related device classes 101/103: `BackupStreamingTest.aLibraryFarAbove32MiB…` (needs heap ≤512 MB, device has 805 MB) and `BackupSnapshotTest.savesNeverFail…` (SQLITE_BUSY) fail identically on the base commit. Commit: see git log
- T2 (S1) Notebook JSON streaming reader in common, inline: done. `NotebookJsonReaderTest` 6/6 (3000 damaged notes read identically to `LegacyNotebookReader`), 195/198 on the stored-data device classes (3 heap/lock failures also fail on base), common tests 214 on the iOS simulator after fixing `toSafeFileName` (Kotlin/Native regex bug)
- T3 (S1) Library, reader and folder JSON in common, inline: done (device: 145 of 147 stored-data tests pass; the 2 failures are the known 512 MB heap checks) (ReaderJson, LibraryJsonReader, ArchiveJson, LibrarySettingsJson in commonMain; frozen LegacyReaderJson and LegacyLibraryJson in androidTest)
- T4 (S2) Storage rules in common over `NotebookRows` (decision: common logic over a small SQL interface, not SQLDelight), inline: done (NotebookSync in commonMain, SqliteRows on Android; host + iOS tests, device 60 of 61, the failure is the known SQLITE_BUSY test)
- T5 (S3) Files and backups on Okio (okio added to shared), inline: done (BackupLimits, ArchivePaths, copyBounded, DocumentPicker and BackupLocation interfaces in commonMain; Android delegates; device 78 of 81, the 3 failures are the known heap and SQLITE_BUSY ones). Zip and Zstandard stay platform code: no common library for them
- T6 (S4) ViewModel logic in common, inline: done. `LibraryCore` (commonMain, androidx-free state with Compose runtime) holds the library state, load, save, reload and the rules behind them, over `LibraryBackend`, `LibraryScheduler` and `LibraryMessages`; `NotebookViewModel` composes it and keeps imports and recording (they need Uri, the recorder and the office renderer). Host + iOS tests; device 69 of 70 (PageManagerScrollTest.theHandleJumpsThroughTheGridAndTheList fails the same on the base commit)
- T7 (S5) Native iOS ink: done. `InkSurface` (commonMain) + `PencilInkSurface.swift` (PencilKit); strokes cross as page fractions and become plain `legacy` ink strokes (NativeSurfacesTest). Verified on the iPad Pro 13 simulator: finger strokes drawn, `Strokes: 2` reported to Kotlin, Undo to 1. Not verified: a real Apple Pencil (pressure, hover)
- T8 (S6) Native iOS reader: done. `ReaderEngine` (commonMain) + `PdfKitReader.swift` (PDFKit). Verified on the simulator: sample PDF opens, "Page 1 of 3", search "number 3" finds 1 hit, Go to page 3 turns to it. Not done: EPUB (Readium Swift), annotations, picking a book from Files

## Log

- L1 (2026-12-19) "create a new branch acn cotinue with all items form 1 to 6"
- First iOS simulator run of the common tests found `toSafeFileName` broken on iOS (regex class), fixed with a per-character check.
- The writer and reader stay hand-written instead of `kotlinx.serialization`: saving and loading go one page at a time without a tree per point (memory limits of 1.0.23).
