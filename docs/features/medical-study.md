---
title: "Medical study tools"
description: "Folio's tools for medical students and clinicians: the Medical template shelf, anatomy stickers, clinical symbols and hide-and-reveal study covers."
---

The first set of tools for one profession: medical students and clinicians. Everything is built from existing page parts, so there is no format change: older versions open these notes. They show a cover as a coloured box and a medical template as ruled paper.

## Medical templates

The **Medical** shelf in the New note sheet and the Templates dialog (`NotebookTemplateCatalog`, category `Medical`) holds eight papers. They are drawn by `PaperTemplates.kt` like the other built-ins, without printed words: headings are boxes, bold letters or small icons.

| Id | Name | What it draws |
|---|---|---|
| `ecg` | ECG paper | 1 mm / 5 mm red grid sized to the page (minor lines only when 1 mm ≥ 3 px), a header row and four rhythm strips with 10 mm calibration pulses |
| `soap` | SOAP note | Header boxes, then S, O, A, P sections marked by bold letters |
| `history-physical` | History and physical | Header boxes and ruled sections for the history and the exam |
| `drug-cards` | Drug cards | Cards with a capsule icon and ruled fields |
| `differential` | Differential diagnosis | Columns for for (+), against (−) and tests (lens icon), 12 numbered rows |
| `anatomy-labels` | Anatomy with labels | A dot-grid drawing area and 20 numbered label lines |
| `lab-fishbones` | Lab fishbones | Chemistry fishbones and CBC `>—<` diagrams, five rows |
| `rotation-log` | Rotation log | 18 rows with tick boxes |

The names are translated in `strings_home.xml` (`template_ecg` …, `template_category_medical`).

## Anatomy stickers

**Stickers** has a last category (🩺) with medical emoji the font can draw and six original outline diagrams: body front, body back, lungs, heart, kidney and tooth (`AnatomyDiagrams` in shared `MedicalStickers.kt`). Each diagram is a list of strokes in a 0..1 box (closed or open, solid or dashed for hidden lines) plus dots, smoothed with quadratic midpoints (`smoothed`). The id is `diagram:<name>` in the sticker list.

A diagram becomes a sticker like an emoji does: `renderStickerFile` draws it into the 512 px PNG (`drawDiagram`, lines 1.6 % of the size), so it is an ordinary `InkImage` that moves, scales, exports and backs up as before. On dark paper the line is light (`DiagramInkOnDark`).

## Clinical symbols

The Text box editor has a **Symbols** button that opens a row of clinical shorthand (`ClinicalSymbols.all`): arrows, Δ, ℞, Ø, ♂, ♀, ±, ≈, ≠, ≤, ≥, °, µ, ×, ∴, ∵, ~, ⊕, ⊖, ✓, ½, ¼, and c̄ s̄ ā p̄ q̄ x̄ (a letter plus the combining macron U+0304). `ClinicalSymbols.insert` replaces the selection and returns the new caret. The picker is `SymbolPicker.kt`.

## Hide-and-reveal study

The **Study** rail button (added once for existing toolbars with `toolbarStudyAdded`; also under Insert → Cover and in More when it is off the rail) opens a panel with **Draw covers** and **Study mode**.

- **Draw covers** (`CanvasMode.Cover`): drag a box over what should be hidden. A box smaller than 1.5 % of the page on a side is ignored (`StudyCovers.dragged`), except a long, flat sideways drag, which covers one line of text (3 % of the page tall, centred on the drag); a hidden or locked layer refuses it. A cover is an `InkBlock` with `kind = "cover"` on the active layer, above its ink. Select it like a note to move, resize or delete it.
- **Study mode**: each cover is a solid box with a "?" until it is tapped (pen or finger); tapping again hides it. Taps on a cover never write. The bar at the top shows "N of M revealed", **Reveal all** / **Hide all** and **Done**. Revealed covers are kept by the editor (`rememberSaveable`) for the session, so rotation keeps them, and every page view gets the same set; nothing is saved.
- Outside study mode covers are a light tint with a dashed edge, so the content stays readable while editing.

Covers are drawn last, over ink, text and images (`NotebookRenderer.drawCovers`), never inside the flattened-ink layers (`CompletedInkPageCache` passes `covers = false`). Exports and thumbnails show them as the editing tint. Older versions read a cover as a table-like block and draw it as a filled box.

## Flashcards and stamps

Covers are also flashcards with spaced repetition (Study → **Review flashcards**), and the Medical stamps (lab fishbones, ECG complex, pedigree, fractures, organs, cells, equipment) insert as editable ink. Both are described in `fields-and-professions.md`.

## Tests

- Shared: `MedicalStickersTest`, `StudyCoversTest`, `NewTemplatesCatalogTest`, `NewNotePageTest`.
- Device: `NewTemplatesTest` (every medical template draws), `StudyCoversDeviceTest` (drawing a cover, refusals, study taps without ink, rendering, JSON round trip).
