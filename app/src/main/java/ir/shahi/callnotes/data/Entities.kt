package ir.shahi.callnotes.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ir.shahi.callnotes.core.CallDirection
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
