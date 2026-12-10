package ir.shahi.callnotes.core

/** Direction of a call, as stored by the app. */
enum class CallDirection {
    INCOMING, OUTGOING, MISSED;

    companion object {
        /**
         * Maps `android.provider.CallLog.Calls.TYPE`. Returns null for rows the app does not
         * import (voicemail, blocked).
         *
         * 1 incoming, 2 outgoing, 3 missed, 4 voicemail, 5 rejected, 6 blocked, 7 answered externally.
         */
        fun fromCallLogType(type: Int): CallDirection? = when (type) {
            1, 7 -> INCOMING
            2 -> OUTGOING
            3, 5 -> MISSED
            else -> null
        }
    }
}

/** The fields of a call log row that matter for matching and notifying. */
data class CallLogRow(
    val id: Long,
    val rawNumber: String?,
    val type: Int,
    /** Call start, epoch millis (`CallLog.Calls.DATE`). */
    val date: Long,
    val durationSeconds: Long,
)

object CallLogMatching {

    /** Allowed clock difference between our line-state timestamps and the call log's DATE. */
    const val TOLERANCE_MILLIS = 15_000L

    /**
     * Picks the call log row that belongs to [ended]: the newest row whose start falls inside the
     * call's window. Returns null if the row has not been written yet.
     */
    fun pick(rows: List<CallLogRow>, ended: EndedCall): CallLogRow? = sessionRows(rows, ended).lastOrNull()

    /**
     * Every importable row that belongs to the session [ended] (the main call plus any waiting
     * calls that rang during it), oldest first.
     */
    fun sessionRows(rows: List<CallLogRow>, ended: EndedCall): List<CallLogRow> = rows
        .filter { it.date >= ended.startedAt - TOLERANCE_MILLIS && it.date <= ended.endedAt + TOLERANCE_MILLIS }
        .filter { CallDirection.fromCallLogType(it.type) != null }
        .sortedBy { it.date }

    /**
     * True once Android has written the session's main call: a row that started when the
     * session started. Rows of waiting calls are written earlier, so they alone are not enough.
     */
    fun hasMainRow(rows: List<CallLogRow>, ended: EndedCall): Boolean =
        sessionRows(rows, ended).any { kotlin.math.abs(it.date - ended.startedAt) <= TOLERANCE_MILLIS }
}
