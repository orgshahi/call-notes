package ir.shahi.callnotes.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallEndDetector
import ir.shahi.callnotes.core.DetectorState
import ir.shahi.callnotes.core.LineEvent
import ir.shahi.callnotes.core.LineState
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.Diagnostics
import ir.shahi.callnotes.overlay.CallerCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives every phone line state change. Records call waiting, and when a call session ends
 * (IDLE after RINGING / OFFHOOK) reads the call log and shows the notifications.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = LineState.fromExtra(intent.getStringExtra(TelephonyManager.EXTRA_STATE)) ?: return
        val now = System.currentTimeMillis()
        @Suppress("DEPRECATION") // still delivered to apps holding READ_CALL_LOG
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)

        val (before, result) = synchronized(LOCK) {
            val store = DetectorStore(context)
            val before = store.load()
            val result = CallEndDetector.onState(before, state, now)
            store.save(result.state)
            before to result
        }
        val changed = before.last != state

        val pending = goAsync()
        scope.launch {
            try {
                val diag = context.appContainer.diagnostics
                val who = number?.let { " · " + PhoneNumbers.display(PhoneNumbers.normalize(it)) }.orEmpty()
                if (changed) {
                    diag.log(Diagnostics.LINE, "${before.last.name} ← ${state.name}$who", now)
                } else if (who.isNotEmpty() && state == LineState.RINGING) {
                    diag.log(Diagnostics.LINE, "شمارهٔ زنگ$who", now)
                }
                for (event in result.events) {
                    when (event) {
                        is LineEvent.WaitingStarted ->
                            diag.log(Diagnostics.WAITING_RING, "پشت‌خطی در حین مکالمه زنگ خورد$who", event.at)
                        is LineEvent.WaitingStopped ->
                            diag.log(Diagnostics.WAITING_STOP, "زنگ پشت‌خطی تمام شد (جواب، رد یا قطع)", event.at)
                    }
                }
                // «کارت تماس»: what the app knows about the number, while it rings or dials.
                when {
                    state == LineState.RINGING && number != null ->
                        CallerCard.show(context, number, incoming = true, source = if (before.last == LineState.OFFHOOK) "پشت‌خطی" else "زنگ")
                    // A session that never rang is an outgoing call (the number comes in a second broadcast).
                    state == LineState.OFFHOOK && !result.state.startedRinging && number != null ->
                        CallerCard.show(context, number, incoming = false, source = "شماره‌گیری")
                    state == LineState.IDLE -> CallerCard.dismiss(context)
                }
                result.ended?.let { ended ->
                    val waiting = if (ended.waitingRingTimes.isEmpty()) "" else
                        " · ${ended.waitingRingTimes.size} پشت‌خطی"
                    diag.log(
                        Diagnostics.CALL_END,
                        "پایان تماس (${ended.guess.persianLabel()}، ${(ended.endedAt - ended.startedAt) / 1000} ثانیه)$waiting",
                        now,
                    )
                    CallEndHandler(context.applicationContext).handle(ended)
                }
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
        waitingRinging = prefs.getBoolean("waiting", false),
        waitingRingTimes = prefs.getString("waiting_times", "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull() },
    )

    fun save(s: DetectorState) {
        prefs.edit()
            .putString("last", s.last.name)
            .putLong("started", s.callStartedAt ?: -1L)
            .putBoolean("offhook", s.wentOffhook)
            .putBoolean("ringing", s.startedRinging)
            .putBoolean("waiting", s.waitingRinging)
            .putString("waiting_times", s.waitingRingTimes.joinToString(","))
            .commit() // synchronous on purpose: the next broadcast must see this state
    }
}

internal fun CallDirection.persianLabel(): String = when (this) {
    CallDirection.INCOMING -> "ورودی"
    CallDirection.OUTGOING -> "خروجی"
    CallDirection.MISSED -> "بی‌پاسخ"
}
