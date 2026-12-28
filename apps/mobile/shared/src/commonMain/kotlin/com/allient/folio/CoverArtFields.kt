package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import com.allient.folio.CoverTools.H
import com.allient.folio.CoverTools.Scatter
import com.allient.folio.CoverTools.W
import com.allient.folio.CoverTools.at
import com.allient.folio.CoverTools.box
import com.allient.folio.CoverTools.c
import com.allient.folio.CoverTools.dot
import com.allient.folio.CoverTools.fill
import com.allient.folio.CoverTools.frame
import com.allient.folio.CoverTools.line
import com.allient.folio.CoverTools.oval
import com.allient.folio.CoverTools.ring
import com.allient.folio.CoverTools.shape
import com.allient.folio.CoverTools.sky
import com.allient.folio.CoverTools.stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The covers of the fields (the same shelves as the paper templates), the line-drawn cats and the second half of the food.
 * Same rules as CoverArt.kt: no printed words, nothing random, an id never changes its drawing.
 */

/** Draws [name] and says so, or returns false when it is no drawing of this file. */
internal fun DrawScope.drawFieldCover(name: String): Boolean {
    when (name) {
        "pineapples" -> pineapples(); "olives" -> olives(); "apples" -> apples(); "breakfast" -> breakfast(); "toast" -> toast(); "snacks" -> snacks()
        "cat-nap" -> catNap(); "cat-read" -> catRead(); "cat-work" -> catWork(); "cat-music" -> catMusic(); "cat-write" -> catWrite(); "cat-coffee" -> catCoffee()
        "books" -> books(); "pencils" -> pencils(); "lightbulb" -> lightbulb()
        "calendar" -> calendar(); "checklist" -> checklist(); "clock" -> clock()
        "nib" -> nib(); "typewriter" -> typewriter(); "letters" -> letters()
        "briefcase" -> briefcase(); "chart" -> chart(); "sticky-wall" -> stickyWall()
        "heartbeat" -> heartbeat(); "stethoscope" -> stethoscope(); "pills" -> pills()
        "swatches" -> swatches(); "bezier" -> bezier(); "wireframe" -> wireframe()
        "braces" -> braces(); "code-lines" -> codeLines(); "branches" -> branches()
        "blueprint" -> blueprint(); "facade" -> facade(); "isometric" -> isometric()
        "blackboard" -> blackboard(); "globe" -> globe(); "abacus" -> abacus()
        "flask" -> flask(); "atom" -> atom(); "helix" -> helix()
        "vinyl" -> vinyl(); "score" -> score(); "piano" -> piano()
        else -> return drawProfessionCover(name)
    }
    return true
}

private val Outline = c(0x24292B)

// ---- Food ----

private fun DrawScope.pineapples() {
    fill(c(0xFFF9EC))
    fun one(x: Float, y: Float, turn: Float) = at(x, y, 1f, turn) {
        for (i in -2..2) at(0f, -8f, 1f, i * 24f) { shape(if (i % 2 == 0) c(0x3F8F5B) else c(0x62AE6E)) { moveTo(-3f, 0f); quadraticTo(-3.5f, -9f, 0f, -15f); quadraticTo(3.5f, -9f, 3f, 0f) } }
        val body = Path().apply { addOval(Rect(-9f, -10f, 9f, 14f)) }
        drawPath(body, c(0xF3BE3C))
        clipPath(body) { for (i in -5..5) { line(c(0xC98A22), i * 5f - 14f, -14f, i * 5f + 14f, 16f, .7f); line(c(0xC98A22), i * 5f + 14f, -14f, i * 5f - 14f, 16f, .7f) } }
    }
    var n = 0; val turns = listOf(-14f, 12f, 24f, -22f, 8f)
    for (row in 0..4) for (column in 0..3) one(6f + column * 34f - if (row % 2 == 0) 0f else 17f, 12f + row * 32f, turns[n++ % 5])
}

private fun DrawScope.olives() {
    fill(c(0xA9BC86)); frame(c(0xF4EFD9), 17f, 9f, 75f, H - 18f, 1.2f, 2f)
    dot(c(0xE9A15B), 55f, 66f, 25f)
    stroke(c(0x5B4A2E), 1.8f) { moveTo(38f, 28f); quadraticTo(52f, 48f, 54f, 74f) }
    fun leaf(x: Float, y: Float, turn: Float, k: Float) = at(x, y, k, turn) { shape(c(0x3C6A47)) { moveTo(0f, 0f); quadraticTo(8f, -9f, 26f, -2f); quadraticTo(12f, 9f, 0f, 0f) }; line(c(0x7FA47A), 2f, 0f, 21f, -1.4f, .6f) }
    leaf(43f, 37f, -32f, 1.1f); leaf(45f, 40f, 158f, .95f); leaf(51f, 54f, -14f, 1.15f); leaf(50f, 53f, 172f, 1f)
    for ((x, y) in listOf(44f to 86f, 64f to 82f)) { line(c(0x5B4A2E), 54f, 73f, x, y - 9f, 1.2f); oval(c(0x6E8B3D), x, y, 8.5f, 11f); oval(c(0x8FAA55), x - 2.6f, y - 3f, 2.6f, 4.6f); dot(c(0xB5443A), x + 1f, y + 9f, 1.8f) }
    box(c(0xF4EFD9), 34f, 116f, 42f, 1.2f, .6f); box(c(0xF4EFD9), 42f, 121f, 26f, 1.2f, .6f)
}

private fun DrawScope.apples() {
    fill(c(0xF6F0E4)); box(c(0x9E2B2B), 0f, 0f, 13f, H)
    fun apple(x: Float, y: Float, k: Float, turn: Float, whole: Boolean) = at(x, y, k, turn) {
        val outline: Path.() -> Unit = { moveTo(0f, -7f); cubicTo(5f, -11f, 13f, -8f, 12f, 1f); cubicTo(11f, 9f, 5f, 13f, 0f, 10.5f); cubicTo(-5f, 13f, -11f, 9f, -12f, 1f); cubicTo(-13f, -8f, -5f, -11f, 0f, -7f) }
        shape(c(0xC93A34), outline)
        if (whole) oval(Color.White.copy(alpha = .35f), -6f, -2f, 1.8f, 3.6f)
        else { at(0f, .6f, .82f) { shape(c(0xFFF7E2), outline) }; oval(c(0x5B3A24), -2f, 1f, 1f, 2f); oval(c(0x5B3A24), 2f, 1f, 1f, 2f) }
        stroke(c(0x5B3A24), 1.2f) { moveTo(0f, -6.5f); quadraticTo(0f, -11f, 2.5f, -13f) }
        shape(c(0x4B8A57)) { moveTo(1f, -10f); quadraticTo(5f, -15f, 11f, -13f); quadraticTo(7f, -8f, 1f, -10f) }
    }
    var n = 0
    for (row in 0..5) for (column in 0..2) { apple(28f + column * 30f + if (row % 2 == 0) 0f else 15f, 14f + row * 24f, .72f, if (n % 2 == 0) -12f else 14f, n % 4 != 3); n++ }
}

/** A plate running off the corner of the cover and a blank card below it. */
private fun DrawScope.plate(back: Long) {
    fill(c(back)); dot(Color.Black.copy(alpha = .10f), 66f, 45f, 43f); dot(c(0xFFFDF8), 65f, 42f, 43f); ring(c(0xDAD4C8), 65f, 42f, 33f, .8f)
}
private fun DrawScope.card(tab: Long) { box(c(0xFFFDF8), 0f, 98f, 78f, H - 98f); box(c(tab), 78f, 108f, 22f, 14f); line(c(0xC9C2B4), 26f, 112f, 66f, 112f, 1f); line(c(0xC9C2B4), 26f, 120f, 56f, 120f, 1f) }

