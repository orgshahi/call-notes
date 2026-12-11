package ir.shahi.callnotes.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Full backup (JSON) of everything the app stores, and the rules for merging a backup into what
 * is already on the phone without creating duplicates. Pure Kotlin so the rules are unit-tested.
 */

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long,
    val persons: List<BackupPerson> = emptyList(),
    val calls: List<BackupCall> = emptyList(),
    val notes: List<BackupNote> = emptyList(),
    val callbacks: List<BackupCallback> = emptyList(),
    val settings: BackupSettings? = null,
) {
    companion object {
        const val FORMAT = "callmind-backup"
        const val VERSION = 1
    }
}

@Serializable
data class BackupPerson(
    val phone: String,
    val customName: String? = null,
    val jobTitle: String? = null,
    val company: String? = null,
    val tags: List<String> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BackupCall(
    /** Id inside the backup; notes and call-back items refer to it. */
    val id: Long,
    val phone: String,
    val rawNumber: String? = null,
    val direction: CallDirection,
    val startTime: Long,
    val durationSeconds: Long,
)

@Serializable
data class BackupNote(
    val callId: Long? = null,
    val phone: String,
    val text: String,
    val tags: List<String> = emptyList(),
    val followUpDate: Long? = null,
    val followUpDone: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BackupCallback(
    val phone: String,
    val missedCount: Int,
    val firstMissedAt: Long,
    val lastMissedAt: Long,
    val kind: CallbackKind,
    val lastCallId: Long? = null,
    val open: Boolean,
    val closedAt: Long? = null,
    val closeReason: CloseReason? = null,
)

/** Settings worth carrying to a new phone. Null fields keep the phone's current value. */
@Serializable
data class BackupSettings(
    val presetTags: List<String>? = null,
    val ignoredNumbers: List<String>? = null,
    val values: Map<String, String> = emptyMap(),
)

object BackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    /** Throws [IllegalArgumentException] when the text is not a CallMind backup. */
    fun decode(text: String): BackupFile {
        val file = runCatching { json.decodeFromString(BackupFile.serializer(), text) }
            .getOrElse { throw IllegalArgumentException("فایل پشتیبان معتبر نیست", it) }
        require(file.format == BackupFile.FORMAT) { "این فایل پشتیبان CallMind نیست" }
        require(file.version <= BackupFile.VERSION) { "این پشتیبان با نسخهٔ جدیدتری از اپ ساخته شده" }
        return file
    }

    /** Quick check before parsing: JSON backups start with '{', CSV files do not. */
    fun looksLikeJson(text: String): Boolean = text.trimStart('﻿', ' ', '\n', '\r', '\t').startsWith("{")
}

/**
 * Identity of records for merging: the same call, note or call-back item restored twice (or
 * already on the phone) is recognised and not added again.
 */
object BackupKeys {
    /** A call is the same call when the number and the start time (to the millisecond) match. */
    fun call(phone: String, startTime: Long) = "$phone@$startTime"

    /** A note is the same note when number, creation time and text match. */
    fun note(phone: String, createdAt: Long, text: String) = "$phone@$createdAt@${text.trim()}"

    /** CSV keeps times to the minute only. */
    fun noteToMinute(phone: String, createdAt: Long, text: String) =
        "$phone@${createdAt / 60_000}@${text.trim()}"

    fun callback(phone: String, firstMissedAt: Long) = "$phone@$firstMissedAt"
}

/** What the phone already holds, as keys. */
data class ExistingKeys(
    val calls: Map<String, Long>,
    val notes: Set<String>,
    val callbacks: Set<String>,
    val persons: Set<String>,
)

/** What a restore will add. Calls are listed so the caller can map backup ids to stored ids. */
data class MergePlan(
    val newPersons: List<BackupPerson>,
    /** Persons already present whose empty fields the backup can fill. */
    val personsToFill: List<BackupPerson>,
    val newCalls: List<BackupCall>,
    /** Backup call id -> id already stored on the phone. */
    val matchedCalls: Map<Long, Long>,
    val newNotes: List<BackupNote>,
    val newCallbacks: List<BackupCallback>,
) {
    val isEmpty: Boolean
        get() = newPersons.isEmpty() && personsToFill.isEmpty() && newCalls.isEmpty() &&
            newNotes.isEmpty() && newCallbacks.isEmpty()
}

object BackupMerge {
    fun plan(backup: BackupFile, existing: ExistingKeys): MergePlan {
        val newPersons = backup.persons.filter { it.phone !in existing.persons }.distinctBy { it.phone }
        val personsToFill = backup.persons.filter { it.phone in existing.persons }

        val matched = mutableMapOf<Long, Long>()
        val newCalls = mutableListOf<BackupCall>()
        val seenCalls = mutableSetOf<String>()
        for (c in backup.calls) {
            val key = BackupKeys.call(c.phone, c.startTime)
            val stored = existing.calls[key]
            when {
                stored != null -> matched[c.id] = stored
                seenCalls.add(key) -> newCalls += c
            }
        }

        val seenNotes = existing.notes.toMutableSet()
        val newNotes = backup.notes.filter { seenNotes.add(BackupKeys.note(it.phone, it.createdAt, it.text)) }

        val seenCallbacks = existing.callbacks.toMutableSet()
        val newCallbacks = backup.callbacks.filter { seenCallbacks.add(BackupKeys.callback(it.phone, it.firstMissedAt)) }

        return MergePlan(newPersons, personsToFill, newCalls, matched, newNotes, newCallbacks)
    }

    /** Keeps what the phone already has; the backup only fills empty fields. */
    fun fill(current: String?, fromBackup: String?): String? =
        current?.takeIf { it.isNotBlank() } ?: fromBackup?.takeIf { it.isNotBlank() }
}

/** Counts shown after a restore. */
data class RestoreSummary(val persons: Int = 0, val calls: Int = 0, val notes: Int = 0, val callbacks: Int = 0) {
    val total: Int get() = persons + calls + notes + callbacks
}
