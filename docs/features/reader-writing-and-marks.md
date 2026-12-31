---
title: Reader pens, selection and marks
description: Writing in the PDF reader with the notebook's pens, the selection toolbar, word and stylus selection, marks, links, quote cards and dictionaries.
---

The PDF reader writes and selects the way the notebook does.

## Pens

The PDF reader has no separate "Notes" step: its pens sit in the reader's top bar. One tap on a pen picks it and starts writing; the pen in use is drawn in sage (`selected` for accessibility), and tapping it again opens its settings (type, size, colour, pressure, add or delete a pen).

The pens are **every pen saved in the notebook editor** (`readerBrushes` in `ReaderChrome.kt`, from `BrushPresetStore` in the `editor` preferences), in the same order, so colours, widths and several highlighters in different colours are ready to use without editing anything, and a pen you change in the reader changes in the notebook. They scroll in their own strip (three visible, on a phone and a tablet alike) so the eraser, undo and the other actions stay in place; the strip scrolls to keep the pen in use in view. A pen in use that is not saved is added to the strip, and without any saved pen the Pen, Highlighter and Pencil stand in. Long-pressing any pen opens the same settings.

Highlighters come in two tips: **Text** and **Wide** keep the chisel tip, **Round** (variant `round`) has a round tip. **Straight highlighter** keeps the pen's own tip (older marks straightened in 1.0.42-1.0.46, variant `straight`, still draw round).

