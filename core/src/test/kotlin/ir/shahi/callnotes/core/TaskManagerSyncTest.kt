package ir.shahi.callnotes.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskManagerSyncTest {

    private val azar25 = Jalali.toEpochDay(JalaliDate(1405, 9, 25))

    private fun note(
        id: Long = 1287,
        name: String? = "علی رضایی",
        company: String? = "نفت بهران",
        text: String = "ارسال پیش‌فاکتور فایروال",
        day: Long? = azar25,
        done: Boolean = false,
        minute: Int? = null,
        sentHash: String? = null,
    ) = TmNote(id, name, company, text, day, done, minute, sentHash)

    private fun hashOf(n: TmNote) = TaskManagerHash.of(TaskManagerLineBuilder.build(n))

    // ---- TaskManagerLineBuilder ----------------------------------------------------------

    @Test
    fun `full line matches the agreed format`() {
        assertEquals(
            "[CallMind id:n-1287] علی رضایی، نفت بهران | ارسال پیش‌فاکتور فایروال | تا ۱۴۰۵/۰۹/۲۵",
            TaskManagerLineBuilder.build(note()),
        )
    }

    @Test
    fun `without company`() {
        assertEquals(
            "[CallMind id:n-1287] علی رضایی | ارسال پیش‌فاکتور فایروال | تا ۱۴۰۵/۰۹/۲۵",
            TaskManagerLineBuilder.build(note(company = null)),
        )
        assertEquals(
            "[CallMind id:n-1287] علی رضایی | ارسال پیش‌فاکتور فایروال | تا ۱۴۰۵/۰۹/۲۵",
            TaskManagerLineBuilder.build(note(company = "  ")),
        )
    }

    @Test
    fun `without date`() {
        assertEquals(
            "[CallMind id:n-1287] علی رضایی، نفت بهران | ارسال پیش‌فاکتور فایروال",
            TaskManagerLineBuilder.build(note(day = null)),
        )
    }

    @Test
    fun `without name only the company remains`() {
        assertEquals(
            "[CallMind id:n-7] نفت بهران | تماس | تا ۱۴۰۵/۰۹/۲۵",
            TaskManagerLineBuilder.build(note(id = 7, name = null, text = "تماس")),
        )
    }

    @Test
    fun `with time`() {
        assertEquals(
            "[CallMind id:n-1287] علی رضایی، نفت بهران | ارسال پیش‌فاکتور فایروال | تا ۱۴۰۵/۰۹/۲۵ ساعت ۰۹:۰۵",
            TaskManagerLineBuilder.build(note(minute = 9 * 60 + 5)),
        )
    }

    @Test
    fun `multi-line text becomes one line`() {
        val line = TaskManagerLineBuilder.build(note(text = "ارسال پیش‌فاکتور\r\n\nفایروال  و\tسوییچ\n"))
        assertEquals("[CallMind id:n-1287] علی رضایی، نفت بهران | ارسال پیش‌فاکتور فایروال و سوییچ | تا ۱۴۰۵/۰۹/۲۵", line)
        assertFalse(line.contains('\n'))
    }

    @Test
    fun `marker inside the text is removed`() {
        val line = TaskManagerLineBuilder.build(note(text = "قبلی [CallMind id:n-5] را ببین و [callmind دوباره"))
        assertEquals("[CallMind id:n-1287] علی رضایی، نفت بهران | قبلی id:n-5] را ببین و دوباره | تا ۱۴۰۵/۰۹/۲۵", line)
        assertEquals(1, Regex("\\[CallMind", RegexOption.IGNORE_CASE).findAll(line).count())
        // A marker split by removal («[Call[CallMindMind») must not survive either.
        assertEquals("x", TaskManagerLineBuilder.clean("[Call[CallMindMind x"))
    }

    // ---- selectUnsent ---------------------------------------------------------------------

    @Test
    fun `new follow-up is selected`() {
        assertEquals(listOf(1287L), TaskManagerSync.selectUnsent(listOf(note())).map { it.noteId })
    }

    @Test
    fun `sent and unchanged is not selected`() {
        val n = note()
        assertTrue(TaskManagerSync.selectUnsent(listOf(n.copy(sentHash = hashOf(n)))).isEmpty())
    }

    @Test
    fun `sent then text or date changed is selected again`() {
        val sent = note().let { it.copy(sentHash = hashOf(it)) }
        assertEquals(1, TaskManagerSync.selectUnsent(listOf(sent.copy(text = "ارسال پیش‌فاکتور جدید"))).size)
        assertEquals(1, TaskManagerSync.selectUnsent(listOf(sent.copy(followUpDay = azar25 + 3))).size)
    }

    @Test
    fun `closed follow-up is never selected`() {
        assertTrue(TaskManagerSync.selectUnsent(listOf(note(done = true))).isEmpty())
        val sent = note().let { it.copy(sentHash = hashOf(it)) }
        assertTrue(TaskManagerSync.selectUnsent(listOf(sent.copy(followUpDone = true, text = "تغییر"))).isEmpty())
    }

    @Test
    fun `note without follow-up or text is not selected`() {
        assertTrue(TaskManagerSync.selectUnsent(listOf(note(day = null))).isEmpty())
        assertTrue(TaskManagerSync.selectUnsent(listOf(note(text = " \n "))).isEmpty())
        assertTrue(TaskManagerSync.selectUnsent(listOf(note(text = "[CallMind"))).isEmpty())
    }

    // ---- batch and confirmation ------------------------------------------------------------

    @Test
    fun `prepare joins lines with newline and remembers each hash`() {
        val a = note(id = 1)
        val b = note(id = 2, name = "مریم", company = null, text = "تماس دوباره")
        val (text, batch) = TaskManagerSync.prepare(listOf(a, b), now = 100)
        assertEquals(TaskManagerLineBuilder.build(a) + "\n" + TaskManagerLineBuilder.build(b), text)
        assertEquals(listOf(TmBatchItem(1, hashOf(a)), TmBatchItem(2, hashOf(b))), batch.items)
        assertEquals(100, batch.createdAt)
    }

    @Test
    fun `confirm marks the copied lines as sent`() {
        val n = note()
        val (_, batch) = TaskManagerSync.prepare(listOf(n), now = 100)
        val marks = TaskManagerSync.confirm(batch, now = 200)
        assertEquals(listOf(TmSentMark(1287, hashOf(n), 200)), marks)
        assertTrue(TaskManagerSync.selectUnsent(listOf(n.copy(sentHash = marks[0].hash))).isEmpty())
    }

    @Test
    fun `edit after copy and before yes stays changed`() {
        val n = note()
        val (_, batch) = TaskManagerSync.prepare(listOf(n), now = 100)
        val edited = n.copy(text = "ارسال پیش‌فاکتور اصلاح‌شده")
        val mark = TaskManagerSync.confirm(batch, now = 200).single()
        val afterYes = edited.copy(sentHash = mark.hash)
        assertEquals(listOf(afterYes), TaskManagerSync.selectUnsent(listOf(afterYes)))
    }

    @Test
    fun `hash is stable sha-256 hex`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            TaskManagerHash.of("abc"),
        )
    }
}
