package com.allient.folio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Offline, a model download waits for the network without ever failing, so it is not started. */
internal fun online(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
    return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}

/** Turning Beautify on without the language that reads the writing: says what is missing, and downloads it here. */
@Composable
internal fun BeautifySetupDialog(onReady: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onReady)
    var language by remember { mutableStateOf(HandwritingRecognizer.language(context)) }
    var picking by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val busy = download != null
    fun start() {
        problem = null
        val tag = language
        download = scope.launch {
            try {
                if (!online(context) && withTimeoutOrNull(1_000) { HandwritingRecognizer.isDownloaded(tag) } != true) { problem = R.string.editor_beautify_setup_offline; return@launch }
                HandwritingRecognizer.download(tag)
                HandwritingRecognizer.setLanguage(context, tag)
                done()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppAnalytics.recordDownload(error, "beautify_setup")
                problem = R.string.tools_hw_download_failed
            } finally {
                download = null
            }
        }
    }
    // The window opens before ML Kit has said whether the language is here; when it is, there is nothing to download.
    LaunchedEffect(Unit) {
        val tag = language
        val here = try { HandwritingRecognizer.isDownloaded(tag) } catch (error: CancellationException) { throw error } catch (_: Exception) { false }
        if (here && tag == language && download == null) done()
    }
    AlertDialog({ if (!busy) onDismiss() }, modifier = Modifier.testTag("beautify-setup"),
        title = { Text(stringResource(R.string.editor_beautify_setup_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.editor_beautify_setup_text))
                OutlinedButton({ picking = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("beautify-setup-language"), enabled = !busy) {
                    Text(stringResource(R.string.tools_hw_language) + ": " + displayName(language))
                }
                Text(stringResource(R.string.editor_beautify_setup_size), style = MaterialTheme.typography.bodySmall)
                if (busy) Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.editor_beautify_setup_downloading, displayName(language)))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                problem?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button({ start() }, Modifier.testTag("beautify-setup-download"), enabled = !busy) {
                Text(stringResource(if (problem != null) R.string.main_try_again else R.string.font_download_accept))
            }
        },
        dismissButton = { TextButton({ download?.cancel(); onDismiss() }, Modifier.testTag("beautify-setup-cancel")) { Text(stringResource(R.string.editor_cancel)) } })
    if (picking) LanguagePickerDialog(language, HandwritingRecognizer.recentLanguages(context), { picking = false; language = it; problem = null }, { picking = false })
}
