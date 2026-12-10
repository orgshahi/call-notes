package ir.shahi.callnotes.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallEndDetector
import ir.shahi.callnotes.core.DetectorState
import ir.shahi.callnotes.core.LineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives every phone line state change. When a call ends (IDLE after RINGING / OFFHOOK) it
 * reads the call log and shows the "write a note" notification.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = LineState.fromExtra(intent.getStringExtra(TelephonyManager.EXTRA_STATE)) ?: return

        val ended = synchronized(LOCK) {
            val store = DetectorStore(context)
            val (next, ended) = CallEndDetector.onState(store.load(), state, System.currentTimeMillis())
            store.save(next)
            ended
        } ?: return

        val pending = goAsync()
        scope.launch {
            try {
                CallEndHandler(context.applicationContext).handle(ended)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val LOCK = Any()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Persists [DetectorState] between broadcasts (each broadcast gets a new receiver instance). */
class DetectorStore(context: Context) {
    private val prefs = context.getSharedPreferences("call_detector", Context.MODE_PRIVATE)

    fun load(): DetectorState = DetectorState(
        last = runCatching { LineState.valueOf(prefs.getString("last", null) ?: "IDLE") }.getOrDefault(LineState.IDLE),
        callStartedAt = prefs.getLong("started", -1L).takeIf { it >= 0 },
        wentOffhook = prefs.getBoolean("offhook", false),
        startedRinging = prefs.getBoolean("ringing", false),
    )

    fun save(s: DetectorState) {
        prefs.edit()
            .putString("last", s.last.name)
            .putLong("started", s.callStartedAt ?: -1L)
            .putBoolean("offhook", s.wentOffhook)
            .putBoolean("ringing", s.startedRinging)
            .commit()
    }
}

internal fun CallDirection.persianLabel(): String = when (this) {
    CallDirection.INCOMING -> "ورودی"
    CallDirection.OUTGOING -> "خروجی"
    CallDirection.MISSED -> "بی‌پاسخ"
}
