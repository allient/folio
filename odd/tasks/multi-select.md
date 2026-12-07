# Multi-object selection
Branch `feature/multi-select`. Delivery: ask-on-risk. Tests: `androidTest` on the emulator (`InkCanvasViewTest`, `ObjectClipboardTest`, new group tests).

## Specs
- S1 "prefiero seleccion multiple real como occurre en app profesionales como cnav x ejemplo": a lasso around several text blocks, images, notes and ink selects all of them together.
- S2 The group is moved as one and deleted as one, in one undo step.
- S3 The group can be copied, cut and pasted; pasted copies are selected together.
- S4 The group can be scaled from its corners and rotated, like a stroke selection is today.
- S5 Selecting only ink, or one object, behaves exactly as before.
- S6 Locked and hidden layers are never selected or changed.

## Tasks
- T1 S1 S2 S5 S6, inline: group state, lasso picks mixed items, frame, move, delete. Done: RED 7/9 against stubs, then GroupSelectionTest 9/9 and 73/73 with InkCanvasViewTest, ObjectClipboardTest, LiveBeautifyTest, PagesToolTest; lint 0 errors.
- T2 S3, inline: group copy, cut, paste. Done: `ObjectClipboard` holds ink and notes too; the bar has Copy, Cut, Delete. Tests were written after the code, so no RED was observed for T2; 67/67 with InkCanvasViewTest and ObjectClipboardTest, lint 0 errors.
- T3 S4, inline: group scale and rotate. Done together with T1 (one `GroupMotion` for move, scale and turn).

## Log
- L1 (2026-12-07): "esperaba que al seleecionar se selecinara todo lo marcado" and "prefiero seleccion multiple real como occurre en app profesionales como cnav x ejemplo". Before: the lasso picks ink first, else ONE object (`finishLasso`, `selectObjectIn`).
- Design from the map: keep the three single-kind selections untouched and add a parallel group state (`selectedTextIds`, `selectedImageIds`, `selectedBlockIds` beside `selectedStrokeIds`); one `onGroupChanged` callback that ends in one `applyPage`.
