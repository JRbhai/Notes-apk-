package com.example.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.strings.LocalStrings
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AskNotesAnswer
import com.example.data.local.NoteType
import com.example.data.repository.NotesRepository
import com.example.data.repository.SearchHit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    notesRepository: NotesRepository,
    aiRepository: AiAssistantRepository,
    aiAllowed: Boolean,
    onOpenNote: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val folders by notesRepository.observeAllFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val tags by notesRepository.observeAllTags().collectAsStateWithLifecycle(initialValue = emptyList())
    val activeNotes by notesRepository.observeActiveNotes().collectAsStateWithLifecycle(initialValue = emptyList())

    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<String?>(null) }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var dateRangeDays by remember { mutableStateOf<Int?>(null) }
    var showFilters by remember { mutableStateOf(false) }

    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var askAnswer by remember { mutableStateOf<AskNotesAnswer?>(null) }
    var askLoading by remember { mutableStateOf(false) }

    val hasActiveFilter = selectedType != null || selectedFolderId != null || selectedTag != null || dateRangeDays != null

    LaunchedEffect(query, selectedType, selectedFolderId, selectedTag, dateRangeDays) {
        val fromDate = dateRangeDays?.let { System.currentTimeMillis() - it * 24L * 3600L * 1000L }
        hits = notesRepository.searchGlobal(
            query = query,
            noteTypeFilter = selectedType,
            folderIdFilter = selectedFolderId,
            tagNameFilter = selectedTag,
            fromDateMillis = fromDate
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it; askAnswer = null },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth().testTag("global_search_input"),
                                    decorationBox = { inner ->
                                        if (query.isEmpty()) {
                                            Text(
                                                strings.searchPlaceholder,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                            )
                                        }
                                        inner()
                                    }
                                )
                            }
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { query = ""; askAnswer = null },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showFilters = !showFilters }) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = "Filters",
                            tint = if (showFilters || hasActiveFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding).navigationBarsPadding()) {
            // Optional collapsible filters (hidden by default for Apple-like calm simplicity)
            AnimatedVisibility(visible = showFilters || hasActiveFilter) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NoteType.entries.forEach { t ->
                        FilterChip(
                            selected = selectedType == t.name,
                            onClick = { selectedType = if (selectedType == t.name) null else t.name },
                            label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    listOf(1 to "Today", 7 to "7 Days", 30 to "30 Days").forEach { (days, lbl) ->
                        FilterChip(
                            selected = dateRangeDays == days,
                            onClick = { dateRangeDays = if (dateRangeDays == days) null else days },
                            label = { Text(lbl) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    folders.forEach { f ->
                        FilterChip(
                            selected = selectedFolderId == f.id,
                            onClick = { selectedFolderId = if (selectedFolderId == f.id) null else f.id },
                            label = { Text(f.name) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    tags.forEach { tag ->
                        FilterChip(
                            selected = selectedTag == tag.name,
                            onClick = { selectedTag = if (selectedTag == tag.name) null else tag.name },
                            label = { Text("#${tag.name}") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            if (aiAllowed && query.trim().length >= 3) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    FilledTonalButton(
                        onClick = {
                            askLoading = true
                            scope.launch {
                                val res = aiRepository.askMyNotes(query, activeNotes)
                                askLoading = false
                                askAnswer = res.getOrNull() ?: AskNotesAnswer(
                                    foundInNotes = false,
                                    answer = res.exceptionOrNull()?.localizedMessage ?: "Unable to answer right now.",
                                    citedNoteTitle = "",
                                    citedPassage = ""
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ask_my_notes_btn")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ask AI from Notes")
                    }
                }
            }

            if (askLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            askAnswer?.let { ans ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (ans.foundInNotes) ans.citedNoteTitle else "Not found",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(ans.answer, style = MaterialTheme.typography.bodyMedium)
                        if (ans.citedPassage.isNotBlank()) {
                            Text("\"${ans.citedPassage}\"", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(hits, key = { it.note.id }) { hit ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenNote(hit.note.id) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    hit.note.title.ifBlank { "Untitled" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    hit.matchSource,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (hit.snippet.isNotBlank()) {
                                val highlighted = highlightSnippet(hit.snippet, query, MaterialTheme.colorScheme.primaryContainer)
                                Text(highlighted, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightSnippet(text: String, query: String, highlightBg: Color) = buildAnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    var idx = 0
    while (idx < text.length) {
        val found = text.indexOf(q, startIndex = idx, ignoreCase = true)
        if (found < 0) {
            append(text.substring(idx))
            break
        }
        append(text.substring(idx, found))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = highlightBg)) {
            append(text.substring(found, found + q.length))
        }
        idx = found + q.length
    }
}
