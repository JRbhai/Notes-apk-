package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MediaAttachmentRepository(
    private val context: Context,
    private val db: AlineDatabase,
    private val notesRepository: NotesRepository
) {
    private val attachmentDao = db.attachmentDao()
    private val drawingDao = db.drawingDao()
    private val audioOcrVersionDao = db.audioOcrVersionDao()

    val attachmentsRoot: File by lazy {
        File(context.filesDir, "aline_attachments").apply { mkdirs() }
    }
    val thumbnailsRoot: File by lazy {
        File(context.filesDir, "aline_thumbnails").apply { mkdirs() }
    }

    fun observeAttachmentsForNote(noteId: String): Flow<List<AttachmentEntity>> = attachmentDao.observeAttachmentsForNote(noteId)
    fun observeAllAttachments(): Flow<List<AttachmentEntity>> = attachmentDao.observeAllAttachments()
    fun observeStrokes(noteId: String, pageIndex: Int): Flow<List<DrawingStrokeEntity>> = drawingDao.observeStrokes(noteId, pageIndex)
    fun observeAllStrokesForNote(noteId: String): Flow<List<DrawingStrokeEntity>> = drawingDao.observeAllStrokesForNote(noteId)
    fun observeRecordingsForNote(noteId: String): Flow<List<AudioRecordingEntity>> = audioOcrVersionDao.observeRecordingsForNote(noteId)
    fun observeTranscriptsForNote(noteId: String): Flow<List<TranscriptEntity>> = audioOcrVersionDao.observeTranscriptsForNote(noteId)
    fun observeOcrForNote(noteId: String): Flow<List<OcrResultEntity>> = audioOcrVersionDao.observeOcrForNote(noteId)

    suspend fun getAllStrokesForNote(noteId: String): List<DrawingStrokeEntity> = drawingDao.getAllStrokesForNote(noteId)
    suspend fun getMaxDrawingPage(noteId: String): Int = drawingDao.getMaxPageIndex(noteId)

    suspend fun addStroke(stroke: DrawingStrokeEntity) = drawingDao.upsertStroke(stroke)
    suspend fun deleteStroke(strokeId: String) = drawingDao.deleteStrokeById(strokeId)
    suspend fun clearDrawingPage(noteId: String, pageIndex: Int) = drawingDao.clearPageStrokes(noteId, pageIndex)
    suspend fun replaceDrawingPage(noteId: String, pageIndex: Int, strokes: List<DrawingStrokeEntity>) =
        drawingDao.replacePageStrokes(noteId, pageIndex, strokes)
    suspend fun deleteDrawingPageAndShift(noteId: String, pageIndex: Int) =
        drawingDao.deletePageAndShift(noteId, pageIndex)

    suspend fun saveRecording(recording: AudioRecordingEntity) = audioOcrVersionDao.upsertRecording(recording)
    suspend fun saveTranscript(transcript: TranscriptEntity) {
        audioOcrVersionDao.upsertTranscript(transcript)
        notesRepository.rebuildFtsForNote(transcript.noteId)
    }

    suspend fun saveOcrResult(ocr: OcrResultEntity) {
        audioOcrVersionDao.upsertOcrResult(ocr)
        notesRepository.rebuildFtsForNote(ocr.noteId)
    }

    suspend fun importUriAttachment(
        noteId: String,
        uri: Uri,
        attachmentType: String,
        forcedName: String? = null,
        extractedText: String = ""
    ): AttachmentEntity? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val displayName = forcedName ?: resolveFileName(uri) ?: "file_${System.currentTimeMillis()}"
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            val noteDir = File(attachmentsRoot, noteId).apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destFile = File(noteDir, "${System.currentTimeMillis()}_$safeName")

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            val thumbPath = if (attachmentType == "IMAGE") createImageThumbnail(destFile, noteId) else null
            val entity = AttachmentEntity(
                noteId = noteId,
                fileName = displayName,
                mimeType = mimeType,
                attachmentType = attachmentType,
                localPath = destFile.absolutePath,
                thumbnailPath = thumbPath,
                fileSizeBytes = destFile.length(),
                extractedText = extractedText
            )
            attachmentDao.upsertAttachment(entity)
            notesRepository.rebuildFtsForNote(noteId)
            entity
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveLocalFileAttachment(
        noteId: String,
        file: File,
        fileName: String,
        mimeType: String,
        attachmentType: String,
        extractedText: String = ""
    ): AttachmentEntity = withContext(Dispatchers.IO) {
        val noteDir = File(attachmentsRoot, noteId).apply { mkdirs() }
        val destFile = if (file.absolutePath.startsWith(attachmentsRoot.absolutePath)) file else {
            val target = File(noteDir, "${System.currentTimeMillis()}_${fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
            file.copyTo(target, overwrite = true)
            target
        }
        val thumbPath = if (attachmentType == "IMAGE") createImageThumbnail(destFile, noteId) else null
        val entity = AttachmentEntity(
            noteId = noteId,
            fileName = fileName,
            mimeType = mimeType,
            attachmentType = attachmentType,
            localPath = destFile.absolutePath,
            thumbnailPath = thumbPath,
            fileSizeBytes = destFile.length(),
            extractedText = extractedText
        )
        attachmentDao.upsertAttachment(entity)
        notesRepository.rebuildFtsForNote(noteId)
        entity
    }

    suspend fun addLinkAttachment(noteId: String, url: String, title: String = ""): AttachmentEntity {
        val clean = url.trim()
        val entity = AttachmentEntity(
            noteId = noteId,
            fileName = title.ifBlank { clean },
            mimeType = "text/uri-list",
            attachmentType = "LINK",
            localPath = clean,
            fileSizeBytes = 0L
        )
        attachmentDao.upsertAttachment(entity)
        notesRepository.rebuildFtsForNote(noteId)
        return entity
    }

    suspend fun renameAttachment(attachment: AttachmentEntity, newName: String) {
        attachmentDao.upsertAttachment(attachment.copy(fileName = newName.trim()))
        notesRepository.rebuildFtsForNote(attachment.noteId)
    }

    suspend fun updateAttachmentExtractedText(attachmentId: String, text: String) {
        val all = attachmentDao.getAllAttachmentsSnapshot()
        val target = all.firstOrNull { it.id == attachmentId } ?: return
        attachmentDao.upsertAttachment(target.copy(extractedText = text))
        notesRepository.rebuildFtsForNote(target.noteId)
    }

    suspend fun removeAttachment(attachment: AttachmentEntity) = withContext(Dispatchers.IO) {
        attachmentDao.deleteAttachmentById(attachment.id)
        if (attachment.attachmentType != "LINK") {
            runCatching { File(attachment.localPath).delete() }
            attachment.thumbnailPath?.let { runCatching { File(it).delete() } }
        }
        notesRepository.rebuildFtsForNote(attachment.noteId)
    }

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    fun createImageThumbnail(imageFile: File, noteId: String): String? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, opts)
            val maxDim = 380
            var sample = 1
            while (opts.outWidth / sample > maxDim * 2 || opts.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(imageFile.absolutePath, decodeOpts) ?: return null
            val scale = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height, 1f)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
            } else bmp
            val dir = File(thumbnailsRoot, noteId).apply { mkdirs() }
            val outFile = File(dir, "thumb_${imageFile.nameWithoutExtension}.jpg")
            FileOutputStream(outFile).use { scaled.compress(Bitmap.CompressFormat.JPEG, 78, it) }
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    fun calculateStorageUsageBytes(): Long {
        val attachSize = attachmentsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val thumbSize = thumbnailsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val dbSize = context.getDatabasePath("aline_notes_db").length()
        return attachSize + thumbSize + dbSize
    }

    fun clearThumbnailCache(): Long {
        val freed = thumbnailsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        thumbnailsRoot.deleteRecursively()
        thumbnailsRoot.mkdirs()
        return freed
    }
}
