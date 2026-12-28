package com.allient.folio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.allient.folio.home.OwnTemplateItem
import com.allient.folio.home.OwnTemplates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The user's own templates with everything that adds one: the Camera / Gallery / PDF choice, the crop step and the PDF page
 * chooser. The New note sheet and the editor's Templates dialog each hold one, over the same library ([templates]). [api] is
 * what the shared tiles use; [Dialogs] must be composed once while the flow is in use. Errors go to [onError] as a message.
 */
internal class OwnTemplatesFlow(val templates: CustomTemplates, val api: OwnTemplates, private val dialogs: @Composable () -> Unit) {
    @Composable fun Dialogs() = dialogs()
    val items: List<OwnTemplateItem> get() = api.items
}

/** With [covers] the pictures are notebook covers, cropped to the shape of a book and kept apart from the templates. */
@Composable
internal fun rememberOwnTemplatesFlow(files: NotebookFiles, covers: Boolean = false, onError: (String) -> Unit): OwnTemplatesFlow {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val templates = remember(context) { if (covers) CustomTemplates(context.applicationContext, files, CustomTemplates.COVERS) else CustomTemplates(context.applicationContext, files) }
    // Reading each picture's size and EXIF turn is done off the main thread; the tiles appear when ready.
    var items by remember { mutableStateOf<List<OwnTemplateItem>>(emptyList()) }
    // The picture being cropped (a staged copy in the media folder), and the size and orientation the sheet had when it was added.
    var cropPath by rememberSaveable { mutableStateOf<String?>(null) }
    var addSize by rememberSaveable { mutableStateOf(NewNotePage.DEFAULT_SIZE) }
    var addLandscape by rememberSaveable { mutableStateOf(false) }
    var pdf by rememberSaveable { mutableStateOf<String?>(null) }
    suspend fun refresh() { items = withContext(Dispatchers.IO) { templates.list().map { OwnTemplateItem(it.name, templates.isLandscape(it)) } } }
    LaunchedEffect(Unit) { refresh() }
    fun failed(error: Throwable) = onError(if (error is OutOfMemoryError) resources.getString(R.string.error_import_file) else (error as? Exception)?.userMessage(resources, R.string.error_import_file) ?: resources.getString(R.string.error_import_file))
    fun stageForCrop(uri: Uri, discardCamera: Boolean = false) {
        scope.launch {
            try { cropPath = withContext(Dispatchers.IO) { templates.stage(uri) }.path }
            catch (error: CancellationException) { throw error }
            catch (error: Throwable) { failed(error) }
            finally { if (discardCamera) withContext(NonCancellable) { CameraCapture.discard(context, uri) } }
        }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) scope.launch {
            val photo = withContext(Dispatchers.IO) { CameraCapture.compressed(context) }
            if (photo != null) stageForCrop(photo, discardCamera = true) else onError(resources.getString(R.string.editor_error_camera))
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) stageForCrop(uri) }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) pdf = uri.toString() }
    val api = OwnTemplates(items,
        onAdd = { source, size, landscape ->
            addSize = size; addLandscape = landscape
            when (source) {
                "camera" -> try { takePhoto.launch(CameraCapture.target(context)) }
                    catch (_: android.content.ActivityNotFoundException) { onError(resources.getString(R.string.editor_error_camera)) }
                    catch (error: SecurityException) { AppAnalytics.recordFailure(error, "camera-refused"); onError(resources.getString(R.string.editor_error_camera)) }
                "gallery" -> pickImage.launch(arrayOf("image/*"))
                else -> pickPdf.launch(arrayOf("application/pdf"))
            }
        },
        onDelete = { name -> scope.launch { withContext(Dispatchers.IO) { templates.delete(name) }; refresh() } })
    return OwnTemplatesFlow(templates, api) {
        cropPath?.let { path ->
            fun drop() { cropPath = null; templates.discard(java.io.File(path)) }
            TemplateCropDialog(path, addSize, addLandscape, cover = covers, onCancel = ::drop, onConfirm = { left, top, right, bottom, landscape ->
                cropPath = null
                scope.launch {
                    try { withContext(Dispatchers.IO) { if (covers) templates.addCover(java.io.File(path), left, top, right, bottom) else templates.addCropped(java.io.File(path), left, top, right, bottom, landscape, addSize) }; refresh() }
                    catch (error: CancellationException) { throw error }
                    catch (error: Throwable) { failed(error) }
                    finally { withContext(NonCancellable) { templates.discard(java.io.File(path)) } }
                }
            })
        }
        pdf?.let { uri ->
            PdfTemplatePicker(Uri.parse(uri), files, templates, onImported = { scope.launch { refresh() } }, onError = ::failed, onClose = { pdf = null })
        }
    }
}
