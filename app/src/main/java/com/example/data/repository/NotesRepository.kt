package com.example.data.repository

import com.example.core.security.CryptoManager
import com.example.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SearchHit(
    val note: NoteEntity,
    val matchSource: String,
    val snippet: String
)

class NotesRepository(
    private val db: AlineDatabase
) {
    private val noteDao = db.noteDao()
    private val blockDao = db.noteBlockDao()
    private val folderTagDao = db.folderTagDao()
    private val attachmentDao = db.attachmentDao()
    private val checklistReminderDao = db.checklistReminderDao()
    private val audioOcrVersionDao = db.audioOcrVersionDao()

    fun observeActiveNotes(): Flow<List<NoteEntity>> = noteDao.observeActiveNotes()
    fun observeArchivedNotes(): Flow<List<NoteEntity>> = noteDao.observeArchivedNotes()
    fun observeTrashedNotes(): Flow<List<NoteEntity>> = noteDao.observeTrashedNotes()
    fun observeFavoriteNotes(): Flow<List<NoteEntity>> = noteDao.observeFavoriteNotes()
    fun observeLockedNotes(): Flow<List<NoteEntity>> = noteDao.observeLockedNotes()
    fun observeNoteById(id: String): Flow<NoteEntity?> = noteDao.observeNoteById(id)
    fun observeAllFolders(): Flow<List<FolderEntity>> = folderTagDao.observeAllFolders()
    fun observeAllTags(): Flow<List<TagEntity>> = folderTagDao.observeAllTags()
    fun observeTagsForNote(noteId: String): Flow<List<TagEntity>> = folderTagDao.observeTagsForNote(noteId)
    fun observeAllNoteTagRefs(): Flow<List<NoteTagCrossRef>> = folderTagDao.observeAllNoteTagRefs()
    fun observeBlocksForNote(noteId: String): Flow<List<NoteBlockEntity>> = blockDao.observeBlocksForNote(noteId)
    fun observeChecklistItemsForNote(noteId: String): Flow<List<ChecklistItemEntity>> = checklistReminderDao.observeChecklistItemsForNote(noteId)
    fun observeAllChecklistItems(): Flow<List<ChecklistItemEntity>> = checklistReminderDao.observeAllChecklistItems()
    fun observeAllReminders(): Flow<List<ReminderEntity>> = checklistReminderDao.observeAllReminders()
    fun observeRemindersForNote(noteId: String): Flow<List<ReminderEntity>> = checklistReminderDao.observeRemindersForNote(noteId)
    fun observeVersionsForNote(noteId: String): Flow<List<NoteVersionEntity>> = audioOcrVersionDao.observeVersionsForNote(noteId)
    fun observeAllTemplates(): Flow<List<TemplateEntity>> = audioOcrVersionDao.observeAllTemplates()
    fun observeSyncStates(): Flow<List<SyncStateEntity>> = audioOcrVersionDao.observeSyncStates()
    fun observeLinksForNote(noteId: String): Flow<List<NoteLinkEntity>> = audioOcrVersionDao.observeLinksForNote(noteId)

    suspend fun getNoteById(id: String): NoteEntity? = noteDao.getNoteById(id)
    suspend fun getAllNotesSnapshot(): List<NoteEntity> = noteDao.getAllNotesSnapshot()
    suspend fun getAllFoldersSnapshot(): List<FolderEntity> = folderTagDao.getAllFoldersSnapshot()
    suspend fun getDirtyDrafts(): List<NoteEntity> = noteDao.getDirtyDrafts()

    suspend fun createNote(
        title: String = "",
        content: String = "",
        noteType: NoteType = NoteType.TEXT,
        folderId: String? = null,
        colorHex: String = "#FFFDF9",
        paperStyle: String = "BLANK",
        fontSizeSp: Int = 16,
        isLocked: Boolean = false,
        checklistItems: List<String> = emptyList()
    ): NoteEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val encPayload = if (isLocked && content.isNotEmpty()) CryptoManager.encryptText(content) else ""
        val storedContent = if (isLocked) "" else content
        val note = NoteEntity(
            id = id,
            title = title,
            content = storedContent,
            encryptedPayload = encPayload,
            folderId = folderId,
            colorHex = colorHex,
            paperStyle = paperStyle,
            fontSizeSp = fontSizeSp,
            noteType = noteType.name,
            isLocked = isLocked,
            wordCount = countWords(content),
            charCount = content.length,
            createdAt = now,
            modifiedAt = now
        )
        noteDao.upsertNote(note)
        if (checklistItems.isNotEmpty()) {
            val checklistId = UUID.randomUUID().toString()
            checklistReminderDao.upsertChecklist(ChecklistEntity(id = checklistId, noteId = id, title = title.ifBlank { "Checklist" }))
            val entities = checklistItems.mapIndexed { idx, text ->
                ChecklistItemEntity(checklistId = checklistId, noteId = id, text = text, sortOrder = idx)
            }
            checklistReminderDao.upsertChecklistItems(entities)
        }
        markPendingSync("NOTE", id, note.version)
        rebuildFtsForNote(id)
        note
    }

    suspend fun saveNoteEdits(
        noteId: String,
        title: String,
        content: String,
        richSpanJson: String? = null,
        fontSizeSp: Int? = null,
        fontStyle: String? = null,
        textAlign: String? = null,
        colorHex: String? = null,
        coverStyle: String? = null,
        paperStyle: String? = null,
        createVersionSnapshot: Boolean = false,
        changeSummary: String = "Auto-saved"
    ) = withContext(Dispatchers.IO) {
        val existing = noteDao.getNoteById(noteId) ?: return@withContext
        val now = System.currentTimeMillis()
        val encrypted = if (existing.isLocked) CryptoManager.encryptText(content) else ""
        val storedContent = if (existing.isLocked) "" else content
        val nextVersion = existing.version + 1
        val updated = existing.copy(
            title = title,
            content = storedContent,
            richSpanJson = richSpanJson ?: existing.richSpanJson,
            encryptedPayload = encrypted,
            fontSizeSp = fontSizeSp ?: existing.fontSizeSp,
            fontStyle = fontStyle ?: existing.fontStyle,
            textAlign = textAlign ?: existing.textAlign,
            colorHex = colorHex ?: existing.colorHex,
            coverStyle = coverStyle ?: existing.coverStyle,
            paperStyle = paperStyle ?: existing.paperStyle,
            wordCount = countWords(content),
            charCount = content.length,
            version = nextVersion,
            isDraftDirty = false,
            syncStatus = "PENDING_SYNC",
            modifiedAt = now
        )
        noteDao.upsertNote(updated)

        if (createVersionSnapshot && !existing.isLocked) {
            audioOcrVersionDao.upsertVersion(
                NoteVersionEntity(
                    noteId = noteId,
                    titleSnapshot = title,
                    contentSnapshot = content,
                    richSpanSnapshotJson = updated.richSpanJson,
                    versionNumber = nextVersion,
                    changeSummary = changeSummary,
                    createdAt = now
                )
            )
        }
        updateWikiLinks(noteId, content)
        markPendingSync("NOTE", noteId, nextVersion)
        rebuildFtsForNote(noteId)
    }

    suspend fun markDraftDirty(noteId: String, dirty: Boolean) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isDraftDirty = dirty))
    }

    fun getDecryptedContent(note: NoteEntity): String {
        return if (note.isLocked && note.encryptedPayload.isNotEmpty()) {
            CryptoManager.decryptText(note.encryptedPayload)
        } else {
            note.content
        }
    }

    suspend fun setNoteLocked(noteId: String, locked: Boolean, currentPlainContent: String? = null) = withContext(Dispatchers.IO) {
        val existing = noteDao.getNoteById(noteId) ?: return@withContext
        if (existing.isLocked == locked) return@withContext
        val plain = currentPlainContent ?: getDecryptedContent(existing)
        val updated = if (locked) {
            existing.copy(
                isLocked = true,
                encryptedPayload = CryptoManager.encryptText(plain),
                content = "",
                modifiedAt = System.currentTimeMillis()
            )
        } else {
            existing.copy(
                isLocked = false,
                content = plain,
                encryptedPayload = "",
                modifiedAt = System.currentTimeMillis()
            )
        }
        noteDao.upsertNote(updated)
        rebuildFtsForNote(noteId)
    }

    suspend fun togglePin(noteId: String) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isPinned = !existing.isPinned, modifiedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
    }

    suspend fun toggleFavorite(noteId: String) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isFavorite = !existing.isFavorite, modifiedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
    }

    suspend fun setArchived(noteId: String, archived: Boolean) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isArchived = archived, isPinned = if (archived) false else existing.isPinned, modifiedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
    }

    suspend fun moveToTrash(noteId: String) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isTrashed = true, isPinned = false, trashedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
    }

    suspend fun restoreFromTrash(noteId: String) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(isTrashed = false, trashedAt = null, modifiedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
        rebuildFtsForNote(noteId)
    }

    suspend fun deletePermanently(noteId: String) = withContext(Dispatchers.IO) {
        noteDao.deleteNotePermanently(noteId)
        noteDao.deleteFtsByNoteId(noteId)
        blockDao.deleteBlocksForNote(noteId)
        audioOcrVersionDao.upsertSyncState(
            SyncStateEntity(entityType = "NOTE", entityId = noteId, pendingAction = "DELETE")
        )
    }

    suspend fun duplicateNote(noteId: String): NoteEntity? = withContext(Dispatchers.IO) {
        val source = noteDao.getNoteById(noteId) ?: return@withContext null
        val plain = getDecryptedContent(source)
        val copy = createNote(
            title = if (source.title.isBlank()) "Copy" else "${source.title} (Copy)",
            content = plain,
            noteType = NoteType.entries.firstOrNull { it.name == source.noteType } ?: NoteType.TEXT,
            folderId = source.folderId,
            colorHex = source.colorHex,
            paperStyle = source.paperStyle,
            fontSizeSp = source.fontSizeSp,
            isLocked = source.isLocked
        )
        val items = checklistReminderDao.getChecklistItemsForNote(noteId)
        if (items.isNotEmpty()) {
            val cid = UUID.randomUUID().toString()
            checklistReminderDao.upsertChecklist(ChecklistEntity(id = cid, noteId = copy.id, title = copy.title))
            checklistReminderDao.upsertChecklistItems(
                items.map { it.copy(id = UUID.randomUUID().toString(), checklistId = cid, noteId = copy.id) }
            )
        }
        copy
    }

    suspend fun copyNoteContentToAnotherNote(sourceNoteId: String, targetNoteId: String) = withContext(Dispatchers.IO) {
        val src = noteDao.getNoteById(sourceNoteId) ?: return@withContext
        val dst = noteDao.getNoteById(targetNoteId) ?: return@withContext
        val srcText = getDecryptedContent(src)
        val dstText = getDecryptedContent(dst)
        val merged = if (dstText.isBlank()) srcText else "$dstText\n\n---\n\n$srcText"
        saveNoteEdits(targetNoteId, dst.title, merged, createVersionSnapshot = true, changeSummary = "Merged content from ${src.title}")
    }

    suspend fun moveNoteToFolder(noteId: String, folderId: String?) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.upsertNote(existing.copy(folderId = folderId, modifiedAt = System.currentTimeMillis()))
        markPendingSync("NOTE", noteId, existing.version)
        rebuildFtsForNote(noteId)
    }

    suspend fun bulkMoveToFolder(noteIds: List<String>, folderId: String?) {
        noteIds.forEach { moveNoteToFolder(it, folderId) }
    }

    suspend fun bulkArchive(noteIds: List<String>) {
        noteIds.forEach { setArchived(it, true) }
    }

    suspend fun bulkTrash(noteIds: List<String>) {
        noteIds.forEach { moveToTrash(it) }
    }

    suspend fun bulkTag(noteIds: List<String>, tagName: String) {
        noteIds.forEach { addTagToNote(it, tagName) }
    }

    suspend fun saveFolder(name: String, parentId: String? = null, notebookName: String = "Personal", sectionName: String = "Main", colorHex: String = "#1B3B5A", isPrivate: Boolean = false): FolderEntity {
        val folder = FolderEntity(
            name = name.trim(),
            parentId = parentId,
            notebookName = notebookName,
            sectionName = sectionName,
            colorHex = colorHex,
            isPrivate = isPrivate
        )
        folderTagDao.upsertFolder(folder)
        markPendingSync("FOLDER", folder.id, 1)
        return folder
    }

    suspend fun deleteFolder(folderId: String) {
        val notes = noteDao.getAllNotesSnapshot().filter { it.folderId == folderId }
        notes.forEach { noteDao.upsertNote(it.copy(folderId = null)) }
        folderTagDao.deleteFolderById(folderId)
    }

    suspend fun addTagToNote(noteId: String, rawTagName: String) {
        val clean = rawTagName.trim().removePrefix("#")
        if (clean.isBlank()) return
        val existing = folderTagDao.getTagByName(clean)
        val tagId = if (existing != null) existing.id else {
            val created = TagEntity(name = clean)
            folderTagDao.insertTag(created)
            folderTagDao.getTagByName(clean)?.id ?: created.id
        }
        folderTagDao.insertNoteTag(NoteTagCrossRef(noteId = noteId, tagId = tagId))
        rebuildFtsForNote(noteId)
    }

    suspend fun removeTagFromNote(noteId: String, tagId: String) {
        folderTagDao.removeNoteTag(noteId, tagId)
        rebuildFtsForNote(noteId)
    }

    suspend fun addChecklistItem(noteId: String, text: String, priority: PriorityLevel = PriorityLevel.MEDIUM, dueDateMillis: Long? = null, parentItemId: String? = null) {
        val existing = checklistReminderDao.getChecklistItemsForNote(noteId)
        val checklistId = existing.firstOrNull()?.checklistId ?: UUID.randomUUID().toString().also {
            checklistReminderDao.upsertChecklist(ChecklistEntity(id = it, noteId = noteId))
        }
        val item = ChecklistItemEntity(
            checklistId = checklistId,
            noteId = noteId,
            text = text,
            priority = priority.name,
            dueDateMillis = dueDateMillis,
            parentItemId = parentItemId,
            sortOrder = existing.size
        )
        checklistReminderDao.upsertChecklistItem(item)
        rebuildFtsForNote(noteId)
    }

    suspend fun toggleChecklistItem(item: ChecklistItemEntity) {
        checklistReminderDao.upsertChecklistItem(item.copy(isChecked = !item.isChecked))
    }

    suspend fun deleteChecklistItem(item: ChecklistItemEntity) {
        checklistReminderDao.deleteChecklistItemById(item.id)
    }

    suspend fun saveReminder(reminder: ReminderEntity) {
        checklistReminderDao.upsertReminder(reminder)
    }

    suspend fun deleteReminder(id: String) {
        checklistReminderDao.deleteReminderById(id)
    }

    suspend fun restoreVersion(noteId: String, version: NoteVersionEntity) = withContext(Dispatchers.IO) {
        val current = noteDao.getNoteById(noteId) ?: return@withContext
        val currentPlain = getDecryptedContent(current)
        audioOcrVersionDao.upsertVersion(
            NoteVersionEntity(
                noteId = noteId,
                titleSnapshot = current.title,
                contentSnapshot = currentPlain,
                richSpanSnapshotJson = current.richSpanJson,
                versionNumber = current.version,
                changeSummary = "Safety snapshot before restoring v${version.versionNumber}"
            )
        )
        saveNoteEdits(
            noteId = noteId,
            title = version.titleSnapshot,
            content = version.contentSnapshot,
            richSpanJson = version.richSpanSnapshotJson,
            createVersionSnapshot = true,
            changeSummary = "Restored from v${version.versionNumber}"
        )
    }

    suspend fun saveCustomTemplate(template: TemplateEntity) {
        audioOcrVersionDao.upsertTemplate(template.copy(isBuiltIn = false))
    }

    suspend fun deleteCustomTemplate(id: String) {
        audioOcrVersionDao.deleteCustomTemplate(id)
    }

    suspend fun createNoteFromTemplate(template: TemplateEntity, defaultColorHex: String): NoteEntity {
        val items: List<String> = runCatching {
            val arr = JSONArray(template.checklistTemplateJson)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
        return createNote(
            title = template.defaultTitle,
            content = template.contentTemplate,
            noteType = NoteType.entries.firstOrNull { it.name == template.noteType } ?: NoteType.TEXT,
            colorHex = template.colorHex.ifBlank { defaultColorHex },
            isLocked = template.isPrivate,
            checklistItems = items
        )
    }

    suspend fun saveBlock(block: NoteBlockEntity) {
        blockDao.upsertBlock(block)
        rebuildFtsForNote(block.noteId)
    }

    suspend fun deleteBlock(blockId: String, noteId: String) {
        blockDao.deleteBlockById(blockId)
        rebuildFtsForNote(noteId)
    }

    suspend fun searchGlobal(
        query: String,
        noteTypeFilter: String? = null,
        folderIdFilter: String? = null,
        tagNameFilter: String? = null,
        fromDateMillis: Long? = null
    ): List<SearchHit> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val foldersMap = folderTagDao.getAllFoldersSnapshot().associateBy { it.id }
        val allTagRefs = folderTagDao.getAllNoteTagRefsSnapshot()
        val tagsMap = folderTagDao.getAllTagsSnapshot().associateBy { it.id }

        val candidateNotes = if (trimmed.isBlank()) {
            noteDao.getAllNotesSnapshot().filter { !it.isTrashed && !it.isLocked }
        } else {
            val sanitizedFts = trimmed.split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .joinToString(" ") { token ->
                    val safe = token.replace(Regex("[^\\p{L}\\p{N}_]"), "")
                    if (safe.isNotEmpty()) "$safe*" else ""
                }.trim()
            val ftsHits = if (sanitizedFts.isNotEmpty()) {
                runCatching { noteDao.searchNotesFts(sanitizedFts) }.getOrDefault(emptyList())
            } else emptyList()
            val fallbackHits = noteDao.searchNotesFallback(trimmed)
            (ftsHits + fallbackHits).distinctBy { it.id }
        }

        val filtered = candidateNotes.filter { note ->
            if (note.isLocked || note.isTrashed) return@filter false
            if (noteTypeFilter != null && note.noteType != noteTypeFilter) return@filter false
            if (folderIdFilter != null && note.folderId != folderIdFilter) return@filter false
            if (fromDateMillis != null && note.modifiedAt < fromDateMillis) return@filter false
            if (tagNameFilter != null) {
                val noteTagNames = allTagRefs.filter { it.noteId == note.id }.mapNotNull { tagsMap[it.tagId]?.name }
                if (!noteTagNames.any { it.equals(tagNameFilter, ignoreCase = true) }) return@filter false
            }
            true
        }

        filtered.map { note ->
            val fts = noteDao.getFtsForNote(note.id)
            val qLower = trimmed.lowercase()
            val source = when {
                trimmed.isBlank() -> "All"
                note.title.lowercase().contains(qLower) -> "Title"
                note.content.lowercase().contains(qLower) -> "Body"
                (fts?.ocrText?.lowercase()?.contains(qLower) == true) -> "OCR"
                (fts?.pdfText?.lowercase()?.contains(qLower) == true) -> "PDF"
                (fts?.transcriptText?.lowercase()?.contains(qLower) == true) -> "Transcript"
                (fts?.handwritingText?.lowercase()?.contains(qLower) == true) -> "Handwriting"
                (fts?.attachmentNames?.lowercase()?.contains(qLower) == true) -> "Attachment"
                (fts?.tagsText?.lowercase()?.contains(qLower) == true) -> "Tag"
                (fts?.folderName?.lowercase()?.contains(qLower) == true) -> "Folder"
                (fts?.dateText?.lowercase()?.contains(qLower) == true) -> "Date"
                else -> "Note"
            }
            val rawText = when (source) {
                "OCR" -> fts?.ocrText.orEmpty()
                "PDF" -> fts?.pdfText.orEmpty()
                "Transcript" -> fts?.transcriptText.orEmpty()
                "Handwriting" -> fts?.handwritingText.orEmpty()
                "Attachment" -> fts?.attachmentNames.orEmpty()
                "Tag" -> fts?.tagsText.orEmpty()
                "Folder" -> foldersMap[note.folderId]?.name.orEmpty()
                else -> note.content
            }
            SearchHit(note = note, matchSource = source, snippet = buildSnippet(rawText, trimmed))
        }
    }

    suspend fun rebuildFtsForNote(noteId: String) = withContext(Dispatchers.IO) {
        val note = noteDao.getNoteById(noteId) ?: return@withContext
        if (note.isLocked) {
            noteDao.deleteFtsByNoteId(noteId)
            return@withContext
        }
        val tags = folderTagDao.getTagsForNote(noteId).joinToString(" ") { it.name }
        val folderName = note.folderId?.let { folderTagDao.getFolderById(it)?.name }.orEmpty()
        val attachments = attachmentDao.getAttachmentsForNote(noteId)
        val ocr = audioOcrVersionDao.getOcrForNote(noteId).joinToString("\n") { it.extractedText }
        val pdfText = attachments.filter { it.attachmentType == "PDF" }.joinToString("\n") { it.extractedText }
        val otherExtracted = attachments.filter { it.attachmentType != "PDF" }.joinToString("\n") { it.extractedText }
        val transcripts = audioOcrVersionDao.getTranscriptsForNote(noteId).joinToString("\n") { it.fullText }
        val attachmentNames = attachments.joinToString(" ") { it.fileName }
        val blocksText = blockDao.getBlocksForNote(noteId).joinToString("\n") { it.content }
        val checklistText = checklistReminderDao.getChecklistItemsForNote(noteId).joinToString(" ") { it.text }
        val dateText = SimpleDateFormat("yyyy-MM-dd dd MMM yyyy", Locale.getDefault()).format(Date(note.modifiedAt))

        noteDao.upsertFts(
            NoteFtsEntity(
                noteId = noteId,
                title = note.title,
                body = "${note.content}\n$blocksText\n$checklistText\n$otherExtracted",
                tagsText = tags,
                folderName = folderName,
                ocrText = ocr,
                pdfText = pdfText,
                handwritingText = if (note.noteType == NoteType.DRAWING.name) note.content else "",
                transcriptText = transcripts,
                attachmentNames = attachmentNames,
                dateText = dateText
            )
        )
    }

    private suspend fun updateWikiLinks(sourceNoteId: String, content: String) {
        audioOcrVersionDao.clearOutgoingLinks(sourceNoteId)
        val regex = Regex("\\[\\[([^\\]]+)]]")
        val matches = regex.findAll(content).map { it.groupValues[1].trim() }.toSet()
        if (matches.isEmpty()) return
        val allNotes = noteDao.getAllNotesSnapshot()
        matches.forEach { titleQuery ->
            val target = allNotes.firstOrNull { it.id != sourceNoteId && it.title.equals(titleQuery, ignoreCase = true) }
            if (target != null) {
                audioOcrVersionDao.upsertNoteLink(NoteLinkEntity(sourceNoteId = sourceNoteId, targetNoteId = target.id))
            }
        }
    }

    suspend fun markPendingSync(entityType: String, entityId: String, version: Int) {
        audioOcrVersionDao.upsertSyncState(
            SyncStateEntity(
                entityType = entityType,
                entityId = entityId,
                pendingAction = "UPSERT",
                localVersion = version
            )
        )
    }

    private fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return trimmed.split(Regex("\\s+")).size
    }

    private fun buildSnippet(text: String, query: String): String {
        val clean = text.replace("\n", " ").trim()
        if (clean.isEmpty()) return ""
        if (query.isBlank()) return clean.take(120)
        val idx = clean.indexOf(query, ignoreCase = true)
        if (idx < 0) return clean.take(120)
        val start = (idx - 35).coerceAtLeast(0)
        val end = (idx + query.length + 65).coerceAtMost(clean.length)
        return (if (start > 0) "…" else "") + clean.substring(start, end) + (if (end < clean.length) "…" else "")
    }
}
