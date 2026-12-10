package ir.shahi.callnotes.ui.callbacks

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CatchUpSource
import ir.shahi.callnotes.data.CallbackRow
import ir.shahi.callnotes.phone.ContactIntents
import ir.shahi.callnotes.telephony.CallbackNotifier
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CallbacksViewModel(private val container: AppContainer) : ViewModel() {
    val items = container.repository.callbacks.observeOpen()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun sync() {
        viewModelScope.launch { runCatching { container.catchUp.run(CatchUpSource.APP_OPEN) } }
    }

    fun done(id: Long) {
        container.callbackNotifier.cancel(id)
        viewModelScope.launch { container.repository.markCallbackDone(id) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { CallbacksViewModel(this[APPLICATION_KEY]!!.appContainer) }
        }
    }
}

/** «باید زنگ بزنم»: unanswered calls and unanswered waiting calls, one row per number. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallbacksScreen(
    onBack: () -> Unit,
    vm: CallbacksViewModel = viewModel(factory = CallbacksViewModel.Factory),
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Back from the dialer: a call that connected closes its item.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.sync() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("باید زنگ بزنم") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
            )
        },
    ) { padding ->
        val list = items
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        "موردی نمانده است.",
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list.orEmpty(), key = { it.id }) { item ->
                CallbackCard(
                    item = item,
                    onCall = {
                        try {
                            context.startActivity(ContactIntents.dial(CallbackNotifier.dialNumber(item.phone)))
                        } catch (_: ActivityNotFoundException) {
                        }
                    },
                    onDone = { vm.done(item.id) },
                )
            }
            item {
                Text(
                    "وقتی با این شماره تماس بگیرید و وصل شود، یا تماس بعدی‌اش را جواب دهید، مورد خودکار بسته می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
    }
}

@Composable
private fun CallbackCard(item: CallbackRow, onCall: () -> Unit, onDone: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                item.displayName ?: Formats.phone(item.phone),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val sub = listOfNotNull(
                item.company?.takeIf { it.isNotBlank() },
                if (item.displayName != null) Formats.phone(item.phone) else null,
            ).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(CallbackNotifier.describe(item), style = MaterialTheme.typography.bodyMedium)
            item.snoozedUntil?.takeIf { it > System.currentTimeMillis() }?.let {
                Text(
                    "یادآوری دوباره: ساعت ${Formats.time(it)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onCall) {
                    Icon(Icons.Filled.Call, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("زنگ بزن")
                }
                OutlinedButton(onClick = onDone) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("انجام شد")
                }
            }
        }
    }
}
