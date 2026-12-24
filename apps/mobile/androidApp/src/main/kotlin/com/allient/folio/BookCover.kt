package com.allient.folio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ClothTitle = Color(0xFFFFF6E6)

/** Generated cover for a reader book, or its title on cloth when there is no cover image. */
@Composable
internal fun BookCover(doc: ReaderDocument, modifier: Modifier, cloth: Color = com.allient.folio.home.BookCloth.clothFor(doc.id)) {
    // Cached and decoded small, so the cover shows at once when its tile scrolls back into view (no title-then-cover flash).
    val key = "${doc.coverPath}:${doc.contentHash}"
    val cover by produceState(ThumbnailCache.cover(key), key) {
        if (value == null && doc.coverPath.isNotBlank()) value = withContext(Dispatchers.IO) { runCatching { ThumbnailCache.decodeCover(key, doc.coverPath) }.getOrNull() }
    }
    val bitmap = cover
    if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    // A plain cloth binding with the title stamped on it, sized to the cover so it reads the same on a tile and on the desk.
    else BoxWithConstraints(modifier.background(cloth)) {
        val unit = maxWidth.value
        Column(Modifier.fillMaxSize().padding(start = maxWidth * .15f, end = maxWidth * .09f, top = maxWidth * .14f, bottom = maxWidth * .1f)) {
            Text(doc.title, Modifier.weight(1f), fontSize = (unit * .108f).coerceIn(5f, 40f).sp, lineHeight = (unit * .128f).coerceIn(6f, 48f).sp, letterSpacing = (-.01).em,
                color = ClothTitle, fontWeight = FontWeight.SemiBold, maxLines = 5, overflow = TextOverflow.Ellipsis)
            if (doc.author.isNotBlank() && unit > 90f) Text(doc.author, fontSize = (unit * .066f).coerceIn(9f, 20f).sp, color = ClothTitle.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
