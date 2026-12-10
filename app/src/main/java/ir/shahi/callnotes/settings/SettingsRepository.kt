package ir.shahi.callnotes.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setBatteryHintDismissed(dismissed: Boolean) {
        context.dataStore.edit { it[K.batteryHintDismissed] = dismissed }
    }
}
