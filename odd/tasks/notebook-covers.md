# Notebook covers and What's new (issue #50)

Branch `development`, on top of the uncommitted fix for #51. Delivery: single change, committed when the user says so. Tests: `:shared:testAndroidHostTest`, `:shared:jvmTest`, focused device tests on Knotes_Tablet.

## Specs

- S1 "allow add covers on notebooks": the New note sheet has a cover and a paper tile; the cover shelves are the person's own pictures and Folio's own drawings, with a **No cover** tile. Reference screens are another app's: nothing of its art or brand is copied.
- S2 An existing notebook gets **Add cover** / **Change cover** in its details, and the library shows it at once (grid, list, folder mosaic, Trash).
- S3 Notes without a cover are stored and drawn exactly as before. `cover` uses the key and colour values of `feat/ui-redesign`; an own picture is `coverPicture: {path}`, carried by `.folio` files, backups, the sync folder and duplicates.
- S4 "when user installs new version also show something cool like this": once after an update, never on a fresh install, over the library only and after the other first-run questions; also from About.
- S5 All text in the eight languages, light and dark theme, phone and tablet.
- S6 Richer covers: paintings in Art, simple line-drawn characters in Illustration, more food, and shelves related to the categories the paper templates already have.

## Tasks

- [x] T1 (S3) model, JSON, archives, sync, schema. Inline.
- [x] T2 (S1) drawn covers and the book. Inline.
- [x] T3 (S1, S2) sheet, details, library, own pictures. Inline.
- [x] T4 (S4) What's new. Inline.
- [x] T5 (S5) strings, docs, checks. Inline.
- [x] T6 (S6) paintings, new drawings, field shelves. Inline.

## Log

- L1 2026-12-28, the user: "add a feature https://github.com/allient/folio/issues/50 on folio to allow allow add covers on notebooks [Image #16] [Image #17] [Image #18] [Image #19] also when user sinstall new version also show soemhtng cool like thsi [Image #15]"
- L2 2026-12-28: built and checked on Knotes_Tablet, light and dark, tablet and 411 dp. The cover file tests (`NotebookCoverFilesTest`) and `WhatsNewTest` pass. Uncommitted.
- L3 2026-12-28, the user: "imrpve [Image #24] [Image #25] [Image #26] [Image #27] add also some relate to current  categories on paper already exust"
- L4 2026-12-28, the user: "ann more covrs speciall for teh ones related to profesions". Five more per field shelf (55), 160 covers in all.
- L5 2026-12-28, the user: "on code add some relatesd to AI and techology .. on scinede universe  geoply planets, ... physics ..". Seven more in Code, eleven in Science, 178 covers in all.
- L6 2026-12-28, the user: "commit push and create a new tag for a new app vesion before that amke sure webapp and desktop app supports the new features.." Covers now show in Folio for Mac and Windows (`NoteCards.kt`; an own picture travels as a file named in the outline) and in FolioDrop (`cover` in the list, `COVER` answers with the book). Version 1.0.65.
