package ir.shahi.callnotes.ui.settings

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.telephony.CallbackSummaryWorker
import ir.shahi.callnotes.telephony.FollowUpReminderWorker
import ir.shahi.callnotes.telephony.WeeklyReportWorker
import ir.shahi.callnotes.settings.CalendarKind
import ir.shahi.callnotes.settings.ReminderTarget
import ir.shahi.callnotes.ui.lock.AppLock
import ir.shahi.callnotes.widget.CallMindWidget
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer, private val app: android.app.Application) : ViewModel() {
    private val s = c.settings

    val settings = s.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Ignored numbers with the name the app knows for each. */
    val ignored = s.settings.map { st ->
        st.ignoredNumbers.sorted().map { phone -> phone to c.repository.persons.get(phone)?.displayName }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun go(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    fun setIncoming(v: Boolean) = go { s.setNotifyIncoming(v) }
    fun setOutgoing(v: Boolean) = go { s.setNotifyOutgoing(v) }
    fun setMissed(v: Boolean) = go { s.setNotifyMissed(v) }
    fun setMinDuration(v: Int) = go { s.setMinDuration(v) }
    fun setUnknownOnly(v: Boolean) = go { s.setUnknownOnly(v) }
    fun setCallbackMissed(v: Boolean) = go { s.setCallbackMissed(v) }
    fun setCallbackWaiting(v: Boolean) = go { s.setCallbackWaiting(v) }

    fun setSummaryTime(hour: Int, minute: Int) = go {
        s.setCallbackSummaryTime(hour, minute)
        CallbackSummaryWorker.schedule(app, hour, minute)
    }

    fun setTags(tags: List<String>) = go { s.setPresetTags(tags) }
    fun setDictation(tag: String) = go { s.setDictationLanguage(tag) }
    fun setCalendar(v: CalendarKind) = go { s.setCalendar(v) }
    fun setReminderTime(hour: Int, minute: Int) = go {
        s.setReminderTime(hour, minute)
        FollowUpReminderWorker.schedule(app, hour, minute)
    }
    fun setReminderTarget(v: ReminderTarget) = go { s.setReminderTarget(v) }
    fun setTaskManagerUrl(v: String) = go { s.setTaskManagerUrl(v) }
    fun setTemplate(v: String) = go { s.setFollowUpTemplate(v) }
    fun setWeekly(enabled: Boolean, day: Int, hour: Int, minute: Int) = go {
        s.setWeeklyReport(enabled, day, hour, minute)
        WeeklyReportWorker.schedule(app)
    }
    fun setCallerCard(v: Boolean) = go { s.setCallerCard(v) }
    fun setFloating(v: Boolean) = go { s.setFloatingAfterCall(v) }
    fun setLock(v: Boolean) = go {
        s.setLockEnabled(v)
        if (v) AppLock.markUnlocked() // the user is here already; lock from the next start
        CallMindWidget.refresh(app)
    }

    fun addIgnored(raw: String) = go { s.addIgnoredNumber(PhoneNumbers.normalize(raw)) }
    fun removeIgnored(phone: String) = go { s.removeIgnoredNumber(phone) }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY]!!
                SettingsViewModel(app.appContainer, app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ignored by vm.ignored.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تنظیمات") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
            )
        },
    ) { padding ->
        val st = settings ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Section("اعلان «یادداشت بگذارید» بعد از تماس")
            SwitchRow("تماس‌های ورودی", st.notifyIncoming, vm::setIncoming)
            SwitchRow("تماس‌های خروجی", st.notifyOutgoing, vm::setOutgoing)
            SwitchRow("تماس‌های بی‌پاسخ", st.notifyMissed, vm::setMissed)
            MinDurationRow(st, vm::setMinDuration)
            SwitchRow("فقط شماره‌هایی که در مخاطبین نیستند", st.unknownOnly, vm::setUnknownOnly)

            CallWindowsSettings(st, vm)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section("باید زنگ بزنم")
            SwitchRow("تماس‌های بی‌پاسخ", st.callbackMissed, vm::setCallbackMissed)
            SwitchRow("پشت‌خطی‌هایی که در حین مکالمه جواب داده نشدند", st.callbackWaiting, vm::setCallbackWaiting)
            SummaryTimeRow(st, vm::setSummaryTime)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section("شماره‌های نادیده")
            Text(
                "این شماره‌ها نه اعلان بعد از تماس می‌گیرند و نه وارد «باید زنگ بزنم» می‌شوند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IgnoredNumbers(ignored, vm::addIgnored, vm::removeIgnored)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NoteSettings(st, vm)
            FollowUpSettings(st, vm)
            WeeklyReportSettings(st, vm)
            LockSettings(st, vm)
            BackupSettings()

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenDiagnostics).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("عیب‌یابی", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "رویدادهای خط تلفن، پشت‌خطی‌ها و اعلان‌ها",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun MinDurationRow(st: AppSettings, onChange: (Int) -> Unit) {
    var value by remember(st.minDurationSeconds) { mutableStateOf(st.minDurationSeconds.toFloat()) }
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(
            PersianDigits.toPersian("حداقل مدت تماس: ${value.toInt()} ثانیه"),
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onChange(value.toInt()) },
            valueRange = 0f..120f,
            steps = 23, // 5-second steps
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SummaryTimeRow(st: AppSettings, onChange: (Int, Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("ساعت یادآوری جمع‌بندی", style = MaterialTheme.typography.bodyLarge)
            Text(
                "هر روز در این ساعت، اگر موردی باز باشد، اعلان می‌آید",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            PersianDigits.toPersian("%02d:%02d".format(st.callbackSummaryHour, st.callbackSummaryMinute)),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    if (open) {
        val state = rememberTimePickerState(st.callbackSummaryHour, st.callbackSummaryMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { onChange(state.hour, state.minute); open = false }) { Text("تأیید") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("انصراف") } },
            text = { TimePicker(state = state) },
        )
    }
}

@Composable
private fun IgnoredNumbers(
    items: List<Pair<String, String?>>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    // Android's own phone-number picker; the chosen number is readable without extra permission.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            runCatching {
                context.contentResolver.query(
                    uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
                )?.use { c -> if (c.moveToFirst()) onAdd(c.getString(0)) }
            }
        }
    }

    items.forEach { (phone, name) ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(name ?: Formats.phone(phone), style = MaterialTheme.typography.bodyLarge)
                if (name != null) {
                    Text(Formats.phone(phone), style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = { onRemove(phone) }) {
                Icon(Icons.Filled.Close, contentDescription = "حذف از نادیده‌ها")
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("شماره") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.weight(1f),
        )
        TextButton(
            enabled = PhoneNumbers.normalize(input).isNotEmpty(),
            onClick = { onAdd(input); input = "" },
        ) { Text("افزودن") }
    }
    OutlinedButton(onClick = {
        runCatching {
            pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        }
    }) {
        Icon(Icons.Filled.Contacts, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("انتخاب از مخاطبین")
    }
}
