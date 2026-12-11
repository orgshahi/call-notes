package ir.shahi.callnotes.ui.person

import android.content.ActivityNotFoundException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.FollowUpStatus
import ir.shahi.callnotes.core.FollowUps
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.data.CallRow
import ir.shahi.callnotes.data.NoteEntity
import ir.shahi.callnotes.data.PersonEntity
import ir.shahi.callnotes.data.Tags
import ir.shahi.callnotes.phone.ContactIntents
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.ui.theme.CallColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One line of a person's history: a call (with its notes) or a manual note. */
sealed interface PersonItem {
    val time: Long

    data class Call(val row: CallRow, val notes: List<NoteEntity>) : PersonItem {
        override val time get() = row.startTime
    }

    data class Manual(val note: NoteEntity) : PersonItem {
        override val time get() = note.createdAt
    }
}

data class PersonState(
    val person: PersonEntity? = null,
    val items: List<PersonItem> = emptyList(),
    val openFollowUps: List<NoteEntity> = emptyList(),
    val totalCalls: Int = 0,
    val talkSeconds: Long = 0,
    val settings: AppSettings = AppSettings(),
    val ignored: Boolean = false,
    val loaded: Boolean = false,
)

class PersonViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val phone: String = handle.get<String>("phone").orEmpty()

    val state = combine(
        c.repository.persons.observe(phone),
        c.repository.calls.forPhone(phone),
        c.repository.notes.forPhone(phone),
        c.settings.settings,
    ) { person, calls, notes, settings ->
        val byCall = notes.filter { it.callId != null }.groupBy { it.callId!! }
        val items = (calls.map { PersonItem.Call(it, byCall[it.id].orEmpty()) } +
            notes.filter { it.callId == null }.map { PersonItem.Manual(it) })
            .sortedByDescending { it.time }
        PersonState(
            person = person,
            items = items,
            openFollowUps = notes.filter { it.followUpDate != null && !it.followUpDone }.sortedBy { it.followUpDate },
            totalCalls = calls.size,
            talkSeconds = calls.sumOf { it.durationSeconds },
            settings = settings,
            ignored = phone in settings.ignoredNumbers,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonState())

    fun savePerson(name: String, jobTitle: String, company: String) {
        viewModelScope.launch { c.repository.savePerson(phone, name, jobTitle, company) }
    }

    fun setIgnored(ignored: Boolean) {
        viewModelScope.launch {
            if (ignored) c.settings.addIgnoredNumber(phone) else c.settings.removeIgnoredNumber(phone)
        }
    }

    fun refreshContacts() {
        viewModelScope.launch { runCatching { c.repository.refreshContactNames() } }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { PersonViewModel(this[APPLICATION_KEY]!!.appContainer, createSavedStateHandle()) }
        }
    }
}

