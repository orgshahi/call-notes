package ir.shahi.callnotes.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import ir.shahi.callnotes.core.BackupCall
import ir.shahi.callnotes.core.BackupCallback
import ir.shahi.callnotes.core.BackupCodec
import ir.shahi.callnotes.core.BackupFile
import ir.shahi.callnotes.core.BackupKeys
import ir.shahi.callnotes.core.BackupMerge
import ir.shahi.callnotes.core.BackupNote
import ir.shahi.callnotes.core.BackupPerson
import ir.shahi.callnotes.core.CsvNote
import ir.shahi.callnotes.core.ExistingKeys
import ir.shahi.callnotes.core.NotesCsv
import ir.shahi.callnotes.core.RestoreSummary
import ir.shahi.callnotes.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Backup to and restore from files the user picks (Storage Access Framework: no storage
 * permission). JSON holds everything; CSV holds notes, one per row. Restoring merges: nothing
 * already on the phone is removed or duplicated.
 */
class BackupRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val diagnostics: Diagnostics,
) {
    suspend fun exportJson(uri: Uri): Int = withContext(Dispatchers.IO) {
        val file = snapshot()
        write(uri, BackupCodec.encode(file))
        diagnostics.log(Diagnostics.BACKUP, "پشتیبان JSON: ${file.notes.size} یادداشت، ${file.calls.size} تماس")
        file.notes.size
    }

    suspend fun exportCsv(uri: Uri): Int = withContext(Dispatchers.IO) {
        val persons = db.persons().all().associateBy { it.phone }
        val calls = db.calls().all().associateBy { it.id }
        val rows = db.notes().all().map { n ->
            val p = persons[n.phone]
            val c = n.callId?.let { calls[it] }
            CsvNote(
                phone = n.phone,
                name = p?.displayName,
                company = p?.company,
                jobTitle = p?.jobTitle,
                createdAt = n.createdAt,
                direction = c?.direction,
                durationSeconds = c?.durationSeconds,
                text = n.text,
                tags = Tags.decode(n.tags),
                followUpDate = n.followUpDate,
                followUpDone = n.followUpDone,
            )
        }
        write(uri, NotesCsv.write(rows, ZoneId.systemDefault()))
        diagnostics.log(Diagnostics.BACKUP, "خروجی CSV: ${rows.size} یادداشت")
        rows.size
    }

    /** Restores a JSON backup or a CSV of notes (detected from the content). */
    suspend fun restore(uri: Uri, withSettings: Boolean): RestoreSummary = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("فایل خوانده نشد")
        val summary = if (BackupCodec.looksLikeJson(text)) {
            val file = BackupCodec.decode(text)
            val result = restoreJson(file)
            if (withSettings) file.settings?.let { settings.importFromBackup(it) }
            result
        } else {
            restoreCsv(text)
        }
        diagnostics.log(
            Diagnostics.BACKUP,
            "بازگردانی: ${summary.notes} یادداشت، ${summary.calls} تماس، ${summary.persons} شخص، ${summary.callbacks} مورد باید زنگ بزنم",
        )
        summary
    }

    private suspend fun snapshot(): BackupFile = BackupFile(
        exportedAt = System.currentTimeMillis(),
        persons = db.persons().all().filter { it.phone.isNotEmpty() }.map {
            BackupPerson(it.phone, it.customName, it.jobTitle, it.company, Tags.decode(it.tags), it.createdAt, it.updatedAt)
        },
        calls = db.calls().all().map {
            BackupCall(it.id, it.phone, it.rawNumber, it.direction, it.startTime, it.durationSeconds)
        },
        notes = db.notes().all().map {
            BackupNote(it.callId, it.phone, it.text, Tags.decode(it.tags), it.followUpDate, it.followUpDone, it.createdAt, it.updatedAt)
        },
        callbacks = db.callbacks().all().map {
            BackupCallback(
                it.phone, it.missedCount, it.firstMissedAt, it.lastMissedAt, it.kind, it.lastCallId,
                open = it.status == CallbackStatus.OPEN, closedAt = it.closedAt, closeReason = it.closeReason,
            )
        },
        settings = settings.exportForBackup(),
    )

    private suspend fun existingKeys() = ExistingKeys(
        calls = db.calls().all().associate { BackupKeys.call(it.phone, it.startTime) to it.id },
        notes = db.notes().all().map { BackupKeys.note(it.phone, it.createdAt, it.text) }.toSet(),
        callbacks = db.callbacks().all().map { BackupKeys.callback(it.phone, it.firstMissedAt) }.toSet(),
        persons = db.persons().all().map { it.phone }.toSet(),
    )

    private suspend fun restoreJson(file: BackupFile): RestoreSummary = db.withTransaction {
        val plan = BackupMerge.plan(file, existingKeys())
        for (p in plan.newPersons) {
            db.persons().upsert(
                PersonEntity(p.phone, p.customName, p.jobTitle, p.company, tags = Tags.encode(p.tags), createdAt = p.createdAt, updatedAt = p.updatedAt)
            )
        }
        for (p in plan.personsToFill) {
            val cur = db.persons().get(p.phone) ?: continue
            db.persons().upsert(
                cur.copy(
                    customName = BackupMerge.fill(cur.customName, p.customName),
                    jobTitle = BackupMerge.fill(cur.jobTitle, p.jobTitle),
                    company = BackupMerge.fill(cur.company, p.company),
                    tags = Tags.encode(Tags.decode(cur.tags) + p.tags),
                )
            )
        }
        val callIds = plan.matchedCalls.toMutableMap()
        val now = System.currentTimeMillis()
        for (c in plan.newCalls) {
            db.persons().insertIfMissing(PersonEntity(phone = c.phone, createdAt = now, updatedAt = now))
            // Not linked to a call log row (the backup may come from another phone); the next
            // sync links it if this phone's call log has the same call. Never notified again.
            callIds[c.id] = db.calls().insert(
                CallEntity(
                    phone = c.phone, rawNumber = c.rawNumber, direction = c.direction, startTime = c.startTime,
                    durationSeconds = c.durationSeconds, callLogId = null, notified = true,
                )
            )
        }
        for (n in plan.newNotes) {
            db.persons().insertIfMissing(PersonEntity(phone = n.phone, createdAt = now, updatedAt = now))
            db.notes().insert(
                NoteEntity(
                    callId = n.callId?.let { callIds[it] }, phone = n.phone, text = n.text, tags = Tags.encode(n.tags),
                    followUpDate = n.followUpDate, followUpDone = n.followUpDone, createdAt = n.createdAt, updatedAt = n.updatedAt,
                )
            )
        }
        var callbacks = 0
        for (b in plan.newCallbacks) {
            // Never two open items for one number: a restored open item that clashes is kept as done.
            val open = b.open && db.callbacks().openFor(b.phone) == null
            db.callbacks().insert(
                CallbackEntity(
                    phone = b.phone, missedCount = b.missedCount, firstMissedAt = b.firstMissedAt, lastMissedAt = b.lastMissedAt,
                    kind = b.kind, lastCallId = b.lastCallId?.let { callIds[it] },
                    status = if (open) CallbackStatus.OPEN else CallbackStatus.DONE,
                    closedAt = if (open) null else (b.closedAt ?: now), closeReason = b.closeReason,
                )
            )
            callbacks++
        }
        RestoreSummary(plan.newPersons.size, plan.newCalls.size, plan.newNotes.size, callbacks)
    }

    private suspend fun restoreCsv(text: String): RestoreSummary {
        val parsed = NotesCsv.parse(text, ZoneId.systemDefault())
        return db.withTransaction {
            val existing = db.notes().all().map { BackupKeys.noteToMinute(it.phone, it.createdAt, it.text) }.toMutableSet()
            val now = System.currentTimeMillis()
            var notes = 0
            var persons = 0
            for (n in parsed.notes) {
                if (!existing.add(BackupKeys.noteToMinute(n.phone, n.createdAt, n.text))) continue
                val cur = db.persons().get(n.phone)
                if (cur == null) persons++
                val base = cur ?: PersonEntity(phone = n.phone, createdAt = now, updatedAt = now)
                db.persons().upsert(
                    base.copy(
                        // A name from the CSV is the app's own name unless the contact already has one.
                        customName = if (base.isInContacts) base.customName else BackupMerge.fill(base.customName, n.name),
                        company = BackupMerge.fill(base.company, n.company),
                        jobTitle = BackupMerge.fill(base.jobTitle, n.jobTitle),
                    )
                )
                db.notes().insert(
                    NoteEntity(
                        callId = null, phone = n.phone, text = n.text, tags = Tags.encode(n.tags),
                        followUpDate = n.followUpDate, followUpDone = n.followUpDone, createdAt = n.createdAt, updatedAt = now,
                    )
                )
                notes++
            }
            RestoreSummary(persons = persons, notes = notes)
        }
    }

    private fun write(uri: Uri, text: String) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: throw IllegalStateException("فایل نوشته نشد")
    }
}
