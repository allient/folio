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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import com.allient.folio.MarkerChip
import knotes.shared.generated.resources.*

private val Pages = listOf(
    Res.string.study_guide_make to Res.string.study_make_cards,
    Res.string.study_guide_review to Res.string.study_guide_review_text,
    Res.string.study_guide_return to Res.string.study_guide_return_text,
    Res.string.study_guide_mistake to Res.string.study_guide_mistake_text,
    Res.string.study_guide_list to Res.string.study_guide_list_text,
    Res.string.study_guide_exam to Res.string.study_guide_exam_text,
)

/** How Study works: make a card, review it, when it comes back, mistakes, a timed session, an exam. */
@Composable
fun StudyGuide(onExample: (() -> Unit)? = null, onDismiss: () -> Unit) = Guide("study-guide", Pages, onDismiss, onExample?.let { Res.string.study_example_try to it }) { page, here -> GuideArt(page, here) }

/** Days on which the card of the guide comes back. */
private val ReturnDays = setOf(0, 1, 4, 11)

/** The picture of a page, without words. What it shows happens once when the page is [here]: a part is covered, an answer uncovered, an exam learned. */
@Composable
private fun GuideArt(page: Int, here: Boolean) {
    val done = remember { Animatable(0f) }
    LaunchedEffect(here) { if (here) done.animateTo(1f, tween(900, delayMillis = 250, easing = FastOutSlowInEasing)) else done.snapTo(0f) }
    when (page) {
        0 -> Surface(Modifier.size(230.dp, 158.dp), shape = RoundedCornerShape(12.dp), color = FolioColors.Page, shadowElevation = 6.dp) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Written(110.dp, 9.dp)
                Written(170.dp)
                Box(Modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
                    Written(150.dp)
                    Box(Modifier.width(124.dp * done.value).height(24.dp).background(FolioColors.Marker, RoundedCornerShape(4.dp)))
                    LucideGlyph(FolioIcons.Pen, Modifier.offset(x = 124.dp * done.value, y = (-8).dp).size(26.dp), FolioColors.OnPage)
                }
                Written(140.dp)
            }
        }
        1 -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            CardStack(Modifier.size(196.dp, 124.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Written(130.dp)
                    Box(Modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
                        Written(92.dp)
                        Box(Modifier.size(104.dp, 24.dp).graphicsLayer { alpha = 1f - done.value }.background(FolioColors.Marker, RoundedCornerShape(4.dp)))
                    }
                    Written(100.dp)
                }
            }
            Row(Modifier.graphicsLayer { alpha = done.value }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) { grade -> Box(Modifier.size(46.dp, 26.dp).background(if (grade == 2) FolioColors.SageStrong else FolioColors.Surface, CircleShape), contentAlignment = Alignment.Center) { if (grade == 2) LucideGlyph(FolioIcons.Check, Modifier.size(15.dp), FolioColors.OnAccent) } }
            }
        }
        // A line of days: the card comes back on the marked ones, each further away.
        2 -> Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            CardStack(Modifier.offset(x = (-24).dp + 234.dp * done.value).size(66.dp, 48.dp)) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Box(Modifier.size(34.dp, 14.dp).background(FolioColors.Marker, RoundedCornerShape(3.dp))) } }
            Row(Modifier.width(252.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                repeat(12) { day ->
                    val asked = day in ReturnDays && done.value * 11 >= day
                    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(if (day in ReturnDays) 18.dp else 8.dp).background(if (asked) FolioColors.SageStrong else FolioColors.Muted.copy(alpha = .35f), CircleShape), contentAlignment = Alignment.Center) { if (asked) LucideGlyph(FolioIcons.Check, Modifier.size(11.dp), FolioColors.OnAccent) }
                    }
                }
            }
        }
        // An exercise that went wrong, solved the next time.
        3 -> Surface(Modifier.size(230.dp, 158.dp), shape = RoundedCornerShape(12.dp), color = FolioColors.Page, shadowElevation = 6.dp) {
            Box(Modifier.padding(22.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) { Written(110.dp, 9.dp); Written(150.dp); Written(128.dp); Written(142.dp); Written(90.dp) }
                val solved = done.value > .55f
                Box(Modifier.align(Alignment.BottomEnd).size(48.dp).graphicsLayer { val s = if (solved) 1f else .86f; scaleX = s; scaleY = s }.background(if (solved) FolioColors.SageStrong else FolioColors.Danger, CircleShape), contentAlignment = Alignment.Center) {
                    LucideGlyph(if (solved) FolioIcons.Check else FolioIcons.Close, Modifier.size(24.dp), FolioColors.OnAccent)
                }
            }
        }
        4 -> Surface(Modifier.width(252.dp), shape = RoundedCornerShape(18.dp), color = FolioColors.Surface, shadowElevation = 4.dp) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                listOf(FolioIcons.Flashcards to 96.dp, FolioIcons.Book to 124.dp).forEach { (icon, width) ->
                    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                        LucideGlyph(icon, Modifier.size(22.dp), FolioColors.Ink)
                        Box(Modifier.padding(start = 14.dp).size(width, 7.dp).background(FolioColors.Hairline, CircleShape))
                    }
                }
                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(36.dp).background(FolioColors.SageStrong, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { LucideGlyph(FolioIcons.Timer, Modifier.size(19.dp), FolioColors.OnAccent) }
            }
        }
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FolderArtwork("sage", "papers", Modifier.size(124.dp, 100.dp))
            Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(168.dp, 9.dp).background(FolioColors.Surface, CircleShape)) { Box(Modifier.fillMaxHeight().fillMaxWidth(.12f + .6f * done.value).background(FolioColors.Sage, CircleShape)) }
                MarkerChip((14 - 9 * done.value).toInt().toString(), Modifier.padding(start = 12.dp))
            }
        }
    }
}

/** A line of writing on a page. */
@Composable
private fun Written(width: Dp, height: Dp = 6.dp) = Box(Modifier.size(width, height).background(DeskPageEdge, CircleShape))
