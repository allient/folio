package com.allient.folio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X

/** A one-line search field for the sticker and stamp pickers: a search icon, a clear button once something is typed, Search on the keyboard. */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, tag: String, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val clear = stringResource(R.string.search_clear)
    OutlinedTextField(query, onQuery, modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = hint }, singleLine = true,
        shape = MaterialTheme.shapes.large,
        placeholder = { Text(hint, maxLines = 1) },
        leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton({ onQuery("") }, Modifier.testTag("$tag-clear")) { LucideGlyph(Lucide.X, Modifier.size(18.dp).semantics { contentDescription = clear }, ChromeMuted) }
        }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
}
