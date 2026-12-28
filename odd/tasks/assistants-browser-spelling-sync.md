# Assistants, browser, spelling and folder sync (#39, #36)
Objective: finish what issues #39 and #36 ask for. Branch: `development` (units in worktrees `feat/assistant-edits`, `feat/browser-spelling`, `feat/folder-sync`, merged back). Delivery: exception-ok (the maintainer asked for one release with everything). Tests: `:shared:testAndroidHostTest`, `:link:test`, `:desktopApp:test`, focused `connectedDebugAndroidTest` classes.

## Specs
- S1 (#39) "structured handwriting, PDF annotations, and revision history in near real time": an assistant can list the books of the tablet and read their highlights, underlines, notes and which pages have ink.
- S2 (#39) "revision history": an assistant can list earlier versions of a note and read what one said. Assumption: versions are kept on the computer, encrypted like the kept notes, bounded in number and size.
- S3 (#39) "Read-only access by default, explicit approval for edits": an assistant can suggest an addition to a note. Nothing changes until the person says yes **on the tablet**, seeing what will be added. It is behind a switch of its own, off by default. It only adds (typed text or a sticky note); it never changes or deletes what is there.
- S4 (#39) "local-first storage, and no mandatory paid AI service": nothing new leaves the two devices.
- S5 (#36) "Built-in mini web browser : for quick search function"; use cases "quick word meaning check, quick copying text and pictures, share screen and ask a question to any ai websites, select and search"; "split view next to your note, or in a small floating window": "both".
- S6 (#36) "Spellcheck for handwritten notes".
- S7 (#36) "support syncthing: for syncing": notes stay in step between devices through a folder that Syncthing (or any other program) syncs. No note is ever lost: both sides changed gives two notes; a deletion is never carried over.
- S8 All text in the eight languages; docs, AGENTS.md and the privacy policy say what is new.

## Tasks
- [x] T1 S1-S4, S8: delegated (parallel unit), `feat/assistant-edits`. Risk: items 2, 3.
- [x] T2 S5, S6, S8: delegated (parallel unit), `feat/browser-spelling`. Risk: item 2 (web content).
- [x] T3 S7, S8: delegated (parallel unit), `feat/folder-sync`. Risk: item 1 (stored notes).
- [x] T4 Merge, privacy policy, seam check, independent check of T1 and T3, tablet check, release: parent.

## Log
- L1 2026-12-27, the maintainer: "can you cmomplete 39 and also complete 36.." and "after all is xompleted do some testign on my tabet using argetn and when you are ready all features requested and bug fixed d commit ush and merge dev to main and create a nw tag".
- L2 2026-12-27, independent checks and what they changed. T1: a suggestion could hide text (invisible characters, text below the fold, piled marks): 6504f4f7, d6f5cb06. T2: a website could show another site's address, crash Folio through its saved state, and Back stayed on the error screen: a40ac6b1; the last case (a page that opens on the next try) and web text landing off the screen: 62ace9e0. T3: two devices with one sync id, and a failed save followed by the app's end, lost text: 3250ef39, checked again without losses.
- L3 2026-12-27, known limits of T3 left as they are: a pass waits while someone writes without a pause on a page of thousands of strokes; removing only a tag or an attachment may be undone if the app ends before the next pass.
- L4 2026-12-27, checks of the merged code. Build, lint, host tests (Android, shared, link, desktop), viewer and docs tests pass. Device suite on two emulators: 23 of 741 failed; run again beside the code from before these features (38c850aa), every one that still fails fails there too (memory limit of the emulator, crowded test library, Zoom button and scroll tests on Tab_API33, a flick test). On the MNP1095 all 37 tests of the new features pass; one found the web panel loading for ever when an address brings no page: 77a705db. Release build: upgrade from 1.0.59, old note, web panel, PDF and sync folder work. Sync folder tried on the MNP1095 with its library: 39 notes written, a second sync changes nothing.
