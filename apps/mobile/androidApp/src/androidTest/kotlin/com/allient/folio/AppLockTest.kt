package com.allient.folio

import android.app.Activity
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The lock screen over the app. The device's own check (fingerprint, PIN) is not part of these tests. */
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @After fun tearDown() { AppLock.screenLock = null; AppLock.unlock() }

    private fun front(): Activity? {
        var found: Activity? = null
        instrumentation.runOnMainSync { found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return found
    }
    private fun until(what: String, check: () -> Boolean) {
        repeat(100) { if (check()) return; Thread.sleep(50) }
        fail(what)
    }

    @Test fun whileLockedOnlyTheLockScreenShows() {
        AppLock.screenLock = { true }; AppLock.lock()
        ActivityScenario.launch(PenButtonTestActivity::class.java).use {
            until("the lock screen comes to the front") { front() is LockActivity }
            Thread.sleep(500)
            instrumentation.uiAutomation.takeScreenshot()?.let { shot -> File(instrumentation.targetContext.cacheDir, "lock-test.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
            it.onActivity { under -> assertEquals("what is under it is hidden", View.INVISIBLE, under.window.decorView.visibility) }
            instrumentation.runOnMainSync { AppLock.unlock() }
            val lock = front()!!; instrumentation.runOnMainSync { lock.finish() }
            until("the app is back") { front() is PenButtonTestActivity }
            it.onActivity { under -> assertEquals(View.VISIBLE, under.window.decorView.visibility) }
        }
    }

    @Test fun aDeviceWithoutAScreenLockStaysOpen() {
        AppLock.screenLock = { false }; AppLock.lock()
        ActivityScenario.launch(PenButtonTestActivity::class.java).use {
            until("the app is in front") { front() is PenButtonTestActivity }
            assertFalse(AppLock.locked)
        }
    }
}
