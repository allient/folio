package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.CalendarAccount
import com.allient.folio.CalendarProblem
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import com.allient.folio.OutsideCalendar
import com.allient.folio.OutsideLine
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The calendars that are not Folio's, and what the person can do with them: see them, or not. */
class OutsideHost(
    val days: Map<Int, List<OutsideLine>>,
    /** Whether the calendars Android keeps are shown, and which there are. */
    val device: Boolean, val deviceCalendars: List<OutsideCalendar>,
    /** Android does not let Folio see them. */
    val blocked: Boolean,
    val accounts: List<CalendarAccount>, val reading: Boolean,
    val onDevice: (Boolean) -> Unit, val onOpenSettings: () -> Unit, val onShow: (String, Boolean) -> Unit,
    val onAdd: (address: String, user: String, password: String, done: (CalendarProblem?) -> Unit) -> Unit,
    val onRemove: (String) -> Unit, val onRefresh: () -> Unit,
    /** The calendar is on the screen: a good time to look for changes. [visit] changes when the person comes back to it. */
    val onSeen: () -> Unit, val visit: Int,
) {
    fun calendar(id: String) = deviceCalendars.firstOrNull { it.id == id } ?: accounts.firstNotNullOfOrNull { account -> account.calendars.firstOrNull { it.id == id } }
}

/** Where people have their calendars, by the name they know. Only the server's address differs. */
private enum class CalendarService(val label: String, val address: String) {
    Namecheap("Namecheap Private Email", "https://dav.privateemail.com"), ICloud("iCloud", "https://caldav.icloud.com"), Fastmail("Fastmail", "https://caldav.fastmail.com"), Other("", "")
}

@Composable
internal fun OutsideCalendarsWindow(host: OutsideHost, calendar: CalendarHost, onDismiss: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) { AddAccountWindow(host) { adding = false }; return }
    HomeWindow(stringResource(Res.string.calendars_title), "calendars", onDismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            PreferenceGroup(stringResource(Res.string.nav_calendar)) {
                PreferenceRow(stringResource(Res.string.calendar_week_start)) {
                    val days = listOf(WEEK_OF_DEVICE to stringResource(Res.string.theme_system)) + listOf(6, 5, 0).map { it to calendar.words.weekdayName(it) }
                    PreferenceSelect(days, calendar.weekStart, "calendar-week-start", "week-start", onSelect = calendar.onWeekStart)
                }
            }
            Text(stringResource(Res.string.calendars_read_only), Modifier.padding(top = 24.dp), fontSize = 15.sp, lineHeight = 21.sp, color = FolioColors.Muted)
            PreferenceGroup(stringResource(Res.string.calendars_device)) {
                PreferenceRow(stringResource(Res.string.calendars_device_show), stringResource(if (host.blocked) Res.string.calendars_blocked else if (host.device && host.deviceCalendars.isEmpty()) Res.string.calendars_device_empty else Res.string.calendars_device_detail),
                    Modifier.toggleable(host.device && !host.blocked, role = Role.Switch) { host.onDevice(it) }.testTag("calendars-device"),
                    below = if (host.blocked) ({ TextButton(host.onOpenSettings, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp)) { Text(stringResource(Res.string.calendars_settings)) } }) else null) { PreferenceSwitch(host.device && !host.blocked) {} }
                if (!host.blocked) host.deviceCalendars.forEach { CalendarRow(it, host.onShow) }
            }
            host.accounts.forEach { account ->
                PreferenceGroup(account.name) {
                    account.calendars.forEachIndexed { index, calendar -> CalendarRow(calendar, host.onShow, index > 0) }
                    if (account.calendars.isNotEmpty()) PreferenceDivider()
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(when { host.reading -> stringResource(Res.string.calendars_reading); account.problem != null -> problemText(account.problem); else -> stringResource(Res.string.calendars_updated, calendar.clock(account.updated)) },
                            Modifier.weight(1f).padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 13.sp, lineHeight = 18.sp, color = if (account.problem != null && !host.reading) FolioColors.Danger else FolioColors.Muted)
                        TextButton({ host.onRemove(account.id) }, Modifier.heightIn(min = 48.dp).testTag("calendars-remove")) { Text(stringResource(Res.string.calendars_remove), color = FolioColors.Danger) }
                    }
                }
            }
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ adding = true }, Modifier.heightIn(min = 48.dp).testTag("calendars-add")) { LucideGlyph(FolioIcons.Plus, Modifier.padding(end = 8.dp).size(18.dp), LocalHomeStyle.current.title); Text(stringResource(Res.string.calendars_add)) }
                if (host.accounts.isNotEmpty()) TextButton(host.onRefresh, Modifier.heightIn(min = 48.dp).testTag("calendars-refresh"), enabled = !host.reading) { Text(stringResource(Res.string.calendars_refresh)) }
            }
        }
    }
}

