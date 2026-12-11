package ir.shahi.callnotes.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class BackupTest {

    private val tehran = ZoneId.of("Asia/Tehran")
    private val ali = "+989121234567"
    private val sara = "+989351112233"

    private fun sample() = BackupFile(
        exportedAt = 1_800_000_000_000,
        persons = listOf(
            BackupPerson(ali, customName = "علی رضایی", company = "نفت بهران", createdAt = 1, updatedAt = 2),
            BackupPerson(sara, jobTitle = "کارشناس خرید", createdAt = 1, updatedAt = 2),
        ),
        calls = listOf(
            BackupCall(10, ali, "09121234567", CallDirection.INCOMING, 1_000_000, 65),
            BackupCall(11, sara, null, CallDirection.MISSED, 2_000_000, 0),
        ),
        notes = listOf(
            BackupNote(10, ali, "ارسال پیش‌فاکتور", listOf("فروش"), followUpDate = 20_400, createdAt = 1_000_100, updatedAt = 1_000_100),
            BackupNote(null, sara, "یادداشت دستی, با \"ویرگول\"", createdAt = 3_000_000, updatedAt = 3_000_000),
        ),
        callbacks = listOf(BackupCallback(sara, 1, 2_000_000, 2_000_000, CallbackKind.MISSED, 11, open = true)),
        settings = BackupSettings(presetTags = listOf("فروش", "شخصی"), ignoredNumbers = listOf("+982188776655")),
    )

    @Test
    fun `json round trip keeps everything`() {
        val file = sample()
        assertEquals(file, BackupCodec.decode(BackupCodec.encode(file)))
    }

    @Test
    fun `json from other apps or newer versions is refused`() {
        val other = runCatching { BackupCodec.decode("""{"format":"something","version":1,"exportedAt":1}""") }
        assertTrue(other.isFailure)
        val newer = runCatching { BackupCodec.decode("""{"format":"callmind-backup","version":99,"exportedAt":1}""") }
        assertTrue(newer.isFailure)
        assertTrue(runCatching { BackupCodec.decode("not json") }.isFailure)
    }

    @Test
    fun `json and csv are told apart`() {
        assertTrue(BackupCodec.looksLikeJson("﻿  {\"format\":1}"))
        assertFalse(BackupCodec.looksLikeJson("﻿شماره,نام"))
    }

    @Test
    fun `restore on an empty phone adds everything`() {
        val plan = BackupMerge.plan(sample(), ExistingKeys(emptyMap(), emptySet(), emptySet(), emptySet()))
        assertEquals(2, plan.newPersons.size)
        assertEquals(2, plan.newCalls.size)
        assertEquals(2, plan.newNotes.size)
        assertEquals(1, plan.newCallbacks.size)
        assertTrue(plan.matchedCalls.isEmpty())
    }

    @Test
    fun `restoring the same backup twice adds nothing the second time`() {
        val file = sample()
        val existing = ExistingKeys(
            calls = file.calls.associate { BackupKeys.call(it.phone, it.startTime) to it.id + 100 },
            notes = file.notes.map { BackupKeys.note(it.phone, it.createdAt, it.text) }.toSet(),
            callbacks = file.callbacks.map { BackupKeys.callback(it.phone, it.firstMissedAt) }.toSet(),
            persons = file.persons.map { it.phone }.toSet(),
        )
        val plan = BackupMerge.plan(file, existing)
        assertTrue(plan.newPersons.isEmpty() && plan.newCalls.isEmpty() && plan.newNotes.isEmpty() && plan.newCallbacks.isEmpty())
        // Notes of the backup are re-attached to the calls already on the phone.
        assertEquals(mapOf(10L to 110L, 11L to 111L), plan.matchedCalls)
    }

    @Test
    fun `calls already imported from the call log are matched, not duplicated`() {
        // After reinstalling, the app re-imports the call log before the restore.
        val existing = ExistingKeys(mapOf(BackupKeys.call(ali, 1_000_000) to 7L), emptySet(), emptySet(), setOf(ali))
        val plan = BackupMerge.plan(sample(), existing)
        assertEquals(listOf(11L), plan.newCalls.map { it.id })
        assertEquals(mapOf(10L to 7L), plan.matchedCalls)
        assertEquals(listOf(sara), plan.newPersons.map { it.phone })
        assertEquals(listOf(ali), plan.personsToFill.map { it.phone })
    }

    @Test
    fun `duplicates inside one backup are added once`() {
        val dup = sample().let { it.copy(notes = it.notes + it.notes.first(), calls = it.calls + it.calls.first().copy(id = 99)) }
        val plan = BackupMerge.plan(dup, ExistingKeys(emptyMap(), emptySet(), emptySet(), emptySet()))
        assertEquals(2, plan.newNotes.size)
        assertEquals(2, plan.newCalls.size)
    }

    @Test
    fun `restore fills only empty fields`() {
        assertEquals("نام فعلی", BackupMerge.fill("نام فعلی", "نام پشتیبان"))
        assertEquals("نام پشتیبان", BackupMerge.fill("  ", "نام پشتیبان"))
        assertNull(BackupMerge.fill(null, ""))
    }

    // ---- CSV ---------------------------------------------------------------------------

    private val note = CsvNote(
        phone = ali,
        name = "علی رضایی",
        company = "نفت بهران",
        jobTitle = "مدیر خرید",
        createdAt = 1_765_400_000_000, // 2025-12-11 00:23 Tehran
        direction = CallDirection.INCOMING,
        durationSeconds = 95,
        text = "قیمت را پرسید، گفتم \"فردا\" خبر می‌دهم\nخط دوم",
        tags = listOf("فروش", "پیگیری"),
        followUpDate = 20_440,
        followUpDone = false,
    )

    @Test
    fun `csv round trip keeps the note, to the minute`() {
        val csv = NotesCsv.write(listOf(note), tehran)
        assertTrue(csv.startsWith("﻿"))
        val back = NotesCsv.parse(csv, tehran)
        assertEquals(0, back.skippedRows)
        val n = back.notes.single()
        assertEquals(note.copy(createdAt = note.createdAt / 60_000 * 60_000), n)
    }

    @Test
    fun `csv uses Shamsi dates`() {
        val csv = NotesCsv.write(listOf(note), tehran)
        // 2025-12-11 is 20 Azar 1404.
        assertTrue(csv, csv.contains("1404/09/20,00:23"))
    }

    @Test
    fun `csv read accepts Persian digits, other column orders and skips bad rows`() {
        val text = "متن یادداشت,شماره,تاریخ\n" +
            "سلام,۰۹۱۲۱۲۳۴۵۶۷,۱۴۰۵/۰۹/۲۰\n" +
            "بدون شماره,,1405/09/20\n" +
            "تاریخ غلط,09121234567,1405/13/01\n"
        val r = NotesCsv.parse(text, tehran)
        assertEquals(2, r.skippedRows)
        assertEquals(ali, r.notes.single().phone)
        assertEquals("سلام", r.notes.single().text)
    }

    @Test
    fun `csv without the required columns is refused`() {
        assertTrue(runCatching { NotesCsv.parse("نام,تاریخ\nعلی,1405/01/01\n", tehran) }.isFailure)
    }

    @Test
    fun `jalali dates are validated`() {
        assertEquals(JalaliDate(1403, 12, 30), NotesCsv.parseJalali("1403/12/30")) // leap year
        assertNull(NotesCsv.parseJalali("1404/12/30"))
        assertEquals(JalaliDate(1405, 1, 5), NotesCsv.parseJalali("۱۴۰۵-۰۱-۰۵"))
    }
}
