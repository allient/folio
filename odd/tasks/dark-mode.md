Objective: an app-wide theme switch, System / Light / Dark, for issue #25.
Branch: `dark-mode` (from `development`). Delivery: ask-on-risk. Tests: `:shared:testAndroidHostTest` (host), affected device tests, screenshots on the MNP1095 tablet and at phone width.

## Specs

- S1 "ok implmnet a togle mode system, dark and light mode": Preferences gets a theme select with System (follows the device, default), Light and Dark, saved with the other home-style preferences and applied at once.
- S2 Every screen follows it: library, preferences, dialogs, sheets, menus, the notebook editor chrome (top bar, rail, panels, pickers), the reader chrome, and the system bars. Assumption: the roadmap rule (docs/roadmap/planned-preferences.md) holds: an option only ships when it works across the whole app.
- S3 The page stays as the user made it: paper colour, ink, templates, thumbnails and exports never change with the theme; only the chrome around the page (desk, bars, panels) turns dark. Assumption from the roadmap ("Paper stays white by default").
- S4 Light looks exactly as before.
- S5 Seven languages for the new strings; docs (AGENTS.md, roadmap, README, privacy-free) updated.

## Tasks

- T1 S1 S4 Theme preference, dark colour scheme in `FolioTheme`, night window themes. Route: inline. Done, observed on the MNP1095.
- T2 S2 S3 Library and shared screens read `FolioColors` tokens. Route: inline (the old constants became getters, so most usages needed no edit). Done.
- T3 S2 S3 Editor chrome, canvas navigator, pen glyphs, panels, desk. Route: inline. Done; page paper left as is (S3).
- T4 S2 S3 Reader follows the app theme (dark also when the book theme is Dark); live boards use FolioTheme. Reader pages and PDF screens not checked on a device. Route: inline.
- T5 S5 Docs (`docs/architecture/theming.md`, AGENTS.md, README, roadmap), 7 languages, `FolioColorsTest` (4 pass). Done.

## Log

- L1 (2026-12-14) "ok implmnet a togle mode system, dark and light mode" (after issue #25 "Suggestion: Dark mode": "I just installed the app and looked for the option to activate the dark mode and found nothing").
- L2 Exploration started: map of hardcoded chrome colours delegated to an explorer.

- L3 "centralize style and paleta de colores so it be easy to implemnt dark mode"; "los colres de candvas cards, entro otros tambien debe estar centralizados para que el dark mode se sienta un verdadero dark mode alineado a la marca de folio"; "ahora se ve cards en blanco y fondos negros": one palette in FolioColors.kt, brand-tinted dark (surfaces are steps of ink #1E2B28, text cream), folder tiles tokenised, page previews kept white.
