package com.allient.folio

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RectangleHorizontal
import com.composables.icons.lucide.RectangleVertical
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The edit step of an own template made from a photo or a picture: the picture full screen with a crop frame in the
 * proportion of the page (size and orientation of the New note sheet). Drag the frame to place it, pinch or drag its
 * corner to resize, switch the frame between vertical and horizontal, then confirm. [onConfirm] gets the crop as
 * fractions of the upright picture (left, top, right, bottom) and the orientation. A notebook [cover] has the shape of a book.
 */
@Composable
internal fun TemplateCropDialog(path: String, sizeId: String, startLandscape: Boolean, cover: Boolean = false, onConfirm: (Float, Float, Float, Float, Boolean) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val picture by produceState<Bitmap?>(null, path) { value = withContext(Dispatchers.IO) { NotebookImageStore.get(path, context.filesDir, true, 2048) } }
    var landscape by rememberSaveable { mutableStateOf(startLandscape) }
    var centreX by rememberSaveable { mutableFloatStateOf(.5f) }
    var centreY by rememberSaveable { mutableFloatStateOf(.5f) }
    // 1 is the largest frame that fits in the picture.
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    /** Height / width of the frame: the page's, or a book's for a cover, which has one orientation. */
    fun shape() = if (cover) NotebookCovers.SHAPE else NewNotePage.shape(sizeId, landscape)
    /** Sends what the frame covers now. */
    fun confirm() {
        val image = picture ?: return
        val iw = image.width.toFloat(); val ih = image.height.toFloat()
        val frameW = min(iw, ih * (1f / shape())) * zoom.coerceIn(MIN_ZOOM, 1f); val frameH = frameW * shape()
        val cx = centreX.coerceIn(frameW / iw / 2f, 1f - frameW / iw / 2f); val cy = centreY.coerceIn(frameH / ih / 2f, 1f - frameH / ih / 2f)
        onConfirm(cx - frameW / iw / 2f, cy - frameH / ih / 2f, cx + frameW / iw / 2f, cy + frameH / ih / 2f, landscape)
    }
    val vertical = stringResource(R.string.template_vertical); val horizontal = stringResource(R.string.template_horizontal)
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { PenReach {
        Column(Modifier.fillMaxSize().background(FolioColors.Stage).safeDrawingPadding()) {
            Text(stringResource(R.string.template_crop_hint), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), color = FolioColors.OnStage.copy(alpha = .8f), fontSize = 13.sp, lineHeight = 17.sp)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val image = picture
                if (image == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = FolioColors.OnStage)
                else BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val areaW = with(density) { maxWidth.toPx() }; val areaH = with(density) { maxHeight.toPx() }
                    val iw = image.width.toFloat(); val ih = image.height.toFloat()
                    val scale = min(areaW / iw, areaH / ih)
                    val left0 = (areaW - iw * scale) / 2f; val top0 = (areaH - ih * scale) / 2f
                    val aspect = 1f / shape()
                    // The frame, in picture pixels.
                    val frameW = min(iw, ih * aspect) * zoom.coerceIn(MIN_ZOOM, 1f); val frameH = frameW / aspect
                    fun clampCentre() {
                        centreX = centreX.coerceIn(frameW / iw / 2f, 1f - frameW / iw / 2f)
                        centreY = centreY.coerceIn(frameH / ih / 2f, 1f - frameH / ih / 2f)
                    }
                    clampCentre()
                    val frame = Rect(
                        left0 + (centreX * iw - frameW / 2f) * scale, top0 + (centreY * ih - frameH / 2f) * scale,
                        left0 + (centreX * iw + frameW / 2f) * scale, top0 + (centreY * ih + frameH / 2f) * scale,
                    )
                    Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    val frameDescription = stringResource(R.string.template_crop_frame)
                    Canvas(Modifier.fillMaxSize().semantics { contentDescription = frameDescription }.testTag("template-crop-frame").pointerInput(Unit) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoom = (zoom * gestureZoom).coerceIn(MIN_ZOOM, 1f)
                            centreX += pan.x / (iw * scale); centreY += pan.y / (ih * scale)
                        }
                    }) {
                        // Dim everything outside the frame.
                        clipPath(Path().apply { addRect(frame) }, ClipOp.Difference) { drawRect(FolioColors.Stage.copy(alpha = .55f)) }
                        drawRect(FolioColors.OnStage, frame.topLeft, frame.size, style = Stroke(2.dp.toPx()))
                        for (i in 1..2) {
                            drawLine(FolioColors.OnStage.copy(alpha = .35f), Offset(frame.left + frame.width * i / 3f, frame.top), Offset(frame.left + frame.width * i / 3f, frame.bottom), 1.dp.toPx())
                            drawLine(FolioColors.OnStage.copy(alpha = .35f), Offset(frame.left, frame.top + frame.height * i / 3f), Offset(frame.right, frame.top + frame.height * i / 3f), 1.dp.toPx())
                        }
                    }
                    // The corner handle: a 48 dp target around a small sage dot.
                    Box(
                        Modifier.offset { IntOffset((frame.right - 24.dp.toPx()).roundToInt(), (frame.bottom - 24.dp.toPx()).roundToInt()) }.size(48.dp).testTag("template-crop-handle")
                            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); zoom = (zoom * (1f + (drag.x + drag.y) / (2f * frame.width))).coerceIn(MIN_ZOOM, 1f) } },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(18.dp).clip(CircleShape).background(MaterialSage).border(2.dp, FolioColors.OnStage, CircleShape)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                val cancel = stringResource(R.string.template_crop_cancel); val confirmLabel = stringResource(R.string.template_crop_confirm)
                IconButton(onClick = onCancel, Modifier.size(56.dp).testTag("template-crop-cancel").semantics { contentDescription = cancel }) { Icon(Lucide.X, null, tint = FolioColors.OnStage, modifier = Modifier.size(26.dp)) }
                val switchDescription = stringResource(R.string.template_crop_orientation, if (landscape) horizontal else vertical, if (landscape) vertical else horizontal)
                if (!cover) Row(
                    Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, FolioColors.OnStage.copy(alpha = .6f), RoundedCornerShape(24.dp))
                        .clickable { landscape = !landscape; zoom = 1f }.padding(horizontal = 16.dp).testTag("template-crop-orientation").semantics { contentDescription = switchDescription },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(if (landscape) Lucide.RectangleHorizontal else Lucide.RectangleVertical, null, tint = FolioColors.OnStage, modifier = Modifier.size(20.dp))
                    Text(if (landscape) horizontal else vertical, color = FolioColors.OnStage, fontSize = 14.sp)
                }
                if (cover) Spacer(Modifier.weight(1f))
                IconButton(onClick = ::confirm, enabled = picture != null, modifier = Modifier.size(56.dp).clip(CircleShape).background(MaterialSage).testTag("template-crop-confirm").semantics { contentDescription = confirmLabel }) {
                    Icon(Lucide.Check, null, tint = FolioColors.OnStage, modifier = Modifier.size(26.dp))
                }
            }
        }
    } }
}

private const val MIN_ZOOM = .15f
private val MaterialSage: Color get() = FolioColors.Sage
