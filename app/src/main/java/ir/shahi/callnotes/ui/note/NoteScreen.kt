package ir.shahi.callnotes.ui.note

import android.app.Activity
import android.content.ActivityNotFoundException
import android.speech.RecognizerIntent
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.phone.ContactIntents
import ir.shahi.callnotes.phone.Dictation
import ir.shahi.callnotes.phone.TaskManager
import ir.shahi.callnotes.settings.ReminderTarget
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.ui.components.CalendarDatePickerDialog

/** Set once dictation fails in this process: the mic button then stays hidden, silently. */
private object DictationState {
    var failed by mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteScreen(
    onDone: () -> Unit,
    onEditNote: (Long) -> Unit,
    onOpenPerson: (String) -> Unit,
    vm: NoteViewModel = viewModel(factory = NoteViewModel.Factory),
) {
    val context = LocalContext.current
    val hostActivity = LocalActivity.current
    val calendar = vm.settings.calendar
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm.done) {
        if (vm.done) {
            val noteId = vm.taskManagerNoteId
            val activity = hostActivity
            // Same line and flow as «ارسال جدیدها», as a one-item batch.
            if (noteId != null && activity != null) TaskManager.sendOne(activity, noteId)
            onDone()
        }
    }
    // Back from Android's contact form: the new contact's name replaces the app's own name.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshContacts() }

