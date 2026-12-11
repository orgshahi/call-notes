package ir.shahi.callnotes.ui.report

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.RangeKind
import ir.shahi.callnotes.core.RankLine
import ir.shahi.callnotes.core.Report
import ir.shahi.callnotes.core.ReportFormatter
import ir.shahi.callnotes.core.ReportRange
import ir.shahi.callnotes.settings.CalendarKind
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.ui.components.CalendarDatePickerDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId

class ReportViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val initial = handle.get<String>("range")?.let { runCatching { RangeKind.valueOf(it) }.getOrNull() } ?: RangeKind.TODAY

    private val _range = MutableStateFlow(rangeFor(initial))
    val range = _range.asStateFlow()
    private val _report = MutableStateFlow<Report?>(null)
    val report = _report.asStateFlow()

    init { reload() }

    fun select(kind: RangeKind) {
        if (kind != RangeKind.CUSTOM) {
            _range.value = rangeFor(kind)
            reload()
        }
    }

    fun custom(from: Long, to: Long) {
        _range.value = ReportRange.custom(from, to)
        reload()
    }

    /** Back on screen (e.g. after writing a note from the list): recompute. */
    fun reload() {
        val r = _range.value
        viewModelScope.launch { _report.value = c.reports.report(r) }
    }

    private fun rangeFor(kind: RangeKind): ReportRange {
        val today = Formats.today()
        return when (kind) {
            RangeKind.TODAY, RangeKind.CUSTOM -> ReportRange.today(today)
            RangeKind.THIS_WEEK -> ReportRange.thisWeek(today)
            RangeKind.THIS_MONTH -> ReportRange.thisMonth(today)
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { ReportViewModel(this[APPLICATION_KEY]!!.appContainer, createSavedStateHandle()) }
        }

        /** `CallMind-1405-09-14_1405-09-20` (Latin digits, safe in every file system). */
        fun fileBase(r: ReportRange): String {
            fun d(day: Long) = Jalali.fromEpochDay(day).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }
            return if (r.fromDay == r.toDay) "CallMind-${d(r.fromDay)}" else "CallMind-${d(r.fromDay)}_${d(r.toDay)}"
        }
    }
}

