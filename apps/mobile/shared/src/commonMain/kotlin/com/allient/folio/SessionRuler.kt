package com.allient.folio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import knotes.shared.generated.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * A study session as a ruler: a short mark every five minutes, a tall one where a step ends, and the yellow marker where
 * the session is. The same ruler shows the plan on Today and the time while studying, so a session is learned once.
 * It is a picture of what the text beside it says, so screen readers skip it.
 */
@Composable
fun SessionRuler(steps: List<StudyStep>, position: Float, modifier: Modifier = Modifier, compact: Boolean = false) {
    val at by animateFloatAsState(position.coerceIn(0f, 1f), tween(500), label = "session marker")
    val line = FolioColors.Muted
    val ink = FolioColors.Ink
    val total = steps.sumOf { it.minutes }
    Canvas(modifier.fillMaxWidth().height(if (compact) 14.dp else 32.dp).clearAndSetSemantics {}) {
        if (total <= 0) return@Canvas
        val markerWidth = (if (compact) 8.dp else 13.dp).toPx()
        val left = markerWidth / 2; val width = size.width - markerWidth
        val middle = size.height / 2
        val thin = 1.5.dp.toPx(); val bold = 2.dp.toPx()
        val short = size.height * .16f; val tall = size.height * .34f
        fun x(minutes: Int) = left + width * minutes / total
        drawLine(line.copy(alpha = .55f), Offset(left, middle), Offset(left + width, middle), thin)
        // What is behind the marker is drawn in ink: the time already spent.
        if (at > 0f) drawLine(ink, Offset(left, middle), Offset(left + width * at, middle), bold, StrokeCap.Round)
        val ends = steps.runningFold(0) { sum, step -> sum + step.minutes }.toSet()
        for (minutes in 0..total step StudyPlan.TICK_MINUTES) {
            val end = minutes in ends
            val reach = if (end) tall else short
            drawLine(if (end) ink else line, Offset(x(minutes), middle - reach), Offset(x(minutes), middle + reach), if (end) bold else thin, StrokeCap.Round)
        }
        val height = size.height * if (compact) 1f else .88f
        val corner = CornerRadius(3.dp.toPx())
        val centre = left + width * at
        drawRoundRect(FolioColors.Scrim.copy(alpha = .18f), Offset(centre - markerWidth / 2, middle - height / 2 + 1.dp.toPx()), Size(markerWidth, height), corner)
        drawRoundRect(FolioColors.Marker, Offset(centre - markerWidth / 2, middle - height / 2), Size(markerWidth, height), corner)
    }
}

/** The yellow slip that says "you are here": a page number, or the time left. */
@Composable
fun MarkerChip(text: String, modifier: Modifier = Modifier, large: Boolean = false) {
    Text(text, modifier.clip(RoundedCornerShape(4.dp)).background(FolioColors.Marker).padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 5.dp else 2.dp),
        color = FolioColors.OnMarker, fontSize = if (large) 18.sp else 13.sp, lineHeight = if (large) 22.sp else 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
}

@Composable
fun studyStepName(kind: StudyStepKind): String = stringResource(when (kind) {
    StudyStepKind.Review -> Res.string.study_step_review
    StudyStepKind.Read -> Res.string.study_step_read
    StudyStepKind.Map -> Res.string.study_step_map
    StudyStepKind.Write -> Res.string.study_step_write
})

/**
 * The running session above a notebook or a book: the time left on the marker, what the step is, pause, and the way on.
 * It sits over the page's own bars and takes a fixed height, so nothing on the page moves while the clock runs. When a
 * step's time is over it says so and waits: the page is never taken away in the middle of a sentence.
 */
@Composable
fun SessionBar(run: StudyRun, now: () -> Long, onChange: (StudyRun) -> Unit, onNext: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val step = run.current ?: return
    var time by remember { mutableLongStateOf(now()) }
    LaunchedEffect(run) { while (true) { time = now(); if (run.paused) break; delay(250) } }
    val left = run.secondsLeft(time)
    val up = left == 0
    val next = run.steps.getOrNull(run.step + 1)
    val clock = FocusTimer.clock(left)
    BoxWithConstraints(modifier.fillMaxWidth().background(FolioColors.Background).testTag("session-bar")) {
        val wide = maxWidth >= 720.dp
        Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val endLabel = stringResource(Res.string.study_end)
            IconButton(onEnd, Modifier.size(48.dp).testTag("session-end").semantics { contentDescription = endLabel }) { LucideGlyph(FolioIcons.Close, Modifier.size(20.dp), FolioColors.Muted) }
            val spoken = stringResource(Res.string.study_time_left, clock)
            Box(Modifier.semantics { if (up) liveRegion = LiveRegionMode.Polite }) {
                MarkerChip(if (up) stringResource(Res.string.study_time_up) else clock, Modifier.testTag("session-clock").then(if (up) Modifier else Modifier.semantics { contentDescription = spoken }), large = true)
            }
            Column(Modifier.padding(start = 12.dp).then(if (wide) Modifier.widthIn(max = 220.dp) else Modifier.weight(1f)), verticalArrangement = Arrangement.Center) {
                Text(studyStepName(step.kind), color = FolioColors.Ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (step.title.isNotBlank()) Text(step.title, color = FolioColors.Muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (wide) SessionRuler(run.steps, run.position(time), Modifier.weight(1f).padding(horizontal = 24.dp))
            if (!up) {
                val pauseLabel = stringResource(if (run.paused) Res.string.study_resume else Res.string.study_pause)
                IconButton({ onChange(if (run.paused) run.resume(now()) else run.pause(now())) }, Modifier.size(48.dp).testTag("session-pause").semantics { contentDescription = pauseLabel }) {
                    LucideGlyph(if (run.paused) Lucide.Play else Lucide.Pause, Modifier.size(20.dp), FolioColors.Ink)
                }
            }
            Spacer(Modifier.width(4.dp))
            val nextLabel = if (next == null) stringResource(Res.string.study_finish) else if (wide) stringResource(Res.string.study_next, studyStepName(next.kind)) else studyStepName(next.kind)
            // Quiet while there is time left; the one filled button once the step is over.
            Button(onNext, Modifier.heightIn(min = 44.dp).testTag("session-next"), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                colors = if (up) ButtonDefaults.buttonColors(containerColor = FolioColors.SageStrong, contentColor = FolioColors.OnAccent)
                    else ButtonDefaults.buttonColors(containerColor = FolioColors.Well, contentColor = FolioColors.Ink)) {
                Text(nextLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (!wide) SessionRuler(run.steps, run.position(time), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp), compact = true)
        }
    }
}
