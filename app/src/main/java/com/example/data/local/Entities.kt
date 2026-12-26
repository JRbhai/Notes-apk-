package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

enum class NoteType {
    TEXT, DRAWING, SCAN, VOICE, PDF, CHECKLIST
}

enum class BlockType {
    TEXT, HEADING, SUBHEADING, BULLET, NUMBERED, CHECKLIST, QUOTE, CODE, DIVIDER, TABLE, LINK, IMAGE, DRAWING, AUDIO, FILE
}

enum class PriorityLevel(val labelEn: String, val labelHi: String) {
    HIGH("High", "उच्च"),
    MEDIUM("Medium", "मध्यम"),
    LOW("Low", "कम");

    companion object {
        fun fromName(name: String): PriorityLevel = entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

enum class RepeatType(val labelEn: String, val labelHi: String) {
    ONE_TIME("One-time", "एक बार"),
    DAILY("Daily", "दैनिक"),
    WEEKLY("Weekly", "साप्ताहिक"),
    MONTHLY("Monthly", "मासिक"),
    CUSTOM("Custom", "कस्टम");

    companion object {
        fun fromName(name: String): RepeatType = entries.firstOrNull { it.name == name } ?: ONE_TIME
    }
}

@Entity(
    tableName = "notes",
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["modifiedAt"]),
        Index(value = ["isPinned", "isTrashed", "isArchived"])
    ]
)
data class NoteEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val richSpanJson: String = "[]",
    val encryptedPayload: String = "",
    val folderId: String? = null,
    val notebookName: String = "General",
    val sectionName: String = "Notes",
    val colorHex: String = "#FFFDF9",
    val coverStyle: String = "NONE",
    val noteType: String = NoteType.TEXT.name,
    val fontSizeSp: Int = 16,
    val fontStyle: String = "DEFAULT",
    val textAlign: String = "LEFT",
    val paperStyle: String = "BLANK",
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val isArchived: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val wordCount: Int = 0,
    val charCount: Int = 0,
    val version: Int = 1,
    val isDraftDirty: Boolean = false,
    val syncStatus: String = "LOCAL_ONLY",
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "note_blocks",
    indices = [Index(value = ["noteId"])]
)
data class NoteBlockEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val blockType: String = BlockType.TEXT.name,
    val content: String = "",
    val metadataJson: String = "{}",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "folders",
    indices = [Index(value = ["parentId"])]
)
data class FolderEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentId: String? = null,
    val notebookName: String = "Personal",
    val sectionName: String = "Main",
    val colorHex: String = "#1B3B5A",
    val iconName: String = "FOLDER",
    val isPrivate: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorHex: String = "#2A9D8F",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "note_tags",
    primaryKeys = ["noteId", "tagId"],
    indices = [Index(value = ["tagId"])]
)
data class NoteTagCrossRef(
    val noteId: String,
    val tagId: String
)

@Entity(
    tableName = "attachments",
    indices = [Index(value = ["noteId"])]
)
data class AttachmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val fileName: String,
    val mimeType: String,
    val attachmentType: String, // IMAGE, VIDEO, AUDIO, PDF, DOCX, XLSX, TXT, LINK, OTHER
    val localPath: String,
    val thumbnailPath: String? = null,
    val fileSizeBytes: Long = 0L,
    val extractedText: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "drawing_strokes",
    indices = [Index(value = ["noteId", "pageIndex"])]
)
data class DrawingStrokeEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val pageIndex: Int = 0,
    val toolType: String = "PEN", // PEN, PENCIL, BRUSH, HIGHLIGHTER, LINE, ARROW, CIRCLE, RECTANGLE, TRIANGLE
    val colorHex: String = "#161C24",
    val strokeWidth: Float = 6f,
    val alpha: Float = 1f,
    val pointsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "checklists",
    indices = [Index(value = ["noteId"])]
)
data class ChecklistEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val title: String = "Checklist",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "checklist_items",
    indices = [Index(value = ["checklistId"]), Index(value = ["noteId"])]
)
data class ChecklistItemEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val checklistId: String,
    val noteId: String,
    val text: String,
    val isChecked: Boolean = false,
    val priority: String = PriorityLevel.MEDIUM.name,
    val dueDateMillis: Long? = null,
    val parentItemId: String? = null,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "reminders",
    indices = [Index(value = ["noteId"]), Index(value = ["triggerAtMillis"])]
)
data class ReminderEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val title: String,
    val triggerAtMillis: Long,
    val repeatType: String = RepeatType.ONE_TIME.name,
    val repeatIntervalDays: Int = 1,
    val priority: String = PriorityLevel.MEDIUM.name,
    val isCompleted: Boolean = false,
    val isSnoozed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "audio_recordings",
    indices = [Index(value = ["noteId"])]
)
data class AudioRecordingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val filePath: String,
    val durationMillis: Long = 0L,
    val waveformJson: String = "[]",
    val isRecovered: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "transcripts",
    indices = [Index(value = ["noteId"]), Index(value = ["recordingId"])]
)
data class TranscriptEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val recordingId: String,
    val noteId: String,
    val language: String = "hi-IN",
    val fullText: String = "",
    val segmentsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ocr_results",
    indices = [Index(value = ["noteId"])]
)
data class OcrResultEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val attachmentId: String? = null,
    val sourceImagePath: String,
    val extractedText: String,
    val lowConfidenceSpansJson: String = "[]",
    val language: String = "hi+en",
    val isBusinessCard: Boolean = false,
    val extractedContactJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "note_versions",
    indices = [Index(value = ["noteId", "createdAt"])]
)
data class NoteVersionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val titleSnapshot: String,
    val contentSnapshot: String,
    val richSpanSnapshotJson: String = "[]",
    val versionNumber: Int,
    val changeSummary: String = "Auto-saved snapshot",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: String,
    val description: String,
    val defaultTitle: String,
    val contentTemplate: String,
    val checklistTemplateJson: String = "[]",
    val noteType: String = NoteType.TEXT.name,
    val colorHex: String = "#FFFDF9",
    val isBuiltIn: Boolean = false,
    val isPrivate: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_state", indices = [Index(value = ["entityType", "entityId"], unique = true)])
data class SyncStateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entityType: String, // NOTE, FOLDER
    val entityId: String,
    val pendingAction: String = "UPSERT", // NONE, UPSERT, DELETE
    val localVersion: Int = 1,
    val remoteVersion: Int = 0,
    val lastSyncedAt: Long = 0L,
    val conflictCopyNoteId: String? = null,
    val errorMessage: String? = null
)

@Entity(
    tableName = "note_links",
    primaryKeys = ["sourceNoteId", "targetNoteId"],
    indices = [Index(value = ["targetNoteId"])]
)
data class NoteLinkEntity(
    val sourceNoteId: String,
    val targetNoteId: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Fts4
@Entity(tableName = "notes_fts")
data class NoteFtsEntity(
    @ColumnInfo(name = "noteId") val noteId: String,
    val title: String,
    val body: String,
    val tagsText: String,
    val folderName: String,
    val ocrText: String,
    val pdfText: String,
    val handwritingText: String,
    val transcriptText: String,
    val attachmentNames: String,
    val dateText: String
)