Picking a pen hides the other reader controls and keeps the top bar on screen, with the pen in use in sage and **Undo** and **Redo** active. The bar hides as soon as you write, or with its last button. A small, half-clear tab at the top of the page then says where it is: tap it with a **finger**, or tap the middle of the page, and the bar is back (a pen writes there, and a stylus tap still leaves a dot). **Gestures → Hide the bar while writing** (on by default) keeps it on screen when turned off. While a pen or the eraser is active and **Gestures → Write with finger** is on, one finger writes and **two fingers swiping sideways turn the page**. With it off, only the pen writes: a finger scrolls, swipes pages and pinches to zoom as in reading, and a hand resting on the screen is ignored while the pen touches or hovers (finger touches shortly after the pen are dropped: 250 ms after it was last in hover range, 300 ms after it last touched, or 700 ms for pens that don't report hover; `PenProximity`). The switch is shared with notebooks (`FingerDrawing`, `editor` preferences), and the first pen touch on a device turns it off once, with a notice; after that it stays as the person sets it. Even with the switch on, a finger touch while the pen touches or hovers (or just after, by the same timing) is ignored, and a finger stroke cut short by the pen is never saved. Notebooks follow the same rules and also take back small finger marks made up to 500 ms before the pen lands; a palm Android itself rejects (`FLAG_CANCELED`) only drops that touch, not the pen stroke (right to left for the next page, or the reverse in right-to-left books). The **eye** (Read mode) at the start of the pens is always there and marked while no pen is active; tapping it puts the pen down and returns to reading (Read mode pans and zooms and brings back all the reader controls). Back does the same. The first time the bar hides, a short notice explains the middle tap.

**Continuous scrolling** stays while a pen or the eraser is picked. The pen writes on the page under it; with **Write with finger** off one finger scrolls, and with it on two fingers do. A second finger cancels the stroke the first began, so scrolling never writes, and a hand resting on a neighbouring page is rejected like one on the page being written. Pinch zoom, the laser and the pen buttons work as in reading, Undo takes the newest stroke of the pages on screen, and the two-page view still shows a single page while writing.

Two rows stand above the page. The first says where you are: back, the open books, the page with previous and next, Search, Bookmark and More (a phone shows Search while reading and the page while writing). The second is what you write with: **Read**, the **saved pens** as standing pens, **Eraser**, Undo, Redo and Laser, and while writing the pen's width and colour (on a tablet) and the button that hides the bar. Tap a pen to use it, tap it again to change it. The order never changes when a pen is picked. Phones show fewer pens at once; the strip scrolls. **More** has the other books and every export, and **More → Customize toolbar** hides and orders the tools of the bar; **More → Recognize scanned page** runs OCR. EPUBs have no ink, so they have no second row, and a **Notes** button that opens highlights and notes. Below the page are Contents, the page slider, the page number and **Display**.

Ink is stored in the annotation anchor: `brush`, `engine`, `variant`, `texture`, `grain`, `angle`, `sensitivity`, `pressures` and `times` (milliseconds since pen-down, so a saved stroke replays exactly like the live one). Older plain-line ink renders unchanged, and exporting the annotated PDF still flattens brush strokes to plain ink.

A finished stroke stays visible as a pending preview until its saved copy is projected, so lifting the pen never flashes. Footer text and the undo and redo buttons do not change while a stroke is saving.

**Eraser.** Tap it to erase, tap it again to choose how: **Pixel** takes only the ink under it (with a size), **Stroke** takes whole strokes, and **Lasso** takes the strokes inside a loop. **Undo** brings back what a gesture erased, as one step, and also what **Clear page** took.

**Pen buttons** (Gestures → Pen buttons, shared with notebooks): a click of the pen's primary or secondary button switches between the pen and the eraser (primary, by default), goes back to the previous tool, undoes, redoes or opens the pen settings; holding a button as the pen touches the page erases with that stroke; a Bluetooth pen that sends its buttons as keys (Android 14 stylus keys, or Page Down and Page Up from a device that is not a full keyboard, like the Redmi Smart Pen) runs the **Bluetooth pen** actions in any pen state: next or previous page by default, or any click action, when the button is let go after a short press; holding it while writing erases with those strokes (or whatever the hold setting says); the Lenovo Tab Pen Plus sends a single click, double click and long press as keys 600, 601 and 603: single click is the primary button, double click the secondary, and long press has its own **Long press (Bluetooth pen)** setting (nothing by default); the Xiaomi Focus Pen Pro's squeeze (key Button 7) counts as the primary button (not yet checked on our own hardware; its slides and double tap are not supported); Page Up/Down from a real keyboard still turn pages. Each button has its own hold tool (**Primary button (hold)**, **Secondary button (hold)**, the second following the first until chosen): erase, lasso (notebooks) or **Pan**, which moves the page, or the continuous list, with the pen and never writes. **Work while hovering** (off by default) lets a held button set to erase or pan work with the pen just above the screen, once the press is past the 400 ms click time, so a click still runs its click action. Pens from the xnotes list ([stylus pens](https://github.com/shardulvs/xnotes-android#stylus-pens)): the OnePlus Stylo's button is key F21 (held, and a click when short); the HONOR Magic-Pencil 4s sends a click as key 333 (the primary button); the Huawei M-Pencil's barrel double-tap arrives as two presses of key 718 within 600 ms and runs **Double-tap (Huawei pen)** (switch pen and eraser by default); the Positivo Vision Pen's upper button is the secondary button; pens that put their buttons on the mouse's secondary and tertiary lines count as primary and secondary. None of these was checked on our own hardware. Passive pens only report their buttons while near the screen; About → long press on the version opens a test screen that shows what a pen sends.

The reader only draws while a pen is picked. In reading mode (no pen chosen) the stylus selects and pans like a finger and never leaves ink; the former **Stylus for writing** option, which let the stylus write without picking a pen, was removed. While a pen is active, a short stylus touch is a dot, never a page tap that opens the menu or turns the page.

## Selecting text

- **Long press** a word (finger or stylus) to select it, then drag the handles to extend. The handles are a stem with a large dot and a 40 dp grab area. With the stylus, hold still slightly longer than with a finger, so pauses while writing do not select.
- Touching a handle with the stylus only moves the handle; it never draws.
- A tap on a saved mark opens the same toolbar for it. A long press inside a mark selects the word, except on covered text, where it opens the toolbar of the cover.

Holding a word selects it on the first try, whether or not the reader's bars show: their window covers the page, so it passes a held touch on to the page (`HeldTouch.kt`; taps and drags stay with the bars). EPUBs use the same toolbar as PDFs, straight away and while a handle is moved; Android's own selection menu is kept empty. `ReaderHoldTest` covers both formats.

The selection toolbar has two rows, on tablets and phones alike. Drag the grip to move it; it starts 40 dp clear of the selection handles.

**Marks:** highlight, underline (solid, wavy or dashed), light text on color, and cover, then remove and close.

- One tap marks the passage and the toolbar stays: a tap on another style changes that mark at once, and a second tap on the style in use opens its colors. Each style remembers its own color. Selecting never marks anything by itself.
- In a PDF the handles stay too, so the mark can be made longer or shorter.
- **Cover** hides the words, for studying: a tap shows them, the next tap hides them again. Holding it opens the toolbar.

**Actions:** copy, note, translate, web, listen, search in the book, dictionary, quote card and link.

**Notes:** a passage with a note has a small bubble at its end. Tap the bubble or the mark to read the note over the bar, and the note to edit it.

- **Listen** reads only the passage, with an offline voice as always. When it ends, **Continue** goes on with the book from there.
- **Link** ties the passage to a page of the book, a website, another book or a note. An unmarked passage gets a line under it. The link then stands on top of the mark's toolbar: a tap opens it, books and notes beside the page and websites in the mini browser.
- **Quote card** draws the passage as a picture in five designs, with the book's cover, title and author on or off, to save or share. The passage can be shared as text there too.

### Dictionaries and vocabulary

**Dictionary** opens beside the word: what it means, **Pronounce**, **Save word** and **Open full screen**. With several dictionaries, the name over the article picks the one you like best. The full screen has a field to look any word up and three tabs: **Definition**, **Translation** and **Vocabulary**; **More → Vocabulary** opens it too.

A saved word is underlined twice, and a tap on it opens the dictionary again. **Vocabulary** lists the words of every book, newest first or A–Z, and shares them as text with a tab between word and meaning, which Anki and spreadsheets read. **Wiktionary** opens that site in the web panel, in your language, and only after that tap.

A saved word is an underline with `underlineStyle` `double`, its `meaning` (one line, at most 300 characters) and `translated` when Google's translator said it, so it is in backups and older versions show a plain underline. It goes with its book: a word of a deleted book leaves the list.


**Dictionary** looks a word up without a connection, in dictionaries you add. Folio brings none, so until you add one, and for a word that is in none of yours, it shows the translation of the word at once (`WordTranslation`, the same translator as below). To add one, choose **Add dictionary** and a StarDict dictionary, as a ZIP or as its `.ifo`, `.idx` and `.dict` (or `.dict.dz`) files together. Free ones exist for many languages. Archives in other formats (`.tar.bz2`, `.7z`) must be unpacked first. English word endings are tried too (*studies* finds *study*). The speaker says the word, and **Another app** hands it to a dictionary app on the device. Dictionaries are not part of backups.

### How marks are kept

A mark keeps its look in optional fields of its anchor, written only when set: `underlineStyle` (`wavy`, `dashed`), `markStyle` (`inverse`, `cover`) and `link` (`page:4`, `book:…`, `note:…` or a web address; anything else is ignored, `PassageLink`). Versions that do not know `markStyle` show a highlight. An exported PDF has no such marks, so both are written as a pale highlight that leaves the words readable. Code: `ReaderMarkStyles.kt` (styles, and their drawing in EPUBs), `ReaderPassage.kt`, `ReaderCard.kt`, `StarDictionaries.kt`.

## Translating a passage and searching the web

Select a word or a passage in a PDF or an EPUB, then tap **Translate with Google** on the selection toolbar. The window shows the passage and its translation; the language names at the top change either side, and the choice is kept (the language of a book for that book, the language you read in for all). The language of the passage is detected, and says so; **Detect automatically** goes back to that after a choice. The first time it is translated to your language, or to English when it is already in yours. From there the translation can be copied or added as a note to the passage, or the passage opened in the online translator.

- It runs on the device with ML Kit. The text is not sent anywhere. Each language other than English needs a model of about 30 MB, downloaded once, only after **Download** is tapped.
- The language of a long passage is recognized. A word or two is too little to tell, so the book's language is used: the one you corrected, else the one an EPUB declares, else the language of the PDF page.
- The first language offered is the app's, then the device's, whichever the passage is not in.
- **Translate online** opens the Google Translate website in the web panel with the passage and both languages in it (`translateUrl`, shared; a long passage is cut so the address stays under 2000 characters). It needs no download, but there the words leave the device, so it only opens after that tap.
- Lines of a PDF are joined to sentences first, with words cut at the end of a line made whole (`translationText`, shared, at most 3000 characters).
- It is a machine translation: single words can come out in the wrong sense. Google's terms ask for its badge beside every translation, the words "Translate with Google" on the button and the notice behind the info button; keep all three. The translation is powered by [Google Translate](https://cloud.google.com/translate).

**Search the web** opens the same mini browser notebooks have ([The web beside a note](/features/web-and-spelling/)) beside the page, above it on an upright screen, or as a small window, with the same security rules. Words chosen on a web page can be added as a reading note. A book gives a website no picture of its page and takes no pictures from it.

## Bars and icons

The reader's top and bottom bars are compact (`ReaderAction`, 50 dp) and use Lucide icons for controls without a custom Folio glyph.
