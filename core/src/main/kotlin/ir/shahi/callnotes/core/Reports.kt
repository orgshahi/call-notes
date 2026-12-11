package ir.shahi.callnotes.core

import java.time.Instant
import java.time.ZoneId

/*
 * The «گزارش» page: what happened in a range of days, computed from plain data so it is
 * unit-tested, plus the text and Markdown exports.
 */

enum class RangeKind { TODAY, THIS_WEEK, THIS_MONTH, CUSTOM }

/** Inclusive range of epoch days. */
data class ReportRange(val kind: RangeKind, val fromDay: Long, val toDay: Long) {
    init { require(fromDay <= toDay) { "بازه نامعتبر است" } }

    operator fun contains(day: Long) = day in fromDay..toDay

    val title: String
        get() = when (kind) {
            RangeKind.TODAY -> "امروز، " + Jalali.formatLong(Jalali.fromEpochDay(fromDay))
            RangeKind.THIS_WEEK -> "این هفته (" + span() + ")"
            RangeKind.THIS_MONTH -> Jalali.fromEpochDay(fromDay).let { "${Jalali.MONTH_NAMES[it.month - 1]} ${PersianDigits.toPersian(it.year)}" } + " (" + span() + ")"
            RangeKind.CUSTOM -> span()
        }

    fun span(): String {
        val a = Jalali.fromEpochDay(fromDay)
        val b = Jalali.fromEpochDay(toDay)
        return if (fromDay == toDay) Jalali.formatLong(a) else Jalali.formatLong(a) + " تا " + Jalali.formatLong(b)
    }

    companion object {
        fun today(today: Long) = ReportRange(RangeKind.TODAY, today, today)

        /** Saturday of this week up to today (the Iranian week starts on Saturday). */
        fun thisWeek(today: Long) = ReportRange(RangeKind.THIS_WEEK, today - Jalali.weekdayIndex(today), today)

        /** First day of this Shamsi month up to today. */
        fun thisMonth(today: Long): ReportRange {
            val j = Jalali.fromEpochDay(today)
            return ReportRange(RangeKind.THIS_MONTH, Jalali.toEpochDay(JalaliDate(j.year, j.month, 1)), today)
        }

        fun custom(from: Long, to: Long) = ReportRange(RangeKind.CUSTOM, minOf(from, to), maxOf(from, to))
    }
}

data class RCall(val id: Long, val phone: String, val direction: CallDirection, val startTime: Long, val durationSeconds: Long)

data class RNote(
    val id: Long,
    val callId: Long?,
    val phone: String,
    val text: String,
    val tags: List<String>,
    val followUpDay: Long?,
    val followUpDone: Boolean,
    val createdAt: Long,
)

data class RPerson(val phone: String, val name: String?, val company: String?, val jobTitle: String?)

data class RCallback(val phone: String, val missedCount: Int, val lastMissedAt: Long, val open: Boolean)

data class ReportInput(
    val calls: List<RCall>,
    val notes: List<RNote>,
    val persons: List<RPerson>,
    val callbacks: List<RCallback>,
)

/** One call of the range with everything known about it. */
data class ReportEntry(val call: RCall?, val person: RPerson?, val notes: List<RNote>) {
    val time: Long get() = call?.startTime ?: notes.minOf { it.createdAt }
    val phone: String get() = call?.phone ?: notes.first().phone
}

data class RankLine(val label: String, val calls: Int, val talkSeconds: Long, val phone: String? = null)

data class FollowUpLine(val note: RNote, val person: RPerson?)

data class CallbackLine(val item: RCallback, val person: RPerson?)

data class Report(
    val range: ReportRange,
    val incoming: Int,
    val outgoing: Int,
    val missed: Int,
    val talkSeconds: Long,
    val openCallbacks: List<CallbackLine>,
    /** Answered and outgoing calls of the range with no note, newest first. */
    val withoutNotes: List<ReportEntry>,
    val overdueFollowUps: List<FollowUpLine>,
    val openFollowUps: List<FollowUpLine>,
    val topPeople: List<RankLine>,
    val topCompanies: List<RankLine>,
    /** Tag → calls (and manual notes) of the range carrying it, most used first. */
    val byTag: List<Pair<String, Int>>,
    /** Calls with a note but no tag. */
    val untagged: Int,
    /** Every call and manual note of the range, oldest first. */
    val entries: List<ReportEntry>,
) {
    val totalCalls: Int get() = incoming + outgoing + missed
}

