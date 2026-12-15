/*
 * A Kotlin port of quickselect 3 (https://github.com/mourner/quickselect), used by RTree's bulk loading.
 *
 * ISC License
 *
 * Copyright (c) 2024, Vladimir Agafonkin
 *
 * Permission to use, copy, modify, and/or distribute this software for any purpose with or without fee is hereby
 * granted, provided that the above copyright notice and this permission notice appear in all copies.
 *
 * THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO THIS SOFTWARE INCLUDING ALL
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT,
 * INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN
 * AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR
 * PERFORMANCE OF THIS SOFTWARE.
 */
package com.allient.folio.spatial

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Rearranges [list] between [left] and [right] (inclusive) so the items up to [k] are the smallest and the item at [k]
 * is the one a full sort would put there (Floyd–Rivest selection).
 */
internal fun <E> quickselect(list: MutableList<E>, k: Int, left: Int, right: Int, order: Comparator<in E>) {
    var lo = left
    var hi = right
    while (hi > lo) {
        if (hi - lo > 600) {
            val n = (hi - lo + 1).toDouble()
            val m = (k - lo + 1).toDouble()
            val z = ln(n)
            val s = .5 * exp(2 * z / 3)
            val sd = .5 * sqrt(z * s * (n - s) / n) * (if (m - n / 2 < 0) -1 else 1)
            val newLo = max(lo, floor(k - m * s / n + sd).toInt())
            val newHi = min(hi, floor(k + (n - m) * s / n + sd).toInt())
            quickselect(list, k, newLo, newHi, order)
        }
        val pivot = list[k]
        var i = lo
        var j = hi
        swap(list, lo, k)
        if (order.compare(list[hi], pivot) > 0) swap(list, lo, hi)
        while (i < j) {
            swap(list, i, j)
            i++
            j--
            while (order.compare(list[i], pivot) < 0) i++
            while (order.compare(list[j], pivot) > 0) j--
        }
        if (order.compare(list[lo], pivot) == 0) swap(list, lo, j)
        else {
            j++
            swap(list, j, hi)
        }
        if (j <= k) lo = j + 1
        if (k <= j) hi = j - 1
    }
}

/**
 * Arranges [list] between [left] and [right] in groups of [n] items: the groups are in order between each other, the
 * items inside a group are not.
 */
internal fun <E> multiSelect(list: MutableList<E>, left: Int, right: Int, n: Int, order: Comparator<in E>) {
    val stack = ArrayList<Int>()
    stack.add(left); stack.add(right)
    while (stack.isNotEmpty()) {
        val hi = stack.removeAt(stack.lastIndex)
        val lo = stack.removeAt(stack.lastIndex)
        if (hi - lo <= n) continue
        val mid = lo + ceilDiv(hi - lo, 2 * n) * n
        quickselect(list, mid, lo, hi, order)
        stack.add(lo); stack.add(mid); stack.add(mid); stack.add(hi)
    }
}

/** `ceil(a / b)` for positive integers, as RBush's `Math.ceil((right - left) / n / 2)`. */
private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

private fun <E> swap(list: MutableList<E>, i: Int, j: Int) {
    val item = list[i]
    list[i] = list[j]
    list[j] = item
}
