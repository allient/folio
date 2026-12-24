---
title: "Theming and colours"
description: "How Folio's light and dark themes work, where every interface colour is defined, and the rules for using them."
---

Folio has a Theme preference (Preferences → Appearance): **Device setting** (default), **Light** and **Dark**. It applies to the whole app at once: library, sheets, dialogs, the notebook editor chrome, the reader and live boards.

## One palette

Every interface colour is a token in `shared/.../FolioColors.kt`, with its light and dark value side by side. A token is a getter that reads `FolioColors.dark`, which is Compose state, so anything that reads a token is redrawn when the theme changes, in composition and in draw code alike. `FolioTheme` sets `dark` from the preference and the device setting, and builds the Material colour scheme from the same tokens (`folioColorScheme`).

| Token | Light | Dark | Used for |
|---|---|---|---|
| `Background` | `#ECEEEF` | `#17191B` | screens |
| `Sidebar` | `#ECEEEF` | `#17191B` | sidebar, navigation |
| `Surface` | white | `#232629` | cards, sheets, dialogs, menus, editor panels |
| `SurfaceRaised` | `#F3F4F5` | `#2B2E31` | fields, chips, pressed rows |
| `Tile` | `#DEE2E4` | `#2B2E31` | behind folder, book and template thumbnails |
| `AccentSoft` | `#E3EFEA` | `#213B35` | selected rows, soft buttons |
| `Desk` | `#ECEEEF` | `#17191B` | the desk around a page |
| `Well` | `#DDE1E2` | `#0F1112` | a chosen row, a pressed key |
| `Marker` / `OnMarker` | `#FFD43B` / `#1E2B28` | the same | "you are here": a page, a minute in a session |
| `Ink` / `Muted` / `ChromeMuted` | `#1E2B28` / `#505A5C` / `#5F696B` | `#F0F1F1` / `#A9AFB2` / `#A9AFB2` | text and icons |
| `Hairline` / `Line` / `ChromeLine` | `#DADEE0` / `#BFC6C8` / `#DADEE0` | `#33373A` / `#4A4F53` / `#33373A` | dividers and borders |
| `Sage`, `SageStrong` | `#2F7A68`, `#287463` | `#4F9A86`, `#3F8F7A` | chrome that is not tied to the chosen accent |
| `Danger`, `DangerContainer`, `OnDangerContainer`, `WarningContainer` | | | errors and warnings |

Only paper is white. Everything around it is one neutral grey (charcoal in the dark theme), so pages, covers and pens carry the colour; the chosen accent is lifted 20 % in the dark theme (`FolioColors.accent`) so it reads. Text is the brand ink on light surfaces. `FolioBrand.Ink`, `Paper`, `Cream`, `Muted`, `Hairline`, `HomeInk`, `ChromeInk` and the other older names are getters over these tokens, so existing code follows the theme without being edited.

## What does not change

The theme changes only the chrome around a page. Page paper, templates, ink and brush colours, pictures, thumbnails of a page, exports and the page-colour choices (`PagePaper`) are the person's work and never read the theme; a notebook looks the same on any device. A person who wants a dark page picks the dark paper colour, as before. The selection frame colour (`FolioColors.Selection`) is the same in both themes because it sits on the page.

## Rules

- A screen never writes a chrome colour: no `Color(0xFF…)`, `Color.White` or `Color.Black` for a surface, text, border or icon. Use a token, `MaterialTheme.colorScheme`, or `LocalHomeStyle`.
- A colour that needs a new meaning gets a new token with both values in `FolioColors.kt`, never a local constant.
- `Color.White` is fine for text or icons on the accent colour, and for a page drawn as a page.
- Do not cache a token in a `val` at file level or in `remember` without the theme as a key: use a getter.
- `FolioColorsTest` checks that light keeps the brand colours, that dark surfaces are dark, that text keeps its contrast (7:1 for ink, 4.5:1 for muted text) and that every token changes with the theme. Add new surface and text tokens to it.

## System bars and launch

`values-night/themes.xml` (and `values-night-v31`) give the window a dark background when the device is in dark mode, so the first frame is not cream. If the preference differs from the device, the first frame can show the device's colour for a moment before Compose draws.

## Reader

The reader's own Light, Sepia and Dark settings still style the book's pages. Its interface follows the app theme, and turns dark too when the book theme is Dark.

## Reader pages and new notebooks

- **PDF page theme** (reader → Contrast → Page theme, `pdfNight` in `reader-preferences`: `auto`, `off`, `on`): `auto` follows the app theme. Dark pages draw the page through a colour matrix that inverts lightness and turns the hue back (`NIGHT_PAGES` in `ReaderImageAdjustments.kt`), so text is light and colours keep their hue. **Keep picture colours** (`pdfNightImages`, on by default, issue #31) draws the page's pictures again without the inversion: PDFBox walks the page's content (forms included) for where pictures are drawn (`PdfImageRegions.kt`, own lock, cached per page, PDFBox opens the file on first use), and the view clips to those boxes. A picture covering 70 % of the page or more (a scan), 1-bit pictures and stencil masks still turn dark. With the setting on, a page shows only once its pictures are known, so they never flash inverted. Display only: the PDF, exports and marks are untouched. The EPUB reader keeps its own Light, Sepia and Dark themes.
- **New notebooks in the dark theme** start on Folio's ink-green paper (`#1E2B28`, a custom page colour, so no format change) when no other colour was chosen before. Templates already derive their lines from the paper (`PagePaper.ruleColour`), so they have a dark look on it. Notebooks and canvases are not inverted: the live ink layer cannot be filtered without losing low latency.
- **Theme select** (Preferences → Appearance): each option has an icon (phone for Device setting, sun, moon). There is no separate quick toggle button in the library or the Preferences header.
