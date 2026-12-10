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
    /** True while a second call is ringing during an active call (call waiting). */
    val waitingRinging: Boolean = false,
    /** When each waiting call of this session started ringing. */
    val waitingRingTimes: List<Long> = emptyList(),
)

/** A finished call session, as far as the line states can tell. The call log has the details. */
data class EndedCall(
    val startedAt: Long,
    val endedAt: Long,
    /** Best guess from line states, used only if the call log row cannot be read. */
    val guess: CallDirection,
    /** When waiting calls rang during this session (empty when there were none). */
    val waitingRingTimes: List<Long> = emptyList(),
)

/** Something worth recording that happened on the line. */
sealed interface LineEvent {
    /** A second call started ringing while a call was active. */
    data class WaitingStarted(val at: Long) : LineEvent

    /** The waiting call stopped ringing (answered, rejected or gave up; the call log tells which). */
    data class WaitingStopped(val at: Long) : LineEvent
}

/** Result of one line state. Destructures as `(state, ended, events)`. */
data class DetectorResult(
    val state: DetectorState,
    val ended: EndedCall? = null,
    val events: List<LineEvent> = emptyList(),
)

/**
 * Turns the stream of line states into "a call just ended" and "call waiting" events.
 *
 * - A call session ends when the line returns to IDLE after RINGING or OFFHOOK.
 * - RINGING while OFFHOOK is a waiting call; returning to OFFHOOK means it stopped ringing.
 * - Repeated broadcasts of the same state (Android sends PHONE_STATE twice when the app also
 *   holds READ_CALL_LOG) are ignored, so each event happens exactly once.
 */
object CallEndDetector {

    /** A non-idle state older than this is treated as stale (a lost IDLE broadcast, a reboot). */
    const val STALE_AFTER_MILLIS = 6L * 60 * 60 * 1000

    fun onState(previous: DetectorState, state: LineState, now: Long): DetectorResult {
        val prev = if (previous.last != LineState.IDLE &&
            previous.callStartedAt != null &&
            now - previous.callStartedAt > STALE_AFTER_MILLIS
        ) DetectorState() else previous

        if (state == prev.last && (state != LineState.IDLE || prev.callStartedAt == null)) {
            return DetectorResult(prev) // duplicate broadcast
        }

        return when (state) {
            LineState.IDLE -> {
                if (prev.callStartedAt == null) {
                    DetectorResult(DetectorState())
                } else {
                    val guess = when {
                        prev.startedRinging && !prev.wentOffhook -> CallDirection.MISSED
                        prev.startedRinging -> CallDirection.INCOMING
                        else -> CallDirection.OUTGOING
                    }
                    val events = if (prev.waitingRinging) listOf(LineEvent.WaitingStopped(now)) else emptyList()
                    DetectorResult(
                        DetectorState(),
                        EndedCall(prev.callStartedAt, now, guess, prev.waitingRingTimes),
                        events,
                    )
                }
            }

            LineState.RINGING -> when (prev.last) {
                LineState.IDLE -> DetectorResult(
                    DetectorState(LineState.RINGING, now, wentOffhook = false, startedRinging = true)
                )
                // A second call rings during an active call.
                else -> DetectorResult(
                    prev.copy(
                        last = LineState.RINGING,
                        waitingRinging = true,
                        waitingRingTimes = prev.waitingRingTimes + now,
                    ),
                    events = listOf(LineEvent.WaitingStarted(now)),
                )
            }

            LineState.OFFHOOK -> when {
                prev.last == LineState.IDLE -> DetectorResult(
                    DetectorState(LineState.OFFHOOK, now, wentOffhook = true, startedRinging = false)
                )
                prev.waitingRinging -> DetectorResult(
                    prev.copy(last = LineState.OFFHOOK, wentOffhook = true, waitingRinging = false),
                    events = listOf(LineEvent.WaitingStopped(now)),
                )
                // Incoming call answered.
                else -> DetectorResult(prev.copy(last = LineState.OFFHOOK, wentOffhook = true))
            }
        }
    }
}
