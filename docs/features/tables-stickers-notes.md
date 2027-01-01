---
title: "Tables, stickers and sticky notes"
description: "Tables, stickers and sticky notes on Folio pages: how they work and how they are stored."
---

Three page objects added to the notebook editor (**Insert** or **Tools** → **Table**, **Stickers**, **Sticky**).

## Data model

Files: `NotebookStorage.kt` (`InkBlock`, JSON), `DrawingRenderer.kt` (`drawBlock`), `CompletedInkPageCache.kt`, `InkCanvasView.kt`, `BlockUi.kt`.

- **Tables and sticky notes** are `InkBlock`s stored in `NotebookPage.blocks` (JSON key `blocks`, absent in old files and read as empty).
  Geometry is page-normalised like images (`x`, `y`, `width`, `height`; infinite canvases are unclamped).
  - Table: `rows` and `columns` are fractions summing to 1, `headerRow`, `headerColumn`, `borderWidth` (0..8), `borderColor`, `fill` (0 = none), `headerFill`.
  - Sticky note: `fill` is the note colour, `text`, `textSize`.
- **Stickers** are ordinary `InkImage`s. The emoji is rendered to a 512 px transparent PNG in `filesDir/media` (`renderStickerFile`), so import, export, backup and
  the image selection/resize code all work unchanged. The medical category also offers outline diagrams (`diagram:<id>`), drawn into the same PNG (see `medical-study.md`).
- **Study covers** are `InkBlock`s with `kind = "cover"`, drawn over everything rather than before ink (see `medical-study.md`).
- Blocks are drawn per layer after images and **before** ink, so pen strokes write over tables and notes. The retained-command cache has a `${layer}/blocks` record.

## Ink moves with a table

When a block is picked for a drag (`startBlockDrag`), every stroke on an editable layer whose bounding-box centre is inside the block is remembered.
Moving the table translates those strokes by the same amount; resizing scales their points about the table's top-left corner. The block list and the strokes are published
together through `onBlocksChanged(blocks, strokes)` so a single page edit (and a single undo step) covers both.
Strokes are not otherwise linked to the table: a stroke written outside it and later overlapped does not follow it.

## Interaction

- Inserting a table switches to **Objects** mode with the table selected; a sticky note is selected in the current tool. The selection bar sits right under the block
  (table: **Edit** for rows, columns, headers and merges, **Fill** for border width, border and fill colour, **Arrange**, **Delete**; sticky note: **Edit** text, **Fill** for colour and
  text size, **Arrange**, **Delete**). Drag the block to move it, drag a handle to resize.
- In Objects mode a finger only selects/moves objects when **Write with finger** is on (Gestures panel), the same rule that already applied to images and text boxes.
- Tap empty page in Objects mode to deselect.

## Cells, rows, columns and merges

- Entering Objects mode (Text → **Arrange objects**, or long-press when "Long press to select" is on) and tapping a table selects it; **tapping a cell selects the cell**
  (blue highlight). Tapping a second cell extends the selection to the rectangle between them, grown to include any merged range it cuts through. Tapping the same single cell again clears it.
- **Edit** on the table bar opens the table sheet. With a cell or range selected it starts with **Row above / Row below / Column left / Column right**,
  **Delete row / Delete column** (every selected row or column), **Merge** and **Unmerge**; below that come the Rows/Columns +/- counters, **Equal sizes** and the header toggles.
- Merges are stored as `merges: [[firstRow, firstColumn, lastRow, lastColumn], ...]` on the block. Inserting or deleting rows and columns shifts, grows or drops merges
  (`InkBlock.insertRow/insertColumn/deleteRow/deleteColumn` in `BlockUi.kt`). Merging draws no grid lines inside the merged range; header shading is by position, so a merged header stays shaded.
- Verified on the emulator: select one cell, extend to two, merge (interior line disappears, Unmerge becomes enabled), then Row below (a fourth row appears and the merge is kept).
  Not yet exercised: Delete row/column with merges present, Column left/right, and Unmerge.

## Known gaps

- Cells have no typed text; tables carry ink only. Individual row and column dividers cannot be dragged (use Equalize, or resize the whole table).
- No per-cell fill or row/column selection handles as in the reference design.
- A cell tap also happens on the tap that first selects the table, so the first tap selects the table and that cell together.
- Sticker set is built-in emoji (five categories); there is no sticker search, recents, or imported sticker packs.
- Exports use the shared page renderer, so blocks are drawn in PNG and PDF exports; this has not been checked on a real export yet.
- Stickers and sticky notes were built but not exercised on a device yet.

## Sticky notes by hand, typed and folded

**Sticky** asks for the colour and how the note is made:

- **Write by hand:** the note appears where there is room on the screen and the pen writes on it at once. It grows with the writing, and Undo takes back the stroke and the growth together.
- **Type:** the note opens with the keyboard.

The arrow in a note's corner folds it to a slim strip with its first words (a small scribble when it was written by hand), and what is written or placed on it goes with it. A tap on the strip, with pen or finger, opens it again as it was. **Fold** is also in the bar of a selected note.

Stored as `folded` in the note's block, written only while it is folded: the open size and the id of a hidden layer that holds what was on it. Versions that do not know it show a small note and a hidden layer, and lose nothing. The iPad app shows the strip as a small note and cannot open it yet.

## Pasted text keeps its look

Text pasted into a text box or a typed sticky note keeps its bold, italics, underline, crossed-out words, headings and lists. Markdown is turned into the same: `**bold**`, `*italics*`, `~~crossed out~~`, `` `code` ``, `# headings`, `-` and `1.` lists, `- [ ]` tasks, `>` quotes and links. Marks that are not Markdown, as in `2 * 3 * 4` or `snake_case`, stay as they are. Colours, sizes and fonts of the source are not taken over, and pictures are left out.

In a text box, **Bold**, **Italic** and **Underline** change only the selected words when some are selected, and the whole box otherwise.

Stored as `styles` beside `text`, written only when set: the length of the text, then ranges with a number that adds up bold 1, italic 2, underline 4, crossed out 8, heading 16, title 32 and code 64 (`11;2-6:1`). Versions that do not know it show the plain words.

## Videos and GIFs

**Insert → Video** takes a YouTube link or a video from the device. It stands on the page as a picture that can be moved, turned, resized and written on like any other, and the round sign in its middle plays it right there. A tap pauses a video of the device and shows a bar to move through it; the cross ends it. The pen keeps writing beside it while it plays. A YouTube link typed under **Link to Website** becomes a video too, and a link with a time (`t=90`) starts there.

An animated GIF inserted with **Image** has the same sign and moves until the cross is tapped (Android 9 or later).

Limits: a video file can have up to 128 MB, and every backup that holds the note takes it along. YouTube needs the internet, and some videos may only be watched on YouTube itself. On the desktop app, in the browser and on the iPad a video is its picture.

Stored in the picture: `video` with the `path` of the file, or `link` with the address. Versions that do not know them show the picture.

## Hold with a finger

Keep a finger still on the page for a moment. On writing it selects the whole word; on a note, a text or a picture it selects that, with its bar. The pen keeps writing anywhere else, which lets the selection go. On bare paper a small menu opens: **Paste** (what was copied in Folio or in another app, where the finger is), **Add to outline** and **Sticky note**. The pen never opens it: a pen held still writes.

It can be turned off in **Gestures → Hold with a finger**. On an infinite canvas holding bare paper still adds a pin.
