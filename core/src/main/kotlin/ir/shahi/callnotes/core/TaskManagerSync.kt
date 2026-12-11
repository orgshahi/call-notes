package ir.shahi.callnotes.core

import kotlinx.serialization.Serializable
import java.security.MessageDigest

/**
 * One note with a follow-up, as the manual Task Manager link («اتصال دستی به Task Manager»)
 * sees it. Built from the database row; [sentHash] is the hash of the line the user last
 * confirmed as pasted («tmSentHash»), or null if it was never sent.
 */
data class TmNote(
    val noteId: Long,
    /** Name shown for the number (contact name, else the name given in the app), if any. */
    val name: String?,
    val company: String?,
    /** Note text; the follow-up task itself. */
    val text: String,
    /** Follow-up date as epoch day, or null when the note has no follow-up. */
    val followUpDay: Long?,
    val followUpDone: Boolean,
    /** Follow-up time as minutes after midnight, if the note has one. */
    val followUpMinute: Int? = null,
    val sentHash: String? = null,
)

/**
 * Builds the one line that represents a follow-up in Task Manager:
 *
 * `[CallMind id:n-1287] علی رضایی، نفت بهران | ارسال پیش‌فاکتور فایروال | تا ۱۴۰۵/۰۹/۲۵`
 *
 * The id never changes when the note is edited, so Task Manager can match a re-sent line to the
 * item it already has. Empty parts are dropped together with their separator.
 */
object TaskManagerLineBuilder {
    /** Task Manager splits pasted text into items at this marker. */
    const val MARKER = "[CallMind"

    fun id(noteId: Long): String = "n-$noteId"

    fun build(note: TmNote): String {
        val who = listOfNotNull(clean(note.name), clean(note.company)).joinToString("، ")
        val due = note.followUpDay?.let { day ->
            val date = Jalali.formatShort(Jalali.fromEpochDay(day))
            val time = note.followUpMinute?.let {
                " ساعت " + PersianDigits.toPersian("%02d:%02d".format(it / 60, it % 60))
            }.orEmpty()
            "تا $date$time"
        }
        val body = listOfNotNull(who.ifEmpty { null }, clean(note.text), due).joinToString(" | ")
        return "$MARKER id:${id(note.noteId)}] $body".trimEnd()
    }

    /** One line, no marker, single spaces; null when nothing is left. */
    fun clean(s: String?): String? {
        if (s == null) return null
        var t = s.replace(Regex("[\\r\\n\\u2028\\u2029]+"), " ")
        while (t.contains(MARKER, ignoreCase = true)) t = t.replace(MARKER, "", ignoreCase = true)
        return t.replace(Regex("\\s+"), " ").trim().ifEmpty { null }
    }
}

object TaskManagerHash {
    /** SHA-256 of the line, as lower-case hex. */
    fun of(line: String): String =
        MessageDigest.getInstance("SHA-256").digest(line.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** A line the user copied, waiting for «چسباندی؟ بله / نه». */
@Serializable
data class TmBatchItem(val noteId: Long, val hash: String)

@Serializable
data class TmPendingBatch(val items: List<TmBatchItem>, val createdAt: Long)

/** What «بله» writes for one note. */
data class TmSentMark(val noteId: Long, val hash: String, val sentAt: Long)

object TaskManagerSync {

    /** An open follow-up with some text: the only kind of note that goes to Task Manager. */
    fun isSendable(note: TmNote): Boolean =
        note.followUpDay != null && !note.followUpDone && TaskManagerLineBuilder.clean(note.text) != null

    /** Open follow-ups never confirmed as sent, or changed since the line last confirmed. */
    fun selectUnsent(notes: List<TmNote>): List<TmNote> = notes.filter { note ->
        isSendable(note) && (note.sentHash.isNullOrEmpty() ||
            note.sentHash != TaskManagerHash.of(TaskManagerLineBuilder.build(note)))
    }

    /** The text to copy (one line per note) and the batch that remembers exactly those lines. */
    fun prepare(notes: List<TmNote>, now: Long): Pair<String, TmPendingBatch> {
        val lines = notes.map { it.noteId to TaskManagerLineBuilder.build(it) }
        val text = lines.joinToString("\n") { it.second }
        val batch = TmPendingBatch(lines.map { (id, line) -> TmBatchItem(id, TaskManagerHash.of(line)) }, now)
        return text to batch
    }

    /**
     * «بله»: each note gets the hash of the line that was copied, not of its current text, so a
     * note edited between copying and confirming still counts as changed.
     */
    fun confirm(batch: TmPendingBatch, now: Long): List<TmSentMark> =
        batch.items.map { TmSentMark(it.noteId, it.hash, now) }
}
