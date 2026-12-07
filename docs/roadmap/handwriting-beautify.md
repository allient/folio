---
title: Handwriting beautification
description: What Beautify does today, what other apps do, and the open TODO for style-learning beautification.
---

# Handwriting beautification

## Today

ML Kit Digital Ink reads each line; it becomes a text block sized to the strokes (`HandwritingLayout.size`). The ink is replaced, so the eraser no longer works on it, and recognition can get words wrong.

A second style that kept the writer's ink and tidied it with geometry (smoothing, levelling, words on one baseline) was built and removed on 2026-12-07: the change was too small to notice and not an improvement.

## TODO: learn the writer's style (Apple Smart Script approach)

Not started. Apple describes an on-device model that learns the writer's hand and smooths and levels it.
Folio would need its own model, so these come first:

1. Check a licence-compatible model or dataset can run on device at an acceptable size and speed.
2. Know which strokes make which letter. [character-queries](https://github.com/jungomi/character-queries) (MIT, Python) segments online handwriting; running it on Android is unverified.
3. Generative candidates: [DeepWriting](https://arxiv.org/pdf/1801.08379), [Inkorrect](https://www.researchgate.net/publication/358919016_Inkorrect_Online_Handwriting_Spelling_Correction). No ready Android version was found.

## Research notes (December 2026)

From search results and project pages; no app or project was run.

- Apple Smart Script smooths and levels the writer's hand ([9to5Mac](https://9to5mac.com/2024/07/17/ipados-18-smart-script-math-notes-interview/)).
- Samsung Notes straightens, aligns and spaces handwriting ([Samsung](https://www.samsung.com/us/support/answer/ANS10000941/)).
- Goodnotes says it straightens, aligns, resizes and reflows ([Goodnotes](https://www.goodnotes.com/blog/goodnotes-vs-freenotes)).
- Freenotes beautifies in real time with fonts ([App Store](https://apps.apple.com/us/app/freenotes-ai-notes-taking/id6464237904)).
- No ready open-source library tidies a writer's own ink for this app. [sanenotes](https://github.com/swiftsaneai/sanenotes/issues/1154) has only a plan, with no licence.
- [ink-stroke-modeler](https://github.com/google/ink-stroke-modeler) only smooths input and is not needed: Folio's brushes use Jetpack Ink's `SlidingWindowModel` (20 ms, 180 Hz).