private fun DrawScope.breakfast() {
    plate(0xF2BE3A)
    shape(c(0xFFFFFF)) { moveTo(42f, 46f); cubicTo(36f, 30f, 52f, 20f, 64f, 26f); cubicTo(80f, 20f, 92f, 34f, 84f, 46f); cubicTo(90f, 60f, 74f, 68f, 62f, 62f); cubicTo(52f, 68f, 42f, 60f, 42f, 46f) }
    stroke(c(0xE8E2D6), 1f) { moveTo(42f, 46f); cubicTo(36f, 30f, 52f, 20f, 64f, 26f); cubicTo(80f, 20f, 92f, 34f, 84f, 46f); cubicTo(90f, 60f, 74f, 68f, 62f, 62f); cubicTo(52f, 68f, 42f, 60f, 42f, 46f) }
    dot(c(0xF29A2E), 65f, 44f, 10.5f); dot(c(0xF8B95A), 62f, 41f, 3.4f)
    for ((x, y, turn) in listOf(Triple(40f, 62f, -30f), Triple(48f, 70f, -8f), Triple(34f, 52f, -60f))) at(x, y, 1f, turn) { shape(c(0x4B8A57)) { moveTo(0f, 0f); quadraticTo(-6f, -9f, 0f, -17f); quadraticTo(6f, -9f, 0f, 0f) }; line(c(0x9CC59A), 0f, -2f, 0f, -14f, .6f) }
    for ((x, y) in listOf(82f to 66f, 90f to 58f)) { dot(c(0xD8432F), x, y, 5f); dot(Color.White.copy(alpha = .5f), x - 1.6f, y - 1.6f, 1.2f) }
    card(0x7A4526)
}

private fun DrawScope.toast() {
    plate(0xE2673A)
    at(64f, 43f, 1f, -14f) {
        val slice: Path.() -> Unit = { moveTo(-19f, 20f); lineTo(-19f, -4f); cubicTo(-29f, -10f, -21f, -24f, 0f, -24f); cubicTo(21f, -24f, 29f, -10f, 19f, -4f); lineTo(19f, 20f); quadraticTo(19f, 23f, 16f, 23f); lineTo(-16f, 23f); quadraticTo(-19f, 23f, -19f, 20f) }
        shape(c(0xB9722F), slice); at(0f, 0f, .86f) { shape(c(0xF3D195), slice) }
        shape(c(0xC2487E)) { moveTo(-13f, 6f); cubicTo(-18f, -10f, -4f, -20f, 4f, -13f); cubicTo(16f, -16f, 18f, 2f, 11f, 9f); cubicTo(4f, 18f, -9f, 17f, -13f, 6f) }
        for ((x, y) in listOf(-5f to -5f, 6f to -6f, 1f to 5f, -7f to 6f, 9f to 4f)) { dot(c(0x2C3F73), x, y, 3.4f); dot(c(0x5E74AE), x - 1f, y - 1f, 1.1f) }
    }
    for ((x, y) in listOf(38f to 66f, 92f to 22f, 88f to 66f)) { dot(c(0x2C3F73), x, y, 3.4f); dot(c(0x5E74AE), x - 1f, y - 1f, 1.1f) }
    card(0x5B2A20)
}

private fun DrawScope.snacks() {
    fill(c(0xF3EEE4)); box(c(0xD8432F), 14f, 104f, 86f, 2f); box(c(0xF0BF36), 14f, 108f, 86f, 2f)
    fun face(x: Float, y: Float) { for (s in listOf(-1f, 1f)) { dot(Outline, x + s * 3.6f, y, 1.2f); dot(c(0xE58B6B), x + s * 6.6f, y + 2.6f, 1.4f) }; stroke(Outline, .9f) { moveTo(x - 1.8f, y + 2f); quadraticTo(x, y + 4.4f, x + 1.8f, y + 2f) } }
    fun legs(x: Float, y: Float) { for (s in listOf(-1f, 1f)) { line(Outline, x + s * 4f, y, x + s * 4f, y + 7f, 1f); line(Outline, x + s * 4f, y + 7f, x + s * 6.5f, y + 7f, 1.4f) } }
    for ((i, h) in listOf(18f, 24f, 20f, 26f, 19f).withIndex()) box(if (i % 2 == 0) c(0xF0BF36) else c(0xF6D061), 20f + i * 4f, 66f - h, 3.4f, h, .8f)
    legs(30f, 90f); shape(c(0xD8432F)) { moveTo(18f, 60f); quadraticTo(30f, 68f, 42f, 60f); lineTo(39f, 91f); lineTo(21f, 91f); close() }; face(30f, 76f)
    legs(56f, 88f); shape(c(0xF6D061)) { moveTo(44f, 54f); lineTo(69f, 54f); lineTo(57f, 91f); close() }; box(c(0xC98A4B), 42f, 48f, 29f, 7f, 3.5f)
    for ((x, y) in listOf(50f to 59f, 63f to 60f, 57f to 81f)) dot(c(0xD8432F), x, y, 2.4f); face(56.5f, 68f)
    legs(82f, 90f); line(c(0xE58B6B), 84f, 50f, 88f, 32f, 2f); shape(c(0x7DB8B0)) { moveTo(72f, 56f); lineTo(93f, 56f); lineTo(90f, 91f); lineTo(75f, 91f); close() }; box(c(0xFFFDF8), 70f, 50f, 25f, 6.5f, 2f); face(82.5f, 72f)
}

// ---- The line-drawn cats ----

private const val Nib = 1.35f

/** A white book with a black cloth spine, a table line and a small patch of colour behind the cat. */
private fun DrawScope.lineBook(patch: Long, x: Float = 58f, y: Float = 66f, table: Boolean = true) {
    fill(c(0xFCFAF5)); box(c(0x24292B), 0f, 0f, 14f, H)
    oval(c(patch), x, y, 27f, 24f)
    if (table) line(Outline, 22f, 92f, 94f, 92f, Nib)
    line(c(0xC4BFB4), 24f, 116f, 52f, 116f, .9f); line(c(0xC4BFB4), 24f, 121f, 44f, 121f, .9f)
}

/** The head of the cat around ([x], [y]), 30 units wide: [eyes] "open", "down" (reading) or "shut". */
private fun DrawScope.catHead(x: Float, y: Float, eyes: String, turn: Float = 0f, k: Float = 1f) = at(x, y, k, turn) {
    val head: Path.() -> Unit = { moveTo(-13f, -5f); lineTo(-12.5f, -17f); quadraticTo(-11.5f, -18.4f, -10f, -17.2f); lineTo(-4.5f, -12.2f); quadraticTo(0f, -13f, 4.5f, -12.2f); lineTo(10f, -17.2f); quadraticTo(11.5f, -18.4f, 12.5f, -17f); lineTo(13f, -5f)
        cubicTo(17f, 5f, 9f, 11f, 0f, 11f); cubicTo(-9f, 11f, -17f, 5f, -13f, -5f) }
    shape(Color.White, head); stroke(Outline, Nib, head)
    for (s in listOf(-1f, 1f)) {
        when (eyes) {
            "open" -> dot(Outline, s * 5.6f, -1f, 1.35f)
            "down" -> stroke(Outline, Nib * .85f) { moveTo(s * 5.6f - 2.2f, 0f); quadraticTo(s * 5.6f, -2.4f, s * 5.6f + 2.2f, 0f) }
            else -> stroke(Outline, Nib * .85f) { moveTo(s * 5.6f - 2.2f, -1f); quadraticTo(s * 5.6f, 1.4f, s * 5.6f + 2.2f, -1f) }
        }
        stroke(Outline, Nib * .8f) { moveTo(0f, 3f); quadraticTo(s * .6f, 5.4f, s * 2.8f, 4.6f) }
        line(Outline, s * 10f, 2.6f, s * 17.5f, 1.4f, .7f); line(Outline, s * 10f, 4.8f, s * 17f, 5.6f, .7f)
        oval(c(0xF0A79A), s * 8.6f, 2.8f, 1.9f, 1.2f)
    }
    shape(c(0xE58B7E)) { moveTo(-1.5f, 1.6f); lineTo(1.5f, 1.6f); lineTo(0f, 3.4f) }
}

/** The body behind the table, and a tail to the right of it. */
private fun DrawScope.catBody(x: Float) {
    val body: Path.() -> Unit = { moveTo(x - 14f, 92f); cubicTo(x - 15f, 76f, x - 9f, 68f, x, 68f); cubicTo(x + 9f, 68f, x + 15f, 76f, x + 14f, 92f) }
    stroke(Outline, Nib) { moveTo(x + 14f, 88f); cubicTo(x + 26f, 90f, x + 30f, 78f, x + 23f, 74f) }
    shape(Color.White, body); stroke(Outline, Nib, body)
}

