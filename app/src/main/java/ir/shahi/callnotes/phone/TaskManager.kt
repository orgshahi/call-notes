package ir.shahi.callnotes.phone

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.lifecycleScope
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.TaskManagerSync
import ir.shahi.callnotes.core.TmNote
import ir.shahi.callnotes.core.TmPendingBatch
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.data.NoteDao
import ir.shahi.callnotes.data.TmRow
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * The batch that was copied and is waiting for «چسباندی؟». Kept in SharedPreferences so it
 * survives the app being closed while the user is in Task Manager.
 */
class TaskManagerOutbox(context: Context) {
    private val prefs = context.getSharedPreferences("task_manager_outbox", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow(load())

    val pending: StateFlow<TmPendingBatch?> = state

    fun save(batch: TmPendingBatch) {
        prefs.edit().putString(KEY, json.encodeToString(TmPendingBatch.serializer(), batch)).apply()
        state.value = batch
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
        state.value = null
    }

    private fun load(): TmPendingBatch? = prefs.getString(KEY, null)?.let {
        runCatching { json.decodeFromString(TmPendingBatch.serializer(), it) }.getOrNull()
    }

    private companion object {
        const val KEY = "pending"
    }
}

/**
 * Manual link to Task Manager («اتصال دستی به Task Manager»): copies one line per follow-up,
 * remembers the batch and opens Task Manager's address. Nothing is marked as sent until the user
 * answers «بله» on coming back. No internet permission: the browser or the Claude app opens the link.
 */
object TaskManager {

    fun toTmNote(row: TmRow): TmNote = TmNote(
        noteId = row.id,
        name = row.displayName ?: Formats.phone(row.phone).ifBlank { null },
        company = row.company,
        text = row.text,
        followUpDay = row.followUpDate,
        followUpDone = row.followUpDone,
        followUpMinute = null, // notes have a date only; the builder adds «ساعت» when there is a time
        sentHash = row.tmSentHash,
    )

    /** How many follow-ups are «برای ارسال» (never sent, or changed since). */
    fun observeUnsentCount(notes: NoteDao): Flow<Int> =
        notes.observeTmRows().map { rows -> TaskManagerSync.selectUnsent(rows.map(::toTmNote)).size }

    suspend fun unsentCount(notes: NoteDao): Int = observeUnsentCount(notes).first()

    /** «ارسال جدیدها»: every unsent or changed follow-up in one batch. */
    suspend fun sendNew(activity: Activity) {
        val c = activity.appContainer
        val unsent = TaskManagerSync.selectUnsent(c.repository.notes.observeTmRows().first().map(::toTmNote))
        if (unsent.isEmpty()) {
            Toast.makeText(activity, "چیزی برای ارسال نیست", Toast.LENGTH_SHORT).show()
            return
        }
        deliver(activity, unsent)
    }

    /** The button on one note: the same line and flow, in a one-item batch (even if sent before). */
    suspend fun sendOne(activity: Activity, noteId: Long) {
        val note = activity.appContainer.repository.notes.tmRow(noteId)?.let(::toTmNote)
        if (note == null || !TaskManagerSync.isSendable(note)) {
            Toast.makeText(activity, "این یادداشت پیگیری باز با متن ندارد", Toast.LENGTH_SHORT).show()
            return
        }
        deliver(activity, listOf(note))
    }

    private suspend fun deliver(activity: Activity, notes: List<TmNote>) {
        val c = activity.appContainer
        val (text, batch) = TaskManagerSync.prepare(notes, System.currentTimeMillis())
        activity.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("CallMind", text))
        // Copying alone marks nothing as sent: the batch waits for «بله».
        c.taskManagerOutbox.save(batch)
        val copied = PersianDigits.toPersian("${notes.size} پیگیری کپی شد")
        c.diagnostics.log(Diagnostics.TASK_MANAGER, copied)
        val url = c.settings.current().taskManagerUrl.trim()
        val opened = url.isNotEmpty() && runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (opened) {
            Toast.makeText(activity, "$copied؛ در Task Manager بچسبانید", Toast.LENGTH_LONG).show()
        } else {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            try {
                activity.startActivity(Intent.createChooser(share, "ارسال پیگیری").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, copied, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** «بله»: each note gets the hash of the line that was copied; then the batch is cleared. */
    suspend fun confirm(context: Context) {
        val c = context.appContainer
        val batch = c.taskManagerOutbox.pending.value ?: return
        TaskManagerSync.confirm(batch, System.currentTimeMillis()).forEach {
            c.repository.notes.setTmSent(it.noteId, it.hash, it.sentAt)
        }
        c.taskManagerOutbox.clear()
        c.diagnostics.log(Diagnostics.TASK_MANAGER, PersianDigits.toPersian("${batch.items.size} پیگیری تأیید شد (بله)"))
    }

    /** «نه»: forget the batch; unchanged items stay in the next one. */
    suspend fun decline(context: Context) {
        val c = context.appContainer
        val n = c.taskManagerOutbox.pending.value?.items?.size ?: return
        c.taskManagerOutbox.clear()
        c.diagnostics.log(Diagnostics.TASK_MANAGER, PersianDigits.toPersian("$n پیگیری تأیید نشد (نه)"))
    }

    fun intent(context: Context, noteId: Long): Intent =
        Intent(context, TaskManagerActivity::class.java)
            .putExtra(TaskManagerActivity.EXTRA_NOTE_ID, noteId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
}

/**
 * Asks «{n} پیگیری را در Task Manager چسباندی؟» whenever the app comes back (ON_RESUME) while a
 * copied batch is waiting. Placed inside the unlocked content, so it appears after the app lock.
 */
@Composable
fun TaskManagerConfirmDialog() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf<TmPendingBatch?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batch = context.appContainer.taskManagerOutbox.pending.value
    }
    val b = batch ?: return
    AlertDialog(
        onDismissRequest = {}, // needs an answer: «بله» or «نه»
        title = { Text("Task Manager") },
        text = { Text(PersianDigits.toPersian("${b.items.size} پیگیری را در Task Manager چسباندی؟")) },
        confirmButton = {
            TextButton(onClick = {
                batch = null
                scope.launch { TaskManager.confirm(context) }
            }) { Text("بله") }
        },
        dismissButton = {
            TextButton(onClick = {
                batch = null
                scope.launch { TaskManager.decline(context) }
            }) { Text("نه") }
        },
    )
}

/** Invisible activity behind the notification button «ارسال به Task Manager». */
class TaskManagerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(EXTRA_NOTE_ID, -1)
        lifecycleScope.launch {
            TaskManager.sendOne(this@TaskManagerActivity, id)
            appContainer.followUpNotifier.cancel(id)
            finish()
        }
    }

    companion object {
        const val EXTRA_NOTE_ID = "note_id"
    }
}
