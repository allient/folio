package com.allient.folio

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The home screen widget and the summary it reads, without a launcher. The person's own summary is put back afterwards. */
@RunWith(AndroidJUnit4::class)
class StudyReminderTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = StudySummaryStore(context)
    private lateinit var before: StudySummary

    @Before fun keep() { before = store.read() }
    @After fun putBack() { store.write(before) }

    private fun widget(): View {
        lateinit var view: View
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val parent = FrameLayout(context)
            view = StudyWidget.views(context).apply(context, parent)
            val density = context.resources.displayMetrics.density
            view.measure(View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((112 * density).toInt(), View.MeasureSpec.EXACTLY))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val picture = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(picture))
            java.io.File(context.cacheDir, "widget-test.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    private fun text(view: View, id: Int) = view.findViewById<TextView>(id).text.toString()

    @Test fun theWidgetSaysWhatIsDueAndWhatWasOpen() {
        store.write(StudySummary(mapOf(0 to 2, studyToday() to 3, studyToday() + 1 to 9), LastOpened("note", "a", "Cardiology")))
        val view = widget()
        assertEquals(context.resources.getQuantityString(R.plurals.cards_to_review, 5, 5), text(view, R.id.widget_cards))
        assertTrue(text(view, R.id.widget_last).contains("Cardiology"))
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_mark).visibility)
        val smallest = 48 * context.resources.displayMetrics.density - 1
        for (id in listOf(R.id.widget_cards_row, R.id.widget_last, R.id.widget_new)) assertTrue(view.findViewById<View>(id).height >= smallest)
    }

    @Test fun anEmptyLibraryStillMakesAUsefulWidget() {
        store.write(StudySummary())
        val view = widget()
        assertEquals(context.getString(R.string.widget_nothing_due), text(view, R.id.widget_cards))
        assertEquals(context.getString(R.string.widget_open_folio), text(view, R.id.widget_last))
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_mark).visibility)
    }

    @Test fun theSummaryCountsLiveCardsOnly() {
        fun note(id: String, deleted: Long, opened: Long) = Notebook(id = id, title = id, openedAt = opened, deletedAt = deleted,
            pages = listOf(NotebookPage(blocks = listOf(InkBlock(kind = InkBlock.Cover), InkBlock(kind = InkBlock.Sticky)))))
        val summary = studySummary(listOf(note("a", 0, 10), note("b", 5, 99), note("c", 0, 20)), emptyList())
        assertEquals(2, summary.due(studyToday()))
        assertEquals(LastOpened("note", "c", "c"), summary.last)
        assertEquals("the cards of a note that was left out are not counted", 1, studySummary(listOf(note("a", 0, 10), note("c", 0, 20)), emptyList(), setOf("a")).due(studyToday()))
    }

    @Test fun aSummaryIsWrittenOnlyWhenItChanged() {
        val summary = StudySummary(mapOf(7 to 1), LastOpened("book", "b", "Atlas"))
        store.write(summary)
        assertEquals(false, store.write(summary))
        assertEquals(summary, store.read())
    }
}
