package com.allient.folio.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioDialogSurface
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
 * The one-time question, asked in a dialog the first time the library opens: what the person uses Folio for. It only puts
 * that field's templates, stamps and symbols first (nothing is hidden). A choice, Skip or closing the dialog is saved at once
 * (closing and Skip store "general"); Preferences > General > Your field changes it later.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfessionDialog(onPick: (String) -> Unit) {
    val style = LocalHomeStyle.current
    Dialog(onDismissRequest = { onPick(Professions.GENERAL) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            FolioDialogSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = maxHeight).testTag("profession-dialog")) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.profession_title), Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
                        TextButton(onClick = { onPick(Professions.GENERAL) }, modifier = Modifier.heightIn(min = 48.dp).testTag("profession-skip")) {
                            Text(stringResource(Res.string.profession_skip), color = style.accent)
                        }
                    }
                    Text(stringResource(Res.string.profession_detail), Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 20.sp, color = HomeMuted)
                    FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    }
}
