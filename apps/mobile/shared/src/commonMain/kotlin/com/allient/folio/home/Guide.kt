package com.allient.folio.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import knotes.shared.generated.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** How a part of Folio works, in a few [pages] (title and text) to swipe or step through, each with its picture. [art] is told whether its page is the one that shows. */
@Composable
internal fun Guide(tag: String, pages: List<Pair<StringResource, StringResource>>, onDismiss: () -> Unit, instead: Pair<StringResource, () -> Unit>? = null, art: @Composable (Int, Boolean) -> Unit) = HomeWindow(stringResource(Res.string.study_how), tag, onDismiss) {
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex
    HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f, fill = false).testTag("$tag-pages"), verticalAlignment = Alignment.Top) { page ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(220.dp).background(FolioColors.Well, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) { art(page, pager.settledPage == page) }
            Text(stringResource(pages[page].first), Modifier.padding(top = 22.dp).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, textAlign = TextAlign.Center)
            // Room for the longest text, so the window keeps its height from page to page.
            Text(stringResource(pages[page].second), Modifier.padding(top = 6.dp).widthIn(max = 400.dp), minLines = 3, fontSize = 16.sp, lineHeight = 23.sp, color = FolioColors.Muted, textAlign = TextAlign.Center)
        }
    }
    // Doing it instead of reading on, from any page.
    instead?.let { (label, start) -> FilledTonalButton(start, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("$tag-try"), shape = RoundedCornerShape(14.dp)) { Text(stringResource(label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        fun go(page: Int) { scope.launch { pager.animateScrollToPage(page) } }
        Box(Modifier.weight(1f)) {
            if (pager.currentPage > 0) TextButton({ go(pager.currentPage - 1) }, Modifier.heightIn(min = 48.dp).testTag("$tag-back")) { Text(stringResource(Res.string.home_back), color = FolioColors.Ink) }
        }
        val place = stringResource(Res.string.study_guide_place, pager.currentPage + 1, pages.size)
        Row(Modifier.semantics { contentDescription = place }, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            pages.indices.forEach { index ->
                val here = index == pager.currentPage
                val width by animateDpAsState(if (here) 22.dp else 8.dp)
                val color by animateColorAsState(if (here) FolioColors.Sage else FolioColors.Hairline)
                Box(Modifier.size(width, 8.dp).background(color, CircleShape))
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Button({ if (last) onDismiss() else go(pager.currentPage + 1) }, Modifier.heightIn(min = 48.dp).testTag("$tag-next"), shape = RoundedCornerShape(14.dp)) {
                Text(stringResource(if (last) Res.string.study_guide_done else Res.string.study_guide_next), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Opens a [Guide], at the end of a page's header. */
@Composable
internal fun HowItWorks(tag: String, onClick: () -> Unit) = TextButton(onClick, Modifier.offset(x = 12.dp).heightIn(min = 48.dp).testTag(tag)) {
    LucideGlyph(FolioIcons.Info, Modifier.size(19.dp), FolioColors.Sage)
    Text(stringResource(Res.string.study_how), Modifier.padding(start = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = FolioColors.Sage)
}
