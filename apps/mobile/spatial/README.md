# spatial

A small Kotlin Multiplatform library (Android and iOS targets, no dependencies) with a dynamic R-tree for 2D boxes: "which items are near this point or inside this box" without looking at every item. Nothing in it knows about Folio.

It is a port of [RBush](https://github.com/mourner/rbush) 4 (MIT, Volodymyr Agafonkin), the index tldraw uses, with [quickselect](https://github.com/mourner/quickselect) (ISC) for bulk loading. The licence notices are at the top of the two source files.

```kotlin
val tree = RTree(object : BoxOf<Shape> {
    override fun minX(item: Shape) = item.left
    override fun minY(item: Shape) = item.top
    override fun maxX(item: Shape) = item.right
    override fun maxY(item: Shape) = item.bottom
})
tree.load(shapes)                 // bulk load (OMT): much faster than inserting one by one
tree.insert(shape); tree.remove(shape)
val hits = tree.search(left, top, right, bottom)
val any = tree.collides(left, top, right, bottom)
```

- An item's box is read once, when it is added, and kept in the tree (and read again by `remove`). It must not change while the item is in the tree: remove it, change it, insert it again.
- `same` decides which item `remove` takes out; the default is `==`. Pass `{ a, b -> a === b }` for items compared by identity.
- Not thread-safe. Build a tree on a worker and hand it over, or use it from one thread.
- `maxEntries` (default 9) is the node size; RBush's default works well for tens of thousands of items.

Tests: `./gradlew :spatial:testAndroidHostTest` (every operation checked against a linear scan).

In Folio, `androidApp/StrokeIndex.kt` keeps a page's strokes in one; see `docs/investigations/heavy-page-anr.md`.