private fun DrawScope.catNap() {
    lineBook(0xF6DDB4)
    val body: Path.() -> Unit = { moveTo(36f, 92f); cubicTo(36f, 70f, 56f, 62f, 70f, 66f); cubicTo(86f, 70f, 90f, 84f, 84f, 92f) }
    shape(Color.White, body); stroke(Outline, Nib, body)
    stroke(Outline, Nib) { moveTo(84f, 91.5f); cubicTo(72f, 93f, 62f, 90f, 60f, 84f) }
    for (i in 0..2) stroke(Outline, .9f) { moveTo(66f + i * 5f, 66f + i * 1.8f); quadraticTo(66.5f + i * 5f, 70f + i * 1.8f, 64.5f + i * 5f, 74f + i * 1.5f) }
    catHead(42f, 81f, "shut", -6f)
    for ((x, y, k) in listOf(Triple(56f, 54f, 1f), Triple(63f, 45f, 1.35f), Triple(72f, 34f, 1.7f))) stroke(Outline, Nib * .8f) { moveTo(x, y); lineTo(x + 3.6f * k, y); lineTo(x, y + 4.4f * k); lineTo(x + 3.6f * k, y + 4.4f * k) }
}

private fun DrawScope.catRead() {
    lineBook(0xBFDDCF); catBody(58f); catHead(58f, 60f, "down")
    for (s in listOf(-1f, 1f)) {
        val page: Path.() -> Unit = { moveTo(58f, 95f); quadraticTo(58f + s * 10f, 90f, 58f + s * 21f, 93f); lineTo(58f + s * 19f, 79f); quadraticTo(58f + s * 9f, 76.5f, 58f, 81f); close() }
        shape(c(0x2F7A68), page); stroke(Outline, Nib, page)
        shape(Color.White) { oval2(58f + s * 16.5f, 85f, 3.4f, 2.6f) }; stroke(Outline, Nib * .8f) { oval2(58f + s * 16.5f, 85f, 3.4f, 2.6f) }
    }
    sparkle(86f, 44f, 4f); sparkle(30f, 50f, 3f)
}

private fun Path.oval2(x: Float, y: Float, rx: Float, ry: Float) = addOval(Rect(x - rx, y - ry, x + rx, y + ry))
private fun DrawScope.sparkle(x: Float, y: Float, r: Float) = stroke(Outline, .9f) { moveTo(x, y - r); quadraticTo(x, y, x + r * .7f, y); quadraticTo(x, y, x, y + r); quadraticTo(x, y, x - r * .7f, y); quadraticTo(x, y, x, y - r) }

private fun DrawScope.catWork() {
    lineBook(0xBCD5EC); catBody(56f); catHead(56f, 60f, "open")
    val lid: Path.() -> Unit = { moveTo(41f, 91.5f); lineTo(43f, 74.5f); quadraticTo(43.2f, 73f, 45f, 73f); lineTo(67f, 73f); quadraticTo(68.8f, 73f, 69f, 74.5f); lineTo(71f, 91.5f); close() }
    shape(c(0xE9EEF1), lid); stroke(Outline, Nib, lid); dot(c(0x2C5C93), 56f, 82f, 2.2f)
    val pot: Path.() -> Unit = { moveTo(82f, 83f); lineTo(92f, 83f); lineTo(90.5f, 92f); lineTo(83.5f, 92f); close() }
    for ((turn, length) in listOf(-28f to 11f, 0f to 15f, 28f to 11f)) at(87f, 83f, 1f, turn) { shape(c(0x7FB28C)) { moveTo(0f, 0f); quadraticTo(-4f, -length * .5f, 0f, -length); quadraticTo(4f, -length * .5f, 0f, 0f) }; stroke(Outline, .8f) { moveTo(0f, 0f); quadraticTo(-4f, -length * .5f, 0f, -length); quadraticTo(4f, -length * .5f, 0f, 0f) } }
    shape(c(0xE8A27C), pot); stroke(Outline, Nib, pot); sparkle(32f, 46f, 4f)
}

private fun DrawScope.catMusic() {
    lineBook(0xD6CBEC); catBody(56f); catHead(56f, 64f, "shut")
    stroke(Outline, Nib * 1.6f) { moveTo(41.5f, 60f); cubicTo(41f, 40f, 71f, 40f, 70.5f, 60f) }
    for (s in listOf(-1f, 1f)) { val x = 56f + s * 15f; box(c(0x6B5BB5), x - 3f, 57f, 6f, 12f, 3f); frame(Outline, x - 3f, 57f, 6f, 12f, Nib, 3f) }
    fun note(x: Float, y: Float) { oval(Outline, x, y, 2.3f, 1.8f); line(Outline, x + 2f, y, x + 2f, y - 9f, 1f); stroke(Outline, 1f) { moveTo(x + 2f, y - 9f); quadraticTo(x + 6f, y - 7f, x + 5f, y - 3f) } }
    note(82f, 46f); note(28f, 56f); note(88f, 62f)
}

private fun DrawScope.catWrite() {
    lineBook(0xF7CFC3); catBody(52f); catHead(52f, 60f, "down", 5f)
    val sheet: Path.() -> Unit = { moveTo(56f, 91.5f); lineTo(61f, 82f); lineTo(86f, 82f); lineTo(83f, 91.5f); close() }
    shape(Color.White, sheet); stroke(Outline, Nib, sheet); for (i in 0..1) line(c(0x9AA3A0), 64f - i * 1.4f, 85f + i * 3f, 78f - i * 1.4f, 85f + i * 3f, .7f)
    at(74f, 80f, 1f, 28f) { box(c(0xF0BF36), -1.8f, -20f, 3.6f, 18f); frame(Outline, -1.8f, -20f, 3.6f, 18f, 1f); shape(Outline) { moveTo(-1.8f, -2f); lineTo(1.8f, -2f); lineTo(0f, 3.4f) }; box(c(0xE58B7E), -1.8f, -23f, 3.6f, 3f, 1f) }
    shape(Color.White) { oval2(68f, 78f, 4f, 3.2f) }; stroke(Outline, Nib) { moveTo(63f, 80f); quadraticTo(66f, 74f, 71f, 76f); quadraticTo(73f, 79f, 69f, 81f) }
    sparkle(30f, 44f, 4f); sparkle(38f, 36f, 2.4f)
}

private fun DrawScope.catCoffee() {
    lineBook(0xEBD3B8); catBody(46f); catHead(46f, 60f, "shut")
    val mug: Path.() -> Unit = { moveTo(65f, 74f); lineTo(65f, 87f); quadraticTo(65f, 92f, 70f, 92f); lineTo(79f, 92f); quadraticTo(84f, 92f, 84f, 87f); lineTo(84f, 74f); close() }
    stroke(Outline, Nib) { moveTo(84f, 77f); cubicTo(92f, 76f, 92f, 88f, 84f, 87f) }
    shape(c(0xC4553D), mug); stroke(Outline, Nib, mug); oval(c(0x5B3A24), 74.5f, 74f, 9.5f, 2.4f); stroke(Outline, Nib) { oval2(74.5f, 74f, 9.5f, 2.4f) }
    for (i in 0..2) stroke(Outline, 1f) { val x = 69f + i * 5.6f; moveTo(x, 67f); cubicTo(x - 3f, 62f, x + 3f, 58f, x, 52f - if (i == 1) 4f else 0f) }
}

// ---- Learn ----

private fun DrawScope.books() {
    fill(c(0xF3E3C8)); dot(c(0xF8EEDB), 57f, 62f, 36f); box(c(0xC99B6A), 0f, 110f, W, H - 110f); box(c(0xB08152), 0f, 110f, W, 2f)
    fun book(x: Float, y: Float, w: Float, h: Float, color: Long) { box(c(color), x, y, w, h, 2f); box(c(0xFFFAEE), x + w - 6f, y + 2f, 6f, h - 4f); for (i in 1..2) line(c(0xD9CDB4), x + w - 5f, y + 2f + i * (h - 4f) / 3f, x + w, y + 2f + i * (h - 4f) / 3f, .5f); box(Color.White.copy(alpha = .55f), x + 8f, y, 2f, h); box(Color.White.copy(alpha = .55f), x + 12f, y, 1f, h) }
    book(24f, 96f, 62f, 14f, 0x2C4A7C); book(30f, 83f, 54f, 13f, 0xB5443A); book(26f, 71f, 56f, 12f, 0x2F7A68); book(34f, 60f, 44f, 11f, 0xE0A030)
    at(56f, 49f, .95f) { shape(c(0xD8432F)) { moveTo(0f, -7f); cubicTo(5f, -11f, 13f, -8f, 12f, 1f); cubicTo(11f, 9f, 5f, 13f, 0f, 10.5f); cubicTo(-5f, 13f, -11f, 9f, -12f, 1f); cubicTo(-13f, -8f, -5f, -11f, 0f, -7f) }; oval(Color.White.copy(alpha = .4f), -6f, -2f, 1.8f, 3.6f); stroke(c(0x5B3A24), 1.3f) { moveTo(0f, -6f); quadraticTo(0f, -12f, 3f, -14f) }; shape(c(0x4B8A57)) { moveTo(1f, -10f); quadraticTo(6f, -16f, 12f, -13f); quadraticTo(7f, -8f, 1f, -10f) } }
}

