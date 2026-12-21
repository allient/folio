---
title: Modules and the iOS path
description: How Folio's Kotlin Multiplatform code is split today, the rules that keep it portable, and the order for an iOS port.
---

Folio ships on Android only. The code is still a Kotlin Multiplatform project, so an iPad version can reuse as much as possible later.

## Today

| Module | Source set | What lives there | May import |
|---|---|---|---|
| `shared` | `commonMain` | Home screens (Compose Multiplatform), folder editor, backup settings UI, templates, reader models, brand (`FolioBrand`), pure utils (`TextUtils.kt`), the notebook models (`NotebookModels.kt`: `Notebook`, `NotebookPage`, `InkStroke`, `InkBlock`…), pure page logic (`ShapeGeometry`, `ShapeLibrary`, `ShapeKinds`, `InkSelection`, `PageOrderEdits`, `PageTemplates`, `InfiniteCanvas`…) and `Platform.kt` (`newId`, `nowMillis`, `toRadians`) | Kotlin stdlib, Compose Multiplatform, lifecycle. **No `android.*` or `java.*`** |
| `shared` | `androidMain` | Android-only helpers for the shared UI | Android |
| `shared` | `iosMain` | `MainViewController()`, `NativeSurfacesScreen` (hosts the PencilKit and PDFKit views) | UIKit / Foundation |
| `spatial` | `commonMain` | `RTree<T>`, a dynamic R-tree for 2D boxes (port of RBush, MIT); nothing Folio-specific | Kotlin stdlib only |
| `androidApp` | `main` | Activities, editor, ink engine, storage (SQLite + `org.json`), files and backups, PDF/EPUB engines, OCR, in-app updates | Anything |
| `iosApp` | – | Xcode shell that hosts `MainViewController()` | – |

The iOS targets (`iosArm64`, `iosSimulatorArm64`) stay enabled in `shared/build.gradle.kts`. Android builds don't compile them, but `./gradlew :shared:compileKotlinIosSimulatorArm64` fails as soon as common code uses a JVM or Android API. Run it before merging changes to `shared`.

## Rules

1. **Put new logic in `commonMain` when it doesn't need the platform.** Models, validation, sorting, search, text and geometry helpers belong there. Platform code calls them.
2. **Keep platform code behind small interfaces.** When common code needs a platform service, declare an interface (or `expect`) in common and implement it per platform. Avoid passing `Context` or Android types through common APIs.
3. **One helper, one place.** Shared pure helpers go in `shared/commonMain` (`TextUtils.kt`); Android view helpers go in `androidApp/ViewUtils.kt` (`dp()`, `ReaderChromeBands`). Search before adding a new one.
4. **Lifetimes.** ViewModels hold the `Application`, never an Activity or View. Objects with listeners (`PlayUpdates`, `PenSettings`, preference listeners) register once and unregister in `onDestroy`/`onCleared`. Views cancel their coroutine scopes in `onDetachedFromWindow`. Native handles (Pdfium, MediaRecorder, Readium publications) are closed by their owner.
5. **No work on the main thread** beyond layout and drawing: storage, JSON, rendering PDFs and OCR run on worker threads or `Dispatchers.IO`.
6. **Spatial queries use the R-tree.** "Which strokes are near this point or in this box" goes through `StrokeIndex.near` (padded by the tool's reach, then the tool's exact test), not a loop over the page; other items that need it use `RTree` from `:spatial`. Not for work that visits every stroke anyway (drawing, saving), for a handful of items, or off the main thread with the page's index (it is main-thread only). Each new user gets a full-scan comparison in `StrokeIndexTest`.

## Performance notes