object Reports {
    const val TOP = 5

    private const val ALPHABET = "آاأبپتثجچحخدذرزژسشصضطظعغفقکگلمنوهی"

    /** Persian alphabetical order (پ before ش), independent of the platform's collation. */
    val PERSIAN: Comparator<String> = Comparator { a, b ->
        val x = SearchText.normalize(a)
        val y = SearchText.normalize(b)
        for (i in 0 until minOf(x.length, y.length)) {
            val d = rank(x[i]) - rank(y[i])
            if (d != 0) return@Comparator d
        }
        x.length - y.length
    }

    private fun rank(c: Char): Int = ALPHABET.indexOf(c).let { if (it >= 0) 1000 + it else c.code + if (c.code > 0x600) 2000 else 0 }

    fun compute(input: ReportInput, range: ReportRange, today: Long, zone: ZoneId): Report {
        val day = { millis: Long -> Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay() }
        val persons = input.persons.associateBy { it.phone }
        val notesByCall = input.notes.filter { it.callId != null }.groupBy { it.callId!! }

        val calls = input.calls.filter { day(it.startTime) in range }.sortedBy { it.startTime }
        val manual = input.notes.filter { it.callId == null && day(it.createdAt) in range }

        val entries = (calls.map { ReportEntry(it, persons[it.phone], notesByCall[it.id].orEmpty().sortedBy { n -> n.createdAt }) } +
            manual.map { ReportEntry(null, persons[it.phone], listOf(it)) })
            .sortedBy { it.time }

        val withoutNotes = entries.filter { e ->
            e.call != null && e.call.direction != CallDirection.MISSED && e.notes.isEmpty()
        }.sortedByDescending { it.time }

        val openFollow = input.notes.filter { it.followUpDay != null && !it.followUpDone }
            .sortedWith(compareBy({ it.followUpDay }, { it.createdAt }))
            .map { FollowUpLine(it, persons[it.phone]) }

        val callbacks = input.callbacks.filter { it.open && day(it.lastMissedAt) <= range.toDay }
            .sortedByDescending { it.lastMissedAt }
            .map { CallbackLine(it, persons[it.phone]) }

        val byPhone = calls.groupBy { it.phone }
        val topPeople = byPhone.filterKeys { it.isNotEmpty() }.map { (phone, list) ->
            RankLine(displayName(phone, persons[phone]), list.size, list.sumOf { it.durationSeconds }, phone)
        }.sortedWith(compareByDescending<RankLine> { it.calls }.thenByDescending { it.talkSeconds }).take(TOP)

        val topCompanies = calls.groupBy { persons[it.phone]?.company?.trim()?.takeIf { c -> c.isNotEmpty() } }
            .filterKeys { it != null }
            .map { (company, list) -> RankLine(company!!, list.size, list.sumOf { it.durationSeconds }) }
            .sortedWith(compareByDescending<RankLine> { it.calls }.thenByDescending { it.talkSeconds }).take(TOP)

        val tagCounts = mutableMapOf<String, Int>()
        var untagged = 0
        for (e in entries) {
            if (e.notes.isEmpty()) continue
            val tags = e.notes.flatMap { it.tags }.distinct()
            if (tags.isEmpty()) untagged++
            tags.forEach { tagCounts[it] = (tagCounts[it] ?: 0) + 1 }
        }

        return Report(
            range = range,
            incoming = calls.count { it.direction == CallDirection.INCOMING },
            outgoing = calls.count { it.direction == CallDirection.OUTGOING },
            missed = calls.count { it.direction == CallDirection.MISSED },
            talkSeconds = calls.sumOf { it.durationSeconds },
            openCallbacks = callbacks,
            withoutNotes = withoutNotes,
            overdueFollowUps = openFollow.filter { it.note.followUpDay!! < today },
            openFollowUps = openFollow.filter { it.note.followUpDay!! >= today },
            topPeople = topPeople,
            topCompanies = topCompanies,
            byTag = tagCounts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy(PERSIAN) { it.key })
                .map { it.key to it.value },
            untagged = untagged,
            entries = entries,
        )
    }

    fun displayName(phone: String, person: RPerson?): String =
        person?.name?.takeIf { it.isNotBlank() } ?: PersianDigits.toPersian(PhoneNumbers.display(phone)).ifEmpty { "شمارهٔ ناشناس" }
}

