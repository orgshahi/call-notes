package ir.shahi.callnotes.data

import androidx.room.withTransaction
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallLogMatching
import ir.shahi.callnotes.core.EndedCall
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.phone.CallLogSource
import ir.shahi.callnotes.phone.ContactsSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Everything the app stores, plus importing from the phone's call log and contacts. */
class CallRepository(
    private val db: AppDatabase,
    private val callLog: CallLogSource,
    private val contacts: ContactsSource,
) {
    private val syncLock = Mutex()

    val persons get() = db.persons()
    val calls get() = db.calls()
    val notes get() = db.notes()

    /**
     * Imports new call log rows (rows already imported are skipped by their call log id) and
     * refreshes contact names. Safe to call often: on app open and after each call.
     */
    suspend fun sync(): Int = withContext(Dispatchers.IO) {
        syncLock.withLock {
            val after = db.calls().maxCallLogId() ?: 0L
            val rows = callLog.rowsAfter(after)
            var added = 0
            val now = System.currentTimeMillis()
            db.withTransaction {
                for (row in rows) {
                    val direction = CallDirection.fromCallLogType(row.type) ?: continue
                    val phone = PhoneNumbers.normalize(row.rawNumber)
                    db.persons().insertIfMissing(PersonEntity(phone = phone, createdAt = now, updatedAt = now))
                    val id = db.calls().insertIgnore(
                        CallEntity(
                            phone = phone,
                            rawNumber = row.rawNumber,
                            direction = direction,
                            startTime = row.date,
                            durationSeconds = row.durationSeconds,
                            callLogId = row.id,
                        )
                    )
                    if (id != -1L) added++
                }
            }
            refreshContactNames()
            added
        }
    }

    /** Copies current contact names onto persons, so a contact added in Android replaces the app's own name. */
    suspend fun refreshContactNames() = withContext(Dispatchers.IO) {
        val names = contacts.allNames() ?: return@withContext
        db.withTransaction {
            for (p in db.persons().all()) {
                val name = names[p.phone]
                if (name != p.contactName) db.persons().setContactName(p.phone, name)
            }
        }
    }

    /**
     * After a call ends: imports the call log and returns the stored call that matches [ended],
     * or null if Android has not written the call log row yet.
     */
    suspend fun findEndedCall(ended: EndedCall): CallEntity? {
        sync()
        val rows = withContext(Dispatchers.IO) {
            callLog.rowsSince(ended.startedAt - CallLogMatching.TOLERANCE_MILLIS)
        }
        val row = CallLogMatching.pick(rows, ended) ?: return null
        return db.calls().byCallLogId(row.id)
    }

    /** Saves a new note or updates note [noteId]. Returns the note id. */
    suspend fun saveNote(
        noteId: Long?,
        callId: Long?,
        phone: String,
        text: String,
        tags: List<String>,
        followUpDate: Long?,
    ): Long {
        val now = System.currentTimeMillis()
        val existing = noteId?.let { db.notes().get(it) }
        return if (existing != null) {
            db.notes().update(
                existing.copy(
                    phone = phone,
                    text = text.trim(),
                    tags = Tags.encode(tags),
                    followUpDate = followUpDate,
                    followUpDone = existing.followUpDone && existing.followUpDate == followUpDate,
                    updatedAt = now,
                )
            )
            existing.id
        } else {
            db.notes().insert(
                NoteEntity(
                    callId = callId,
                    phone = phone,
                    text = text.trim(),
                    tags = Tags.encode(tags),
                    followUpDate = followUpDate,
                    createdAt = now,
                    updatedAt = now,
                )
            )
        }
    }

    /** Saves the "who was it" fields for [phone], creating the person if needed. */
    suspend fun savePerson(phone: String, customName: String?, jobTitle: String?, company: String?) {
        val now = System.currentTimeMillis()
        val existing = db.persons().get(phone)
        db.persons().upsert(
            (existing ?: PersonEntity(phone = phone, createdAt = now, updatedAt = now)).copy(
                customName = customName?.trim()?.ifEmpty { null },
                jobTitle = jobTitle?.trim()?.ifEmpty { null },
                company = company?.trim()?.ifEmpty { null },
                updatedAt = now,
            )
        )
    }
}
