package com.allient.folio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.withTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What stands on a card: the passage, and the book it is from. An empty [title] or [author] and a null [cover] are left out. */
internal class CardWords(val quote: String, val title: String, val author: String, val cover: Bitmap?)

/** A passage as a picture, drawn on the device. Its colours are its own: it is made to be sent, so no theme changes it. */
internal enum class CardDesign {
    Paper, Sage, Night, Marker, Cover;

    fun draw(words: CardWords): Bitmap {
        val wide = this == Cover
        val inner = WIDTH - 2 * SIDE
        val quote = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, if (this@CardDesign == Night) Typeface.ITALIC else Typeface.NORMAL)
            color = when (this@CardDesign) { Paper, Marker -> INK; else -> PALE }
            textSize = when (words.quote.length) { in 0..90 -> 76f; in 91..220 -> 60f; in 221..480 -> 48f; else -> 40f }
        }
        val text = layout(words.quote, quote, inner, 26, 1.38f)
        val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textSize = 34f; color = quote.color }
        val by = TextPaint(name).apply { typeface = Typeface.SANS_SERIF; textSize = 30f; alpha = 170 }
        val cover = words.cover?.takeIf { it.width > 0 && it.height > 0 }
        val coverHeight = if (cover == null) 0f else 168f
        val coverWidth = if (cover == null) 0f else (coverHeight * cover.width / cover.height).coerceAtMost(200f)
        val room = (inner - if (cover == null) 0 else coverWidth.toInt() + 32).coerceAtLeast(200)
        val title = words.title.ifBlank { null }?.let { layout(it, name, room, 2, 1.15f) }
        val author = words.author.ifBlank { null }?.let { layout(it, by, room, 1, 1f) }
        val names = (title?.height ?: 0) + (author?.height ?: 0) + if (title != null && author != null) 8 else 0
        val foot = maxOf(coverHeight, names.toFloat())
        val top = if (this == Paper || this == Night) 190f else 130f
        val height = (top + text.height + (if (foot > 0) 90 + foot else 0f) + 110).toInt().coerceAtLeast(WIDTH * 3 / 4)
        return Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawColor(when (this) { Paper -> Color.WHITE; Sage -> SAGE; Night -> INK; Marker -> 0xFFF4F5F3.toInt(); Cover -> INK })
            if (wide && cover != null) {
                // The cover, small enough to be only its colours, behind a shade that keeps the words readable.
                val soft = Bitmap.createScaledBitmap(cover, 12, 16, true)
                paint.shader = BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(WIDTH / 12f, height / 16f) }) }
                canvas.drawRect(0f, 0f, WIDTH.toFloat(), height.toFloat(), paint)
                paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0x99101614.toInt(), 0xCC101614.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, WIDTH.toFloat(), height.toFloat(), paint); paint.shader = null
            }
            // A short passage stands in the middle of its room.
            val at = top + (height - 110 - (if (foot > 0) 90 + foot else 0f) - top - text.height).coerceAtLeast(0f) / 2
            when (this) {
                Paper -> { paint.color = SAGE; canvas.drawRect(0f, 0f, 18f, height.toFloat(), paint); mark(canvas, SAGE) }
                Night -> mark(canvas, YELLOW)
                Marker -> { paint.color = YELLOW; for (line in 0 until text.lineCount) if (text.getLineWidth(line) > 0) {
                    val base = at + text.getLineBaseline(line)
                    canvas.drawRoundRect(SIDE + text.getLineLeft(line) - 12, base - quote.textSize * .62f, SIDE + text.getLineRight(line) + 12, base + quote.textSize * .2f, 8f, 8f, paint)
                } }
                else -> Unit
            }
            canvas.withTranslation(SIDE.toFloat(), at) { text.draw(this) }
            var y = height - 110 - foot
            if (foot > 0) { paint.color = quote.color; paint.alpha = 50; canvas.drawRect(SIDE.toFloat(), y - 46, (WIDTH - SIDE).toFloat(), y - 44, paint); paint.alpha = 255 }
            var x = SIDE.toFloat()
            cover?.let { canvas.drawBitmap(it, null, RectF(x, y, x + coverWidth, y + coverHeight), paint); x += coverWidth + 32 }
            y += (foot - names) / 2
            title?.let { canvas.withTranslation(x, y) { it.draw(this) }; y += it.height + 8 }
            author?.let { canvas.withTranslation(x, y) { it.draw(this) } }
        }
    }

    private fun mark(canvas: Canvas, tint: Int) = canvas.drawText("\u201C", SIDE - 8f, 230f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); textSize = 200f; color = tint })

    private fun layout(text: String, paint: TextPaint, width: Int, lines: Int, spacing: Float) = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, spacing).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

    private companion object {
        const val WIDTH = 1080; const val SIDE = 96
        const val SAGE = 0xFF2F7A68.toInt(); const val INK = 0xFF1E2B28.toInt(); const val PALE = 0xFFF6F8F6.toInt(); const val YELLOW = 0xFFFFD85A.toInt()
    }
}