private fun DrawScope.pencils() {
    fill(c(0x27597A))
    val colors = listOf(0xF0BF36L, 0xE2673AL, 0xF3EEE4L, 0x7DB8B0L, 0xE58BA0L)
    for (row in 0..4) for (column in 0..4) at(6f + column * 23f + if (row % 2 == 0) 0f else 11.5f, 12f + row * 30f, 1f, 24f) {
        val color = c(colors[(row * 2 + column) % 5])
        box(color, -3.6f, -11f, 7.2f, 19f); box(Color.Black.copy(alpha = .12f), 1.2f, -11f, 2.4f, 19f); box(c(0xD5D9DB), -3.6f, 8f, 7.2f, 2.6f); box(c(0xE8909A), -3.6f, 10.4f, 7.2f, 4f, 1.6f)
        shape(c(0xF5DDB8)) { moveTo(-3.6f, -11f); lineTo(3.6f, -11f); lineTo(0f, -19f) }; shape(Outline) { moveTo(-1.2f, -16.4f); lineTo(1.2f, -16.4f); lineTo(0f, -19f) }
    }
}

private fun DrawScope.lightbulb() {
    fill(c(0x2E3558)); dot(c(0x3B4470), 57f, 62f, 42f); dot(c(0x4A5488), 57f, 62f, 32f)
    for (i in 0 until 12) at(57f, 62f, 1f, i * 30f) { if (i !in 5..7) line(c(0xF6D061), 0f, -34f, 0f, -40f - if (i % 2 == 0) 4f else 0f, 1.6f) }
    shape(c(0xF6D061)) { moveTo(47f, 86f); cubicTo(47f, 76f, 36f, 72f, 36f, 58f); cubicTo(36f, 30f, 78f, 30f, 78f, 58f); cubicTo(78f, 72f, 67f, 76f, 67f, 86f); close() }
    shape(Color.White.copy(alpha = .35f)) { moveTo(42f, 60f); cubicTo(41f, 46f, 48f, 41f, 55f, 41f); cubicTo(48f, 45f, 45f, 52f, 46f, 61f) }
    stroke(c(0xC98A22), 1.4f) { moveTo(53f, 86f); lineTo(51f, 66f); lineTo(54f, 62f); lineTo(57f, 66f); lineTo(60f, 62f); lineTo(63f, 66f); lineTo(61f, 86f) }
    for (i in 0..2) box(c(if (i % 2 == 0) 0xC9D0DC else 0xA9B2C2), 47.5f, 87f + i * 4.4f, 19f, 4f, 1.6f); shape(c(0x8791A6)) { moveTo(51f, 100.4f); lineTo(63f, 100.4f); quadraticTo(57f, 106f, 51f, 100.4f) }
}

// ---- Planner ----

private fun DrawScope.calendar() {
    fill(c(0xDCE9E2)); box(Color.Black.copy(alpha = .08f), 23f, 34f, 70f, 80f, 4f); box(c(0xFFFDF8), 21f, 31f, 70f, 80f, 4f)
    shape(c(0xD8573F)) { moveTo(21f, 50f); lineTo(21f, 35f); quadraticTo(21f, 31f, 25f, 31f); lineTo(87f, 31f); quadraticTo(91f, 31f, 91f, 35f); lineTo(91f, 50f); close() }
    for (x in listOf(34f, 56f, 78f)) { dot(c(0x8F3324), x, 38f, 2.6f); box(c(0x3C4246), x - 1.2f, 25f, 2.4f, 13f, 1.2f) }
    for (row in 0..4) for (column in 0..6) { val x = 28f + column * 9.3f; val y = 58f + row * 10.6f; if (row * 7 + column !in listOf(0, 1, 33, 34)) box(when (row * 7 + column) { 10 -> c(0x2F7A68); 18 -> c(0xF0BF36); 26 -> c(0xD8573F); else -> c(0xE9E5DA) }, x - 3f, y - 3f, 6.6f, 6.6f, 1.6f) }
    stroke(c(0xFFFDF8), 1.2f) { val x = 28.3f + 3 * 9.3f; moveTo(x - 1.6f, 69f); lineTo(x - .4f, 70.3f); lineTo(x + 2f, 67.4f) }
}

private fun DrawScope.checklist() {
    fill(c(0xF1C9B4)); at(57f, 72f, 1f, -5f) {
        box(Color.Black.copy(alpha = .10f), -29f, -41f, 62f, 88f, 4f); box(c(0x9B6A43), -31f, -44f, 62f, 88f, 4f); box(c(0xFFFDF8), -26.5f, -38f, 53f, 78f, 1.5f)
        box(c(0xB9C2C6), -12f, -49f, 24f, 9f, 3f); dot(c(0x7D888D), 0f, -48f, 3.4f)
        for (i in 0..4) { val y = -25f + i * 13f; frame(c(0x2F7A68), -21f, y - 3.6f, 7.4f, 7.4f, 1.2f, 1.6f); line(c(0xCFC9BC), -8f, y, if (i % 2 == 0) 20f else 12f, y, 1.8f)
            if (i < 3) stroke(c(0xD8573F), 1.9f) { moveTo(-19.6f, y - .4f); lineTo(-17.2f, y + 2.4f); lineTo(-11.6f, y - 5.4f) } }
    }
}

private fun DrawScope.clock() {
    fill(c(0x264653)); shape(c(0x2F5666)) { moveTo(0f, 100f); lineTo(W, 62f); lineTo(W, H); lineTo(0f, H); close() }
    for (s in listOf(-1f, 1f)) { at(57f, 70f, 1f, s * 36f) { shape(c(0xE76F51)) { moveTo(-10f, -33f); arcTo(Rect(-10f, -45f, 10f, -25f), 180f, 180f, false); close() } }; at(57f, 70f, 1f, s * 148f) { box(c(0xD8CFC0), -2f, -40f, 4f, 12f, 2f) } }
    dot(c(0xE76F51), 57f, 70f, 32f); dot(c(0xFFF8EC), 57f, 70f, 26f)
    for (i in 0 until 12) at(57f, 70f, 1f, i * 30f) { box(c(0x264653), -.8f, -24f, 1.6f, if (i % 3 == 0) 5f else 2.6f, .8f) }
    at(57f, 70f, 1f, -52f) { box(c(0x264653), -1.5f, -14f, 3f, 16f, 1.5f) }; at(57f, 70f, 1f, 52f) { box(c(0x264653), -1.1f, -20f, 2.2f, 22f, 1.1f) }; dot(c(0xE76F51), 57f, 70f, 2.6f)
}

// ---- Write ----

private fun DrawScope.nib() {
    fill(c(0x1F3A34)); stroke(c(0xD8B66A), .8f) { moveTo(18f, 128f); cubicTo(34f, 112f, 44f, 138f, 58f, 124f); cubicTo(70f, 112f, 78f, 132f, 92f, 120f) }
    at(57f, 62f, 1.15f, 0f) {
        box(c(0x11231F), -11f, -52f, 22f, 26f, 3f); box(c(0xD8B66A), -11f, -29f, 22f, 4f, 1f)
        val nib: Path.() -> Unit = { moveTo(-9f, -25f); lineTo(9f, -25f); cubicTo(17f, -6f, 9f, 16f, 0f, 44f); cubicTo(-9f, 16f, -17f, -6f, -9f, -25f) }
        shape(c(0xE7CB87), nib); shape(c(0xCDA955)) { moveTo(0f, -25f); lineTo(9f, -25f); cubicTo(17f, -6f, 9f, 16f, 0f, 44f); close() }
        dot(c(0x1F3A34), 0f, -3f, 3.2f); line(c(0x1F3A34), 0f, -1f, 0f, 41f, .9f); stroke(c(0xA8843A), .8f) { moveTo(-7f, -17f); quadraticTo(0f, -13f, 7f, -17f) }
    }
}

