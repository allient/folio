# Reader top bar

What NeoReader's top bar has and Folio's reader lacked, in Folio's own style. Branch `feat/ui-redesign`, one commit when the user asks. Tests: `:shared:testAndroidHostTest`, `ReaderNavigationTest` (device).

## Specs
- S1. Search: the word marked in the list, the page translated; an opened result keeps a small bar (list, previous, next, close) and is marked in the book. PDF and EPUB.
- S2. Tap zones: choose what a tap does in each part of the page, with a custom one.
- S3. Open another book without leaving the reader.
- S4. The cover alone in two-page view (PDF).
- S5. No server, API key or paid service.

## Tasks
- [x] T1 (S1) `BookSearch`, list, bar and mark. Inline.
- [x] T2 (S2) `TapZones`, row in Gestures, custom dialog. Inline.
- [x] T3 (S3) `BooksPanel`. Inline.
- [x] T4 (S4) `Spreads`, switch in Display. Inline.
- [x] T5 strings in eight languages, docs, device tests, look on tablet and phone width. Inline.

## Log
- L1. User: "no yet usa arget y revisa ahora la opciones de la barra superio que tinee y que vs folio y cual vale la pena portar.."; to the proposal of these four now and the lasso for PDF ink later: "si hazlo".
- Found by the tests: in two-page view each page measured a tap by itself, so a tap in the middle of the screen turned back a page instead of showing the bars (there before this work). It is measured on the pair now.
- The Doc button is named Books. The details of the book are at the head of that list.
- Seen in the pictures at phone width: the search bar covered a word found at the foot of the page, so it goes to the top then (PDF; in an EPUB the place on the screen is not known).
- Pending: the lasso for PDF ink (separate); a real tablet, the R8 build and the full device suite before a release.
