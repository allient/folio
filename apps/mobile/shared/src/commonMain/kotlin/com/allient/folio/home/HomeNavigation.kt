package com.allient.folio.home

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.FolioFilledIcons
import com.allient.folio.FolioSymbol
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The height of [HomeBottomBar], which floats over the screen: what scrolls under it needs this much room at its end. */
internal val BottomBarHeight = 80.dp

/** The app's main places. The same tabs stand in the bar of an upright screen and the rail of a wide one. */
internal enum class HomeTab(val id: String, val icon: Symbol, val filled: ImageVector, val label: StringResource) {
    Library("home", Symbol.Notes, FolioFilledIcons.Library, Res.string.nav_library),
    Favorites("favorites", Symbol.Star, FolioFilledIcons.Favorite, Res.string.sidebar_favorites),
    Study("today", Symbol.Cards, FolioFilledIcons.Flashcards, Res.string.sidebar_today),
    Calendar("calendar", Symbol.Calendar, FolioFilledIcons.Calendar, Res.string.nav_calendar),
    Backups("backups", Symbol.ImportBackup, FolioFilledIcons.Backup, Res.string.nav_backups),
    Preferences("preferences", Symbol.Gear, FolioFilledIcons.Settings, Res.string.prefs_title);

    companion object {
        /** The tab a screen belongs to: Search and Trash are reached from the library ([favorites]: Search from the favourites) and About from the preferences. */
        fun of(screen: String, favorites: Boolean): HomeTab = when (screen) { "about" -> Preferences; "today" -> Study; "calendar" -> Calendar; "backups" -> Backups; "preferences" -> Preferences; else -> if (favorites) Favorites else Library }
        fun shown(study: Boolean, backups: Boolean, calendar: Boolean = false): List<HomeTab> = entries.filter { (study || it != Study) && (calendar || it != Calendar) && (backups || it != Backups) }
    }
}

/** A tab's icon: the outline fills from its middle when the tab is chosen, with a small spring. */
@Composable
internal fun TabIcon(tab: HomeTab, on: Boolean) {
    val fill by animateFloatAsState(if (on) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "tab-fill")
    val size by animateFloatAsState(if (on) 1f else .92f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "tab-size")
    val tint = LocalContentColor.current
    val circle = remember { Path() }
    fun Modifier.within(op: ClipOp) = drawWithContent {
        circle.rewind()
        circle.addOval(Rect(this.size.center, this.size.maxDimension * .75f * fill.coerceIn(0f, 1f)))
        clipPath(circle, op) { this@drawWithContent.drawContent() }
    }
    Box(Modifier.size(24.dp).graphicsLayer { scaleX = size; scaleY = size }) {
        HomeSymbol(tab.icon, Modifier.fillMaxSize().within(ClipOp.Difference), tint = tint)
        androidx.compose.material3.Icon(tab.filled, null, Modifier.fillMaxSize().within(ClipOp.Intersect), tint = tint)
    }
}

@Composable
internal fun TabLabel(tab: HomeTab, on: Boolean) = Text(stringResource(tab.label), lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    // A long word ("Einstellungen") gets a little smaller on a narrow phone, never cut.
    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = .5.sp),
    textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)

/** True where the tabs stand in [HomeRail]: the rail and each page's header are then one frame around a [PageSheet]. */
internal val LocalRail = compositionLocalOf { false }
internal val RailWidth = 100.dp
/** The header of a page beside the rail, and Folio's mark at the rail's top. */
internal val HeaderHeight = 72.dp

/** What a page shows under its header: beside the rail a lighter sheet with a rounded corner, on an upright screen the plain background. */
@Composable
internal fun ColumnScope.PageSheet(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.weight(1f).fillMaxWidth()
    .then(if (LocalRail.current) Modifier.clip(RoundedCornerShape(topStart = 28.dp)).background(FolioColors.Sheet) else Modifier), content = content)

/** Folio's mark at the top left of a tab's page on an upright screen; on a wide one it stands at the top of [HomeRail]. With the sidebar out of sight its button stands there. */
@Composable
internal fun PageMark(modifier: Modifier = Modifier) {
    val open = LocalSidebarButton.current
    if (open != null) Box(modifier.width(30.dp).wrapContentSize(unbounded = true)) { HomeIconButton(Symbol.Sidebar, stringResource(Res.string.home_toggle_sidebar), false, open, tag = "toggle-sidebar") }
    else if (!LocalRail.current) FolioSymbol(modifier.size(width = 27.dp, height = 30.dp), LocalHomeStyle.current.accent)
}

