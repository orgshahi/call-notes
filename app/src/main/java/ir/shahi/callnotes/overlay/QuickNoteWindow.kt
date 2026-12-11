package ir.shahi.callnotes.overlay

import android.content.Context
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.shahi.callnotes.MainActivity
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.data.CallEntity
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.data.PersonEntity
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.telephony.persianLabel
import ir.shahi.callnotes.ui.Formats
import ir.shahi.callnotes.widget.CallMindWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Optional «پنجرهٔ شناور بعد از تماس»: a small window over whatever is on screen, to write a
 * one-line note right after the call. The after-call notification stays as a fallback and is
 * removed once the note is saved here.
 */
object QuickNoteWindow {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun show(context: Context, call: CallEntity, person: PersonEntity?) {
        val app = context.applicationContext
        OverlayWindows.show(app, OverlayWindows.Slot.QUICK_NOTE, focusable = true) { controls ->
            Content(call, person, controls,
                onSave = { name, text, followUp ->
                    controls.close()
                    scope.launch { save(app, call, person, name, text, followUp) }
                },
                onOpenFull = {
                    controls.close()
                    runCatching { app.startActivity(MainActivity.openNoteIntent(app, call.id)) }
                },
            )
        }
    }

    private suspend fun save(context: Context, call: CallEntity, person: PersonEntity?, name: String, text: String, followUp: Long?) {
        val c = context.appContainer
        if (name.isNotBlank() && person?.displayName == null) {
            c.repository.savePerson(call.phone, name, person?.jobTitle, person?.company)
        }
        if (text.isNotBlank() || followUp != null) {
            c.repository.saveNote(null, call.id, call.phone, text, emptyList(), followUp)
        }
        c.notifier.cancelForCall(call.id)
        c.diagnostics.log(Diagnostics.NOTIFY, "یادداشت از پنجرهٔ شناور ذخیره شد: " + PhoneNumbers.display(call.phone))
        CallMindWidget.refresh(context)
    }

    @Composable
    private fun Content(
        call: CallEntity,
        person: PersonEntity?,
        controls: OverlayControls,
        onSave: (String, String, Long?) -> Unit,
        onOpenFull: () -> Unit,
    ) {
        var text by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var followUp by remember { mutableStateOf<Long?>(null) }
        val today = Formats.today()
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().pointerInput(Unit) { detectVerticalDragGestures { _, dy -> controls.dragBy(dy) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        val company = person?.company?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        Text(
                            "تماس با " + (person?.displayName ?: Formats.phone(call.phone)) + company,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            call.direction.persianLabel() + if (call.durationSeconds > 0) " · " + Formats.duration(call.durationSeconds) else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = controls.close) { Icon(Icons.Filled.Close, contentDescription = "بستن") }
                }
                if (person?.displayName == null && call.phone.isNotEmpty()) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("کی بود؟ (نام)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("چی می‌گفت؟") },
                    minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = followUp == today + 1, onClick = { followUp = if (followUp == today + 1) null else today + 1 }, label = { Text("پیگیری فردا") })
                    FilterChip(selected = followUp == today + 7, onClick = { followUp = if (followUp == today + 7) null else today + 7 }, label = { Text("هفتهٔ بعد") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onOpenFull) { Text("باز کردن کامل") }
                    Column(Modifier.weight(1f)) {}
                    Button(onClick = { onSave(name, text, followUp) }) { Text("ذخیره") }
                }
            }
        }
    }
}
