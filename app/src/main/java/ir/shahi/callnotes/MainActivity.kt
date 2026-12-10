package ir.shahi.callnotes

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ir.shahi.callnotes.ui.AppNavigation
import ir.shahi.callnotes.ui.theme.CallNotesTheme

class MainActivity : ComponentActivity() {

    /** Call id from an after-call notification, waiting to be opened by the navigation. */
    private var pendingCallId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingCallId = intent.callIdExtra()
        setContent {
            CallNotesTheme {
                AppNavigation(
                    pendingCallId = pendingCallId,
                    onPendingConsumed = { pendingCallId = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.callIdExtra()?.let { pendingCallId = it }
    }

    private fun Intent.callIdExtra(): Long? =
        if (action == ACTION_OPEN_NOTE) getLongExtra(EXTRA_CALL_ID, -1).takeIf { it > 0 } else null

    companion object {
        const val ACTION_OPEN_NOTE = "ir.shahi.callnotes.OPEN_NOTE"
        const val EXTRA_CALL_ID = "call_id"

        fun openNoteIntent(context: Context, callId: Long): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_NOTE)
                .putExtra(EXTRA_CALL_ID, callId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
