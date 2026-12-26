package com.example.ui.organize

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.prefs.UserSettings
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AiTemplateDesign
import com.example.data.local.NoteType
import com.example.data.local.TemplateEntity
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.ui.editor.AiTemplateArchitectSheet
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class OrganizeTab(val label: String) {
    FOLDERS("Folders & Tags"),
    SMART("Smart Folders"),
    TEMPLATES("Templates"),
    ARCHIVE("Archive"),
    TRASH("Trash")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeAndTemplatesScreen(
    initialTab: OrganizeTab = OrganizeTab.FOLDERS,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    aiRepository: AiAssistantRepository,
    aiConsentGranted: Boolean,
    onGrantAiConsent: () -> Unit,
    settings: UserSettings,
    onOpenNote: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    val activeNotes by notesRepository.observeActiveNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val archivedNotes by notesRepository.observeArchivedNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val trashedNotes by notesRepository.observeTrashedNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val lockedNotes by notesRepository.observeLockedNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val allChecklistItems by notesRepository.observeAllChecklistItems().collectAsStateWithLifecycle(initialValue = emptyList())
    val folders by notesRepository.observeAllFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val tags by notesRepository.observeAllTags().collectAsStateWithLifecycle(initialValue = emptyList())
    val templates by notesRepository.observeAllTemplates().collectAsStateWithLifecycle(initialValue = emptyList())

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateTemplateDialog by remember { mutableStateOf(false) }
    var showAiTemplateSheet by remember { mutableStateOf(false) }
    var deleteConfirmNoteId by remember { mutableStateOf<String?>(null) }
    var smartFilter by remember { mutableStateOf("RECENT") }

    val importDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment ?: "imported_file"
                val report = DocumentExportImportManager.importDocumentUri(context, uri, fileName, notesRepository, mediaRepository)
                val msg = if (report.warnings.isEmpty()) "Imported ${report.importedNotesCount} item(s)."
                else "Imported ${report.importedNotesCount}. Note: ${report.warnings.first()}"
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Organize, Templates & Vault") },
                actions = {
                    IconButton(
                        onClick = {
                            importDocLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.testTag("organize_import_doc")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = "Import TXT/MD/PDF/DOCX/XLSX/Image")
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val isTablet = maxWidth >= 600.dp
            val gridColumns = if (isTablet) GridCells.Adaptive(minSize = 300.dp) else GridCells.Fixed(1)
            val contentPad = if (isTablet) 20.dp else 16.dp

            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = if (isTablet) 20.dp else 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrganizeTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tab.label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                when (activeTab) {
                    OrganizeTab.FOLDERS -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text("Folders, Notebooks & Subfolders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    FilledTonalButton(onClick = { showCreateFolderDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("New Folder")
                                    }
                                }
                            }
                            if (folders.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text("No custom folders yet. Create nested folders and notebook sections.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                items(folders, key = { it.id }) { folder ->
                                    val parentName = folder.parentId?.let { pid -> folders.firstOrNull { it.id == pid }?.name }
                                    val count = activeNotes.count { it.folderId == folder.id }
                                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                        ListItem(
                                            headlineContent = { Text(folder.name, fontWeight = FontWeight.SemiBold) },
                                            supportingContent = {
                                                Text("${folder.notebookName} / ${folder.sectionName}" + (if (parentName != null) " • Inside $parentName" else "") + " • $count notes")
                                            },
                                            leadingContent = { Icon(if (folder.isPrivate) Icons.Default.FolderSpecial else Icons.Default.Folder, contentDescription = null) },
                                            trailingContent = {
                                                IconButton(onClick = { scope.launch { notesRepository.deleteFolder(folder.id) } }) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Folder")
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Spacer(Modifier.height(8.dp))
                                    Text("Tags & Labels (${tags.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (tags.isEmpty()) {
                                            Text("Add tags inside any note to organize topics cleanly.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else {
                                            tags.forEach { tag ->
                                                AssistChip(onClick = {}, label = { Text("#${tag.name}") })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OrganizeTab.SMART -> {
                        val unfinishedNoteIds = remember(allChecklistItems) {
                            allChecklistItems.filter { !it.isChecked }.map { it.noteId }.toSet()
                        }
                        val smartList = remember(smartFilter, activeNotes, lockedNotes, unfinishedNoteIds) {
                            when (smartFilter) {
                                "PINNED" -> activeNotes.filter { it.isPinned }
                                "FAVORITES" -> activeNotes.filter { it.isFavorite }
                                "TASKS" -> activeNotes.filter { it.id in unfinishedNoteIds }
                                "LOCKED" -> lockedNotes.filter { !it.isTrashed }
                                else -> activeNotes.take(15)
                            }
                        }
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = if (isTablet) 20.dp else 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "RECENT" to "Recent",
                                    "PINNED" to "Pinned",
                                    "FAVORITES" to "Favorites",
                                    "TASKS" to "Unfinished Tasks",
                                    "LOCKED" to "Locked Notes"
                                ).forEach { (k, lbl) ->
                                    FilterChip(
                                        selected = smartFilter == k,
                                        onClick = { smartFilter = k },
                                        label = { Text(lbl) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }
                            LazyVerticalGrid(
                                columns = gridColumns,
                                contentPadding = PaddingValues(contentPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(smartList, key = { it.id }) { note ->
                                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable { onOpenNote(note.id) }) {
                                        ListItem(
                                            headlineContent = {
                                                Text(if (note.isLocked && settings.hideLockedPreviews) "Locked Note" else note.title.ifBlank { "Untitled" })
                                            },
                                            supportingContent = {
                                                Text(if (note.isLocked && settings.hideLockedPreviews) "Unlock to view" else note.content.take(80))
                                            },
                                            leadingContent = {
                                                Icon(if (note.isLocked) Icons.Default.Lock else Icons.Default.Description, contentDescription = null)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OrganizeTab.TEMPLATES -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Templates (${templates.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = { showAiTemplateSheet = true },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("templates_ai_builder_btn")
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("AI Design")
                                    }
                                    OutlinedButton(
                                        onClick = { showCreateTemplateDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Custom")
                                    }
                                }
                            }
                            items(templates, key = { it.id }) { tpl ->
                                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    ListItem(
                                        headlineContent = { Text(tpl.name, fontWeight = FontWeight.SemiBold) },
                                        supportingContent = { Text("${tpl.category} • ${tpl.description}") },
                                        trailingContent = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (!tpl.isBuiltIn) {
                                                    IconButton(onClick = { scope.launch { notesRepository.deleteCustomTemplate(tpl.id) } }) {
                                                        Icon(Icons.Default.Delete, contentDescription = "Delete Custom Template")
                                                    }
                                                }
                                                Button(onClick = {
                                                    scope.launch {
                                                        val created = notesRepository.createNoteFromTemplate(tpl, settings.defaultNoteColorHex)
                                                        onOpenNote(created.id)
                                                    }
                                                }, modifier = Modifier.heightIn(min = 48.dp)) {
                                                    Text("Use")
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    OrganizeTab.ARCHIVE -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (archivedNotes.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) { Text("No archived notes.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            } else {
                                items(archivedNotes, key = { it.id }) { n ->
                                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable { onOpenNote(n.id) }) {
                                        ListItem(
                                            headlineContent = { Text(if (n.isLocked && settings.hideLockedPreviews) "Locked Note" else n.title.ifBlank { "Untitled" }) },
                                            trailingContent = {
                                                TextButton(onClick = { scope.launch { notesRepository.setArchived(n.id, false) } }) { Text("Unarchive") }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OrganizeTab.TRASH -> {
                        LazyVerticalGrid(
                            columns = gridColumns,
                            contentPadding = PaddingValues(contentPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text("Deleted notes remain recoverable in Trash for 30 days.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            items(trashedNotes, key = { it.id }) { n ->
                                val daysAgo = n.trashedAt?.let { TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it) } ?: 0L
                                val remaining = (30L - daysAgo).coerceAtLeast(0L)
                                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    ListItem(
                                        headlineContent = { Text(if (n.isLocked && settings.hideLockedPreviews) "Locked Note" else n.title.ifBlank { "Untitled" }) },
                                        supportingContent = { Text("$remaining days remaining before cleanup") },
                                        trailingContent = {
                                            Row {
                                                TextButton(onClick = { scope.launch { notesRepository.restoreFromTrash(n.id) } }) { Text("Restore") }
                                                TextButton(onClick = { deleteConfirmNoteId = n.id }) {
                                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        var notebook by remember { mutableStateOf("Personal") }
        var section by remember { mutableStateOf("General") }
        var parentId by remember { mutableStateOf<String?>(null) }
        var isPrivate by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Create Folder / Section") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder Name") }, singleLine = true)
                    OutlinedTextField(value = notebook, onValueChange = { notebook = it }, label = { Text("Notebook") }, singleLine = true)
                    OutlinedTextField(value = section, onValueChange = { section = it }, label = { Text("Section") }, singleLine = true)
                    if (folders.isNotEmpty()) {
                        Text("Optional Parent Folder:", style = MaterialTheme.typography.labelMedium)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = parentId == null, onClick = { parentId = null }, label = { Text("Root") })
                            folders.forEach { f ->
                                FilterChip(selected = parentId == f.id, onClick = { parentId = f.id }, label = { Text(f.name) })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isPrivate, onCheckedChange = { isPrivate = it })
                        Text("Mark as Private Folder")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch {
                            notesRepository.saveFolder(name, parentId, notebook, section, isPrivate = isPrivate)
                        }
                    }
                    showCreateFolderDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCreateTemplateDialog) {
        var name by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Custom") }
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateTemplateDialog = false },
            title = { Text("New Custom Template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Template Name") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Default Note Title") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Template Body") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch {
                            notesRepository.saveCustomTemplate(
                                TemplateEntity(
                                    id = UUID.randomUUID().toString(),
                                    name = name.trim(),
                                    category = category.ifBlank { "Custom" },
                                    description = "User custom template",
                                    defaultTitle = title.ifBlank { name },
                                    contentTemplate = body,
                                    isBuiltIn = false
                                )
                            )
                        }
                    }
                    showCreateTemplateDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreateTemplateDialog = false }) { Text("Cancel") } }
        )
    }

    deleteConfirmNoteId?.let { targetId ->
        AlertDialog(
            onDismissRequest = { deleteConfirmNoteId = null },
            title = { Text("Delete Permanently?") },
            text = { Text("This note and its local content will be permanently erased and cannot be recovered.") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { notesRepository.deletePermanently(targetId) }
                        deleteConfirmNoteId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete Forever") }
            },
            dismissButton = { TextButton(onClick = { deleteConfirmNoteId = null }) { Text("Cancel") } }
        )
    }

    if (showAiTemplateSheet) {
        fun AiTemplateDesign.toEntity(): TemplateEntity = TemplateEntity(
            id = UUID.randomUUID().toString(),
            name = templateName.ifBlank { "AI Template" },
            category = category.ifBlank { "Custom" },
            description = description.ifBlank { designRationale },
            defaultTitle = defaultTitle.ifBlank { templateName },
            contentTemplate = contentTemplate,
            checklistTemplateJson = JSONArray(checklistItems).toString(),
            noteType = if (checklistItems.isNotEmpty() && contentTemplate.isBlank()) NoteType.CHECKLIST.name else NoteType.TEXT.name,
            colorHex = recommendedColorHex.ifBlank { settings.defaultNoteColorHex },
            isBuiltIn = false
        )

        AiTemplateArchitectSheet(
            aiRepository = aiRepository,
            aiConsentGranted = aiConsentGranted,
            onGrantConsent = onGrantAiConsent,
            primaryActionLabel = "Save & Use Now",
            secondaryActionLabel = "Save Template",
            onSecondaryAction = { design ->
                scope.launch {
                    notesRepository.saveCustomTemplate(design.toEntity())
                    showAiTemplateSheet = false
                    snackbarHostState.showSnackbar("Saved \"${design.templateName}\" to Templates.")
                }
            },
            onPrimaryAction = { design ->
                scope.launch {
                    val entity = design.toEntity()
                    notesRepository.saveCustomTemplate(entity)
                    val created = notesRepository.createNoteFromTemplate(entity, settings.defaultNoteColorHex)
                    design.suggestedTags.forEach { tag ->
                        notesRepository.addTagToNote(created.id, tag)
                    }
                    showAiTemplateSheet = false
                    onOpenNote(created.id)
                }
            },
            onDismiss = { showAiTemplateSheet = false }
        )
    }
}
