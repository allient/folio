---
title: Reader pens, selection and marks
description: Writing in the PDF reader with the notebook's pens, the selection toolbar, word and stylus selection, and the highlight and underline editor.
---

The PDF reader writes and selects the way the notebook does.

## Pens

The PDF reader has no separate "Notes" step: its pens sit in the reader's top bar. One tap on a pen picks it and starts writing; the pen in use is drawn in sage (`selected` for accessibility), and tapping it again opens its settings (type, size, colour, pressure, add or delete a pen).

The pens are **every pen saved in the notebook editor** (`readerBrushes` in `ReaderChrome.kt`, from `BrushPresetStore` in the `editor` preferences), in the same order, so colours, widths and several highlighters in different colours are ready to use without editing anything, and a pen you change in the reader changes in the notebook. They scroll in their own strip (three visible, on a phone and a tablet alike) so the eraser, undo and the other actions stay in place; the strip scrolls to keep the pen in use in view. A pen in use that is not saved is added to the strip, and without any saved pen the Pen, Highlighter and Pencil stand in. Long-pressing any pen opens the same settings.

Highlighters come in two tips: **Text** and **Wide** keep the chisel tip, **Round** (variant `round`) has a round tip. **Straight highlighter** keeps the pen's own tip (older marks straightened in 1.0.42-1.0.46, variant `straight`, still draw round).

Picking a pen hides the other reader controls and keeps the top bar on screen, with the pen in use in sage and **Undo** and **Redo** active. With **Gestures → Hide the bar while writing** on (off by default) the bar hides as soon as a pen is picked, and a short **finger** tap in the middle of the page shows or hides it; a stylus tap still leaves a dot. While a pen or the eraser is active and **Gestures → Write with finger** is on, one finger writes and **two fingers swiping sideways turn the page**. With it off, only the pen writes: a finger scrolls, swipes pages and pinches to zoom as in reading, and a hand resting on the screen is ignored while the pen touches or hovers (finger touches shortly after the pen are dropped: 250 ms after it was last in hover range, 300 ms after it last touched, or 700 ms for pens that don't report hover; `PenProximity`). The switch is shared with notebooks (`FingerDrawing`, `editor` preferences), and the first pen touch on a device turns it off once, with a notice; after that it stays as the person sets it. Even with the switch on, a finger touch while the pen touches or hovers (or just after, by the same timing) is ignored, and a finger stroke cut short by the pen is never saved. Notebooks follow the same rules and also take back small finger marks made up to 500 ms before the pen lands; a palm Android itself rejects (`FLAG_CANCELED`) only drops that touch, not the pen stroke (right to left for the next page, or the reverse in right-to-left books). The **eye** (Read mode) at the start of the pens is always there and marked while no pen is active; tapping it puts the pen down and returns to reading (Read mode pans and zooms and brings back all the reader controls). Back and tapping the eraser again do the same. The first time the bar hides, a short notice explains the middle tap.

**Continuous scrolling** stays while a pen or the eraser is picked. The pen writes on the page under it; with **Write with finger** off one finger scrolls, and with it on two fingers do. A second finger cancels the stroke the first began, so scrolling never writes, and a hand resting on a neighbouring page is rejected like one on the page being written. Pinch zoom, the laser and the pen buttons work as in reading, Undo takes the newest stroke of the pages on screen, and the two-page view still shows a single page while writing.

The top bar is one scrolling row after the back arrow. Tablets: the **eye (Read)**, the **saved pens** (five visible, scrolling), **Eraser**, Undo, Redo, Bookmark, Gestures, Doc, More; the order never changes when a pen is picked, and Undo and Redo are dimmed while reading. Phones (under 600 dp): the eye, the saved pens (three visible), Eraser, Bookmark, Gestures, Doc and More; while writing Undo and Redo join after the Eraser. Search is the first button of the bottom Progress panel (where Contents was; Contents stays in the tab bar). OCR is not in the bar; **More → Recognize scanned page** still runs it. Select text is in the bottom bar. EPUBs have no ink, so they keep a **Notes** button that opens highlights and notes.

Ink is stored in the annotation anchor: `brush`, `engine`, `variant`, `texture`, `grain`, `angle`, `sensitivity`, `pressures` and `times` (milliseconds since pen-down, so a saved stroke replays exactly like the live one). Older plain-line ink renders unchanged, and exporting the annotated PDF still flattens brush strokes to plain ink.

A finished stroke stays visible as a pending preview until its saved copy is projected, so lifting the pen never flashes. Footer text and the undo and redo buttons do not change while a stroke is saving.

**Pen buttons** (Gestures → Pen buttons, shared with notebooks): a click of the pen's primary or secondary button switches between the pen and the eraser (primary, by default), goes back to the previous tool, undoes, redoes or opens the pen settings; holding a button as the pen touches the page erases with that stroke; a Bluetooth pen that sends its buttons as keys (Android 14 stylus keys, or Page Down and Page Up from a device that is not a full keyboard, like the Redmi Smart Pen) runs the **Bluetooth pen** actions in any pen state: next or previous page by default, or any click action, when the button is let go after a short press; holding it while writing erases with those strokes (or whatever the hold setting says); the Lenovo Tab Pen Plus sends a single click, double click and long press as keys 600, 601 and 603: single click is the primary button, double click the secondary, and long press has its own **Long press (Bluetooth pen)** setting (nothing by default); the Xiaomi Focus Pen Pro's squeeze (key Button 7) counts as the primary button (not yet checked on our own hardware; its slides and double tap are not supported); Page Up/Down from a real keyboard still turn pages. Passive pens only report their buttons while near the screen; About → long press on the version opens a test screen that shows what a pen sends.

The reader only draws while a pen is picked. In reading mode (no pen chosen) the stylus selects and pans like a finger and never leaves ink; the former **Stylus for writing** option, which let the stylus write without picking a pen, was removed. While a pen is active, a short stylus touch is a dot, never a page tap that opens the menu or turns the page.

## Selecting text

- **Long press** a word (finger or stylus) to select it, then drag the handles to extend. The handles are a stem with a large dot and a 40 dp grab area. With the stylus, hold still slightly longer than with a finger, so pauses while writing do not select.
- Touching a handle with the stylus only moves the handle; it never draws.
- A long press never opens the mark editor. When the selection touches a saved mark, the toolbar shows a **palette** button for it.

The selection toolbar is one compact row: grip, highlight, underline (solid, wavy or dashed), color, copy, note, a **More** menu (search in book, share, remove marks) and close. Drag the grip to move it; it starts 40 dp clear of the selection handles.

## Highlight and underline editor

Choose the type, see a live preview, pick one of 11 colors or a custom color (the notebook's color picker), then **Save** or **Delete**. The first four colors are the original palette, so existing marks keep their swatch.

## Bars and icons

The reader's top and bottom bars are compact (`ReaderAction`, 50 dp) and use Lucide icons for controls without a custom Folio glyph.
