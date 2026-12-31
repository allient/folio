package com.allient.folio

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class FolioApplication : Application() {
    override fun onCreate() { super.onCreate(); AppLock.install(this) }
}

/**
 * The app lock: Folio asks for the device's own fingerprint, face, PIN, pattern or password when it opens and after
 * [GRACE_MS] away. It watches every activity, so a book, a board or a file opened from another app is covered too. It keeps
 * people out of the app; it does not encrypt what is stored (Android's own storage encryption does that).
 */
internal object AppLock {
    /** Long enough for the camera or a file picker, which are other apps. */
    const val GRACE_MS = 60_000L
    private const val PREFERENCES = "app-lock"
    private const val ENABLED = "enabled"

    var locked = false; private set
    private var started = 0
    private var leftAt = 0L

    fun enabled(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    /** Whether the device has a screen lock to ask for. Without one Folio stays open, or nobody could get in again. */
    fun available(context: Context) = screenLock?.invoke() ?: context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    /** Stands in for the device's screen lock in tests. */
    internal var screenLock: (() -> Boolean)? = null

    fun set(activity: Activity, on: Boolean) {
        activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply()
        locked = false
        cover(activity)
        StudyWidget.refresh(activity)
    }

    fun unlock() { locked = false }
    internal fun lock() { locked = true }

    fun install(app: Application) {
        locked = enabled(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) returned(enabled(app), leftAt, SystemClock.elapsedRealtime())
                if (locked && !available(app)) locked = false
                cover(activity)
            }
            override fun onActivityResumed(activity: Activity) {
                cover(activity)
                if (locked && activity !is LockActivity) activity.startActivity(Intent(activity, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
            }
            override fun onActivityStopped(activity: Activity) { if (--started == 0) leftAt = SystemClock.elapsedRealtime() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Folio comes to the front again: it locks when it was away for longer than [GRACE_MS]. */
    internal fun returned(enabled: Boolean, leftAt: Long, now: Long) { if (enabled && leftAt > 0 && now - leftAt > GRACE_MS) locked = true }

    /** Nothing shows through while locked, and the list of recent apps shows no notes while the lock is on. */
    private fun cover(activity: Activity) {
        val on = enabled(activity)
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!on)
        else if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        activity.window.decorView.visibility = if (locked && activity !is LockActivity) View.INVISIBLE else View.VISIBLE
    }

    /** The system's own screen that checks the fingerprint, face, PIN, pattern or password; null without a screen lock. */
    @Suppress("DEPRECATION") // BiometricPrompt needs API 28 and falls back to this screen for a PIN; this one works on every version.
    fun check(context: Context): Intent? = context.getSystemService(KeyguardManager::class.java)
        .createConfirmDeviceCredentialIntent(context.getString(R.string.app_lock_title), context.getString(R.string.app_lock_text))
}

/** What stands over Folio while it is locked. It asks at once; the button asks again. */
class LockActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocales.wrap(newBase))
    private var asking = false
    private val check = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        asking = false
        if (result.resultCode == RESULT_OK) open()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asking = savedInstanceState?.getBoolean("asking") == true
        enableEdgeToEdge()
        // Back leaves Folio; what is under this screen stays out of reach.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent {
            val style = HomePreferencesStore(this).read()
            FolioTheme(style) {
                ThemedWindow(folioDark(style))
                Column(Modifier.fillMaxSize().background(FolioColors.Background).testTag("app-lock").padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    InkSymbol(InkIcon.Lock, Modifier.size(40.dp), FolioColors.Ink)
                    Text(stringResource(R.string.app_lock_title), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                    Button(::ask, Modifier.heightIn(min = 48.dp).testTag("app-lock-open")) { Text(stringResource(R.string.app_lock_open)) }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); if (!AppLock.locked) open() else if (!asking) ask() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putBoolean("asking", asking) }

    private fun ask() {
        if (!AppLock.available(this)) return open()
        val intent = AppLock.check(this) ?: return
        asking = true; check.launch(intent)
    }

    private fun open() { AppLock.unlock(); finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
}

/** Turns the app lock on or off, once the device's own check says it is the owner who asks. */
@Composable
internal fun rememberAppLockChange(onChanged: () -> Unit): (Boolean) -> Unit {
    val activity = LocalContext.current as Activity
    var wanted by rememberSaveable { mutableStateOf(false) }
    var needsScreenLock by remember { mutableStateOf(false) }
    val check = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) { AppLock.set(activity, wanted); if (wanted) AppAnalytics.event("app_lock_on"); onChanged() }
    }
    // This stands beside the library, outside its theme.
    if (needsScreenLock) FolioTheme(HomePreferencesStore(activity).read()) {
        AlertDialog(onDismissRequest = { needsScreenLock = false }, title = { Text(stringResource(R.string.app_lock_needs_title)) },
            text = { Text(stringResource(R.string.app_lock_needs_text)) },
            confirmButton = { TextButton({ needsScreenLock = false; runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) } }) { Text(stringResource(R.string.main_settings)) } },
            dismissButton = { TextButton({ needsScreenLock = false }) { Text(stringResource(R.string.reader_cancel)) } })
    }
    return { on ->
        wanted = on
        val intent = AppLock.check(activity)
        if (intent != null) check.launch(intent)
        else if (on) needsScreenLock = true
        else { AppLock.set(activity, false); onChanged() }
    }
}
