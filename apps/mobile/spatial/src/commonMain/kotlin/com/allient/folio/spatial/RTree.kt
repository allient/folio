/*
 * A Kotlin port of RBush 4 (https://github.com/mourner/rbush).
 *
 * MIT License
 *
 * Copyright (c) 2024 Volodymyr Agafonkin
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 * documentation files (the "Software"), to deal in the Software without restriction, including without limitation
 * the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or substantial portions of
 * the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO
 * THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT,
 * TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
@file:Suppress("UNCHECKED_CAST")

package com.allient.folio.spatial

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Reads the box of an item kept in an [RTree]: once when the item is added (the tree keeps it) and again by [RTree.remove].
 * An item's box must not change while the item is in the tree.
 */
interface BoxOf<in T> {
    fun minX(item: T): Float
    fun minY(item: T): Float
    fun maxX(item: T): Float
    fun maxY(item: T): Float
}

/**
 * An R-tree for rectangles in the plane: finds the items whose boxes meet a query box in O(log n) on average instead of
 * looking at every item. Items are added one at a time ([insert], R*-style splits) or in bulk ([load], OMT packing,
 * much faster for many items at once). Boxes are closed: touching edges count as meeting.
 *
 * Not thread-safe: use one tree from one thread at a time.
 *
 * @param boxOf how to read an item's box.
 * @param maxEntries the most children a node holds (at least 4); nodes are kept at least 40 % full.
 * @param same how [remove] recognises the item to take out; equality by default. Pass `{ a, b -> a === b }` when
 * items are large values that are compared by identity.
 */