    val dictationAvailable = remember { Dictation.isAvailable(context) } && !DictationState.failed
    val dictationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    vm.text = if (vm.text.isBlank()) spoken else vm.text.trimEnd() + " " + spoken
                }
            }
            Activity.RESULT_CANCELED -> Unit
            else -> DictationState.failed = true // service error: hide the mic, keyboard dictation remains
        }
    }

    val textFocus = remember { FocusRequester() }
    val phoneFocus = remember { FocusRequester() }
    LaunchedEffect(vm.loaded) {
        if (vm.loaded && vm.mode != NoteMode.EDIT) {
            runCatching {
                if (vm.mode == NoteMode.MANUAL && vm.phoneInput.isBlank()) phoneFocus.requestFocus()
                else textFocus.requestFocus()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.mode == NoteMode.EDIT) "ویرایش یادداشت" else "یادداشت") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                actions = {
                    if (vm.mode == NoteMode.EDIT) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "حذف یادداشت")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, modifier = Modifier.imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { vm.save() },
                        enabled = vm.loaded,
                        modifier = Modifier.weight(1f),
                    ) { Text("ذخیره") }
                    // Spec: with a follow-up date, offer sending it to Task Manager (unless reminders are app-only).
                    if (vm.followUpDate != null && vm.settings.reminderTarget != ReminderTarget.APP_ONLY) {
                        OutlinedButton(onClick = { vm.save(sendToTaskManager = true) }, enabled = vm.loaded) {
                            Text("ذخیره و ارسال به Task Manager")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- Who was it? -------------------------------------------------------------
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("کی بود؟", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

                    vm.call?.let { call ->
                        val dir = when (call.direction) {
                            CallDirection.INCOMING -> "تماس ورودی"
                            CallDirection.OUTGOING -> "تماس خروجی"
                            CallDirection.MISSED -> "تماس بی‌پاسخ"
                        }
                        val parts = listOfNotNull(
                            dir,
                            Formats.dateTime(call.startTime, calendar),
                            if (call.durationSeconds > 0) Formats.duration(call.durationSeconds) else null,
                        )
                        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }

                    if (vm.mode == NoteMode.MANUAL) {
                        OutlinedTextField(
                            value = vm.phoneInput,
                            onValueChange = vm::onPhoneInput,
                            label = { Text("شمارهٔ تلفن") },
                            singleLine = true,
                            isError = vm.error != null,
                            supportingText = vm.error?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth().focusRequester(phoneFocus),
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(Formats.phone(vm.phone), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            if (vm.phone.isNotEmpty()) {
                                TextButton(onClick = { onOpenPerson(vm.phone) }) { Text("صفحهٔ شخص") }
                            }
                        }
                    }

                    val person = vm.person
                    if (person?.isInContacts == true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(person.contactName.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text("(از مخاطبین گوشی)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        OutlinedTextField(
                            value = vm.customName,
                            onValueChange = { vm.customName = it },
                            label = { Text("نام") },
                            placeholder = { Text("مثلاً کارشناس خرید نفت بهران") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = vm.jobTitle,
                            onValueChange = { vm.jobTitle = it },
                            label = { Text("سمت") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = vm.company,
                            onValueChange = { vm.company = it },
                            label = { Text("شرکت") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (person?.isInContacts != true && vm.phone.isNotEmpty()) {
                        OutlinedButton(onClick = {
                            val intent = ContactIntents.insert(
                                vm.call?.rawNumber ?: vm.phone, vm.customName, vm.company, vm.jobTitle,
                            )
                            try {
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                            }
                        }) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("افزودن به مخاطبین گوشی")
                        }
                    }
                }
            }

            // ---- What did they say? -----------------------------------------------------
            Text("چی می‌گفت؟", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(
                value = vm.text,
                onValueChange = { vm.text = it },
                placeholder = { Text("خلاصهٔ گفتگو…") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth().focusRequester(textFocus),
                trailingIcon = if (dictationAvailable) {
                    {
                        IconButton(onClick = {
                            try {
                                dictationLauncher.launch(Dictation.intent(vm.settings.dictationLanguage))
                            } catch (_: ActivityNotFoundException) {
                                DictationState.failed = true
                            }
                        }) { Icon(Icons.Filled.Mic, contentDescription = "دیکتهٔ صوتی") }
                    }
                } else null,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tags = (vm.settings.presetTags + vm.selectedTags).distinct()
                tags.forEach { tag ->
                    FilterChip(
                        selected = tag in vm.selectedTags,
                        onClick = { vm.toggleTag(tag) },
                        label = { Text(tag) },
                    )
                }
            }

            // ---- Follow-up ----------------------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Event, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                val f = vm.followUpDate
                Text(
                    if (f == null) "تاریخ پیگیری: ندارد" else "پیگیری: " + Formats.dayHeader(f, calendar),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).clickable { showDatePicker = true },
                )
                if (f != null) {
                    IconButton(onClick = { vm.followUpDate = null }) {
                        Icon(Icons.Filled.Close, contentDescription = "حذف تاریخ پیگیری")
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val today = Formats.today()
                AssistChip(onClick = { vm.followUpDate = today + 1 }, label = { Text("فردا") })
                AssistChip(onClick = { vm.followUpDate = today + 3 }, label = { Text("۳ روز بعد") })
                AssistChip(onClick = { vm.followUpDate = today + 7 }, label = { Text("هفتهٔ بعد") })
                AssistChip(onClick = { showDatePicker = true }, label = { Text("انتخاب تاریخ…") })
            }

            // ---- Other notes of this call ------------------------------------------------
            if (vm.mode == NoteMode.FOR_CALL && vm.callNotes.isNotEmpty()) {
                HorizontalDivider()
                Text("یادداشت‌های قبلی این تماس", style = MaterialTheme.typography.titleSmall)
                vm.callNotes.forEach { note ->
                    Card(Modifier.fillMaxWidth().clickable { onEditNote(note.id) }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(Formats.dateTime(note.createdAt, calendar), style = MaterialTheme.typography.labelSmall)
                            Text(note.text.ifBlank { "—" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        CalendarDatePickerDialog(
            initialEpochDay = vm.followUpDate,
            calendar = calendar,
            onDismiss = { showDatePicker = false },
            onPick = { vm.followUpDate = it; showDatePicker = false },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف یادداشت؟") },
            text = { Text("این یادداشت برای همیشه حذف می‌شود.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("انصراف") } },
        )
    }
}
