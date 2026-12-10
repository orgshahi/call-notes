package ir.shahi.callnotes.ui

import ir.shahi.callnotes.core.Jalali
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.settings.CalendarKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * All user-visible dates, times, durations and numbers. Output always uses Persian digits, also
 * in places that do not use the app font (notifications).
 */
object Formats {

    private fun zone(): ZoneId = ZoneId.systemDefault()

    fun epochDayOf(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate().toEpochDay()

    fun today(): Long = LocalDate.now(zone()).toEpochDay()

    /** `۱۴:۰۵` */
    fun time(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(zone())
        return PersianDigits.toPersian("%02d:%02d".format(t.hour, t.minute))
    }

    /** `۱۹ آذر ۱۴۰۵` or `10 دسامبر 2026` (Persian digits). */
    fun date(epochDay: Long, calendar: CalendarKind): String = when (calendar) {
        CalendarKind.SHAMSI -> Jalali.formatLong(Jalali.fromEpochDay(epochDay))
        CalendarKind.GREGORIAN -> {
            val d = LocalDate.ofEpochDay(epochDay)
            PersianDigits.toPersian("${d.dayOfMonth} ${Jalali.GREGORIAN_MONTH_NAMES[d.monthValue - 1]} ${d.year}")
        }
    }

    /** `امروز`, `دیروز`, or `پنجشنبه ۱۹ آذر ۱۴۰۵`. */
    fun dayHeader(epochDay: Long, calendar: CalendarKind): String {
        val today = today()
        return when (epochDay) {
            today -> "امروز"
            today - 1 -> "دیروز"
            else -> Jalali.WEEKDAY_NAMES[Jalali.weekdayIndex(epochDay)] + " " + date(epochDay, calendar)
        }
    }

    /** `۱۹ آذر، ۱۴:۰۵` style, with the year only when it is not this year. */
    fun dateTime(millis: Long, calendar: CalendarKind): String {
        val day = epochDayOf(millis)
        val label = when (day) {
            today() -> "امروز"
            today() - 1 -> "دیروز"
            else -> date(day, calendar)
        }
        return "$label، ساعت ${time(millis)}"
    }

    /** `۴۵ ثانیه`, `۲:۰۵`, `۱:۰۲:۰۵`. */
    fun duration(seconds: Long): String {
        if (seconds < 60) return PersianDigits.toPersian("$seconds ثانیه")
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val text = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        return PersianDigits.toPersian(text)
    }

    /** Phone number for display, Persian digits, kept left-to-right inside RTL text. */
    fun phone(normalized: String): String {
        if (normalized.isEmpty()) return "شمارهٔ ناشناس"
        return LRI + PersianDigits.toPersian(PhoneNumbers.display(normalized)) + PDI
    }

    /** Left-to-right isolate and its terminator, so `+98…` keeps its order inside Persian text. */
    private val LRI = Char(0x2066)
    private val PDI = Char(0x2069)
}
