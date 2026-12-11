package ir.shahi.callnotes.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.overlay.OverlayWindows
import ir.shahi.callnotes.overlay.ScreeningRole
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.settings.CalendarKind
import ir.shahi.callnotes.settings.ReminderTarget
import ir.shahi.callnotes.ui.lock.AppLock
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun SettingsSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Hint(sub)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeRow(label: String, sub: String?, hour: Int, minute: Int, onChange: (Int, Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Hint(sub)
        }
        Text(
            PersianDigits.toPersian("%02d:%02d".format(hour, minute)),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    if (open) {
        val state = rememberTimePickerState(hour, minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onChange(state.hour, state.minute); open = false }) { Text("تأیید") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("انصراف") } },
            text = { TimePicker(state = state) },
        )
    }
}

/** Preset tags, dictation language and calendar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteSettings(st: AppSettings, vm: SettingsViewModel) {
    SettingsSection("یادداشت")
    Text("برچسب‌های آماده", style = MaterialTheme.typography.bodyLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        st.presetTags.forEach { tag ->
            InputChip(
                selected = false,
                onClick = { vm.setTags(st.presetTags - tag) },
                label = { Text(tag) },
                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "حذف $tag", Modifier.size(16.dp)) },
            )
        }
    }
    var newTag by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(newTag, { newTag = it }, label = { Text("برچسب تازه") }, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(enabled = newTag.isNotBlank(), onClick = { vm.setTags(st.presetTags + newTag.trim()); newTag = "" }) { Text("افزودن") }
    }

    Text("زبان دیکته", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(st.dictationLanguage == "fa-IR", { vm.setDictation("fa-IR") }, label = { Text("فارسی") })
        FilterChip(st.dictationLanguage == "en-US", { vm.setDictation("en-US") }, label = { Text("انگلیسی") })
    }
    Text("تقویم", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(st.calendar == CalendarKind.SHAMSI, { vm.setCalendar(CalendarKind.SHAMSI) }, label = { Text("شمسی") })
        FilterChip(st.calendar == CalendarKind.GREGORIAN, { vm.setCalendar(CalendarKind.GREGORIAN) }, label = { Text("میلادی") })
    }
}

/** Follow-up reminder time and target, Task Manager address and sentence template. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FollowUpSettings(st: AppSettings, vm: SettingsViewModel) {
    SettingsSection("پیگیری و Task Manager")
    TimeRow("ساعت یادآوری پیگیری", "روز پیگیری در این ساعت اعلان می‌آید", st.reminderHour, st.reminderMinute, vm::setReminderTime)
    Text("یادآوری کجا باشد؟", style = MaterialTheme.typography.bodyLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(st.reminderTarget == ReminderTarget.APP_ONLY, { vm.setReminderTarget(ReminderTarget.APP_ONLY) }, label = { Text("فقط اپ") })
        FilterChip(st.reminderTarget == ReminderTarget.TASK_MANAGER_ONLY, { vm.setReminderTarget(ReminderTarget.TASK_MANAGER_ONLY) }, label = { Text("فقط Task Manager") })
        FilterChip(st.reminderTarget == ReminderTarget.BOTH, { vm.setReminderTarget(ReminderTarget.BOTH) }, label = { Text("هر دو") })
    }
    var url by remember(st.taskManagerUrl) { mutableStateOf(st.taskManagerUrl) }
    OutlinedTextField(
        url, { url = it },
        label = { Text("نشانی Task Manager") },
        placeholder = { Text("https://…") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = if (url != st.taskManagerUrl) { { TextButton(onClick = { vm.setTaskManagerUrl(url) }) { Text("ذخیره") } } } else null,
    )
    Hint("خالی باشد، متن پیگیری با منوی اشتراک‌گذاری اندروید فرستاده می‌شود.")
    var template by remember(st.followUpTemplate) { mutableStateOf(st.followUpTemplate) }
    OutlinedTextField(
        template, { template = it },
        label = { Text("قالب جملهٔ پیگیری") },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        trailingIcon = if (template != st.followUpTemplate) { { TextButton(onClick = { vm.setTemplate(template) }) { Text("ذخیره") } } } else null,
    )
    Hint("جای‌نگهدارها: {نام} {شرکت} {متن} {تاریخ}")
}

/** «گزارش هفته» notification day and time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeeklyReportSettings(st: AppSettings, vm: SettingsViewModel) {
    SettingsSection("گزارش هفته")
    ToggleRow("اعلان «گزارش هفته»", st.weeklyReportEnabled, sub = "خلاصهٔ هفته از شنبه تا همان لحظه") {
        vm.setWeekly(it, st.weeklyReportDay, st.weeklyReportHour, st.weeklyReportMinute)
    }
    if (st.weeklyReportEnabled) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Jalali.WEEKDAY_NAMES.forEachIndexed { i, name ->
                FilterChip(st.weeklyReportDay == i, { vm.setWeekly(true, i, st.weeklyReportHour, st.weeklyReportMinute) }, label = { Text(name) })
            }
        }
        TimeRow("ساعت گزارش", null, st.weeklyReportHour, st.weeklyReportMinute) { h, m -> vm.setWeekly(true, st.weeklyReportDay, h, m) }
    }
}

/** Caller card, floating window, call screening role and the overlay permission. */
@Composable
internal fun CallWindowsSettings(st: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val canDraw = remember(tick) { OverlayWindows.canDraw(context) }
    val roleAvailable = remember(tick) { ScreeningRole.available(context) }
    val roleHeld = remember(tick) { ScreeningRole.held(context) }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }

    SettingsSection("هنگام تماس")
    ToggleRow(
        "کارت تماس",
        st.callerCardEnabled,
        sub = "هنگام زنگ و شماره‌گیری: نام، شرکت، آخرین یادداشت و پیگیری باز (فقط اگر چیزی ثبت شده باشد)",
        onChange = vm::setCallerCard,
    )
    ToggleRow(
        "پنجرهٔ شناور بعد از تماس",
        st.floatingAfterCall,
        sub = "پنجرهٔ کوچک یادداشت روی صفحه؛ اعلان هم می‌ماند",
        onChange = vm::setFloating,
    )
    Text(
        if (canDraw) "اجازهٔ «نمایش روی برنامه‌های دیگر»: داده شده"
        else "اجازهٔ «نمایش روی برنامه‌های دیگر» داده نشده؛ کارت تماس به‌صورت اعلان می‌آید و پنجرهٔ شناور کار نمی‌کند.",
        style = MaterialTheme.typography.bodySmall,
        color = if (canDraw) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
    if (!canDraw) {
        OutlinedButton(onClick = {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                )
            } catch (_: ActivityNotFoundException) {
            }
        }) { Text("دادن اجازهٔ نمایش روی برنامه‌ها") }
    }
    Hint("در گوشی‌های شیائومی و پوکو (MIUI / HyperOS) در «سایر مجوزها»، «نمایش پنجره‌های بازشو هنگام اجرا در پس‌زمینه» و «نمایش در صفحهٔ قفل» را هم روشن کنید.")

    Text("نقش «شناسایی تماس» (اختیاری)", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
    Hint(
        when {
            roleHeld -> "فعال است. هیچ تماسی رد یا مسدود نمی‌شود."
            roleAvailable -> "در دسترس است ولی فعال نیست. کارت تماس بدون آن هم کار می‌کند؛ این نقش فقط برای شماره‌های خارج از مخاطبین زودتر خبر می‌دهد."
            else -> "روی این گوشی در دسترس نیست. کارت تماس از راه وضعیت خط تلفن کار می‌کند."
        }
    )
    if (roleAvailable && !roleHeld) {
        OutlinedButton(onClick = { ScreeningRole.requestIntent(context)?.let { runCatching { role.launch(it) } } }) {
            Text("فعال کردن نقش شناسایی تماس")
        }
    }
}

