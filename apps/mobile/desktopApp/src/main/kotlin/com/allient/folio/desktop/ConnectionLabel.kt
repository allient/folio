package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.connected
import com.allient.folio.desktop.resources.disconnected
import com.allient.folio.desktop.resources.synced_at
import com.allient.folio.desktop.resources.synced_on
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Whether the tablet is there: a green or a red dot and the word, which says it to those who don't tell the two apart. */
@Composable
internal fun ConnectionLabel(on: Boolean, modifier: Modifier = Modifier) = Row(modifier.testTag(if (on) "connected" else "disconnected").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Box(Modifier.size(9.dp).background(if (on) FolioColors.Online else FolioColors.Offline, CircleShape))
    Text(stringResource(if (on) Res.string.connected else Res.string.disconnected), style = type(14, FontWeight.SemiBold), color = FolioColors.Ink, maxLines = 1)
}

/** When the notes here were last the same as on the tablet: the time, and the day unless it is [today]. */
@Composable
internal fun syncedText(at: Long, today: LocalDate = LocalDate.now()): String {
    val then = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return if (then.toLocalDate() == today) stringResource(Res.string.synced_at, then.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
    else stringResource(Res.string.synced_on, then.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)))
}
