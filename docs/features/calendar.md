---
title: "Calendar"
description: "Folio's calendar tab: a handwriting calendar with a page to write on for each day, events with reminders, to-dos, and the notes and books of each day."
---

Folio's calendar is made for the pen: the month, and a page to write on for each day of it.

The **Calendar** tab shows a month with one chosen day, the whole year, whose months open with a tap, or a week or a day by hours. Each number stands under the name of its weekday, and a day with something written, worked on or read has a short line under it. A tap on a day shows it below, or beside the month on a wide screen. The arrows or a sideways swipe turn, a tap on the date goes to any other, and **Today** comes back.

- **Write on the month** (tablets): the pen writes straight on the squares. What is written stays on its day, whatever the shape of the screen or the weekday the weeks begin on, and is black or light with the theme. A finger, or a dot of the pen, chooses a day; a finger pulled sideways turns the month. The pen, the eraser and undo are those of the memo's bar. It is a page of the year's notebook too, a sheet with the squares of the month, before the pages of its days.
- **Week** and **Day** show the hours: what is planned at its time on a soft ground, and what was done then on grey, with a green stroke at its side (each note while it was worked on, each book while it was read). Things done close together are one block with their names, and a tap lists them. In a week a plan keeps the room when something was done meanwhile: that shows as its stroke alone. Today's column has a light ground. In a day, **Planned** stands beside **Done**, so the two can be compared. What has no hour is on top. A yellow line is now. A tap on a free hour makes an event of one hour there; on a phone a week shows only when, and a tap opens the day.
- **Write on the hours** (tablets): the pen writes on the hours of a week or a day too, over an event as well. What is written stays at its hour and in its proportions in both, on any screen. A finger tap on writing makes an event there that begins with the half hour it was written in, with the words read from it as its name, on the device; the language is downloaded only when asked to. In a week the pen, the eraser and undo stand over the hours once something is written there; before that there is nothing to rub out. An event with its name written by hand shows the writing, not the same words in type over it.
- **Move an event** in a week or a day: hold it with a finger and drag it to another hour, or another day. What is written on it goes along. A line below says where it went, with **Undo**; a deleted event has the same.
- **A time in the name** is understood: "Dentist 3pm" sets three o'clock and is saved as "Dentist". Verses ("John 3:16"), durations ("2h30") and scales stay in the name.
- **Events** lists what happens on the day; its last row makes a new event: what, the day, a time or all day, when it ends if that is known, a reminder and how often it repeats. The bell turns its reminder on or off. **New event** is in the library's **+** too.
- What is **to do** is written by hand, on the day's page (**To-do list** or **Daily planner** paper). To-dos typed in versions up to 1.1.0 stay under the events of their day, to tick off, change or delete; one left undone shows under today with its date.
- **Activity** lists what was done on the day: its memo once something is written there, each note with the time of its last change and the pages that were worked on, each book with how long it was read. A tap on a page opens it; a tap on the note opens the page it was left on.
- On a tablet a week and a day have the same two cards as the month, for the chosen day. In a week a tap on a day chooses it, a second one opens it.
- The card of the day opens on **Activity**; **Events** is beside it.
- **Memo**: on a tablet the day's page is there to write on at once, with one pen, an eraser and undo; a tap on the pen changes it for any other of the notebook's bar. The list button gives it a paper: **Blank**, **To-do list** or **Daily planner** (two lists to tick off, boxes and lines for notes); pages that have the earlier **Day plan** keep it; days without a page start on the last one chosen. The bin deletes the day's page after asking, and Undo brings it back. The filled button with the arrows opens the whole page with every tool.
- **Write on this day** opens that same page on a phone. The pages of a year are one notebook ("Calendar 2027"): the notebook button beside the date opens it at the chosen day or the last page before it, so every memo of the year is there to turn through. Search, export, backups and the sync folder work as for any note.
- **Start week on**, in the window of the settings button beside **Day**: the device's setting, Sunday, Saturday or Monday.
- In a notebook, **Tools → Calendar** puts the open page on a day. The page stays where it is, and the day links to it. A copy of the page or the note is on no day.
- The exam day of a folder (**Study**) shows too.