/** App lock. */
@Composable
internal fun LockSettings(st: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    SettingsSection("حریم خصوصی")
    val usable = remember { AppLock.canUse(context) }
    ToggleRow(
        "قفل اپ",
        st.lockEnabled,
        enabled = usable || st.lockEnabled,
        sub = if (usable) "با اثر انگشت یا قفل صفحهٔ گوشی. ویجت هم فقط تعدادها را نشان می‌دهد."
        else "اول برای گوشی قفل صفحه (رمز، الگو یا اثر انگشت) بگذارید.",
        onChange = vm::setLock,
    )
}

/** JSON backup, CSV export and restore through Android's file picker (no storage permission). */
@Composable
internal fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backup = context.appContainer.backup
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var withSettings by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val stamp = remember {
        Jalali.fromEpochDay(LocalDate.now().toEpochDay()).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }
    }
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { backup.exportJson(uri) }
                .onSuccess { toast(PersianDigits.toPersian("پشتیبان ذخیره شد ($it یادداشت)")) }
                .onFailure { toast("ذخیرهٔ پشتیبان ممکن نشد: ${it.message}") }
            busy = false
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { backup.exportCsv(uri) }
                .onSuccess { toast(PersianDigits.toPersian("فایل CSV ذخیره شد ($it یادداشت)")) }
                .onFailure { toast("ذخیرهٔ CSV ممکن نشد: ${it.message}") }
            busy = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }

    SettingsSection("پشتیبان‌گیری")
    Hint("پشتیبان کامل (JSON) همه‌چیز را دارد: اشخاص، تماس‌ها، یادداشت‌ها، «باید زنگ بزنم» و تنظیمات. فایل را در Google Drive یا جای امن دیگری نگه دارید.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedButton(enabled = !busy, onClick = { exportJson.launch("CallMind-backup-$stamp.json") }) { Text("پشتیبان کامل") }
        OutlinedButton(enabled = !busy, onClick = { exportCsv.launch("CallMind-notes-$stamp.csv") }) { Text("خروجی CSV") }
    }
    OutlinedButton(enabled = !busy, onClick = { runCatching { pick.launch(arrayOf("*/*")) } }) { Text("بازگردانی از فایل…") }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("بازگردانی پشتیبان") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("داده‌های فایل با داده‌های فعلی ادغام می‌شوند؛ چیزی پاک نمی‌شود و موارد تکراری دوباره اضافه نمی‌شوند.")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { withSettings = !withSettings }) {
                        Checkbox(withSettings, { withSettings = it })
                        Text("تنظیمات هم بازگردانده شود (فقط پشتیبان JSON)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    restoreUri = null
                    scope.launch {
                        busy = true
                        runCatching { backup.restore(uri, withSettings) }
                            .onSuccess {
                                toast(
                                    if (it.total == 0) "چیز تازه‌ای در فایل نبود"
                                    else PersianDigits.toPersian("بازگردانی شد: ${it.notes} یادداشت، ${it.calls} تماس، ${it.persons} شخص")
                                )
                            }
                            .onFailure { toast(it.message ?: "فایل خوانده نشد") }
                        busy = false
                    }
                }) { Text("بازگردانی") }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("انصراف") } },
        )
    }
}
