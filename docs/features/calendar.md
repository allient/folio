---
title: "Calendar"
description: "Folio's calendar tab: a year, month, week and day view, a page to write on for each day, events with reminders, and pages of any notebook put on a day."
---

The **Calendar** tab shows a year, a month, a week or a day. In the month, a day with something written has a small pen line under or beside its number, and a tap on a day shows what is on it below, or beside the month on a wide screen; in the year and the week a tap goes closer. The arrows or a sideways swipe turn, a tap on the date goes to any other, and **Today** comes back.

- **Notes worked on** and **Books read** list what was done on the chosen day: each note with the time of its last change and the pages that were worked on, each book with how long it was read. A tap on a page opens it; a tap on the note opens the page it was left on. In the month such a day has a small notebook sign (a short line on a phone).
- **Memo**: on a tablet the month has the day's page beside those lists, to write on at once with the first pen of the bar, an eraser and undo; the arrows open the whole page with every tool. It is the same page as **Write on this day**.
- **Write on this day** (under the chosen day, and in the day view) opens the day's page with the notebook's own pens. The pages of a year are a notebook of their own ("Calendar 2027") in the library, so search, export, backups and the sync folder work as for any note.
- **+** adds an event: what, the day, a time or all day, a reminder and how often it repeats. The bell in the day's list turns its reminder on or off.
- In a notebook, **Tools → Calendar** puts the open page on a day. The page stays where it is, and the day links to it. A copy of the page or the note is on no day.
- The exam day of a folder (**Study**) shows too.

There is no account and no exchange with other calendars.

## Reminders

A reminder of an all-day event counts from 9:00. Folio asks to show notifications (Android 13 and later) when the first reminder is saved. With [the app lock](/features/app-lock/) on, the notification does not say what the event is. A reminder can come up to ten minutes late: exact alarms need another permission, which Folio does not ask for. One that passed while the device was off is still shown within a day.

## How it works

- `CalendarDays.kt` (shared, no platform dates): a day is the number of days since 1970-01-01. `CalendarEvent.next` and `nextReminder` do the repeats; in a month without the day, its last day counts and later months keep the first one. `CalendarNotes` finds, adds and changes days and events in the list of notebooks.
- Stored in the notebook, written only when set: `calendar` (the year) and `events` in the notebook, `day` in a page. Events do not belong to a page, so deleting a page deletes no reminder. Moving the calendar's notebook to Trash takes its events off the calendar; restoring it brings them back. An event says when it was last saved (`edited`), and of two copies the newer counts, so a restored backup never puts an old time back; an event deleted since then does come back with it, as it does with a conflict copy of the sync folder; deleting it again removes it from every copy. A restored or conflict copy of a calendar is an ordinary note, whose pages are listed on their days.
- `CalendarScreen.kt` (shared) is the tab; `CalendarModel.kt` (Android) gives it the notebooks, dates in the app's language and the first weekday of the device's region.
- `CalendarReminders.kt`: the library writes the events that remind to the `calendar` preferences, and the alarm reads only those. Only the next one is waited for, worked out again after a change, a restart, a new time or a time zone. Two inexact alarms (one punctual, one that rings while the device sleeps) and a WorkManager job wait for the same minute, because some tablets drop alarms; `said` keeps the last minute that was handled and `heard` the last one of each event, so nothing is shown twice, not even when the clock goes back.

- `DayWork.kt` (shared) decides what counts as work on a note: a page written on, added or given another paper; not opening, naming or moving it. `NoteEdits.kt` (Android) notes it with every save, at most once a minute for a page, in `note-edits.db`: day, note, page and times, never a title or anything written. It stays on the device. Books come from `ReadingStatistics`, which keeps the time read by day.
- `DayMemo.kt` (Android) is the memo. A day gets its page with the first stroke, never by being looked at.

## Limits

- Notes from before this, or changed on another device, show on the day they were made and the day of their last change only. The list of edits is not in backups.

- Folio 1.1.0 and earlier do not know these fields and drop them when they save the calendar's notebook, for example on another device of a sync folder.
- A `.folio` file of a calendar brings its events and reminders with it, also when somebody else made it.
- The iPad has no calendar tab yet. It keeps the days and events of the notes it saves, and a copy made there is on no day.

Tests: `CalendarDaysTest`, `DayWorkTest`, `HomeTabTest` (shared), `CalendarScreenTest`, `NoteEditsTest`, `CalendarRemindersTest`, `PageJsonTest`, `NotebookJsonReaderTest` (device).