private fun DrawScope.typewriter() {
    fill(c(0xF3D9C4)); box(c(0xFFFDF8), 34f, 28f, 46f, 42f, 1.5f); for (i in 0..3) line(c(0xBFB7A8), 40f, 37f + i * 6.4f, if (i == 3) 58f else 74f, 37f + i * 6.4f, 1.1f)
    box(c(0x39424A), 21f, 64f, 72f, 9f, 4.5f); dot(c(0xE2B354), 21f, 68.5f, 4f); dot(c(0xE2B354), 93f, 68.5f, 4f)
    shape(c(0x3F8C85)) { moveTo(30f, 72f); lineTo(84f, 72f); lineTo(93f, 104f); quadraticTo(94f, 112f, 87f, 112f); lineTo(27f, 112f); quadraticTo(20f, 112f, 21f, 104f); close() }
    box(c(0x2F6E69), 38f, 76f, 38f, 6f, 3f)
    for (row in 0..2) for (i in 0..(7 - row % 2)) { val x = 57f + (i - (7 - row % 2) / 2f) * 7.4f; dot(c(0x2A5551), x, 90.6f + row * 6.6f, 2.8f); dot(c(0xFFF6E4), x, 90f + row * 6.6f, 2.5f) }
}

private fun DrawScope.letters() {
    fill(c(0xB9D3DE)); val seals = listOf(0xD8573FL, 0x2F7A68L, 0xE0A030L)
    var n = 0
    for (row in 0..5) for (column in 0..2) at(16f + column * 36f + if (row % 2 == 0) 0f else 18f, 14f + row * 24f, 1f, if (n % 2 == 0) -10f else 8f) {
        box(Color.Black.copy(alpha = .08f), -12f, -7.4f, 26f, 18f, 1.5f); box(c(0xFFFDF8), -13f, -9f, 26f, 18f, 1.5f); stroke(c(0xCFC7B6), .8f) { moveTo(-13f, 8f); lineTo(-3f, -1f); moveTo(13f, 8f); lineTo(3f, -1f) }
        shape(c(0xF1E9DA)) { moveTo(-13f, -8f); lineTo(13f, -8f); lineTo(0f, 3f) }; stroke(c(0xCFC7B6), .8f) { moveTo(-13f, -8f); lineTo(0f, 3f); lineTo(13f, -8f) }; dot(c(seals[n++ % 3]), 0f, 2f, 3f)
    }
}

// ---- Work ----

private fun DrawScope.briefcase() {
    fill(c(0xE9E2D4)); box(c(0x22384F), 0f, 98f, W, H - 98f)
    stroke(c(0x5B3A24), 4f) { moveTo(45f, 56f); lineTo(45f, 48f); quadraticTo(45f, 44f, 49f, 44f); lineTo(65f, 44f); quadraticTo(69f, 44f, 69f, 48f); lineTo(69f, 56f) }
    box(c(0xA9673A), 23f, 54f, 68f, 50f, 5f); shape(c(0x8E5229)) { moveTo(23f, 59f); quadraticTo(23f, 54f, 28f, 54f); lineTo(86f, 54f); quadraticTo(91f, 54f, 91f, 59f); lineTo(91f, 74f); quadraticTo(57f, 88f, 23f, 74f); close() }
    box(c(0xE7CB87), 52f, 74f, 10f, 11f, 2f); dot(c(0x8E5229), 57f, 79f, 1.6f); for (x in listOf(33f, 78f)) box(c(0xD9A06C), x, 54f, 3.4f, 50f)
}

private fun DrawScope.chart() {
    fill(c(0xF4F1EA)); for (i in 0..6) line(c(0xDDD8CC), 20f, 34f + i * 13f, 92f, 34f + i * 13f, .6f)
    for ((i, h) in listOf(24f, 36f, 30f, 50f, 66f).withIndex()) box(c(listOf(0x9CC3B7, 0x6FA798, 0xF0BF36, 0x2F7A68, 0x1D5246)[i].toLong()), 24f + i * 13.6f, 112f - h, 9.6f, h, 1.6f)
    stroke(c(0xD8573F), 1.8f) { moveTo(28f, 78f); lineTo(42f, 64f); lineTo(56f, 70f); lineTo(70f, 48f); lineTo(86f, 32f) }
    for ((x, y) in listOf(28f to 78f, 42f to 64f, 56f to 70f, 70f to 48f)) { dot(c(0xD8573F), x, y, 2.6f); dot(Color.White, x, y, 1.1f) }
    shape(c(0xD8573F)) { moveTo(90f, 27f); lineTo(88.6f, 36.4f); lineTo(80.8f, 30.2f) }; line(Outline, 20f, 112f, 93f, 112f, 1.2f)
}

private fun DrawScope.stickyWall() {
    fill(c(0x5E7F8C)); val colors = listOf(0xF6D061L, 0xF2A98CL, 0xA9D3B4L, 0xF6E7B0L, 0xB9CDEFL, 0xEFB3C4L)
    val turns = listOf(-5f, 4f, 3f, -4f, -3f, 6f)
    for (i in 0..5) at(34f + (i % 2) * 42f, 28f + (i / 2) * 43f, 1f, turns[i]) {
        box(Color.Black.copy(alpha = .14f), -15.6f, -14f, 33f, 33f); box(c(colors[i]), -17f, -17f, 34f, 34f); shape(Color.Black.copy(alpha = .10f)) { moveTo(17f, 9f); lineTo(9f, 17f); lineTo(17f, 17f) }
        when (i) { 1, 4 -> stroke(Outline.copy(alpha = .7f), 1.6f) { moveTo(-8f, 0f); lineTo(-2f, 6f); lineTo(9f, -8f) }
            2 -> { ring(Outline.copy(alpha = .7f), 0f, 0f, 8f, 1.4f); line(Outline.copy(alpha = .7f), 0f, 0f, 0f, -5f, 1.4f); line(Outline.copy(alpha = .7f), 0f, 0f, 4f, 2f, 1.4f) }
            else -> for (k in 0..2) line(Outline.copy(alpha = .55f), -10f, -7f + k * 7f, if (k == 2) 2f else 10f, -7f + k * 7f, 1.3f) }
        dot(c(0xD8432F), 0f, -13.4f, 2.2f); dot(Color.White.copy(alpha = .6f), -.7f, -14.1f, .7f)
    }
}

// ---- Medical ----

private fun DrawScope.heart(color: Color, x: Float, y: Float, k: Float) = at(x, y, k) { shape(color) { moveTo(0f, 26f); cubicTo(-34f, 4f, -30f, -24f, -14f, -24f); cubicTo(-6f, -24f, -1f, -19f, 0f, -14f); cubicTo(1f, -19f, 6f, -24f, 14f, -24f); cubicTo(30f, -24f, 34f, 4f, 0f, 26f) } }

private fun DrawScope.heartbeat() {
    fill(c(0xFBE9E4)); for (i in 0..11) { line(c(0xF3D3CB), 0f, i * 13f, W, i * 13f, .5f); line(c(0xF3D3CB), i * 13f, 0f, i * 13f, H, .5f) }
    heart(c(0xD8473F), 57f, 68f, 1.15f); heart(c(0xE8736A), 52f, 64f, .55f)
    stroke(c(0xFFFDF8), 5f) { ecg() }; stroke(c(0x2B3E58), 2f) { ecg() }
}
private fun Path.ecg() { moveTo(13f, 72f); lineTo(38f, 72f); lineTo(42f, 64f); lineTo(46f, 72f); lineTo(50f, 72f); lineTo(55f, 46f); lineTo(62f, 92f); lineTo(66f, 72f); lineTo(74f, 72f); quadraticTo(78f, 62f, 82f, 72f); lineTo(W, 72f) }

