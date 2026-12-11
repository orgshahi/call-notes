package ir.shahi.callnotes.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ir.shahi.callnotes.AppContainer
import ir.shahi.callnotes.appContainer
import ir.shahi.callnotes.core.PersianDigits
import ir.shahi.callnotes.core.SearchText
import ir.shahi.callnotes.data.NoteRow
import ir.shahi.callnotes.data.PersonEntity
import ir.shahi.callnotes.data.Tags
import ir.shahi.callnotes.settings.AppSettings
import ir.shahi.callnotes.ui.Formats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SearchState(
    val query: String = "",
    val tag: String? = null,
    val tags: List<String> = emptyList(),
    val people: List<PersonEntity> = emptyList(),
    val notes: List<NoteRow> = emptyList(),
    val settings: AppSettings = AppSettings(),
)

class SearchViewModel(c: AppContainer) : ViewModel() {
    private val query = MutableStateFlow("")
    private val tag = MutableStateFlow<String?>(null)

    val state = combine(
        query, tag, c.repository.persons.observeAll(), c.repository.notes.observeAllRows(), c.settings.settings,
    ) { q, t, persons, notes, settings ->
        val allTags = (settings.presetTags + notes.flatMap { Tags.decode(it.tags) }).distinct()
        val blank = q.isBlank()
        val people = if (blank) emptyList() else persons.filter { p ->
            SearchText.matches(p.contactName, q) || SearchText.matches(p.customName, q) ||
                SearchText.matches(p.company, q) || SearchText.matches(p.jobTitle, q) || phoneMatches(p.phone, q)
        }.sortedBy { it.displayName ?: it.phone }.take(50)
        val found = if (blank && t == null) emptyList() else notes.filter { n ->
            (t == null || t in Tags.decode(n.tags)) && (blank ||
                SearchText.matches(n.text, q) || SearchText.matches(n.tags.replace('|', ' '), q) ||
                SearchText.matches(n.contactName, q) || SearchText.matches(n.customName, q) ||
                SearchText.matches(n.company, q) || phoneMatches(n.phone, q))
        }.take(200)
        SearchState(q, t, allTags, people, found, settings)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState())

    fun setQuery(v: String) { query.value = v }
    fun toggleTag(v: String) { tag.value = if (tag.value == v) null else v }

    companion object {
        val Factory = viewModelFactory { initializer { SearchViewModel(this[APPLICATION_KEY]!!.appContainer) } }

        /** `0912 345`, `912345` and `+98912345…` all find the same number. */
        fun phoneMatches(phone: String, query: String): Boolean {
            val digits = SearchText.normalize(query).filter { it.isDigit() }
            if (digits.length < 3) return false
            val local = phone.removePrefix("+98").let { if (phone.startsWith("+98")) "0$it" else it }.filter { it.isDigit() }
            return digits in phone.filter { it.isDigit() } || digits in local
        }
    }
}

/** «جست‌وجو» in names, companies, job titles, numbers, note text and tags. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenNote: (Long) -> Unit,
    vm: SearchViewModel = viewModel(factory = SearchViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت") }
                },
                title = {
                    TextField(
                        value = state.query,
                        onValueChange = vm::setQuery,
                        placeholder = { Text("نام، شرکت، شماره یا متن یادداشت") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                        trailingIcon = if (state.query.isNotEmpty()) {
                            { IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Filled.Close, contentDescription = "پاک کردن") } }
                        } else null,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "tags") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.tags) { t ->
                        FilterChip(selected = state.tag == t, onClick = { vm.toggleTag(t) }, label = { Text(t) })
                    }
                }
            }
            if (state.query.isBlank() && state.tag == null) {
                item(key = "hint") {
                    Text(
                        "برای جست‌وجو بنویسید یا یک برچسب را انتخاب کنید.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else if (state.people.isEmpty() && state.notes.isEmpty()) {
                item(key = "none") {
                    Text("چیزی پیدا نشد.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
            if (state.people.isNotEmpty()) {
                item(key = "ph") { Header(PersianDigits.toPersian("اشخاص (${state.people.size})")) }
                items(state.people, key = { "p" + it.phone }) { p ->
                    Card(Modifier.fillMaxWidth().clickable { onOpenPerson(p.phone) }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(p.displayName ?: Formats.phone(p.phone), fontWeight = FontWeight.Bold)
                            val sub = listOfNotNull(
                                p.jobTitle?.takeIf { it.isNotBlank() },
                                p.company?.takeIf { it.isNotBlank() },
                                if (p.displayName != null) Formats.phone(p.phone) else null,
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (state.notes.isNotEmpty()) {
                item(key = "nh") { Header(PersianDigits.toPersian("یادداشت‌ها (${state.notes.size})")) }
                items(state.notes, key = { "n${it.id}" }) { n ->
                    Card(
                        Modifier.fillMaxWidth().clickable { onOpenNote(n.id) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            val name = n.contactName?.takeIf { it.isNotBlank() } ?: n.customName?.takeIf { it.isNotBlank() }
                            Text(
                                (name ?: Formats.phone(n.phone)) + " · " + Formats.dateTime(n.createdAt, state.settings.calendar),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(n.text.ifBlank { "—" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            val tags = Tags.decode(n.tags)
                            if (tags.isNotEmpty()) {
                                Text(tags.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}