@Composable
private fun ColumnScope.CalendarRow(calendar: OutsideCalendar, onShow: (String, Boolean) -> Unit, divider: Boolean = true) {
    if (divider) PreferenceDivider()
    Row(Modifier.fillMaxWidth().toggleable(calendar.shown, role = Role.Checkbox) { onShow(calendar.id, it) }.heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp).testTag("calendars-show"), verticalAlignment = Alignment.CenterVertically) {
        CalendarDot(calendar, 12)
        Text(calendar.name, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 15.sp, lineHeight = 20.sp, color = FolioColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Checkbox(calendar.shown, null, Modifier.padding(10.dp))
    }
}

/** A calendar's own colour, which its owner chose. */
@Composable
internal fun CalendarDot(calendar: OutsideCalendar?, size: Int, faint: Boolean = false) =
    Box(Modifier.size(size.dp).background((calendar?.let { Color(it.colour).copy(alpha = 1f) } ?: FolioColors.Muted).copy(alpha = if (faint) .5f else 1f), CircleShape))

@Composable
private fun problemText(problem: CalendarProblem) = stringResource(when (problem) {
    CalendarProblem.Password -> Res.string.calendars_wrong_password; CalendarProblem.Offline -> Res.string.calendars_offline
    CalendarProblem.NotFound -> Res.string.calendars_not_found; CalendarProblem.Unsafe -> Res.string.calendars_unsafe; CalendarProblem.Other -> Res.string.calendars_failed
})

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAccountWindow(host: OutsideHost, onDismiss: () -> Unit) = HomeWindow(stringResource(Res.string.calendars_add), "calendars-account", onDismiss) {
    var service by rememberSaveable { mutableStateOf(CalendarService.Namecheap) }
    var address by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    // Not saved with the screen: it would be written to the system's memory of it.
    var password by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<CalendarProblem?>(null) }
    var open by remember { mutableStateOf(false) }
    val other = stringResource(Res.string.calendars_other)
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ExposedDropdownMenuBox(open, { if (!connecting) open = it }) {
            OutlinedTextField(service.label.ifEmpty { other }, {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).testTag("calendars-service"), readOnly = true, label = { Text(stringResource(Res.string.calendars_service)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }, shape = shape)
            ExposedDropdownMenu(open, { open = false }) { CalendarService.entries.forEach { each -> DropdownMenuItem({ Text(each.label.ifEmpty { other }) }, { service = each; open = false; problem = null }, Modifier.testTag("calendars-service-${each.name.lowercase()}")) } }
        }
        if (service == CalendarService.Other) OutlinedTextField(address, { address = it.trim(); problem = null }, Modifier.fillMaxWidth().testTag("calendars-address"), enabled = !connecting, label = { Text(stringResource(Res.string.calendars_address)) }, placeholder = { Text("https://") },
            singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next), shape = shape)
        OutlinedTextField(user, { user = it.trim(); problem = null }, Modifier.fillMaxWidth().testTag("calendars-user"), enabled = !connecting, label = { Text(stringResource(Res.string.calendars_user)) },
            singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), shape = shape)
        OutlinedTextField(password, { password = it; problem = null }, Modifier.fillMaxWidth().testTag("calendars-password"), enabled = !connecting, label = { Text(stringResource(Res.string.calendars_password)) }, visualTransformation = PasswordVisualTransformation(),
            singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), shape = shape, isError = problem == CalendarProblem.Password)
        Text(stringResource(Res.string.calendars_password_hint), fontSize = 13.sp, lineHeight = 18.sp, color = FolioColors.Muted)
        problem?.let { Text(problemText(it), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("calendars-problem"), fontSize = 14.sp, lineHeight = 20.sp, color = FolioColors.Danger) }
    }
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp), horizontalArrangement = Arrangement.End) {
        Button({ connecting = true; problem = null; host.onAdd(service.address.ifEmpty { address }, user, password) { failed -> connecting = false; if (failed == null) onDismiss() else problem = failed } },
            Modifier.heightIn(min = 48.dp).testTag("calendars-connect"), enabled = !connecting && user.isNotEmpty() && password.isNotEmpty() && (service != CalendarService.Other || address.isNotEmpty())) {
            Text(stringResource(if (connecting) Res.string.calendars_connecting else Res.string.calendars_connect), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
