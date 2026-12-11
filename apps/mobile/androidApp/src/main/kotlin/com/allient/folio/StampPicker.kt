package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The picker's group for the stamps used last. */
internal const val RECENT_STAMPS = "recent"

/**
 * Ready-made drawings by field ([Stamps]): the person's own fields first ([Professions]), and the last ones used. A tap
 * calls [onPick]; the editor places the stamp as editable ink in the middle of the view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StampPicker(groups: List<String>, group: String, onGroup: (String) -> Unit, recent: List<String>, onPick: (Stamps.Stamp) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val resources = LocalResources.current
    val searching = query.isNotBlank()
    // The CLDR keywords of the emoji stamps are linked to, in the app language and in English; loaded once, off the main thread.
    val context = LocalContext.current
    var tables by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) { tables = EmojiKeywords.forApp(context) }
    // A search covers every stamp: its translated name, its group's name and the words of its id, then its tags and the
    // keywords of its linked emoji. Matches by name come first.
    val found = remember(query, tables) {
        if (!searching) emptyList() else rankStampMatches(query, Stamps.all,
            { stamp -> listOf(stampNameRes(stamp.id)?.let { resources.getString(it) }.orEmpty(), resources.getString(stampGroupRes(stamp.group)), stamp.id.replace('-', ' ')) },
            { stamp -> StampTags.tagsOf(stamp.id) + StampTags.emojiOf(stamp.id).flatMap { e -> tables.mapNotNull { it[EmojiKeywords.key(e)] } } })
    }
    // The search and the groups stay pinned; only the stamps below them scroll.
    Column(Modifier.fillMaxSize()) {
        SearchField(query, { query = it }, stringResource(R.string.search_stamps_hint), "stamp-search", Modifier.padding(bottom = 8.dp))
        if (!searching) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { id ->
                FilterChip(selected = id == group, onClick = { onGroup(id) }, label = { Text(stampGroupName(id), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("stamp-group-$id"))
            }
        }
        val stamps = if (searching) found else remember(group, recent) { if (group == RECENT_STAMPS) recent.mapNotNull { Stamps.byId(it) } else Stamps.inGroup(group) }
        if (searching && stamps.isEmpty()) Text(stringResource(R.string.search_no_results, query.trim()), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("stamp-no-results"), color = ChromeMuted, fontSize = 14.sp)
        FlowRow(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            stamps.forEach { stamp ->
                val name = stampName(stamp.id)
                Box(
                    Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, ChromeLine, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onPick(stamp) }.semantics { contentDescription = name }.testTag("stamp-${stamp.id}"),
                    contentAlignment = Alignment.Center,
                ) { StampGlyph(stamp, Modifier.fillMaxSize().padding(8.dp)) }
            }
        }
    }
}

/** [stamp] drawn to fit, its hidden lines dashed. */
@Composable
internal fun StampGlyph(stamp: Stamps.Stamp, modifier: Modifier = Modifier, color: Color = Color(0xFF232927)) {
    val line = remember(stamp.id) { Stamps.outline(stamp, steps = 4) }
    Canvas(modifier) {
        if (line.isEmpty()) return@Canvas
        val bounds = Stamps.bounds(line)
        val span = maxOf(bounds[2] - bounds[0], bounds[3] - bounds[1], 1e-3f)
        val scale = minOf(size.width, size.height) / span
        val dx = (size.width - (bounds[2] - bounds[0]) * scale) / 2f - bounds[0] * scale
        val dy = (size.height - (bounds[3] - bounds[1]) * scale) / 2f - bounds[1] * scale
        val solid = Path(); val dashed = Path()
        var px = 0f; var py = 0f
        for (i in 0 until line.size / 3) {
            val x = dx + line[i * 3] * scale; val y = dy + line[i * 3 + 1] * scale; val code = line[i * 3 + 2]
            if (code != Stamps.LIFT) { val path = if (code == Stamps.HIDDEN) dashed else solid; path.moveTo(px, py); path.lineTo(x, y) }
            px = x; py = y
        }
        val width = 1.4.dp.toPx()
        drawPath(solid, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(dashed, color, style = Stroke(width, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(width * 3f, width * 2.5f))))
    }
}

/** The string resource holding a stamp's translated name, from the study and work label tables and the sticker diagram names. */
internal fun stampNameRes(id: String): Int? = studyStampLabels[id] ?: workStampLabels[id] ?: when (id) {
    "body-front" -> R.string.block_diagram_body_front
    "body-back" -> R.string.block_diagram_body_back
    "lungs" -> R.string.block_diagram_lungs
    "heart" -> R.string.block_diagram_heart
    "kidney" -> R.string.block_diagram_kidney
    "tooth" -> R.string.block_diagram_tooth
    else -> null
}

/** The translated name of a stamp, or its id's words when it has none. */
@Composable
internal fun stampName(id: String): String = stampNameRes(id)?.let { stringResource(it) } ?: id.replace('-', ' ')

private fun stampGroupRes(id: String): Int = when (id) {
    RECENT_STAMPS -> R.string.stamps_recent
    Stamps.MEDICAL -> R.string.stamps_medical
    Stamps.FLOWCHART -> R.string.stamps_flowchart
    Stamps.SOFTWARE -> R.string.stamps_software
    Stamps.INTERFACE -> R.string.stamps_interface
    Stamps.ARCHITECTURE -> R.string.stamps_architecture
    Stamps.CIRCUITS -> R.string.stamps_circuits
    Stamps.SCIENCE -> R.string.stamps_science
    Stamps.TEACHING -> R.string.stamps_teaching
    else -> R.string.stamps_music
}

@Composable
private fun stampGroupName(id: String): String = stringResource(stampGroupRes(id))
