package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The sample of Convert to text was light words on a white card in the dark theme (issue #35). */
@RunWith(AndroidJUnit4::class)
class ConvertedSampleTest {
    @After fun light() { FolioColors.dark = false }

    @Test fun theSampleCanBeReadInTheDarkTheme() {
        for (paper in listOf("dark", "", "beige")) ActivityScenario.launch(ReaderActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                FolioColors.dark = true
                activity.setContent { Box(Modifier.padding(top = 100.dp)) { ConvertedSample("Sample HHHH", FontChoice(), if (paper == "dark") PagePaper.LIGHT_INK else 0xFF232927.toInt(), paper) } }
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync(); Thread.sleep(500)
            screen.onActivity { activity ->
                val view = activity.window.decorView
                val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
                File(activity.cacheDir, "sample-$paper.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 90, it) }
                val behind = PagePaper.argb(paper); val density = activity.resources.displayMetrics.density
                // The lines through the words: paper, with something on it that stands out.
                val colours = (112..136).flatMap { y -> (20..180).map { x -> picture.getPixel((x * density).toInt(), (y * density).toInt()) } }
                assertTrue("$paper: no paper", colours.count { it == behind } > colours.size / 3)
                assertTrue("$paper: words do not show", colours.count { PagePaper.contrast(it, behind) > 7f } > 50)
            }
        }
    }
}