- The button beside the arrows opens **Calendars**: calendars from outside Folio, shown on their days with a point in their own colour.

## Calendars from outside

Folio shows these calendars and never changes them: there is no way to add, move or delete an event of theirs, and Folio's own events are not sent to them.

- **On this device**: the calendars Android already keeps, from Google and any other account that syncs with Android. It needs the calendar permission, asked for when this is turned on.
- **Add an account**: a CalDAV account. Namecheap Private Email, iCloud and Fastmail need only the user name and a password; **Other (CalDAV)** also needs the server's address, for Nextcloud and most others. Many providers want an app password made in their settings. Google takes no password for CalDAV: use **On this device** for it, and for any other calendar Android syncs.
- Each calendar can be hidden. An account is read when the calendar opens, if the last time was more than 15 minutes ago, or with **Refresh**; what was read last stays visible offline. Three months back and a year ahead are read.
- A tap on such an event shows its time, place and calendar.

**Exam day of** in an event, Folio's or from outside, makes its day the exam day of a folder, and **Study** prepares for it. It copies the day once: if the event moves later, choose it again.

## Reminders

A reminder of an all-day event counts from 9:00. Folio asks to show notifications (Android 13 and later) when the first reminder is saved. With [the app lock](/features/app-lock/) on, the notification does not say what the event is. A reminder can come up to ten minutes late: exact alarms need another permission, which Folio does not ask for. One that passed while the device was off is still shown within a day.

## How it works

- `CalendarDays.kt` (shared, no platform dates): a day is the number of days since 1970-01-01. `CalendarEvent.next` and `nextReminder` do the repeats; in a month without the day, its last day counts and later months keep the first one. `CalendarNotes` finds, adds and changes days and events in the list of notebooks.
- Stored in the notebook, written only when set: `calendar` (the year) and `events` in the notebook, `day` in a page. Events do not belong to a page, so deleting a page deletes no reminder. Moving the calendar's notebook to Trash takes its events off the calendar; restoring it brings them back. An event says when it was last saved (`edited`), and of two copies the newer counts, so a restored backup never puts an old time back; an event deleted since then does come back with it, as it does with a conflict copy of the sync folder; deleting it again removes it from every copy. A restored or conflict copy of a calendar is an ordinary note, whose pages are listed on their days.
- `CalendarScreen.kt` (shared) is the tab; `CalendarModel.kt` (Android) gives it the notebooks, dates in the app's language and the first weekday (`week-start` in the `calendar` preferences, else that of the device's region).
- `DayHours.kt` (shared) lays out the hours: what overlaps shares the width, and `gather` puts together what was done close together. `CalendarHours.kt` draws a week or a day. An event's end is `length`, in minutes, never past its day.
- `MonthSheet.kt` (shared): the page a month is written on is told by its template id, `month-2027-01-1` (the last digit is the weekday its weeks begin on, 1 is Monday), so it needs no field of its own; versions that do not know the id show plain ruled paper. `MonthInk` moves strokes between the page and the squares on the screen: a stroke belongs to the day it begins on, and one that did not change is never written again. `MonthPen.kt` (Android) is the ink over the month; `MonthInkView` tells the pen, a finger and a resting hand apart.
- `WeekSheet.kt` (shared): the page the hours of a week are written on, `week-2026-12-28` (its Monday, whatever day the weeks begin on), before the pages of its days. `HourInk` moves strokes between it and the hours on the screen (`HourSquares`), as `MonthInk` does for the month; an hour is as wide as it is tall, so writing keeps its shape. Its measures must never change, or what is written lands at other hours. `HourMarks` says what belongs to an event by where it lies, `HourInk.drag` takes that along and `undrag` gives back the strokes themselves, never a second move. Undo of the pen takes back only what is in sight (`CalendarPen.sees`). `HourPen.kt` (Android) is the ink between the grounds of the events and their names; `TypedTime.kt` reads a time out of a name.
- A typed to-do (no longer made, still read) is an event with `todo`, and `doneOn`, the day it was ticked (`CalendarNotes.todos`, `ticked`).
- `CalendarReminders.kt`: the library writes the events that remind to the `calendar` preferences, and the alarm reads only those. Only the next one is waited for, worked out again after a change, a restart, a new time or a time zone. Two inexact alarms (one punctual, one that rings while the device sleeps) and a WorkManager job wait for the same minute, because some tablets drop alarms; `said` keeps the last minute that was handled and `heard` the last one of each event, so nothing is shown twice, not even when the clock goes back.

