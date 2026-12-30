# Reader navigation

Moving through a book as NeoReader does, in Folio's own style. Branch `feat/ui-redesign`, one commit when the user asks. Tests: `:shared:testAndroidHostTest`, `ReaderNavigationTest` (device).

## Specs
- S1. Back and forward: return to where the person was reading after a jump, and forward again. PDF and EPUB.
- S2. Preview: a grid of page thumbnails to find a page (PDF).
- S3. Read by parts: Article (down the columns), Comic (rows from the right) and Custom (divisions, order, movable lines); each part enlarged, a side tap goes to the next part and after the last to the next page (PDF).
- S4. Previous and next chapter. PDF and EPUB.
- S5. No server, API key or paid service.

## Tasks
- [x] T1 (S1, S4) `ReadingTrail`, chapter steps, row above the reader's foot bar. Inline.
- [x] T2 (S2) Pages tab in Contents. Inline.
- [x] T3 (S3) `PageParts`, page view, Display row and Custom dialog. Inline.
- [x] T4 strings in eight languages, docs, device tests, look on tablet and phone width. Inline.

## Log
- L1. User: "now use argent and check the menu option at botom do we suppport all of them?"; to the proposal of these four: "si y pruebalas que funcione en folio como en neo readr. puedes usar argent to revisar como funconan en neoreader primer".
- Seen in NeoReader: Undo/Redo beside the slider, chapter arrows at its ends; Preview 1/4/9/16 per screen; Article 2x2 down the columns, Comic 2x2 from the right, More with divisions and four orders. The right side always goes on, also in Comic. The frame is the page's content, margins trimmed.
- Done. `ReaderNavigationTest` 5/5 at tablet and phone width; `ReaderToolsTest` 13/13, `ReaderSelectionTest` and `ReaderHoldTest` 6/6, `ReaderTest` 13/13; shared host tests and lint pass. `ReaderPenKeyTest.holdingThePenButtonWhileWritingErases` failed before this work too.
- Found by looking at the pictures: the status line covered the last line of a part, so parts now stop above it and reach a little over the line to the next one. A part up to a quarter taller than the screen is shown whole.
- Unlike NeoReader: no separate frame for odd and even pages (a crop serves as the frame), and no saving, moving or deleting of pages from the grid.
- Pending: a real tablet, the R8 build and the full device suite before a release.
