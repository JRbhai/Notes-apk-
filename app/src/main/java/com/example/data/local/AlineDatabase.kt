package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        NoteEntity::class,
        NoteBlockEntity::class,
        FolderEntity::class,
        TagEntity::class,
        NoteTagCrossRef::class,
        AttachmentEntity::class,
        DrawingStrokeEntity::class,
        ChecklistEntity::class,
        ChecklistItemEntity::class,
        ReminderEntity::class,
        AudioRecordingEntity::class,
        TranscriptEntity::class,
        OcrResultEntity::class,
        NoteVersionEntity::class,
        TemplateEntity::class,
        SyncStateEntity::class,
        NoteLinkEntity::class,
        NoteFtsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AlineDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun noteBlockDao(): NoteBlockDao
    abstract fun folderTagDao(): FolderTagDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun drawingDao(): DrawingDao
    abstract fun checklistReminderDao(): ChecklistReminderDao
    abstract fun audioOcrVersionDao(): AudioOcrVersionDao

    companion object {
        @Volatile
        private var INSTANCE: AlineDatabase? = null

        fun getInstance(context: Context): AlineDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AlineDatabase::class.java,
                    "aline_notes_db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { db ->
                        INSTANCE = db
                        CoroutineScope(Dispatchers.IO).launch {
                            seedInitialDataIfNeeded(db)
                        }
                    }
            }
        }

        private suspend fun seedInitialDataIfNeeded(db: AlineDatabase) {
            val existingTemplates = db.audioOcrVersionDao().getAllTemplatesSnapshot()
            if (existingTemplates.isEmpty()) {
                db.audioOcrVersionDao().upsertTemplates(TemplateSeeds.builtInTemplates)
            }
            val existingFolders = db.folderTagDao().getAllFoldersSnapshot()
            if (existingFolders.isEmpty()) {
                db.folderTagDao().upsertFolders(
                    listOf(
                        FolderEntity(id = "fld_personal", name = "Personal", notebookName = "Personal", sectionName = "General", colorHex = "#1B3B5A", sortOrder = 0),
                        FolderEntity(id = "fld_work", name = "Work & Projects", notebookName = "Work", sectionName = "Projects", colorHex = "#2A9D8F", sortOrder = 1),
                        FolderEntity(id = "fld_study", name = "Study & Lectures", notebookName = "Study", sectionName = "Notes", colorHex = "#5E5CE6", sortOrder = 2),
                        FolderEntity(id = "fld_private", name = "Private Vault", notebookName = "Private", sectionName = "Locked", colorHex = "#D94E34", isPrivate = true, sortOrder = 3)
                    )
                )
            }
        }
    }
}
