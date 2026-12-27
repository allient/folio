package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.allient.folio.home.ColourPicker
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The custom paper colour: red, green and blue with a sample, and an optional name. */
internal val IosColourPicker: ColourPicker = iosColourPicker(named = true)

/** The same without a name, for folders and covers. */
internal val IosCoverPicker: ColourPicker = iosColourPicker(named = false)

private fun iosColourPicker(named: Boolean): ColourPicker = { initial, onDismiss, onApply ->
    var red by remember { mutableStateOf((initial shr 16 and 255) / 255f) }
    var green by remember { mutableStateOf((initial shr 8 and 255) / 255f) }
    var blue by remember { mutableStateOf((initial and 255) / 255f) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).background(Color(red, green, blue)))
                Slider(red, { red = it }, colors = SliderDefaults.colors(activeTrackColor = Color.Red, thumbColor = Color.Red))
                Slider(green, { green = it }, colors = SliderDefaults.colors(activeTrackColor = Color.Green, thumbColor = Color.Green))
                Slider(blue, { blue = it }, colors = SliderDefaults.colors(activeTrackColor = Color.Blue, thumbColor = Color.Blue))
                if (named) OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.paper_colour_name)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton({
                onApply((0xFF000000.toInt()) or ((red * 255).roundToInt() shl 16) or ((green * 255).roundToInt() shl 8) or (blue * 255).roundToInt(), name)
            }) { Text(stringResource(Res.string.paper_colour_done)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.paper_colour_cancel)) } },
    )
}
