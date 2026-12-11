package ir.shahi.callnotes.core

import ir.shahi.callnotes.core.CallDirection.INCOMING
import ir.shahi.callnotes.core.CallDirection.MISSED
import ir.shahi.callnotes.core.CallDirection.OUTGOING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReportsTest {

    private val zone = ZoneId.of("Asia/Tehran")

    /** Thursday 20 Azar 1404 = 2025-12-11. */
    private val today = LocalDate.of(2025, 12, 11).toEpochDay()

    private fun at(daysAgo: Long, h: Int, m: Int = 0) =
        LocalDateTime.of(LocalDate.ofEpochDay(today - daysAgo), java.time.LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private val ali = "+989121234567"
    private val sara = "+989351112233"
    private val reza = "+989127778899"

    private val persons = listOf(
        RPerson(ali, "علی رضایی", "نفت بهران", "مدیر خرید"),
        RPerson(sara, "سارا محمدی", "نفت بهران", null),
        RPerson(reza, null, null, null),
    )

    private val calls = listOf(
        RCall(1, ali, INCOMING, at(0, 9), 120),
        RCall(2, ali, OUTGOING, at(0, 11), 60),
        RCall(3, sara, MISSED, at(0, 12), 0),
        RCall(4, reza, INCOMING, at(1, 10), 30), // yesterday, no note
        RCall(5, sara, OUTGOING, at(4, 16), 300), // Saturday of this week
        RCall(6, ali, INCOMING, at(6, 10), 45), // last Friday: last week
        RCall(7, reza, OUTGOING, at(0, 13), 15), // today, no note
    )

    private val notes = listOf(
        RNote(1, 1, ali, "قیمت خواست", listOf("فروش"), followUpDay = today + 2, followUpDone = false, createdAt = at(0, 9, 5)),
        RNote(2, 2, ali, "پیش‌فاکتور فرستادم", listOf("فروش", "پیگیری"), null, false, at(0, 11, 2)),
        RNote(3, 5, sara, "گلایه از تأخیر", emptyList(), followUpDay = today - 1, followUpDone = false, createdAt = at(4, 16, 10)),
        RNote(4, null, reza, "یادداشت دستی", listOf("شخصی"), null, false, at(2, 18)),
        RNote(5, 6, ali, "قدیمی", emptyList(), followUpDay = today - 3, followUpDone = true, createdAt = at(6, 10, 1)),
    )

    private val callbacks = listOf(
        RCallback(sara, 1, at(0, 12), open = true),
        RCallback(reza, 2, at(10, 9), open = false),
    )

    private val input = ReportInput(calls, notes, persons, callbacks)

    private fun report(range: ReportRange) = Reports.compute(input, range, today, zone)

    @Test
    fun `ranges start on Saturday and on the first of the Shamsi month`() {
        val week = ReportRange.thisWeek(today)
        assertEquals(today - 5, week.fromDay) // Thursday → Saturday
        assertEquals(today, week.toDay)
        val month = ReportRange.thisMonth(today)
        assertEquals(JalaliDate(1404, 9, 1), Jalali.fromEpochDay(month.fromDay))
        assertEquals(ReportRange(RangeKind.CUSTOM, 5, 9), ReportRange.custom(9, 5))
    }

    @Test
    fun `today counts calls by direction and talk time`() {
        val r = report(ReportRange.today(today))
        assertEquals(1, r.incoming)
        assertEquals(2, r.outgoing)
        assertEquals(1, r.missed)
        assertEquals(4, r.totalCalls)
        assertEquals(120L + 60 + 15, r.talkSeconds)
    }

    @Test
    fun `this week includes Saturday but not last Friday`() {
        val r = report(ReportRange.thisWeek(today))
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L, 7L), r.entries.mapNotNull { it.call?.id }.toSet())
        assertTrue(r.entries.any { it.call == null && it.notes.single().id == 4L })
    }

    @Test
    fun `calls without notes skip missed calls and are newest first`() {
        val r = report(ReportRange.thisWeek(today))
        assertEquals(listOf(7L, 4L), r.withoutNotes.map { it.call!!.id })
    }

    @Test
    fun `follow-ups are split into overdue and open, done ones are left out`() {
        val r = report(ReportRange.today(today))
        assertEquals(listOf(3L), r.overdueFollowUps.map { it.note.id })
        assertEquals(listOf(1L), r.openFollowUps.map { it.note.id })
    }

    @Test
    fun `open call-back items are listed, closed ones not`() {
        val r = report(ReportRange.thisWeek(today))
        assertEquals(listOf(sara), r.openCallbacks.map { it.item.phone })
    }

    @Test
    fun `most called people and companies`() {
        val r = report(ReportRange.thisWeek(today))
        // Ali and Sara both have 2 calls this week; Sara talked longer.
        assertEquals(listOf("سارا محمدی", "علی رضایی"), r.topPeople.take(2).map { it.label })
        assertEquals(2, r.topPeople.first().calls)
        val company = r.topCompanies.single()
        assertEquals("نفت بهران", company.label)
        assertEquals(4, company.calls) // ali 2 + sara 2
        assertEquals(120L + 60 + 0 + 300, company.talkSeconds)
        // A number without a name is shown by its number.
        assertTrue(r.topPeople.any { it.phone == reza && it.label.contains("۰۹۱۲") })
    }

    @Test
    fun `tags count calls and manual notes, untagged notes are counted apart`() {
        val r = report(ReportRange.thisWeek(today))
        assertEquals(listOf("فروش" to 2, "پیگیری" to 1, "شخصی" to 1), r.byTag)
        assertEquals(1, r.untagged) // call 5's note has no tag
    }

    @Test
    fun `markdown lists every call with Shamsi date, who, direction, duration, note and follow-up`() {
        val md = ReportFormatter.markdown(report(ReportRange.today(today)), zone)
        assertTrue(md.startsWith("# گزارش تماس‌ها — امروز، ۲۰ آذر ۱۴۰۴"))
        assertTrue(md, md.contains("### ۲۰ آذر ۱۴۰۴، ۰۹:۰۰ — علی رضایی (نفت بهران)"))
        assertTrue(md.contains("- جهت: ورودی"))
        assertTrue(md.contains("- مدت: ۲ دقیقه"))
        assertTrue(md.contains("  > قیمت خواست"))
        assertTrue(md.contains("- پیگیری: ۲۲ آذر ۱۴۰۴"))
        assertTrue(md.contains("- برچسب‌ها: فروش، پیگیری"))
        assertTrue(md.contains("| تماس بی‌پاسخ | ۱ |"))
        assertFalse(md.contains("قدیمی")) // last week's note is outside the range
    }

    @Test
    fun `plain text and summary line`() {
        val r = report(ReportRange.thisWeek(today))
        val text = ReportFormatter.text(r, zone)
        assertTrue(text.contains("تماس‌ها: ۶ (ورودی ۲، خروجی ۳، بی‌پاسخ ۱)"))
        assertTrue(text.contains("پیگیری‌های عقب‌افتاده:"))
        assertEquals("۶ تماس، ۲ بدون یادداشت، ۱ پیگیری عقب‌افتاده، ۱ باید زنگ بزنم", ReportFormatter.summaryLine(r))
    }

    @Test
    fun `empty range still makes a report`() {
        val r = Reports.compute(ReportInput(emptyList(), emptyList(), emptyList(), emptyList()), ReportRange.today(today), today, zone)
        assertEquals(0, r.totalCalls)
        assertTrue(ReportFormatter.markdown(r, zone).contains("در این بازه تماسی ثبت نشده است."))
    }

    @Test
    fun `weekly schedule picks the next Thursday 20 00`() {
        val thursday = 5 // Saturday = 0
        val before = LocalDateTime.of(2025, 12, 11, 19, 0).atZone(zone).toInstant().toEpochMilli()
        val after = LocalDateTime.of(2025, 12, 11, 20, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(LocalDateTime.of(2025, 12, 11, 20, 0).atZone(zone).toInstant().toEpochMilli(), WeeklyTime.nextRun(before, thursday, 20, 0, zone))
        assertEquals(LocalDateTime.of(2025, 12, 18, 20, 0).atZone(zone).toInstant().toEpochMilli(), WeeklyTime.nextRun(after, thursday, 20, 0, zone))
        val saturday = LocalDateTime.of(2025, 12, 13, 8, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(LocalDateTime.of(2025, 12, 18, 20, 0).atZone(zone).toInstant().toEpochMilli(), WeeklyTime.nextRun(saturday, thursday, 20, 0, zone))
    }
}