private fun DrawScope.stethoscope() {
    fill(c(0x2B7A8C)); dot(c(0x3A8B9D), 57f, 66f, 38f)
    val tube = c(0x14303A)
    stroke(tube, 4f) { moveTo(38f, 32f); cubicTo(34f, 62f, 40f, 74f, 52f, 76f); cubicTo(64f, 74f, 70f, 62f, 66f, 32f) }
    stroke(tube, 4f) { moveTo(52f, 76f); cubicTo(52f, 112f, 84f, 114f, 82f, 84f) }
    for (s in listOf(-1f, 1f)) { stroke(c(0xDDE5E8), 3f) { moveTo(52f + s * 14f, 36f); quadraticTo(52f + s * 14f, 26f, 52f + s * 8f, 24f) }; dot(c(0xF2C14E), 52f + s * 7f, 24f, 3f) }
    dot(c(0xDDE5E8), 82f, 76f, 10.5f); dot(c(0xAEBEC4), 82f, 76f, 7.4f); dot(c(0xF1F5F6), 82f, 76f, 5f)
    box(Color.White, 26f, 104f, 6f, 18f, 1f); box(Color.White, 20f, 110f, 18f, 6f, 1f)
}

private fun DrawScope.pills() {
    fill(c(0xD9ECE4)); var n = 0; val tops = listOf(0xE2673AL, 0x2B7A8CL, 0xF0BF36L, 0xC2487EL)
    for (row in 0..5) for (column in 0..3) { val x = 9f + column * 27f + if (row % 2 == 0) 0f else 13.5f; val y = 12f + row * 24f
        if ((row + column) % 3 == 2) { dot(Color.Black.copy(alpha = .06f), x + .8f, y + 1.2f, 7f); dot(Color.White, x, y, 7f); line(c(0xCBD8D2), x - 4f, y, x + 4f, y, 1.1f) }
        else at(x, y, 1f, if (n % 2 == 0) 38f else -34f) { box(Color.Black.copy(alpha = .06f), -4f, -9.4f, 10.6f, 22f, 5f); box(Color.White, -5f, -11f, 10f, 22f, 5f); shape(c(tops[n % 4])) { moveTo(-5f, 0f); lineTo(-5f, -6f); arcTo(Rect(-5f, -11f, 5f, -1f), 180f, 180f, false); lineTo(5f, 0f); close() }; box(Color.White.copy(alpha = .4f), -3f, -8f, 1.6f, 6f, .8f) }
        n++ }
}

// ---- Design ----

private fun DrawScope.swatches() {
    fill(c(0xF5F2EC)); val colors = listOf(0xD8432FL, 0xE98A3BL, 0xF0BF36L, 0x6FAE75L, 0x2F8C93L, 0x3A64A8L, 0x7A4F9CL)
    for (i in colors.indices) at(34f, 116f, 1f, -14f + i * 15f) {
        box(Color.White, -9f, -84f, 18f, 92f, 2f); frame(c(0xD8D3C8), -9f, -84f, 18f, 92f, .4f, 2f)
        for (k in 0..3) box(c(colors[i]).copy(alpha = 1f - k * .22f), -7.4f, -82.4f + k * 16f, 14.8f, 15f, .8f); line(c(0xC9C4B8), -5f, -8f, 4f, -8f, 1f)
    }
    dot(c(0x8D8779), 34f, 116f, 2.4f)
}

private fun DrawScope.bezier() {
    fill(c(0x3B2F6B)); for (i in 0..14) for (k in 0..10) dot(Color.White.copy(alpha = .12f), k * 10f + 5f, i * 10f + 2f, .6f)
    stroke(c(0xF49CBB), 3.4f) { moveTo(24f, 112f); cubicTo(24f, 50f, 60f, 112f, 58f, 70f); cubicTo(56f, 40f, 90f, 58f, 88f, 28f) }
    val hold = c(0x9FE3DC)
    line(hold, 24f, 112f, 24f, 66f, .9f); line(hold, 42f, 73f, 74f, 67f, .9f); line(hold, 88f, 28f, 88f, 56f, .9f)
    for ((x, y) in listOf(24f to 66f, 42f to 73f, 74f to 67f, 88f to 56f)) { dot(hold, x, y, 2.4f); dot(c(0x3B2F6B), x, y, 1.1f) }
    for ((x, y) in listOf(24f to 112f, 58f to 70f, 88f to 28f)) { box(Color.White, x - 3.2f, y - 3.2f, 6.4f, 6.4f); box(c(0x3B2F6B), x - 1.7f, y - 1.7f, 3.4f, 3.4f) }
}

private fun DrawScope.wireframe() {
    fill(c(0xF7D5C6)); box(Color.Black.copy(alpha = .09f), 34f, 25f, 50f, 96f, 8f); box(c(0x2B3044), 32f, 22f, 50f, 96f, 8f); box(c(0xFFFDF8), 35f, 26f, 44f, 88f, 5f); box(c(0x2B3044), 49f, 26f, 16f, 3.6f, 1.8f)
    val soft = c(0xE4DFD4); box(soft, 39f, 34f, 36f, 26f, 2f); line(c(0xC3BCAC), 39f, 34f, 75f, 60f, .8f); line(c(0xC3BCAC), 75f, 34f, 39f, 60f, .8f)
    box(c(0x2B3044), 39f, 65f, 24f, 3f, 1.5f); box(soft, 39f, 71f, 36f, 2.4f, 1.2f); box(soft, 39f, 76f, 30f, 2.4f, 1.2f); box(c(0xE2573F), 39f, 83f, 36f, 9f, 4.5f); box(Color.White, 50f, 86.4f, 14f, 2.2f, 1.1f)
    for (i in 0..3) dot(if (i == 0) c(0xE2573F) else soft, 42f + i * 10f, 104f, 3f)
    shape(c(0x2F8C93)) { moveTo(70f, 88f); lineTo(70f, 104f); lineTo(74f, 100.4f); lineTo(77f, 106.4f); lineTo(80f, 105f); lineTo(77f, 99.2f); lineTo(82f, 98.8f); close() }
}

// ---- Code ----

private fun DrawScope.braces() {
    fill(c(0x1E2430)); for (s in listOf(-1f, 1f)) stroke(c(if (s < 0) 0x6FD3C0 else 0xF49C6B), 5f) { val x = 57f; moveTo(x + s * 17f, 38f); cubicTo(x + s * 32f, 38f, x + s * 20f, 68f, x + s * 34f, 70f); cubicTo(x + s * 20f, 72f, x + s * 32f, 102f, x + s * 17f, 102f) }
    for ((i, color) in listOf(0xF6D061L, 0xFFFFFFL, 0xC79BF2L).withIndex()) dot(c(color), 46f + i * 11f, 70f, 3.2f)
    for (i in 0..5) line(Color.White.copy(alpha = .10f), 20f, 16f + i * 3.6f, 34f + (i * 17 % 29), 16f + i * 3.6f, 1.1f); for (i in 0..5) line(Color.White.copy(alpha = .10f), 62f, 114f + i * 3.6f, 74f + (i * 13 % 19), 114f + i * 3.6f, 1.1f)
}

private fun DrawScope.codeLines() {
    fill(c(0x3F6C7A)); box(Color.Black.copy(alpha = .16f), 22f, 32f, 72f, 82f, 4f); box(c(0x20252E), 20f, 29f, 72f, 82f, 4f); shape(c(0x343B47)) { moveTo(20f, 39f); lineTo(20f, 33f); quadraticTo(20f, 29f, 24f, 29f); lineTo(88f, 29f); quadraticTo(92f, 29f, 92f, 33f); lineTo(92f, 39f); close() }
    for ((i, color) in listOf(0xF26D5BL, 0xF2C14EL, 0x68C08AL).withIndex()) dot(c(color), 25.5f + i * 5f, 34f, 1.5f)
    val inks = listOf(0xC79BF2L, 0x6FD3C0L, 0xF49C6BL, 0xE8ECF2L, 0xF6D061L); val scatter = Scatter(31); val indent = listOf(0, 1, 2, 2, 1, 0, 0, 1, 2, 1)
    for (row in 0..9) { var x = 30f + indent[row] * 5f; line(Color.White.copy(alpha = .25f), 24f, 47f + row * 6.2f, 25.4f, 47f + row * 6.2f, 1f)
        for (k in 0..2) { val length = scatter.between(4f, 15f); if (x + length < 88f) line(c(inks[(row * 2 + k * 3) % 5]), x, 47f + row * 6.2f, x + length, 47f + row * 6.2f, 1.9f); x += length + 4f } }
    box(c(0xE8ECF2), 47f, 106f, 1.4f, 3.6f)
}

