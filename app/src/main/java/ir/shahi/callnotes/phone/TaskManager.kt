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
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.TaskManagerSentence
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.FollowUpRow
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.launch

/**
 * «ارسال به Task Manager»: builds the follow-up sentence from the template, puts it on the
 * clipboard and opens Task Manager's address (or Android's share menu when none is set), so the
 * user only has to paste. No internet permission is involved: the browser / app opens the link.
 */
object TaskManager {

    fun sentence(settings: AppSettings, row: FollowUpRow): String = TaskManagerSentence.build(
        template = settings.followUpTemplate,
        name = row.displayName ?: PhoneNumbers.display(row.phone).ifEmpty { "شمارهٔ ناشناس" },
        company = row.company,
        text = row.text,
        date = Formats.date(row.followUpDate, settings.calendar),
    )

    /** Must be called from an activity (clipboard and opening a link need the foreground). */
    fun send(activity: Activity, sentence: String, url: String) {
        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("پیگیری", sentence))
        val opened = url.isNotBlank() && runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (opened) {
            Toast.makeText(activity, "متن پیگیری کپی شد؛ در Task Manager بچسبانید", Toast.LENGTH_LONG).show()
        } else {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sentence)
            try {
                activity.startActivity(Intent.createChooser(share, "ارسال پیگیری").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, "متن پیگیری کپی شد", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun intent(context: Context, noteId: Long): Intent =
        Intent(context, TaskManagerActivity::class.java)
            .putExtra(TaskManagerActivity.EXTRA_NOTE_ID, noteId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
}

/** Invisible activity behind the notification button «ارسال به Task Manager». */
class TaskManagerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(EXTRA_NOTE_ID, -1)
        lifecycleScope.launch {
            val c = appContainer
            val row = c.repository.notes.followUp(id)
            if (row != null) {
                val settings = c.settings.current()
                TaskManager.send(this@TaskManagerActivity, TaskManager.sentence(settings, row), settings.taskManagerUrl)
                c.followUpNotifier.cancel(id)
            }
            finish()
        }
    }

    companion object {
        const val EXTRA_NOTE_ID = "note_id"
    }
}
