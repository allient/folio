package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The bar over the page while covers are drawn ([covering]) or studied: a hint or the revealed count, and the way out.
 * The count is announced as it changes, since it is the only feedback for a reveal besides the page itself.
 */
@Composable
internal fun StudyBar(
    covering: Boolean,
    revealed: Int,
    total: Int,
    onRevealAll: () -> Unit,
    onHideAll: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.widthIn(max = 560.dp).testTag("study-bar"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                when {
                    covering -> stringResource(R.string.editor_study_drag_hint)
                    revealed == 0 -> stringResource(R.string.editor_study_tap_hint)
                    else -> stringResource(R.string.editor_study_progress, revealed, total)
                },
                Modifier.weight(1f, fill = false).padding(end = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!covering && total > 0) {
                if (revealed < total) TextButton(onRevealAll, Modifier.testTag("study-reveal-all")) { Text(stringResource(R.string.editor_study_reveal_all), maxLines = 1) }
                else TextButton(onHideAll, Modifier.testTag("study-hide-all")) { Text(stringResource(R.string.editor_study_hide_all), maxLines = 1) }
            }
            TextButton(onDone, Modifier.testTag("study-done")) { Text(stringResource(R.string.editor_study_done), maxLines = 1) }
        }
    }
}
