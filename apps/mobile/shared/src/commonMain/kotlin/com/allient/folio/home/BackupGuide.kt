package com.allient.folio.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import knotes.shared.generated.resources.*

private val Pages = listOf(
    Res.string.backup_guide_folder to Res.string.backup_guide_folder_text,
    Res.string.backup_guide_alone to Res.string.backup_guide_alone_text,
    Res.string.backup_guide_kept to Res.string.backup_guide_kept_text,
    Res.string.backup_guide_back to Res.string.backup_guide_back_text,
)

/** How backups work: choose a folder, copies make themselves, what is in them (never the files of the books), getting notes back. */
@Composable
internal fun BackupGuide(onDismiss: () -> Unit) = Guide("backup-guide", Pages, onDismiss) { page, here -> BackupArt(page, here) }

/** The picture of a page, without words; what it shows happens once when the page is [here]. */
@Composable
private fun BackupArt(page: Int, here: Boolean) {
    val done = remember { Animatable(0f) }
    LaunchedEffect(here) { if (here) done.animateTo(1f, tween(900, delayMillis = 250, easing = FastOutSlowInEasing)) else done.snapTo(0f) }
    when (page) {
        // A sheet goes into the folder and stays in sight.
        0 -> Box(Modifier.size(180.dp, 186.dp), contentAlignment = Alignment.BottomCenter) {
            Sheet(Modifier.align(Alignment.TopCenter).offset(y = 46.dp * done.value))
            FolderArtwork("sage", "classic", Modifier.size(136.dp, 100.dp))
        }
        // Copies stack up by themselves.
        1 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Sheet()
            LucideGlyph(FolioIcons.Recent, Modifier.size(30.dp).graphicsLayer { rotationZ = 360f * done.value }, FolioColors.Sage)
            Box(Modifier.size(100.dp, 112.dp)) {
                repeat(3) { index -> Sheet(Modifier.offset(x = 12.dp * (2 - index), y = 10.dp * (2 - index)).graphicsLayer { alpha = (done.value * 3 - index).coerceIn(0f, 1f) }) }
            }
        }
        // Notes, folders and marks are in it; the file of a book is not.
        2 -> Surface(Modifier.width(236.dp), shape = RoundedCornerShape(18.dp), color = FolioColors.Surface, shadowElevation = 4.dp) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                listOf(FolioIcons.Notebook to 104.dp, FolioIcons.Folder to 80.dp, FolioIcons.Highlight to 116.dp, FolioIcons.Book to 92.dp).forEachIndexed { index, (icon, width) ->
                    val kept = index < 3
                    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                        LucideGlyph(icon, Modifier.size(22.dp), if (kept) FolioColors.Ink else FolioColors.Muted)
                        Box(Modifier.padding(start = 14.dp).size(width, 7.dp).background(FolioColors.Hairline, CircleShape))
                        Spacer(Modifier.weight(1f))
                        LucideGlyph(if (kept) FolioIcons.Check else FolioIcons.Close, Modifier.size(18.dp).graphicsLayer { alpha = (done.value * 4 - index).coerceIn(0f, 1f) }, if (kept) FolioColors.Sage else FolioColors.Muted)
                    }
                }
            }
        }
        // The copy joins what is there.
        else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Sheet(); Sheet()
            Sheet(Modifier.offset(y = (-34).dp * (1f - done.value)).graphicsLayer { alpha = done.value }, new = true)
        }
    }
}

/** A small page of writing; a [new] one is marked. */
@Composable
private fun Sheet(modifier: Modifier = Modifier, new: Boolean = false) = Surface(modifier.size(72.dp, 92.dp), shape = RoundedCornerShape(8.dp), color = FolioColors.Page, shadowElevation = 4.dp) {
    Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        listOf(30.dp, 48.dp, 42.dp, 46.dp).forEach { Box(Modifier.size(it, 5.dp).background(DeskPageEdge, CircleShape)) }
        if (new) LucideGlyph(FolioIcons.Plus, Modifier.align(Alignment.End).size(18.dp), FolioColors.SageStrong)
    }
}
