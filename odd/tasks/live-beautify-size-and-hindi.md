# Live Beautify: fixed size and Hindi (issue 16, comments of 2026-12-08 and 2026-12-09)
Branch `development`. Tests: `HandwritingSizeTest`, `LiveBeautifyTest`.

## Reported
"It would be nice if I can also fix the location and size of font before writing and I keep writting and all those gets at a proper place in a fix size. currently the live beautify changes font size every time and lift up the pen." / "issue with hindi font detection with lasso to beautify font it was fine but live beautify fonts messes up." / "can you add scribble/scratch text to erase it option."

## Done
- Text size in the Beautify menu: Auto or one fixed size; fixed also aligns lines on the left edge of the one above. Auto keeps the last size for pieces within a quarter of it.
- Language row in the menu (the Convert to text list), with the model downloaded on pick; before, live reading used the saved language and never detected another.
- Devanagari text switches a bundled handwritten font to Kalam.
- Scribble to erase already exists since 1.0.28 (Gestures, off by default): only a reply is needed.

## Not done
- A place picked before writing (writing in one spot, text appearing in another) is a new interaction; "fixed size and left alignment" covers the tidy-column need. Hindi was not tried on a real device or with real handwriting.