private fun DrawScope.branches() {
    fill(c(0xF2EEE6)); val main = c(0x2F7A68); val first = c(0xE2673A); val second = c(0x5B6BC0)
    stroke(main, 3f) { moveTo(36f, 10f); lineTo(36f, H - 10f) }; stroke(first, 3f) { moveTo(36f, 34f); cubicTo(36f, 48f, 58f, 42f, 58f, 56f); lineTo(58f, 90f); cubicTo(58f, 104f, 36f, 98f, 36f, 112f) }
    stroke(second, 3f) { moveTo(58f, 62f); cubicTo(58f, 74f, 80f, 68f, 80f, 80f); lineTo(80f, 118f) }
    for ((x, y, color) in listOf(Triple(36f, 20f, main), Triple(36f, 34f, main), Triple(36f, 66f, main), Triple(36f, 88f, main), Triple(36f, 112f, main), Triple(36f, 126f, main), Triple(58f, 62f, first), Triple(58f, 78f, first), Triple(58f, 90f, first), Triple(80f, 88f, second), Triple(80f, 102f, second), Triple(80f, 118f, second))) { dot(color, x, y, 4.6f); dot(c(0xF2EEE6), x, y, 2.2f) }
}

// ---- Architecture ----

private fun DrawScope.blueprint() {
    fill(c(0x24508C)); for (i in 0..14) line(Color.White.copy(alpha = if (i % 5 == 0) .16f else .07f), 0f, i * 10f, W, i * 10f, .4f); for (i in 0..10) line(Color.White.copy(alpha = if (i % 5 == 0) .16f else .07f), i * 10f, 0f, i * 10f, H, .4f)
    val wall = c(0xF1F6FC)
    stroke(wall, 2.2f) { moveTo(44f, 104f); lineTo(26f, 104f); lineTo(26f, 34f); lineTo(88f, 34f); lineTo(88f, 104f); lineTo(56f, 104f); moveTo(26f, 68f); lineTo(46f, 68f); moveTo(58f, 68f); lineTo(88f, 68f); moveTo(62f, 34f); lineTo(62f, 52f); moveTo(62f, 62f); lineTo(62f, 68f) }
    stroke(wall, .8f) { moveTo(44f, 104f); lineTo(44f, 92f); quadraticTo(55f, 92f, 56f, 104f); moveTo(46f, 68f); lineTo(46f, 80f); quadraticTo(57f, 80f, 58f, 68f) }
    frame(wall, 31f, 39f, 16f, 20f, .8f, 1f); line(wall, 31f, 45f, 47f, 45f, .8f); frame(wall, 68f, 82f, 14f, 14f, .8f); ring(wall, 75f, 89f, 4f, .8f); frame(wall, 70f, 39f, 13f, 8f, .8f, 3f)
    line(wall, 26f, 116f, 88f, 116f, .8f); for (x in listOf(26f, 88f)) line(wall, x, 113f, x, 119f, .8f); for (x in listOf(26f, 88f)) line(wall, x - 1.6f, 117.6f, x + 1.6f, 114.4f, .8f)
}

private fun DrawScope.facade() {
    sky(c(0xF6C79B), c(0xF3DDC0)); dot(c(0xFBE9C9), 76f, 30f, 11f)
    fun house(x: Float, w: Float, top: Float, wall: Long, pane: Long, columns: Int, roof: Boolean) {
        box(c(wall), x, top, w, H - top); if (roof) shape(c(0x7E3D2C)) { moveTo(x - 2f, top); lineTo(x + w / 2, top - 14f); lineTo(x + w + 2f, top); close() } else box(c(0x4A3A33), x - 1.4f, top - 2.4f, w + 2.8f, 3.4f)
        val step = w / columns; var y = top + 7f; while (y < 122f) { for (i in 0 until columns) { box(c(pane), x + i * step + step * .25f, y, step * .5f, 8f, 1f); box(Color.Black.copy(alpha = .16f), x + i * step + step * .2f, y + 8.4f, step * .6f, 1.2f) }; y += 15f }
    }
    house(13f, 26f, 58f, 0xC4654A, 0xF9E3BE, 2, true); house(39f, 24f, 40f, 0x3F7C78, 0xF4D58A, 2, false); house(63f, 21f, 66f, 0xE0A458, 0x5B4636, 2, true); house(84f, 20f, 50f, 0x5B5F86, 0xF4D58A, 2, false)
    box(c(0x3A332F), 0f, 131f, W, H - 131f); for (x in listOf(24f, 48f, 71f)) { box(c(0x4A2F25), x - 3f, 119f, 8f, 12f, 1f); dot(c(0xF0BF36), x + 3f, 125.6f, .7f) }
}

private fun DrawScope.isometric() {
    fill(c(0xEDE7DC)); val dx = 12.1f; val dy = 7f
    fun cube(x: Float, y: Float, k: Int) { val (a, b, d) = listOf(Triple(0xF1B75AL, 0xD98A3AL, 0xB4662CL), Triple(0x7FB8AEL, 0x4F9187L, 0x2F6A62L), Triple(0xEB8E78L, 0xD0604CL, 0xA74234L), Triple(0x8FA5CFL, 0x5F78AEL, 0x3E5488L))[k]
        shape(c(a)) { moveTo(x, y - 2 * dy); lineTo(x + dx, y - dy); lineTo(x, y); lineTo(x - dx, y - dy); close() }; shape(c(b)) { moveTo(x - dx, y - dy); lineTo(x, y); lineTo(x, y + 2 * dy); lineTo(x - dx, y + dy); close() }; shape(c(d)) { moveTo(x + dx, y - dy); lineTo(x, y); lineTo(x, y + 2 * dy); lineTo(x + dx, y + dy); close() } }
    val heights = listOf(listOf(3, 2, 1), listOf(2, 2, 1), listOf(1, 1, 0))
    for (row in 0..2) for (column in 0..2) for (level in 0 until heights[row][column] + 1) cube(56f + (column - row) * dx, 84f + (column + row) * dy - level * 2 * dy, (row * 2 + column + level) % 4)
}

// ---- Teaching ----

private fun DrawScope.blackboard() {
    fill(c(0xD9B384)); box(c(0x9A6A3C), 19f, 26f, 76f, 70f, 3f); box(c(0x2E5648), 23f, 30f, 68f, 62f, 1f); val chalk = c(0xF3F3E8)
    ring(chalk, 40f, 50f, 9f, 1.3f); line(chalk, 40f, 50f, 40f, 41f, 1.1f); line(chalk, 40f, 50f, 47f, 55f, 1.1f)
    stroke(c(0xF6D061), 1.3f) { moveTo(60f, 58f); lineTo(80f, 58f); lineTo(60f, 40f); close() }; for (i in 0..2) line(chalk.copy(alpha = .8f), 30f, 70f + i * 6f, 74f - i * 11f, 70f + i * 6f, 1.2f); stroke(c(0xF2A98C), 1.3f) { moveTo(76f, 74f); lineTo(79f, 78f); lineTo(86f, 68f) }
    box(c(0x7E5229), 19f, 96f, 76f, 4f, 1f); box(Color.White, 32f, 93.6f, 9f, 2.6f, 1f); box(c(0xF6D061), 44f, 93.6f, 6f, 2.6f, 1f); box(c(0x4A6FA5), 72f, 91.4f, 13f, 4.8f, 1f)
    box(c(0xC79A67), 0f, 118f, W, H - 118f)
}

private fun DrawScope.globe() {
    fill(c(0xF2D7A6)); dot(c(0xF8E7C4), 57f, 62f, 42f)
    stroke(c(0x8E5229), 3f) { arcTo(Rect(24f, 28f, 90f, 94f), -60f, 200f, true) }; box(c(0x8E5229), 54.6f, 94f, 5f, 14f); box(c(0xA9673A), 38f, 107f, 38f, 6f, 3f)
    val ball = Path().apply { oval2(57f, 61f, 28f, 28f) }; drawPath(ball, c(0x4F9FC0))
    clipPath(ball) {
        shape(c(0x7DB66E)) { moveTo(34f, 40f); cubicTo(46f, 34f, 56f, 40f, 52f, 50f); cubicTo(48f, 56f, 42f, 54f, 44f, 62f); cubicTo(40f, 62f, 28f, 54f, 34f, 40f) }; shape(c(0x7DB66E)) { moveTo(46f, 64f); cubicTo(56f, 64f, 56f, 74f, 50f, 84f); cubicTo(44f, 82f, 42f, 70f, 46f, 64f) }
        shape(c(0x7DB66E)) { moveTo(64f, 38f); cubicTo(74f, 34f, 90f, 44f, 88f, 54f); cubicTo(80f, 52f, 78f, 60f, 82f, 70f); cubicTo(76f, 84f, 66f, 74f, 68f, 64f); cubicTo(60f, 58f, 58f, 44f, 64f, 38f) }
        dot(Color.Black.copy(alpha = .10f), 72f, 74f, 28f); oval(Color.White.copy(alpha = .28f), 44f, 44f, 6f, 4f)
    }
}

