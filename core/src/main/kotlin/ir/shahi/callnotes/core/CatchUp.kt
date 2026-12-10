package ir.shahi.callnotes.core

/**
 * The safety net: every imported call is stored with "notification pending". Whichever path gets
 * to it first (the end-of-call receiver, the 15-minute worker, app open, boot) claims it once in
 * the database and shows what it deserves, so no call is skipped and none is notified twice.
 * This file holds the pure decisions; claiming is done by the app.
 */
enum class CatchUpSource { AFTER_CALL, PERIODIC, APP_OPEN, BOOT, UPDATE, SUMMARY }

enum class NotifyAction {
    /** Nothing to show (e.g. a missed call that is not on the «باید زنگ بزنم» list). */
    NONE,

    /** «یادداشت بگذارید» after an answered or outgoing call. */
    AFTER_CALL,

    /** «باید زنگ بزنم» for the call-back item this call opened or counted. */
    CALLBACK,

    /** Found too late for a notification: recorded only (it shows in the list and the summary). */
    TOO_OLD,
}

/** One call still marked "notification pending". */
data class PendingCall(
    val callId: Long,
    val direction: CallDirection,
    val startTime: Long,
    val durationSeconds: Long,
    /** Open call-back item whose latest call is this one, if any. */
    val callbackItemId: Long?,
    /** Whether the after-call notification settings want a note notification for it. */
    val afterCallWanted: Boolean,
) {
    val endTime: Long get() = startTime + durationSeconds * 1000
}

data class PlannedNotification(val callId: Long, val action: NotifyAction)

object CatchUpPlanner {
    /** A call found later than this after it ended is recorded without a notification. */
    const val LATE_WINDOW_MILLIS = 3L * 60 * 60 * 1000

    /**
     * Decides what each pending call shows. Every pending call gets exactly one entry (so all of
     * them are marked done), oldest first. A call-back item is announced at most once per run,
     * on its latest call, even when several of its missed calls are found together.
     */
    fun plan(pending: List<PendingCall>, now: Long): List<PlannedNotification> {
        val sorted = pending.sortedWith(compareBy({ it.startTime }, { it.callId }))
        val lastForItem = sorted.filter { it.callbackItemId != null }
            .associate { it.callbackItemId to it.callId }
        return sorted.map { call ->
            val action = when {
                now - call.endTime > LATE_WINDOW_MILLIS -> NotifyAction.TOO_OLD
                call.direction == CallDirection.MISSED ->
                    if (call.callbackItemId != null && lastForItem[call.callbackItemId] == call.callId) {
                        NotifyAction.CALLBACK
                    } else {
                        NotifyAction.NONE
                    }
                call.afterCallWanted -> NotifyAction.AFTER_CALL
                else -> NotifyAction.NONE
            }
            PlannedNotification(call.callId, action)
        }
    }

    /**
     * Runs a plan: each call is first claimed (true only for the one caller that flips it from
     * pending to done), and only a successful claim may show its notification. Returns the
     * actions that were shown.
     */
    inline fun execute(
        plan: List<PlannedNotification>,
        claim: (callId: Long) -> Boolean,
        show: (PlannedNotification) -> Unit,
    ): List<PlannedNotification> {
        val shown = mutableListOf<PlannedNotification>()
        for (item in plan) {
            if (!claim(item.callId)) continue
            if (item.action == NotifyAction.AFTER_CALL || item.action == NotifyAction.CALLBACK) {
                show(item)
                shown += item
            }
        }
        return shown
    }

    /**
     * Whether a catch-up should wait: while a call is in progress the call log is incomplete
     * (a waiting call's row can exist before the main call's), so only the end-of-call path runs.
     */
    fun shouldDefer(source: CatchUpSource, lineState: LineState): Boolean =
        source != CatchUpSource.AFTER_CALL && lineState != LineState.IDLE
}