- Release builds run R8 (`isMinifyEnabled`, `isShrinkResources`). Keep rules for JNI and reflective libraries (Pdfium, zstd, Jetpack Ink, PDFBox, Readium, ML Kit) are in `androidApp/proguard-rules.pro`. After adding a library, test the release build: R8 problems only show up there (ML Kit OCR broke until its rules were added).
- Stroke points are stored with 5 decimals. Full float precision made pages about twice as large and pushed `org.json` onto its slow `BigInteger` path; a debug build took ~40 s to open a 1.6 MB library on a loaded emulator.
- Debug builds are much slower than release on ART. Judge performance on `just release`.
- Spray ink (`NaturalMediaRenderer`) draws 12 circles per dab, a dab per `max(.7, width*.08)` units of path. Recording a page of it runs on the main thread (`CompletedInkPageCache`), and a page of thousands of dense strokes caused ANRs ("Input dispatching timed out" inside `drawCircle`). Dabs outside the canvas clip are skipped (their seeds still advance, so pixels are unchanged), one `Random` is reseeded per dab, and `CompletedInkPageCache.SPRAY_DAB_BUDGET` (10,000 dabs per recording; it was 100,000, which Play still reported as ANRs) makes the spray past it lighter (4x the spacing and 2 circles per dab instead of 12, about a twenty-fourth of the cost). Pages under the budget render exactly as before. `SprayRenderPerfTest` pins pixel equality with the old loop.
- A page's strokes are kept in an R-tree (`StrokeIndex` over `:spatial`'s `RTree`) so the eraser, lasso, Fill, scribble, taps and connectors look only at the strokes near them. It is built on a worker for pages of 256 strokes or more and kept in step on the main thread; until it is ready, tools walk the page. See `investigations/heavy-page-anr.md` for measurements.
- Known hot spots, in order of payoff:
  1. `NotebookStorage.load()` parses every page of every notebook at startup. Load notebook summaries first and pages on open.
  2. `NotebookEditor` is one large composable; splitting the toolbar, rail and sheets would limit recomposition.
  3. `InkCanvasView.onDraw` allocates per frame (`PageOrder.objects`); cache per page revision.
  4. Library thumbnails render on every launch; cache them on disk by page revision.

## Order for an iOS port

Each step is useful on Android by itself, and none needs the next.

1. **Models and JSON format → `commonMain`. Done.** Writers and the streaming reader for notebooks, reader data, the library and archive manifests (`NotebookJson`, `NotebookJsonReader`, `ReaderJson`, `LibraryJsonReader`, `ArchiveJson`, `JsonPull`, `JsonWriter`) are common, pinned against the frozen `org.json` code in the Android tests (`Legacy*`). Common tests also run on the iOS simulator (`:shared:iosSimulatorArm64Test`, about 7 minutes): that is where Kotlin/Native differences show (its regex engine broke `toSafeFileName`). `java.*` such as `Math` does not compile for iOS, so use `kotlin.math`.
2. **Storage → common. Done as rules, not as SQL.** The save, merge, conflict-copy and Trash rules are `NotebookSync` over a small `NotebookRows` interface; Android implements it with SQLite (`NotebookStorage.SqliteRows`), a memory fake tests it. An iOS implementation of `NotebookRows` (SQLite through the platform driver) is what is left. The schema and migrations stay as they are.
3. **Files and backups → Okio. Done for limits, paths and bounded copies** (`BackupFiles.kt`, with `DocumentPicker` and `BackupLocation` interfaces for the picker and the backup folder). ZIP and Zstandard have no common library, so archive compression stays platform code.
4. **ViewModels → `commonMain`. Done for the library:** `LibraryCore` holds the state, load, save and reload rules over `LibraryBackend`, `LibraryScheduler` and `LibraryMessages`; `NotebookViewModel` composes it and keeps imports and recording, which need Android services.
5. **Ink stays native per platform** behind `InkSurface` (`NativeSurfaces.kt`): Jetpack Ink on Android, PencilKit on iPadOS (`iosApp/PencilInkSurface.swift`, tried in the simulator). Strokes cross as page fractions and become plain `legacy` ink strokes, so notebooks open on both. Android's own engine is not yet behind the interface.
6. **Reader engines stay native** behind `ReaderEngine`: Pdfium and Readium on Android, PDFKit on iOS (`iosApp/PdfKitReader.swift`: open, page, go to, search; tried in the simulator). The Readium Swift toolkit (EPUB), annotations and picking a book from Files are not done. The iOS app registers its engines through `NativeSurfaces.factory` and shows a test screen (`NativeSurfacesScreen`) until the notebook screens are ported.
