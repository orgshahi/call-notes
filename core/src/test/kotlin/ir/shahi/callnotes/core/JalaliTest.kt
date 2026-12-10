package ir.shahi.callnotes.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class JalaliTest {

    @Test
    fun `known Nowruz dates`() {
        assertEquals(JalaliDate(1396, 1, 1), Jalali.fromGregorian(2017, 3, 21))
        assertEquals(JalaliDate(1402, 1, 1), Jalali.fromGregorian(2023, 3, 21))
        assertEquals(JalaliDate(1403, 1, 1), Jalali.fromGregorian(2024, 3, 20))
        assertEquals(JalaliDate(1404, 1, 1), Jalali.fromGregorian(2025, 3, 21))
        assertEquals(JalaliDate(1405, 1, 1), Jalali.fromGregorian(2026, 3, 21))
    }

    @Test
    fun `known historical and recent dates`() {
        assertEquals(JalaliDate(1357, 11, 22), Jalali.fromGregorian(1979, 2, 11))
        assertEquals(JalaliDate(1348, 10, 11), Jalali.fromGregorian(1970, 1, 1))
        assertEquals(JalaliDate(1405, 9, 19), Jalali.fromGregorian(2026, 12, 10))
        assertEquals(JalaliDate(1403, 10, 11), Jalali.fromGregorian(2024, 12, 31))
    }

    @Test
    fun `Jalali to Gregorian`() {
        assertEquals(GregorianDate(2026, 12, 10), Jalali.toGregorian(1405, 9, 19))
        assertEquals(GregorianDate(2024, 3, 20), Jalali.toGregorian(1403, 1, 1))
        assertEquals(GregorianDate(1979, 2, 11), Jalali.toGregorian(1357, 11, 22))
    }

    @Test
    fun `leap years have Esfand 30`() {
        assertTrue(Jalali.isLeapYear(1399))
        assertTrue(Jalali.isLeapYear(1403))
        assertFalse(Jalali.isLeapYear(1400))
        assertFalse(Jalali.isLeapYear(1404))
        assertEquals(30, Jalali.monthLength(1403, 12))
        assertEquals(29, Jalali.monthLength(1404, 12))
        assertEquals(JalaliDate(1399, 12, 30), Jalali.fromGregorian(2021, 3, 20))
        assertEquals(JalaliDate(1403, 12, 30), Jalali.fromGregorian(2025, 3, 20))
    }

    @Test
    fun `round trip over sixty years matches java time day by day`() {
        var day = LocalDate.of(1990, 1, 1)
        var expected = Jalali.fromEpochDay(day.toEpochDay())
        val end = LocalDate.of(2050, 12, 31)
        while (!day.isAfter(end)) {
            val j = Jalali.fromGregorian(day.year, day.monthValue, day.dayOfMonth)
            assertEquals("day $day", expected, j)
            assertEquals(day.toEpochDay(), Jalali.toEpochDay(j))
            val g = Jalali.toGregorian(j)
            assertEquals(GregorianDate(day.year, day.monthValue, day.dayOfMonth), g)
            assertTrue(j.day <= Jalali.monthLength(j.year, j.month))

            // Next day must be the next Jalali day.
            day = day.plusDays(1)
            expected = if (j.day < Jalali.monthLength(j.year, j.month)) {
                j.copy(day = j.day + 1)
            } else if (j.month < 12) {
                JalaliDate(j.year, j.month + 1, 1)
            } else {
                JalaliDate(j.year + 1, 1, 1)
            }
        }
    }

    @Test
    fun `weekday index starts on Saturday`() {
        // 2026-12-10 is a Thursday.
        val idx = Jalali.weekdayIndex(LocalDate.of(2026, 12, 10).toEpochDay())
        assertEquals("پنجشنبه", Jalali.WEEKDAY_NAMES[idx])
        assertEquals("شنبه", Jalali.WEEKDAY_NAMES[Jalali.weekdayIndex(LocalDate.of(2026, 12, 12).toEpochDay())])
    }

    @Test
    fun `formatting uses Persian digits and month names`() {
        assertEquals("۱۹ آذر ۱۴۰۵", Jalali.formatLong(JalaliDate(1405, 9, 19)))
        assertEquals("۱۴۰۵/۰۱/۰۵", Jalali.formatShort(JalaliDate(1405, 1, 5)))
    }

    @Test
    fun `digit conversion`() {
        assertEquals("۰۹۱۲", PersianDigits.toPersian("0912"))
        assertEquals("0912", PersianDigits.toLatin("۰۹۱۲"))
        assertEquals("0912", PersianDigits.toLatin("٠٩١٢"))
        assertEquals("ساعت ۱۴:۳۰", PersianDigits.toPersian("ساعت 14:30"))
    }
}
