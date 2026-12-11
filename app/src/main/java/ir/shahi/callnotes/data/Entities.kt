package ir.shahi.callnotes.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallbackKind
import ir.shahi.callnotes.core.CloseReason
import ir.shahi.callnotes.core.PhoneNumbers

/** One phone number and what the user knows about it. */
@Entity(tableName = "persons")
data class PersonEntity(
    /** Normalized number (see [PhoneNumbers.normalize]); "" for hidden numbers. */
    @PrimaryKey val phone: String,
    /** Name given inside the app, for numbers not in the phone's contacts. */
    val customName: String? = null,
    val jobTitle: String? = null,
    val company: String? = null,
    /** Cached name from the phone's contacts; refreshed on every sync. Wins over [customName]. */
    val contactName: String? = null,
    /** Tags encoded with [Tags.encode]. */
    val tags: String = "",
    val createdAt: Long,
    val updatedAt: Long,
) {
    val displayName: String?
        get() = contactName?.takeIf { it.isNotBlank() } ?: customName?.takeIf { it.isNotBlank() }

    val isInContacts: Boolean get() = !contactName.isNullOrBlank()
}

@Entity(
    tableName = "calls",
    indices = [
        Index("phone"),
        Index("startTime"),
        Index(value = ["callLogId"], unique = true),
    ],
)
data class CallEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String,
    /** Number exactly as the call log wrote it (for dialing and adding to contacts). */
    val rawNumber: String?,
    val direction: CallDirection,
    /** Epoch millis. */
    val startTime: Long,
    val durationSeconds: Long,
    /** `CallLog.Calls._ID` of the row this call came from, so it is never imported twice. */
    val callLogId: Long?,
    /**
     * False until one path (end of call, periodic check, app open, boot) has claimed the call
     * and shown its notification, so it is notified exactly once. Calls stored before this
     * column existed count as done (SQL default 1).
     */
    @ColumnInfo(defaultValue = "1")
    val notified: Boolean = false,
)

@Entity(
    tableName = "notes",
    indices = [Index("phone"), Index("callId"), Index("followUpDate")],
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Null for a manual note that is not tied to a call. */
    val callId: Long?,
    val phone: String,
    val text: String,
    /** Tags encoded with [Tags.encode]. */
    val tags: String = "",
    /** Follow-up date as epoch day (`LocalDate.toEpochDay`), or null. */
    val followUpDate: Long? = null,
    val followUpDone: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * SHA-256 of the Task Manager line the user last confirmed as pasted, or null if never sent.
     * Compared with the hash of the current line to find «نفرستاده و تغییرکرده».
     */
    val tmSentHash: String? = null,
    /** When that line was confirmed (epoch millis). */
    val tmSentAt: Long? = null,
)

/** Tags are stored as `|tag1|tag2|` so a single LIKE '%|tag|%' finds them. */
object Tags {
    fun encode(tags: Collection<String>): String {
        val clean = tags.map { clean(it) }.filter { it.isNotEmpty() }.distinct()
        return if (clean.isEmpty()) "" else clean.joinToString("|", prefix = "|", postfix = "|")
    }

    fun decode(encoded: String): List<String> = encoded.split('|').filter { it.isNotBlank() }

    fun clean(tag: String): String = tag.replace("|", " ").trim()
}

/**
 * One number on the «باید زنگ بزنم» list. A number has at most one OPEN item; repeated
 * unanswered calls increase [missedCount] instead of adding rows.
 */
@Entity(
    tableName = "callbacks",
    indices = [Index("phone"), Index("status")],
)
data class CallbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String,
    val missedCount: Int,
    val firstMissedAt: Long,
    val lastMissedAt: Long,
    /** Kind of the latest unanswered call. */
    val kind: CallbackKind,
    /** The latest unanswered call, in the calls table. */
    val lastCallId: Long?,
    val status: CallbackStatus = CallbackStatus.OPEN,
    val closedAt: Long? = null,
    val closeReason: CloseReason? = null,
    /** «یک ساعت دیگر»: the notification comes back at this time. */
    val snoozedUntil: Long? = null,
)

enum class CallbackStatus { OPEN, DONE }

/** One line of the troubleshooting log («عیب‌یابی»). Only the newest few hundred are kept. */
@Entity(tableName = "diagnostics", indices = [Index("time")])
data class DiagnosticEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val kind: String,
    val message: String,
)
