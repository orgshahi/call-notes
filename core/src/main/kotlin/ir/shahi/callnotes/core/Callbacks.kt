package ir.shahi.callnotes.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** Why a number is on the "باید زنگ بزنم" (call back) list. */
enum class CallbackKind {
    /** An ordinary unanswered or rejected call. */
    MISSED,

    /** A call that rang during another call (call waiting) and was not answered. */
    WAITING,
}

enum class CloseReason {
    /** The user called the number and the call connected. */
    CALLED_BACK,

    /** The number called again and the user answered. */
    ANSWERED,

    /** The user pressed «انجام شد». */
    MANUAL,
}

/** Settings that decide which unanswered calls go on the call-back list. */
data class CallbackRules(
    val missedEnabled: Boolean = true,
    val waitingEnabled: Boolean = true,
    /** Normalized numbers that never go on the list (same list as for notifications). */
    val ignoredNumbers: Set<String> = emptySet(),
    /** Calls older than this (epoch millis) are history, not new work: they are skipped. */
    val sinceMillis: Long = 0,
)

/** The open list item of a number, if it has one. */
data class OpenCallback(val missedCount: Int, val lastMissedAt: Long)

/** One call, as imported from the call log. */
data class CallFact(
    val phone: String,
    val direction: CallDirection,
    val startTime: Long,
    val durationSeconds: Long,
    /** Only meaningful for missed calls: it rang during another call. */
    val isWaiting: Boolean = false,
)

sealed interface CallbackDecision {
    data object None : CallbackDecision

    /** Create a new open item for the number. */
    data class Open(val kind: CallbackKind) : CallbackDecision

    /** Count one more unanswered call on the number's open item. */
    data class Increment(val kind: CallbackKind) : CallbackDecision

    /** Close the number's open item. */
    data class Close(val reason: CloseReason) : CallbackDecision
}

object CallbackLogic {

    /**
     * A missed call that started up to this long after another call's talk time ended still
     * counts as waiting: the call log's duration excludes the time the first call rang.
     */
    const val OVERLAP_TOLERANCE_MILLIS = 20_000L

    /** Allowed difference between a recorded waiting ring and the missed call's start time. */
    const val RING_MATCH_MILLIS = 10_000L

    /**
     * Applies one imported call to the number's list item. Calls must be applied oldest first.
     *
     * - Unanswered call (missed / rejected): opens an item, or counts one more on the open item.
     * - Outgoing call that connected (duration > 0) after the last unanswered call: closes it.
     * - Incoming call that was answered after the last unanswered call: closes it.
     */
    fun decide(open: OpenCallback?, call: CallFact, rules: CallbackRules): CallbackDecision {
        if (call.phone.isEmpty()) return CallbackDecision.None // hidden number: cannot call back

        return when (call.direction) {
            CallDirection.MISSED -> {
                if (call.startTime < rules.sinceMillis) return CallbackDecision.None
                if (call.phone in rules.ignoredNumbers) return CallbackDecision.None
                val kind = if (call.isWaiting) CallbackKind.WAITING else CallbackKind.MISSED
                val enabled = if (kind == CallbackKind.WAITING) rules.waitingEnabled else rules.missedEnabled
                when {
                    !enabled -> CallbackDecision.None
                    open == null -> CallbackDecision.Open(kind)
                    call.startTime <= open.lastMissedAt -> CallbackDecision.None // already counted
                    else -> CallbackDecision.Increment(kind)
                }
            }

            CallDirection.OUTGOING ->
                if (open != null && call.durationSeconds > 0 && call.startTime > open.lastMissedAt) {
                    CallbackDecision.Close(CloseReason.CALLED_BACK)
                } else CallbackDecision.None

            CallDirection.INCOMING ->
                if (open != null && call.startTime > open.lastMissedAt) {
                    CallbackDecision.Close(CloseReason.ANSWERED)
                } else CallbackDecision.None
        }
    }

    /**
     * True when the unanswered call that started at [missedStart] was a waiting call: it rang
     * while another call was in progress ([activeCalls] as start millis and talk seconds), or the
     * line state detector recorded a waiting ring at about that time ([waitingRingTimes]).
     */
    fun isWaiting(
        missedStart: Long,
        activeCalls: List<Pair<Long, Long>>,
        waitingRingTimes: List<Long>,
    ): Boolean {
        val overlaps = activeCalls.any { (start, seconds) ->
            start < missedStart && missedStart <= start + seconds * 1000 + OVERLAP_TOLERANCE_MILLIS
        }
        return overlaps || waitingRingTimes.any { abs(it - missedStart) <= RING_MATCH_MILLIS }
    }
}

/** When a once-a-day reminder fires next. */
object DailyTime {
    /** Epoch millis of the next [hour]:[minute] strictly after [nowMillis] in [zone]. */
    fun nextRun(nowMillis: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        var next: ZonedDateTime = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return next.toInstant().toEpochMilli()
    }
}
