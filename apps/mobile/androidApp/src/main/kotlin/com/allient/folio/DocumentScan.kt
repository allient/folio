package com.allient.folio

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/** What came back from the scanner: every page in one PDF, and each page as a picture. */
internal class Scan(val pdf: Uri?, val pictures: List<Uri>)

/** Whether paper can be put in front of a camera: a tablet with only a front camera has nothing to scan with, so it is not offered there. */
internal fun canScanPaper(context: android.content.Context): Boolean = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA)

/**
 * Scans paper with the scanner of Google Play services: it finds the edges, straightens the page and cleans the paper.
 * It runs on the device in its own screen, so Folio needs no camera permission. A device without it (or without room for
 * it) gets a message that points to Take photo. [pageLimit] 0 means as many pages as wanted.
 */
@Composable
internal fun rememberDocumentScanner(pageLimit: Int = 0, onScanned: (Scan) -> Unit, onUnavailable: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scanned by rememberUpdatedState(onScanned)
    val unavailable by rememberUpdatedState(onUnavailable)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
        val pictures = scan?.pages.orEmpty().map { it.imageUri }
        if (scan?.pdf == null && pictures.isEmpty()) unavailable(resources.getString(R.string.scan_failed)) else scanned(Scan(scan?.pdf?.uri, pictures))
    }
    return {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF, GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .apply { if (pageLimit > 0) setPageLimit(pageLimit) }.build()
        val activity = context.findActivity()
        if (activity != null) try {
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { sender -> runCatching { launcher.launch(IntentSenderRequest.Builder(sender).build()) }.onFailure { unavailable(resources.getString(R.string.scan_unavailable)) } }
                .addOnFailureListener { error -> AppAnalytics.recordFailure(error, "scan"); unavailable(resources.getString(R.string.scan_unavailable)) }
        } catch (error: Exception) { AppAnalytics.recordFailure(error, "scan"); unavailable(resources.getString(R.string.scan_unavailable)) }
    }
}
