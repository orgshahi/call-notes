package ir.shahi.callnotes.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.data.DiagnosticEntity
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class DiagnosticsViewModel(private val diagnostics: Diagnostics) : ViewModel() {
    val entries = diagnostics.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun clear() = viewModelScope.launch { diagnostics.clear() }

    companion object {
        val Factory = viewModelFactory {
            initializer { DiagnosticsViewModel(this[APPLICATION_KEY]!!.appContainer.diagnostics) }
        }
    }
}

/** `۱۹ آذر ۱۴:۳۰:۰۵` */
private fun stamp(millis: Long): String {
    val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val j = Jalali.fromEpochDay(Formats.epochDayOf(millis))
    return PersianDigits.toPersian(
        "${j.day} ${Jalali.MONTH_NAMES[j.month - 1]} %02d:%02d:%02d".format(t.hour, t.minute, t.second)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    vm: DiagnosticsViewModel = viewModel(factory = DiagnosticsViewModel.Factory),
) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("عیب‌یابی") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                actions = {
                    IconButton(onClick = { copyAll(context, entries) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "کپی همه")
                    }
                    IconButton(onClick = { vm.clear() }) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "پاک کردن")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            item {
                Text(
                    "آخرین ${PersianDigits.toPersian(Diagnostics.KEEP)} رویداد. اگر اعلانی نیامد یا پشت‌خطی ثبت نشد، با دکمهٔ کپی این فهرست را بفرستید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "هنوز رویدادی ثبت نشده است.",
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(entries, key = { it.id }) { e ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(
                        "${stamp(e.time)} · ${Diagnostics.label(e.kind)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = kindColor(e.kind) ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(e.message, style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun kindColor(kind: String): Color? = when (kind) {
    Diagnostics.WAITING_RING, Diagnostics.WAITING_STOP -> MaterialTheme.colorScheme.tertiary
    Diagnostics.CALLBACK -> MaterialTheme.colorScheme.primary
    Diagnostics.ERROR -> MaterialTheme.colorScheme.error
    else -> null
}

private fun copyAll(context: Context, entries: List<DiagnosticEntity>) {
    val text = entries.joinToString("\n") { "${stamp(it.time)} [${it.kind}] ${it.message}" }
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("عیب‌یابی یادداشت تماس", text))
    Toast.makeText(context, "کپی شد", Toast.LENGTH_SHORT).show()
}