/** «گزارش»: counts and lists for a chosen range, with text, PDF and Markdown outputs. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(
    onBack: () -> Unit,
    onOpenCall: (Long) -> Unit,
    onOpenNote: (Long) -> Unit,
    onOpenPerson: (String) -> Unit,
    onManualNote: (String) -> Unit,
    vm: ReportViewModel = viewModel(factory = ReportViewModel.Factory),
) {
    val context = LocalContext.current
    val range by vm.range.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    var menu by rememberSaveable { mutableStateOf(false) }
    var pickFrom by rememberSaveable { mutableStateOf(false) }
    var pickTo by rememberSaveable { mutableStateOf<Long?>(null) }
    val zone = ZoneId.systemDefault()
    val base = ReportViewModel.fileBase(range)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.reload() }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val r = report
        if (uri != null && r != null) ReportExport.save(context, uri) { ReportExport.writePdf(context, ReportFormatter.text(r, zone), it) }
    }
    val saveMd = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val r = report
        if (uri != null && r != null) ReportExport.save(context, uri) { it.write(ReportFormatter.markdown(r, zone).toByteArray()) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("گزارش") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت") }
                },
                actions = {
                    val r = report
                    IconButton(enabled = r != null, onClick = {
                        r?.let { ReportExport.shareText(context, ReportFormatter.text(it, zone), "گزارش CallMind", "اشتراک گزارش") }
                    }) { Icon(Icons.Filled.Share, contentDescription = "اشتراک متن") }
                    Box {
                        IconButton(enabled = r != null, onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "خروجی‌های دیگر")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("کپی متن گزارش") }, onClick = {
                                menu = false; r?.let { ReportExport.copy(context, ReportFormatter.text(it, zone)) }
                            })
                            DropdownMenuItem(text = { Text("اشتراک PDF") }, onClick = {
                                menu = false
                                r?.let { ReportExport.sharePdf(context, ReportFormatter.text(it, zone), "$base.pdf") }
                            })
                            DropdownMenuItem(text = { Text("ذخیرهٔ PDF…") }, onClick = { menu = false; savePdf.launch("$base.pdf") })
                            DropdownMenuItem(text = { Text("ذخیرهٔ فایل ‎.md‎ …") }, onClick = { menu = false; saveMd.launch("$base.md") })
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "ranges") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        RangeKind.TODAY to "امروز",
                        RangeKind.THIS_WEEK to "این هفته",
                        RangeKind.THIS_MONTH to "این ماه",
                    ).forEach { (k, label) ->
                        FilterChip(selected = range.kind == k, onClick = { vm.select(k) }, label = { Text(label) })
                    }
                    FilterChip(
                        selected = range.kind == RangeKind.CUSTOM,
                        onClick = { pickFrom = true },
                        label = { Text("بازهٔ دلخواه…") },
                    )
                }
            }
            item(key = "title") {
                Text(range.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            val r = report
            if (r == null || r.range != range) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                return@LazyColumn
            }

            item(key = "claude") {
                FilledTonalButton(
                    onClick = { ReportExport.shareMarkdown(context, ReportFormatter.markdown(r, zone), "$base.md") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ارسال برای Claude")
                }
            }

            item(key = "counts") { Counts(r) }

            if (r.withoutNotes.isNotEmpty()) {
                item(key = "wnh") { Header("تماس‌های بدون یادداشت", r.withoutNotes.size) }
                items(r.withoutNotes, key = { "w" + (it.call?.id ?: it.time) }) { e ->
                    val call = e.call ?: return@items
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onOpenPerson(call.phone) }) {
                                Text(who(call.phone, e.person?.name, e.person?.company), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    dir(call.direction) + " · " + Formats.dateTime(call.startTime, CalendarKind.SHAMSI) +
                                        if (call.durationSeconds > 0) " · " + Formats.duration(call.durationSeconds) else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedButton(onClick = { onOpenCall(call.id) }) { Text("ثبت") }
                        }
                    }
                }
            }

            if (r.overdueFollowUps.isNotEmpty() || r.openFollowUps.isNotEmpty()) {
                item(key = "fuh") { Header("پیگیری‌های باز", r.overdueFollowUps.size + r.openFollowUps.size) }
                items(r.overdueFollowUps + r.openFollowUps, key = { "f${it.note.id}" }) { f ->
                    val overdue = f.note.followUpDay!! < Formats.today()
                    Card(
                        Modifier.fillMaxWidth().clickable { onOpenNote(f.note.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (overdue) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(who(f.note.phone, f.person?.name, f.person?.company), fontWeight = FontWeight.Bold)
                            Text(f.note.text.ifBlank { "پیگیری" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                Formats.dayHeader(f.note.followUpDay!!, CalendarKind.SHAMSI) + if (overdue) " · عقب‌افتاده" else "",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }

            if (r.openCallbacks.isNotEmpty()) {
                item(key = "cbh") { Header("باید زنگ بزنم (باز)", r.openCallbacks.size) }
                items(r.openCallbacks, key = { "b" + it.item.phone }) { b ->
                    Text(
                        "• " + who(b.item.phone, b.person?.name, b.person?.company) +
                            if (b.item.missedCount > 1) PersianDigits.toPersian(" (${b.item.missedCount} بار)") else "",
                        modifier = Modifier.fillMaxWidth().clickable { onOpenPerson(b.item.phone) }.padding(vertical = 4.dp),
                    )
                }
            }

            if (r.topPeople.isNotEmpty()) {
                item(key = "tph") { Header("پرتماس‌ترین افراد", null) }
                items(r.topPeople, key = { "p" + (it.phone ?: it.label) }) { line ->
                    Rank(line) { line.phone?.let(onOpenPerson) }
                }
            }
            if (r.topCompanies.isNotEmpty()) {
                item(key = "tch") { Header("پرتماس‌ترین شرکت‌ها", null) }
                items(r.topCompanies, key = { "co" + it.label }) { line -> Rank(line, null) }
            }
            if (r.byTag.isNotEmpty() || r.untagged > 0) {
                item(key = "tags") {
                    Column {
                        Header("تماس‌ها به تفکیک برچسب", null)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            r.byTag.forEach { (tag, n) -> Text(PersianDigits.toPersian("#$tag: $n")) }
                            if (r.untagged > 0) Text(PersianDigits.toPersian("بدون برچسب: ${r.untagged}"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (r.totalCalls == 0 && r.entries.isEmpty()) {
                item(key = "empty") {
                    Text("در این بازه تماس یا یادداشتی نیست.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
            item(key = "manual") {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                TextButton(onClick = { onManualNote("") }) { Text("یادداشت دستی تازه") }
            }
        }
    }

    if (pickFrom) {
        CalendarDatePickerDialog(
            initialEpochDay = range.fromDay,
            calendar = CalendarKind.SHAMSI,
            onDismiss = { pickFrom = false },
            onPick = { pickFrom = false; pickTo = it },
        )
    }
    pickTo?.let { from ->
        CalendarDatePickerDialog(
            initialEpochDay = maxOf(from, range.toDay),
            calendar = CalendarKind.SHAMSI,
            onDismiss = { pickTo = null },
            onPick = { vm.custom(from, it); pickTo = null },
        )
    }
}

@Composable
private fun Counts(r: Report) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Stat("ورودی", r.incoming, Modifier.weight(1f))
                Stat("خروجی", r.outgoing, Modifier.weight(1f))
                Stat("بی‌پاسخ", r.missed, Modifier.weight(1f))
                Stat("باید زنگ بزنم", r.openCallbacks.size, Modifier.weight(1f))
            }
            Text(
                PersianDigits.toPersian("مجموع ${r.totalCalls} تماس · مکالمه ") + ReportFormatter.duration(r.talkSeconds) +
                    PersianDigits.toPersian(" · ${r.withoutNotes.size} بدون یادداشت"),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(PersianDigits.toPersian(value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun Header(title: String, count: Int?) {
    Text(
        if (count == null) title else PersianDigits.toPersian("$title ($count)"),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Rank(line: RankLine, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
    ) {
        Text(line.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            PersianDigits.toPersian("${line.calls} تماس") + if (line.talkSeconds > 0) " · " + ReportFormatter.duration(line.talkSeconds) else "",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun who(phone: String, name: String?, company: String?): String {
    val n = name?.takeIf { it.isNotBlank() } ?: Formats.phone(phone)
    val co = company?.takeIf { it.isNotBlank() && it != name }
    return if (co != null) "$n ($co)" else n
}

private fun dir(d: CallDirection) = when (d) {
    CallDirection.INCOMING -> "ورودی"
    CallDirection.OUTGOING -> "خروجی"
    CallDirection.MISSED -> "بی‌پاسخ"
}