private fun DrawScope.abacus() {
    fill(c(0xCBE0EA)); box(c(0x8E5229), 21f, 30f, 6f, 84f, 2f); box(c(0x8E5229), 86f, 30f, 6f, 84f, 2f); box(c(0xA9673A), 18f, 28f, 77f, 7f, 2.5f); box(c(0xA9673A), 18f, 109f, 77f, 7f, 2.5f)
    val colors = listOf(0xD8432FL, 0xF0BF36L, 0x2F7A68L, 0x3A64A8L, 0xC2487EL); val left = listOf(4, 2, 5, 1, 3)
    for (row in 0..4) { val y = 46f + row * 13f; line(c(0x6C757A), 27f, y, 86f, y, 1f); for (i in 0..5) { val x = if (i < left[row]) 31.4f + i * 7f else 81.6f - (5 - i) * 7f; oval(c(colors[row]), x, y, 3.4f, 5f); oval(Color.White.copy(alpha = .4f), x - 1f, y - 1.8f, .8f, 1.4f) } }
}

// ---- Science ----

private fun DrawScope.flask() {
    fill(c(0x2C2F55)); dot(c(0x383C6B), 57f, 72f, 40f)
    val glass = Path().apply { moveTo(49f, 32f); lineTo(49f, 58f); lineTo(29f, 98f); quadraticTo(26f, 107f, 35f, 107f); lineTo(79f, 107f); quadraticTo(88f, 107f, 85f, 98f); lineTo(65f, 58f); lineTo(65f, 32f); close() }
    drawPath(glass, Color.White.copy(alpha = .16f))
    clipPath(glass) { shape(c(0x4FD0B4)) { moveTo(20f, 82f); quadraticTo(38f, 76f, 56f, 82f); quadraticTo(74f, 88f, 94f, 80f); lineTo(94f, 110f); lineTo(20f, 110f) }; for ((x, y, r) in listOf(Triple(42f, 94f, 3.4f), Triple(54f, 99f, 2.2f), Triple(66f, 92f, 4.2f), Triple(74f, 101f, 2.4f), Triple(57f, 88f, 1.7f))) dot(Color.White.copy(alpha = .45f), x, y, r) }
    drawPath(glass, c(0xE9EDF7), style = androidx.compose.ui.graphics.drawscope.Stroke(1.8f)); box(c(0xE9EDF7), 45.6f, 28.6f, 22.8f, 4.6f, 2.3f)
    for ((x, y, r) in listOf(Triple(57f, 20f, 2.8f), Triple(63f, 12f, 1.8f), Triple(52f, 11f, 1.4f))) dot(c(0x4FD0B4), x, y, r)
}

private fun DrawScope.atom() {
    fill(c(0xF3E9DA)); for (i in 0..2) at(57f, 70f, 1f, i * 60f) { stroke(c(listOf(0x2F7A68L, 0xE2673AL, 0x3A64A8L)[i]), 2f) { oval2(0f, 0f, 36f, 13f) }; dot(c(listOf(0x2F7A68L, 0xE2673AL, 0x3A64A8L)[i]), 32.4f, 5.6f, 4f) }
    for ((x, y, color) in listOf(Triple(53f, 67f, 0xD8432FL), Triple(61f, 67f, 0xF0BF36L), Triple(53f, 74f, 0xF0BF36L), Triple(61f, 74f, 0xD8432FL), Triple(57f, 70.5f, 0xE98A3BL))) { dot(c(color), x, y, 4.8f); dot(Color.White.copy(alpha = .4f), x - 1.4f, y - 1.4f, 1.2f) }
}

private fun DrawScope.helix() {
    fill(c(0x1F6E73)); val colors = listOf(0xF6D061L, 0xF2A98CL, 0xBFE3D0L, 0xF49CBBL)
    rotate(18f, Offset(57f, 70f)) {
        fun x(y: Float, side: Float) = 57f + side * 18f * sin((y + 20f) / 62f * 2 * PI.toFloat())
        for (i in 0..24) { val y = -20f + i * 7.6f; line(c(colors[i % 4]), x(y, 1f), y, x(y, -1f), y, 1.8f) }
        for (side in listOf(1f, -1f)) stroke(if (side > 0) c(0xFFFDF8) else c(0x9FD3CF), 3.6f) { moveTo(x(-24f, side), -24f); var y = -22f; while (y < 170f) { lineTo(x(y, side), y); y += 2f } }
    }
}

// ---- Music ----

private fun DrawScope.vinyl() {
    fill(c(0xE98A5B)); box(c(0xF6E7D0), 0f, 104f, W, H - 104f); dot(Color.Black.copy(alpha = .12f), 59f, 73f, 37f); dot(c(0x23252B), 57f, 70f, 37f); for (i in 0..5) ring(Color.White.copy(alpha = .09f), 57f, 70f, 17f + i * 3.2f, .6f)
    for (turn in listOf(35f, 215f)) at(57f, 70f, 1f, turn) { shape(Color.White.copy(alpha = .10f)) { moveTo(0f, 0f); lineTo(-6f, -36f); quadraticTo(0f, -38f, 6f, -36f) } }
    dot(c(0x2F7A68), 57f, 70f, 13f); ring(c(0xF6D061), 57f, 70f, 9.4f, 1f); dot(c(0xF6E7D0), 57f, 70f, 2f)
    dot(c(0xD9D5CB), 90f, 26f, 5f); stroke(c(0xD9D5CB), 2.4f) { moveTo(90f, 26f); lineTo(90f, 58f); lineTo(80f, 74f) }; at(79f, 76f, 1f, 32f) { box(c(0x4A4E57), -2.6f, -4f, 5.2f, 9f, 1.4f) }
}

private fun DrawScope.score() {
    fill(c(0xF9F1DF)); val ink = c(0x2C2A33)
    fun y(x: Float, base: Float) = base + 7f * sin(x / 100f * 2 * PI.toFloat())
    for (staff in 0..2) for (i in 0..4) { val base = 24f + staff * 42f + i * 4.6f; stroke(ink.copy(alpha = .55f), .6f) { moveTo(0f, y(0f, base)); var x = 4f; while (x <= W) { lineTo(x, y(x, base)); x += 4f } } }
    val colors = listOf(0xD8432FL, 0x2F7A68L, 0x2C2A33L, 0xE0A030L, 0x3A64A8L)
    for (staff in 0..2) for (i in 0..3) { val x = 24f + i * 20f + staff * 3f; val base = y(x, 24f + staff * 42f + (i * 7 + staff * 5) % 5 * 4.6f); val color = c(colors[(i + staff * 2) % 5])
        at(x, base, 1f, -20f) { oval(color, 0f, 0f, 3.7f, 2.7f) }; line(color, x + 3.2f, base - 1f, x + 3.2f, base - 17f, 1.2f)
        if (i % 2 == 0) stroke(color, 1.5f) { moveTo(x + 3.2f, base - 17f); quadraticTo(x + 9f, base - 13f, x + 7.6f, base - 7f) } }
}

private fun DrawScope.piano() {
    fill(c(0xC2483F)); dot(c(0xD0594E), 57f, 40f, 30f); at(54f, 46f, 1.5f) { oval(c(0xFFF6E4), -6f, 6f, 4.6f, 3.4f); oval(c(0xFFF6E4), 9f, 3f, 4.6f, 3.4f); line(c(0xFFF6E4), -2f, 5f, -2f, -15f, 1.6f); line(c(0xFFF6E4), 13f, 2f, 13f, -18f, 1.6f); shape(c(0xFFF6E4)) { moveTo(-2.8f, -15f); lineTo(13.8f, -18f); lineTo(13.8f, -13f); lineTo(-2.8f, -10f) } }
    box(c(0x2A2426), 0f, 82f, W, 4f); for (i in 0..7) { box(c(0xFFFBF1), i * 12.6f - .4f, 86f, 12f, H - 86f, 1f) }
    for (i in listOf(0, 1, 3, 4, 5, 7)) box(c(0x2A2426), i * 12.6f + 8.4f, 86f, 7.6f, 32f, 1.2f)
}
