package ir.shahi.callnotes.core

/** The settings that decide whether a finished call gets a "write a note" notification. */
data class NotifyRules(
    val incoming: Boolean = true,
    val outgoing: Boolean = true,
    val missed: Boolean = false,
    /** Answered calls shorter than this are skipped. Not applied to missed calls (always 0 s). */
    val minDurationSeconds: Int = 10,
    /** Normalized numbers that never get a notification. */
    val ignoredNumbers: Set<String> = emptySet(),
    /** Notify only for numbers that are not in the phone's contacts. */
    val unknownOnly: Boolean = false,
)

object NotificationPolicy {

    fun shouldNotify(
        direction: CallDirection,
        durationSeconds: Long,
        normalizedNumber: String,
        isInContacts: Boolean,
        rules: NotifyRules,
    ): Boolean {
        val directionOn = when (direction) {
            CallDirection.INCOMING -> rules.incoming
            CallDirection.OUTGOING -> rules.outgoing
            CallDirection.MISSED -> rules.missed
        }
        if (!directionOn) return false
        if (direction != CallDirection.MISSED && durationSeconds < rules.minDurationSeconds) return false
        if (normalizedNumber.isNotEmpty() && normalizedNumber in rules.ignoredNumbers) return false
        if (rules.unknownOnly && isInContacts) return false
        return true
    }
}
