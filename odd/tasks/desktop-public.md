# Folio for Mac and Windows, for everybody

Objective: announce the desktop app: an Intel Mac installer, how to connect it inside FolioDrop, and downloads on the website.
Branch: `development`. Delivery: single change, commit and push on the user's word; no tag until they say so. Tests: Gradle (`:desktopApp:test`, `:shared`), device tests on `emulator-5556`, `bun run build` in `apps/docs`.

## Specs

- **S1** "why mac can not be also for old mac both option intel and m chips?": an installer for Intel Macs beside the Apple silicon one, signed the same way, and updates for both. One failing never holds back the others.
- **S2** "does the app on connect modla webapp can have a tab to explai n how use desktiop app and connect it?": FolioDrop has two tabs, the browser and the Mac or Windows app, with where to get it and how to connect. The hidden 3-second hold goes.
- **S3** "also does landing tell where donload link of downla app..": a landing section and a page `/desktop/` with the three downloads and the steps.
- **S4** "windows no porblem": Windows is offered too, marked Beta, saying that Windows warns because it is not signed.
- **S5** "preparae that i wan thsi be available ofr users": docs, privacy policy, README, release notes and AGENTS.md no longer treat the app as a secret.
- "no tag yet".

## Tasks

- [x] T1 (S1) inline: `release.yml`, `Updates.kt`
- [x] T2 (S2) inline: `BrowserShare.kt`, strings in seven languages, Preferences row
- [x] T3 (S3, S4) inline: `apps/docs`
- [x] T4 (S5) inline: docs, privacy, README, AGENTS.md, store notes

## Log

- **L1** 2026-12-25: "no tag yet does the app on connect modla webapp can have a tab to explai n how use desktiop app and connect it? also does landing tell where donload link of downla app.." and "why mac can not be also for old mac both option intel and m chips? and windows no porblem. preparae that i wan thsi be available ofr users"
- 2026-12-25: T1-T4 written, not committed. Independent check of the workflow: no way for an unsigned Mac file into a release; its three findings (feed holds ten releases, fallback cached, cancelled signing) fixed. Device suite 656 tests, 8 known failures. Open: the Intel build needs a `desktop_only` run on `development` (push and `desktop-signing` approval by the user) before a tag.
- 2026-12-25: "ok good so now commit push megre and add a tag": the R8 build was tried first; the tag's own run is the first Intel build, so look at the installers before approving `production`.
