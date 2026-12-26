# Folio icon pack

92 icons for the library, the editor and the reader. The app draws them from `FolioIcons` (`shared/.../FolioIcons.kt`): change an icon here and there together.

- `svg/`: one file per icon, 24 x 24, using `currentColor`.
- `icons.json`: the same icons as data. `path` is a stroked path, ready for an `InkIcon` entry. `dot` is a filled circle (`[cx, cy, r]`).

## Drawing rules

- 24 unit grid, one stroke of 1.75 with round caps and joins.
- One filled dot, taken from the F in the logo, marks where the pen touches down. Radius 1.6 by default.
- Plain signs (plus, close, check, arrows down and right, flip and a few more) have no dot.
- The line takes the text colour. The dot takes the same colour, or sage when the icon is selected.
