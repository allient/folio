package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat

/** Holding the pen still in a notebook: at the start of a touch it can erase; [millis] is the wait, also of Hold to perfect shapes (issue #45). */
internal data class HoldGestures(val erases: Boolean = false, val millis: Long = DEFAULT_MILLIS) {
    companion object {
        const val DEFAULT_MILLIS = 600L
        val delays = listOf(400L, 600L, 800L, 1000L)
        private const val ERASES = "holdErases"
        private const val MILLIS = "holdMillis"

        fun read(preferences: SharedPreferences) = HoldGestures(preferences.getBoolean(ERASES, false),
            preferences.getLong(MILLIS, DEFAULT_MILLIS).takeIf { it in delays } ?: DEFAULT_MILLIS)

        fun write(preferences: SharedPreferences, holds: HoldGestures) =
            preferences.edit().putBoolean(ERASES, holds.erases).putLong(MILLIS, holds.millis).apply()
    }
}

/** The saved choices, written back when they change. */
@Composable
internal fun rememberHoldGestures(preferences: SharedPreferences): MutableState<HoldGestures> {
    val holds = remember { mutableStateOf(HoldGestures.read(preferences)) }
    LaunchedEffect(holds.value) { HoldGestures.write(preferences, holds.value) }
    return holds
}

/** Hold to erase and, while either hold gesture is on, how long to hold. */
@Composable
internal fun HoldGestureSettings(holds: HoldGestures, shapes: Boolean, onChange: (HoldGestures) -> Unit) {
    ToolToggle(stringResource(R.string.editor_hold_erases), stringResource(R.string.editor_hold_erases_detail), holds.erases) { onChange(holds.copy(erases = it)) }
    if (!holds.erases && !shapes) return
    val seconds = remember { NumberFormat.getNumberInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 } }
    Column {
        Text(stringResource(R.string.editor_hold_time), fontSize = 13.sp, color = ChromeInk)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HoldGestures.delays.forEach { choice ->
                FilterChip(holds.millis == choice, { onChange(holds.copy(millis = choice)) },
                    { Text(stringResource(R.string.editor_hold_seconds, seconds.format(choice / 1000.0))) }, Modifier.testTag("hold-time-$choice"))
            }
        }
    }
}
