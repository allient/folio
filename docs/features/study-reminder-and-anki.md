---
title: "Study reminder, widget and Anki decks"
description: "Folio's daily reminder for due flashcards, the Study and notes home screen widget, and importing Anki decks as notebooks of flashcards."
---

## Daily reminder

**Study → Daily reminder** picks a time. Once a day Folio shows one notification if cards are due; on a day with nothing to review it shows nothing. A tap starts the review.

- `StudyReminder` (`StudyReminder.kt`) uses WorkManager, so the time is approximate and no alarm permission is needed. Each run schedules the next one.
- Android 13 and later ask for `POST_NOTIFICATIONS`, and only when the reminder is turned on. If notifications are off for Folio, the row says so and links to the settings.
- The reminder and the widget never open the library. When it changes, the library writes a small `StudySummary` (shared) to the `study` preferences, with when cards are due and what was open last. `StudySummaryStore` reads it.

## Widget

**Study and notes** shows how many cards are due, what was open last and a **New note** button. It reads the same summary. With [the app lock](/features/lock-and-sync/) on it shows no titles. Taps start `MainActivity` with an `AppShortcut`; the last item is looked up again when tapped, so a deleted note is never opened.

## Anki decks

**New → Import as notebook** takes `.apkg` and `.colpkg` files too. It becomes a notebook of flashcards: the question in bold, the answer under a study cover that keeps the card's schedule.

- Shared `AnkiCards.kt` turns Anki's note types, templates and cloze deletions into plain text and pictures. `AnkiImport.kt` reads the archive; `AnkiPages` lays the cards out on square pages, which have the same shape on every device, so a cover always lies over its answer.
- At most 5,000 cards. Sounds are left out, and so is most styling.
- The file is untrusted: sizes are bounded, names inside it are never used as paths, and its database is a copy in the cache, opened with an error handler that never deletes anything.

Tests: `StudySummaryTest`, `AnkiCardsTest` (shared), `StudyReminderTest`, `AnkiImportTest` (device).