/** The room at both sides of what is on a tab, the same on all of them: cards, panels and the days of the calendar. Titles stand a little further in. */
internal val PageMargin = 16.dp

/** The title of a page of the library, in one look and colour on all of them. */
@Composable
internal fun PageTitle(text: String, modifier: Modifier = Modifier, small: Boolean = false) = androidx.compose.material3.Text(text, modifier.semantics { heading() }, fontSize = if (small) 24.sp else 28.sp, lineHeight = 34.sp, letterSpacing = (-.5).sp,
    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = LocalHomeStyle.current.title)

/**
 * Puts the bottom bar away while the page is scrolled down, for more room, and brings it back as soon as it is scrolled up,
 * as Gmail and Google Play do. Only for a page that goes on under the bar: where everything stands above it (the calendar) it stays.
 * The bar only slides over the page: nothing is laid out again, so scrolling stays light.
 * [away] and [back] are how far the page moves, in pixels, before it counts: a trembling finger changes nothing.
 */
internal class BarOnScroll(private val away: Float, private val back: Float) : NestedScrollConnection {
    var hidden by mutableStateOf(false)
        private set
    private var moved = 0f

    fun show() { hidden = false; moved = 0f }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Down counts only where the page really moved. Up counts on a page that can't move too, or its bar could stay away for good.
        val step = if (consumed.y < 0f) consumed.y else consumed.y + available.y.coerceAtLeast(0f)
        if (step == 0f) return Offset.Zero
        moved = if ((step < 0f) == (moved < 0f)) moved + step else step
        if (moved <= -away) hidden = true else if (moved >= back) hidden = false
        return Offset.Zero
    }
}

/** Upright screens: Material's navigation bar, under the thumb. A plain colour: frosted glass was the slowest part of scrolling the library. */
@Composable
internal fun HomeBottomBar(tabs: List<HomeTab>, current: HomeTab, onSelect: (HomeTab) -> Unit, modifier: Modifier = Modifier) {
    val style = LocalHomeStyle.current
    val colors = NavigationBarItemDefaults.colors(selectedIconColor = style.accent, selectedTextColor = style.accent, indicatorColor = style.soft, unselectedIconColor = HomeInk, unselectedTextColor = HomeInk)
    // The library already keeps clear of the system bars. On a tablet the tabs stay together instead of drifting to the edges.
    Box(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).testTag("home-bottom-bar"), contentAlignment = Alignment.Center) {
        // White pages scroll under a white bar: the line tells where it begins.
        HorizontalDivider(Modifier.align(Alignment.TopCenter), color = HomeHairline)
        NavigationBar(Modifier.widthIn(max = 640.dp).height(BottomBarHeight), containerColor = Color.Transparent, windowInsets = WindowInsets(0.dp)) {
            tabs.forEach { tab ->
                NavigationBarItem(tab == current, { onSelect(tab) }, icon = { TabIcon(tab, tab == current) }, modifier = Modifier.testTag("nav-${tab.id}"), colors = colors, label = { TabLabel(tab, tab == current) })
            }
        }
    }
}

/** Wide screens: Material's navigation rail at the side, with Folio's mark at its top. It scrolls on a screen too low for all of it. */
@Composable
internal fun HomeRail(tabs: List<HomeTab>, current: HomeTab, onSelect: (HomeTab) -> Unit, modifier: Modifier = Modifier) {
    val style = LocalHomeStyle.current
    val colors = NavigationRailItemDefaults.colors(selectedIconColor = style.accent, selectedTextColor = style.accent, indicatorColor = style.soft, unselectedIconColor = HomeInk, unselectedTextColor = HomeInk)
    NavigationRail(modifier.width(RailWidth).fillMaxHeight().testTag("home-rail"), containerColor = HomeBackground, windowInsets = WindowInsets(0.dp)) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.height(HeaderHeight - 4.dp), contentAlignment = Alignment.Center) { FolioSymbol(Modifier.size(width = 31.dp, height = 34.dp), style.accent) }
            tabs.forEach { tab ->
                NavigationRailItem(tab == current, { onSelect(tab) }, icon = { TabIcon(tab, tab == current) }, modifier = Modifier.testTag("nav-${tab.id}"), colors = colors, label = { TabLabel(tab, tab == current) })
            }
        }
    }
}
