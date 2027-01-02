package com.allient.folio.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.drawWhatsNewRocket
import com.allient.folio.drawWhatsNewSky
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * What the newest version brought, shown once after an update. For a release with something to tell, change the lines (in
 * every language) and raise [RELEASE]; a release that leaves it alone shows nothing.
 */
object WhatsNew {
    const val RELEASE = 68

    internal val lines = listOf(Res.string.whats_new_calendar, Res.string.whats_new_notes, Res.string.whats_new_books, Res.string.whats_new_study, Res.string.whats_new_library)

    /** [seen] is the release told last, null when nothing was ever told; [updated] is false on a fresh install, where all is new. */
    fun due(seen: Int?, updated: Boolean): Boolean = if (seen == null) updated else seen < RELEASE
}

private val BannerHeight = 132.dp
/** How far the rocket flies out over the top of the card. */
private val RocketRoom = 44.dp

@Composable
internal fun WhatsNewDialog(version: String, onClose: () -> Unit) {
    val flight = remember { Animatable(0f) }
    LaunchedEffect(Unit) { flight.animateTo(1f, tween(1100, delayMillis = 150, easing = FastOutSlowInEasing)) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            val tallest = maxHeight - RocketRoom
            Box(Modifier.widthIn(max = 460.dp).fillMaxWidth().testTag("whats-new")) {
                FolioDialogSurface(Modifier.padding(top = RocketRoom).fillMaxWidth().heightIn(max = tallest)) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(BannerHeight)) {
                            Canvas(Modifier.matchParentSize().clipToBounds()) { drawWhatsNewSky() }
                            Column(Modifier.fillMaxWidth(.6f).padding(start = 24.dp, top = 20.dp)) {
                                Text(stringResource(Res.string.whats_new_title), Modifier.semantics { heading() }, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = FolioColors.OnStage)
                                if (version.isNotBlank()) Text("Folio $version", Modifier.padding(top = 3.dp), fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.OnStage.copy(alpha = .85f))
                            }
                        }
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            WhatsNew.lines.forEachIndexed { index, line ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                                        Text("${index + 1}", fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(stringResource(line), Modifier.weight(1f).padding(top = 1.dp), fontSize = 15.sp, lineHeight = 22.sp, color = HomeInk)
                                }
                            }
                        }
                        Button(onClick = onClose, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp).height(48.dp).widthIn(min = 176.dp).testTag("whats-new-close"), shape = RoundedCornerShape(24.dp)) {
                            Text(stringResource(Res.string.whats_new_close), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Canvas(Modifier.fillMaxWidth().height(RocketRoom + BannerHeight)) { drawWhatsNewRocket(flight.value) }
            }
        }
    }
}
