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
    fun `follow-up status`() {
        assertEquals(FollowUpStatus.OVERDUE, FollowUps.status(9, false, 10))
        assertEquals(FollowUpStatus.TODAY, FollowUps.status(10, false, 10))
        assertEquals(FollowUpStatus.UPCOMING, FollowUps.status(11, false, 10))
        assertEquals(FollowUpStatus.DONE, FollowUps.status(9, true, 10))
    }
}
