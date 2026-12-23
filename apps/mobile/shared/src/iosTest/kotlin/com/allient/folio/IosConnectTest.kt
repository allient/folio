package com.allient.folio

import androidx.compose.ui.geometry.Offset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDefaults
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate

/** Joined shapes, stamp fills and large text through the calls the iPad makes. A page is 600 by 960 units here. */
class IosConnectTest {
    private val directory = NSTemporaryDirectory() + "folio-connect-" + newId()
    private val core: IosLibrary
    private val note: String

    init {
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        NSUserDefaults.standardUserDefaults.removeObjectForKey("connector-style")
        core = IosLibrary("$directory/knotes.db", IosBooks("$directory/books", "$directory/knotes-reader.db"))
        core.start()
        // The load finishes on the main queue, which a test has to turn itself.
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        note = core.createNotebook("Shapes", null, "ruled")
    }

    @AfterTest fun clean() {
        NSUserDefaults.standardUserDefaults.removeObjectForKey("connector-style")
        runCatching { FileSystem.SYSTEM.deleteRecursively(directory.toPath()) }
    }

    private fun page() = core.notebook(note)!!.pages.single()
    private fun arrow() = page().strokes.single { isArrow(it) }
    private fun box(id: String) = ShapeConnections.box(page().strokes.single { it.id == id }, 600f, 960f)
    private fun start() = ShapeConnections.start(arrow(), 600f, 960f)
    private fun end() = ShapeConnections.end(arrow(), 600f, 960f)
    private fun assertNear(a: Offset, b: Offset) = assertTrue((a - b).getDistance() < 1.5f, "$a is not $b")

    /** A rectangle in the middle of the page, and one joined to its right side. */
    private fun joined(): Pair<String, String> {
        core.addShape(note, page().id, "Rectangle", 1)
        val first = page().strokes.single().id
        core.scaleObject(note, page().id, first, .5f)
        val second = core.addNextShape(note, page().id, first, "Down", "Diamond")
        assertTrue(second.isNotEmpty())
        return first to second
    }

    @Test fun aShapeAddedFromAnArrowButtonIsJoinedAndTheArrowFollowsBoth() {
        val (first, second) = joined()
        assertEquals(3, page().strokes.size)
        assertNear(box(first).bottomCenter, start())
        assertNear(box(second).topCenter, end())

        core.moveObjects(note, page().id, listOf(second), .15f, .05f)
        assertNear(box(first).bottomCenter, start())
        assertNear(box(second).topCenter, end())

        core.scaleObject(note, page().id, first, .7f)
        assertNear(box(first).bottomCenter, start())
    }

    @Test fun thereIsNoRoomPastTheEdgeOfAPage() {
        val (_, second) = joined()
        core.moveObjects(note, page().id, listOf(second), 0f, 1f)
        val before = page()
        assertEquals("", core.addNextShape(note, before.id, second, "Down", ""))
        assertEquals(before, page())
    }

    @Test fun wordsStayOnTheirArrowAndGoWithIt() {
        val (first, second) = joined()
        core.writeOn(note, page().id, arrow().id, "yes", 14f)
        core.writeOn(note, page().id, first, "Start here", 18f)
        val word = core.wordsOn(note, page().id, arrow().id)!!
        assertEquals("yes", word.text)
        assertEquals("Start here", core.wordsOn(note, page().id, first)!!.text.replace('\n', ' '))

        core.moveObjects(note, page().id, listOf(second), .2f, .1f)
        assertEquals("yes", core.wordsOn(note, page().id, arrow().id)?.text)
        assertNotEquals(word.y, core.wordsOn(note, page().id, arrow().id)!!.y)
        core.moveObjects(note, page().id, listOf(first), -.1f, 0f)
        assertEquals("Start here", core.wordsOn(note, page().id, first)?.text?.replace('\n', ' '))

        core.removeObjects(note, page().id, listOf(arrow().id))
        assertEquals(listOf("Start here"), page().texts.map { it.text.replace('\n', ' ') })
        core.writeOn(note, page().id, first, " ", 18f)
        assertTrue(page().texts.isEmpty())
    }

    @Test fun anEndIsPulledOffAndPutOnAgainAndARunIsMovedByHand() {
        val (_, second) = joined()
        val loose = Offset(.9f, .9f)
        core.placeConnector(note, page().id, arrow().id, "end", -1, loose.x, loose.y, 1f)
        assertNear(Offset(540f, 864f), end())
        core.moveObjects(note, page().id, listOf(second), .02f, 0f)
        assertNear(Offset(540f, 864f), end())

        val target = box(second).centerRight
        val shown = core.previewConnector(note, page().id, arrow().id, "end", -1, target.x / 600f, target.y / 960f, 1f)!!
        assertEquals("Right", shown.target?.nearest)
        core.placeConnector(note, page().id, arrow().id, "end", -1, target.x / 600f, target.y / 960f, 1f)
        assertNear(target, end())

        val run = core.connectHandles(note, page().id, arrow().id, 1f).first { it.part == "run" }
        core.placeConnector(note, page().id, arrow().id, "run", run.run, run.x + .1f, run.y + .06f, 1f)
        assertTrue(core.connectorIsBent(note, page().id, arrow().id))
        core.straightenConnector(note, page().id, arrow().id)
        assertFalse(core.connectorIsBent(note, page().id, arrow().id))
        assertNear(target, end())
    }

