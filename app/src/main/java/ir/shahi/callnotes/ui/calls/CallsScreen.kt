package ir.shahi.callnotes.ui.calls

import androidx.activity.compose.LocalActivity
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.runtime.rememberCoroutineScope
import ir.shahi.callnotes.phone.TaskManager
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.data.CallRow
import ir.shahi.callnotes.data.NoteRow
import ir.shahi.callnotes.phone.BatteryIntents
import ir.shahi.callnotes.phone.Permissions
import ir.shahi.callnotes.settings.CalendarKind
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.ui.components.BatteryOptimizationCard
import ir.shahi.callnotes.ui.components.CallCapturePermissionCard
import ir.shahi.callnotes.ui.theme.CallColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    onOpenCall: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    onManualNote: () -> Unit,
    onOpenCallbacks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenFollowUps: () -> Unit,
    onOpenPerson: (String) -> Unit,
    viewModel: CallsViewModel = viewModel(factory = CallsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val dueFollowUps by viewModel.dueFollowUps.collectAsStateWithLifecycle()
    val unsentTaskManager by viewModel.unsentTaskManager.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    // Re-read permissions and battery state every time the screen comes back to the front.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumeTick++
        viewModel.sync()
    }
    val hasCapture = remember(resumeTick) { Permissions.hasCallCapture(context) }
    val batteryOk = remember(resumeTick) { BatteryIntents.isIgnoringOptimizations(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CallMind") },
                actions = {
                    // «ارسال جدیدها»: copies only new or changed follow-ups and opens Task Manager.
                    IconButton(onClick = { activity?.let { a -> scope.launch { TaskManager.sendNew(a) } } }) {
                        BadgedBox(badge = {
                            if (unsentTaskManager > 0) Badge { Text(PersianDigits.toPersian(unsentTaskManager)) }
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = PersianDigits.toPersian("ارسال جدیدها به Task Manager ($unsentTaskManager)"),
                            )
                        }
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "جست‌وجو")
                    }
                    IconButton(onClick = onOpenReport) {
                        Icon(Icons.Filled.Assessment, contentDescription = "گزارش")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "تنظیمات")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onManualNote,
                icon = { Icon(Icons.Filled.EditNote, contentDescription = null) },
                text = { Text("یادداشت دستی") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!hasCapture) {
                item(key = "perm") { CallCapturePermissionCard(onChanged = { resumeTick++; viewModel.sync() }) }
            } else if (!batteryOk && !state.settings.batteryHintDismissed) {
                item(key = "battery") { BatteryOptimizationCard(onDismiss = viewModel::dismissBatteryHint) }
            }

            if (state.openCallbacks > 0) {
                item(key = "callbacks") { CallbacksCard(state.openCallbacks, onOpenCallbacks) }
            }
            if (dueFollowUps > 0) {
                item(key = "followups") { FollowUpsCard(dueFollowUps, onOpenFollowUps) }
            }

            item(key = "filters") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = !state.onlyWithoutNotes,
                        onClick = { viewModel.setOnlyWithoutNotes(false) },
                        label = { Text("همه") },
                    )
                    FilterChip(
                        selected = state.onlyWithoutNotes,
                        onClick = { viewModel.setOnlyWithoutNotes(true) },
                        label = { Text("بدون یادداشت") },
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onOpenFollowUps) { Text("پیگیری‌ها") }
                }
            }

            if (state.loaded && state.groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (state.onlyWithoutNotes) "همهٔ تماس‌ها یادداشت دارند."
                        else "هنوز تماسی ثبت نشده است.",
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.groups.forEach { group ->
                item(key = "d${group.epochDay}") {
                    Text(
                        Formats.dayHeader(group.epochDay, state.settings.calendar),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    )
                }
                items(group.items, key = { it.key }) { item ->
                    when (item) {
                        is TimelineItem.Call -> CallCard(
                            item.row, state.settings.calendar,
                            onClick = { onOpenCall(item.row.id) },
                            onLongClick = { onOpenPerson(item.row.phone) },
                        )
                        is TimelineItem.ManualNote -> ManualNoteCard(item.row) { onOpenNote(item.row.id) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallCard(row: CallRow, calendar: CalendarKind, onClick: () -> Unit, onLongClick: () -> Unit) {
    val hasNote = row.noteCount > 0
    val (icon, tint) = directionIcon(row.direction)
    val name = row.contactName?.takeIf { it.isNotBlank() } ?: row.customName?.takeIf { it.isNotBlank() }
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "صفحهٔ شخص"),
        colors = CardDefaults.cardColors(
            containerColor = if (hasNote) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp).padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name ?: Formats.phone(row.phone),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    row.company?.takeIf { it.isNotBlank() },
                    if (name != null) Formats.phone(row.phone) else null,
                ).joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hasNote) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            row.lastNote.orEmpty().ifBlank { "یادداشت" },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        "بدون یادداشت",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Formats.time(row.startTime), style = MaterialTheme.typography.bodySmall)
                if (row.durationSeconds > 0) {
                    Text(
                        Formats.duration(row.durationSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualNoteCard(row: NoteRow, onClick: () -> Unit) {
    val name = row.contactName?.takeIf { it.isNotBlank() } ?: row.customName?.takeIf { it.isNotBlank() }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name ?: Formats.phone(row.phone),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("یادداشت دستی", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (row.text.isNotBlank()) {
                    Text(row.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Box { Text(Formats.time(row.createdAt), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun CallbacksCard(count: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.PhoneCallback, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(
                "باید زنگ بزنم (${PersianDigits.toPersian(count)})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun FollowUpsCard(count: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Event, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(
                "پیگیری‌های امروز (${PersianDigits.toPersian(count)})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

private fun directionIcon(direction: CallDirection): Pair<ImageVector, androidx.compose.ui.graphics.Color> = when (direction) {
    CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to CallColors.incoming
    CallDirection.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to CallColors.outgoing
    CallDirection.MISSED -> Icons.AutoMirrored.Filled.CallMissed to CallColors.missed
}