- `DayWork.kt` (shared) decides what counts as work on a note: a page written on, added or given another paper; not opening, naming or moving it. `NoteEdits.kt` (Android) notes it with every save, at most once a minute for a page, in `note-edits.db`: day, note, page and the times it began and ended, a new row after a pause of 15 minutes, never a title or anything written. It stays on the device. Books come from `ReadingStatistics`, which keeps the time read by day.
- `DayMemo.kt` (Android) is the memo. A day gets its page with the first stroke, never by being looked at.

- `OutsideCalendars.kt` (Android) keeps the accounts, what was last read and which calendars are hidden in `noBackupFilesDir/calendars`: never in the notes, a backup or the sync folder. The password is encrypted with a key of the Android KeyStore. Addresses, names and server errors are never logged or reported.
- `CalDav.kt` finds the calendars from the server's address and reads their events, with PROPFIND and REPORT only. The password goes only over https and only to that server or another one of the same domain; a refused password is not tried again by itself. Answers are limited in size, and a document type in one is refused.
- `ICalendar.kt` reads the events: time zones (also Outlook's names), repeats (`lib-recur`), dates taken out, moved or cancelled. What cannot be read is left out, one event at a time. A time zone Java does not know is read from the file's own description of it. `OutsideEvents.kt` (shared) puts them on days.
- To try it without an account: run a CalDAV server on the computer (`uvx radicale`), `adb reverse tcp:5232 tcp:5232`, and add `http://localhost:5232` in a debug build, the only one that takes an address without https. `FOLIO_CALDAV="http://localhost:5232 user password"` makes `CalDavTest` use it too.

## Limits

- On a phone, and in a window too small for the memo, the month and the hours are not written on: **Write on this day** is the place. A finger never writes on them.
- An event that repeats is moved only to another hour, on all its days, and the writing on those days goes along, except on a day where another event has the same time. Writing does not repeat by itself.
- What is written on a locked or hidden layer of a week's page does not move with an event.
- A stroke that is as low as a tall square and shown in a lower one is drawn a little flatter, so none of it is cut.

- The window that picks a date begins its weeks as the app's language does, not on **Start week on**.
- Of a repeating event changed "from this date on" by one entry (`RANGE=THISANDFUTURE`), only that date changes. At most 10,000 events of a calendar are read.
- Notes from before this, or changed on another device, show on the day they were made and the day of their last change only. The list of edits is not in backups.

- Folio 1.1.0 and earlier do not know these fields and drop them when they save the calendar's notebook, for example on another device of a sync folder.
- A `.folio` file of a calendar brings its events and reminders with it, also when somebody else made it.
- The iPad has no calendar tab yet. It keeps the days and events of the notes it saves, and a copy made there is on no day.

Tests: `ICalendarTest`, `CalDavTest` (`:androidApp:testDebugUnitTest`), `CalendarDaysTest`, `DayWorkTest`, `DayHoursTest`, `MonthInkTest`, `HourInkTest`, `TypedTimeTest`, `OutsideDaysTest`, `HomeTabTest` (shared), `CalendarScreenTest`, `MonthPenTest`, `NoteEditsTest`, `CalendarRemindersTest`, `PageJsonTest`, `NotebookJsonReaderTest` (device).
