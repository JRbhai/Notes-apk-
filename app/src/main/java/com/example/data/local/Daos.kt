package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE isTrashed = 0 AND isArchived = 0 ORDER BY isPinned DESC, modifiedAt DESC")
    fun observeActiveNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isArchived = 1 AND isTrashed = 0 ORDER BY modifiedAt DESC")
    fun observeArchivedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isTrashed = 1 ORDER BY trashedAt DESC")
    fun observeTrashedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isFavorite = 1 AND isTrashed = 0 ORDER BY modifiedAt DESC")
    fun observeFavoriteNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isLocked = 1 AND isTrashed = 0 ORDER BY modifiedAt DESC")
    fun observeLockedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isDraftDirty = 1 AND isTrashed = 0")
    suspend fun getDirtyDrafts(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observeNoteById(id: String): Flow<NoteEntity?>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: String): NoteEntity?

    @Query("SELECT * FROM notes")
    suspend fun getAllNotesSnapshot(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotes(notes: List<NoteEntity>)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNotePermanently(id: String)

    @Query("SELECT COUNT(*) FROM notes WHERE isTrashed = 0")
    fun observeActiveNoteCount(): Flow<Int>

    // FTS Search (joins notes_fts -> notes, excluding locked notes from content matching when locked)
    @Query("""
        SELECT n.* FROM notes n
        INNER JOIN notes_fts f ON n.id = f.noteId
        WHERE notes_fts MATCH :ftsQuery
          AND n.isTrashed = 0
          AND n.isLocked = 0
        ORDER BY n.isPinned DESC, n.modifiedAt DESC
    """)
    suspend fun searchNotesFts(ftsQuery: String): List<NoteEntity>

    @Query("""
        SELECT * FROM notes
        WHERE isTrashed = 0 AND isLocked = 0
          AND (title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%')
        ORDER BY isPinned DESC, modifiedAt DESC
    """)
    suspend fun searchNotesFallback(query: String): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(fts: NoteFtsEntity)

    @Query("DELETE FROM notes_fts WHERE noteId = :noteId")
    suspend fun deleteFtsByNoteId(noteId: String)

    @Query("SELECT * FROM notes_fts WHERE noteId = :noteId LIMIT 1")
    suspend fun getFtsForNote(noteId: String): NoteFtsEntity?
}

@Dao
interface NoteBlockDao {
    @Query("SELECT * FROM note_blocks WHERE noteId = :noteId ORDER BY sortOrder ASC")
    fun observeBlocksForNote(noteId: String): Flow<List<NoteBlockEntity>>