class RTree<T : Any>(
    private val boxOf: BoxOf<T>,
    maxEntries: Int = 9,
    private val same: (T, T) -> Boolean = { a, b -> a == b },
) {
    private open class Box {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
    }

    /** An item with its box, read once when it is added: comparing boxes never calls [boxOf] again. */
    private class Entry<T>(val item: T) : Box()

    /** A node's children are entries when it is a leaf, other nodes otherwise. */
    private class Node(val children: ArrayList<Box>, var height: Int = 1, var leaf: Boolean = true) : Box()

    private val maxEntries = max(4, maxEntries)
    private val minEntries = max(2, ceil(this.maxEntries * .4).toInt())
    private var root = Node(ArrayList())

    /** How many items the tree holds. */
    var size: Int = 0
        private set

    fun isEmpty(): Boolean = size == 0

    /** Every item in the tree, in no particular order. */
    fun all(): List<T> = collectAll(root, ArrayList())

    /** Adds the items whose boxes meet the query box to [into] and returns it. */
    fun search(minX: Float, minY: Float, maxX: Float, maxY: Float, into: MutableList<T> = ArrayList()): MutableList<T> {
        var node: Node? = root
        if (!intersects(minX, minY, maxX, maxY, root)) return into
        val stack = ArrayList<Node>()
        while (node != null) {
            val leaf = node.leaf
            for (child in node.children) {
                if (!intersects(minX, minY, maxX, maxY, child)) continue
                when {
                    leaf -> into.add((child as Entry<T>).item)
                    contains(minX, minY, maxX, maxY, child) -> collectAll(child as Node, into)
                    else -> stack.add(child as Node)
                }
            }
            node = if (stack.isEmpty()) null else stack.removeAt(stack.lastIndex)
        }
        return into
    }

    /** Whether any item's box meets the query box; cheaper than [search] when the items themselves are not needed. */
    fun collides(minX: Float, minY: Float, maxX: Float, maxY: Float): Boolean {
        var node: Node? = root
        if (!intersects(minX, minY, maxX, maxY, root)) return false
        val stack = ArrayList<Node>()
        while (node != null) {
            val leaf = node.leaf
            for (child in node.children) {
                if (!intersects(minX, minY, maxX, maxY, child)) continue
                if (leaf || contains(minX, minY, maxX, maxY, child)) return true
                stack.add(child as Node)
            }
            node = if (stack.isEmpty()) null else stack.removeAt(stack.lastIndex)
        }
        return false
    }

    /** Adds many items at once. Building a tree this way is several times faster than inserting them one by one. */
    fun load(items: Collection<T>) {
        if (items.isEmpty()) return
        if (items.size < minEntries) {
            items.forEach(::insert)
            return
        }
        val data = ArrayList<Box>(items.size)
        for (item in items) data.add(entryOf(item))
        var node = build(data, 0, data.size - 1, 0)
        size += items.size
        when {
            root.children.isEmpty() -> root = node
            root.height == node.height -> splitRoot(root, node)
            else -> {
                if (root.height < node.height) { val bigger = node; node = root; root = bigger }
                // The smaller tree goes into the bigger one at the level where its root fits.
                insertAt(node, root.height - node.height - 1)
            }
        }
    }

    fun insert(item: T) {
        insertAt(entryOf(item), root.height - 1)
        size++
    }

    /** Removes one item recognised by `same`; its box must be the one it was added with. Returns whether it was found. */
    fun remove(item: T): Boolean {
        val minX = boxOf.minX(item); val minY = boxOf.minY(item); val maxX = boxOf.maxX(item); val maxY = boxOf.maxY(item)
        var node: Node? = root
        val path = ArrayList<Node>()
        val indexes = ArrayList<Int>()
        var i = 0
        var parent: Node? = null
        var goingUp = false
        // Depth-first walk of the nodes whose boxes contain the item's box.
        while (node != null || path.isNotEmpty()) {
            if (node == null) {
                node = path.removeAt(path.lastIndex)
                parent = path.lastOrNull()
                i = indexes.removeAt(indexes.lastIndex)
                goingUp = true
            }
            if (node.leaf) {
                val index = node.children.indexOfFirst { same(item, (it as Entry<T>).item) }
                if (index != -1) {
                    node.children.removeAt(index)
                    path.add(node)
                    condense(path)
                    size--
                    return true
                }
            }
            if (!goingUp && !node.leaf && contains(node.minX, node.minY, node.maxX, node.maxY, minX, minY, maxX, maxY)) {
                path.add(node); indexes.add(i)
                i = 0
                parent = node
                node = node.children[0] as Node
            } else if (parent != null) {
                i++
                node = parent.children.getOrNull(i) as Node?
                goingUp = false
            } else node = null
        }
        return false
    }

    fun clear() {
        root = Node(ArrayList())
        size = 0
    }

    private fun collectAll(start: Node, into: MutableList<T>): MutableList<T> {
        val stack = ArrayList<Node>()
        var node: Node? = start
        while (node != null) {
            if (node.leaf) for (child in node.children) into.add((child as Entry<T>).item)
            else for (child in node.children) stack.add(child as Node)
            node = if (stack.isEmpty()) null else stack.removeAt(stack.lastIndex)
        }
        return into
    }

    private fun build(items: ArrayList<Box>, left: Int, right: Int, targetHeight: Int): Node {
        val n = right - left + 1
        var m = maxEntries
        if (n <= m) {
            // Reached the leaf level.
            return Node(ArrayList(items.subList(left, right + 1))).also(::calcBox)
        }
        var height = targetHeight
        if (height == 0) {
            // The height of the packed tree, and the number of root entries that fills it best.
            height = ceil(ln(n.toDouble()) / ln(m.toDouble())).toInt()
            m = ceil(n / m.toDouble().pow(height - 1)).toInt()
        }
        val node = Node(ArrayList(), height, leaf = false)
        // Split the items into m tiles that are roughly square.
        val n2 = ceil(n / m.toDouble()).toInt()
        val n1 = n2 * ceil(sqrt(m.toDouble())).toInt()
        multiSelect(items, left, right, n1, byMinX)
        var i = left
        while (i <= right) {
            val right2 = min(i + n1 - 1, right)
            multiSelect(items, i, right2, n2, byMinY)
            var j = i
            while (j <= right2) {
                val right3 = min(j + n2 - 1, right2)
                node.children.add(build(items, j, right3, height - 1))
                j += n2
            }
            i += n1
        }
        calcBox(node)
        return node
    }

    private fun chooseSubtree(minX: Float, minY: Float, maxX: Float, maxY: Float, start: Node, level: Int, path: MutableList<Node>): Node {
        var node = start
        while (true) {
            path.add(node)
            if (node.leaf || path.size - 1 == level) break
            var minArea = Float.POSITIVE_INFINITY
            var minEnlargement = Float.POSITIVE_INFINITY
            var target: Box? = null
            for (child in node.children) {
                val area = area(child.minX, child.minY, child.maxX, child.maxY)
                val enlargement = (max(child.maxX, maxX) - min(child.minX, minX)) * (max(child.maxY, maxY) - min(child.minY, minY)) - area
                // The child that grows least, then the smaller one.
                if (enlargement < minEnlargement) {
                    minEnlargement = enlargement
                    minArea = if (area < minArea) area else minArea
                    target = child
                } else if (enlargement == minEnlargement && area < minArea) {
                    minArea = area
                    target = child
                }
            }
            node = (target ?: node.children[0]) as Node
        }
        return node
    }

    /** Puts an entry or, for [load], a whole subtree at [level]. */
    private fun insertAt(item: Box, level: Int) {
        val minX = item.minX; val minY = item.minY; val maxX = item.maxX; val maxY = item.maxY
        val path = ArrayList<Node>()
        // The best node for the item, keeping every node on the way to it.
        val node = chooseSubtree(minX, minY, maxX, maxY, root, level, path)
        node.children.add(item)
        extend(node, minX, minY, maxX, maxY)
        // Split overflowing nodes, upwards as long as needed.
        var at = level
        while (at >= 0 && path[at].children.size > maxEntries) {
            split(path, at)
            at--
        }
        for (k in at downTo 0) extend(path[k], minX, minY, maxX, maxY)
    }

    private fun split(path: List<Node>, level: Int) {
        val node = path[level]
        val count = node.children.size
        chooseSplitAxis(node, minEntries, count)
        val splitIndex = chooseSplitIndex(node, minEntries, count)
        val tail = node.children.subList(splitIndex, count)
        val newNode = Node(ArrayList(tail), node.height, node.leaf)
        tail.clear()
        calcBox(node)
        calcBox(newNode)
        if (level > 0) path[level - 1].children.add(newNode) else splitRoot(node, newNode)
    }

    private fun splitRoot(node: Node, newNode: Node) {
        root = Node(arrayListOf(node, newNode), node.height + 1, leaf = false).also(::calcBox)
    }

    private fun chooseSplitIndex(node: Node, m: Int, count: Int): Int {
        var index: Int? = null
        var minOverlap = Float.POSITIVE_INFINITY
        var minArea = Float.POSITIVE_INFINITY
        for (i in m..count - m) {
            val box1 = distBox(node, 0, i)
            val box2 = distBox(node, i, count)
            val overlap = max(0f, min(box1.maxX, box2.maxX) - max(box1.minX, box2.minX)) *
                max(0f, min(box1.maxY, box2.maxY) - max(box1.minY, box2.minY))
            val area = area(box1.minX, box1.minY, box1.maxX, box1.maxY) + area(box2.minX, box2.minY, box2.maxX, box2.maxY)
            // The split with the least overlap, then the least area.
            if (overlap < minOverlap) {
                minOverlap = overlap
                index = i
                minArea = if (area < minArea) area else minArea
            } else if (overlap == minOverlap && area < minArea) {
                minArea = area
                index = i
            }
        }
        return index ?: (count - m)
    }

    /** Sorts the node's children along the axis that splits it best. */
    private fun chooseSplitAxis(node: Node, m: Int, count: Int) {
        val xMargin = allDistMargin(node, m, count, byMinX)
        val yMargin = allDistMargin(node, m, count, byMinY)
        // Sorted by minY already, unless x splits better.
        if (xMargin < yMargin) node.children.sortWith(byMinX)
    }

    /** The total margin of every split that leaves at least [m] children on each side. */
    private fun allDistMargin(node: Node, m: Int, count: Int, order: Comparator<Box>): Float {
        node.children.sortWith(order)
        val leftBox = distBox(node, 0, m)
        val rightBox = distBox(node, count - m, count)
        var margin = margin(leftBox) + margin(rightBox)
        for (i in m until count - m) {
            val child = node.children[i]
            extend(leftBox, child.minX, child.minY, child.maxX, child.maxY)
            margin += margin(leftBox)
        }
        for (i in count - m - 1 downTo m) {
            val child = node.children[i]
            extend(rightBox, child.minX, child.minY, child.maxX, child.maxY)
            margin += margin(rightBox)
        }
        return margin
    }

    /** Drops the nodes a removal emptied and shrinks the boxes on the path. */
    private fun condense(path: List<Node>) {
        for (i in path.indices.reversed()) {
            val node = path[i]
            if (node.children.isNotEmpty()) calcBox(node)
            else if (i > 0) {
                val siblings = path[i - 1].children
                siblings.removeAt(siblings.indexOfFirst { it === node })
            } else root = Node(ArrayList())
        }
    }

    private fun calcBox(node: Node) { distBox(node, 0, node.children.size, node) }

    /** The box around the node's children from [from] to [until] (exclusive). */
    private fun distBox(node: Node, from: Int, until: Int, into: Box = Box()): Box {
        into.minX = Float.POSITIVE_INFINITY; into.minY = Float.POSITIVE_INFINITY
        into.maxX = Float.NEGATIVE_INFINITY; into.maxY = Float.NEGATIVE_INFINITY
        for (i in from until until) {
            val child = node.children[i]
            extend(into, child.minX, child.minY, child.maxX, child.maxY)
        }
        return into
    }

    private fun entryOf(item: T) = Entry(item).also {
        it.minX = boxOf.minX(item); it.minY = boxOf.minY(item); it.maxX = boxOf.maxX(item); it.maxY = boxOf.maxY(item)
    }

    private fun intersects(minX: Float, minY: Float, maxX: Float, maxY: Float, box: Box) =
        box.minX <= maxX && box.minY <= maxY && box.maxX >= minX && box.maxY >= minY

    private fun contains(minX: Float, minY: Float, maxX: Float, maxY: Float, box: Box) =
        contains(minX, minY, maxX, maxY, box.minX, box.minY, box.maxX, box.maxY)

    private val byMinX = Comparator<Box> { a, b -> a.minX.compareTo(b.minX) }
    private val byMinY = Comparator<Box> { a, b -> a.minY.compareTo(b.minY) }

    private companion object {
        fun extend(box: Box, minX: Float, minY: Float, maxX: Float, maxY: Float) {
            box.minX = min(box.minX, minX); box.minY = min(box.minY, minY)
            box.maxX = max(box.maxX, maxX); box.maxY = max(box.maxY, maxY)
        }

        /** Whether the first box contains the second. */
        fun contains(aMinX: Float, aMinY: Float, aMaxX: Float, aMaxY: Float, bMinX: Float, bMinY: Float, bMaxX: Float, bMaxY: Float) =
            aMinX <= bMinX && aMinY <= bMinY && bMaxX <= aMaxX && bMaxY <= aMaxY

        fun area(minX: Float, minY: Float, maxX: Float, maxY: Float) = (maxX - minX) * (maxY - minY)
        fun margin(box: Box) = (box.maxX - box.minX) + (box.maxY - box.minY)
    }
}
