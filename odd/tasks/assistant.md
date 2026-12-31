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
- [x] T2 (S3) Settings, encrypted key, notice. Inline.
- [x] T3 (S1, S2, S4, S5) Chat panel in the notebook and its tools. Inline.
- [x] T4 (S5, S6) Library, Study and reader tools. Inline.
- [x] T5 (S9) Seven loops with Argent. Inline.
- [x] T6 Docs, privacy policy, languages.

## Log
- L1. User, 2026-12-31: "remeber the goal is handwritten first approach after finish the tasjk contineu with this.... taht implment a native chat inbuilt with agentic toools support be able tto contorl fetures and toolls like create chartwoflows.. with custom llm models as a secidnfeature do 7 lopp of mejora de esta featuree. i want agent on seeting configure an api key search on internet best kmp libs to use i wan chat can control tools erase thinkgs with chat istead ot key fisrt option be write order to chat and create study question and asnwer for a topi ... base on content context of notebooks of books. separate study pages... agent can have agentic capabilites using best practices searhce poqerful harnesess ion internet  taht can manipulate noteboo reader, dtudy tools. and have contxt and be efficit to no quemar token innecesariamente ...."
- L2. Decided: an own core over HTTP in `shared`, not Koog (several services through two formats, exact control of the cache and of thinking blocks, no dependency).
- L3. The seven loops (tablet both ways, phone, dark, German, a scripted model): 1 pages added by it can be undone, plain paper after card paper, Review after the cards are open; 2 Study asks only for the topic; 3 the panel closes for a review; 4 it rises over the keyboard, the strip follows the theme; 5 an answer goes on the page without a request, scrolling up is respected, answers can be reported; 6 a lower strip on phones, only the field over a phone's keyboard; 7 the first time, and lassoed writing as the question.
- L4. Checks: shared host tests 572 pass, lint 0 errors, `AssistantScreenTest` 6/6 on the emulator. No request was ever sent to a real service.
- L5. Independent check (item 2): no leak of the key. Six defects found and fixed: tools of one answer worked on the page from before a turn; pages of two tools in one answer; the conversation went along to another service; a stopped tool ended inside the next question; cards made beside a book did not reach the open library; the panel could end a stroke. Regressions: `toolsOfOneAnswerWorkOnThePageThatIsOpenThen`, `aStoppedToolAndAnotherServiceLeaveAConversationThatGoesOn`.
