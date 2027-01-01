# Ideas of issue #60: search marks, sticky notes, straight writing, formatted paste, videos
Branch `development`, local commits only (push, tablet, GitHub replies need the user's word). Delivery: single-pr, one commit per task.
Tests: `:androidApp:connected` classes one at a time on emulator-5554 (upright), shared `:shared:testAndroidHostTest`, `lintDebug`.

## Specs
- **S1** (issue point 2) "When I tap a search result, it takes me to the page but doesn't show where the match is. A simple highlight on the matched word or area would make it easy to spot straight away." Typed text, sticky notes and handwriting.
- **S2** (issue point 4) "it would be really helpful to be able to collapse and expand them. That would keep the page clean and let me open a note only when I need it." What is written on the note goes and comes back with it. Nothing may be lost in an older version.
- **S3** (the user) "alo I whave an Iida on postis 7 ways of add tehm optima 1 add andwritten oneas apaddpaed to sspace and second by typng". Read as: two ways to add a sticky note, by hand (the note fits the room and grows with the writing) and by typing. Assumption, told to the user.
- **S4** (issue point 5) "an option in lassoed handwriting to also align my writing to a baseline, so lines that slant up or down get straightened." The person's own ink, turned, never replaced.
- **S5** (issue point 3) "If I copy something bold, it comes in as normal text. If I paste Markdown, things like bold, italics, numbered lists and bullets don't turn into formatted text [...] It would be great if pasted text kept its original look, and if Markdown was converted properly."
- **S6** (issue point 6) "I could paste a YouTube link or insert a saved video from my device, and it would play right inside the note, with no need to jump to another app. GIF support would be great too."
- **S7** (issue point 1 and the user) "Pin sidebar tools to the top bar [...] Search, Beautify, Lasso and Layers constantly, and right now each one takes two taps". The user: "can we add an option to combine toolbar at top now we have localtion left or rigjth adn compress is good I am thinkin a new mode top combined like this" (picture: Notevine; small dark pills float over the page: places at the left, in the middle two rows, undo, pens, eraser, lasso, shapes, text and tools, then widths and colours of the tool in use, with an arrow to fold; more at the right; the page number in a corner). A third place for the tools, Top, beside Left and Right.
- **S8** (issue point 7 and the user) "build 7 too": a finger held on bare paper opens a small menu (Paste, Add to outline, Sticky note); held on writing or an object it selects it with its options; the pen is unchanged.
- All: pen first, little text, 8 languages, `FolioColors` tokens, stored fields written only when set, no server, no API key, no new permission.

## Tasks
- [x] T1 S1 search marks (inline)
- [x] T7 S7 tools at the top, combined (inline; next after T1)
- [x] T2 S2 fold sticky notes (inline)
- [x] T3 S3 two ways to add a note (inline)
- [x] T4 S4 straighten (inline)
- [x] T5 S5 formatted paste (inline)
- [x] T6 S6 videos and GIFs (inline)
- [x] T8 S8 hold with a finger (inline)

## Log
- L1 2027-01-01, the user: "DO 2 TO 6. alo I whave an Iida on postis 7 ways of add tehm optima 1 add andwritten oneas apaddpaed to sspace and second by typng"
- L2 Folding: what rests on the note moves to a hidden layer of its own (`InkBlock.folded` names it), so every tool already leaves it alone and an older version shows an ordinary hidden layer, losing nothing.
- L3 2027-01-01, the user: "relates to 1 I see use use notevine [Image #222] it has tools at top can we add an option to combine toolbar at top now we have localtion left or rigjth adn compress is good I am thinkin a new mode top combined  like this [Image #223]"
- L4 2027-01-01, commits: T1 a22136ff, T7 b711697f, T2-T4 82e53dee, T5 63476008, T6 the next one. Evidence: focused device tests on emulator-5554 (137 passed in one run), lint, shared host tests. YouTube: plays in real time muted on the emulator, and stands still there with sound; with sound not proven on a real device yet. Found by testing: strokes that touch must move as one letter when straightening; YouTube's own controls may not be covered.
- L5 2027-01-01, the user: "build 7 too". The test in the Scroll layout found that a finger that only scrolls could neither let a selection go nor use its bar; both work now.
