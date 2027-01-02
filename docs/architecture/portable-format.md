---
title: "Folio portable format"
description: "The open .folio notebook format: a ZIP archive with Zstandard-compressed JSON, its schemas, assets and legacy .knotes support."
---

`.folio` is a ZIP archive using the standard ZIP container and the `.folio` extension. Its manifest format ID is `application/vnd.folio.archive+zip`. The package deliberately keeps portable data separate from SQLite's internal schema.

## Version 1 archive

Every new archive contains `manifest.json` validated by `apps/docs/public/schemas/folio-archive-manifest-v1.schema.json`. The files of a [synced folder](../features/folder-sync.md) are ordinary notebook archives, whose manifest comes first and has one more object, `sync` (`version`, the note's `id`, the digests in `state`, the version vector in `clock`, `title`, `folders`, `favorite`, `updatedAt`); an import ignores it.

- Notebook archive: `notebook.json.zst` plus `assets/`.
- Library archive: `library.json.zst`, `notebooks/<notebook-id>/notebook.json.zst`, and `assets/`.
- After Zstandard decompression, notebook JSON uses the version 2 model described by `apps/docs/public/schemas/folio-notebook-v2.schema.json`.
- Library index uses the version 1 schema in `apps/docs/public/schemas/folio-library-v1.schema.json` and preserves folders and the template selection list.
- Asset paths inside JSON are relative archive paths. They never contain device-private absolute paths.
- The importer continues to accept legacy ZIP backups that contain only `notebook.json` and `assets/`.

JSON is compressed with Zstandard level 3 inside standard ZIP entries. Zstandard is specified in [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html), and the ZIP container remains easy to list/extract with common desktop tools; reading notebook data requires Zstandard decompression before JSON parsing. Known already-compressed media (for example JPEG, PNG, WebP, MP3, MP4, and PDF) is stored without recompressing it. Existing legacy ZIP archives with plain `notebook.json` and `assets/` remain importable. The package itself is not encrypted; a password puts a sealed file around it (below).

The JSON schemas document the current portable contract. Format changes must add a new schema/version and an explicit import migration; do not reuse SQLite's schema version as a portable-format version. The importer tolerates additional JSON properties, but this version does not preserve unknown properties when importing and re-exporting.

The app can import either a single-notebook archive or a full-library archive. Importing a library backup merges it as fresh copies with new notebook, page, stroke, text, image, attachment, and folder IDs; it keeps the existing library intact.


## Size limits

Folio writes and reads notebook JSON one page at a time, and `library.json` one reader book or annotation at a time. A notebook's archive may hold up to 2 GiB of uncompressed JSON and assets, a library's up to 16 GiB (2 GiB up to version 1.0.66, which refuses to restore a larger one); one page up to 128 MiB; a notebook's fields without its pages, and `library.json` without its reader annotations, up to 32 MiB each; one reader annotation up to 16 Mi characters and one reader book's own fields up to 4 Mi; each asset up to 128 MiB; and 20,000 entries. Reader annotations count only towards the 16 GiB total.

A PDF whose pages the person put in another order has `pageOrder` in `library.json`, the page numbers of the file (from 0) in the order they are shown. Older versions ignore it and show the order of the file.

The layout is the same as before. Folio 1.0.24 and earlier refuse archives whose notebook JSON and `library.json` together exceed 32 MiB, so those restore only on 1.0.25 or later.

## Object transforms and stacking order

Images, text boxes and blocks (tables, sticky notes) may carry `rotation` (degrees), `flipX`, `flipY` and `z`. Within a layer they are drawn from low to high `z`; ink is drawn at the fixed level 2, so objects with `z < 2` sit under the writing and objects with `z >= 2` cover it. Missing values keep the original order: images 0, blocks 1, text 3. Older readers ignore these properties.

## Text fonts

A notebook imported from a landscape document has wide pages: `pageAspect` (page height / width, 0.25–1) gives every page that shape, and stroke, text and image coordinates are fractions of it as usual. It is written only for such notebooks; a reader that doesn't know it shows the pages in its normal portrait shape, stretching their content.

A notebook with a cover has `cover` (`sage`, `blue`, `lavender`, `rose`, `peach`, `sand`, `#RRGGBB`, or `art:<id>` for one of Folio's drawings) or, for a picture of the person's own, `coverPicture` with a `path` like any other asset. Both are written only when set; older versions of Folio ignore them and drop them when they save the notebook.

A page may have a colour: `paperColor`, `beige`, `dark` or a custom `#RRGGBB` (six hex digits, any case, written upper case), written only when set (absent means white). Any other value reads as white. A reader that doesn't know a value, including older Folio, shows the page white and drops the field when it saves the note.

A text box names a built-in `font` (`Sans`, `Serif` or `Mono`) and may also carry `fonts`: a list of `{"path": "assets/…"}` font files (`.ttf`/`.otf`), primary face first, then fallbacks for characters it lacks. Word and PowerPoint imports use it so text keeps the document's fonts and line breaks. The files travel in the archive like images and are remapped on import. On the device they live in the app's media folder, shared between notebooks. A file that is missing when a notebook is read is dropped, and the text draws with `font`; older readers ignore `fonts` and do the same.

## Legacy `.knotes` archives

Before the rename, archives were written as `.knotes` with the format ID `application/vnd.knotes.archive+zip` and schema IDs `urn:knotes:schema:…`. The content is identical. Folio imports them through the same path (`FolioFormat.archiveFormats` accepts both IDs), and the smart backup folder still lists and prunes `Knotes-Backup-*.knotes` files. Their schemas are kept in `apps/docs/public/schemas/legacy/`.

## Vector shapes and erasing

The existing notebook v2 `engine`, `filled` and `points` properties also represent drawing-tool output. `shape-v1` uses a constant-width vector outline, optionally filled. For 3D solids (cube, cuboid, pyramid, prism, cone, cylinder, frustum, sphere, hemisphere) each point's `pressure` is a code for the segment that reaches it: `1` visible edge, `0.5` hidden edge drawn dashed, `0` pen lift, `0.25` a silhouette point that only shapes the fill. Other shapes keep `1` everywhere. `fill-cut-v1` represents the remaining solid area after vector subtraction: closed contours retain their winding and are connected with zero-area bridges. It is rendered as fill only, keeping erased holes visible in the editor, thumbnails, PNG and PDF. These identifiers add rendering semantics to the existing extensible engine field; no SQLite migration or additional JSON property is needed.

Current Folio preserves those vectors through backup/import and selection transformations. Older builds may not reproduce the appearance of new engine identifiers exactly. PDF and PNG are the interoperable visual exports for other applications; `.folio` preserves editable Folio data.

## Recordings as text

An attachment may carry `transcript`, the words of a recording as plain text, one sentence or passage per line. It is written only when set; older readers ignore it and drop it when they save.

## Protected files

A library backup with a password is a *sealed* file around the ordinary archive (`SealedBackup.kt`). It is not a ZIP; it starts with:

| Bytes | Content |
|---|---|
| 8 | `FOLIOSEA` |
| 1 | Version, `1` |
| 4 | PBKDF2 rounds (600,000 now) |
| 16 | Password salt |
| 16 | File salt |
| 16 | Check value, which tells a wrong password from a damaged file |

The archive follows in pieces of 64 KiB, each AES-256-GCM with a 16-byte tag. PBKDF2 (HMAC-SHA256) makes a master key from the password and its salt, and the file salt gives every file a key of its own. A piece's number and whether it is the last one are part of its nonce, and the header is authenticated with every piece, so pieces cannot be changed, moved, repeated or left out unnoticed.

The file name, size and date stay visible. There is no recovery without the password. A sealed file counts as a backup only after it was opened again and compared with the archive.
