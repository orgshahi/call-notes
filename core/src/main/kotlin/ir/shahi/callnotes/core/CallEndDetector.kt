package ir.shahi.callnotes.core

/** Phone line state as reported by `TelephonyManager.EXTRA_STATE`. */
enum class LineState {
    IDLE, RINGING, OFFHOOK;

    companion object {
        /** Maps `TelephonyManager.EXTRA_STATE_*` strings ("IDLE", "RINGING", "OFFHOOK"). */
        fun fromExtra(value: String?): LineState? = when (value) {
            "IDLE" -> IDLE
            "RINGING" -> RINGING
            "OFFHOOK" -> OFFHOOK
            else -> null
        }
    }
}

/**
 * What the detector remembers between broadcasts. Each `PHONE_STATE` broadcast reaches a new
 * receiver instance, so the app persists this between calls to [CallEndDetector.onState].
 */
data class DetectorState(
    val last: LineState = LineState.IDLE,
    /** When the line first left IDLE for the current call (epoch millis), null when idle. */
    val callStartedAt: Long? = null,
    /** True once the line went OFFHOOK during the current call (answered or dialed). */
    val wentOffhook: Boolean = false,
    /** True when the current call started by ringing (incoming). */
    val startedRinging: Boolean = false,
)

/** A finished call, as far as the line states can tell. The call log has the authoritative details. */
data class EndedCall(
    val startedAt: Long,
    val endedAt: Long,
    /** Best guess from line states, used only if the call log row cannot be read. */
    val guess: CallDirection,
)

/**
 * Turns the stream of line states into "a call just ended" events.
 *
 * A call ends when the line returns to IDLE after RINGING or OFFHOOK. Repeated broadcasts of the
 * same state (Android sends PHONE_STATE twice when the app also holds READ_CALL_LOG) are ignored,
 * so each call produces exactly one event.
 */
object CallEndDetector {

    /** A non-idle state older than this is treated as stale (a lost IDLE broadcast, a reboot). */
    const val STALE_AFTER_MILLIS = 6L * 60 * 60 * 1000

    fun onState(previous: DetectorState, state: LineState, now: Long): Pair<DetectorState, EndedCall?> {
        val prev = if (previous.last != LineState.IDLE &&
            previous.callStartedAt != null &&
            now - previous.callStartedAt > STALE_AFTER_MILLIS
        ) DetectorState() else previous

        return when (state) {
            LineState.IDLE -> {
                if (prev.last == LineState.IDLE || prev.callStartedAt == null) {
                    DetectorState() to null
                } else {
                    val guess = when {
                        prev.startedRinging && !prev.wentOffhook -> CallDirection.MISSED
                        prev.startedRinging -> CallDirection.INCOMING
                        else -> CallDirection.OUTGOING
                    }
                    DetectorState() to EndedCall(prev.callStartedAt, now, guess)
                }
            }

            LineState.RINGING -> {
                if (prev.last == LineState.IDLE) {
                    DetectorState(LineState.RINGING, now, wentOffhook = false, startedRinging = true) to null
                } else {
                    // Same call ringing again, or a second call waiting during an active call.
                    prev.copy(last = if (prev.last == LineState.OFFHOOK) LineState.OFFHOOK else LineState.RINGING) to null
                }
            }

            LineState.OFFHOOK -> {
                if (prev.last == LineState.IDLE) {
                    DetectorState(LineState.OFFHOOK, now, wentOffhook = true, startedRinging = false) to null
                } else {
                    prev.copy(last = LineState.OFFHOOK, wentOffhook = true) to null
                }
            }
        }
    }
}
