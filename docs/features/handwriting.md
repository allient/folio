---
title: "Handwriting to text"
description: "Convert handwriting to text in Folio: languages, automatic detection, handwritten fonts and line breaks."
---

Lasso handwriting and tap **Convert to text**, the first button of the selection bar. Everything runs on the device.

## Language

- The panel starts with the last language chosen. After reading, ML Kit language identification checks the text; when it is clearly in another language (confidence 0.7, at least 3 words and 10 letters) Folio reads it again with that language's model and shows **(detected)**. A manual choice turns detection off for that panel.
- The last four languages used appear as chips at the top of the panel, so switching is one tap; the search button beside them opens the full list, which has a search box (native name, name in the app language or tag) and a **Recent** section.
- The first use of a language downloads its handwriting model from Google.
- ML Kit also lists `-x-gesture` models under the same names. They read marks such as `caret:above`, not words, so Folio never offers them.

## Lines and size

`HandwritingLayout` groups strokes into written lines and reads them one at a time, keeping the breaks. The text size follows the height of a line. Page text only breaks where it has a newline, so conversion and the **Text box** editor write breaks into long lines to keep them inside the page.

## Search your handwriting

Turn on **Preferences → Search handwriting**. The library search then finds notebooks by what you wrote in them, and **Tools → Search** inside a notebook lists the pages, with the words around the match. Pages are read on the device, in the last handwriting language chosen; the first time, its model is downloaded. A page is read again only when its writing changes.

## Fonts

**Font** (the same row in Convert to text and in the Text box editor, with a name search) offers Sans, Serif, Mono and eighteen handwritten faces: Excalifont, Caveat, Patrick Hand, Kalam, Architects Daughter, Indie Flower, Shadows Into Light, Gochi Hand, Handlee, Dancing Script, Great Vibes, Sacramento, Courgette, Pacifico, Delius, Neucha, Nothing You Could Do and Covered By Your Grace. All are under the SIL Open Font License; the licence texts are in `androidApp/src/main/assets/fonts/hand`. Excalifont is Excalidraw's web font unpacked to TTF.

A chosen handwritten font is copied to `files/media/hand-fonts` and stored in the text block's `fontFiles`, like the fonts of imported documents, so the notebook format is unchanged and backups carry it. Kalam also covers Devanagari; other missing scripts use Android's fallback fonts.

## Add more fonts

Open **Font** in Convert to text, Beautify or the text box editor and tap **Add font**.

- **Free fonts, one tap:** the gallery shows 100 handwritten fonts from Google Fonts, in a tab per style. Tap one to add it. To add another Google font, type its name in the search and tap **Add … from Google Fonts**. This needs a connection and Google Play services; Google receives only the font's name.
- **A font file:** tap **Use a font file** for the steps: open Google Fonts (or another font site), tap **Get font** and **Download all**, then come back and tap **Choose the file**. The downloaded ZIP works as it is, up to 100 MB: Folio adds the regular style of each font in it. A TrueType (`.ttf`) or OpenType (`.otf`) file also works, up to 20 MB. Use only fonts you have the right to use.

The font stays on your device. Removing it from the list does not change notes already written with it. Backups include the fonts your notes use; keep your original files, because fonts you have not used are not backed up.

## Keep letters as ink

In Convert to text, turn on **Keep letters as ink** before **Replace**: the words take the chosen font, but each letter is ink you can select, move and erase on its own. The words can't be edited as text afterwards.

## Beautify while writing

Tap **Beautify** on the left toolbar of a notebook, and tap it again to pick a style or turn it off. **Undo** brings your ink back.

Rest the pen and after about half a second the line becomes text. The font picker has a search and **Add font** for more. The first time, a window offers to download the language your writing is read in (about 20 MB, once), and Beautify turns on when it is ready. Letters up to about 17 mm tall on the screen are read, at any zoom and on phones and tablets alike; anything taller is taken for a drawing and stays ink (zoomed in, the limit is higher).

The text starts where you wrote and is never longer than your writing, so what you write next to it is never covered; it stays where it was written. The Beautify menu also has **Text size**: choose Auto, or one size (14 to 44) for everything you write, which also lines the text up on the left edge of the line above. In Auto, what you write one piece after another keeps the same size. **Language** picks the language your writing is read in (Hindi, for example) and downloads it; Hindi text is drawn in Kalam, the one handwritten font that has Devanagari. If you mix two languages, Hindi and English for example, set **Second language**: each line is read in both and the one that fits is kept. The two readings have no score to compare, so the script decides: when the Hindi model reads a line in Latin letters it was English, and when it reads Devanagari it is trusted, since an English model turns any Devanagari into Latin letters. Two languages written in the same script (Spanish and English) gain nothing; the first one is used. A line that mixes both, "hello नमस्ते" for example, is also read word by word, so each word keeps its own script. A vowel sign or dot added to a word that has already become text (a late े, for example) is read again together with that word, and the new text takes its place; **Undo** brings back the old text and the sign. Turn on **Keep letters as ink** in the Beautify menu to get each letter as a shape of ink in the chosen font instead of a text box: you can erase, select and move the letters like ink. You can hide the button in **Customize Toolbar**.

## Straighten

Lasso → **Straighten** levels lines that slant up or down. Each line is turned around where it starts, and words standing above or below it come to it. The ink stays the person's own: nothing is redrawn or replaced, and one Undo brings it back. Shapes and highlighter marks in the selection stay where they are. Lines steeper than 35° are left alone, being put at an angle on purpose.
