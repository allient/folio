---
title: "Tools for fields of study and work"
description: "How Folio adapts to what people do: the field question, stamps, symbol sets, flashcards, code blocks, the timer, drawing scale, dimension and label lines, and shapes that snap and stay connected."
---

Folio asks once what it is used for and puts that field's tools first. Nothing is hidden from anyone. Everything here is built from existing page parts (shape strokes, text, notes, covers), so older versions open these notes. The plan behind it is in `plan.md` at the repository root.

## The field question

`Professions` (shared) lists the fields: student, medicine and nursing, UI/UX and product design, software engineering, architecture, engineering, maths and science, teaching, business and law, music, plus "Something else" (`general`). Each names:
- a template shelf, which comes right after Recommended;
- templates, which lead Recommended;
- stamp groups and symbol sets, which open first.

The choice is `profession` in `home-preferences`. `""` means not asked yet, and then the library opens `ProfessionDialog`, a modal asked once (never together with the usage-statistics prompt: `professionPromptReady`); Skip, closing the dialog and "Something else" store `general`. Each pick logs the `profession_selected` event (`field` = the id, `source` = `first_run` or `preferences`) through `AppAnalytics`, so it follows the same consent as every other statistic. Preferences → General → **Your field** changes it, and Reset keeps it. Test tags: `profession-dialog`, `profession-<id>`, `profession-skip`, `pref-profession`.

## Stickers by field

