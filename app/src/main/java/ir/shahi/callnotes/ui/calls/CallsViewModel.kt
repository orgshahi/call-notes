package ir.shahi.callnotes.ui.calls

import ir.shahi.callnotes.phone.TaskManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.CatchUpSource
import ir.shahi.callnotes.data.CallRepository
import ir.shahi.callnotes.data.CallRow
import ir.shahi.callnotes.data.NoteRow
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.settings.SettingsRepository
import ir.shahi.callnotes.telephony.CallCatchUp
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface TimelineItem {
    val time: Long
    val key: String

    data class Call(val row: CallRow) : TimelineItem {
        override val time get() = row.startTime
        override val key get() = "c${row.id}"
    }

    data class ManualNote(val row: NoteRow) : TimelineItem {
        override val time get() = row.createdAt
        override val key get() = "n${row.id}"
    }
}

data class DayGroup(val epochDay: Long, val items: List<TimelineItem>)

data class CallsUiState(
    val groups: List<DayGroup> = emptyList(),
    val onlyWithoutNotes: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val loaded: Boolean = false,
    /** Open items on the «باید زنگ بزنم» list. */
    val openCallbacks: Int = 0,
)

class CallsViewModel(
    private val repository: CallRepository,
    private val settingsRepository: SettingsRepository,
    private val catchUp: CallCatchUp,
) : ViewModel() {

    private val onlyWithoutNotes = MutableStateFlow(false)

    val state: StateFlow<CallsUiState> = combine(
        repository.calls.timeline(LIMIT),
        repository.notes.manualNotes(LIMIT),
        onlyWithoutNotes,
        settingsRepository.settings,
        repository.callbacks.observeOpenCount(),
    ) { calls, manual, withoutNotes, settings, openCallbacks ->
        val items: List<TimelineItem> = if (withoutNotes) {
            calls.filter { it.noteCount == 0 }.map { TimelineItem.Call(it) }
        } else {
            (calls.map { TimelineItem.Call(it) } + manual.map { TimelineItem.ManualNote(it) })
                .sortedByDescending { it.time }
        }
        val groups = items.groupBy { Formats.epochDayOf(it.time) }
            .map { (day, list) -> DayGroup(day, list) }
        CallsUiState(groups, withoutNotes, settings, loaded = true, openCallbacks = openCallbacks)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CallsUiState())

    /** Open follow-ups due today or earlier. */
    val dueFollowUps: StateFlow<Int> = repository.notes.observeDueCount(Formats.today())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Follow-ups «برای ارسال» to Task Manager (never sent, or changed since). */
    val unsentTaskManager: StateFlow<Int> = TaskManager.observeUnsentCount(repository.notes)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun setOnlyWithoutNotes(value: Boolean) {
        onlyWithoutNotes.value = value
    }

    fun sync() {
        viewModelScope.launch { runCatching { catchUp.run(CatchUpSource.APP_OPEN) } }
    }

    fun dismissBatteryHint() {
        viewModelScope.launch { settingsRepository.setBatteryHintDismissed(true) }
    }

    companion object {
        private const val LIMIT = 1000

        val Factory = viewModelFactory {
            initializer {
                val c = this[APPLICATION_KEY]!!.appContainer
                CallsViewModel(c.repository, c.settings, c.catchUp)
            }
        }
    }
}
