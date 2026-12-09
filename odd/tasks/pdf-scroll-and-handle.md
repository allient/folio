# PDF scroll and side handle (issue 13, comment of 2026-12-08)
Branch `development`. Tests: `ReaderReadScrollTest` plus the existing scroll suites.

## Reported
"there's a scrolling bug in PDFs, in read mode it freezes but switching to pen scrolling works again. also the side handle is a bit difficult to grip even sometimes it doesn't shows up. In notebook the handle only appears while scrolling and timeout to disappear is less."

## Done
- Handle: visible 4 s instead of 1.5 s, 64 × 72 dp target (pill 26 × 56 dp), and a finger at the right edge shows it again.
- The read-mode freeze could not be reproduced on the emulator: one finger repeatedly, after a pinch, after dragging the handle, zoomed, after selecting text, and a scroll that starts on text all move the book (`ReaderReadScrollTest`). Not fixed; needs the reporter's steps or a device.
