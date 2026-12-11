package ir.shahi.callnotes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import ir.shahi.callnotes.core.CallDirection
import kotlinx.coroutines.flow.Flow

data class CallSpan(val startTime: Long, val durationSeconds: Long)

/** A call with its person and note summary, for the timeline. */
data class CallRow(
    val id: Long,
    val phone: String,
    val rawNumber: String?,
    val direction: CallDirection,
    val startTime: Long,
    val durationSeconds: Long,
    val contactName: String?,
    val customName: String?,
    val company: String?,
    val jobTitle: String?,
    val noteCount: Int,
    val lastNote: String?,
)

/** A note with the person's names, for the timeline and lists. */
data class NoteRow(
    val id: Long,
    val callId: Long?,
    val phone: String,
    val text: String,
    val tags: String,
    val followUpDate: Long?,
    val createdAt: Long,
    val contactName: String?,
    val customName: String?,
    val company: String?,
)

/** A note with a follow-up date and the person's names. */
data class FollowUpRow(
    val id: Long,
    val callId: Long?,
    val phone: String,
    val text: String,
    val tags: String,
    val followUpDate: Long,
    val followUpDone: Boolean,
    val createdAt: Long,
    val contactName: String?,
    val customName: String?,
    val company: String?,
) {
    val displayName: String?
        get() = contactName?.takeIf { it.isNotBlank() } ?: customName?.takeIf { it.isNotBlank() }
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM persons WHERE phone = :phone")
    suspend fun get(phone: String): PersonEntity?

    @Query("SELECT * FROM persons WHERE phone = :phone")
    fun observe(phone: String): Flow<PersonEntity?>

    @Query("SELECT * FROM persons")
    suspend fun all(): List<PersonEntity>

    @Query("SELECT * FROM persons")
    fun observeAll(): Flow<List<PersonEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(person: PersonEntity): Long

    @Upsert
    suspend fun upsert(person: PersonEntity)

    @Query("UPDATE persons SET contactName = :name WHERE phone = :phone")
    suspend fun setContactName(phone: String, name: String?)
}

@Dao
interface CallDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(call: CallEntity): Long

    @Query("SELECT MAX(callLogId) FROM calls")
    suspend fun maxCallLogId(): Long?

    @Query("SELECT * FROM calls WHERE id = :id")
    suspend fun get(id: Long): CallEntity?

    @Query("SELECT * FROM calls WHERE id = :id")
    fun observe(id: Long): Flow<CallEntity?>

    /** Answered or outgoing calls that started in [from, to]: (start, talk seconds) for call-waiting checks. */
    @Query("SELECT startTime, durationSeconds FROM calls WHERE direction != 'MISSED' AND startTime BETWEEN :from AND :to")
    suspend fun activeCallsBetween(from: Long, to: Long): List<CallSpan>

    @Query("SELECT * FROM calls WHERE callLogId = :callLogId")
    suspend fun byCallLogId(callLogId: Long): CallEntity?

    @Insert
    suspend fun insert(call: CallEntity): Long

    @Query("SELECT * FROM calls ORDER BY startTime")
    suspend fun all(): List<CallEntity>

    /** A restored call (from a backup) that is not linked to the phone's call log yet. */
    @Query("SELECT * FROM calls WHERE phone = :phone AND startTime = :startTime AND callLogId IS NULL LIMIT 1")
    suspend fun findUnlinked(phone: String, startTime: Long): CallEntity?

    @Query("UPDATE calls SET callLogId = :callLogId WHERE id = :id")
    suspend fun linkCallLog(id: Long, callLogId: Long)

    /** Calls whose notification has not been handled yet, oldest first. */
    @Query("SELECT * FROM calls WHERE notified = 0 ORDER BY startTime, id")
    suspend fun pendingNotify(): List<CallEntity>

    /** Marks a call as notified. Returns 1 only for the one caller that actually flipped it. */
    @Query("UPDATE calls SET notified = 1 WHERE id = :id AND notified = 0")
    suspend fun claimNotify(id: Long): Int

    @Query(
        """
        SELECT c.id, c.phone, c.rawNumber, c.direction, c.startTime, c.durationSeconds,
               p.contactName, p.customName, p.company, p.jobTitle,
               (SELECT COUNT(*) FROM notes n WHERE n.callId = c.id) AS noteCount,
               (SELECT n.text FROM notes n WHERE n.callId = c.id ORDER BY n.createdAt DESC LIMIT 1) AS lastNote
        FROM calls c LEFT JOIN persons p ON p.phone = c.phone
        ORDER BY c.startTime DESC
        LIMIT :limit
        """
    )
    fun timeline(limit: Int): Flow<List<CallRow>>

    @Query(
        """
        SELECT c.id, c.phone, c.rawNumber, c.direction, c.startTime, c.durationSeconds,
               p.contactName, p.customName, p.company, p.jobTitle,
               (SELECT COUNT(*) FROM notes n WHERE n.callId = c.id) AS noteCount,
               (SELECT n.text FROM notes n WHERE n.callId = c.id ORDER BY n.createdAt DESC LIMIT 1) AS lastNote
        FROM calls c LEFT JOIN persons p ON p.phone = c.phone
        WHERE c.phone = :phone
        ORDER BY c.startTime DESC
        """
    )
    fun forPhone(phone: String): Flow<List<CallRow>>

    /** Answered or outgoing calls since [since] that have no note (widget, reminders). */
    @Query(
        """
        SELECT COUNT(*) FROM calls c
        WHERE c.startTime >= :since AND c.direction != 'MISSED'
          AND NOT EXISTS (SELECT 1 FROM notes n WHERE n.callId = c.id)
        """
    )
    suspend fun countWithoutNotesSince(since: Long): Int

    @Query("SELECT * FROM calls WHERE phone = :phone ORDER BY startTime DESC LIMIT 1")
    suspend fun lastFor(phone: String): CallEntity?

    @Query("SELECT COUNT(*) FROM calls WHERE phone = :phone")
    suspend fun countFor(phone: String): Int
}

