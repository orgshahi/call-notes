package ir.shahi.callnotes.core

/** Persian text helpers for search. */
object SearchText {
    /**
     * Makes Arabic and Persian spellings match: ي→ی, ك→ک, ة→ه, removes kashida and diacritics,
     * turns the zero-width non-joiner into a space and lower-cases Latin letters.
     */
    fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                'ي', 'ى' -> sb.append('ی')
                'ك' -> sb.append('ک')
                'ة' -> sb.append('ه')
                'ؤ' -> sb.append('و')
                'إ', 'أ', 'ٱ' -> sb.append('ا')
                'ـ' -> Unit // kashida
                in 'ً'..'ٟ', 'ٰ' -> Unit // diacritics
                '‌', '‏', '‎' -> sb.append(' ')
                else -> sb.append(c.lowercaseChar())
            }
        }
        return PersianDigits.toLatin(sb.toString()).replace(Regex("\\s+"), " ").trim()
    }

    /** True when [haystack] contains [query] after normalizing both. */
    fun matches(haystack: String?, query: String): Boolean {
        if (haystack.isNullOrBlank()) return false
        val q = normalize(query)
        return q.isNotEmpty() && normalize(haystack).contains(q)
    }
}

enum class FollowUpStatus { OVERDUE, TODAY, UPCOMING, DONE }

object FollowUps {
    fun status(followUpDay: Long, done: Boolean, today: Long): FollowUpStatus = when {
        done -> FollowUpStatus.DONE
        followUpDay < today -> FollowUpStatus.OVERDUE
        followUpDay == today -> FollowUpStatus.TODAY
        else -> FollowUpStatus.UPCOMING
    }

    fun label(s: FollowUpStatus) = when (s) {
        FollowUpStatus.OVERDUE -> "عقب‌افتاده"
        FollowUpStatus.TODAY -> "امروز"
        FollowUpStatus.UPCOMING -> "آینده"
        FollowUpStatus.DONE -> "انجام‌شده"
    }
}