/** Text exports of a report. All digits Persian; dates Shamsi. */
object ReportFormatter {

    fun duration(seconds: Long): String {
        if (seconds < 60) return PersianDigits.toPersian("$seconds ثانیه")
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return PersianDigits.toPersian(if (h > 0) "$h ساعت و $m دقیقه" else "$m دقیقه")
    }

    private fun dateTime(millis: Long, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(millis).atZone(zone)
        val j = Jalali.fromGregorian(t.year, t.monthValue, t.dayOfMonth)
        return Jalali.formatLong(j) + "، " + PersianDigits.toPersian("%02d:%02d".format(t.hour, t.minute))
    }

    private fun day(epochDay: Long) = Jalali.formatLong(Jalali.fromEpochDay(epochDay))

    private fun who(phone: String, p: RPerson?): String {
        val name = Reports.displayName(phone, p)
        val company = p?.company?.takeIf { it.isNotBlank() }
        return if (company != null && company != name) "$name ($company)" else name
    }

    private fun direction(d: CallDirection) = when (d) {
        CallDirection.INCOMING -> "ورودی"
        CallDirection.OUTGOING -> "خروجی"
        CallDirection.MISSED -> "بی‌پاسخ"
    }

    private fun n(v: Int) = PersianDigits.toPersian(v)

    /** Short one-line summary (weekly notification). */
    fun summaryLine(r: Report): String = buildList {
        add("${n(r.totalCalls)} تماس")
        if (r.withoutNotes.isNotEmpty()) add("${n(r.withoutNotes.size)} بدون یادداشت")
        if (r.overdueFollowUps.isNotEmpty()) add("${n(r.overdueFollowUps.size)} پیگیری عقب‌افتاده")
        if (r.openCallbacks.isNotEmpty()) add("${n(r.openCallbacks.size)} باید زنگ بزنم")
    }.joinToString("، ")

    /** Readable plain text, for copying or sharing (also the PDF body). */
    fun text(r: Report, zone: ZoneId): String = buildString {
        appendLine("گزارش CallMind\u200F — ${r.range.title}")
        appendLine()
        appendLine("تماس‌ها: ${n(r.totalCalls)} (ورودی ${n(r.incoming)}، خروجی ${n(r.outgoing)}، بی‌پاسخ ${n(r.missed)})")
        appendLine("مدت مکالمه: ${duration(r.talkSeconds)}")
        appendLine("باید زنگ بزنم (باز): ${n(r.openCallbacks.size)}")
        appendLine("تماس بدون یادداشت: ${n(r.withoutNotes.size)}")
        appendLine("پیگیری عقب‌افتاده: ${n(r.overdueFollowUps.size)} · پیگیری باز: ${n(r.openFollowUps.size)}")

        section("باید زنگ بزنم", r.openCallbacks) { "• ${who(it.item.phone, it.person)} — ${n(it.item.missedCount)} بار، آخرین: ${dateTime(it.item.lastMissedAt, zone)}" }
        section("تماس‌های بدون یادداشت", r.withoutNotes) { "• ${who(it.phone, it.person)} — ${dateTime(it.time, zone)}، ${direction(it.call!!.direction)}، ${duration(it.call.durationSeconds)}" }
        section("پیگیری‌های عقب‌افتاده", r.overdueFollowUps) { "• ${day(it.note.followUpDay!!)} — ${who(it.note.phone, it.person)}: ${firstLine(it.note.text)}" }
        section("پیگیری‌های باز", r.openFollowUps) { "• ${day(it.note.followUpDay!!)} — ${who(it.note.phone, it.person)}: ${firstLine(it.note.text)}" }
        section("پرتماس‌ترین افراد", r.topPeople) { "• ${it.label}: ${n(it.calls)} تماس، ${duration(it.talkSeconds)}" }
        section("پرتماس‌ترین شرکت‌ها", r.topCompanies) { "• ${it.label}: ${n(it.calls)} تماس، ${duration(it.talkSeconds)}" }
        if (r.byTag.isNotEmpty() || r.untagged > 0) {
            appendLine()
            appendLine("به تفکیک برچسب:")
            r.byTag.forEach { (tag, count) -> appendLine("• $tag: ${n(count)}") }
            if (r.untagged > 0) appendLine("• بدون برچسب: ${n(r.untagged)}")
        }
    }