The sticker picker lists five general emoji categories, then one emoji category per field (design, software, architecture, engineering, science, teaching, business and law, music; about 30 each, only the emoji the device's font can draw) and the medical set (emoji and body outlines). The person's own field comes right after the general categories; the medical set follows it, then the other fields, so nothing is hidden. With no field chosen, or "medical", the original order stays and the new categories come after it. Emoji stickers use the emoji itself as their accessible name, so there is nothing to translate (`stickerCategories` in `BlockUi.kt`).

## Search in stickers and stamps

Both dialogs start with a search field. A query hides the category chips and shows matches from every category, without duplicates. Each word of the query must start a word of the name (accent- and case-insensitive; Chinese matches any part). Sticker emoji are found by their Unicode CLDR keywords in the app language plus English (`assets/emoji-keywords/<lang>.tsv`, made by `scripts/emoji-keywords.py`, licence in `NOTICE.txt`); body outlines by their translated names. Stamps are found by their translated name, group name and English id words, and also by **tags**: `StampTags.kt` gives every stamp 3 to 10 English words for what it shows or is used for (a fracture has bone, break, broken, orthopedic, x-ray; a bed has bedroom, furniture, sleep), and some stamps link to an emoji (`StampTags.emoji`) whose CLDR keywords, in the app language and English, count too ("hueso" finds the fractures through the bone emoji). Every query word must start a word of one of these texts. Matches by name come first, tag and emoji matches after them, each in list order (`rankStampMatches`). A test fails when a stamp has no tags or a tag names a missing stamp. Limitation: the tags are English and shared by every language; other languages find a stamp through its translated name and, where a stamp links to an emoji, its keywords, so a stamp with no fitting emoji is not found by a synonym that is not in its translated name. Matching is shared code in `SearchMatch.kt` and `StampTags.kt`.

## The tools on the bar

A new install starts with a short bar: Template, Shapes, Lasso, Text, Insert, Zoom, Pages and Share, plus two or three tools for the field (`Professions.toolbar`). A bar someone already has is not changed, and picking a field later does not change it. As many of these tools as fit stand in the bar above the page; **Tools** shows every tool, grouped by what it is for, and **Tools → Customize Toolbar** puts any of them on the bar or moves the tools to the side.

## Template shelves

Shelves per field, all drawn without printed words in `PaperTemplates.kt` and named in eight languages:
- **Medical:** see `medical-study.md`.
- **Design:** `wireframe-phone`, `wireframe-tablet`, `wireframe-desktop`, `wireframe-watch`, `crazy-8s`, `journey-map`, `persona`, `user-flow`, `usability-test`, `design-critique`.
- **Code:** `system-design`, `database-tables`, `api-sheet`, `bug-report`, `standup`, `retrospective`.
- **Architecture:** `perspective-one`, `perspective-two`, `scale-grid` (mm units of `min(w,h)/210`), `title-block`, `elevation-sheet`, `site-analysis`.
- **Teaching:** `lesson-plan`, `seating-chart`, `grading-grid`.
- **Science:** `engineering-paper`, `log-graph`, `polar-graph`, `coordinate-plane`.
- **Music:** `chord-boxes`, `drum-staff`, plus `music` and `guitar-tab` moved from Art.
- **Work** (business and law) gained `case-notes`, `client-intake`, `action-items`.

Headings are small line icons, bold single letters or digits. The only glyphs besides digits are:
- the zone letters A–F on `title-block`;
- N on `site-analysis`;
- § on `case-notes`;
- a quote mark on `persona`.

New templates rule their sections at `min(w/24, h/36)` so wide pages still get lines.

## Stamps

`Stamps` (shared `Stamps.kt`) holds about 200 original line drawings in nine groups:

| Group | Contents |
|---|---|
| Medical | anatomy, lab fishbones, ECG, pedigree, fractures, equipment |
| Flowchart | the standard flowchart symbols |
| Software | UML and architecture icons |
| Interface | wireframe parts, icons and gestures |
| Architecture | plan symbols |
| Circuits | components and logic gates |
| Science | chemistry, lab glassware and physics |
| Teaching | reward stamps |
| Music | notation |

The data lives in `StudyStamps*.kt` and `WorkStamps*.kt`. A stamp is drawn in a 100 × 100 box with `StampBuilder` (`line`, `shape`, `curve`, `blob`, `rect`, `roundRect`, `circle`, `arc`, `arrow`, dashed variants).

`Stamps.outline` turns a stamp into one polyline whose points carry the `SolidPen` codes:
- 0: a pen lift
- 1: a visible edge
- 0.5: a dashed hidden edge

The editor (`addStamp`) inserts it as **one `shape-v1` stroke**, so it can be moved, resized, turned, recoloured, erased and lassoed like any shape.
- It goes in the middle of the view, a third of the visible width across.
- It takes the pen's colour, made light on dark paper.
- It is selected in Lasso mode when placed.
- **Fill** (Selection style or the Fill tool) paints every line of the stamp that ends where it began, under its lines (`SolidPen.fills`). Open lines, such as the vessels of the heart, stay unpainted, and a stamp with no closed line has **Fill** turned off (issue #34).

**The picker.** The panel is `StampPicker.kt`: the **Stamps** tool (added once with `toolbarStampsAdded`), also under Insert and Tools.
- It has group chips, ordered by field, and a Recent group.
- Saved state: `stampGroup` and `recentStamps` (8 at most) in `editor`.
- Names: `strings_stamps_study.xml` and `strings_stamps_work.xml` through `studyStampLabels` and `workStampLabels`.
- Test tags: `stamp-group-<group>`, `stamp-<id>`.

**Checking drawings.** `StampPreviewTest` (host test) writes contact sheets to `shared/build/stamp-previews/<group>.png`. `StampsTest` checks that ids are unique, every group has stamps, and every stamp stays in its box.

## Symbols by field

The Text box editor's **Symbols** row has sets (`SymbolSets`): arrows and marks, clinical, maths, code, design, architecture, electrical and music. They are ordered by field, and the last set used is `symbolSet` in `editor`. Single characters the device's fonts cannot draw are left out (`Paint.hasGlyph`); some phones lack the musical symbols. Test tags: `symbol-set-<id>`, `symbol-N`.

## Flashcards (spaced repetition)

Every study cover is a card. The question is the page with that part hidden, and the answer is the part itself. Two ways to make cards:
- write them by hand: **Study → Make cards → Write new cards** opens **My cards** on the paper **Study cards** (`CardPaper`, shared, template `study-cards`): four cards, each with room for a question and, under a dashed line, its answer. Folio covers every written answer on **Done** or on leaving the notebook, so nothing has to be drawn. The paper is also on the **Learn** shelf and works in any notebook. A cover taken off comes back while its answer is there; erase the answer to delete the card;
- **Study → Make cards** in a note: a tap covers the answer under it (a text, or the line of writing: `StudyCovers.around`), a drag covers any part, and a tap on a cover without a review takes it off;
- lasso some ink and choose **More → Make a flashcard** (`InkCanvasView.coverSelection`).

**The Study screen** has three tabs.
- **Today** starts with the cards: how many are due and **Review now**, or that the day is done and when the next cards come. Without any card it offers to make the first one. Under it, **Study with a timer** goes through a few things in order with a clock that shares the chosen time: the due cards, the book you opened last and have not finished, and the canvas you worked on last. A tap on one opens it alone. **Change** makes the list yours; **Use suggestions** goes back to Folio's.
- **Cards** shows which notes the cards come from. A tap opens the note, where cards are made and deleted. The switch leaves its cards out of the review, the daily reminder and the widget; the cards stay in the note. **Make cards** asks for a note and opens it ready to cover the answers.
- **Exams** gives a folder a date and shows how many of its cards you know. Its button reviews only the cards of that folder, or makes the first ones from its notes. Folders show as a tree, and **New folder** makes one there.

**How it works** explains all this in six short pages. It never opens by itself: a first visit offers the example instead, and the pages wait at the top of Study and in a notebook's Study panel.

**The example.** A new install has a notebook, **The universe**, made in the app's language (`StudyExample`, shared; `studyExample` in `StudySession.kt`). Its first page has six cards, the first of them on a drawing of the Solar System, its second one answers to cover oneself and its third an exercise that went wrong. Where it is not there yet, **Try the example** on Today and on every page of **How it works** makes it. It asks the six cards at once and then leads to the second page, ready to cover. The drawing is on a locked layer of its own, so solving the page again doesn't take it for an answer. Going through it again makes only its first page's cards new. It is an ordinary notebook and can be deleted; `example` in the `study` preferences knows which one it is.

After covering, a bar over the page says how many cards were made and **Review now** asks them (`CardsMadeBar`); it leaves with the next stroke, the page or its ×.

**Reviewing.** A card from card paper is asked alone, with a sheet under it (beside it when the screen is wide) to write the answer by hand; the pencil at the top turns the sheet on or off for every card. **Forgot** and **Good** stand out, **Hard** and **Easy** are quiet. The end says when the next cards come and offers the daily reminder while it is off. The library's **Study** screen asks the due cards of every notebook (`ReviewScreen.kt`): one card at a time, shown as its own page zoomed to the covered part, with "1 of 11" and one way out. In a notebook, the Study panel starts with the cards that are due there today. The pencil at the top opens a sheet beside the card to answer by hand before seeing the answer; that sheet is not kept (`CardAndPaper`).
- It asks each due card in page order, overdue cards first and new ones after.
- It turns to the card's page and marks the asked cover in the warm accent (`CoverAsked`).
- After **Show answer** (or a tap on the cover), the reader rates the card Forgot, Hard, Good or Easy. Each button says when Folio asks the card again.
- Forgot (`Grade.Again` in the code) asks the card once more at the end of the session.
- At the end it says how many cards were remembered at once.
- Ratings are saved without an undo step (`setCoverReview`).

**Scheduling.** `SpacedRepetition` (shared) follows FSRS-6 with its published default weights (Open Spaced Repetition; the formulas are written here anew, no library is used):
- a card has a stability, the days after which it is still remembered nine times in ten, and a difficulty from 1 to 10;
- it comes back when that chance is reached, so a new card answered Good waits 2 days, then 11, 46 and 163;
- Forgot makes the stability small again but keeps part of it, and asks the card once more today;
- a card rated before Folio used FSRS starts from the interval and ease it had. `ease` is still kept up for older versions.

**Before an exam** every card of the folder is asked once more in the last week, each on a day of its own so they don't come together (`beforeExam`). Setting a date, or moving a folder into one that has a date, brings later cards forward (`beforeNewExams`) without losing what is known of them. A note moved alone into such a folder keeps its days until its cards are rated, taking a date off does not move cards back, and the iPad does not use exam dates yet.

Days are counted from 1970-01-01 in local time (`studyToday`).

**Storage.** The schedule is stored on the cover as `review` (JSON, written only when set), for example `d=20123;i=3;e=2500;r=2;l=0;s=1100;f=2118` (`s` is the stability in hundredths of a day, `f` the difficulty in thousandths; versions that schedule by the ease skip both). Older versions drop the field when they save the page, and the card then starts again as new.

**Save a mistake.** For an exercise you got wrong. Study → **Save a mistake**, draw a circle around the exercise (without one the button says **Save the whole page**) and **Save**: it is copied to a page of its own in the notebook **Mistakes: folder**, with room for what went wrong and the solution under one cover. That cover is a card, so another day the review shows the exercise alone. The page opens beside the note to write on at once (`MistakePage`, shared). **More** on a lasso selection has it too.

**Hide my answers.** To solve a page of exercises again. Study → **Hide my answers**, circle each old answer, one after another (a tap in a circle takes it back), and **Hide**; without a circle the button says **Hide all I wrote**, which is the ink only. The answers, written or typed, go to a hidden layer named **Round 1** and the pen writes in Round 2; the bar calls them **Try 1** and **Try 2**, and a tap on one shows it (`StudyRounds`, shared). **Done** without having written anything puts the page back as it was. Nothing new is stored: tries are layers with those names. A page whose answers are cards does not offer it, because the cards hide them already.

The circles are kept by `CirclePicks`, apart from the lasso's selection, so no handles or buttons cover the page.

**Write from memory.** To see what you really know of a note. An empty sheet covers the note and says what to do until the pen starts: write all you remember, then tap **Compare**, which puts both side by side. The sheets of a note are kept in a notebook of their own.

**Side by side.** Tools → **Side by side** opens a second notebook or canvas beside the note, or above it in portrait (`BesideNote.kt`). Both share the bar's pens, and Undo works on the side the pen wrote on last. The bar over it turns and adds pages, copies its page's content to the note, changes the sides and closes it. A note remembers what was beside it.

**Review and Practice.** The Study panel offers one of them at a time. **Review now** asks the cards whose day has come, and the rating decides when each comes back (Easy: in days, Forgot: today). Once there are none the panel says when the next ones come, and **Practice** shows the page's cards again without changing their days. The review's bar can be dragged by any part of it and then stays there for the next cards (`DraggedBar`). Its four ratings are one group of joined buttons, Good filled, the same as in the review of all cards (`RateButtons`); leaving is its ×.

Test tags: `review-bar`, `review-show`, `review-again|hard|good|easy`, `review-done`.

## Code blocks

A code block is a sticky note with `code = true` (JSON `code`, written only when set). Older versions show it as a plain note with the same text.

Two ways to make one:
- **Insert → Code block** (`addCodeBlock`);
- **Convert to text → As a code block**, which replaces the lassoed writing in place.

**Drawing.** `NotebookRenderer.drawCode` draws:
- a light panel (`CodeFill`);
- line numbers in a gutter;
- the code in monospace, never wrapped, so the numbers stay true;
- colours from `CodeHighlight` (shared): keywords, strings, comments and numbers for the common languages.

**Editing.** The note panel uses a monospace field with no autocorrect. It adds **Copy code** and **Show as a note**.

## Timer

**Timer** is under Tools, not on the bar by default. It offers Crazy 8s (eight one-minute rounds), Focus (25 minutes), and 5, 10 or 15 minutes (`FocusTimer`, shared).
- The chip at the top right shows the round and the time left, with Pause, Resume and Stop.
- A new round gives two beeps and the end three, on the alarm stream (`ToneGenerator`, no permission; heard in silent mode), a buzz where the device has a vibration motor (many tablets do not), and the chip flashes in the accent colour for about a second.
- State is three saved longs (plan, start, pause, from `elapsedRealtime`), so rotation keeps it.

## Drawing scale, dimension and label lines

**Drawing scale** (Tools → Drawing scale) is 1:1 to 1:1000 per notebook (`drawing-scale-<notebook id>` in `editor`, not in backups). The page's short side counts as 210 mm (A4, as the scale-grid template draws it), so lengths agree on every screen (`DrawingScale`, shared).

**Dimension lines.** Shapes → **Measure → Dimension line** draws the line with 45° ticks and end marks. Its length is added as text, centred above it: millimetres below a metre ("450 mm"), metres from a metre on ("3.45 m"), with the locale's decimal sign.

**Label lines.** A **numbered label line** puts a small ring on the spot it names and writes the next number at its far end. The number is one more than the highest number standing alone in a text on the page, which is how anatomy and plan drawings are labelled.

## Joined shapes

One selected shape (a tap with the lasso or the Shapes tool selects it, in notebooks and on the infinite canvas) shows an arrow button on each side:
- **Tap** opens **What comes next**: the same shape, Step, Decision, End, Document, or **More shapes** with every shape an arrow can hold, by category as in the Shapes panel. **Search shapes** finds them by name, in the app's language or in English. It is added on that side, the size and look of the first, already joined and selected, so a chain is one tap per step. It takes the first free place; a page with no room says so.
- **Drag** draws an arrow. The shape it would hold is outlined with its four connection points, and the nearest one is taken. On bare paper the end stays free.

A line of the Shapes tool (Line, Arrow, elbow and S-curve ones) that starts or ends within 28 dp of a connection point is joined the same way.

A selected arrow shows its two ends, to drag to another shape or side, and a bar: **Arrow** (path: straight, sharp or rounded corners, curved; nine tips for each end; line style, width, opacity, colour; use as the default), **Text**, Copy, Delete, More. An arrow with corners also has a small dot on each of its runs: drag it to move that run. Moving the first or last run adds a corner, a run close to the line of its neighbours snaps to it, and what was moved keeps its place while the shapes move, still leaving each shape by its side. **Arrow → Route automatically** lets it find its own way again. **Text** writes on the arrow, and the line opens a gap for the words; on a shape it writes in its middle, wrapped to it. Both follow the shape or arrow, and deleting an arrow takes its words.

With **Hold to perfect shapes** on (Gestures), an arrow drawn by hand and held at its end becomes one of these: straight, with corners, or curved as it was drawn, with a head or a flat bar at either end. The head may be a second stroke, begun within 5 seconds of the line. A curved one keeps the points it passes through, which can be dragged.

Arrows follow shapes that are moved, resized, stretched, turned or mirrored, going around both.

How it is stored: an arrow is one `shape-v1` stroke whose `variant` is `connector:<path>:<start>:<end>:<round|sharp>:<points>`; its first two points are the ends and are not drawn. When its runs were moved by hand, its corners are kept as points after those two, not drawn either, and their number goes before the last part of the variant. No format change: older versions draw it and move it as a plain shape. The link is never stored; it is found from the drawing (an end within 14 dp of a shape's edge or connection point). Geometry is `ShapeConnections` (shared), following is `ShapeLinks` (shared), on iPad the panels are in `ConnectShapes.swift` and the edits in `IosConnect.kt`; on Android touch and drawing `ConnectTool`, panels `ConnectShapesUi`.

Not done: moving runs of a straight or curved arrow, routes around other shapes than the two joined, double or block lines, sticky notes and pictures as ends.

## Lines that stay attached, and snapping

While lassoed shapes are dragged:
- **Attached lines:** a straight line from the Shapes tool, or an arrow made before version 1.1.1, whose end touches one of them (within 14 dp of its box) moves that end along and is redrawn, head included (`StickyConnectors`). The link is found from the drawing each time, never stored.
- **Snapping:** the dragged shapes snap their edges and centres to other shapes within 8 dp, and dashed guide lines show the alignment (`ShapeSnap`).

## Tests

- Shared: `ShapeConnectionsTest`, `ProfessionsTest`, `StampsTest`, `SpacedRepetitionTest`, `CodeHighlightTest`, `FocusTimerTest`, `DrawingScaleTest`.
- Device: `ConnectShapesTest` (joined shapes, on a page and the infinite canvas), `ProfessionToolsDeviceTest` (dimension and label lines, attached arrows, snapping, flashcard from a selection, stamps as strokes, code block drawing and storage, the review field), plus `StudyCoversDeviceTest` and `PageJsonTest`.
