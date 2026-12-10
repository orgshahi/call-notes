package ir.shahi.callnotes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import ir.shahi.callnotes.core.CallDirection
import kotlinx.coroutines.flow.Flow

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

@Dao
interface PersonDao {
    @Query("SELECT * FROM persons WHERE phone = :phone")
    suspend fun get(phone: String): PersonEntity?

    @Query("SELECT * FROM persons WHERE phone = :phone")
    fun observe(phone: String): Flow<PersonEntity?>

    @Query("SELECT * FROM persons")
    suspend fun all(): List<PersonEntity>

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

    @Query("SELECT * FROM calls WHERE callLogId = :callLogId")
    suspend fun byCallLogId(callLogId: Long): CallEntity?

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
}
