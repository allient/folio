# Reader selection tools

Objective: what NeoReader offers on a selected passage, in Folio's own style and without its faults. Branch `feat/ui-redesign`, delivery `exception-ok` (one feature, committed when the user asks).
Tests: `:shared:testAndroidHostTest`, `ReaderSelectionToolsTest`, `ReaderToolsTest`, `ReaderHoldTest` on emulator-5554 held upright.

## Specs

- S1 "quiero implmentar la smismas opciones mejoradas y con estilo nuestro". The bar has two rows: marks (highlight, solid, wavy and dashed underline, white on colour, cover, remove) and actions (copy, note, translate, web, listen, search in book, dictionary, card, link).
- S2 A mark is made with one tap and the bar stays: another style changes that mark at once, a second tap on the style in use opens its colours. Every style keeps its own colour. Nothing is marked unless asked (NeoReader marks by itself when an action opens).
- S3 A tap on a saved mark opens the bar for it. A covered passage shows with a tap and hides with the next (assumption: that is what a cover is for).
- S4 Listen reads the selected passage and then asks nothing: **Continue** goes on with the book.
- S5 Link: a passage opens a page of the book, a website, another book or a note.
- S6 Card: the passage as a picture with the book's cover, title and author, in several designs, each part on or off, to save or share.
- S7 Dictionary: a word in the dictionaries the person added (StarDict files), on the device; other apps as before.
- S8 "solo implmenta lo que se pueda sin neceista=dad de api o servicios terceros d epago", "si hay algo que para implmentar neceistas server o api key ntes d eimplmentar consultamelo".
- Stored form: optional fields of the mark's anchor, written only when set, so older versions show a plain mark.
- Out of scope: Smart Scribe (AI), Bing, sync, the QR share of NeoReader (needs its server).

## Tasks

- [x] T1 S1 S2 S3: styles, two-row bar, colours per style, tap on a mark, export. Inline.
- [x] T2 S4: listen to the passage. Inline.
- [x] T3 S5: links. Inline.
- [x] T4 S6: card. Inline.
- [x] T5 S7: dictionaries and the word card. Inline.
- [x] T6: eight languages, device tests, tablet and phone width, docs. Inline.

## Log

- L1 2026-12-30, user: "quiero implmentar la smismas opciones mejoradas y con estilo nuestro pruebalas cada una y ve que hace y eso quiero en folio tabine"
- L2 2026-12-30, user: "busa la mejroa forma si hay algo que para implmentar neceistas server o api key ntes d eimplmentar consultamelo solo implmenta lo que se pueda sin neceista=dad de api o servicios terceros d epago"
- L3 Seen on a BOOX Note2 (NeoReader): a phrase shows two rows of icons; a single word shows a dictionary card (StarDict, pronunciation, word list) with a translation card beside it; the book icon opens Google Translate; three joined dots make a card (5 designs, cover/title/author/publisher/time on or off, save, scan, share); the chain links to a page, a file, a website or notes; headphones read only the passage and ask whether to go on; a second tap on a style shows 16 colours.
- L4 2026-12-30: T1-T6 done. Readium draws a mark by its words and calls back off the main thread (both cost a failed test). Checked: `StarDictionariesTest` 4, `ReaderToolsTest` new cases in PDF and EPUB, tablet and phone width, `ReaderTest`, `ReaderSelectionTest`, `ReaderHoldTest` 19, `PassageTextTest`. Not done: a real downloaded dictionary, a real tablet, the R8 build. Uncommitted: the user commits.
