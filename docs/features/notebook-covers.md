---
title: Notebook covers and What's new
description: Give a notebook a cover from Folio's own drawings, a cloth colour or a picture of yours, and how Folio tells what an update brought.
---

## Using a cover

- **New notebook** shows two books beside the name: **Cover** and **Paper**. Tap one and what is below belongs to it: the cover shelves, or the colour, size, orientation and templates of the page.
- A notebook that exists: open its options on the card, then **Add cover** or **Change cover**, beside **Cover color**. **Cover color** gives it a cloth cover in one tap, in one of Folio's colours or one of your own. **No cover**, or **Automatic** among the colours, goes back to showing the page, with a spine in the colour of its folder.
- The shelves are **Yours**, General, Colour, Art, Illustration, Nature and Food, then the fields of the paper templates: Learn, Planner, Write, Work, Medical, Design, Code, Architecture, Teaching, Science and Music. The shelf of your own field comes first. In all 178 covers: 18 cloth colours, 148 drawings made for Folio, and 12 paintings and prints.
- **Yours → Add your own** takes a picture from the camera or the gallery and lets you frame it in the shape of a book. Up to 24 are kept. Deleting one changes no notebook that uses it.

The cover shows in the library (grid, list, mosaic folders, the notebook's details and Trash). Infinite canvases have none. A cover is always a portrait book, also on a notebook of wide pages. Folio for Mac and Windows and FolioDrop show it too, from 1.0.65 on both sides; covers are chosen on the tablet.

## How it works

- `NotebookCovers` (shared) lists the covers and shelves. `Notebook.cover` is a cloth (`sage`, `#RRGGBB`) or a drawing (`art:<id>`); `Notebook.coverImage` is the path of an own picture. Both are written only when set ([format](../architecture/portable-format.md)).
- `CoverArt.kt` (cloths, General, Nature, Art and the first of Food and Illustration), `CoverArtFields.kt` (the fields, the line-drawn cats and more food), `CoverArtProfessions.kt` (more for the fields) and `CoverArtScience.kt` (AI, technology, universe, earth, physics) draw covers in code from their id, with the tools of `CoverTools.kt`. A cover has no printed words. The paintings (`NotebookCovers.PAINTINGS`) are the only pictures: `files/covers/<id>.webp`, 720 × 1018, 1.6 MB together, read by `CoverPictures.painting`. Never reuse an id for another drawing. `CoverArtTest` writes all of them to `shared/build/cover-previews/covers.png`.
- `CoverPictures` paints each cover once per size on a worker and keeps the pictures (24 MB at most). Never draw `drawCoverArt` directly in a list: a cloth is about 300 lines, and a shelf of them took seconds per frame.
- `CoverUi.kt` has the book (`NotebookCover`), the shelves (`coverTiles`), used by the New note sheet and by `CoverDialog`.
- Own covers are kept in `files/media/custom-covers` by `CustomTemplates`, the class of the own page templates. A notebook gets its own copy in `files/media`, which `.folio` files, backups and the sync folder carry. The list of own covers is not in backups.

## The paintings

Details of works in the public domain, from the [open access collection](https://www.clevelandart.org/open-access) of the Cleveland Museum of Art, which gives its pictures under CC0. For a new one, check that its record says CC0.

| Id | Work | Record |
|---|---|---|
| `poplars` | Vincent van Gogh, *Two Poplars in the Alpilles near Saint-Rémy*, 1889 | [1958.32](https://clevelandart.org/art/1958.32) |
| `fuji` | Katsushika Hokusai, *South Wind, Clear Sky, from Thirty-Six Views of Mount Fuji*, early 1830s | [1930.189](https://clevelandart.org/art/1930.189) |
| `bouquet` | Odilon Redon, *Vase of Flowers*, c. 1905 | [1935.233](https://clevelandart.org/art/1935.233) |
| `sea-cliff` | Claude Monet, *Low Tide at Pourville, near Dieppe, 1882*, 1882 | [1947.196](https://clevelandart.org/art/1947.196) |
| `rain-bridge` | Utagawa Hiroshige, *Sudden Shower over Shin-Ōhashi Bridge and Atake, from One Hundred Famous Views of Edo*, 1857 | [1921.318](https://clevelandart.org/art/1921.318) |
| `roses` | Simon Verelst, *Flowers in a Vase*, c. 1669 | [1982.246](https://clevelandart.org/art/1982.246) |
| `garden-house` | Claude Monet, *Gardener's House at Antibes*, 1888 | [1916.1044](https://clevelandart.org/art/1916.1044) |
| `twilight` | Frederic Edwin Church, *Twilight in the Wilderness*, 1860 | [1965.233](https://clevelandart.org/art/1965.233) |
| `plane-trees` | Vincent van Gogh, *The Large Plane Trees (Road Menders at Saint-Rémy)*, 1889 | [1947.209](https://clevelandart.org/art/1947.209) |
| `water-lilies` | Claude Monet, *Water Lilies (Agapanthus)*, c. 1915–26 | [1960.81](https://clevelandart.org/art/1960.81) |
| `fire-sky` | J. M. W. Turner, *The Burning of the Houses of Lords and Commons, 16 October 1834*, 1835 | [1942.647](https://clevelandart.org/art/1942.647) |
| `spring-flowers` | Claude Monet, *Spring Flowers*, 1864 | [1953.155](https://clevelandart.org/art/1953.155) |

## What's new

After an update that has something to tell, a small window over the library lists it, once. It never shows on a fresh install, nor before the first-run questions are answered. **About → What's new in this version** opens it any time.

For a release with news, change the lines in `WhatsNewUi.kt` (all eight languages) and raise `WhatsNew.RELEASE`. A release that leaves the number alone shows nothing. Dev builds only show it when `whats_new_seen` in `home-preferences` was set to a lower number by hand.
