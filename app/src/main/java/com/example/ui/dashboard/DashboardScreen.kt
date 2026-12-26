package com.example.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.prefs.SortOption
import com.example.core.prefs.UserPreferencesRepository
import com.example.core.prefs.UserSettings
import com.example.core.strings.LocalStrings
import com.example.data.local.AttachmentEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NoteType
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.ui.theme.NoteColorPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.noteCardColorForHex
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val COVER_STYLES = listOf("NONE", "GRADIENT_INK", "STRIPE_CORAL", "MINT_BAND")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DashboardScreen(
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    prefsRepository: UserPreferencesRepository,
    settings: UserSettings,
    onOpenNote: (String) -> Unit,
    onNewTextNote: () -> Unit,
    onNewChecklistNote: () -> Unit,
    onNewDrawingNote: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenPdfReader: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTemplates: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val snackbarHostState = remember { SnackbarHostState() }

    val activeNotes by notesRepository.observeActiveNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val folders by notesRepository.observeAllFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val allAttachments by mediaRepository.observeAllAttachments().collectAsStateWithLifecycle(initialValue = emptyList())

    val attachmentsByNote = remember(allAttachments) { allAttachments.groupBy { it.noteId } }
    val foldersById = remember(folders) { folders.associateBy { it.id } }

    var selectedFolderFilter by remember { mutableStateOf<String?>(null) }
    var selectedSectionTab by remember { mutableStateOf("ALL") } // ALL, PINNED, RECENT, FAVORITES
    var showViewSortMenu by remember { mutableStateOf(false) }
    var showFolderMenu by remember { mutableStateOf(false) }
    var showFabMenu by remember { mutableStateOf(false) }

    val selectedIds = remember { mutableStateListOf<String>() }
    val isSelectionMode = selectedIds.isNotEmpty()
    var showMoveFolderDialog by remember { mutableStateOf(false) }
    var showBulkTagDialog by remember { mutableStateOf(false) }
    var customizeCardNote by remember { mutableStateOf<NoteEntity?>(null) }

    val sortedAndFiltered = remember(activeNotes, selectedFolderFilter, selectedSectionTab, settings.sortOption) {
        val base = activeNotes.filter { n ->
            if (selectedFolderFilter != null && n.folderId != selectedFolderFilter) return@filter false
            when (selectedSectionTab) {
                "PINNED" -> n.isPinned
                "FAVORITES" -> n.isFavorite
                "RECENT" -> true
                else -> true
            }
        }
        val ordered = when (settings.sortOption) {
            SortOption.MODIFIED_DESC -> base.sortedByDescending { it.modifiedAt }
            SortOption.CREATED_DESC -> base.sortedByDescending { it.createdAt }
            SortOption.TITLE_ASC -> base.sortedBy { it.title.lowercase() }
            SortOption.COLOR -> base.sortedBy { it.colorHex }
        }
        if (selectedSectionTab == "RECENT") ordered.take(12) else ordered
    }

    val pinnedNotes = remember(sortedAndFiltered) { sortedAndFiltered.filter { it.isPinned } }

    val isDark = when (settings.themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    title = { Text("${selectedIds.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds.clear() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear Selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (selectedIds.size == sortedAndFiltered.size) selectedIds.clear()
                            else {
                                selectedIds.clear()
                                selectedIds.addAll(sortedAndFiltered.map { it.id })
                            }
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                        }
                        IconButton(onClick = { showMoveFolderDialog = true }) {
                            Icon(Icons.Default.DriveFileMove, contentDescription = "Move to Folder")
                        }
                        IconButton(onClick = { showBulkTagDialog = true }) {
                            Icon(Icons.Default.Label, contentDescription = "Tag Notes")
                        }
                        IconButton(onClick = {
                            val ids = selectedIds.toList()
                            selectedIds.clear()
                            scope.launch {
                                notesRepository.bulkArchive(ids)
                                snackbarHostState.showSnackbar("${ids.size} notes archived.")
                            }
                        }) {
                            Icon(Icons.Default.Archive, contentDescription = "Archive Selected")
                        }
                        IconButton(onClick = {
                            val ids = selectedIds.toList()
                            selectedIds.clear()
                            scope.launch {
                                notesRepository.bulkTrash(ids)
                                snackbarHostState.showSnackbar("${ids.size} notes moved to Trash.")
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Trash Selected")
                        }
                        IconButton(onClick = {
                            val chosen = activeNotes.filter { it.id in selectedIds && !it.isLocked }
                            selectedIds.clear()
                            scope.launch {
                                if (chosen.isNotEmpty()) {
                                    val combined = chosen.joinToString("\n\n=====\n\n") { "# ${it.title}\n${it.content}" }
                                    val merged = chosen.first().copy(title = "ALINE_Bulk_Export_${chosen.size}")
                                    val pdf = DocumentExportImportManager.exportNoteToPdf(context, merged, combined, emptyList(), emptyList(), emptyList())
                                    DocumentExportImportManager.shareFile(context, pdf, "application/pdf")
                                }
                            }
                        }) {
                            Icon(Icons.Default.IosShare, contentDescription = "Bulk Export PDF")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            strings.appName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { showViewSortMenu = true },
                                modifier = Modifier.testTag("home_sort_btn")
                            ) {
                                Icon(Icons.Rounded.MoreHoriz, contentDescription = "View and Sort options")
                            }
                            DropdownMenu(expanded = showViewSortMenu, onDismissRequest = { showViewSortMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (settings.isGridView) "Switch to List View" else "Switch to Grid View") },
                                    leadingIcon = {
                                        Icon(if (settings.isGridView) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView, null)
                                    },
                                    onClick = {
                                        showViewSortMenu = false
                                        scope.launch { prefsRepository.setGridView(!settings.isGridView) }
                                    }
                                )
                                HorizontalDivider()
                                SortOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text("Sort: ${opt.labelEn}") },
                                        trailingIcon = {
                                            if (settings.sortOption == opt) Icon(Icons.Default.Check, contentDescription = null)
                                        },
                                        onClick = {
                                            showViewSortMenu = false
                                            scope.launch { prefsRepository.setSortOption(opt) }
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("home_settings_btn")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(visible = showFabMenu) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.widthIn(min = 210.dp, max = 250.dp)
                    ) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            FabMenuOption(Icons.Rounded.EditNote, strings.textNote) { showFabMenu = false; onNewTextNote() }
                            FabMenuOption(Icons.Rounded.CheckBox, strings.checklistNote) { showFabMenu = false; onNewChecklistNote() }
                            FabMenuOption(Icons.Rounded.Brush, strings.drawingNote) { showFabMenu = false; onNewDrawingNote() }
                            FabMenuOption(Icons.Rounded.DocumentScanner, strings.scanDoc) { showFabMenu = false; onOpenScanner() }
                            FabMenuOption(Icons.Rounded.Mic, strings.voiceNote) { showFabMenu = false; onOpenVoice() }
                            FabMenuOption(Icons.Rounded.PictureAsPdf, "Open PDF") { showFabMenu = false; onOpenPdfReader() }
                            FabMenuOption(Icons.Rounded.AutoAwesomeMosaic, "Template") { showFabMenu = false; onOpenTemplates() }
                        }
                    }
                }
                ExtendedFloatingActionButton(
                    onClick = { showFabMenu = !showFabMenu },
                    icon = { Icon(if (showFabMenu) Icons.Rounded.Close else Icons.Rounded.EditNote, contentDescription = "Create Note") },
                    text = { Text(if (showFabMenu) "Close" else "New Note") },
                    modifier = Modifier.testTag("home_fab_add")
                )
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val isWideTablet = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (isWideTablet) {
                    Surface(
                        tonalElevation = 1.dp,
                        modifier = Modifier.width(210.dp).fillMaxHeight()
                    ) {
                        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            item {
                                Text("Library", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val sections = listOf(
                                "ALL" to strings.allNotes,
                                "PINNED" to strings.pinnedNotes,
                                "RECENT" to strings.recentNotes,
                                "FAVORITES" to strings.favorites
                            )
                            items(sections) { (key, label) ->
                                NavigationDrawerItem(
                                    label = { Text(label) },
                                    selected = selectedSectionTab == key && selectedFolderFilter == null,
                                    onClick = { selectedSectionTab = key; selectedFolderFilter = null }
                                )
                            }
                            if (folders.isNotEmpty()) {
                                item {
                                    Spacer(Modifier.height(10.dp))
                                    Text(strings.folders, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                items(folders) { f ->
                                    NavigationDrawerItem(
                                        label = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        selected = selectedFolderFilter == f.id,
                                        onClick = { selectedFolderFilter = if (selectedFolderFilter == f.id) null else f.id }
                                    )
                                }
                            }
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Single clean Apple-Notes-style Search Pill
                    Surface(
                        onClick = onOpenSearch,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .heightIn(min = 48.dp)
                            .testTag("home_search_bar")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                strings.searchPlaceholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Single clean Filter Row (no stacked Quick-Capture chip clutter)
                    if (!isWideTablet) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = selectedSectionTab == "ALL" && selectedFolderFilter == null,
                                onClick = { selectedSectionTab = "ALL"; selectedFolderFilter = null },
                                label = { Text("All") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = selectedSectionTab == "PINNED",
                                onClick = { selectedSectionTab = "PINNED"; selectedFolderFilter = null },
                                label = { Text("Pinned") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = selectedSectionTab == "FAVORITES",
                                onClick = { selectedSectionTab = "FAVORITES"; selectedFolderFilter = null },
                                label = { Text("Favorites") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = selectedSectionTab == "RECENT",
                                onClick = { selectedSectionTab = "RECENT"; selectedFolderFilter = null },
                                label = { Text("Recent") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            if (folders.isNotEmpty()) {
                                Box {
                                    val activeFolderName = selectedFolderFilter?.let { foldersById[it]?.name }
                                    FilterChip(
                                        selected = selectedFolderFilter != null,
                                        onClick = { showFolderMenu = true },
                                        label = { Text(activeFolderName ?: "Folders") },
                                        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, modifier = Modifier.size(18.dp)) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                    DropdownMenu(expanded = showFolderMenu, onDismissRequest = { showFolderMenu = false }) {
                                        DropdownMenuItem(
                                            text = { Text("All Folders") },
                                            onClick = { selectedFolderFilter = null; showFolderMenu = false }
                                        )
                                        folders.forEach { f ->
                                            DropdownMenuItem(
                                                text = { Text(f.name) },
                                                trailingIcon = {
                                                    if (selectedFolderFilter == f.id) Icon(Icons.Default.Check, null)
                                                },
                                                onClick = { selectedFolderFilter = f.id; showFolderMenu = false }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (sortedAndFiltered.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.widthIn(max = 360.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_empty_notes_1798033674038),
                                    contentDescription = "Empty workspace illustration",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                )
                                Text(strings.emptyTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    strings.emptySubtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(onClick = onNewTextNote, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Create Your First Note")
                                }
                            }
                        }
                    } else if (settings.isGridView) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Adaptive(minSize = if (isWideTablet) 215.dp else 165.dp),
                            contentPadding = PaddingValues(
                                start = if (isWideTablet) 20.dp else 16.dp,
                                end = if (isWideTablet) 20.dp else 16.dp,
                                top = 8.dp,
                                bottom = 96.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (isWideTablet) 14.dp else 10.dp),
                            verticalItemSpacing = if (isWideTablet) 14.dp else 10.dp,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (selectedSectionTab == "ALL" && pinnedNotes.isNotEmpty()) {
                                item(span = StaggeredGridItemSpan.FullLine) {
                                    Text(
                                        strings.pinnedNotes,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            items(sortedAndFiltered, key = { it.id }) { note ->
                                val isSel = note.id in selectedIds
                                NoteCardItem(
                                    note = note,
                                    attachments = attachmentsByNote[note.id].orEmpty(),
                                    folderName = note.folderId?.let { foldersById[it]?.name },
                                    isDark = isDark,
                                    hideLockedPreviews = settings.hideLockedPreviews,
                                    isSelected = isSel,
                                    onClick = {
                                        if (isSelectionMode) {
                                            if (isSel) selectedIds.remove(note.id) else selectedIds.add(note.id)
                                        } else onOpenNote(note.id)
                                    },
                                    onLongClick = {
                                        if (!isSel) selectedIds.add(note.id) else selectedIds.remove(note.id)
                                    },
                                    onCustomizeColorCover = { customizeCardNote = note },
                                    onTogglePin = { scope.launch { notesRepository.togglePin(note.id) } },
                                    onToggleFav = { scope.launch { notesRepository.toggleFavorite(note.id) } },
                                    onDuplicate = { scope.launch { notesRepository.duplicateNote(note.id) } },
                                    onTrash = { scope.launch { notesRepository.moveToTrash(note.id) } },
                                    onEnterSelection = { if (!isSel) selectedIds.add(note.id) }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(sortedAndFiltered, key = { it.id }) { note ->
                                val isSel = note.id in selectedIds
                                NoteCardItem(
                                    note = note,
                                    attachments = attachmentsByNote[note.id].orEmpty(),
                                    folderName = note.folderId?.let { foldersById[it]?.name },
                                    isDark = isDark,
                                    hideLockedPreviews = settings.hideLockedPreviews,
                                    isSelected = isSel,
                                    onClick = {
                                        if (isSelectionMode) {
                                            if (isSel) selectedIds.remove(note.id) else selectedIds.add(note.id)
                                        } else onOpenNote(note.id)
                                    },
                                    onLongClick = {
                                        if (!isSel) selectedIds.add(note.id) else selectedIds.remove(note.id)
                                    },
                                    onCustomizeColorCover = { customizeCardNote = note },
                                    onTogglePin = { scope.launch { notesRepository.togglePin(note.id) } },
                                    onToggleFav = { scope.launch { notesRepository.toggleFavorite(note.id) } },
                                    onDuplicate = { scope.launch { notesRepository.duplicateNote(note.id) } },
                                    onTrash = { scope.launch { notesRepository.moveToTrash(note.id) } },
                                    onEnterSelection = { if (!isSel) selectedIds.add(note.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMoveFolderDialog) {
        AlertDialog(
            onDismissRequest = { showMoveFolderDialog = false },
            title = { Text("Move ${selectedIds.size} Notes to Folder") },
            text = {
                Column {
                    ListItem(
                        headlineContent = { Text("No Folder (Root)") },
                        modifier = Modifier.clickable {
                            val ids = selectedIds.toList()
                            selectedIds.clear()
                            showMoveFolderDialog = false
                            scope.launch { notesRepository.bulkMoveToFolder(ids, null) }
                        }
                    )
                    folders.forEach { f ->
                        ListItem(
                            headlineContent = { Text(f.name) },
                            modifier = Modifier.clickable {
                                val ids = selectedIds.toList()
                                selectedIds.clear()
                                showMoveFolderDialog = false
                                scope.launch { notesRepository.bulkMoveToFolder(ids, f.id) }
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveFolderDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBulkTagDialog) {
        var tagInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBulkTagDialog = false },
            title = { Text("Tag ${selectedIds.size} Notes") },
            text = {
                OutlinedTextField(value = tagInput, onValueChange = { tagInput = it }, label = { Text("Tag name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    val ids = selectedIds.toList()
                    selectedIds.clear()
                    showBulkTagDialog = false
                    scope.launch { notesRepository.bulkTag(ids, tagInput) }
                }) { Text("Apply Tag") }
            },
            dismissButton = { TextButton(onClick = { showBulkTagDialog = false }) { Text("Cancel") } }
        )
    }

    customizeCardNote?.let { target ->
        AlertDialog(
            onDismissRequest = { customizeCardNote = null },
            title = { Text("Card Color & Cover") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Note Card Color", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NoteColorPalette.forEach { opt ->
                            val isSel = target.colorHex.equals(opt.hex, true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(opt.swatchColor)
                                    .border(
                                        if (isSel) 3.dp else 1.dp,
                                        if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        CircleShape
                                    )
                                    .clickable {
                                        scope.launch {
                                            notesRepository.saveNoteEdits(target.id, target.title, notesRepository.getDecryptedContent(target), colorHex = opt.hex)
                                            customizeCardNote = null
                                        }
                                    }
                            ) {
                                if (isSel) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF102438))
                                }
                            }
                        }
                    }
                    Text("Card Cover Style", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        COVER_STYLES.forEach { cov ->
                            FilterChip(
                                selected = target.coverStyle == cov,
                                onClick = {
                                    scope.launch {
                                        notesRepository.saveNoteEdits(target.id, target.title, notesRepository.getDecryptedContent(target), coverStyle = cov)
                                        customizeCardNote = null
                                    }
                                },
                                label = { Text(cov.replace("_", " ")) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { customizeCardNote = null }) { Text("Done") } }
        )
    }
}

@Composable
private fun FabMenuOption(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteCardItem(
    note: NoteEntity,
    attachments: List<AttachmentEntity>,
    folderName: String?,
    isDark: Boolean,
    hideLockedPreviews: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCustomizeColorCover: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleFav: () -> Unit,
    onDuplicate: () -> Unit,
    onTrash: () -> Unit,
    onEnterSelection: () -> Unit
) {
    val strings = LocalStrings.current
    val bgColor = noteCardColorForHex(note.colorHex, isDark)
    val dateLabel = remember(note.modifiedAt) {
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(note.modifiedAt))
    }
    var showCardMenu by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = if (isSelected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("note_card_${note.id}")
    ) {
        Column {
            when (note.coverStyle) {
                "GRADIENT_INK" -> Box(
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF1B3B5A), Color(0xFF2A9D8F))))
                )
                "STRIPE_CORAL" -> Box(
                    modifier = Modifier.fillMaxWidth().height(8.dp).background(Color(0xFFFF6B4A))
                )
                "MINT_BAND" -> Box(
                    modifier = Modifier.fillMaxWidth().height(8.dp).background(Color(0xFF2A9D8F))
                )
            }

            Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    val displayTitle = if (note.isLocked && hideLockedPreviews) strings.lockedHiddenTitle
                    else note.title.ifBlank { "Untitled" }
                    Text(
                        displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (note.isLocked) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.Lock, contentDescription = "Locked", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    if (note.isPinned) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.PushPin, contentDescription = "Pinned", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                    }
                    if (note.isFavorite) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.Star, contentDescription = "Favorite", modifier = Modifier.size(14.dp), tint = Color(0xFFD97706))
                    }
                }

                val previewBody = if (note.isLocked && hideLockedPreviews) {
                    strings.lockedHiddenBody
                } else {
                    note.content.ifBlank {
                        when (note.noteType) {
                            NoteType.DRAWING.name -> "Handwriting & Drawing"
                            NoteType.SCAN.name -> "Scanned Document"
                            NoteType.VOICE.name -> "Voice Recording"
                            NoteType.PDF.name -> "PDF Document"
                            NoteType.CHECKLIST.name -> "Checklist"
                            else -> ""
                        }
                    }
                }
                if (previewBody.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        previewBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            dateLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                        if (attachments.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.AttachFile,
                                    contentDescription = "Attachments",
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "${attachments.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!folderName.isNullOrBlank()) {
                            Text(
                                "• $folderName",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box {
                        IconButton(onClick = { showCardMenu = true }) {
                            Icon(
                                Icons.Rounded.MoreHoriz,
                                contentDescription = "Card actions",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        DropdownMenu(expanded = showCardMenu, onDismissRequest = { showCardMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (note.isPinned) "Unpin" else "Pin") },
                                leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                                onClick = { showCardMenu = false; onTogglePin() }
                            )
                            DropdownMenuItem(
                                text = { Text(if (note.isFavorite) "Remove Favorite" else "Favorite") },
                                leadingIcon = { Icon(Icons.Rounded.Star, null) },
                                onClick = { showCardMenu = false; onToggleFav() }
                            )
                            DropdownMenuItem(
                                text = { Text("Color & Cover") },
                                leadingIcon = { Icon(Icons.Rounded.Palette, null) },
                                onClick = { showCardMenu = false; onCustomizeColorCover() }
                            )
                            DropdownMenuItem(
                                text = { Text("Duplicate") },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                onClick = { showCardMenu = false; onDuplicate() }
                            )
                            DropdownMenuItem(
                                text = { Text("Select Multiple") },
                                leadingIcon = { Icon(Icons.Rounded.Checklist, null) },
                                onClick = { showCardMenu = false; onEnterSelection() }
                            )
                            DropdownMenuItem(
                                text = { Text("Move to Trash", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { showCardMenu = false; onTrash() }
                            )
                        }
                    }
                }
            }
        }
    }
}
