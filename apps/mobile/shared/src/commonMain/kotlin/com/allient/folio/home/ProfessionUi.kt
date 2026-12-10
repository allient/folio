package com.allient.folio.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.Professions
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The name of a [Professions] id, or "Not chosen" for one not asked yet. */
@Composable
internal fun professionName(id: String): String = stringResource(when (id) {
    "student" -> Res.string.profession_student
    "medical" -> Res.string.profession_medical
    "design" -> Res.string.profession_design
    "software" -> Res.string.profession_software
    "architecture" -> Res.string.profession_architecture
    "engineering" -> Res.string.profession_engineering
    "science" -> Res.string.profession_science
    "teaching" -> Res.string.profession_teaching
    "business" -> Res.string.profession_business
    "music" -> Res.string.profession_music
    Professions.GENERAL -> Res.string.profession_general
    else -> Res.string.profession_not_set
})

/**
 * The one-time question on the library: what the person uses Folio for. A choice (or Skip, which stores "general") is
 * saved at once and the card goes away; Preferences can change it later.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfessionCard(onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val style = LocalHomeStyle.current
    Surface(modifier.fillMaxWidth().testTag("profession-card"), shape = RoundedCornerShape(style.card), color = Color.White, border = BorderStroke(1.dp, HomeHairline)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.profession_title), Modifier.weight(1f).semantics { heading() }, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
                TextButton(onClick = { onPick(Professions.GENERAL) }, modifier = Modifier.heightIn(min = 48.dp).testTag("profession-skip")) {
                    Text(stringResource(Res.string.profession_skip), color = style.accent)
                }
            }
            Text(stringResource(Res.string.profession_detail), fontSize = 13.sp, lineHeight = 18.sp, color = HomeMuted)
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (Professions.all.map { it.id } + Professions.GENERAL).forEach { id ->
                    OutlinedButton(onClick = { onPick(id) }, modifier = Modifier.heightIn(min = 48.dp).testTag("profession-$id"),
                        shape = RoundedCornerShape(style.item), border = BorderStroke(1.dp, HomeHairline)) {
                        Text(professionName(id), color = HomeInk, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