/** «صفحهٔ شخص»: everything known about one number, newest first. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonScreen(
    onBack: () -> Unit,
    onOpenCall: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    onNewNote: (String) -> Unit,
    vm: PersonViewModel = viewModel(factory = PersonViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf(false) }
    val person = state.person
    val calendar = state.settings.calendar
    val name = person?.displayName

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshContacts() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name ?: "شخص", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت") }
                },
                actions = {
                    if (vm.phone.isNotEmpty()) {
                        IconButton(onClick = {
                            runCatching {
                                context.startActivity(ContactIntents.dial(vm.phone))
                            }
                        }) { Icon(Icons.Filled.Call, contentDescription = "تماس") }
                    }
                    IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, contentDescription = "ویرایش مشخصات") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onNewNote(vm.phone) },
                icon = { Icon(Icons.Filled.EditNote, contentDescription = null) },
                text = { Text("یادداشت جدید") },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "head") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(name ?: Formats.phone(vm.phone), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (person?.isInContacts == true) {
                            Text("از مخاطبین گوشی", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val work = listOfNotNull(
                            person?.jobTitle?.takeIf { it.isNotBlank() },
                            person?.company?.takeIf { it.isNotBlank() },
                        ).joinToString("، ")
                        if (work.isNotEmpty()) Text(work, style = MaterialTheme.typography.bodyLarge)
                        if (name != null) Text(Formats.phone(vm.phone), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            PersianDigits.toPersian("${state.totalCalls} تماس") +
                                if (state.talkSeconds > 0) " · مجموع مکالمه " + Formats.duration(state.talkSeconds) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (person?.isInContacts != true && vm.phone.isNotEmpty()) {
                                AssistChip(
                                    onClick = {
                                        try {
                                            context.startActivity(
                                                ContactIntents.insert(vm.phone, person?.customName.orEmpty(), person?.company.orEmpty(), person?.jobTitle.orEmpty())
                                            )
                                        } catch (_: ActivityNotFoundException) {
                                        }
                                    },
                                    label = { Text("افزودن به مخاطبین") },
                                    leadingIcon = { Icon(Icons.Filled.PersonAdd, contentDescription = null, Modifier.size(18.dp)) },
                                )
                            }
                            if (vm.phone.isNotEmpty()) {
                                AssistChip(
                                    onClick = { vm.setIgnored(!state.ignored) },
                                    label = { Text(if (state.ignored) "برداشتن از نادیده‌ها" else "نادیده گرفتن این شماره") },
                                )
                            }
                        }
                    }
                }
            }

            if (state.openFollowUps.isNotEmpty()) {
                item(key = "fu") {
                    Text("پیگیری‌های باز", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                items(state.openFollowUps, key = { "fu${it.id}" }) { note ->
                    val status = FollowUps.status(note.followUpDate!!, false, Formats.today())
                    Card(
                        Modifier.fillMaxWidth().clickable { onOpenNote(note.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (status == FollowUpStatus.OVERDUE) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Event, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    Formats.dayHeader(note.followUpDate, calendar) + " · " + FollowUps.label(status),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(note.text.ifBlank { "پیگیری" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            item(key = "hist") {
                Text("تاریخچه", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (state.loaded && state.items.isEmpty()) {
                item(key = "empty") {
                    Text("هنوز تماس یا یادداشتی نیست.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
            items(state.items, key = {
                when (it) {
                    is PersonItem.Call -> "c${it.row.id}"
                    is PersonItem.Manual -> "n${it.note.id}"
                }
            }) { item ->
                when (item) {
                    is PersonItem.Call -> CallHistoryCard(item, calendar, onOpenCall, onOpenNote)
                    is PersonItem.Manual -> NoteCard(item.note, calendar, "یادداشت دستی") { onOpenNote(item.note.id) }
                }
            }
        }
    }

    if (editing) {
        var n by rememberSaveable { mutableStateOf(person?.customName.orEmpty()) }
        var j by rememberSaveable { mutableStateOf(person?.jobTitle.orEmpty()) }
        var co by rememberSaveable { mutableStateOf(person?.company.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("مشخصات") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (person?.isInContacts == true) {
                        Text(
                            "نام از مخاطبین گوشی خوانده می‌شود: ${person.contactName}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        OutlinedTextField(n, { n = it }, label = { Text("نام") }, singleLine = true)
                    }
                    OutlinedTextField(j, { j = it }, label = { Text("سمت") }, singleLine = true)
                    OutlinedTextField(co, { co = it }, label = { Text("شرکت") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { vm.savePerson(n, j, co); editing = false }) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("انصراف") } },
        )
    }
}

@Composable
private fun CallHistoryCard(
    item: PersonItem.Call,
    calendar: ir.shahi.callnotes.settings.CalendarKind,
    onOpenCall: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
) {
    val row = item.row
    val (icon, tint, label) = when (row.direction) {
        CallDirection.INCOMING -> Triple(Icons.AutoMirrored.Filled.CallReceived, CallColors.incoming, "ورودی")
        CallDirection.OUTGOING -> Triple(Icons.AutoMirrored.Filled.CallMade, CallColors.outgoing, "خروجی")
        CallDirection.MISSED -> Triple(Icons.AutoMirrored.Filled.CallMissed, CallColors.missed, "بی‌پاسخ")
    }
    Card(
        Modifier.fillMaxWidth().clickable { onOpenCall(row.id) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "تماس $label · " + Formats.dateTime(row.startTime, calendar) +
                        if (row.durationSeconds > 0) " · " + Formats.duration(row.durationSeconds) else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (item.notes.isEmpty()) {
                Text("بدون یادداشت", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            item.notes.forEach { note ->
                Column(Modifier.fillMaxWidth().clickable { onOpenNote(note.id) }.padding(vertical = 2.dp)) {
                    Text(note.text.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium)
                    NoteMeta(note, calendar)
                }
            }
        }
    }
}

@Composable
private fun NoteCard(note: NoteEntity, calendar: ir.shahi.callnotes.settings.CalendarKind, label: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$label · " + Formats.dateTime(note.createdAt, calendar), style = MaterialTheme.typography.bodySmall)
            Text(note.text.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium)
            NoteMeta(note, calendar)
        }
    }
}

@Composable
private fun NoteMeta(note: NoteEntity, calendar: ir.shahi.callnotes.settings.CalendarKind) {
    val tags = Tags.decode(note.tags)
    val meta = buildList {
        if (tags.isNotEmpty()) add(tags.joinToString(" ") { "#$it" })
        note.followUpDate?.let {
            add("پیگیری: " + Formats.date(it, calendar) + if (note.followUpDone) " (انجام شد)" else "")
        }
    }
    if (meta.isNotEmpty()) {
        Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}