    @Test fun anArrowPulledFromAShapeTakesTheUsualStyleAndLinesOfTheMenuAreConnectors() {
        val usual = ConnectorStyle(ConnectorPath.Curved, ConnectorEnd.Circle, ConnectorEnd.Bar)
        core.connectorDefault = usual
        core.addShape(note, page().id, "Rectangle", 1)
        val shape = page().strokes.single().id
        assertEquals(setOf("Up", "Right", "Down", "Left"), core.connectHandles(note, page().id, shape, .1f).map { it.part }.toSet())
        core.placeConnector(note, page().id, shape, "Down", -1, .5f, .9f, 1f)
        assertEquals(usual, ShapeConnections.style(arrow()))
        core.styleConnector(note, page().id, arrow().id, usual.copy(path = ConnectorPath.Straight), -65536, 99f, "dashed")
        assertEquals(16f, arrow().width)
        assertEquals(ConnectorPath.Straight, ShapeConnections.style(arrow())!!.path)

        core.addShape(note, page().id, "Arrow", 1)
        assertEquals(2, page().strokes.count { isArrow(it) })
        assertNull(core.wordsOn(note, page().id, shape))
    }

    @Test fun aStampIsFilledThroughAnyOfItsClosedLinesAndAnArrowNever() {
        val stamp = InkStroke("Pen", 1, 2f, square(.1f) + square(.5f), engine = "shape-v1", variant = "stamp", id = "stamp")
        assertTrue(canFill(stamp))
        assertFalse(canFill(stamp.copy(points = stamp.points.take(3))))
        core.addShape(note, page().id, "Arrow", 1)
        assertFalse(canFill(arrow()))
    }

    private fun square(at: Float) = listOf(0f to 0f, .2f to 0f, .2f to .2f, 0f to .2f, 0f to 0f)
        .mapIndexed { i, (x, y) -> InkPoint(at + x, at + y, if (i == 0) 0f else 1f, 0) }

    @Test fun largeTextIsNeverShrunkByResizingIt() {
        val id = core.addText(note, page().id, "Big")
        core.styleText(note, page().id, id, 500f, -1, false, false, false, "Start", 1.25f)
        assertEquals(96f, page().texts.single().size)
        core.scaleObject(note, page().id, id, 3f)
        assertEquals(288f, page().texts.single().size)
        core.scaleObject(note, page().id, id, 3f)
        assertEquals(400f, page().texts.single().size)
        core.styleText(note, page().id, id, 300f, -1, false, false, false, "Start", 1.25f)
        assertEquals(300f, page().texts.single().size)
    }

    @Test fun aDownloadedZipGivesTheRegularStyleOfEachFamilyUnderItsOwnName() {
        val zip = "$directory/fonts.zip"
        FileSystem.SYSTEM.write(zip.toPath()) {
            write(storedZip("../../Roboto-Bold.ttf" to "bold", "static/Roboto-Regular.ttf" to "regular", "Caveat-VariableFont_wght.ttf" to "caveat", "OFL.txt" to "words"))
        }
        val fonts = unpackFonts(zip, "$directory/out")
        assertEquals(mapOf("Roboto" to "regular", "Caveat" to "caveat"), fonts.associate { font -> font.name to FileSystem.SYSTEM.read(font.path.toPath()) { readUtf8() } })
        assertTrue(fonts.all { it.path.startsWith("$directory/out/") && ".." !in it.path })
        FileSystem.SYSTEM.write(zip.toPath()) { writeUtf8("not a zip") }
        assertTrue(unpackFonts(zip, "$directory/out").isEmpty())
    }

    /** An uncompressed ZIP; nothing here checks its checksums. */
    private fun storedZip(vararg files: Pair<String, String>): ByteArray {
        val body = okio.Buffer(); val index = okio.Buffer()
        files.forEach { (name, text) ->
            val at = body.size.toInt()
            fun head(out: okio.Buffer) {
                out.writeShortLe(0).writeShortLe(0).writeShortLe(0).writeShortLe(0x21).writeIntLe(0)
                    .writeIntLe(text.length).writeIntLe(text.length).writeShortLe(name.length).writeShortLe(0)
            }
            body.writeIntLe(0x04034b50).writeShortLe(20); head(body); body.writeUtf8(name).writeUtf8(text)
            index.writeIntLe(0x02014b50).writeShortLe(20).writeShortLe(20); head(index)
            index.writeShortLe(0).writeShortLe(0).writeShortLe(0).writeIntLe(0).writeIntLe(at).writeUtf8(name)
        }
        val start = body.size.toInt(); val size = index.size.toInt()
        body.writeAll(index)
        body.writeIntLe(0x06054b50).writeShortLe(0).writeShortLe(0).writeShortLe(files.size).writeShortLe(files.size).writeIntLe(size).writeIntLe(start).writeShortLe(0)
        return body.readByteArray()
    }
}
