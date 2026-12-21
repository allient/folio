package com.allient.folio

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build

/**
 * Whether Ink's low-latency (front-buffered) layer may be used on this device.
 *
 * On Android 10 to 13 that layer draws with a HardwareRenderer into a single-buffered EGL surface, and Mali drivers
 * refuse `eglSetDamageRegionKHR` on it (EGL_BAD_ACCESS): libhwui then aborts the whole app (`EglManager::damageFrame`,
 * Lenovo and Xiaomi tablets, seconds after a notebook opens). Android 14 and later draw it into a HardwareBuffer
 * without that call. Without the layer, live ink is drawn by the page view itself, as on Android 9 and earlier.
 */
internal object LowLatencyInk {
    private const val PREFS = "device-gpu"

    fun safe(context: Context): Boolean = safeFor(Build.VERSION.SDK_INT) { renderer(context) }

    /** [renderer] is only asked when the Android version needs it. */
    fun safeFor(sdk: Int, renderer: () -> String): Boolean =
        sdk < 29 || sdk >= 34 || !renderer().contains("Mali", ignoreCase = true)

    @Volatile private var cached: String? = null

    /** The GPU's GL_RENDERER, read once per system build and kept in preferences. */
    private fun renderer(context: Context): String {
        cached?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "renderer:${Build.FINGERPRINT}"
        val value = prefs.getString(key, null) ?: queryRenderer().also { prefs.edit().clear().putString(key, it).apply() }
        cached = value
        return value
    }

    /**
     * A 1×1 pbuffer context, current only for this call on the calling thread. The default display is shared with the
     * app's own renderer, so it is never terminated.
     */
    internal fun queryRenderer(): String = try {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) "" else {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, configs, 0, 1, count, 0)
            val config = configs[0]
            if (count[0] < 1 || config == null) "" else {
                val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
                val surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
                try {
                    if (EGL14.eglMakeCurrent(display, surface, surface, context)) GLES20.glGetString(GLES20.GL_RENDERER).orEmpty() else ""
                } finally {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                }
            }
        }
    } catch (error: Exception) {
        AppAnalytics.recordError(error, "gpu_renderer")
        ""
    }
}
