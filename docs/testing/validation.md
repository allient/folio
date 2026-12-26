---
title: "Validation — 2026-10-16"
description: "Test results for Folio on the Android tablet emulator: builds, instrumented tests and UI flows."
---

Validated on the isolated `Knotes_Tablet` Android API 36 emulator, configured at 1200 × 1920. The XPPen tablet was disconnected during this work.

## Version 1.0.61 (2026-12-25)

Links, files and recordings can be edited (#40), and Folio for Mac and Windows is offered to everybody.

- **The whole suite:** 656 device tests on `Knotes_Tablet` (API 36, portrait), 8 failures. All 8 also fail on the code before this version: five need an empty library, two backup tests need a heap of 512 MB or less, and `ReaderReadScrollTest.oneFingerScrollsAfterALongPress`.
- `BrowserShareTabsTest` (new): the two tabs of FolioDrop. By hand on the emulator: both tabs, tablet and phone size, light and dark, up to the **Show on a computer** screen.
- Lint has no errors; the shared, desktop, connection and website tests pass.
- **Website:** built and looked at 1280, 700 and 390 px wide; the download links were tried against the real releases.
- **R8 build** (debug key, Folio Dev's ID, without Firebase): writing in a note, a link card added, renamed and found after a restart, a PDF with text recognition and annotated export, an EPUB, FolioDrop up to **Show on a computer**.
- **Not tried yet:** the Intel Mac installer (built only by the release workflow), and the Windows app on a Windows computer.

## Version 1.0.60 (2026-12-25)

The Android app is the same as in 1.0.59, so its device suite was not run again. New is how the desktop installers are made: the Mac one is signed and checked by Apple.

- **The release workflow, installers only** (run 51802749727, publishing nothing): both installers were built, Apple accepted the app and the `.dmg`, and on a second machine macOS accepted both and the app answered.
- **That `.dmg` on a Mac**, marked as downloaded: `spctl` says "Notarized Developer ID", and the app opens its window with an empty data folder.
- The Windows installer is not signed and was not tried on a Windows computer.

## Version 1.0.59 (2026-12-24)

A report from a Galaxy Tab A8 (1.0.57) was repeated on the `Knotes_Tablet` emulator at that tablet's size (1920 × 1200, 240 dpi). All four Fit choices only reset the zoom, so none showed a whole page in landscape; and opening a notebook beside a book in portrait saved the pane's shape as the full page's (1.58 became 3.26), which stretched and cut pages from then on.

- `PageFitTest` (shared) and `PageFitDeviceTest` (5 tests): each Fit in landscape in both page layouts, turning the tablet, beside a book in both orientations, a wrong shape saved by an older version, and a very low view.
- **The whole suite:** 651 device tests on `Knotes_Tablet` (API 36, portrait), 10 failures, the same 10 as for 1.0.58 (below). `InkMeshCacheTest` passed when run again. `NotebookScrollPenTest.aFlickKeepsScrollingFingerWritingOff` fails most times: the page stops where the finger lifts. It does the same without this version's changes (3 of 4 runs), so it is still to be looked into.
- Lint has no errors, the shared tests pass, and shared code compiles for iOS and desktop.
- **R8 build:** a notebook in landscape, before and after Fit to screen.

## Version 1.0.58 (2026-12-24)

The whole suite (650 device tests) ran on the `Knotes_Tablet` emulator (API 36, portrait). The shared, connection and web app tests pass, lint has no errors, and shared code compiles for iOS.

- **10 tests failed in the suite, none from a change in this version.** Five need an empty library (`HeavyInfiniteCanvasTest`, two of `QuickStrokesTest`): their card was below the first screen; they pass with one. Two backup tests need a heap of 512 MB or less (this emulator has 576 MB). `ReaderReadScrollTest.oneFingerScrollsAfterALongPress` fails the same way on 1.0.57. `NotebookScrollPenTest.aFlickKeepsScrolling…` and `InkMeshCacheTest` depend on timing: they failed and passed, the first on both versions.
- The progress in the log stopped at 594 of 650, so the last 13 classes ran again: 98 tests, all pass.
- **R8 build** (debug key): writing in a note and finding it after a restart, a PDF with text recognition and annotated export, an EPUB, FolioDrop.

## Version 1.0.57 (2026-12-23)

The whole suite (602 device tests) ran split between the `Tab_API33` emulator (portrait, 512 MB heap) and the MNP1095. Lint has no errors, the shared tests pass and the R8 build opens.

- **Emulator:** 13 failures came from the "What do you use Folio for?" question, which covers the library on a fresh install. Close it once before running the suite. After that every one of them passes, as do the reader, pen, palm, mesh and backup classes.
- **MNP1095:** 13 tests fail in the same way on the exact 1.0.56 code, so they are not new: 5 in `ReaderReadScrollTest` (fast-scroll handle), 4 in `ReaderScrollPenTest` and 4 in `NotebookScrollPenTest` (a pen landing beside palms). They pass on the emulator. **Not investigated yet:** whether the cause is the tests on this tablet or the app. `BackupSnapshotTest.savesNeverFail…` also fails there on both versions (`SQLITE_BUSY`), and `BackupStreamingTest` needs a heap of 512 MB or less.
- Do not open another app on a device while its tests run: it covers the screen and the reader tests fail.

## Build and instrumentation

`ANDROID_SERIAL=emulator-5554 ./gradlew :androidApp:connectedDebugAndroidTest`

Result: **19 tests passed, no failures**. The tests cover legacy storage migration and interrupted-write recovery, SQLite round trips and changes, corrupt-source protection, backup assets and imported identities, invalid archive cleanup, image/PDF/PNG handling, pressure cutoff and historical samples, finger/layer rejection, saving before pen-up, object movement, shapes, erasing, and fill.

The HTML report is generated at `apps/mobile/androidApp/build/reports/androidTests/connected/debug/index.html`.

## Navigation and visual review

Recorded and replayed `.argent/flows/boox-editor-navigation.yaml` end to end. Result: **PASS**, 33 executable steps passed; four additional steps are descriptive echoes. The path creates a notebook, adds a layer, adds a page, opens/closes page navigation, enters/exits focus mode, and returns to the library. Each replay creates one notebook.

Run again with `argent flow run boox-editor-navigation --platform android --device emulator-5554` when the emulator is running and the APK is installed.

The recorder initially selected duplicated child labels in two tool-rail buttons. Their stable resource IDs were verified with `editor-selector-check.yaml`, then used in the final flow. No coordinate taps remain in the saved navigation flow. A stale Android devtools snapshot during live authoring was recovered by restarting only the emulator's Argent services; the final replay completed without manual intervention or warnings.

The app was reopened after the replay and retained the created notebooks/pages in SQLite. Final screenshots: [library](../../apps/docs/src/assets/screenshots/library.png) and [editor](../../apps/docs/src/assets/screenshots/editor.png). System bars are hidden; the writing page remains blank white by default.

## Remaining validation

These checks do not establish physical XPPen pressure behavior, pen latency, microphone quality, or complete BOOX feature parity. The actual tablet needs a later handwriting check. See [feature coverage](/features/boox-feature-coverage/) for implemented features and remaining gaps.

## Canvas toolbox update

The subsequent canvas-tools update passed **38 instrumented tests** on the same isolated emulator and a full recorded toolbox navigation replay. It adds all three eraser modes, vector holes in filled shapes, ten shapes, selection transforms and brush controls. See [canvas tools review](/features/canvas-tools-review/) for exact coverage, the one non-fatal idle warning, test commands and hardware limitations. The final APK was updated in place on the connected XPPen tablet; device data was not reset.

## Many gesture tests fail at once: check the orientation first

**Symptom.** Dozens of failures together in `ReaderScrollPenTest`, `ReaderReadScrollTest`, `NotebookScrollPenTest` and `PageManagerScrollTest`, most of them a bare `AssertionError`, and the emulator window shows the app lying on its side.

**Cause.** These tests are written for a tablet held in portrait. `user_rotation` counts from the device's own shape, so the same number is portrait on one emulator and landscape on another:

| Emulator | `wm size` | Portrait |
|---|---|---|
| `Knotes_Tablet` | 1200x1920 | `user_rotation 0` |
| `Tab_API33` | 1920x1200 | `user_rotation 1` |

**Fix.**

```bash
adb -s <serial> shell wm size      # taller than wide: use 0; wider than tall: use 1
adb -s <serial> shell "settings put system accelerometer_rotation 0; settings put system user_rotation <0 or 1>"
adb -s <serial> shell dumpsys window displays | grep -o "cur=[0-9x]*" | head -1   # must be taller than wide
```

Then run the failed classes again before looking for a bug in the app. `just test-affected --run` picks the rotation by itself; `just test-device`, a direct Gradle run and `adb shell am instrument` do not.

## Tests that depend on the device's settings

- `BackupStreamingTest` and `ReaderBackupStreamingTest` ask for a heap of 512 MB or less and stop with `heap 603979776` on `Knotes_Tablet` (576 MB). On the emulator: `adb root`, then `adb shell "setprop dalvik.vm.heapsize 512m; stop; start"`; it lasts until the emulator restarts.
- Device tests run with the settings saved in Folio Dev. A test that counts strokes turns **Beautify** off itself, and one that needs Ink's low-latency layer picks a solid pen: a pencil has none.
- `ReaderReadScrollTest.oneFingerScrollsAfterALongPress` fails on `Knotes_Tablet` since 1.0.55 or earlier (seen 2026-12-23 on the 1.0.55 code too); not looked into yet.
