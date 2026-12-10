package ir.shahi.callnotes.core

/** A date in the Solar Hijri (Jalali / Shamsi) calendar. [month] is 1..12. */
data class JalaliDate(val year: Int, val month: Int, val day: Int) {
    init {
        require(month in 1..12) { "month out of range: $month" }
        require(day in 1..31) { "day out of range: $day" }
    }
}

/** A date in the Gregorian calendar. [month] is 1..12. */
data class GregorianDate(val year: Int, val month: Int, val day: Int)

/**
 * Jalali <-> Gregorian conversion, ported from the `jalaali-js` algorithm
 * (Borkowski's arithmetic, valid for Jalali years -61..3177), plus Persian formatting.
 */
object Jalali {

    val MONTH_NAMES = listOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
    )

    val GREGORIAN_MONTH_NAMES = listOf(
        "ژانویه", "فوریه", "مارس", "آوریل", "مه", "ژوئن",
        "ژوئیه", "اوت", "سپتامبر", "اکتبر", "نوامبر", "دسامبر",
    )

    /** Saturday first, as in Iranian calendars. Index with [weekdayIndex]. */
    val WEEKDAY_NAMES = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

    private val BREAKS = intArrayOf(
        -61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210,
        1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178,
    )

    fun fromGregorian(year: Int, month: Int, day: Int): JalaliDate = fromJdn(gregorianToJdn(year, month, day))

    fun fromGregorian(date: GregorianDate): JalaliDate = fromGregorian(date.year, date.month, date.day)

    fun toGregorian(year: Int, month: Int, day: Int): GregorianDate = jdnToGregorian(jalaliToJdn(year, month, day))

    fun toGregorian(date: JalaliDate): GregorianDate = toGregorian(date.year, date.month, date.day)

    /** Days since 1970-01-01 (same as `java.time.LocalDate.toEpochDay`). */
    fun fromEpochDay(epochDay: Long): JalaliDate = fromJdn((epochDay + EPOCH_JDN).toInt())

    fun toEpochDay(date: JalaliDate): Long = jalaliToJdn(date.year, date.month, date.day).toLong() - EPOCH_JDN

    fun isLeapYear(year: Int): Boolean = jalCal(year).leap == 0

    fun monthLength(year: Int, month: Int): Int = when {
        month <= 6 -> 31
        month <= 11 -> 30
        isLeapYear(year) -> 30
        else -> 29
    }

    /** 0 = Saturday ... 6 = Friday. */
    fun weekdayIndex(epochDay: Long): Int {
        // 1970-01-01 was a Thursday (index 5 when Saturday = 0).
        return Math.floorMod(epochDay + 5, 7L).toInt()
    }

    /** `۱۹ آذر ۱۴۰۵` */
    fun formatLong(date: JalaliDate): String =
        PersianDigits.toPersian("${date.day} ${MONTH_NAMES[date.month - 1]} ${date.year}")

    /** `۱۴۰۵/۰۹/۱۹` */
    fun formatShort(date: JalaliDate): String = PersianDigits.toPersian(
        "%04d/%02d/%02d".format(date.year, date.month, date.day)
    )

    // ---- algorithm -------------------------------------------------------------------------

    /** JDN of 1970-01-01. */
    private const val EPOCH_JDN = 2440588L

    private class JalCal(val leap: Int, val gy: Int, val march: Int)

    private fun jalCal(jy: Int): JalCal {
        val bl = BREAKS.size
        val gy = jy + 621
        var leapJ = -14
        var jp = BREAKS[0]
        require(jy >= jp && jy < BREAKS[bl - 1]) { "Jalali year out of range: $jy" }
        var jump = 0
        for (i in 1 until bl) {
            val jm = BREAKS[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += (jump / 33) * 8 + (jump % 33) / 4
            jp = jm
        }
        var n = jy - jp
        leapJ += (n / 33) * 8 + ((n % 33) + 3) / 4
        if (jump % 33 == 4 && jump - n == 4) leapJ += 1
        val leapG = gy / 4 - ((gy / 100 + 1) * 3) / 4 - 150
        val march = 20 + leapJ - leapG
        if (jump - n < 6) n = n - jump + ((jump + 4) / 33) * 33
        var leap = (((n + 1) % 33) - 1) % 4
        if (leap == -1) leap = 4
        return JalCal(leap, gy, march)
    }

    private fun jalaliToJdn(jy: Int, jm: Int, jd: Int): Int {
        val r = jalCal(jy)
        return gregorianToJdn(r.gy, 3, r.march) + (jm - 1) * 31 - (jm / 7) * (jm - 7) + jd - 1
    }

    private fun fromJdn(jdn: Int): JalaliDate {
        val gy = jdnToGregorian(jdn).year
        var jy = gy - 621
        val r = jalCal(jy)
        val jdn1f = gregorianToJdn(gy, 3, r.march)
        var k = jdn - jdn1f
        if (k >= 0) {
            if (k <= 185) return JalaliDate(jy, 1 + k / 31, k % 31 + 1)
            k -= 186
        } else {
            jy -= 1
            k += 179
            if (r.leap == 1) k += 1
        }
        return JalaliDate(jy, 7 + k / 30, k % 30 + 1)
    }

    private fun gregorianToJdn(gy: Int, gm: Int, gd: Int): Int {
        var d = ((gy + (gm - 8) / 6 + 100100) * 1461) / 4 +
            (153 * ((gm + 9) % 12) + 2) / 5 +
            gd - 34840408
        d = d - ((gy + 100100 + (gm - 8) / 6) / 100 * 3) / 4 + 752
        return d
    }

    private fun jdnToGregorian(jdn: Int): GregorianDate {
        var j = 4 * jdn + 139361631
        j += ((4 * jdn + 183187720) / 146097 * 3) / 4 * 4 - 3908
        val i = ((j % 1461) / 4) * 5 + 308
        val gd = (i % 153) / 5 + 1
        val gm = (i / 153) % 12 + 1
        val gy = j / 1461 - 100100 + (8 - gm) / 6
        return GregorianDate(gy, gm, gd)
    }
}
