package ir.shahi.callnotes

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import ir.shahi.callnotes.ui.lock.AppLock
import ir.shahi.callnotes.ui.lock.LockScreen
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ir.shahi.callnotes.phone.TaskManagerConfirmDialog
import ir.shahi.callnotes.ui.AppNavigation
import ir.shahi.callnotes.ui.Routes
import ir.shahi.callnotes.ui.theme.CallNotesTheme

class MainActivity : FragmentActivity() {

    /** Screen requested by a notification, waiting to be opened by the navigation. */
    private var pendingRoute by mutableStateOf<String?>(null)

    /** App lock setting; null until read. */
    private var lockEnabled by mutableStateOf<Boolean?>(null)
    private var locked by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingRoute = intent.route()
        lifecycleScope.launch {
            appContainer.settings.settings.collect { s ->
                val first = lockEnabled == null
                lockEnabled = s.lockEnabled
                // Hides the screen in the recent-apps list (and blocks screenshots) while the lock is on.
                if (s.lockEnabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (first) checkLock() else if (!s.lockEnabled) locked = false
            }
        }
        setContent {
            CallNotesTheme {
                when {
                    lockEnabled == null -> Unit
                    locked -> LockScreen(onUnlock = ::unlock)
                    else -> {
                        AppNavigation(
                            pendingRoute = pendingRoute,
                            onPendingConsumed = { pendingRoute = null },
                        )
                        TaskManagerConfirmDialog()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (lockEnabled != null && !AppLock.prompting) checkLock()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.onBackground()
    }

    private fun checkLock() {
        locked = AppLock.needsUnlock(this, lockEnabled == true)
        if (locked) unlock()
    }

    private fun unlock() {
        AppLock.prompt(this) { locked = false }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.route()?.let { pendingRoute = it }
    }

    private fun Intent.route(): String? = when (action) {
        ACTION_OPEN_NOTE -> getLongExtra(EXTRA_CALL_ID, -1).takeIf { it > 0 }?.let { Routes.noteForCall(it) }
        ACTION_EDIT_NOTE -> getLongExtra(EXTRA_NOTE_ID, -1).takeIf { it > 0 }?.let { Routes.editNote(it) }
        ACTION_OPEN_CALLBACKS -> Routes.CALLBACKS
        ACTION_OPEN_FOLLOW_UPS -> Routes.FOLLOW_UPS
        ACTION_OPEN_REPORT -> Routes.report(getStringExtra(EXTRA_RANGE) ?: "TODAY")
        ACTION_OPEN_PERSON -> getStringExtra(EXTRA_PHONE)?.let { Routes.person(it) }
        else -> null
    }

    companion object {
        const val ACTION_OPEN_NOTE = "ir.shahi.callnotes.OPEN_NOTE"
        const val ACTION_OPEN_CALLBACKS = "ir.shahi.callnotes.OPEN_CALLBACKS"
        const val ACTION_EDIT_NOTE = "ir.shahi.callnotes.EDIT_NOTE"
        const val ACTION_OPEN_FOLLOW_UPS = "ir.shahi.callnotes.OPEN_FOLLOW_UPS"
        const val ACTION_OPEN_REPORT = "ir.shahi.callnotes.OPEN_REPORT"
        const val ACTION_OPEN_PERSON = "ir.shahi.callnotes.OPEN_PERSON"
        const val EXTRA_CALL_ID = "call_id"
        const val EXTRA_NOTE_ID = "note_id"
        const val EXTRA_RANGE = "range"
        const val EXTRA_PHONE = "phone"

        private fun open(context: Context, action: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun editNoteIntent(context: Context, noteId: Long): Intent =
            open(context, ACTION_EDIT_NOTE).putExtra(EXTRA_NOTE_ID, noteId)

        fun followUpsIntent(context: Context): Intent = open(context, ACTION_OPEN_FOLLOW_UPS)

        /** [range] is a RangeKind name: TODAY, THIS_WEEK or THIS_MONTH. */
        fun reportIntent(context: Context, range: String): Intent =
            open(context, ACTION_OPEN_REPORT).putExtra(EXTRA_RANGE, range)

        fun personIntent(context: Context, phone: String): Intent =
            open(context, ACTION_OPEN_PERSON).putExtra(EXTRA_PHONE, phone)

        fun openNoteIntent(context: Context, callId: Long): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_NOTE)
                .putExtra(EXTRA_CALL_ID, callId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** Home page (calls list), e.g. from the summary when only Task Manager items are waiting. */
        fun openHomeIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun openCallbacksIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_CALLBACKS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
