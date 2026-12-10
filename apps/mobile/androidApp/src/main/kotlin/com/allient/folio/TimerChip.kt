package com.allient.folio

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
 * The timer over the page: round and time left, pause or resume, and stop. Each new round and the end give a buzz and a
 * short tone (no permission needed); the end is announced once.
 */
@Composable
internal fun TimerChip(run: TimerRun, onChange: (TimerRun) -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val plan = FocusTimer.byId(run.plan) ?: return
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(run) { while (true) { now = SystemClock.elapsedRealtime(); if (run.paused) break; delay(250) } }
    val state = FocusTimer.state(plan, run.elapsed(now))
    val haptics = LocalHapticFeedback.current
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { tone?.release() } }
    // A buzz and a beep when a round starts (not the first) and when time is up.
    val mark = if (state.finished) -1 else state.round
    val seen = remember { mutableListOf(mark) }
    LaunchedEffect(mark) {
        if (mark !in seen) { seen += mark; haptics.performHapticFeedback(HapticFeedbackType.LongPress); tone?.startTone(if (mark == -1) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, 300) }
    }
    Surface(modifier.testTag("timer-chip"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val label = when {
                state.finished -> stringResource(R.string.timer_done)
                plan.rounds > 1 -> stringResource(R.string.timer_round, state.round, plan.rounds, FocusTimer.clock(state.secondsLeft))
                else -> FocusTimer.clock(state.secondsLeft)
            }
            Text(label, Modifier.padding(end = 4.dp).semantics { if (state.finished) liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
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
