package com.allient.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.assistant.AssistantAgent
import com.allient.folio.assistant.AssistantException
import com.allient.folio.assistant.AssistantService
import com.allient.folio.assistant.AssistantSetup
import com.allient.folio.assistant.AssistantTransport
import com.allient.folio.assistant.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The service, the person's key for it and the model. Saving asks the service for its models, which tells whether the key is
 * right before it is needed. What is typed as a key is never kept with the screen's state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantSettings(store: AssistantStore, transport: AssistantTransport, onDismiss: () -> Unit, onReady: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var service by remember { mutableStateOf(store.setup.service) }
    var address by remember { mutableStateOf(store.setup.customAddress) }
    var model by remember { mutableStateOf(store.setup.model) }
    var key by remember { mutableStateOf("") }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var choosing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val chosen = AssistantSetup(service, address, model.trim()); val kept = remember(service, address, store.ready) { store.hasKeyFor(chosen) }
    fun pick(value: AssistantService) { if (value != service) { service = value; model = if (store.setup.service == value) store.setup.model else value.model; key = ""; models = emptyList(); problem = null } }
    fun connect() {
        val typed = key.trim().ifEmpty { null }; problem = null
        if (chosen.address == null) { problem = R.string.chat_error_address to ""; return }
        if (typed == null && !kept || typed?.any { it.isWhitespace() || it.code !in 33..126 } == true) { problem = R.string.chat_error_no_key to ""; return }
        busy = true
        scope.launch {
            try {
                val secret = typed ?: withContext(Dispatchers.IO) { store.key(chosen) } ?: throw AssistantException(Trouble.Key)
                // A server of one's own may not list its models: a name that was typed is enough there.
                models = try { AssistantAgent.models(transport, chosen, secret) } catch (error: AssistantException) { if (model.isNotBlank() && error.trouble in setOf(Trouble.Model, Trouble.Other)) emptyList() else throw error }
                if (model.isBlank()) { if (models.isEmpty()) problem = R.string.chat_error_model_name to "" else choosing = true; return@launch }
                withContext(Dispatchers.IO) { store.save(chosen, typed) }; key = ""
                if (store.ready) onReady() else problem = R.string.chat_error_key to ""
            } catch (stopped: CancellationException) { throw stopped }
            catch (error: AssistantException) { problem = problemText(error.trouble) to if (error.trouble == Trouble.Key) "" else error.detail }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "assistant_settings"); problem = R.string.chat_error_other to "" }
            finally { busy = false }
        }
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().imePadding().testTag("chat-settings-dialog")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.chat_title), Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    InkToolButton(InkIcon.Close, stringResource(R.string.chat_close), onDismiss, buttonSize = 48.dp, tag = "chat-settings-close")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistantService.entries.forEach { one -> FilterChip(service == one, { pick(one) }, { Text(one.title.ifEmpty { stringResource(R.string.chat_other_service) }) }, Modifier.testTag("chat-service-${one.id}"), enabled = !busy) }
                }
                if (service == AssistantService.Custom) OutlinedTextField(address, { address = it; problem = null }, Modifier.fillMaxWidth().testTag("chat-address"), enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.chat_address)) }, placeholder = { Text("https://…/v1") },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
                Column {
                    OutlinedTextField(key, { key = it.take(500); problem = null }, Modifier.fillMaxWidth().testTag("chat-key"), enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.chat_key)) },
                        placeholder = { Text(if (kept) "••••••••••••" else "") }, supportingText = if (kept) { { Text(stringResource(R.string.chat_key_kept)) } } else null, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                    if (service.keyPage.isNotEmpty()) TextButton({ runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(service.keyPage))) } }) { Text(stringResource(R.string.chat_get_key, service.title)) }
                }
                Box {
                    OutlinedTextField(model, { model = it.take(200); problem = null }, Modifier.fillMaxWidth().testTag("chat-model"), enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.chat_model)) },
                        supportingText = if (model.isBlank()) { { Text(stringResource(R.string.chat_model_hint)) } } else null, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false),
                        trailingIcon = if (models.isEmpty()) null else { { InkToolButton(InkIcon.Down, stringResource(R.string.chat_model), { choosing = true }, buttonSize = 48.dp, tag = "chat-models") } })
                    DropdownMenu(choosing, { choosing = false }, Modifier.heightIn(max = 360.dp)) { models.forEach { name -> DropdownMenuItem({ Text(name) }, { model = name; choosing = false }) } }
                }
                Text(stringResource(R.string.chat_notice, chosen.title.ifEmpty { stringResource(R.string.chat_other_service) }), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp)
                problem?.let { (message, detail) -> Text(stringResource(message) + if (detail.isBlank()) "" else "\n$detail", Modifier.testTag("chat-settings-problem"), color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (store.ready) TextButton({ store.forget(); key = "" }, Modifier.testTag("chat-forget"), enabled = !busy) { Text(stringResource(R.string.chat_forget)) }
                    Spacer(Modifier.weight(1f))
                    Button(::connect, Modifier.heightIn(min = 48.dp).testTag("chat-connect"), enabled = !busy) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(if (store.ready) R.string.chat_save else R.string.chat_connect)) }
                }
            }
        }
    }
}
