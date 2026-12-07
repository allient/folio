# Tidy handwriting
Branch `feature/live-beautify`. Delivery: ask-on-risk. Tests: `androidTest` on the emulator.

## Specs
- S1 `fix/memory-issues` is merged into this branch.
- S2 Beautify offers two styles: text in a font (existing) and the writer's own ink, tidied with geometry (level baseline, even word gaps, even slant and height across lines). Undoable, on device, no model.
- S3 The Apple-like approach (learned handwriting style) stays a TODO.
- S4 Everything is documented.

## Tasks
- T1 S1, inline: done, commit 2c1aebf.
- T2 S2, inline: done, commit af23309. RED 4/4 against a stub, then 36/36 across Tidy, LiveBeautify, Handwriting*, NotebookStorage and LocalBackup.
- T3 S3 S4, inline: done.

## Log
- L1 (2026-12-05): "merge into current branch fix memory issues into current vranch and implment 1 and 2 and como apple keept is a s a todo and docuemtn all"
- Assumption: 1 = font style (already there), 2 = tidy own handwriting, from the table in the previous answer.
- L2: one combined test run crashed during LocalBackupTest.retentionAloneBoundsTheNumberOfBackups; the class alone (9/9) and the rerun (36/36) passed. Cause unknown.
- Risk: none for tidy (undoable, off by default). The merge brings the memory branch's storage and backup changes (item 1), not independently verified here.
- L3 (2026-12-05): "el my handwriting tidie no siento haga nada no veo ninguna cambio? y wn el otro note un bug aveces se superpone". Added smoothing and per-word baseline; converted text no longer lands on earlier text.
- L5 (2026-12-07): "el nuevo texto no aparecio en la misma posicon que habia escrito antes se movio mas abajao". Text no longer moves down when it would cover earlier text: only a right shift on the same line remains. Not reproduced with synthetic geometry.
- L4 (2026-12-07): "quita la option de my handwriting tidied no fucniona bien no me gusta". The tidy style, its test and strings are removed; the overlap fix (`HandwritingLayout.clear`) stays.
- L6 (2026-12-07): "quiero que cuando escriban y se transporfe repsete las posicones", "la p ... al soltar se mueve al final" and "hay forma de que en beaty no s eocnvierta en text are sino se mantenga como trazo cada letra o una fconfiguracion para probarlo". Removed `HandwritingLayout.clear` (it moved new text to the end of the line), capped converted text width at the writing's, and added the **Keep letters as ink** option (`HandwritingLayout.glyphs`).
