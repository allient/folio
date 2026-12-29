package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/** Global curves opened from Preferences has the app's theme, whatever the device's: it was light under light text in the dark theme (issue #51). */
class DialogThemeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val preferences = context.getSharedPreferences("home-preferences", Context.MODE_PRIVATE)
    private val savedTheme = preferences.getString("theme", null)

    @After fun tearDown() { preferences.edit().apply { if (savedTheme == null) remove("theme") else putString("theme", savedTheme) }.commit() }

    @Test fun globalCurvesIsDarkInTheDarkTheme() = curves("dark") { background, ink ->
        assertTrue("dark dialog: $background", background < .2f)
        assertTrue("light text: $ink", ink > .7f)
    }

    @Test fun globalCurvesIsLightInTheLightTheme() = curves("light") { background, ink ->
        assertTrue("light dialog: $background", background > .8f)
        assertTrue("dark text: $ink", ink < .3f)
    }

    /** Opens the dialog in [theme] and gives how light its surface and the title on it are. */
    private fun curves(theme: String, check: (background: Float, ink: Float) -> Unit) {
        preferences.edit().putString("theme", theme).commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            await("the library") { tag("nav-preferences") != null }
            click(tag("nav-preferences"))
            await("the pen settings") {
                tag("pref-pen-pressure") != null || run { tag("preferences-screen")?.let(::scroll); false }
            }
            click(tag("pref-pen-pressure"))
            val title = context.getString(R.string.tools_curves_title)
            await("the dialog") { find { it.text?.toString() == title } != null }
            Thread.sleep(800)
            val at = Rect().also(requireNotNull(find { it.text?.toString() == title })::getBoundsInScreen)
            val picture = instrumentation.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            val background = Color.luminance(picture.getPixel(at.left - 6, at.centerY()))
            // The title's own pixels furthest from the surface are its ink.
            var ink = background
            for (x in at.left until at.left + minOf(at.width(), at.height() * 4)) for (y in at.top until at.bottom) {
                val light = Color.luminance(picture.getPixel(x, y))
                if (kotlin.math.abs(light - background) > kotlin.math.abs(ink - background)) ink = light
            }
            picture.recycle()
            check(background, ink)
        }
    }

    private fun scroll(node: AccessibilityNodeInfo) {
        fun scrollable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? = if (n.isScrollable) n else (0 until n.childCount).firstNotNullOfOrNull { n.getChild(it)?.let(::scrollable) }
        val page = scrollable(node) ?: return
        // At the end it starts over, and each step comes to rest before the next look: a row passed in motion was never found again.
        if (!page.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) while (page.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) Thread.sleep(500)
        Thread.sleep(700)
    }

    private fun click(node: AccessibilityNodeInfo?) {
        var target = requireNotNull(node)
        while (!target.isClickable) target = requireNotNull(target.parent)
        assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        Thread.sleep(700)
    }

    private fun tag(tag: String) = find { it.viewIdResourceName?.endsWith(tag) == true }
    private fun find(wanted: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            // Before Android 14 the cache cannot be cleared: a row scrolled into view was missing until its parent was read anew.
            android.os.Build.VERSION.SDK_INT < 34 && !node.refresh() -> null
            wanted(node) -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { search(node.getChild(it)) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return search(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(300) }
    }
}
