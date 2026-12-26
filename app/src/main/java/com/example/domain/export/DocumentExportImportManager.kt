package com.example.domain.export

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.core.security.CryptoManager
import com.example.data.local.*
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.pdf.PdfToolkitManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportResultReport(
    val importedNotesCount: Int,
    val warnings: List<String>
)

object DocumentExportImportManager {
    private const val BACKUP_SCHEMA_VERSION = 2

    private fun exportDir(context: Context): File =
        File(context.cacheDir, "aline_exports").apply { mkdirs() }

    private fun backupDir(context: Context): File =
        File(context.filesDir, "aline_backups").apply { mkdirs() }

    suspend fun exportNoteToPdf(
        context: Context,
        note: NoteEntity,
        plainContent: String,
        checklistItems: List<ChecklistItemEntity>,
        attachments: List<AttachmentEntity>,
        strokes: List<DrawingStrokeEntity>
    ): File = withContext(Dispatchers.IO) {
        val safeTitle = note.title.ifBlank { "ALINE_Note" }.replace(Regex("[^a-zA-Z0-9._\\-\\u0900-\\u097F]"), "_")
        val outFile = File(exportDir(context), "${safeTitle}_${System.currentTimeMillis()}.pdf")
        val doc = PdfDocument()

        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val contentWidth = (pageWidth - margin * 2).toInt()

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        canvas.drawColor(Color.WHITE)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(27, 59, 90)
            textSize = 22f
            isFakeBoldText = true
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 36, 44)
            textSize = 13f
        }
        val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 110, 125)
            textSize = 10f
        }

        val fullBody = buildString {
            if (plainContent.isNotBlank()) appendLine(plainContent)
            if (checklistItems.isNotEmpty()) {
                appendLine()
                appendLine("Checklist:")
                checklistItems.forEach { item ->
                    val mark = if (item.isChecked) "[✓]" else "[ ]"
                    appendLine("$mark ${item.text}")
                }
            }
        }

        // Title layout supporting Hindi (Devanagari) & English Unicode cleanly
        val titleLayout = StaticLayout.Builder.obtain(
            note.title.ifBlank { "Untitled Note" },
            0,
            note.title.ifBlank { "Untitled Note" }.length,
            titlePaint,
            contentWidth
        ).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()

        var cursorY = margin
        canvas.save()
        canvas.translate(margin, cursorY)
        titleLayout.draw(canvas)
        canvas.restore()
        cursorY += titleLayout.height + 12f

        val bodyLayout = StaticLayout.Builder.obtain(
            fullBody,
            0,
            fullBody.length,
            bodyPaint,
            contentWidth
        ).setLineSpacing(4f, 1.15f).build()

        for (lineIdx in 0 until bodyLayout.lineCount) {
            val lineTop = bodyLayout.getLineTop(lineIdx)
            val lineBottom = bodyLayout.getLineBottom(lineIdx)
            val lineH = (lineBottom - lineTop).toFloat()
            if (cursorY + lineH > pageHeight - margin) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                cursorY = margin
            }
            val start = bodyLayout.getLineStart(lineIdx)
            val end = bodyLayout.getLineEnd(lineIdx)
            val lineText = fullBody.substring(start, end).trimEnd('\n')
            canvas.drawText(lineText, margin, cursorY - bodyLayout.getLineAscent(lineIdx), bodyPaint)
            cursorY += lineH
        }

        // Embed attached images
        attachments.filter { it.attachmentType == "IMAGE" }.forEach { att ->
            val file = File(att.localPath)
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    val scale = minOf(contentWidth.toFloat() / bmp.width, 260f / bmp.height, 1f)
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    if (cursorY + drawH > pageHeight - margin) {
                        doc.finishPage(page)
                        pageNum++
                        page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                        canvas = page.canvas
                        canvas.drawColor(Color.WHITE)
                        cursorY = margin
                    }
                    canvas.drawBitmap(bmp, null, RectF(margin, cursorY + 8f, margin + drawW, cursorY + 8f + drawH), null)
                    cursorY += drawH + 16f
                    bmp.recycle()
                }
            }
        }

        // Render drawing strokes on a dedicated page if present
        if (strokes.isNotEmpty()) {
            val grouped = strokes.groupBy { it.pageIndex }
            grouped.toSortedMap().forEach { (_, pageStrokes) ->
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                drawStrokesOnPdfCanvas(canvas, pageWidth.toFloat(), pageHeight.toFloat(), pageStrokes)
            }
        }

        canvas.drawText("ALINE Notes", margin, pageHeight - 18f, mutedPaint)
        doc.finishPage(page)
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        outFile
    }

    fun exportNoteToTextOrMarkdown(context: Context, note: NoteEntity, plainContent: String, checklistItems: List<ChecklistItemEntity>, asMarkdown: Boolean): File {
        val ext = if (asMarkdown) "md" else "txt"
        val safe = note.title.ifBlank { "note" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(exportDir(context), "${safe}_${System.currentTimeMillis()}.$ext")
        val content = buildString {
            if (asMarkdown) appendLine("# ${note.title.ifBlank { "Untitled" }}") else appendLine(note.title.ifBlank { "Untitled" })
            appendLine()
            appendLine(plainContent)
            if (checklistItems.isNotEmpty()) {
                appendLine()
                checklistItems.forEach {
                    val mark = if (it.isChecked) "- [x]" else "- [ ]"
                    appendLine("$mark ${it.text}")
                }
            }
        }
        file.writeText(content)
        return file
    }

    suspend fun exportNoteToDocx(context: Context, note: NoteEntity, plainContent: String, checklistItems: List<ChecklistItemEntity>): File = withContext(Dispatchers.IO) {
        val safe = note.title.ifBlank { "note" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(exportDir(context), "${safe}_${System.currentTimeMillis()}.docx")
        val paragraphs = mutableListOf<String>()
        paragraphs.add(note.title.ifBlank { "Untitled Note" })
        paragraphs.addAll(plainContent.lines())
        checklistItems.forEach {
            paragraphs.add("${if (it.isChecked) "[✓]" else "[ ]"} ${it.text}")
        }

        val docXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            paragraphs.forEach { p ->
                val esc = p.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                append("<w:p><w:r><w:t xml:space=\"preserve\">$esc</w:t></w:r></w:p>")
            }
            append("""<w:sectPr/></w:body></w:document>""")
        }

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write("""<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""".toByteArray())
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write("""<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""".toByteArray())
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(docXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        file
    }

    suspend fun exportNoteOrDrawingAsImage(
        context: Context,
        note: NoteEntity,
        plainContent: String,
        strokes: List<DrawingStrokeEntity>,
        asJpeg: Boolean = false
    ): File = withContext(Dispatchers.IO) {
        val ext = if (asJpeg) "jpg" else "png"
        val outFile = File(exportDir(context), "aline_${note.id.take(8)}_${System.currentTimeMillis()}.$ext")
        val bmp = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#FFFDF9"))

        if (strokes.isNotEmpty()) {
            drawStrokesOnPdfCanvas(canvas, 1080f, 1440f, strokes.filter { it.pageIndex == 0 })
        } else {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(22, 28, 36)
                textSize = 34f
            }
            val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(27, 59, 90)
                textSize = 48f
                isFakeBoldText = true
            }
            val titleLayout = StaticLayout.Builder.obtain(note.title.ifBlank { "ALINE Note" }, 0, note.title.ifBlank { "ALINE Note" }.length, titleP, 960).build()
            canvas.save()
            canvas.translate(60f, 60f)
            titleLayout.draw(canvas)
            canvas.restore()

            val bodyLayout = StaticLayout.Builder.obtain(plainContent, 0, plainContent.length, tp, 960).build()
            canvas.save()
            canvas.translate(60f, 80f + titleLayout.height)
            bodyLayout.draw(canvas)
            canvas.restore()
        }

        FileOutputStream(outFile).use {
            bmp.compress(if (asJpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 94, it)
        }
        bmp.recycle()
        outFile
    }

    suspend fun createFullBackupFile(
        context: Context,
        db: AlineDatabase,
        password: String? = null
    ): File = withContext(Dispatchers.IO) {
        val notes = db.noteDao().getAllNotesSnapshot()
        val folders = db.folderTagDao().getAllFoldersSnapshot()
        val tags = db.folderTagDao().getAllTagsSnapshot()
        val noteTags = db.folderTagDao().getAllNoteTagRefsSnapshot()
        val attachments = db.attachmentDao().getAllAttachmentsSnapshot()
        val strokes = db.drawingDao().getAllStrokesSnapshot()
        val checklists = db.checklistReminderDao().getAllChecklistsSnapshot()
        val checklistItems = db.checklistReminderDao().getAllChecklistItemsSnapshot()
        val reminders = db.checklistReminderDao().getAllRemindersSnapshot()
        val templates = db.audioOcrVersionDao().getAllTemplatesSnapshot().filter { !it.isBuiltIn }

        val root = JSONObject().apply {
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("app", "ALINE Notes")
            put("createdAt", System.currentTimeMillis())
            put("notes", JSONArray().apply {
                notes.forEach { n ->
                    put(JSONObject().apply {
                        put("id", n.id)
                        put("title", n.title)
                        put("content", if (n.isLocked && n.encryptedPayload.isNotEmpty()) CryptoManager.decryptText(n.encryptedPayload) else n.content)
                        put("folderId", n.folderId)
                        put("colorHex", n.colorHex)
                        put("noteType", n.noteType)
                        put("isPinned", n.isPinned)
                        put("isFavorite", n.isFavorite)
                        put("isLocked", n.isLocked)
                        put("isArchived", n.isArchived)
                        put("isTrashed", n.isTrashed)
                        put("createdAt", n.createdAt)
                        put("modifiedAt", n.modifiedAt)
                    })
                }
            })
            put("folders", JSONArray().apply {
                folders.forEach { f ->
                    put(JSONObject().apply {
                        put("id", f.id); put("name", f.name); put("parentId", f.parentId)
                        put("colorHex", f.colorHex); put("isPrivate", f.isPrivate)
                    })
                }
            })
            put("tags", JSONArray().apply {
                tags.forEach { t -> put(JSONObject().apply { put("id", t.id); put("name", t.name) }) }
            })
            put("noteTags", JSONArray().apply {
                noteTags.forEach { nt -> put(JSONObject().apply { put("noteId", nt.noteId); put("tagId", nt.tagId) }) }
            })
            put("checklistItems", JSONArray().apply {
                checklistItems.forEach { ci ->
                    put(JSONObject().apply {
                        put("id", ci.id); put("checklistId", ci.checklistId); put("noteId", ci.noteId)
                        put("text", ci.text); put("isChecked", ci.isChecked); put("priority", ci.priority)
                    })
                }
            })
            put("reminders", JSONArray().apply {
                reminders.forEach { r ->
                    put(JSONObject().apply {
                        put("id", r.id); put("noteId", r.noteId); put("title", r.title)
                        put("triggerAtMillis", r.triggerAtMillis); put("repeatType", r.repeatType)
                    })
                }
            })
            put("strokes", JSONArray().apply {
                strokes.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("noteId", s.noteId); put("pageIndex", s.pageIndex)
                        put("toolType", s.toolType); put("colorHex", s.colorHex); put("strokeWidth", s.strokeWidth.toDouble())
                        put("alpha", s.alpha.toDouble()); put("pointsJson", s.pointsJson)
                    })
                }
            })
            put("templates", JSONArray().apply {
                templates.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id); put("name", t.name); put("category", t.category)
                        put("defaultTitle", t.defaultTitle); put("contentTemplate", t.contentTemplate)
                    })
                }
            })
        }

        val rawBytes = root.toString(2).toByteArray(Charsets.UTF_8)
        val isEncrypted = !password.isNullOrBlank()
        val ext = if (isEncrypted) "alinebak" else "json"
        val outFile = File(backupDir(context), "ALINE_Backup_${System.currentTimeMillis()}.$ext")
        val finalBytes = if (isEncrypted) CryptoManager.encryptWithPassword(rawBytes, password!!) else rawBytes
        outFile.writeBytes(finalBytes)
        outFile
    }

    suspend fun validateAndRestoreBackup(
        bytes: ByteArray,
        password: String?,
        replaceExisting: Boolean,
        db: AlineDatabase,
        notesRepository: NotesRepository
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val decodedBytes = if (bytes.size > 9 && String(bytes.copyOfRange(0, 9), Charsets.UTF_8) == "ALINEENC1") {
                if (password.isNullOrBlank()) return@withContext Result.failure(IllegalArgumentException("Password required for encrypted backup."))
                CryptoManager.decryptWithPassword(bytes, password)
                    ?: return@withContext Result.failure(IllegalArgumentException("Incorrect backup password or corrupted file."))
            } else {
                bytes
            }

            val root = JSONObject(String(decodedBytes, Charsets.UTF_8))
            val version = root.optInt("schemaVersion", 0)
            if (version < 1 || !root.has("notes")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid ALINE Notes backup format."))
            }

            if (replaceExisting) {
                db.clearAllTables()
                db.audioOcrVersionDao().upsertTemplates(TemplateSeeds.builtInTemplates)
            }

            val foldersArr = root.optJSONArray("folders") ?: JSONArray()
            val folders = (0 until foldersArr.length()).map { i ->
                val o = foldersArr.getJSONObject(i)
                FolderEntity(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    parentId = o.optString("parentId").takeIf { it.isNotBlank() && it != "null" },
                    colorHex = o.optString("colorHex", "#1B3B5A"),
                    isPrivate = o.optBoolean("isPrivate", false)
                )
            }
            if (folders.isNotEmpty()) db.folderTagDao().upsertFolders(folders)

            val notesArr = root.getJSONArray("notes")
            val restoredNotes = (0 until notesArr.length()).map { i ->
                val o = notesArr.getJSONObject(i)
                val locked = o.optBoolean("isLocked", false)
                val rawContent = o.optString("content", "")
                NoteEntity(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title", ""),
                    content = if (locked) "" else rawContent,
                    encryptedPayload = if (locked && rawContent.isNotEmpty()) CryptoManager.encryptText(rawContent) else "",
                    folderId = o.optString("folderId").takeIf { it.isNotBlank() && it != "null" },
                    colorHex = o.optString("colorHex", "#FFFDF9"),
                    noteType = o.optString("noteType", NoteType.TEXT.name),
                    isPinned = o.optBoolean("isPinned", false),
                    isFavorite = o.optBoolean("isFavorite", false),
                    isLocked = locked,
                    isArchived = o.optBoolean("isArchived", false),
                    isTrashed = o.optBoolean("isTrashed", false),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    modifiedAt = o.optLong("modifiedAt", System.currentTimeMillis())
                )
            }
            db.noteDao().upsertNotes(restoredNotes)
            restoredNotes.forEach { notesRepository.rebuildFtsForNote(it.id) }
            Result.success(restoredNotes.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importDocumentUri(
        context: Context,
        uri: Uri,
        fileName: String,
        notesRepository: NotesRepository,
        mediaRepository: MediaAttachmentRepository
    ): ImportResultReport = withContext(Dispatchers.IO) {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val warnings = mutableListOf<String>()
        var count = 0

        try {
            when (ext) {
                "txt", "md", "markdown" -> {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val title = fileName.substringBeforeLast('.')
                    notesRepository.createNote(title = title, content = text)
                    count++
                }
                "docx" -> {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    val text = extractTextFromDocx(bytes)
                    if (text.isBlank()) warnings.add("DOCX had empty text or unsupported embedded objects.")
                    val note = notesRepository.createNote(title = fileName.substringBeforeLast('.'), content = text)
                    mediaRepository.importUriAttachment(note.id, uri, "DOCX", fileName, text)
                    count++
                }
                "xlsx" -> {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    val tableMarkdown = extractTableFromXlsx(bytes)
                    if (tableMarkdown.isBlank()) warnings.add("XLSX contained no readable sheet cells.")
                    val note = notesRepository.createNote(title = fileName.substringBeforeLast('.'), content = tableMarkdown)
                    mediaRepository.importUriAttachment(note.id, uri, "XLSX", fileName, tableMarkdown)
                    count++
                }
                "pdf" -> {
                    val note = notesRepository.createNote(title = fileName.substringBeforeLast('.'), content = "Imported PDF Document", noteType = NoteType.PDF)
                    val att = mediaRepository.importUriAttachment(note.id, uri, "PDF", fileName)
                    if (att != null) {
                        val extracted = PdfToolkitManager.extractEmbeddedPdfText(File(att.localPath))
                        if (extracted.isNotBlank()) {
                            mediaRepository.updateAttachmentExtractedText(att.id, extracted)
                        } else {
                            warnings.add("Scanned PDF detected — open PDF Reader to run Hindi/English OCR.")
                        }
                    }
                    count++
                }
                "png", "jpg", "jpeg", "webp" -> {
                    val note = notesRepository.createNote(title = fileName.substringBeforeLast('.'), content = "", noteType = NoteType.SCAN)
                    mediaRepository.importUriAttachment(note.id, uri, "IMAGE", fileName)
                    count++
                }
                "json" -> {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val obj = runCatching { JSONObject(raw) }.getOrNull()
                    if (obj != null && obj.has("notes")) {
                        val arr = obj.getJSONArray("notes")
                        for (i in 0 until arr.length()) {
                            val item = arr.getJSONObject(i)
                            notesRepository.createNote(
                                title = item.optString("title", "Imported Note"),
                                content = item.optString("content", item.optString("body", ""))
                            )
                            count++
                        }
                    } else {
                        notesRepository.createNote(title = fileName.substringBeforeLast('.'), content = raw)
                        count++
                    }
                }
                else -> {
                    warnings.add("Unsupported format .$ext imported as attachment only.")
                    val note = notesRepository.createNote(title = fileName, content = "Attached external file: $fileName")
                    mediaRepository.importUriAttachment(note.id, uri, "OTHER", fileName)
                    count++
                }
            }
        } catch (e: Exception) {
            warnings.add("Import error: ${e.localizedMessage ?: "Unknown"}")
        }
        ImportResultReport(count, warnings)
    }

    private fun extractTextFromDocx(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.name?.endsWith("t") == true) {
                            sb.append(parser.nextText())
                        } else if (event == XmlPullParser.END_TAG && parser.name?.endsWith("p") == true) {
                            sb.append('\n')
                        }
                        event = parser.next()
                    }
                }
                entry = zis.nextEntry
            }
        }
        return sb.toString().trim()
    }

    private fun extractTableFromXlsx(bytes: ByteArray): String {
        val sharedStrings = mutableListOf<String>()
        var sheetXmlBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "xl/sharedStrings.xml") {
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var event = parser.eventType
                    var current = StringBuilder()
                    var inSi = false
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                if (parser.name == "si") { inSi = true; current = StringBuilder() }
                                else if (inSi && parser.name == "t") current.append(parser.nextText())
                            }
                            XmlPullParser.END_TAG -> if (parser.name == "si") {
                                sharedStrings.add(current.toString()); inSi = false
                            }
                        }
                        event = parser.next()
                    }
                } else if (entry.name == "xl/worksheets/sheet1.xml") {
                    sheetXmlBytes = zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        val sheet = sheetXmlBytes ?: return ""
        val rows = mutableListOf<List<String>>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(sheet), "UTF-8")
        var event = parser.eventType
        var currentRow = mutableListOf<String>()
        var isShared = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> currentRow = mutableListOf()
                        "c" -> isShared = parser.getAttributeValue(null, "t") == "s"
                        "v" -> {
                            val raw = parser.nextText()
                            val value = if (isShared) sharedStrings.getOrNull(raw.toIntOrNull() ?: -1) ?: raw else raw
                            currentRow.add(value)
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "row" && currentRow.isNotEmpty()) rows.add(currentRow)
            }
            event = parser.next()
        }
        if (rows.isEmpty()) return ""
        return buildString {
            rows.forEachIndexed { idx, r ->
                appendLine("| ${r.joinToString(" | ")} |")
                if (idx == 0) appendLine("| ${r.joinToString(" | ") { "---" }} |")
            }
        }.trim()
    }

    private fun drawStrokesOnPdfCanvas(canvas: Canvas, width: Float, height: Float, strokes: List<DrawingStrokeEntity>) {
        strokes.forEach { stroke ->
            val pts = runCatching {
                val arr = JSONArray(stroke.pointsJson)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    PointF(o.getDouble("x").toFloat() * width, o.getDouble("y").toFloat() * height)
                }
            }.getOrDefault(emptyList())
            if (pts.size >= 2) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = runCatching { Color.parseColor(stroke.colorHex) }.getOrDefault(Color.BLACK)
                    alpha = (stroke.alpha * 255).toInt().coerceIn(20, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = stroke.strokeWidth
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val path = Path()
                path.moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
                canvas.drawPath(path, p)
            }
        }
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share via"))
    }
}
