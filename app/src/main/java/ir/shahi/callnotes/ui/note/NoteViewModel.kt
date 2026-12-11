package ir.shahi.callnotes.ui.note

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.PhoneNumbers
import ir.shahi.callnotes.data.CallEntity
import ir.shahi.callnotes.data.NoteEntity
import ir.shahi.callnotes.data.PersonEntity
import ir.shahi.callnotes.data.Tags
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.phone.TaskManager
import ir.shahi.callnotes.widget.CallMindWidget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

enum class NoteMode { FOR_CALL, EDIT, MANUAL }

class NoteViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {

    private val repo = container.repository
    private val argCallId: Long = handle.get<Long>("callId") ?: -1L
    private val argNoteId: Long = handle.get<Long>("noteId") ?: -1L
    private val argPhone: String = handle.get<String>("phone").orEmpty()

    val mode: NoteMode = when {
        argNoteId > 0 -> NoteMode.EDIT
        argCallId > 0 -> NoteMode.FOR_CALL
        else -> NoteMode.MANUAL
    }

    var loaded by mutableStateOf(false); private set
    var call by mutableStateOf<CallEntity?>(null); private set
    var person by mutableStateOf<PersonEntity?>(null); private set
    var settings by mutableStateOf(AppSettings()); private set

    /** Phone typed by the user (manual notes only). */
    var phoneInput by mutableStateOf(argPhone); private set
    var customName by mutableStateOf("")
    var jobTitle by mutableStateOf("")
    var company by mutableStateOf("")
    var text by mutableStateOf("")
    val selectedTags = mutableStateListOf<String>()
    var followUpDate by mutableStateOf<Long?>(null)
    var error by mutableStateOf<String?>(null); private set
    var done by mutableStateOf(false); private set

    /** Set by «ذخیره و ارسال به Task Manager»: the sentence, sent by the screen once saved. */
    var taskManagerSentence by mutableStateOf<String?>(null); private set

    /** Other notes of the same call. */
    var callNotes by mutableStateOf<List<NoteEntity>>(emptyList()); private set

    private var editingNote: NoteEntity? = null
    private val phoneKey = MutableStateFlow<String?>(null)
    private var personFieldsFilledFor: String? = null
    private var lookupJob: Job? = null

    /** Normalized phone this note belongs to. */
    val phone: String
        get() = call?.phone ?: editingNote?.phone ?: PhoneNumbers.normalize(phoneInput)

    init {
        viewModelScope.launch { container.settings.settings.collect { settings = it } }
        viewModelScope.launch { observePerson() }
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        when (mode) {
            NoteMode.EDIT -> {
                val note = repo.notes.get(argNoteId)
                editingNote = note
                if (note != null) {
                    text = note.text
                    selectedTags.addAll(Tags.decode(note.tags))
                    followUpDate = note.followUpDate
                    call = note.callId?.let { repo.calls.get(it) }
                    phoneKey.value = note.phone
                }
            }
            NoteMode.FOR_CALL -> {
                val c = repo.calls.get(argCallId)
                call = c
                if (c != null) {
                    container.notifier.cancelForCall(c.id)
                    phoneKey.value = c.phone
                }
            }
            NoteMode.MANUAL -> {
                if (argPhone.isNotBlank()) phoneKey.value = PhoneNumbers.normalize(argPhone)
            }
        }
        call?.let { c -> viewModelScope.launch { repo.notes.observeForCall(c.id).collect { callNotes = it } } }
        loaded = true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observePerson() {
        phoneKey.flatMapLatest { key -> if (key == null) flowOf(null) else repo.persons.observe(key) }
            .collectLatest { p ->
                person = p
                val key = phoneKey.value
                // Fill the editable "who" fields once per number, without overwriting user typing.
                if (key != null && personFieldsFilledFor != key) {
                    personFieldsFilledFor = key
                    if (customName.isBlank()) customName = p?.customName.orEmpty()
                    if (jobTitle.isBlank()) jobTitle = p?.jobTitle.orEmpty()
                    if (company.isBlank()) company = p?.company.orEmpty()
                }
            }
    }

    fun onPhoneInput(value: String) {
        phoneInput = value
        error = null
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            delay(300)
            val n = PhoneNumbers.normalize(value)
            phoneKey.value = n.ifEmpty { null }
        }
    }

    fun toggleTag(tag: String) {
        if (tag in selectedTags) selectedTags.remove(tag) else selectedTags.add(tag)
    }

    /** Called when the user comes back from Android's contact form: pick up the new contact name. */
    fun refreshContacts() {
        viewModelScope.launch { runCatching { repo.refreshContactNames() } }
    }

    fun save(sendToTaskManager: Boolean = false) {
        val phone = phone
        if (mode == NoteMode.MANUAL && phone.isEmpty()) {
            error = "شمارهٔ تلفن را وارد کنید"
            return
        }
        viewModelScope.launch {
            repo.savePerson(
                phone = phone,
                customName = customName,
                jobTitle = jobTitle,
                company = company,
            )
            val hasContent = text.isNotBlank() || selectedTags.isNotEmpty() || followUpDate != null
            if (hasContent || editingNote != null) {
                val id = repo.saveNote(
                    noteId = editingNote?.id,
                    callId = editingNote?.callId ?: call?.id,
                    phone = phone,
                    text = text,
                    tags = selectedTags.toList(),
                    followUpDate = followUpDate,
                )
                if (sendToTaskManager) {
                    repo.notes.followUp(id)?.let { taskManagerSentence = TaskManager.sentence(settings, it) }
                }
            }
            call?.let { container.notifier.cancelForCall(it.id) }
            CallMindWidget.refresh(container.appContext)
            done = true
        }
    }

    fun delete() {
        val note = editingNote ?: return
        viewModelScope.launch {
            repo.notes.delete(note.id)
            CallMindWidget.refresh(container.appContext)
            done = true
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                NoteViewModel(this[APPLICATION_KEY]!!.appContainer, createSavedStateHandle())
            }
        }
    }
}
