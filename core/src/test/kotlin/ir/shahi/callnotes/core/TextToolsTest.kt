package ir.shahi.callnotes.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {

    @Test
    fun `arabic and persian spellings match`() {
        assertTrue(SearchText.matches("شركت علي", "شرکت علی"))
        assertTrue(SearchText.matches("پیش‌فاکتور", "پیش فاکتور"))
        assertTrue(SearchText.matches("مـدیـر", "مدیر"))
        assertTrue(SearchText.matches("Order 123", "order ۱۲۳"))
        assertFalse(SearchText.matches(null, "x"))
        assertFalse(SearchText.matches("متن", "  "))
    }

    @Test
    fun `task manager sentence from the default template`() {
        val s = TaskManagerSentence.build(
            "پیگیری تماس با {نام} ({شرکت}): {متن} — تا {تاریخ}",
            "علی رضایی", "نفت بهران", "ارسال پیش‌فاکتور\nجزئیات بیشتر", "۲۵ آذر",
        )
        assertEquals("پیگیری تماس با علی رضایی (نفت بهران): ارسال پیش‌فاکتور — تا ۲۵ آذر", s)
    }

    @Test
    fun `empty company removes its brackets`() {
        val s = TaskManagerSentence.build("پیگیری تماس با {نام} ({شرکت}): {متن} — تا {تاریخ}", "علی", null, "", "فردا")
        assertEquals("پیگیری تماس با علی: پیگیری — تا فردا", s)
        val t = TaskManagerSentence.build("{نام}، {شرکت} - {متن}", "علی", " ", "تماس", "x")
        assertEquals("علی - تماس", t)
    }

    @Test
    fun `follow-up status`() {
        assertEquals(FollowUpStatus.OVERDUE, FollowUps.status(9, false, 10))
        assertEquals(FollowUpStatus.TODAY, FollowUps.status(10, false, 10))
        assertEquals(FollowUpStatus.UPCOMING, FollowUps.status(11, false, 10))
        assertEquals(FollowUpStatus.DONE, FollowUps.status(9, true, 10))
    }
}
