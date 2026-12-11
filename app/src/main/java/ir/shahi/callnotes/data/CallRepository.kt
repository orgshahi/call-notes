package ir.shahi.callnotes.data

import androidx.room.withTransaction
import ir.shahi.callnotes.core.CallDirection
import ir.shahi.callnotes.core.CallFact
import ir.shahi.callnotes.core.CallLogMatching
import ir.shahi.callnotes.core.CallbackDecision
import ir.shahi.callnotes.core.CallbackLogic
import ir.shahi.callnotes.core.CallbackRules
import ir.shahi.callnotes.core.CloseReason
import ir.shahi.callnotes.core.EndedCall
import ir.shahi.callnotes.core.OpenCallback
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.phone.CallLogSource
import ir.shahi.callnotes.phone.ContactsSource
import ir.shahi.callnotes.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one sync changed on the «باید زنگ بزنم» list. */
data class SyncResult(
    val addedCalls: Int = 0,
    /** Items that were closed automatically (their notifications should go away). */
    val closedCallbacks: List<Long> = emptyList(),
)

/** Everything the app stores, plus importing from the phone's call log and contacts. */
class CallRepository(
    private val db: AppDatabase,
    private val callLog: CallLogSource,
    private val contacts: ContactsSource,
    private val settings: SettingsRepository,
    private val diagnostics: Diagnostics,
) {
    private val syncLock = Mutex()

    val persons get() = db.persons()
    val calls get() = db.calls()
    val notes get() = db.notes()
    val callbacks get() = db.callbacks()

    /** Called with the ids of call-back items that a sync closed automatically. */
    var onCallbacksClosed: (List<Long>) -> Unit = {}

    /**
     * Imports new call log rows (rows already imported are skipped by their call log id),
     * updates the call-back list from them, and refreshes contact names. Safe to call often:
     * on app open and after each call.
     */
    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val result = syncLock.withLock {
            val newest = db.calls().maxCallLogId()
            val after = newest ?: 0L
            // The very first import brings in the whole call history: none of it is notified.
            val firstImport = newest == null
            val rows = callLog.rowsAfter(after)
            val now = System.currentTimeMillis()
            val current = settings.current()
            val rules = current.callbackRules(settings.callbackSince(now))
            val closed = mutableListOf<Long>()
            var added = 0
            db.withTransaction {
                val inserted = mutableListOf<CallEntity>()
                for (row in rows) {
                    val direction = CallDirection.fromCallLogType(row.type) ?: continue
                    val phone = PhoneNumbers.normalize(row.rawNumber)
                    db.persons().insertIfMissing(PersonEntity(phone = phone, createdAt = now, updatedAt = now))
                    val call = CallEntity(
                        phone = phone,
                        rawNumber = row.rawNumber,
                        direction = direction,
                        startTime = row.date,
                        durationSeconds = row.durationSeconds,
                        callLogId = row.id,
                        notified = firstImport,
                    )
                    // A call restored from a backup is linked to its call log row, not imported twice.
                    val restored = db.calls().findUnlinked(phone, row.date)
                    if (restored != null) {
                        db.calls().linkCallLog(restored.id, row.id)
                        continue
                    }
                    val id = db.calls().insertIgnore(call)
                    if (id != -1L) {
                        added++
                        inserted += call.copy(id = id)
                    }
                }
                // Oldest first, so a call back after a missed call closes it, not the reverse.
                for (call in inserted.sortedBy { it.startTime }) {
                    applyToCallbacks(call, rules, now)?.let { closed += it }
                }
            }
            SyncResult(added, closed)
        }
        refreshContactNames()
        if (result.closedCallbacks.isNotEmpty()) onCallbacksClosed(result.closedCallbacks)
        result
    }

    /** Applies one imported call to its number's call-back item. Returns the id of an item it closed. */
    private suspend fun applyToCallbacks(call: CallEntity, rules: CallbackRules, now: Long): Long? {
        val open = db.callbacks().openFor(call.phone)
        val waiting = call.direction == CallDirection.MISSED && isWaiting(call)
        val fact = CallFact(call.phone, call.direction, call.startTime, call.durationSeconds, waiting)
        val decision = CallbackLogic.decide(open?.let { OpenCallback(it.missedCount, it.lastMissedAt) }, fact, rules)
        val who = PhoneNumbers.display(call.phone)
        when (decision) {
            CallbackDecision.None -> Unit
            is CallbackDecision.Open -> {
                db.callbacks().insert(
                    CallbackEntity(
                        phone = call.phone,
                        missedCount = 1,
                        firstMissedAt = call.startTime,
                        lastMissedAt = call.startTime,
                        kind = decision.kind,
                        lastCallId = call.id,
                    )
                )
                diagnostics.log(Diagnostics.CALLBACK, "باید زنگ بزنم: $who اضافه شد (${decision.kind.label()})")
            }
            is CallbackDecision.Increment -> {
                val item = open!!
                db.callbacks().update(
                    item.copy(
                        missedCount = item.missedCount + 1,
                        lastMissedAt = call.startTime,
                        kind = decision.kind,
                        lastCallId = call.id,
                        snoozedUntil = null,
                    )
                )
                diagnostics.log(
                    Diagnostics.CALLBACK,
                    "باید زنگ بزنم: $who، ${item.missedCount + 1} تماس (${decision.kind.label()})",
                )
            }
            is CallbackDecision.Close -> {
                val item = open!!
                close(item, decision.reason, now)
                return item.id
            }
        }
        return null
    }

    /** A missed call is a waiting call if it rang during another call, per call log or line states. */
    private suspend fun isWaiting(call: CallEntity): Boolean {
        val windowStart = call.startTime - 4L * 60 * 60 * 1000
        val active = db.calls().activeCallsBetween(windowStart, call.startTime)
            .map { it.startTime to it.durationSeconds }
        val rings = db.diagnostics().timesOf(
            Diagnostics.WAITING_RING,
            call.startTime - CallbackLogic.RING_MATCH_MILLIS,
            call.startTime + CallbackLogic.RING_MATCH_MILLIS,
        )
        return CallbackLogic.isWaiting(call.startTime, active, rings)
    }

    private suspend fun close(item: CallbackEntity, reason: CloseReason, now: Long) {
        db.callbacks().update(
            item.copy(status = CallbackStatus.DONE, closedAt = now, closeReason = reason, snoozedUntil = null)
        )
        val why = when (reason) {
            CloseReason.CALLED_BACK -> "تماس گرفتید"
            CloseReason.ANSWERED -> "تماس بعدی‌اش را جواب دادید"
            CloseReason.MANUAL -> "«انجام شد»"
        }
        diagnostics.log(Diagnostics.CALLBACK, "باید زنگ بزنم: ${PhoneNumbers.display(item.phone)} بسته شد ($why)")
    }

    /** «انجام شد» on a call-back item. */
    suspend fun markCallbackDone(id: Long) = withContext(Dispatchers.IO) {
        val item = db.callbacks().get(id) ?: return@withContext
        if (item.status == CallbackStatus.OPEN) close(item, CloseReason.MANUAL, System.currentTimeMillis())
    }

    suspend fun snoozeCallback(id: Long, until: Long) = withContext(Dispatchers.IO) {
        val item = db.callbacks().get(id) ?: return@withContext
        if (item.status == CallbackStatus.OPEN) db.callbacks().update(item.copy(snoozedUntil = until))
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
     * After a call session ends: whether Android has written the main call's row yet. Until then
     * the session is incomplete and its notifications wait.
     */
    suspend fun sessionWritten(ended: EndedCall): Boolean {
        val rows = withContext(Dispatchers.IO) {
            callLog.rowsSince(ended.startedAt - CallLogMatching.TOLERANCE_MILLIS)
        }
        return CallLogMatching.hasMainRow(rows, ended)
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

internal fun ir.shahi.callnotes.core.CallbackKind.label(): String = when (this) {
    ir.shahi.callnotes.core.CallbackKind.MISSED -> "بی‌پاسخ"
    ir.shahi.callnotes.core.CallbackKind.WAITING -> "پشت‌خطی"
}