/** An open follow-up as the Task Manager link needs it. */
data class TmRow(
    val id: Long,
    val phone: String,
    val text: String,
    val followUpDate: Long?,
    val followUpDone: Boolean,
    val tmSentHash: String?,
    val contactName: String?,
    val customName: String?,
    val company: String?,
) {
    val displayName: String?
        get() = contactName?.takeIf { it.isNotBlank() } ?: customName?.takeIf { it.isNotBlank() }
}

@Dao
interface NoteDao {
    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE callId = :callId ORDER BY createdAt DESC")
    fun observeForCall(callId: Long): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY createdAt")
    suspend fun all(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE phone = :phone ORDER BY createdAt DESC")
    fun forPhone(phone: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE phone = :phone ORDER BY createdAt DESC LIMIT 1")
    suspend fun lastFor(phone: String): NoteEntity?

    /** The nearest open follow-up of a number. */
    @Query("SELECT * FROM notes WHERE phone = :phone AND followUpDate IS NOT NULL AND followUpDone = 0 ORDER BY followUpDate LIMIT 1")
    suspend fun openFollowUpFor(phone: String): NoteEntity?

    @Query(
        """
        SELECT n.id, n.callId, n.phone, n.text, n.tags, n.followUpDate, n.followUpDone, n.createdAt,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.followUpDate IS NOT NULL
        ORDER BY n.followUpDate, n.createdAt
        """
    )
    fun observeFollowUps(): Flow<List<FollowUpRow>>

    /** Open follow-ups due on or before [day] (today's and overdue ones). */
    @Query(
        """
        SELECT n.id, n.callId, n.phone, n.text, n.tags, n.followUpDate, n.followUpDone, n.createdAt,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.followUpDate IS NOT NULL AND n.followUpDone = 0 AND n.followUpDate <= :day
        ORDER BY n.followUpDate, n.createdAt
        """
    )
    suspend fun openFollowUpsUntil(day: Long): List<FollowUpRow>

    @Query(
        """
        SELECT n.id, n.callId, n.phone, n.text, n.tags, n.followUpDate, n.followUpDone, n.createdAt,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.id = :id AND n.followUpDate IS NOT NULL
        """
    )
    suspend fun followUp(id: Long): FollowUpRow?

    /** Open follow-ups (candidates for Task Manager), oldest due first. */
    @Query(
        """
        SELECT n.id, n.phone, n.text, n.followUpDate, n.followUpDone, n.tmSentHash,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.followUpDate IS NOT NULL AND n.followUpDone = 0
        ORDER BY n.followUpDate, n.createdAt
        """
    )
    fun observeTmRows(): Flow<List<TmRow>>

    @Query(
        """
        SELECT n.id, n.phone, n.text, n.followUpDate, n.followUpDone, n.tmSentHash,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.id = :id
        """
    )
    suspend fun tmRow(id: Long): TmRow?

    /** «بله»: does not touch updatedAt, since the note itself did not change. */
    @Query("UPDATE notes SET tmSentHash = :hash, tmSentAt = :at WHERE id = :id")
    suspend fun setTmSent(id: Long, hash: String, at: Long)

    @Query("UPDATE notes SET followUpDone = :done, updatedAt = :now WHERE id = :id")
    suspend fun setFollowUpDone(id: Long, done: Boolean, now: Long)

    @Query("SELECT COUNT(*) FROM notes WHERE followUpDate IS NOT NULL AND followUpDone = 0 AND followUpDate <= :day")
    fun observeDueCount(day: Long): Flow<Int>

    @Query(
        """
        SELECT n.id, n.callId, n.phone, n.text, n.tags, n.followUpDate, n.createdAt,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        WHERE n.callId IS NULL
        ORDER BY n.createdAt DESC
        LIMIT :limit
        """
    )
    fun manualNotes(limit: Int): Flow<List<NoteRow>>

    /** Every note with the person's names, newest first (search). */
    @Query(
        """
        SELECT n.id, n.callId, n.phone, n.text, n.tags, n.followUpDate, n.createdAt,
               p.contactName, p.customName, p.company
        FROM notes n LEFT JOIN persons p ON p.phone = n.phone
        ORDER BY n.createdAt DESC
        """
    )
    fun observeAllRows(): Flow<List<NoteRow>>
}

/** An open call-back item with the person's names, for lists and notifications. */
data class CallbackRow(
    val id: Long,
    val phone: String,
    val missedCount: Int,
    val lastMissedAt: Long,
    val kind: ir.shahi.callnotes.core.CallbackKind,
    val snoozedUntil: Long?,
    val contactName: String?,
    val customName: String?,
    val company: String?,
) {
    val displayName: String?
        get() = contactName?.takeIf { it.isNotBlank() } ?: customName?.takeIf { it.isNotBlank() }
}

@Dao
interface CallbackDao {
    @Insert
    suspend fun insert(item: CallbackEntity): Long

    @Update
    suspend fun update(item: CallbackEntity)

    @Query("SELECT * FROM callbacks WHERE id = :id")
    suspend fun get(id: Long): CallbackEntity?

    @Query("SELECT * FROM callbacks ORDER BY firstMissedAt")
    suspend fun all(): List<CallbackEntity>

    @Query("SELECT * FROM callbacks WHERE phone = :phone AND status = 'OPEN' ORDER BY id DESC LIMIT 1")
    suspend fun openFor(phone: String): CallbackEntity?

    @Query("SELECT * FROM callbacks WHERE lastCallId = :callId AND status = 'OPEN' LIMIT 1")
    suspend fun openForCall(callId: Long): CallbackEntity?

    @Query("SELECT COUNT(*) FROM callbacks WHERE status = 'OPEN'")
    fun observeOpenCount(): Flow<Int>

    @Query(
        """
        SELECT b.id, b.phone, b.missedCount, b.lastMissedAt, b.kind, b.snoozedUntil,
               p.contactName, p.customName, p.company
        FROM callbacks b LEFT JOIN persons p ON p.phone = b.phone
        WHERE b.status = 'OPEN'
        ORDER BY b.lastMissedAt DESC
        """
    )
    fun observeOpen(): Flow<List<CallbackRow>>

    @Query(
        """
        SELECT b.id, b.phone, b.missedCount, b.lastMissedAt, b.kind, b.snoozedUntil,
               p.contactName, p.customName, p.company
        FROM callbacks b LEFT JOIN persons p ON p.phone = b.phone
        WHERE b.status = 'OPEN'
        ORDER BY b.lastMissedAt DESC
        """
    )
    suspend fun open(): List<CallbackRow>

    @Query(
        """
        SELECT b.id, b.phone, b.missedCount, b.lastMissedAt, b.kind, b.snoozedUntil,
               p.contactName, p.customName, p.company
        FROM callbacks b LEFT JOIN persons p ON p.phone = b.phone
        WHERE b.id = :id
        """
    )
    suspend fun row(id: Long): CallbackRow?
}

@Dao
interface DiagnosticDao {
    @Insert
    suspend fun insert(entry: DiagnosticEntity)

    @Query("DELETE FROM diagnostics WHERE id <= (SELECT MAX(id) FROM diagnostics) - :keep")
    suspend fun trim(keep: Int)

    @Query("SELECT * FROM diagnostics ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DiagnosticEntity>>

    @Query("SELECT time FROM diagnostics WHERE kind = :kind AND time BETWEEN :from AND :to")
    suspend fun timesOf(kind: String, from: Long, to: Long): List<Long>

    @Query("DELETE FROM diagnostics")
    suspend fun clear()
}
