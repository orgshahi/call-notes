package ir.shahi.callnotes.data

import ir.shahi.callnotes.core.RCall
import ir.shahi.callnotes.core.RCallback
import ir.shahi.callnotes.core.RNote
import ir.shahi.callnotes.core.RPerson
import ir.shahi.callnotes.core.Report
import ir.shahi.callnotes.core.ReportInput
import ir.shahi.callnotes.core.ReportRange
import ir.shahi.callnotes.core.Reports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Loads the data a report needs and computes it (the rules live in core's [Reports]). */
class ReportRepository(private val db: AppDatabase) {

    suspend fun report(range: ReportRange): Report = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val input = ReportInput(
            calls = db.calls().all().map { RCall(it.id, it.phone, it.direction, it.startTime, it.durationSeconds) },
            notes = db.notes().all().map {
                RNote(it.id, it.callId, it.phone, it.text, Tags.decode(it.tags), it.followUpDate, it.followUpDone, it.createdAt)
            },
            persons = db.persons().all().map { RPerson(it.phone, it.displayName, it.company, it.jobTitle) },
            callbacks = db.callbacks().all().map {
                RCallback(it.phone, it.missedCount, it.lastMissedAt, it.status == CallbackStatus.OPEN)
            },
        )
        Reports.compute(input, range, LocalDate.now(zone).toEpochDay(), zone)
    }
}
