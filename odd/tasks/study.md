# Study

The Study tab and the study tools of a notebook, easier to understand and closer to how people really study. Branch `feat/study` in the worktree `../folio-study`, based on `development`. Delivery: `ask-on-risk`; push, merge and pull requests only when the user asks. Tests: `:shared:testAndroidHostTest`, `StudyScreenTest`, `StudyCoversDeviceTest`, `StudyReminderTest` (device).

## Specs
- S1. "mejroar el mdulo de learning con emjro ui ux y facil de entender": the Study tab has one clear job per place. Assumption: three places, Today, Cards and Exams.
- S2. "podemso apacarnos de tutoriales, carrouseles.. que expliquen como usarlo.." (read as "apoyarnos de"): a short carousel, shown once and always at hand, in the tab and in a notebook.
- S3. Cards can be made starting from the Study tab, without knowing where the tool is.
- S4. Two notebooks (or a notebook and a canvas) side by side with one set of pens; undo works where the pen last wrote; a draft can be copied to the note.
- S5. A mistake kept as a card: the exercise, the person's attempt and the solution, solved again by hand before the solution shows.
- S6. A new round: the answers written on a page are kept and hidden, to solve it again on a clean page and compare.
- S7. Write from memory on a blank page, then see it beside the note.
- S8. FSRS dates instead of SM-2, written from the published formulas (py-fsrs, MIT), keeping the progress people have; reviews spread until the exam.
- S9. Later only, not now: "un hat en vivo que ayude per o por ahora conpropiedades agenticas de hacer cosas y harness pero mas adelante...". Needs consent, the person's own key and the privacy policy first.
- S10. No code copied or run from course_helper or Moxue (GPL-3), no new dependency, no server and no key.

## Tasks
- [x] T1 (S1, S2, S3) The Study tab in three places, the first card, the carousel, plainer words. Inline. Commit "The Study tab has three clear places…".
- [x] T2 (S4) Two notebooks side by side. Inline.
- [x] T3 (S5) Mistakes as cards. Inline.
- [x] T4 (S6, S7) A new round and writing from memory. Inline.
- [x] T5 (S8) FSRS and the exam. Inline.
- Later (S9): the assistant.

