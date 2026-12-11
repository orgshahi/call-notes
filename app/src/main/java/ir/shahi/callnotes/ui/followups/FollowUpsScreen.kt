package ir.shahi.callnotes.ui.followups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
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
import ir.shahi.callnotes.core.FollowUpStatus
import ir.shahi.callnotes.core.FollowUps
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.data.FollowUpRow
import ir.shahi.callnotes.phone.TaskManager
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.widget.CallMindWidget
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FollowUpsState(
    val groups: List<Pair<FollowUpStatus, List<FollowUpRow>>> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val loaded: Boolean = false,
)

class FollowUpsViewModel(private val c: AppContainer, private val app: android.app.Application) : ViewModel() {
    val state = combine(c.repository.notes.observeFollowUps(), c.settings.settings) { rows, settings ->
        val today = Formats.today()
        val grouped = rows.groupBy { FollowUps.status(it.followUpDate, it.followUpDone, today) }
        val order = listOf(FollowUpStatus.OVERDUE, FollowUpStatus.TODAY, FollowUpStatus.UPCOMING, FollowUpStatus.DONE)
        FollowUpsState(
            groups = order.mapNotNull { s ->
                grouped[s]?.let { list -> s to if (s == FollowUpStatus.DONE) list.sortedByDescending { it.followUpDate }.take(50) else list }
            },
            settings = settings,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FollowUpsState())

    fun setDone(id: Long, done: Boolean) {
        viewModelScope.launch {
            c.repository.notes.setFollowUpDone(id, done, System.currentTimeMillis())
            if (done) c.followUpNotifier.cancel(id)
            CallMindWidget.refresh(app)
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY]!!
                FollowUpsViewModel(app.appContainer, app)
            }
        }
    }
}

/** «پیگیری‌ها»: overdue, today, upcoming and done follow-ups. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowUpsScreen(
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit,
    vm: FollowUpsViewModel = viewModel(factory = FollowUpsViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var showDone by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("پیگیری‌ها") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.loaded && state.groups.none { it.first != FollowUpStatus.DONE }) {
                item(key = "empty") {
                    Text(
                        "پیگیری بازی نیست. در صفحهٔ یادداشت «تاریخ پیگیری» بگذارید تا این‌جا بیاید.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            state.groups.forEach { (status, rows) ->
                item(key = "h$status") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            PersianDigits.toPersian("${FollowUps.label(status)} (${rows.size})"),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (status == FollowUpStatus.OVERDUE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f).padding(top = 8.dp),
                        )
                        if (status == FollowUpStatus.DONE) {
                            TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "پنهان" else "نمایش") }
                        }
                    }
                }
                if (status != FollowUpStatus.DONE || showDone) {
                    items(rows, key = { "f${it.id}" }) { row ->
                        FollowUpCard(
                            row, status, state.settings,
                            onOpen = { onOpenNote(row.id) },
                            onDone = { vm.setDone(row.id, it) },
                            onSend = activity?.let { a ->
                                { scope.launch { TaskManager.sendOne(a, row.id) } }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowUpCard(
    row: FollowUpRow,
    status: FollowUpStatus,
    settings: AppSettings,
    onOpen: () -> Unit,
    onDone: (Boolean) -> Unit,
    onSend: (() -> Unit)?,
) {
    val done = status == FollowUpStatus.DONE
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(
            containerColor = when (status) {
                FollowUpStatus.OVERDUE -> MaterialTheme.colorScheme.errorContainer
                FollowUpStatus.TODAY -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = done, onCheckedChange = onDone)
            Column(Modifier.weight(1f)) {
                val company = row.company?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                Text(
                    (row.displayName ?: Formats.phone(row.phone)) + company,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.text.ifBlank { "پیگیری" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                Text(
                    Formats.dayHeader(row.followUpDate, settings.calendar),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!done && onSend != null) {
                IconButton(onClick = onSend) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "ارسال به Task Manager")
                }
            }
        }
    }
}
