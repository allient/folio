# Reader: a page read screen by screen

How NeoReader fits the words on the screen, in Folio. Branch `feat/ui-redesign`, one commit when the user asks. Tests: `:shared:testAndroidHostTest` (`ScreenStepsTest`), `ReaderNavigationTest` (device).

## Specs
- S1. The words fill the width and start at the top of the screen ("como se ajusta el texto en l pantall y aparece al top").
- S2. An enlarged page is read screen by screen, with a dashed line where the reading goes on.
- S3. The same for EPUBs as far as it applies: words at the top, a margin to choose.

## Tasks
- [x] T1 (S2) `ScreenSteps`, `PageScreens`, `step`, `reveal`, scrolling view. Inline.
- [x] T2 (S1) `readerPageTop`, room for the line at the foot. Inline.
- [x] T3 (S3) Readium's space, `epubMargins`. Inline.
- [x] T4 device tests on tablet, phone width and landscape, docs. Inline.

## Log
- L1. User: "haya lgo que me encargat de neoreader es como se ajusta el texto en l pantall y aparece al top [picture] revisalo . prueba todas estas configs con argetn [picture] y como se even el mi boox y si neceistas abre otros pdf y epubs y queiro que tmega ese fucnioanmiento cool tan¡mbien folio"
- Before this, a tap in Fit Width or zoomed in went to the next page and skipped what had not been seen.
- Seen on the device: NeoReader hides the line cut at the foot and marks where the last screen ended; two pages turn the device to landscape (not copied).
- Found by a test: a word found on another page was sometimes left out of sight, because the page's own opening place was applied after it. The opening place is replaced now.
- WebView selects nothing when a finger is held between two lines of an EPUB (as before); `ReaderHoldTest` holds on a line.
- L2. User: "continue as usna segund aprueba que neo reader este dfucnioanndo bein y als features se hayan migrado bien". The same steps in NeoReader and in Folio at the size of that device, with a justified book, a paper in two columns and a scan. Found and fixed: the cut could go through a line of the other column, and through the lines of a scan.
- L3. User: "did yo make sure this works as expected" (the Format panel: Page Display, Zoom, Crop). Every button pressed in Folio and measured with a red box on the page. Fixed: Marquee Zoom in the Scrolling View did not centre the area (`ListSpot`), Back did not leave it, the Display card came back with the bars after a marquee, and the join of two pages took no taps. After Marquee Zoom from LTR or RTL that page is shown alone.
- Pending: a real tablet, the R8 build and the full device suite before a release.

- L4 (2026-12-30), user: "mejroa este icono de lectura el ojo no me convence"; "parece quw el pdf perdio prerender cuando paso a paginas adelnate aparece pantalla balnca"; "no entiendo el proposito de sta navehgacion mejroa esta composicion"; "los brushes no se evn tan abiertos ni desordenado". Read has an open book; pages are arranged before they are asked for (blank frames per turn: 1 to 2 before, 0 after, light and dark); one foot bar with the chapter over the slider and labelled ways back; a plain grey cup.