## Log
- L1. User, 2026-12-31: "pidele a @feat-calendar que contome con la feature de claendar cuentale que hiciste qy que debe continuar.... mienstra st vas a crear una nueva feat-study en el cual vamso a trabajar en mejorar las features de study... en base a todo loq ue hemso aprendido un pan ara mas adelant es incorporsr unc hat en vivo que ayude per o por ahora conpropiedades agenticas de hacer cosas y harness pero mas adelante..."
- L2. User, same day: "or ahora es mejroar el mdulo de learning con emjro ui ux y facil de entender..." So T1 comes before T2.
- L3. User, same day: "podemso apacarnos de tutoriales, carrouseles.. que expliquen como usarlo.."
- Research: practice testing and spacing have the best evidence, highlighting and rereading little (Dunlosky 2013). Koreans name what S5 to S7 do: 오답노트, 회독, 백지복습. Issue #57's author made Moxue from Folio 1.0.66; what they added is S4, S5 and a tutor.
- T1 checked: build and lint without errors, shared tests, StudyScreenTest (2), StudyCoversDeviceTest and StudyReminderTest (9); seen on the emulator as an upright and a lying tablet, at phone size, light and dark. Not run: the whole device suite (for the release), a real tablet. Next: T2.
- L4. User, same day: "continua no instales pen mi tablet por ahora usa emualdor  y peuba que fucnione bien solo 5 no hagas aun es un todo". T2 to T5 go on, on the emulator only; the assistant (S9) stays a TODO.
- T2 checked: BesideNoteTest (2) on the emulator, seen upright and lying, with a notebook and a canvas beside. Docs come with T5.
- L5. User, same day: "make sure imporve ux think you are a student and need to encounr easier to manage study module.. and intutive and valuable.." and "you cna use argent to use the feature". The Study panel now starts with what is due and groups the rest; an exam has its own review or its first cards; the carousel has a page about mistakes; "Practice again" became "Solve again", too close to "Practice".
- T3 to T5 were written together because the panel, the review and the strings are the same ones.
- An independent check of the dates found that setting an exam lost what was known of cards rated before FSRS, and that the cards of an exam all came back the evening before it; both fixed, with tests that go day by day until the exam. Known limits are in the feature doc.
- T3 to T5 checked: build and lint without errors, shared tests, and on the emulator StudyToolsTest (3), StudyScreenTest (3), BesideNoteTest (2), StudyCovers, StudyReminder, Anki, ProfessionTools, GroupSelection, ConnectShapes, QuickStrokes, web panel and page JSON tests. FocusToolbarTest fails on this emulator: the row it looks for is below its eleven saved pens. Seen upright, at phone size and in the dark theme. Not run: the whole suite, a real tablet, iOS.
- L6. User, same day, on their tablet: "no entiendo como funciona [Study tab] como usarlo, este color no lo entiendo [the folder's colour in the exam row]". The exam row now says "Exam: folder" with the folder as the library draws it ("mejroa con icon de foler mejro"), has no empty bar, and offers Make cards in Today too; the timer says that Folio opens the things one after another. StudyScreenTest (3), build and lint pass.
- L7. User, same day: "en mi tablet crea  y nuesvas instaacioens creo que lo mejro  cuando insalo pro priemra ves  la jnote tiene esto una guide [...] creo que para esta feature que no esta tan amibgable seria ideal tener un ejemplo predefinido amigabel y que muestra fielmente como se usa bien esta feature takves algo sobr eun questionario de  el universo  preguntas asi .... y respuesta sque meustre un caso de uso rela de como usar y activar [...] intente usarlo y aun no entiendo como funcona debe ser recontra intutitvo de usar". Done: the example notebook, in new installs and with a button, a line in the review that says what to do, and **Try it** after covering. Trying it as a new install showed that Study was not among the tools a notebook starts with; now it is, for every field. StudyScreenTest (4), StudyToolsTest, StudyCoversDeviceTest, shared tests, build and lint pass.
- L8. User, same day: "what means htis dates??" (the days on the rating buttons), "imrpve the ui of demo.." and "no s eev bien" (a card enlarged until its question was cut). Done: a line says that Folio asks again and the buttons say when; the first page is drawn around the Solar System; cards of a page keep one size (`cardZoom`) and the covers that are not asked stay close to the paper. Seen on a tablet and at phone size, light and dark, in English and German. StudyScreenTest (5), StudyToolsTest, shared tests, build and lint pass.
- L9. User, same day: "improve planest images" and "ya hcie esto y luego no se que hacer?" (three answers covered, then Done: nothing said what came next). Done: `SolarSystemArt`; after covering, `CardsMadeBar` says how many cards were made, with **Review now**. StudyScreenTest, StudyToolsTest, StudyCoversDeviceTest, shared tests, build and lint pass.
- L10. User, same day: "no hay forma de crear tarjetas desde aca" (Today, once there are cards). Done: **Make cards** always stands in the review card of Today. StudyScreenTest, shared tests, build and lint pass.
- L11. User, 2026-12-31: "do 7 loops test new feature (focus on easy to use, ui , ux ) mejora and repite think how think can be more ambale and seasy to use... use argent on thsi flow and searhc on itnernet best patcoces on apps ..", then "remeber the goal is handwritten first approach". Loops: 1 a tap covers the answer; 2 cards written by hand on `CardPaper`; 3 Forgot and Good stand out, the bar in a note never lies over the question, yellow means "asked" everywhere; 4 the end of a review says what comes next and offers the reminder, an empty timer is one line, no tour by itself; 5 a handwritten card is asked alone with room to answer; 6 the switches of Cards say Review; 7 phone size, dark and German, and the next page keeps the notebook's paper.
