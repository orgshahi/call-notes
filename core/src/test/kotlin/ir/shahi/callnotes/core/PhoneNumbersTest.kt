package ir.shahi.callnotes.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {

    private val canonical = "+989121234567"

    @Test
    fun `all common forms of an Iranian mobile become one key`() {
        listOf(
            "09121234567",
            "+989121234567",
            "00989121234567",
            "989121234567",
            "9121234567",
            "+98 912 123 4567",
            "0912-123-4567",
            "(0912) 123 45 67",
            "+98 (0) 912 123 4567",
            "+9809121234567",
            " 09121234567 ",
        ).forEach { assertEquals("input: $it", canonical, PhoneNumbers.normalize(it)) }
    }

    @Test
    fun `Persian and Arabic digits are accepted`() {
        assertEquals(canonical, PhoneNumbers.normalize("۰۹۱۲۱۲۳۴۵۶۷"))
        assertEquals(canonical, PhoneNumbers.normalize("+۹۸۹۱۲۱۲۳۴۵۶۷"))
        assertEquals(canonical, PhoneNumbers.normalize("٠٩١٢١٢٣٤٥٦٧"))
    }

    @Test
    fun `Iranian landline with area code is normalized`() {
        assertEquals("+982188776655", PhoneNumbers.normalize("02188776655"))
        assertEquals("+982188776655", PhoneNumbers.normalize("+98 21 8877 6655"))
        assertEquals("+982188776655", PhoneNumbers.normalize("00982188776655"))
    }

    @Test
    fun `short local numbers and service codes stay as they are`() {
        assertEquals("88776655", PhoneNumbers.normalize("8877 6655"))
        assertEquals("110", PhoneNumbers.normalize("110"))
        assertEquals("*141#", PhoneNumbers.normalize("*141#"))
    }

    @Test
    fun `foreign numbers keep their country code`() {
        assertEquals("+14155552671", PhoneNumbers.normalize("+1 (415) 555-2671"))
        assertEquals("+4915112345678", PhoneNumbers.normalize("004915112345678"))
    }

    @Test
    fun `hidden and private numbers become empty`() {
        assertEquals("", PhoneNumbers.normalize(null))
        assertEquals("", PhoneNumbers.normalize(""))
        assertEquals("", PhoneNumbers.normalize("-1"))
        assertEquals("", PhoneNumbers.normalize("-2"))
        assertEquals("", PhoneNumbers.normalize("  "))
    }

    @Test
    fun `display shows local Iranian form`() {
        assertEquals("0912 123 4567", PhoneNumbers.display(canonical))
        assertEquals("021 8877 6655", PhoneNumbers.display("+982188776655"))
        assertEquals("+14155552671", PhoneNumbers.display("+14155552671"))
        assertEquals("", PhoneNumbers.display(""))
    }

    @Test
    fun `isIranian recognizes only canonical Iranian numbers`() {
        assertTrue(PhoneNumbers.isIranian(canonical))
        assertFalse(PhoneNumbers.isIranian("+14155552671"))
        assertFalse(PhoneNumbers.isIranian("88776655"))
    }

    @Test
    fun `search key finds a number with or without +98`() {
        val stored = canonical
        listOf("09121234567", "+989121234567", "۰۹۱۲۱۲۳۴۵۶۷", "0912", "912123", "+98912", "4567")
            .forEach { q ->
                val key = PhoneNumbers.searchKey(q)!!
                assertTrue("query $q -> $key", stored.contains(key))
            }
    }

    @Test
    fun `search key is null for text without digits`() {
        assertNull(PhoneNumbers.searchKey("علی"))
        assertNull(PhoneNumbers.searchKey(""))
    }
}
