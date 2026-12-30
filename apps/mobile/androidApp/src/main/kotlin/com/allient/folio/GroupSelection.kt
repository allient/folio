package com.allient.folio

import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** What a lasso picked when it took several items at once: the ids of ink, texts (and cards), images and notes or tables. */
internal data class GroupMembers(
    val strokes: Set<String> = emptySet(), val texts: Set<String> = emptySet(),
    val images: Set<String> = emptySet(), val blocks: Set<String> = emptySet(),
) {
    val count get() = strokes.size + texts.size + images.size + blocks.size
}

/** A page's movable content, so a gesture can be redone from the start and cancelled without drift. */
internal data class GroupContent(val strokes: List<InkStroke>, val texts: List<InkText>, val images: List<InkImage>, val blocks: List<InkBlock>)

/** Where a point of the page goes: turned by [radians] and scaled by [scale] about the pivot, then moved by (dx, dy). Page pixels. */
internal class GroupMotion(val pivotX: Float, val pivotY: Float, val scale: Float = 1f, val radians: Float = 0f, val dx: Float = 0f, val dy: Float = 0f) {
    private val cosine = cos(radians)
    private val sine = sin(radians)
    fun x(x: Float, y: Float) = pivotX + (cosine * (x - pivotX) - sine * (y - pivotY)) * scale + dx
    fun y(x: Float, y: Float) = pivotY + (sine * (x - pivotX) + cosine * (y - pivotY)) * scale + dy
    val degrees get() = Math.toDegrees(radians.toDouble()).toFloat()
}

internal object GroupSelection {
    /** [base] with the members that sit on an [editable] layer put through [motion]; the rest is returned as it was. */
    fun apply(base: GroupContent, members: GroupMembers, motion: GroupMotion, width: Float, height: Float, infinite: Boolean, fixedWidth: Boolean = false, editable: (String) -> Boolean): GroupContent {
        fun clampX(value: Float) = if (infinite && !fixedWidth) value else value.coerceIn(0f, 1f)
        fun clampY(value: Float) = if (!infinite) value.coerceIn(0f, 1f) else if (fixedWidth) value.coerceAtLeast(0f) else value
        fun turned(rotation: Float) = ((rotation + motion.degrees) % 360f + 360f) % 360f
        val scale = motion.scale
        val strokes = base.strokes.map { stroke ->
            if (stroke.id !in members.strokes || !editable(stroke.layerId)) stroke
            else stroke.copy(
                width = if (scale == 1f) stroke.width else (stroke.width * scale).coerceIn(.01f, 256f),
                points = stroke.points.map { p -> p.copy(x = clampX(motion.x(p.x * width, p.y * height) / width), y = clampY(motion.y(p.x * width, p.y * height) / height)) })
        }
        val texts = base.texts.map { text ->
            if (text.id !in members.texts || !editable(text.layerId)) text
            else if (text.kind == "plain") text.copy(x = motion.x(text.x * width, text.y * height) / width, y = motion.y(text.x * width, text.y * height) / height,
                size = (text.size * scale).coerceIn(6f, maxOf(400f, text.size)), rotation = turned(text.rotation))
            // Cards keep their upright box: they move and grow, they do not turn.
            else text.copy(x = motion.x(text.x * width, text.y * height) / width, y = motion.y(text.x * width, text.y * height) / height,
                size = (text.size * scale).coerceIn(6f, maxOf(400f, text.size)), boxWidth = (text.boxWidth * scale).coerceIn(.08f, 1f))
        }
        val images = base.images.map { image ->
            if (image.id !in members.images || !editable(image.layerId)) image
            else {
                val cx = motion.x((image.x + image.width / 2f) * width, (image.y + image.height / 2f) * height) / width
                val cy = motion.y((image.x + image.width / 2f) * width, (image.y + image.height / 2f) * height) / height
                val w = image.width * scale; val h = image.height * scale
                image.copy(x = cx - w / 2f, y = cy - h / 2f, width = w, height = h, rotation = turned(image.rotation))
            }
        }
        val blocks = base.blocks.map { block ->
            if (block.id !in members.blocks || !editable(block.layerId)) block
            else {
                val cx = motion.x((block.x + block.width / 2f) * width, (block.y + block.height / 2f) * height) / width
                val cy = motion.y((block.x + block.width / 2f) * width, (block.y + block.height / 2f) * height) / height
                val w = block.width * scale; val h = block.height * scale
                block.copy(x = cx - w / 2f, y = cy - h / 2f, width = w, height = h)
            }
        }
        return GroupContent(strokes, texts, images, blocks)
    }

    /** The upright box around [box] after it is turned about (px, py) and mirrored, as the frame and action bar need it. */
    fun turnedBounds(box: RectF, px: Float, py: Float, rotation: Float, flipX: Boolean, flipY: Boolean): RectF {
        if (rotation == 0f && !flipX && !flipY) return RectF(box)
        val a = Math.toRadians(rotation.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val corners = listOf(box.left to box.top, box.right to box.top, box.right to box.bottom, box.left to box.bottom).map { (x, y) ->
            val lx = (x - px) * if (flipX) -1f else 1f
            val ly = (y - py) * if (flipY) -1f else 1f
            (px + lx * c - ly * s) to (py + lx * s + ly * c)
        }
        return RectF(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second })
    }
}
