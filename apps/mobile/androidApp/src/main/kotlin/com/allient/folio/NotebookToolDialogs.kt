package com.allient.folio

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource

/** What lies behind a panel is dimmed by Material's 32 %. Android's own 60 % and more turned a white page nearly black, as if the theme had changed. */
private const val PANEL_DIM = .32f

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ToolDialog(title: String, onDismiss: () -> Unit, expanded: Boolean = false,
                        footer: (@Composable () -> Unit)? = null,
                        /** The content is laid out edge to edge and does its own scrolling (a pinned bar and tabs over a grid), in a wider dialog. */
                        flush: Boolean = false,
                        /** As tall as its content, up to the whole screen. */
                        tall: Boolean = false,
                        /** A dialog that keeps one height (capped to the screen) whatever it shows, so switching tabs does not resize it. Its content does its own scrolling, so a header in it stays pinned. */
                        fixedHeight: Dp? = null,
                        // The close button's test tag ("action-close-pens") stays English: pass the English title when [title] is translated.
                        tag: String = title,
                        content: @Composable ColumnScope.() -> Unit) {
    val availableHeight = LocalConfiguration.current.screenHeightDp.dp * .94f
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = !(expanded || flush), scrimAlpha = PANEL_DIM)) {
        FolioDialogSurface(modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            Column(Modifier.widthIn(max = if (flush) 580.dp else if (expanded) 500.dp else 440.dp)
                .then(if (expanded || flush) Modifier.fillMaxWidth(.94f).height(availableHeight)
                    else if (fixedHeight != null) Modifier.height(minOf(fixedHeight, availableHeight))
                    else Modifier.heightIn(max = if (tall) availableHeight else minOf(720.dp, availableHeight)))) {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close_named, title), onDismiss, tag = "Close $tag")
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
                Column(Modifier.weight(1f, fill = expanded || flush || fixedHeight != null).fillMaxWidth().then(if (flush) Modifier else if (fixedHeight != null) Modifier.padding(18.dp) else Modifier.verticalScroll(key(tag) { rememberScrollState() }).padding(18.dp)), verticalArrangement = Arrangement.spacedBy(if (flush) 0.dp else 12.dp), content = content)
                footer?.let {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
                    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) { it() }
                }
            }
        }
    }
}

@Composable
internal fun ToolAction(icon: InkIcon, label: String, description: String? = null, more: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        InkSymbol(icon)
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(label, fontSize = 14.sp, color = ChromeInk)
            description?.let { Text(it, fontSize = 11.sp, color = ChromeMuted, modifier = Modifier.padding(top = 3.dp)) }
        }
        if (more) InkSymbol(InkIcon.Next, Modifier.size(16.dp), ChromeMuted)
    }
}

/** The name over a group of rows or tiles in a panel. */
@Composable
internal fun ToolGroup(title: Int, first: Boolean = false) =
    Text(stringResource(title), Modifier.padding(top = if (first) 0.dp else 10.dp).semantics { heading() }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeMuted)

/** A square-ish action: icon over its name, for panels where several short actions sit side by side. */
@Composable
internal fun ToolTile(icon: InkIcon, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.height(76.dp).clip(RoundedCornerShape(14.dp)).background(FolioColors.Surface).border(1.dp, ChromeLine, RoundedCornerShape(14.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        InkSymbol(icon)
        Text(label, fontSize = 11.sp, lineHeight = 13.sp, color = ChromeInk, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
