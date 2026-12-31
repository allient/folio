# Assistant: a native chat that uses Folio's own tools
Branch `feat/assistant` (from `feat/study`). Delivery: ask-on-risk, work-unit commits. Tests: `./gradlew :shared:testAndroidHostTest`, `connectedDebugAndroidTest` by class on one emulator.

## Specs
- S1. "handwritten first approach": "fisrt option be write order to chat". The first way to ask is the pen; the keyboard is the second.
- S2. "native chat inbuilt with agentic toools support be able tto contorl fetures and toolls like create chartwoflows..": native Compose, no WebView; tools for pages, text, flowcharts, pens.
- S3. "custom llm models"; "agent on seeting configure an api key": provider, address, model and key in Preferences. The key is encrypted on the device and never logged, exported or backed up.
- S4. "chat can control tools erase thinkgs with chat istead ot key": erasing by asking, always with Undo.
- S5. "create study question and asnwer for a topi ... base on content context of notebooks of books. separate study pages...": cards on pages of their own (`CardPaper`), from a topic, a note or a book.
- S6. "manipulate noteboo reader, dtudy tools": the agent works in notebooks, the reader and Study.
- S7. "be efficit to no quemar token innecesariamente": only what is asked for is read, results are cut, old results are dropped, the stable part of the prompt is cached; the person sees the tokens used.
- S8. "searhce poqerful harnesess ion internet"; "search on internet best kmp libs to use".
- S9. "do 7 lopp of mejora de esta featuree".
- Assumptions: off until a key is set, with a plain notice of what leaves the device; nothing is sent without a message of the person; another note is never deleted by the agent; the privacy policy changes before any release.

## Tasks
- [x] T1 (S2, S3, S7, S8) Shared agent core: wire formats, streaming, loop, limits. Inline.
- [ ] T2 (S3) Settings, encrypted key, notice. Inline.
- [ ] T3 (S1, S2, S4, S5) Chat panel in the notebook and its tools. Inline.
- [ ] T4 (S5, S6) Library, Study and reader tools. Inline.
- [ ] T5 (S9) Seven loops with Argent. Inline.
- [ ] T6 Docs, privacy policy, languages.

## Log
- L1. User, 2026-12-31: "remeber the goal is handwritten first approach after finish the tasjk contineu with this.... taht implment a native chat inbuilt with agentic toools support be able tto contorl fetures and toolls like create chartwoflows.. with custom llm models as a secidnfeature do 7 lopp of mejora de esta featuree. i want agent on seeting configure an api key search on internet best kmp libs to use i wan chat can control tools erase thinkgs with chat istead ot key fisrt option be write order to chat and create study question and asnwer for a topi ... base on content context of notebooks of books. separate study pages... agent can have agentic capabilites using best practices searhce poqerful harnesess ion internet  taht can manipulate noteboo reader, dtudy tools. and have contxt and be efficit to no quemar token innecesariamente ...."
