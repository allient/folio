package com.allient.folio

import android.view.InputDevice
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookPenKeyTest {
    /** The Lenovo Tab Pen Plus sends its keys on release only, so the notebook's activity must forward releases too (issue #8). */
    @Test
    fun aReleaseOnlyPenKeyReachesTheOpenNotebook() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val previous = PenAwayKeys.handler
                val seen = mutableListOf<PenKey>()
                PenAwayKeys.handler = { seen += it; true }
                try {
                    listOf(600, 601, 603).forEach { code ->
                        activity.dispatchKeyEvent(KeyEvent(1, 1, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_STYLUS))
                    }
                } finally { PenAwayKeys.handler = previous }
                assertEquals(listOf(PenKey.Primary, PenKey.Secondary, PenKey.LongPress), seen)
            }
        }
    }
}
