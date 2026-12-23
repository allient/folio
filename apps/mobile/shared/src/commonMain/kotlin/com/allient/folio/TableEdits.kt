package com.allient.folio

fun equalFractions(count: Int) = List(count.coerceAtLeast(1)) { 1f / count.coerceAtLeast(1) }

/** Grow or shrink a list of fractions (summing to 1) to [count], keeping existing proportions. */
fun resizeFractions(old: List<Float>, count: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }
    val target = count.coerceIn(1, 20)
    if (target == current.size) return current
    return if (target > current.size) {
        val added = target - current.size
        current.map { it * (target - added) / target } + List(added) { 1f / target }
    } else current.take(target).let { kept -> val sum = kept.sum().coerceAtLeast(.001f); kept.map { it / sum } }
}

// --- Table structure: insert/delete rows and columns, merge cells. Merges are [firstRow, firstColumn, lastRow, lastColumn]. ---
private fun insertFraction(old: List<Float>, index: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }; val n = current.size + 1
    return current.map { it * (n - 1) / n }.toMutableList().also { it.add(index.coerceIn(0, current.size), 1f / n) }
}
private fun deleteFraction(old: List<Float>, index: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }
    if (current.size <= 1) return current
    return current.filterIndexed { i, _ -> i != index }.let { kept -> val sum = kept.sum().coerceAtLeast(.001f); kept.map { it / sum } }
}
private fun List<List<Int>>.cleaned() = filter { (r0, c0, r1, c1) -> r1 > r0 || c1 > c0 }

/** Insert a row so it becomes row [index] (0 = above the first row, rows.size = after the last). */
fun InkBlock.insertRow(index: Int): InkBlock = copy(rows = insertFraction(rows, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index <= r0 -> listOf(r0 + 1, c0, r1 + 1, c1); index <= r1 -> listOf(r0, c0, r1 + 1, c1); else -> listOf(r0, c0, r1, c1) } })
fun InkBlock.insertColumn(index: Int): InkBlock = copy(columns = insertFraction(columns, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index <= c0 -> listOf(r0, c0 + 1, r1, c1 + 1); index <= c1 -> listOf(r0, c0, r1, c1 + 1); else -> listOf(r0, c0, r1, c1) } })
fun InkBlock.deleteRow(index: Int): InkBlock = if (rows.size <= 1) this else copy(rows = deleteFraction(rows, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index < r0 -> listOf(r0 - 1, c0, r1 - 1, c1); index <= r1 -> listOf(r0, c0, r1 - 1, c1); else -> listOf(r0, c0, r1, c1) } }.filter { it[2] >= it[0] }.cleaned())
fun InkBlock.deleteColumn(index: Int): InkBlock = if (columns.size <= 1) this else copy(columns = deleteFraction(columns, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index < c0 -> listOf(r0, c0 - 1, r1, c1 - 1); index <= c1 -> listOf(r0, c0, r1, c1 - 1); else -> listOf(r0, c0, r1, c1) } }.filter { it[3] >= it[1] }.cleaned())

/** Grow a cell range until it no longer cuts through a merged range. */
fun InkBlock.expandToMerges(range: List<Int>): List<Int> {
    var r0 = minOf(range[0], range[2]); var c0 = minOf(range[1], range[3]); var r1 = maxOf(range[0], range[2]); var c1 = maxOf(range[1], range[3])
    var changed = true
    while (changed) {
        changed = false
        for ((mr0, mc0, mr1, mc1) in merges) if (mr0 <= r1 && mr1 >= r0 && mc0 <= c1 && mc1 >= c0 && (mr0 < r0 || mr1 > r1 || mc0 < c0 || mc1 > c1)) {
            r0 = minOf(r0, mr0); r1 = maxOf(r1, mr1); c0 = minOf(c0, mc0); c1 = maxOf(c1, mc1); changed = true
        }
    }
    return listOf(r0, c0, r1, c1)
}
fun InkBlock.mergeRange(range: List<Int>): InkBlock {
    val area = expandToMerges(range)
    if (area[2] == area[0] && area[3] == area[1]) return this
    val kept = merges.filterNot { (r0, c0, r1, c1) -> r0 >= area[0] && r1 <= area[2] && c0 >= area[1] && c1 <= area[3] }
    return copy(merges = kept + listOf(area))
}
fun InkBlock.mergeContaining(row: Int, column: Int): List<Int>? = merges.firstOrNull { (r0, c0, r1, c1) -> row in r0..r1 && column in c0..c1 }
fun InkBlock.unmerge(row: Int, column: Int): InkBlock = copy(merges = merges.filterNot { it == mergeContaining(row, column) })
