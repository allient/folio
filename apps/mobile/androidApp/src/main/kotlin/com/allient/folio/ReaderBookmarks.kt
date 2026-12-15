package com.allient.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Trash2
import java.text.SimpleDateFormat
import java.util.Date

private val dotLeader = Regex("""(\s*[.·…]){3,}.*$""")

/** The first line of a page that has words, without a contents page's dot leader and number; null for a page without any. */
internal fun bookmarkPreview(pageText: String): String? = pageText.lineSequence()
    .map { it.replace(dotLeader, "").replace(Regex("\\s+"), " ").trim() }
    .firstOrNull { line -> line.any(Char::isLetter) }
    ?.take(120)

/** One bookmark: what is there, when it was marked and on which page, and a bin to remove it. */
@Composable
internal fun BookmarkRow(title: String, createdAt: Long, page: String?, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val rename = stringResource(R.string.reader_rename_bookmark)
    val delete = stringResource(R.string.reader_delete)
    val date = SimpleDateFormat("yyyy-MM-dd HH:mm", LocalConfiguration.current.locales[0]).format(Date(createdAt))
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).testTag("reader-bookmark").padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(date, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (page != null && page != title) Text(page, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onRename, modifier = Modifier.testTag("reader-bookmark-rename").semantics { contentDescription = rename }) {
            LucideGlyph(Lucide.Pencil, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onDelete, modifier = Modifier.testTag("reader-bookmark-delete").semantics { contentDescription = delete }) {
            LucideGlyph(Lucide.Trash2, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
