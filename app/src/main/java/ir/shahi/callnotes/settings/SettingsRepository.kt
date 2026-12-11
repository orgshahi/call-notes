package ir.shahi.callnotes.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ir.shahi.callnotes.core.BackupSettings
import ir.shahi.callnotes.core.CallbackRules
import ir.shahi.callnotes.core.NotifyRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class CalendarKind { SHAMSI, GREGORIAN }

enum class ReminderTarget { APP_ONLY, TASK_MANAGER_ONLY, BOTH }

/** Every user-configurable behaviour from the spec's settings table, with the spec's defaults. */
data class AppSettings(
    val notifyIncoming: Boolean = true,
    val notifyOutgoing: Boolean = true,
    val notifyMissed: Boolean = false,
    val minDurationSeconds: Int = 10,
    val ignoredNumbers: Set<String> = emptySet(),
    val unknownOnly: Boolean = false,
    val presetTags: List<String> = DEFAULT_TAGS,
    /** BCP-47 tag for dictation: "fa-IR" or "en-US". */
    val dictationLanguage: String = "fa-IR",
    val calendar: CalendarKind = CalendarKind.SHAMSI,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val reminderTarget: ReminderTarget = ReminderTarget.BOTH,
    val taskManagerUrl: String = "",
    val followUpTemplate: String = DEFAULT_TEMPLATE,
    val batteryHintDismissed: Boolean = false,
    /** «باید زنگ بزنم»: unanswered calls go on the list. */
    val callbackMissed: Boolean = true,
    /** «باید زنگ بزنم»: unanswered waiting calls (during another call) go on the list. */
    val callbackWaiting: Boolean = true,
    val callbackSummaryHour: Int = 18,
    val callbackSummaryMinute: Int = 0,
    /** Unanswered calls before this time (epoch millis) are history; 0 = not set yet. */
    val callbackSinceMillis: Long = 0,
    /** «گزارش هفته» notification. Day 0 = Saturday … 5 = Thursday … 6 = Friday. */
    val weeklyReportEnabled: Boolean = true,
    val weeklyReportDay: Int = 5,
    val weeklyReportHour: Int = 20,
    val weeklyReportMinute: Int = 0,
    /** App lock with fingerprint or the phone's screen lock. */
    val lockEnabled: Boolean = false,
    /** Card with what is known about the caller, on incoming and outgoing calls. */
    val callerCardEnabled: Boolean = true,
    /** After a call: a floating quick-note window instead of the notification (needs overlay permission). */
    val floatingAfterCall: Boolean = false,
    /** Day (epoch day) the follow-up reminder last ran, so it never notifies twice a day. */
    val lastFollowUpReminderDay: Long = -1,
) {
    val notifyRules: NotifyRules
        get() = NotifyRules(
            incoming = notifyIncoming,
            outgoing = notifyOutgoing,
            missed = notifyMissed,
            minDurationSeconds = minDurationSeconds,
            ignoredNumbers = ignoredNumbers,
            unknownOnly = unknownOnly,
        )

    fun callbackRules(sinceMillis: Long): CallbackRules = CallbackRules(
        missedEnabled = callbackMissed,
        waitingEnabled = callbackWaiting,
        ignoredNumbers = ignoredNumbers,
        sinceMillis = sinceMillis,
    )

    companion object {
        val DEFAULT_TAGS = listOf("فروش", "پشتیبانی", "شخصی", "پیگیری")
        const val DEFAULT_TEMPLATE = "پیگیری تماس با {نام} ({شرکت}): {متن} — تا {تاریخ}"
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object K {
        val notifyIncoming = booleanPreferencesKey("notify_incoming")
        val notifyOutgoing = booleanPreferencesKey("notify_outgoing")
        val notifyMissed = booleanPreferencesKey("notify_missed")
        val minDuration = intPreferencesKey("min_duration_seconds")
        val ignored = stringSetPreferencesKey("ignored_numbers")
        val unknownOnly = booleanPreferencesKey("unknown_only")
        val tags = stringPreferencesKey("preset_tags")
        val dictationLanguage = stringPreferencesKey("dictation_language")
        val calendar = stringPreferencesKey("calendar")
        val reminderHour = intPreferencesKey("reminder_hour")
        val reminderMinute = intPreferencesKey("reminder_minute")
        val reminderTarget = stringPreferencesKey("reminder_target")
        val taskManagerUrl = stringPreferencesKey("task_manager_url")
        val template = stringPreferencesKey("follow_up_template")
        val batteryHintDismissed = booleanPreferencesKey("battery_hint_dismissed")
        val callbackMissed = booleanPreferencesKey("callback_missed")
        val callbackWaiting = booleanPreferencesKey("callback_waiting")
        val callbackHour = intPreferencesKey("callback_summary_hour")
        val callbackMinute = intPreferencesKey("callback_summary_minute")
        val callbackSince = longPreferencesKey("callback_since")
        val weeklyEnabled = booleanPreferencesKey("weekly_report_enabled")
        val weeklyDay = intPreferencesKey("weekly_report_day")
        val weeklyHour = intPreferencesKey("weekly_report_hour")
        val weeklyMinute = intPreferencesKey("weekly_report_minute")
        val lockEnabled = booleanPreferencesKey("lock_enabled")
        val callerCard = booleanPreferencesKey("caller_card")
        val floatingAfterCall = booleanPreferencesKey("floating_after_call")
        val lastFollowUpReminderDay = longPreferencesKey("last_followup_reminder_day")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            notifyIncoming = p[K.notifyIncoming] ?: d.notifyIncoming,
            notifyOutgoing = p[K.notifyOutgoing] ?: d.notifyOutgoing,
            notifyMissed = p[K.notifyMissed] ?: d.notifyMissed,
            minDurationSeconds = p[K.minDuration] ?: d.minDurationSeconds,
            ignoredNumbers = p[K.ignored] ?: d.ignoredNumbers,
            unknownOnly = p[K.unknownOnly] ?: d.unknownOnly,
            presetTags = p[K.tags]?.split('\n')?.filter { it.isNotBlank() } ?: d.presetTags,
            dictationLanguage = p[K.dictationLanguage] ?: d.dictationLanguage,
            calendar = p[K.calendar]?.let { runCatching { CalendarKind.valueOf(it) }.getOrNull() } ?: d.calendar,
            reminderHour = p[K.reminderHour] ?: d.reminderHour,
            reminderMinute = p[K.reminderMinute] ?: d.reminderMinute,
            reminderTarget = p[K.reminderTarget]?.let { runCatching { ReminderTarget.valueOf(it) }.getOrNull() }
                ?: d.reminderTarget,
            taskManagerUrl = p[K.taskManagerUrl] ?: d.taskManagerUrl,
            followUpTemplate = p[K.template] ?: d.followUpTemplate,
            batteryHintDismissed = p[K.batteryHintDismissed] ?: d.batteryHintDismissed,
            callbackMissed = p[K.callbackMissed] ?: d.callbackMissed,
            callbackWaiting = p[K.callbackWaiting] ?: d.callbackWaiting,
            callbackSummaryHour = p[K.callbackHour] ?: d.callbackSummaryHour,
            callbackSummaryMinute = p[K.callbackMinute] ?: d.callbackSummaryMinute,
            callbackSinceMillis = p[K.callbackSince] ?: d.callbackSinceMillis,
            weeklyReportEnabled = p[K.weeklyEnabled] ?: d.weeklyReportEnabled,
            weeklyReportDay = p[K.weeklyDay] ?: d.weeklyReportDay,
            weeklyReportHour = p[K.weeklyHour] ?: d.weeklyReportHour,
            weeklyReportMinute = p[K.weeklyMinute] ?: d.weeklyReportMinute,
            lockEnabled = p[K.lockEnabled] ?: d.lockEnabled,
            callerCardEnabled = p[K.callerCard] ?: d.callerCardEnabled,
            floatingAfterCall = p[K.floatingAfterCall] ?: d.floatingAfterCall,
            lastFollowUpReminderDay = p[K.lastFollowUpReminderDay] ?: d.lastFollowUpReminderDay,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setBatteryHintDismissed(dismissed: Boolean) {
        context.dataStore.edit { it[K.batteryHintDismissed] = dismissed }
    }

    suspend fun setNotifyIncoming(v: Boolean) = context.dataStore.edit { it[K.notifyIncoming] = v }
    suspend fun setNotifyOutgoing(v: Boolean) = context.dataStore.edit { it[K.notifyOutgoing] = v }
    suspend fun setNotifyMissed(v: Boolean) = context.dataStore.edit { it[K.notifyMissed] = v }
    suspend fun setMinDuration(seconds: Int) =
        context.dataStore.edit { it[K.minDuration] = seconds.coerceIn(0, 120) }
    suspend fun setUnknownOnly(v: Boolean) = context.dataStore.edit { it[K.unknownOnly] = v }
    suspend fun setCallbackMissed(v: Boolean) = context.dataStore.edit { it[K.callbackMissed] = v }
    suspend fun setCallbackWaiting(v: Boolean) = context.dataStore.edit { it[K.callbackWaiting] = v }

    suspend fun setCallbackSummaryTime(hour: Int, minute: Int) = context.dataStore.edit {
        it[K.callbackHour] = hour.coerceIn(0, 23)
        it[K.callbackMinute] = minute.coerceIn(0, 59)
    }

    suspend fun setPresetTags(tags: List<String>) = context.dataStore.edit {
        it[K.tags] = tags.map { t -> t.trim() }.filter { t -> t.isNotEmpty() }.distinct().joinToString("\n")
    }
    suspend fun setDictationLanguage(tag: String) = context.dataStore.edit { it[K.dictationLanguage] = tag }
    suspend fun setCalendar(v: CalendarKind) = context.dataStore.edit { it[K.calendar] = v.name }
    suspend fun setReminderTime(hour: Int, minute: Int) = context.dataStore.edit {
        it[K.reminderHour] = hour.coerceIn(0, 23)
        it[K.reminderMinute] = minute.coerceIn(0, 59)
    }
    suspend fun setReminderTarget(v: ReminderTarget) = context.dataStore.edit { it[K.reminderTarget] = v.name }
    suspend fun setTaskManagerUrl(v: String) = context.dataStore.edit { it[K.taskManagerUrl] = v.trim() }
    suspend fun setFollowUpTemplate(v: String) = context.dataStore.edit {
        it[K.template] = v.ifBlank { AppSettings.DEFAULT_TEMPLATE }
    }
    suspend fun setWeeklyReport(enabled: Boolean, day: Int, hour: Int, minute: Int) = context.dataStore.edit {
        it[K.weeklyEnabled] = enabled
        it[K.weeklyDay] = day.coerceIn(0, 6)
        it[K.weeklyHour] = hour.coerceIn(0, 23)
        it[K.weeklyMinute] = minute.coerceIn(0, 59)
    }
    suspend fun setLockEnabled(v: Boolean) = context.dataStore.edit { it[K.lockEnabled] = v }
    suspend fun setCallerCard(v: Boolean) = context.dataStore.edit { it[K.callerCard] = v }
    suspend fun setFloatingAfterCall(v: Boolean) = context.dataStore.edit { it[K.floatingAfterCall] = v }

    /** Marks [day] as reminded. Returns false if it already was (another run got there first). */
    suspend fun claimFollowUpReminderDay(day: Long): Boolean {
        var claimed = false
        context.dataStore.edit {
            if ((it[K.lastFollowUpReminderDay] ?: -1L) < day) {
                it[K.lastFollowUpReminderDay] = day
                claimed = true
            }
        }
        return claimed
    }

    suspend fun addIgnoredNumber(normalized: String) = context.dataStore.edit {
        if (normalized.isNotEmpty()) it[K.ignored] = (it[K.ignored] ?: emptySet()) + normalized
    }

    suspend fun removeIgnoredNumber(normalized: String) = context.dataStore.edit {
        it[K.ignored] = (it[K.ignored] ?: emptySet()) - normalized
    }

    /** Settings for a backup: every stored value, typed, except per-install state. */
    suspend fun exportForBackup(): BackupSettings {
        val prefs = context.dataStore.data.first().asMap()
        val values = buildMap {
            for ((key, value) in prefs) {
                if (key.name in NOT_BACKED_UP || key.name == K.tags.name || key.name == K.ignored.name) continue
                when (value) {
                    is Boolean -> put(key.name, "b:$value")
                    is Int -> put(key.name, "i:$value")
                    is Long -> put(key.name, "l:$value")
                    is String -> put(key.name, "s:$value")
                }
            }
        }
        val s = current()
        return BackupSettings(presetTags = s.presetTags, ignoredNumbers = s.ignoredNumbers.toList(), values = values)
    }

    /** Restores backed-up settings. Tag and ignored-number lists are merged, other values replaced. */
    suspend fun importFromBackup(b: BackupSettings) = context.dataStore.edit { p ->
        b.presetTags?.let { tags ->
            val current = p[K.tags]?.split('\n')?.filter { it.isNotBlank() } ?: AppSettings.DEFAULT_TAGS
            p[K.tags] = (current + tags).distinct().joinToString("\n")
        }
        b.ignoredNumbers?.let { p[K.ignored] = (p[K.ignored] ?: emptySet()) + it }
        for ((name, encoded) in b.values) {
            if (name in NOT_BACKED_UP) continue
            val v = encoded.drop(2)
            when (encoded.take(2)) {
                "b:" -> v.toBooleanStrictOrNull()?.let { p[booleanPreferencesKey(name)] = it }
                "i:" -> v.toIntOrNull()?.let { p[intPreferencesKey(name)] = it }
                "l:" -> v.toLongOrNull()?.let { p[longPreferencesKey(name)] = it }
                "s:" -> p[stringPreferencesKey(name)] = v
            }
        }
    }

    /**
     * Start of the call-back list's history: set on first use to 24 hours earlier, so installing
     * or updating the app does not fill the list with old missed calls.
     */
    suspend fun callbackSince(now: Long): Long {
        current().callbackSinceMillis.takeIf { it > 0 }?.let { return it }
        val since = now - 24L * 60 * 60 * 1000
        context.dataStore.edit { if ((it[K.callbackSince] ?: 0L) == 0L) it[K.callbackSince] = since }
        return current().callbackSinceMillis
    }

    private companion object {
        /** Per-install state that must not travel to another phone or install. */
        val NOT_BACKED_UP = setOf("callback_since", "battery_hint_dismissed", "last_followup_reminder_day")
    }
}
