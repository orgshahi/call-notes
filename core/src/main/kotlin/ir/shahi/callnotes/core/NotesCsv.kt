package ir.shahi.callnotes.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One note as a CSV row: who, when, what, follow-up. */
data class CsvNote(
    val phone: String,
    val name: String? = null,
    val company: String? = null,
    val jobTitle: String? = null,
    val createdAt: Long,
    val direction: CallDirection? = null,
    val durationSeconds: Long? = null,
    val text: String,
    val tags: List<String> = emptyList(),
    /** Epoch day. */
    val followUpDate: Long? = null,
    val followUpDone: Boolean = false,
)

data class CsvParseResult(val notes: List<CsvNote>, val skippedRows: Int)

/**
 * Simple CSV of notes (one row per note) that opens in Excel / Google Sheets: UTF-8 with BOM,
 * RFC 4180 quoting, Persian headers, Shamsi dates. Reading accepts the columns in any order,
 * Persian or Latin digits, and ignores unknown columns.
 */
object NotesCsv {
    const val PHONE = "شماره"
    const val NAME = "نام"
    const val COMPANY = "شرکت"
    const val JOB = "سمت"
    const val DATE = "تاریخ"
    const val TIME = "ساعت"
    const val DIRECTION = "جهت تماس"
    const val DURATION = "مدت (ثانیه)"
    const val TEXT = "متن یادداشت"
    const val TAGS = "برچسب‌ها"
    const val FOLLOW_UP = "تاریخ پیگیری"
    const val FOLLOW_UP_DONE = "پیگیری انجام شد"

    private val HEADER = listOf(PHONE, NAME, COMPANY, JOB, DATE, TIME, DIRECTION, DURATION, TEXT, TAGS, FOLLOW_UP, FOLLOW_UP_DONE)
    private const val BOM = '﻿'

    fun write(notes: List<CsvNote>, zone: ZoneId): String {
        val sb = StringBuilder().append(BOM)
        sb.append(HEADER.joinToString(",") { quote(it) }).append("\r\n")
        for (n in notes) {
            val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(n.createdAt), zone)
            val jalali = Jalali.fromGregorian(dt.year, dt.monthValue, dt.dayOfMonth)
            val cells = listOf(
                PhoneNumbers.display(n.phone),
                n.name.orEmpty(),
                n.company.orEmpty(),
                n.jobTitle.orEmpty(),
                "%04d/%02d/%02d".format(jalali.year, jalali.month, jalali.day),
                "%02d:%02d".format(dt.hour, dt.minute),
                n.direction?.let { directionLabel(it) }.orEmpty(),
                n.durationSeconds?.toString().orEmpty(),
                n.text,
                n.tags.joinToString("، "),
                n.followUpDate?.let { Jalali.fromEpochDay(it) }
                    ?.let { "%04d/%02d/%02d".format(it.year, it.month, it.day) }.orEmpty(),
                if (n.followUpDate == null) "" else if (n.followUpDone) "بله" else "خیر",
            )
            sb.append(cells.joinToString(",") { quote(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun parse(text: String, zone: ZoneId): CsvParseResult {
        val rows = splitRows(text.trimStart(BOM))
        if (rows.isEmpty()) return CsvParseResult(emptyList(), 0)
        val header = rows.first().map { it.trim() }
        val col = { name: String -> header.indexOf(name).takeIf { it >= 0 } }
        val iPhone = col(PHONE) ?: throw IllegalArgumentException("ستون «$PHONE» در فایل نیست")
        val iText = col(TEXT) ?: throw IllegalArgumentException("ستون «$TEXT» در فایل نیست")
        val iName = col(NAME); val iCompany = col(COMPANY); val iJob = col(JOB)
        val iDate = col(DATE); val iTime = col(TIME); val iDir = col(DIRECTION); val iDur = col(DURATION)
        val iTags = col(TAGS); val iFollow = col(FOLLOW_UP); val iDone = col(FOLLOW_UP_DONE)

        val notes = mutableListOf<CsvNote>()
        var skipped = 0
        for (row in rows.drop(1)) {
            if (row.all { it.isBlank() }) continue
            fun cell(i: Int?) = i?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
            val phone = cell(iPhone)?.let { PhoneNumbers.normalize(it) }
            val body = cell(iText)
            val date = cell(iDate)?.let { parseJalali(it) }
            if (phone.isNullOrEmpty() || body == null || date == null) {
                skipped++
                continue
            }
            val time = cell(iTime)?.let { parseTime(it) } ?: LocalTime.NOON
            val g = Jalali.toGregorian(date)
            val createdAt = LocalDateTime.of(LocalDate.of(g.year, g.month, g.day), time)
                .atZone(zone).toInstant().toEpochMilli()
            notes += CsvNote(
                phone = phone,
                name = cell(iName),
                company = cell(iCompany),
                jobTitle = cell(iJob),
                createdAt = createdAt,
                direction = cell(iDir)?.let { parseDirection(it) },
                durationSeconds = cell(iDur)?.let { PersianDigits.toLatin(it).toLongOrNull() },
                text = body,
                tags = cell(iTags)?.split('،', ',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                followUpDate = cell(iFollow)?.let { parseJalali(it) }?.let { Jalali.toEpochDay(it) },
                followUpDone = cell(iDone)?.let { it == "بله" || it.equals("yes", true) || it == "1" } ?: false,
            )
        }
        return CsvParseResult(notes, skipped)
    }

    /** `۱۴۰۵/۰۹/۱۹`, `1405/9/19` or `1405-09-19`. */
    fun parseJalali(s: String): JalaliDate? {
        val parts = PersianDigits.toLatin(s.trim()).split('/', '-', '.').map { it.trim().toIntOrNull() }
        if (parts.size != 3 || parts.any { it == null }) return null
        val (y, m, d) = parts.map { it!! }
        if (y !in 1300..1600 || m !in 1..12 || d < 1 || d > Jalali.monthLength(y, m)) return null
        return JalaliDate(y, m, d)
    }

    private fun parseTime(s: String): LocalTime? {
        val parts = PersianDigits.toLatin(s.trim()).split(':').map { it.trim().toIntOrNull() }
        if (parts.size < 2 || parts[0] == null || parts[1] == null) return null
        val h = parts[0]!!; val m = parts[1]!!
        return if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
    }

    fun directionLabel(d: CallDirection) = when (d) {
        CallDirection.INCOMING -> "ورودی"
        CallDirection.OUTGOING -> "خروجی"
        CallDirection.MISSED -> "بی‌پاسخ"
    }

    private fun parseDirection(s: String) = CallDirection.entries.firstOrNull { directionLabel(it) == s }

    private fun quote(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** RFC 4180: quoted cells may hold commas, quotes ("") and line breaks. */
    fun splitRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else {
                    cell.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true
                    ',' -> { row += cell.toString(); cell.clear() }
                    '\r' -> Unit
                    '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                    else -> cell.append(c)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}