@Composable
internal fun CardDialog(passage: String, title: String, author: String, coverPath: String, onDismiss: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val settings = remember { context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE) }
    val quote = remember(passage) { translationText(passage).take(2_000) }
    var design by rememberSaveable { mutableStateOf(CardDesign.entries.firstOrNull { it.name == settings.getString("cardDesign", null) } ?: CardDesign.Paper) }
    var withCover by rememberSaveable { mutableStateOf(settings.getBoolean("cardCover", true)) }
    var withTitle by rememberSaveable { mutableStateOf(settings.getBoolean("cardTitle", true)) }
    var withAuthor by rememberSaveable { mutableStateOf(settings.getBoolean("cardAuthor", true)) }
    var failed by remember { mutableStateOf(false) }
    val cover by produceState<Bitmap?>(null, coverPath) { value = withContext(Dispatchers.IO) { coverPath.ifBlank { null }?.let { BitmapFactory.decodeFile(it) } } }
    fun words() = CardWords(quote, if (withTitle) title else "", if (withAuthor) author else "", cover.takeIf { withCover })
    val card by produceState<Bitmap?>(null, design, cover, withCover, withTitle, withAuthor) {
        settings.edit().putString("cardDesign", design.name).putBoolean("cardCover", withCover).putBoolean("cardTitle", withTitle).putBoolean("cardAuthor", withAuthor).apply()
        val now = words(); value = withContext(Dispatchers.Default) { design.draw(now) }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val picture = card
        if (uri != null && picture != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { (context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("No stream")).use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
                onDismiss()
            } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { AppAnalytics.recordFailure(error, "card_save"); failed = true }
        }
    }
    fun share() {
        val picture = card ?: return
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val file = File(File(context.cacheDir, "exports").apply { mkdirs() }, "Folio card.png")
                    file.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                }
                val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(null, uri)
                context.startActivity(Intent.createChooser(send, null))
            } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { AppAnalytics.recordFailure(error, "card_share"); failed = true }
        }
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("card")) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reader_card), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close), onDismiss, buttonSize = 48.dp, tag = "Close card")
                }
                Box(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    card?.let { Image(it.asImageBitmap(), quote, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).testTag("card-picture"), contentScale = ContentScale.FillWidth) }
                        ?: Box(Modifier.height(220.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    CardDesign.entries.forEach { option ->
                        val label = stringResource(R.string.reader_card_design, option.ordinal + 1)
                        val sample by produceState<Bitmap?>(null, cover) { value = withContext(Dispatchers.Default) {
                            val whole = option.draw(CardWords("Aa", "", "", cover.takeIf { option == CardDesign.Cover })); Bitmap.createScaledBitmap(whole, 160, 160 * whole.height / whole.width, true)
                        } }
                        val shape = RoundedCornerShape(8.dp)
                        Box(Modifier.weight(1f, fill = false).size(width = 72.dp, height = 54.dp).clip(shape)
                            .border(if (option == design) 3.dp else 1.dp, if (option == design) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                            .clickable { design = option }.testTag("card-design-${option.name.lowercase()}").semantics { contentDescription = label; selected = option == design }) {
                            sample?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cover != null) FilterChip(withCover, { withCover = !withCover }, { Text(stringResource(R.string.reader_card_cover)) }, Modifier.testTag("card-cover"))
                    if (title.isNotBlank()) FilterChip(withTitle, { withTitle = !withTitle }, { Text(stringResource(R.string.reader_card_title)) }, Modifier.testTag("card-title"))
                    if (author.isNotBlank()) FilterChip(withAuthor, { withAuthor = !withAuthor }, { Text(stringResource(R.string.reader_card_author)) }, Modifier.testTag("card-author"))
                }
                if (failed) Text(stringResource(R.string.reader_card_failed), color = MaterialTheme.colorScheme.error)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, passage), null)) }, Modifier.testTag("card-text")) { Text(stringResource(R.string.reader_card_text)) }
                    TextButton({ failed = false; try { save.launch("${title.toSafeFileName("Book")}.png") } catch (_: android.content.ActivityNotFoundException) { failed = true } }, Modifier.testTag("card-save"), enabled = card != null) { Text(stringResource(R.string.reader_card_save)) }
                    Button({ failed = false; share() }, Modifier.testTag("card-share"), enabled = card != null) { Text(stringResource(R.string.reader_card_share)) }
                }
            }
        }
    }
}
