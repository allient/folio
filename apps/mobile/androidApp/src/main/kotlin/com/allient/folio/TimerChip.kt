package com.allient.folio

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** A running editor timer: when it started (elapsedRealtime) and, while paused, how far it had got. Saved as plain longs. */
internal data class TimerRun(val plan: String, val startedAt: Long, val pausedAt: Long = -1L) {
    val paused get() = pausedAt >= 0
    fun elapsed(now: Long = SystemClock.elapsedRealtime()) = (if (paused) pausedAt else now) - startedAt
    fun pause(now: Long = SystemClock.elapsedRealtime()) = if (paused) this else copy(pausedAt = now)
    fun resume(now: Long = SystemClock.elapsedRealtime()) = if (!paused) this else copy(startedAt = startedAt + (now - pausedAt), pausedAt = -1L)
}

/**
 * The timer over the page: a clock and the time left (drag them to move the timer, it is remembered), pause or resume, and
 * stop. Each new round and the end give a buzz and a short tone (no permission needed); the end is announced once.
 * It rests at the bottom right; [offsetX] and [offsetY] are how far it was dragged from there (zero or negative).
 */
@Composable
internal fun TimerChip(run: TimerRun, onChange: (TimerRun) -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val plan = FocusTimer.byId(run.plan) ?: return
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(run) { while (true) { now = SystemClock.elapsedRealtime(); if (run.paused) break; delay(250) } }
    val state = FocusTimer.state(plan, run.elapsed(now))
    val haptics = LocalHapticFeedback.current
    // The alarm stream: a timer should be heard in silent mode too, and it is louder than a notification beep.
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull() }
    var flashing by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { tone?.release() } }
    // A buzz and a beep when a round starts (not the first) and when time is up.
    val mark = if (state.finished) -1 else state.round
    val seen = remember { mutableListOf(mark) }
    LaunchedEffect(mark) {
        if (mark !in seen) {
            seen += mark
            // Many tablets have no vibration motor, so the chip also flashes and the beeps are repeated: two for a round, three at the end.
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            flashing = true
            repeat(if (mark == -1) 3 else 2) { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 350); delay(550) }
            delay(700); flashing = false
        }
    }
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    var offsetX by remember { mutableFloatStateOf(preferences.getFloat(TIMER_X, 0f)) }
    var offsetY by remember { mutableFloatStateOf(preferences.getFloat(TIMER_Y, 0f)) }
    var chipWidth by remember { mutableFloatStateOf(0f) }
    var chipHeight by remember { mutableFloatStateOf(0f) }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    // Never further than the screen allows, so a smaller window or a rotation cannot leave it out of reach.
    val reachX = (with(density) { configuration.screenWidthDp.dp.toPx() } - chipWidth - with(density) { 24.dp.toPx() }).coerceAtLeast(0f)
    val reachY = (with(density) { configuration.screenHeightDp.dp.toPx() } - chipHeight - with(density) { 24.dp.toPx() }).coerceAtLeast(0f)
    val x = offsetX.coerceIn(-reachX, 0f); val y = offsetY.coerceIn(-reachY, 0f)
    val moveLabel = stringResource(R.string.timer_move)
    Surface(modifier.offset { IntOffset(x.toInt(), y.toInt()) }.onSizeChanged { chipWidth = it.width.toFloat(); chipHeight = it.height.toFloat() }.testTag("timer-chip"), shape = RoundedCornerShape(24.dp), color = if (flashing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // The clock and the time are the handle: dragging them moves the timer, the buttons keep their taps.
            Row(Modifier.heightIn(min = 48.dp).semantics { contentDescription = moveLabel }.testTag("timer-handle")
                .pointerInput(reachX, reachY) {
                    detectDragGestures(onDragEnd = { preferences.edit().putFloat(TIMER_X, offsetX.coerceIn(-reachX, 0f)).putFloat(TIMER_Y, offsetY.coerceIn(-reachY, 0f)).apply() }) { change, drag ->
                        change.consume()
                        offsetX = (offsetX.coerceIn(-reachX, 0f) + drag.x).coerceIn(-reachX, 0f); offsetY = (offsetY.coerceIn(-reachY, 0f) + drag.y).coerceIn(-reachY, 0f)
                    }
                }.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InkSymbol(InkIcon.Timer, Modifier.size(20.dp))
                TimerLabel(state, plan)
            }
            if (!state.finished) TextButton({ onChange(if (run.paused) run.resume() else run.pause()) }, Modifier.heightIn(min = 48.dp).testTag("timer-pause")) {
                Text(stringResource(if (run.paused) R.string.timer_resume else R.string.timer_pause), maxLines = 1)
            }
            TextButton(onStop, Modifier.heightIn(min = 48.dp).testTag("timer-stop")) { Text(stringResource(if (state.finished) R.string.editor_study_done else R.string.timer_stop), maxLines = 1) }
        }
    }
}

/** The name of a timer preset. */
@Composable
internal fun timerPlanName(id: String): String = when (id) {
    "crazy-8s" -> stringResource(R.string.timer_crazy_8s)
    "focus-25" -> stringResource(R.string.timer_focus)
    "minutes-5" -> stringResource(R.string.timer_minutes, 5)
    "minutes-10" -> stringResource(R.string.timer_minutes, 10)
    else -> stringResource(R.string.timer_minutes, 15)
}

private const val TIMER_X = "timerChipX"
private const val TIMER_Y = "timerChipY"

/** Round and time left, or "Done". */
@Composable
private fun TimerLabel(state: FocusTimer.State, plan: FocusTimer.Plan) {
    val label = when {
        state.finished -> stringResource(R.string.timer_done)
        plan.rounds > 1 -> stringResource(R.string.timer_round, state.round, plan.rounds, FocusTimer.clock(state.secondsLeft))
        else -> FocusTimer.clock(state.secondsLeft)
    }
    Text(label, Modifier.padding(end = 4.dp).semantics { if (state.finished) liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp,
        fontWeight = FontWeight.Medium, maxLines = 1, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
}
