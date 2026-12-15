package com.allient.folio.spatial

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RTreeTest {
    private data class Item(val id: Int, val minX: Float, val minY: Float, val maxX: Float, val maxY: Float)

    private object ItemBox : BoxOf<Item> {
        override fun minX(item: Item) = item.minX
        override fun minY(item: Item) = item.minY
        override fun maxX(item: Item) = item.maxX
        override fun maxY(item: Item) = item.maxY
    }

    private fun items(count: Int, seed: Int, firstId: Int = 0, maxSize: Float = 20f): List<Item> {
        val random = Random(seed)
        return List(count) { i ->
            val x = random.nextFloat() * 1000f; val y = random.nextFloat() * 1000f
            Item(firstId + i, x, y, x + random.nextFloat() * maxSize, y + random.nextFloat() * maxSize)
        }
    }

    private fun linear(items: Collection<Item>, minX: Float, minY: Float, maxX: Float, maxY: Float) =
        items.filter { it.minX <= maxX && it.minY <= maxY && it.maxX >= minX && it.maxY >= minY }.map { it.id }.toSet()

    /** Many random queries, small and large, give exactly what a scan of every item gives. */
    private fun assertMatchesScan(tree: RTree<Item>, expected: Collection<Item>, seed: Int) {
        val random = Random(seed)
        assertEquals(expected.size, tree.size)
        assertEquals(expected.map { it.id }.toSet(), tree.all().map { it.id }.toSet())
        assertEquals(expected.size, tree.all().size, "no item is held twice")
        repeat(300) {
            val x = random.nextFloat() * 1100f - 50f; val y = random.nextFloat() * 1100f - 50f
            val size = if (it % 10 == 0) 600f else random.nextFloat() * 60f
            val want = linear(expected, x, y, x + size, y + size)
            val found = tree.search(x, y, x + size, y + size)
            assertEquals(want, found.map { item -> item.id }.toSet())
            assertEquals(want.size, found.size, "no duplicates in a search")
            assertEquals(want.isNotEmpty(), tree.collides(x, y, x + size, y + size))
        }
    }

    @Test
    fun insertedItemsAreFoundLikeAScan() {
        val tree = RTree(ItemBox)
        val data = items(2000, 1)
        data.forEach(tree::insert)
        assertMatchesScan(tree, data, 2)
    }

    @Test
    fun bulkLoadedItemsAreFoundLikeAScan() {
        val tree = RTree(ItemBox)
        // Over 600 items in one range runs quickselect's sampling step.
        val data = items(10_000, 3)
        tree.load(data)
        assertMatchesScan(tree, data, 4)
    }

    @Test
    fun loadingIntoATreeThatAlreadyHasItemsKeepsThemAll() {
        val first = items(500, 5)
        val bigger = items(5000, 6, firstId = 500)
        val tree = RTree(ItemBox)
        tree.load(first)
        tree.load(bigger) // a taller tree swaps in and takes the old one
        val few = items(3, 7, firstId = 6000)
        tree.load(few) // fewer than the minimum fill: inserted one by one
        val same = items(500, 8, firstId = 7000)
        tree.load(same) // same height: the root is split
        assertMatchesScan(tree, first + bigger + few + same, 9)
    }

    @Test
    fun removedItemsAreGoneAndTheRestStay() {
        val data = items(3000, 10)
        val tree = RTree(ItemBox).apply { load(data) }
        val random = Random(11)
        val removed = data.shuffled(random).take(2000).toSet()
        removed.forEach { assertTrue(tree.remove(it)) }
        assertMatchesScan(tree, data - removed, 12)
        assertFalse(tree.remove(removed.first()), "an item already removed is not found again")
        (data - removed).forEach { assertTrue(tree.remove(it)) }
        assertTrue(tree.isEmpty())
        assertTrue(tree.search(-1e6f, -1e6f, 1e6f, 1e6f).isEmpty())
        // An emptied tree takes items again.
        tree.insert(data[0])
        assertEquals(listOf(data[0]), tree.search(data[0].minX, data[0].minY, data[0].minX, data[0].minY))
    }

    @Test
    fun insertsAndRemovesMixedWithLoads() {
        val tree = RTree(ItemBox, maxEntries = 4)
        val alive = LinkedHashSet<Item>()
        val random = Random(13)
        var nextId = 0
        repeat(40) { round ->
            if (round % 7 == 0) items(200, 100 + round, nextId).also { nextId += 200; tree.load(it); alive += it }
            items(30, 200 + round, nextId).also { nextId += 30; it.forEach(tree::insert); alive += it }
            alive.shuffled(random).take(25).forEach { assertTrue(tree.remove(it)); alive -= it }
        }
        assertMatchesScan(tree, alive, 14)
    }

    @Test
    fun touchingEdgesAndPointsCount() {
        val tree = RTree(ItemBox)
        val point = Item(1, 5f, 5f, 5f, 5f)
        val square = Item(2, 0f, 0f, 2f, 2f)
        tree.insert(point); tree.insert(square)
        assertEquals(setOf(1), tree.search(5f, 5f, 5f, 5f).map { it.id }.toSet())
        assertEquals(setOf(2), tree.search(2f, 2f, 3f, 3f).map { it.id }.toSet(), "a shared corner meets")
        assertTrue(tree.search(2.01f, 2.01f, 4.99f, 4.99f).isEmpty())
    }

    @Test
    fun removeUsesTheGivenSameness() {
        class Stroke(val box: Item)
        val boxOf = object : BoxOf<Stroke> {
            override fun minX(item: Stroke) = item.box.minX
            override fun minY(item: Stroke) = item.box.minY
            override fun maxX(item: Stroke) = item.box.maxX
            override fun maxY(item: Stroke) = item.box.maxY
        }
        val box = Item(0, 1f, 1f, 2f, 2f)
        val a = Stroke(box); val b = Stroke(box)
        val tree = RTree(boxOf, same = { x, y -> x === y })
        tree.insert(a); tree.insert(b)
        assertTrue(tree.remove(b))
        assertEquals(listOf(a), tree.all())
        assertFalse(tree.remove(Stroke(box)), "an equal-looking but different item is not removed")
    }

    @Test
    fun clearEmptiesTheTree() {
        val tree = RTree(ItemBox).apply { load(items(100, 15)) }
        tree.clear()
        assertTrue(tree.isEmpty())
        assertTrue(tree.all().isEmpty())
        assertFalse(tree.collides(-1e6f, -1e6f, 1e6f, 1e6f))
    }
}
