# Calendar tab (issue #52)

Objective: a simple handwriting calendar as a tab of the library. Branch `feat/calendar`, from `development`. Delivery: `ask-on-risk`.
Tests: `./gradlew :shared:testAndroidHostTest`, device tests on emulator-5554 (portrait), `:androidApp:lintDebug`.

## Specs

- S1 "el clendario puede ser un nuevo tab": a Calendar tab in the bottom bar and the rail.
- S2 (changed by L7, L8) "Year" and "Month" views with "Previous" and "Next"; the issue's "Week" and "Day" are removed: "remove tehm they do not aport anyhting good".
- S3 "handwriting & stylus support": each day has a page written with the notebook's own pens.
- S4 Day mockup: a list for the day ("Jonathan Birthday", "23:00 TV program", "Electricity bill due"), each with edit and "Alarm".
- S5 "Calendar Object Add and Edit" with a date and a "Reminder".
- S6 "We can add a button to mark the notes page on the calendar.": a tool in the notebook puts the open page on a day.
- S7 "clean, simple, clutter-free"; no two-way sync (S13, S14 replaced "no accounts").
- S8 "usar argettny revisar el proyetco referenial estudia su codigo y sualo como referencia": BooxDay is GPL-3 and Folio Apache 2.0, so its behaviour is studied and none of its code is copied.
- S9 "when i add notes on notebooks on background records when they were edited so also appears editions on which document and on calendar": each day lists the notes worked on that day, and a tap opens the note where it was left.
- S10 "check how calendar and calendar memo works so we can improve calendar feature": as on the BOOX (looked at, version of its Note2): under the month, the day's notes, the books read that day and a memo to write on in place.
- S11 "for now focus on android first": the iPad and the desktop app get nothing of S9 and S10 yet.
- S12 "I want on calendar be able to see document and pages I have edited before": each note of a day shows the pages worked on, and each opens.
- S13 "add caldav support ... i use namecheap custom email i would like to have here my calendar too": the calendars of a CalDAV account show in the calendar.
- S14 "maybe google outlook or other calendar if possible": the calendars Android already keeps show too, with a permission asked when wanted (assumption: Google's CalDAV takes no passwords, so no account of it in Folio).
- S15 "good integrated with study so users can schedule their test or exams": any event can be a folder's exam day, which Study plans for.
- S16 "take advatage of materi v3 componets liemtabs", "with infinite scorll also allow see events ... due": tabs Events, To-do and Activity in one card that scrolls without pages.
- S17 "make it easier do writing todos", "maybe be cmnian todo with somehtin like a template like thsi" (a daily planner): to-dos to type and tick, and a paper with them for the memo (**Day plan**).
- S18 "dmake easier open full memo and all memeos in years notebook": a filled button for the whole page and one for the year's notebook.
- S19 "allow change ... Start my week on": Sunday, Saturday, Monday or the device's.
- S20 "our differentiations is this calendar app with handwriting and stylus support, we want to create a clutter-free handwriting calendar. consider thsi si our main approach": the pen comes first in every choice about this screen.
- S21 "yes" to "Should I build writing with the pen directly on the days of the month next?": the pen writes on the squares of the month and the ink stays on its day; a finger still chooses a day and turns the month. The writing is a page of the year's notebook. A dot of the pen chooses the day.
- S22 "also on calendar show week and daily pero que genere valor poder ver actifiades por horas": Week and Day again, by hours: what is planned at its time and until when, and what was really done then (notes worked on, books read). A tap on a free hour makes an event there; an event may have an end (assumption: optional).
- S23 "do 7 loops test new feature (focus on easy to use, ui , ux ) mejora and repite": seven rounds of trying the calendar in the app, improving it and trying again, with argent and what is written on the web about calendars.
- S24 "remeber the goal is handwritten first approach": the pen writes on the hours of a week and a day; the ink stays at its hour; typing is never the only way.

Design (assumptions): a day is an ordinary page with a date (`NotebookPage.day`) in a notebook of its year (`Notebook.calendar`); events
belong to that notebook (`Notebook.events`), not to the page, so deleting a page never deletes a reminder. Backups, sync, search
and export then work as for any note. All three fields are written only when set. Repeats: day, week, month, year; a month
without the day uses its last one. Reminders use an inexact alarm, so no new permission.

## Tasks

- [x] T1 S3-S5: dates, events, storage format and its tests (inline)
- [x] T2 S1-S5: the tab with its four views and the event window (inline)
- [x] T3 S4-S5: reminders, after a restart and a change of time zone too (inline)
- [x] T4 S6: Calendar tool in the notebook (inline)
- [x] T5 all: eight languages, docs, schema, device tests, look on a tablet and a phone (inline)
- [x] T6 S9: edits noted on the device (`note-edits.db`, not in backups), read with the days notes know themselves (inline)
- [x] T7 S9-S10: the day's notes and books, and the memo beside them (inline)
- [x] T8 S12: pages of each note; month without a row of tabs on a tablet, so the memo is taller (inline)
- [x] T9 S13-S14: calendars from outside, read only (inline)
- [x] T10 S15: an event as an exam day (inline)
- [x] T11 S2, S16-S20: month aligned, tabs, to-dos, papers, year's memos, first weekday (inline)
- [x] T12 S22: Week and Day by hours, with the end of an event and the hours of what was done (inline)
- [x] T13 S21: the pen on the days of the month (inline)
- [x] T14 S23, S24: seven rounds, the pen on the hours (inline)

## Log

- L1 (2026-12-31) "crea un veo feat ranch y trabah en esto y el clendario puede ser un nuevo tab https://github.com/allient/folio/issues/52 usar argettny revisar el proyetco referenial estudia su codigo y sualo como referencia"
- Risk: item 1 (persisted format), so one independent verifier at the end.
- L2 (2026-12-31) "crea un isse;o amigabel adapatado al sdiselo actual y alineado a material 3": the month keeps a chosen day with its events and page below or beside it, days with writing have a pen line, lists are grouped, an event is set in rows with icons, the date opens Material's date picker.
- L3 (2026-12-31) "contineu with calendar and also make sure webapp and desktop are multikangiage": the web page had the eight languages and a picker; the desktop app had them without a picker, now `LanguageMenu.kt`.
- Checks: `:shared:testAndroidHostTest`, `:androidApp:lintDebug`, `:androidApp:testDebugUnitTest` pass; device tests CalendarScreenTest, CalendarRemindersTest, PageJsonTest, NotebookJsonReaderTest, NotebookStorageTest, StudyReminderTest: OK (48), CalendarScreenTest again after the new design: OK (4). Looked at: tablet upright and sideways, phone 360 dp, light and dark.
- Independent review (2026-12-31): 3 blockers, fixed: a page added from another notebook kept its day; an older copy of a calendar (restored backup, conflict copy) hid the current events (now `edited` on events, one own page a day, copies are ordinary notes); a clock set back said reminders again (now `heard`). Also the bell keeps its lead time. Left: a copy made on the iPad keeps its days and events (`IosLibrary.duplicate`, `duplicatePage`, `IosLibraryScreen.onCopy`).
- After the fixes: device tests OK (24) calendar and format, OK (61) storage, files, backup, sync; host tests and lint pass; desktop suite (`:link:test :desktopApp:test :shared:jvmTest`) passed before them.
- Recheck of 3db11841: the 3 blockers are fixed, no new one. Known: after restoring onto a tablet that already has a calendar, a day written in the restored one opens a new page; the old page is listed under the day.
- Taken over by another session (2026-12-31). Desktop suite run again after 3db11841: passes. iPad copies (`duplicate`, `duplicatePage`, `addPageFrom`, `IosLibraryScreen.onCopy`) now clear the calendar fields as on Android; compiled for iOS, not tried on an iPad.
- Real reminder on an emulator (Android 16, 2026-12-31): event at 10:10, device restarted at 10:03 without opening Folio, process killed; the two alarms were set again by the restart, the notification showed at about 10:11 and a tap opened that day. Not tried on a tablet.
- L4 (2026-12-31) "imrpve calendatr experience also somehtign importnat qwhne i add notes on notebooks on backoud records when they were edited so also appears editions on which docuemtn and on calendar. I ahve connected my boox tabler check how claendar and calendar memo works so we cna imporve calendar feature for now focus on android first"
- BOOX Calendar: month on top; below it, left, tabs "Today's Notes" and "Today's Read" (title and the time of the last change), right, "Memo" with pen, eraser, delete and pages. No screen in between to write. Folio kept reading time by day already (`ReadingStatistics`); edits were not kept.
- Tried on the tablet emulator, upright and sideways: a stroke in a notebook, a book read for a moment and a memo all show on their day; eraser, undo and the whole page work. An old note's last change is noted when a newer one replaces it, or it vanished from its day.
- L5 (2026-12-31) "remebr use argent to test boox app and imporve /frontend-design ux experience use argent to test folio cmalendar. also I want on calnedar be able to see docuetn and pges I have edited before.. also add caldiv supprt as requested https://github.com/allient/folio/issues/52 i use namechip custom email i woul liek to have her emy calendar too ... so this can be good integrated woith study so users can schedulke they test or exams ... for people that work cladv and maybe google outlook or other calendar if possible... so they can schedule better palces to write and read..."
- T9, T10 (2026-12-31): read only is an assumption, not asked for or refused by the user. Tried in the app against a local Radicale server (account added, wrong password, weekly class, exam) and a local Android calendar; the minified build reached Namecheap's server and said that a made-up password was refused. No real Namecheap, iCloud, Fastmail or Google account was tried. ML Kit still downloads its models with OkHttp 4.12.
- Independent check of T9 (2026-12-31): two blockers fixed, time zones only the file describes (VTIMEZONE) and one unreadable calendar stopping its whole account; also too deep or too large answers, cut answers (507), dense repeats, changes that waited for the network, and an exam saved before its event. `CalendarScreenTest` 8/8 three times after two races in the test itself were removed.
- L6 (2026-12-31) "mejo ui aoerde a material 3 and good ux  se siente deslaienado esto [Image #2] mejor el indicador de noteas/books mas minimalista y que no da;e el ui, mejroa esto iconso mas adapados a al marca actual [Image #3] axa n week no s eve bien [Image #4] y aca diario tampoco [Image #5] check if you understoof the requiremebt and add it https://github.com/allient/folio/issues/52 .."
- L7 (2026-12-31) "I think this is not needed [Week, Day] just make it verbose impove laso memo and make it easier do writing todos ."; which tabs: "Remove both".
- L8 (2026-12-31) "yes remove tehm they do not aport anyhting good make thsi moe minimastici and take advatage of materi v3 componets liemtabs [BOOX panel] with infinite scorll also allow see events [Events (11), Due (1)] due an dmake easier open full memo and all memeos in years notebook appened"
- L9 (2026-12-31) "allow change [Start my week on: Sunday, Saturday, Monday]"
- L10 (2026-12-31) "maybe be cmnian todo with somehtin like a template like thsi [BOOX daily planner]"
- L11 (2026-12-31) "our differentiations is this calendar app with handwriting and stylus support, we want to create a clutter-free handwriting calendar. consider thsi si our main approach Differentiation & Popularity: Most Android calendars are keyboard-first, and most stylus apps are pure canvas/notebook tools. A clean, low-friction handwriting calendar fills a genuine gap and can attract organic word-of-mouth among tablet/stylus users."
- T11 checks: shared host tests, Android unit tests, iOS and JVM compile, lint pass; device OK (33) format, reminders, edits, calendar. Looked at: tablet upright and sideways, phone width, light and dark. Not seen: a docked keyboard over the to-do line (the emulator shows only the small floating one). Risk: item 1 (two optional fields in the stored event), so one independent verifier.
- Independent check of T11 (2026-12-31): one blocker, fixed: a late to-do ticked and unticked lost its due day (now `doneOn` keeps the day it was done and `day` stays). Also: a to-do ticked before Android delivered its alarm no longer rings, the notice about blocked notifications shows for to-dos too, and the year leaves out done ones.
- L12 (2026-12-31) "yes. also on calendar show week and daily pero que genere valor poder ver actifiades por horas ...." (yes: to writing with the pen directly on the days of the month)
- T12, T13 checks (2026-12-31): shared host and JVM tests, Android unit tests, desktop tests, iOS compile, lint pass; device OK (39) calendar, reminders, edits, format, reading, and `MonthPenTest` 3/3. Looked at with an injected stylus: writing, undo, eraser, restart, light and dark, tablet upright and sideways, phone width. Not tried: a real pen on a tablet. Risk: item 1 (optional `length` of an event, month sheets, version 2 of `note-edits.db`), so one independent verifier.
- Independent check of T12, T13 (2026-12-31): S22 passes; four blockers in S21, fixed: ink drawn on another day after turning the month or in the old colour after a change of theme (what is shown was reused for other squares), a line over several days cut at the edge of a sheet whose weeks begin on another weekday (it now goes on as another stroke), only the first of two sheets of a month shown, and a stroke under way when the month turned mixing two months (each month is its own view now). Also: ink on locked layers is not erased, Undo takes back only its own change, ink from the sync folder during a stroke stays, January 1970. Left: ink chosen as exactly `#F1F1EC` in the dark theme is kept as black; hours of work after a change of time zone.
- Recheck (2026-12-31): the four blockers are fixed; one new finding, also fixed: the canvas did not know at once that a stroke had gone on as another one, so a stroke begun within a frame could take the second part for erased. Looked at on the emulator, also after a restart. Not tried: turning the month with the other hand while a real pen writes.
- L13 (2026-12-31) "do 7 loops test new feature (focus on easy to use, ui , ux ) mejora and repite think how think can be more ambale and seasy to use... use argent on thsi flow and searhc on itnernet best patcoces on apps .."
- L14 (2026-12-31) "remeber the goal is handwritten first approach"
- T14 rounds (2026-12-31): 1 a time typed in the name; 2 an event is dragged; 3 Undo after moving and deleting; 4 the pen writes on the hours; 5 a tap on writing makes an event named by it, at the half hour it begins, its name shown as written and moved with it; 6 the blank memo says where the pen writes, until something is written; 7 dark, Spanish, sideways: hint legible over the paper, days with ink marked in month and year, the tools of the week stay in place when Today shows and the title is one line.
- Independent check of T14 (2026-12-31): six blockers, fixed: a drag took the ink of the event beside it, left behind the ink of a repeating event's other days, and Undo moved ink back instead of restoring it (long strokes were flattened); the pen's Undo reached hours of another day; a typed time was read out of verses, durations and the German "am"; a tap under writing took it for its name. Checks: shared host and JVM tests, Android unit tests, desktop tests, iOS compile, lint pass; device OK `CalendarScreenTest` 13, `MonthPenTest` 4 (now 14 and 4), reminders, edits and format 24. Not tried: a real pen on a tablet. Risk: item 1 (a new page kind, `week-…`, holds ink; older versions draw it as ruled paper).
- Recheck of T14 (2026-12-31): four of the six held; two gaps, fixed: in a week, work done during an event narrowed where its ink was looked for, and the German "am" got through in ranges and before a date. Checks again after that: the shared, unit, desktop, iOS compile and lint ones pass; device `CalendarScreenTest` 14, `MonthPenTest` 4. "John 14:15" is still read as a time.