    /**
     * Markdown for «ارسال برای Claude»: a summary, then every call of the range with date, who,
     * direction, duration, notes and follow-up.
     */
    fun markdown(r: Report, zone: ZoneId): String = buildString {
        appendLine("# گزارش تماس‌ها — ${r.range.title}")
        appendLine()
        appendLine("## خلاصه")
        appendLine()
        appendLine("| مورد | تعداد |")
        appendLine("| --- | --- |")
        appendLine("| تماس ورودی | ${n(r.incoming)} |")
        appendLine("| تماس خروجی | ${n(r.outgoing)} |")
        appendLine("| تماس بی‌پاسخ | ${n(r.missed)} |")
        appendLine("| مدت کل مکالمه | ${duration(r.talkSeconds)} |")
        appendLine("| باید زنگ بزنم (باز) | ${n(r.openCallbacks.size)} |")
        appendLine("| تماس بدون یادداشت | ${n(r.withoutNotes.size)} |")
        appendLine("| پیگیری عقب‌افتاده | ${n(r.overdueFollowUps.size)} |")
        appendLine("| پیگیری باز | ${n(r.openFollowUps.size)} |")
        if (r.topPeople.isNotEmpty()) {
            appendLine()
            appendLine("**پرتماس‌ترین‌ها:** " + r.topPeople.joinToString("، ") { "${it.label} (${n(it.calls)})" })
        }
        if (r.byTag.isNotEmpty()) {
            appendLine()
            appendLine("**برچسب‌ها:** " + r.byTag.joinToString("، ") { "${it.first} (${n(it.second)})" })
        }
        if (r.overdueFollowUps.isNotEmpty() || r.openFollowUps.isNotEmpty()) {
            appendLine()
            appendLine("## پیگیری‌ها")
            appendLine()
            (r.overdueFollowUps.map { it to true } + r.openFollowUps.map { it to false }).forEach { (f, late) ->
                appendLine("- ${day(f.note.followUpDay!!)}${if (late) " (عقب‌افتاده)" else ""} — ${who(f.note.phone, f.person)}: ${firstLine(f.note.text)}")
            }
        }
        appendLine()
        appendLine("## تماس‌ها و یادداشت‌ها")
        if (r.entries.isEmpty()) {
            appendLine()
            appendLine("در این بازه تماسی ثبت نشده است.")
        }
        for (e in r.entries) {
            appendLine()
            val call = e.call
            appendLine("### ${dateTime(e.time, zone)} — ${who(e.phone, e.person)}")
            appendLine()
            if (call != null) {
                appendLine("- جهت: ${direction(call.direction)}")
                if (call.durationSeconds > 0) appendLine("- مدت: ${duration(call.durationSeconds)}")
            } else {
                appendLine("- یادداشت دستی (بدون تماس)")
            }
            e.person?.jobTitle?.takeIf { it.isNotBlank() }?.let { appendLine("- سمت: $it") }
            appendLine("- شماره: ${PersianDigits.toPersian(PhoneNumbers.display(e.phone))}")
            if (e.notes.isEmpty() && call?.direction != CallDirection.MISSED) appendLine("- یادداشت: ندارد")
            for (note in e.notes) {
                val text = note.text.trim()
                if (text.isNotEmpty()) {
                    appendLine("- یادداشت:")
                    text.lines().forEach { appendLine("  > $it") }
                }
                if (note.tags.isNotEmpty()) appendLine("- برچسب‌ها: ${note.tags.joinToString("، ")}")
                note.followUpDay?.let { appendLine("- پیگیری: ${day(it)}${if (note.followUpDone) " (انجام شد)" else ""}") }
            }
        }
    }

    private fun <T> StringBuilder.section(title: String, items: List<T>, line: (T) -> String) {
        if (items.isEmpty()) return
        appendLine()
        appendLine("$title:")
        items.forEach { appendLine(line(it)) }
    }

    private fun firstLine(text: String) =
        text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "—"
}

/** Next run of a weekly schedule (day 0 = Saturday … 6 = Friday). */
object WeeklyTime {
    fun nextRun(nowMillis: Long, weekday: Int, hour: Int, minute: Int, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = now.toLocalDate().toEpochDay()
        val diff = Math.floorMod(weekday - Jalali.weekdayIndex(today), 7)
        var candidate = now.toLocalDate().plusDays(diff.toLong()).atTime(hour, minute).atZone(zone)
        if (!candidate.isAfter(now)) candidate = candidate.plusWeeks(1)
        return candidate.toInstant().toEpochMilli()
    }
}