    @Query("SELECT * FROM note_blocks WHERE noteId = :noteId ORDER BY sortOrder ASC")
    suspend fun getBlocksForNote(noteId: String): List<NoteBlockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlock(block: NoteBlockEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlocks(blocks: List<NoteBlockEntity>)

    @Query("DELETE FROM note_blocks WHERE id = :id")
    suspend fun deleteBlockById(id: String)

    @Query("DELETE FROM note_blocks WHERE noteId = :noteId")
    suspend fun deleteBlocksForNote(noteId: String)
}

@Dao
interface FolderTagDao {
    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, name ASC")
    fun observeAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun getAllFoldersSnapshot(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun getFolderById(id: String): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolders(folders: List<FolderEntity>)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolderById(id: String)

    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags")
    suspend fun getAllTagsSnapshot(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE name = :name LIMIT 1")
    suspend fun getTagByName(name: String): TagEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTags(tags: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNoteTag(crossRef: NoteTagCrossRef)

    @Query("DELETE FROM note_tags WHERE noteId = :noteId AND tagId = :tagId")
    suspend fun removeNoteTag(noteId: String, tagId: String)

    @Query("""
        SELECT t.* FROM tags t
        INNER JOIN note_tags nt ON t.id = nt.tagId
        WHERE nt.noteId = :noteId
        ORDER BY t.name ASC
    """)
    fun observeTagsForNote(noteId: String): Flow<List<TagEntity>>

    @Query("""
        SELECT t.* FROM tags t
        INNER JOIN note_tags nt ON t.id = nt.tagId
        WHERE nt.noteId = :noteId
    """)
    suspend fun getTagsForNote(noteId: String): List<TagEntity>

    @Query("SELECT * FROM note_tags")
    fun observeAllNoteTagRefs(): Flow<List<NoteTagCrossRef>>

    @Query("SELECT * FROM note_tags")
    suspend fun getAllNoteTagRefsSnapshot(): List<NoteTagCrossRef>
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY addedAt DESC")
    fun observeAttachmentsForNote(noteId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY addedAt DESC")
    suspend fun getAttachmentsForNote(noteId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments")
    fun observeAllAttachments(): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments")
    suspend fun getAllAttachmentsSnapshot(): List<AttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(attachment: AttachmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachments(attachments: List<AttachmentEntity>)

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun deleteAttachmentById(id: String)
}

@Dao
interface DrawingDao {
    @Query("SELECT * FROM drawing_strokes WHERE noteId = :noteId AND pageIndex = :pageIndex ORDER BY createdAt ASC")
    fun observeStrokes(noteId: String, pageIndex: Int): Flow<List<DrawingStrokeEntity>>

    @Query("SELECT * FROM drawing_strokes WHERE noteId = :noteId ORDER BY pageIndex ASC, createdAt ASC")
    fun observeAllStrokesForNote(noteId: String): Flow<List<DrawingStrokeEntity>>

    @Query("SELECT * FROM drawing_strokes WHERE noteId = :noteId ORDER BY pageIndex ASC, createdAt ASC")
    suspend fun getAllStrokesForNote(noteId: String): List<DrawingStrokeEntity>

    @Query("SELECT * FROM drawing_strokes")
    suspend fun getAllStrokesSnapshot(): List<DrawingStrokeEntity>

    @Query("SELECT COALESCE(MAX(pageIndex), 0) FROM drawing_strokes WHERE noteId = :noteId")
    suspend fun getMaxPageIndex(noteId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStroke(stroke: DrawingStrokeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStrokes(strokes: List<DrawingStrokeEntity>)

    @Query("DELETE FROM drawing_strokes WHERE id = :id")
    suspend fun deleteStrokeById(id: String)

    @Query("DELETE FROM drawing_strokes WHERE noteId = :noteId AND pageIndex = :pageIndex")
    suspend fun clearPageStrokes(noteId: String, pageIndex: Int)

    @Query("UPDATE drawing_strokes SET pageIndex = pageIndex - 1 WHERE noteId = :noteId AND pageIndex > :deletedPageIndex")
    suspend fun shiftPagesAfterDelete(noteId: String, deletedPageIndex: Int)

    @androidx.room.Transaction
    suspend fun replacePageStrokes(noteId: String, pageIndex: Int, strokes: List<DrawingStrokeEntity>) {
        clearPageStrokes(noteId, pageIndex)
        if (strokes.isNotEmpty()) {
            upsertStrokes(strokes)
        }
    }

    @androidx.room.Transaction
    suspend fun deletePageAndShift(noteId: String, pageIndex: Int) {
        clearPageStrokes(noteId, pageIndex)
        shiftPagesAfterDelete(noteId, pageIndex)
    }
}

@Dao
interface ChecklistReminderDao {
    @Query("SELECT * FROM checklists WHERE noteId = :noteId")
    fun observeChecklistsForNote(noteId: String): Flow<List<ChecklistEntity>>

    @Query("SELECT * FROM checklist_items WHERE noteId = :noteId ORDER BY sortOrder ASC")
    fun observeChecklistItemsForNote(noteId: String): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM checklist_items WHERE noteId = :noteId ORDER BY sortOrder ASC")
    suspend fun getChecklistItemsForNote(noteId: String): List<ChecklistItemEntity>

    @Query("SELECT * FROM checklist_items ORDER BY isChecked ASC, sortOrder ASC")
    fun observeAllChecklistItems(): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM checklists")
    suspend fun getAllChecklistsSnapshot(): List<ChecklistEntity>

    @Query("SELECT * FROM checklist_items")
    suspend fun getAllChecklistItemsSnapshot(): List<ChecklistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklist(checklist: ChecklistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItem(item: ChecklistItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItems(items: List<ChecklistItemEntity>)

    @Query("DELETE FROM checklist_items WHERE id = :id")
    suspend fun deleteChecklistItemById(id: String)

    @Query("SELECT * FROM reminders ORDER BY isCompleted ASC, triggerAtMillis ASC")
    fun observeAllReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE noteId = :noteId ORDER BY triggerAtMillis ASC")
    fun observeRemindersForNote(noteId: String): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders")
    suspend fun getAllRemindersSnapshot(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun getReminderById(id: String): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminders(reminders: List<ReminderEntity>)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminderById(id: String)
}

@Dao
interface AudioOcrVersionDao {
    @Query("SELECT * FROM audio_recordings WHERE noteId = :noteId ORDER BY createdAt DESC")
    fun observeRecordingsForNote(noteId: String): Flow<List<AudioRecordingEntity>>

    @Query("SELECT * FROM audio_recordings")
    suspend fun getAllRecordingsSnapshot(): List<AudioRecordingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecording(rec: AudioRecordingEntity)

    @Query("SELECT * FROM transcripts WHERE noteId = :noteId ORDER BY createdAt DESC")
    fun observeTranscriptsForNote(noteId: String): Flow<List<TranscriptEntity>>

    @Query("SELECT * FROM transcripts WHERE noteId = :noteId")
    suspend fun getTranscriptsForNote(noteId: String): List<TranscriptEntity>

    @Query("SELECT * FROM transcripts")
    suspend fun getAllTranscriptsSnapshot(): List<TranscriptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTranscript(transcript: TranscriptEntity)

    @Query("SELECT * FROM ocr_results WHERE noteId = :noteId ORDER BY createdAt DESC")
    fun observeOcrForNote(noteId: String): Flow<List<OcrResultEntity>>

    @Query("SELECT * FROM ocr_results WHERE noteId = :noteId")
    suspend fun getOcrForNote(noteId: String): List<OcrResultEntity>

    @Query("SELECT * FROM ocr_results")
    suspend fun getAllOcrSnapshot(): List<OcrResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrResult(ocr: OcrResultEntity)

    @Query("SELECT * FROM note_versions WHERE noteId = :noteId ORDER BY createdAt DESC")
    fun observeVersionsForNote(noteId: String): Flow<List<NoteVersionEntity>>

    @Query("SELECT * FROM note_versions")
    suspend fun getAllVersionsSnapshot(): List<NoteVersionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVersion(version: NoteVersionEntity)

    @Query("SELECT * FROM templates ORDER BY isBuiltIn DESC, name ASC")
    fun observeAllTemplates(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM templates")
    suspend fun getAllTemplatesSnapshot(): List<TemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: TemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplates(templates: List<TemplateEntity>)

    @Query("DELETE FROM templates WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustomTemplate(id: String)

    @Query("SELECT * FROM sync_state")
    fun observeSyncStates(): Flow<List<SyncStateEntity>>

    @Query("SELECT * FROM sync_state WHERE pendingAction != 'NONE'")
    suspend fun getPendingSyncStates(): List<SyncStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE entityId = :entityId")
    suspend fun deleteSyncStateByEntityId(entityId: String)

    @Query("SELECT * FROM note_links WHERE sourceNoteId = :noteId OR targetNoteId = :noteId")
    fun observeLinksForNote(noteId: String): Flow<List<NoteLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNoteLink(link: NoteLinkEntity)

    @Query("DELETE FROM note_links WHERE sourceNoteId = :sourceNoteId")
    suspend fun clearOutgoingLinks(sourceNoteId: String)
}
