package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LowLatencyInkTest {
    @Test
    fun maliGpusBeforeAndroid14DrawLiveInkWithoutTheFrontBufferedLayer() {
        assertFalse(LowLatencyInk.safeFor(33) { "Mali-G57 MC2" })
        assertFalse(LowLatencyInk.safeFor(29) { "mali-g76" })
        assertTrue(LowLatencyInk.safeFor(33) { "Adreno (TM) 618" })
        assertTrue(LowLatencyInk.safeFor(34) { error("Android 14 never needs the GPU name") })
        assertTrue(LowLatencyInk.safeFor(28) { error("Android 9 has no front-buffered layer") })
        assertTrue(LowLatencyInk.safeFor(33) { "" })
    }

    @Test
    fun readingTheGpuNameLeavesTheAppRendererWorking() {
        val first = LowLatencyInk.queryRenderer()
        assertTrue("GL_RENDERER should be readable on a device", first.isNotBlank())
        // The shared EGL display must still work after the query: a second context comes up the same.
        assertTrue(LowLatencyInk.queryRenderer() == first)
    }
}
