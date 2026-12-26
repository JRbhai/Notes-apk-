package com.example.ui.editor

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.prefs.PaperStyle
import com.example.data.ai.AiAssistantRepository
import com.example.data.local.*
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.ui.components.ImageCropDialog
import com.example.ui.drawing.CanvasOverlayStore
import com.example.ui.drawing.CanvasStroke
import com.example.ui.drawing.DrawTool
import com.example.ui.drawing.LiveInkOverlayState
import com.example.ui.drawing.NOTEBOOK_PAGE_ASPECT
import com.example.ui.drawing.SamsungFloatingDrawDock
import com.example.ui.drawing.StrokePoint
import com.example.ui.drawing.decodePoints
import com.example.ui.drawing.drawLiveStroke
import com.example.ui.drawing.drawPreparedStroke
import com.example.ui.drawing.encodePoints
import com.example.ui.drawing.prepareCanvasStrokes
import com.example.ui.drawing.splitStrokeOutsideRadius
import androidx.compose.ui.graphics.graphicsLayer
import com.example.ui.theme.NoteColorPalette
import com.example.ui.theme.noteCardColorForHex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    noteId: String,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    aiRepository: AiAssistantRepository,
    aiConsentGranted: Boolean,
    onGrantAiConsent: () -> Unit,
    onBack: () -> Unit,
    onOpenDrawing: (String) -> Unit,
    onOpenPdf: (String) -> Unit,
    onOpenVoice: (String) -> Unit,
    onOpenNote: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val note by notesRepository.observeNoteById(noteId).collectAsStateWithLifecycle(initialValue = null)
    val attachments by mediaRepository.observeAttachmentsForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val checklistItems by notesRepository.observeChecklistItemsForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val noteTags by notesRepository.observeTagsForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val allFolders by notesRepository.observeAllFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val allNotes by notesRepository.observeActiveNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val versions by notesRepository.observeVersionsForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val strokes by remember(noteId) { mediaRepository.observeAllStrokesForNote(noteId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val links by notesRepository.observeLinksForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val ocrResults by mediaRepository.observeOcrForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())
    val transcripts by mediaRepository.observeTranscriptsForNote(noteId).collectAsStateWithLifecycle(initialValue = emptyList())

    var initialized by remember(noteId) { mutableStateOf(false) }
    var title by remember(noteId) { mutableStateOf("") }
    var bodyField by remember(noteId) { mutableStateOf(TextFieldValue("")) }
    var fontSizeSp by remember(noteId) { mutableIntStateOf(16) }
    var fontStyleKey by remember(noteId) { mutableStateOf("DEFAULT") }
    var textAlignKey by remember(noteId) { mutableStateOf("LEFT") }
    var paperStyleKey by remember(noteId) { mutableStateOf("BLANK") }
    var cardColorHex by remember(noteId) { mutableStateOf("#FFFDF9") }
    var saveStatus by remember { mutableStateOf("Saved") }

    // Inline styling toggles (tracked cleanly for current selection)
    var isBold by remember { mutableStateOf(false) }
    var isItalic by remember { mutableStateOf(false) }
    var isUnderline by remember { mutableStateOf(false) }
    var isStrike by remember { mutableStateOf(false) }

    // Progressive disclosure UI states
    var showFormatBar by remember { mutableStateOf(false) }
    var showInsertMenu by remember { mutableStateOf(false) }
    var showChecklistComposer by remember(noteId) { mutableStateOf(false) }
    var isDrawMode by remember(noteId) { mutableStateOf(false) }

    // Track active TextSegment offset when note contains Visual Tables
    var activeSegmentStart by remember(noteId) { mutableIntStateOf(0) }
    var activeSegmentEnd by remember(noteId) { mutableIntStateOf(0) }
    var activeSegmentSelection by remember(noteId) { mutableStateOf(TextRange.Zero) }

    // Undo/Redo stack
    val undoStack = remember(noteId) { mutableStateListOf<String>() }
    val redoStack = remember(noteId) { mutableStateListOf<String>() }

    // Embedded Table state
    var tableRows by remember(noteId) {
        mutableStateOf(
            listOf(
                listOf("Column 1", "Column 2"),
                listOf("Item A", "Value")
            )
        )
    }
    var editingTableRange by remember(noteId) { mutableStateOf<IntRange?>(null) }
    var showTableEditor by remember { mutableStateOf(false) }
    var quickCellEditState by remember { mutableStateOf<Triple<IntRange, List<List<String>>, Pair<Int, Int>>?>(null) }

    // Find & Replace
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }

    // Sheets & Dialogs
    var showMoreSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showAiSheet by remember { mutableStateOf(false) }
    var showVersionsSheet by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showWikiLinkDialog by remember { mutableStateOf(false) }
    var showFolderTagDialog by remember { mutableStateOf(false) }
    var showCopyToNoteDialog by remember { mutableStateOf(false) }
    var newChecklistInput by remember { mutableStateOf("") }
    var previewImageAttachment by remember { mutableStateOf<AttachmentEntity?>(null) }
    var selectedInlineImageId by remember { mutableStateOf<String?>(null) }
    var inlineImageTierVersion by remember { mutableIntStateOf(0) }
    var pendingCropAttachment by remember { mutableStateOf<AttachmentEntity?>(null) }
    var editingChecklistItem by remember { mutableStateOf<ChecklistItemEntity?>(null) }

    LaunchedEffect(note) {
        val current = note ?: return@LaunchedEffect
        if (!initialized) {
            title = current.title
            val plain = notesRepository.getDecryptedContent(current)
            bodyField = TextFieldValue(plain)
            undoStack.clear()
            undoStack.add(plain)
            fontSizeSp = current.fontSizeSp
            fontStyleKey = current.fontStyle
            textAlignKey = current.textAlign
            paperStyleKey = current.paperStyle
            cardColorHex = current.colorHex
            initialized = true
        }
    }

    // Debounced Auto-Save
    LaunchedEffect(title, bodyField.text, fontSizeSp, fontStyleKey, textAlignKey, cardColorHex, paperStyleKey) {
        if (!initialized) return@LaunchedEffect
        saveStatus = "Saving..."
        notesRepository.markDraftDirty(noteId, true)
        delay(950)
        notesRepository.saveNoteEdits(
            noteId = noteId,
            title = title,
            content = bodyField.text,
            fontSizeSp = fontSizeSp,
            fontStyle = fontStyleKey,
            textAlign = textAlignKey,
            colorHex = cardColorHex,
            paperStyle = paperStyleKey,
            createVersionSnapshot = false
        )
        saveStatus = "Saved"
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = mediaRepository.importUriAttachment(noteId, uri, "IMAGE")
                if (res != null) {
                    selectedInlineImageId = res.id
                    Toast.makeText(context, "Photo added", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not add photo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = mediaRepository.importUriAttachment(noteId, uri, "VIDEO")
                Toast.makeText(context, if (res != null) "Video attached" else "Could not import video", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val mime = context.contentResolver.getType(uri).orEmpty()
                val type = when {
                    mime.contains("pdf") -> "PDF"
                    mime.contains("audio") -> "AUDIO"
                    mime.contains("video") -> "VIDEO"
                    mime.contains("image") -> "IMAGE"
                    mime.contains("word") -> "DOCX"
                    mime.contains("sheet") || mime.contains("excel") -> "XLSX"
                    mime.contains("text") -> "TXT"
                    else -> "OTHER"
                }
                val res = mediaRepository.importUriAttachment(noteId, uri, type)
                Toast.makeText(
                    context,
                    if (res != null) "Attached ${res.fileName}" else "Could not attach file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun pushBodyEdit(newText: String, cursor: Int = newText.length) {
        if (newText != bodyField.text) {
            undoStack.add(newText)
            if (undoStack.size > 40) undoStack.removeAt(0)
            redoStack.clear()
        }
        val clamped = cursor.coerceIn(0, newText.length)
        bodyField = TextFieldValue(newText, selection = TextRange(clamped))
    }

    fun effectiveBodySelection(): TextRange {
        val len = bodyField.text.length
        return if (activeSegmentEnd > activeSegmentStart && activeSegmentEnd <= len) {
            val s = (activeSegmentStart + activeSegmentSelection.start).coerceIn(0, len)
            val e = (activeSegmentStart + activeSegmentSelection.end).coerceIn(0, len)
            TextRange(minOf(s, e), maxOf(s, e))
        } else {
            val s = minOf(bodyField.selection.start, bodyField.selection.end).coerceIn(0, len)
            val e = maxOf(bodyField.selection.start, bodyField.selection.end).coerceIn(0, len)
            TextRange(s, e)
        }
    }

    fun wrapSelection(prefix: String, suffix: String = prefix) {
        val text = bodyField.text
        val sel = effectiveBodySelection()
        val start = sel.start
        val end = sel.end
        if (start == end) {
            // If no selection, expand around word at cursor or insert placeholder markers
            var ws = start
            while (ws > 0 && !text[ws - 1].isWhitespace()) ws--
            var we = end
            while (we < text.length && !text[we].isWhitespace()) we++
            if (ws < we) {
                val word = text.substring(ws, we)
                val replacement = if (word.startsWith(prefix) && word.endsWith(suffix) && word.length >= prefix.length + suffix.length) {
                    word.removePrefix(prefix).removeSuffix(suffix)
                } else {
                    "$prefix$word$suffix"
                }
                val updated = text.replaceRange(ws, we, replacement)
                pushBodyEdit(updated, ws + replacement.length)
            } else {
                val updated = text.replaceRange(start, end, "$prefix$suffix")
                pushBodyEdit(updated, start + prefix.length)
            }
        } else {
            val selected = text.substring(start, end)
            val replacement = if (selected.startsWith(prefix) && selected.endsWith(suffix) && selected.length >= prefix.length + suffix.length) {
                selected.removePrefix(prefix).removeSuffix(suffix)
            } else {
                "$prefix$selected$suffix"
            }
            val updated = text.replaceRange(start, end, replacement)
            pushBodyEdit(updated, start + replacement.length)
        }
    }

    fun insertLinePrefix(prefix: String) {
        val text = bodyField.text
        val pos = effectiveBodySelection().start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (pos - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd)
        val updated = if (line.startsWith(prefix)) {
            text.removeRange(lineStart, lineStart + prefix.length)
        } else {
            val stripped = line.removePrefix("### ").removePrefix("## ").removePrefix("# ").removePrefix("- ").removePrefix("• ")
            text.substring(0, lineStart) + prefix + stripped + text.substring(lineEnd)
        }
        pushBodyEdit(updated, (lineStart + prefix.length).coerceIn(0, updated.length))
    }

    val isDark = isSystemInDarkTheme()
    val paperBg = noteCardColorForHex(cardColorHex, isDark)
    val hairlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)
    val wordCount = remember(bodyField.text) {
        bodyField.text.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0
    }
    val charCount = bodyField.text.length
    val dateFormatter = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }

    // Direct-page Samsung Notes-style ink state (syncs with page 0 in Room)
    val overlayStore = remember { CanvasOverlayStore(context) }
    var toolbarConfig by remember { mutableStateOf(overlayStore.loadToolbarConfig()) }
    var drawTool by remember { mutableStateOf(toolbarConfig.lastPenTool) }
    var preferredEraserTool by remember { mutableStateOf(DrawTool.ERASER_PARTIAL) }
    var inkColorHex by remember(noteId, isDark) { mutableStateOf(if (isDark) "#F8FAFC" else "#161C24") }
    var inkStrokeWidth by remember { mutableFloatStateOf(5.5f) }
    var inkEraserSize by remember { mutableFloatStateOf(14f) }
    var isDrawDockExpanded by remember { mutableStateOf(true) }
    var drawDockOffset by remember { mutableStateOf(Offset.Zero) }
    var notePaperBoxSize by remember { mutableStateOf(IntSize(900, 1200)) }
    val liveInkOverlay = remember { LiveInkOverlayState() }
    var isInkDockAutoHidden by remember { mutableStateOf(false) }
    var pageInkStrokes by remember(noteId) { mutableStateOf<List<CanvasStroke>>(emptyList()) }
    val inkUndoStack = remember(noteId) { mutableStateListOf<List<CanvasStroke>>() }
    val inkRedoStack = remember(noteId) { mutableStateListOf<List<CanvasStroke>>() }

    LaunchedEffect(liveInkOverlay.isPointerDown, toolbarConfig.autoHideWhileDrawing) {
        if (!toolbarConfig.autoHideWhileDrawing) {
            isInkDockAutoHidden = false
        } else if (liveInkOverlay.isPointerDown) {
            isInkDockAutoHidden = true
        } else {
            delay(480L)
            isInkDockAutoHidden = false
        }
    }

    val mappedDbPage0 = remember(strokes) {
        strokes.filter { it.pageIndex == 0 }.mapNotNull { ent ->
            val pts = decodePoints(ent.pointsJson)
            if (pts.isEmpty()) null else CanvasStroke(
                id = ent.id,
                tool = DrawTool.entries.firstOrNull { it.name == ent.toolType } ?: DrawTool.PEN,
                colorHex = ent.colorHex,
                strokeWidth = ent.strokeWidth,
                alpha = ent.alpha,
                points = pts
            )
        }
    }
    LaunchedEffect(mappedDbPage0) {
        if (!liveInkOverlay.isPointerDown) {
            pageInkStrokes = mappedDbPage0
        }
    }

    fun persistPageInk(next: List<CanvasStroke>) {
        pageInkStrokes = next
        val entities = next.map { st ->
            DrawingStrokeEntity(
                id = st.id,
                noteId = noteId,
                pageIndex = 0,
                toolType = st.tool.name,
                colorHex = st.colorHex,
                strokeWidth = st.strokeWidth,
                alpha = st.alpha,
                pointsJson = encodePoints(st.points)
            )
        }
        scope.launch {
            mediaRepository.replaceDrawingPage(noteId, 0, entities)
        }
    }

    val isChecklistVisible = note?.noteType == NoteType.CHECKLIST.name ||
        checklistItems.isNotEmpty() ||
        showChecklistComposer

    val currentFolderName = allFolders.firstOrNull { it.id == note?.folderId }?.name

    Scaffold(
        containerColor = paperBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = paperBg.copy(alpha = 0.96f)),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                notesRepository.saveNoteEdits(
                                    noteId, title, bodyField.text,
                                    fontSizeSp = fontSizeSp, fontStyle = fontStyleKey,
                                    textAlign = textAlignKey, colorHex = cardColorHex,
                                    paperStyle = paperStyleKey, createVersionSnapshot = true,
                                    changeSummary = "Saved on exit"
                                )
                                onBack()
                            }
                        },
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (saveStatus == "Saving...") {
                            Text(
                                text = "Saving…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (note?.isLocked == true) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = "Locked",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                actions = {
                    if (isDrawMode) {
                        FilterChip(
                            selected = true,
                            onClick = { isDrawMode = false },
                            leadingIcon = { Icon(Icons.Rounded.KeyboardHide, null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Type", style = MaterialTheme.typography.labelSmall) },
                            border = BorderStroke(0.5.dp, hairlineColor),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        IconButton(onClick = { onOpenDrawing(noteId) }) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Open Full Drawing Pad")
                        }
                    } else if (undoStack.size > 1 || redoStack.isNotEmpty()) {
                        IconButton(
                            enabled = undoStack.size > 1,
                            onClick = {
                                if (undoStack.size > 1) {
                                    val current = undoStack.removeAt(undoStack.lastIndex)
                                    redoStack.add(current)
                                    bodyField = TextFieldValue(undoStack.last())
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                        }
                        IconButton(
                            enabled = redoStack.isNotEmpty(),
                            onClick = {
                                if (redoStack.isNotEmpty()) {
                                    val next = redoStack.removeAt(redoStack.lastIndex)
                                    undoStack.add(next)
                                    bodyField = TextFieldValue(next)
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                        }
                    }
                    IconButton(
                        onClick = { showInsertMenu = true },
                        modifier = Modifier.testTag("editor_top_add_button")
                    ) {
                        Icon(
                            Icons.Rounded.AddCircleOutline,
                            contentDescription = "Insert or attach"
                        )
                    }
                    IconButton(
                        onClick = { showAiSheet = true },
                        modifier = Modifier.testTag("editor_ai_button")
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Assistant",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { showMoreSheet = true },
                        modifier = Modifier.testTag("editor_more_button")
                    ) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "Note options & info")
                    }
                }
            )
        },
        bottomBar = {
            AnimatedVisibility(visible = !isDrawMode) {
            Surface(
                tonalElevation = 0.dp,
                color = paperBg.copy(alpha = 0.96f),
                modifier = Modifier.navigationBarsPadding().imePadding()
            ) {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = hairlineColor)
                    // Collapsible Rich Text Formatting Strip (opens on Aa tap)
                    AnimatedVisibility(visible = showFormatBar) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { isBold = !isBold; wrapSelection("**") }) {
                                    Icon(Icons.Rounded.FormatBold, "Bold", tint = if (isBold) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                                }
                                IconButton(onClick = { isItalic = !isItalic; wrapSelection("*") }) {
                                    Icon(Icons.Rounded.FormatItalic, "Italic", tint = if (isItalic) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                                }
                                IconButton(onClick = { isStrike = !isStrike; wrapSelection("~~") }) {
                                    Icon(Icons.Rounded.FormatStrikethrough, "Strikethrough", tint = if (isStrike) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                                }
                                IconButton(onClick = { wrapSelection("==") }) {
                                    Icon(Icons.Rounded.Highlight, "Highlight selection")
                                }
                                IconButton(onClick = { insertLinePrefix("# ") }) {
                                    Icon(Icons.Rounded.Title, "Heading")
                                }
                                IconButton(onClick = { insertLinePrefix("## ") }) {
                                    Icon(Icons.Rounded.FormatSize, "Subheading")
                                }
                                IconButton(onClick = { insertLinePrefix("- ") }) {
                                    Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, "Bullet List")
                                }
                                IconButton(onClick = { insertLinePrefix("1. ") }) {
                                    Icon(Icons.Rounded.FormatListNumbered, "Numbered List")
                                }
                                IconButton(onClick = { insertLinePrefix("> ") }) {
                                    Icon(Icons.Rounded.FormatQuote, "Quote Block")
                                }
                                IconButton(onClick = { wrapSelection("`", "`") }) {
                                    Icon(Icons.Rounded.Code, "Inline Code")
                                }
                                IconButton(onClick = { pushBodyEdit(bodyField.text + "\n---\n") }) {
                                    Icon(Icons.Rounded.HorizontalRule, "Divider")
                                }
                                IconButton(onClick = {
                                    textAlignKey = when (textAlignKey) {
                                        "LEFT" -> "CENTER"
                                        "CENTER" -> "RIGHT"
                                        else -> "LEFT"
                                    }
                                }) {
                                    Icon(
                                        when (textAlignKey) {
                                            "CENTER" -> Icons.Rounded.FormatAlignCenter
                                            "RIGHT" -> Icons.AutoMirrored.Rounded.FormatAlignRight
                                            else -> Icons.AutoMirrored.Rounded.FormatAlignLeft
                                        },
                                        "Alignment"
                                    )
                                }
                                IconButton(onClick = { fontSizeSp = (fontSizeSp + 2).let { if (it > 24) 14 else it } }) {
                                    Text("${fontSizeSp}sp", style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(onClick = {
                                    fontStyleKey = when (fontStyleKey) {
                                        "DEFAULT" -> "SERIF"
                                        "SERIF" -> "MONO"
                                        else -> "DEFAULT"
                                    }
                                }) {
                                    Icon(Icons.Rounded.FontDownload, "Font Style")
                                }
                                IconButton(onClick = { showFindReplace = !showFindReplace }) {
                                    Icon(Icons.Rounded.FindReplace, "Find & Replace")
                                }
                                TextButton(onClick = {
                                    activeSegmentStart = 0
                                    activeSegmentEnd = 0
                                    bodyField = bodyField.copy(selection = TextRange(0, bodyField.text.length))
                                }) { Text("Select All") }
                                TextButton(onClick = {
                                    val sel = effectiveBodySelection()
                                    val chunk = if (sel.start < sel.end) bodyField.text.substring(sel.start, sel.end) else bodyField.text
                                    clipboard.setText(AnnotatedString(chunk))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                }) { Text("Copy") }
                                TextButton(onClick = {
                                    val sel = effectiveBodySelection()
                                    if (sel.start < sel.end) {
                                        clipboard.setText(AnnotatedString(bodyField.text.substring(sel.start, sel.end)))
                                        pushBodyEdit(bodyField.text.removeRange(sel.start, sel.end), sel.start)
                                    }
                                }) { Text("Cut") }
                                TextButton(onClick = {
                                    val clip = clipboard.getText()?.text.orEmpty()
                                    if (clip.isNotEmpty()) {
                                        val sel = effectiveBodySelection()
                                        pushBodyEdit(bodyField.text.replaceRange(sel.start, sel.end, clip), sel.start + clip.length)
                                    }
                                }) { Text("Paste") }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }

                    // Responsive bottom toolbar: labeled pills on Tablet, crisp icons on Phone
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val wideBar = maxWidth >= 600.dp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EditorToolbarActionButton(
                                icon = Icons.Rounded.CheckCircleOutline,
                                label = "Checklist",
                                active = isChecklistVisible,
                                showLabel = wideBar,
                                testTag = "editor_toolbar_checklist",
                                onClick = { showChecklistComposer = !showChecklistComposer }
                            )

                            EditorToolbarActionButton(
                                icon = Icons.Rounded.TextFormat,
                                label = "Format",
                                active = showFormatBar,
                                showLabel = wideBar,
                                testTag = "editor_toolbar_format",
                                onClick = { showFormatBar = !showFormatBar }
                            )

                            Box {
                                EditorToolbarActionButton(
                                    icon = Icons.Rounded.AttachFile,
                                    label = "Add / Attach",
                                    active = showInsertMenu,
                                    showLabel = wideBar,
                                    testTag = "editor_toolbar_attach",
                                    onClick = { showInsertMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showInsertMenu,
                                    onDismissRequest = { showInsertMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Checklist") },
                                        leadingIcon = { Icon(Icons.Rounded.CheckCircleOutline, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            showChecklistComposer = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Draw") },
                                        leadingIcon = { Icon(Icons.Rounded.Draw, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            isDrawMode = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Full Canvas") },
                                        leadingIcon = { Icon(Icons.Rounded.Fullscreen, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            onOpenDrawing(noteId)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Photo") },
                                        leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                        onClick = {
                                            scope.launch {
                                                showInsertMenu = false
                                                delay(80)
                                                runCatching {
                                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                                }.onFailure {
                                                    Toast.makeText(context, "Could not open photo picker", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Video") },
                                        leadingIcon = { Icon(Icons.Rounded.Videocam, null) },
                                        onClick = {
                                            scope.launch {
                                                showInsertMenu = false
                                                delay(80)
                                                runCatching {
                                                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                                }.onFailure {
                                                    Toast.makeText(context, "Could not open video picker", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("PDF / File") },
                                        leadingIcon = { Icon(Icons.Rounded.InsertDriveFile, null) },
                                        onClick = {
                                            scope.launch {
                                                showInsertMenu = false
                                                delay(80)
                                                runCatching {
                                                    docPicker.launch(
                                                        arrayOf(
                                                            "application/pdf",
                                                            "image/*",
                                                            "text/*",
                                                            "application/msword",
                                                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                                            "*/*"
                                                        )
                                                    )
                                                }.onFailure {
                                                    Toast.makeText(context, "Could not open document picker", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Table") },
                                        leadingIcon = { Icon(Icons.Rounded.TableChart, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            editingTableRange = null
                                            tableRows = listOf(
                                                listOf("Column 1", "Column 2"),
                                                listOf("", "")
                                            )
                                            showTableEditor = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Link") },
                                        leadingIcon = { Icon(Icons.Rounded.Language, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            showLinkDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Note Link") },
                                        leadingIcon = { Icon(Icons.Rounded.Link, null) },
                                        onClick = {
                                            showInsertMenu = false
                                            showWikiLinkDialog = true
                                        }
                                    )
                                }
                            }

                            EditorToolbarActionButton(
                                icon = Icons.Rounded.Draw,
                                label = "Draw",
                                active = isDrawMode,
                                showLabel = wideBar,
                                testTag = "editor_toolbar_draw",
                                onClick = { isDrawMode = !isDrawMode }
                            )

                            EditorToolbarActionButton(
                                icon = Icons.Rounded.Mic,
                                label = "Voice",
                                active = false,
                                showLabel = wideBar,
                                testTag = "editor_toolbar_voice",
                                onClick = { onOpenVoice(noteId) }
                            )
                        }
                    }
                }
            }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isExpandedTablet = maxWidth >= 840.dp
            val isTablet = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                // Tablet Quick-Switch Notes Sidebar (visible on 840dp+ landscape/tablets)
                if (isExpandedTablet && allNotes.size > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
                        tonalElevation = 1.dp,
                        modifier = Modifier.width(235.dp).fillMaxHeight()
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                "All Notes (${allNotes.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            LazyColumn(
                                contentPadding = PaddingValues(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(allNotes.take(30), key = { it.id }) { sideNote ->
                                    val isCurrent = sideNote.id == noteId
                                    Surface(
                                        onClick = { if (!isCurrent) onOpenNote(sideNote.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                            Text(
                                                text = if (sideNote.isLocked) "Locked Note" else sideNote.title.ifBlank { "Untitled" },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (!sideNote.isLocked && sideNote.content.isNotBlank()) {
                                                Text(
                                                    text = sideNote.content.lineSequence().firstOrNull().orEmpty(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    VerticalDivider(thickness = 0.5.dp, color = hairlineColor)
                }

                val noteScrollState = rememberScrollState()
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (paperStyleKey != PaperStyle.BLANK.key) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val step = 36.dp.toPx()
                            val lineColor = Color.Gray.copy(alpha = 0.14f)
                            when (paperStyleKey) {
                                PaperStyle.RULED.key -> {
                                    var y = step
                                    while (y < size.height) {
                                        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                                        y += step
                                    }
                                }
                                PaperStyle.GRID.key -> {
                                    var y = step
                                    while (y < size.height) {
                                        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                                        y += step
                                    }
                                    var x = step
                                    while (x < size.width) {
                                        drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1f)
                                        x += step
                                    }
                                }
                                PaperStyle.DOTTED.key -> {
                                    var y = step
                                    while (y < size.height) {
                                        var x = step
                                        while (x < size.width) {
                                            drawCircle(lineColor.copy(alpha = 0.35f), 1.8f, Offset(x, y))
                                            x += step
                                        }
                                        y += step
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(noteScrollState)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = if (isTablet) 900.dp else 780.dp)
                                .align(Alignment.TopCenter)
                                .onSizeChanged { notePaperBoxSize = it }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 640.dp)
                                    .padding(horizontal = if (isTablet) 24.dp else 16.dp, vertical = 14.dp)
                                    .padding(bottom = if (isDrawMode) 120.dp else 32.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                // Find & Replace Bar (only shown when requested)
                if (showFindReplace) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(0.5.dp, hairlineColor)
                    ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = findQuery,
                                        onValueChange = { findQuery = it },
                                        label = { Text("Find") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = replaceQuery,
                                        onValueChange = { replaceQuery = it },
                                        label = { Text("Replace") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val matchCount = if (findQuery.isBlank()) 0 else Regex(Regex.escape(findQuery), RegexOption.IGNORE_CASE).findAll(bodyField.text).count()
                                    Text("$matchCount matches", style = MaterialTheme.typography.labelMedium)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = {
                                        if (findQuery.isNotBlank()) {
                                            val updated = bodyField.text.replace(findQuery, replaceQuery, ignoreCase = true)
                                            pushBodyEdit(updated)
                                        }
                                    }) { Text("Replace All") }
                                    IconButton(onClick = { showFindReplace = false }) {
                                        Icon(Icons.Rounded.Close, "Close Find")
                                    }
                                }
                            }
                        }
                }

                // Title Input (starts cleanly at the top like Apple Notes)
                BasicTextField(
                    value = title,
                    onValueChange = { title = it },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_title_input"),
                    decorationBox = { inner ->
                        if (title.isEmpty()) {
                            Text(
                                "Title",
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            )
                        }
                        inner()
                    }
                )

                // Subtle Folder/Tag indicator ONLY if already assigned
                if (currentFolderName != null || noteTags.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (currentFolderName != null) {
                            item {
                                AssistChip(
                                    onClick = { showFolderTagDialog = true },
                                    label = { Text(currentFolderName, style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Rounded.Folder, null, Modifier.size(14.dp)) },
                                    modifier = Modifier.heightIn(min = 32.dp)
                                )
                            }
                        }
                        items(noteTags) { tag ->
                            InputChip(
                                selected = false,
                                onClick = { scope.launch { notesRepository.removeTagFromNote(noteId, tag.id) } },
                                label = { Text("#${tag.name}", style = MaterialTheme.typography.labelSmall) },
                                trailingIcon = { Icon(Icons.Rounded.Close, "Remove tag", Modifier.size(12.dp)) },
                                modifier = Modifier.heightIn(min = 32.dp)
                            )
                        }
                    }
                }

                // Body Rich Text & Visual Tables
                Column(modifier = Modifier.fillMaxWidth()) {
                    val chosenFamily = when (fontStyleKey) {
                        "SERIF" -> FontFamily.Serif
                        "MONO" -> FontFamily.Monospace
                        else -> MaterialTheme.typography.bodyLarge.fontFamily
                    }
                    val chosenAlign = when (textAlignKey) {
                        "CENTER" -> TextAlign.Center
                        "RIGHT" -> TextAlign.End
                        else -> TextAlign.Start
                    }
                    val textDecor = when {
                        isUnderline && isStrike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                        isUnderline -> TextDecoration.Underline
                        isStrike -> TextDecoration.LineThrough
                        else -> TextDecoration.None
                    }
                    val bodyTextStyle = TextStyle(
                        fontFamily = chosenFamily,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp + 9).sp,
                        fontWeight = if (isBold) FontWeight.SemiBold else FontWeight.Normal,
                        fontStyle = if (isItalic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = textDecor,
                        textAlign = chosenAlign,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val headingColor = MaterialTheme.colorScheme.primary
                    val bulletColor = MaterialTheme.colorScheme.primary
                    val highlightBg = if (isDark) Color(0x55EAB308) else Color(0x88FDE047)
                    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f)
                    val markdownVisual = remember(fontSizeSp, headingColor, bulletColor, highlightBg, codeBg) {
                        MarkdownVisualTransformation(
                            baseFontSizeSp = fontSizeSp,
                            headingColor = headingColor,
                            bulletColor = bulletColor,
                            highlightBg = highlightBg,
                            codeBg = codeBg
                        )
                    }
                    val segments = remember(bodyField.text) { parseNoteBodySegments(bodyField.text) }
                    val hasVisualTables = remember(segments) { segments.any { it is NoteBodySegment.TableSegment } }

                    if (!hasVisualTables) {
                        BasicTextField(
                            value = bodyField,
                            onValueChange = { newVal ->
                                activeSegmentStart = 0
                                activeSegmentEnd = 0
                                activeSegmentSelection = TextRange.Zero
                                if (newVal.text != bodyField.text) {
                                    undoStack.add(newVal.text)
                                    if (undoStack.size > 40) undoStack.removeAt(0)
                                    redoStack.clear()
                                }
                                bodyField = newVal
                            },
                            textStyle = bodyTextStyle,
                            visualTransformation = markdownVisual,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = if (isChecklistVisible) 36.dp else if (pageInkStrokes.isNotEmpty() || isDrawMode) 90.dp else 260.dp)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        activeSegmentStart = 0
                                        activeSegmentEnd = 0
                                        activeSegmentSelection = TextRange.Zero
                                    }
                                }
                                .testTag("editor_body_input"),
                            decorationBox = { inner ->
                                if (bodyField.text.isEmpty()) {
                                    Text(
                                        "Write your note…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    )
                                }
                                inner()
                            }
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().testTag("editor_body_input"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            segments.forEach { seg ->
                                when (seg) {
                                    is NoteBodySegment.TextSegment -> {
                                        if (seg.text.isNotBlank()) {
                                            var segField by remember(seg.start, seg.text) {
                                                val preservedSel = if (activeSegmentStart == seg.start) {
                                                    TextRange(
                                                        activeSegmentSelection.start.coerceIn(0, seg.text.length),
                                                        activeSegmentSelection.end.coerceIn(0, seg.text.length)
                                                    )
                                                } else {
                                                    TextRange(seg.text.length)
                                                }
                                                mutableStateOf(TextFieldValue(seg.text, selection = preservedSel))
                                            }
                                            BasicTextField(
                                                value = segField,
                                                onValueChange = { updatedField ->
                                                    segField = updatedField
                                                    activeSegmentStart = seg.start
                                                    activeSegmentEnd = seg.end
                                                    activeSegmentSelection = updatedField.selection
                                                    if (updatedField.text != seg.text) {
                                                        val full = bodyField.text
                                                        val s = seg.start.coerceIn(0, full.length)
                                                        val e = seg.end.coerceIn(s, full.length)
                                                        val rebuilt = full.substring(0, s) + updatedField.text + full.substring(e)
                                                        activeSegmentEnd = s + updatedField.text.length
                                                        pushBodyEdit(rebuilt, s + updatedField.selection.end)
                                                    }
                                                },
                                                textStyle = bodyTextStyle,
                                                visualTransformation = markdownVisual,
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onFocusChanged { focusState ->
                                                        if (focusState.isFocused) {
                                                            activeSegmentStart = seg.start
                                                            activeSegmentEnd = seg.end
                                                            activeSegmentSelection = segField.selection
                                                        }
                                                    }
                                            )
                                        }
                                    }
                                    is NoteBodySegment.TableSegment -> {
                                        VisualNoteTableCard(
                                            rows = seg.rows,
                                            onCellClick = { rIdx, cIdx ->
                                                quickCellEditState = Triple(seg.start..seg.end, seg.rows, rIdx to cIdx)
                                            },
                                            onEdit = {
                                                tableRows = seg.rows
                                                editingTableRange = seg.start..seg.end
                                                showTableEditor = true
                                            },
                                            onDelete = {
                                                val full = bodyField.text
                                                val s = seg.start.coerceIn(0, full.length)
                                                val e = seg.end.coerceIn(s, full.length)
                                                val removed = (full.substring(0, s) + full.substring(e))
                                                    .replace(Regex("\n{3,}"), "\n\n")
                                                    .trimStart('\n')
                                                pushBodyEdit(removed, s.coerceIn(0, removed.length))
                                            }
                                        )
                                    }
                                }
                            }

                            if (segments.lastOrNull() is NoteBodySegment.TableSegment) {
                                var trailingDraft by remember(bodyField.text) { mutableStateOf("") }
                                BasicTextField(
                                    value = trailingDraft,
                                    onValueChange = { txt ->
                                        trailingDraft = txt
                                        if (txt.isNotEmpty()) {
                                            val appended = bodyField.text.trimEnd('\n') + "\n\n" + txt
                                            pushBodyEdit(appended, appended.length)
                                            trailingDraft = ""
                                        }
                                    },
                                    textStyle = bodyTextStyle,
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp),
                                    decorationBox = { inner ->
                                        if (trailingDraft.isEmpty()) {
                                            Text(
                                                "Tap to continue writing below table…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                            )
                                        }
                                        inner()
                                    }
                                )
                            }
                        }
                    }
                }

                // Inline Table Builder (clean scrollable grid + -Col support + Insert/Update)
                if (showTableEditor) {
                    val colCount = tableRows.firstOrNull()?.size ?: 2
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(0.5.dp, hairlineColor)
                    ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        if (editingTableRange != null) "Edit Table" else "New Table",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(end = 6.dp)
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            tableRows = tableRows + listOf(List(colCount) { "" })
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("+ Row") }
                                    TextButton(
                                        onClick = {
                                            if (tableRows.size > 1) tableRows = tableRows.dropLast(1)
                                        },
                                        enabled = tableRows.size > 1,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("- Row") }
                                    FilledTonalButton(
                                        onClick = {
                                            tableRows = tableRows.map { row -> row + "" }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("+ Col") }
                                    TextButton(
                                        onClick = {
                                            if (colCount > 1) {
                                                tableRows = tableRows.map { row -> row.dropLast(1) }
                                            }
                                        },
                                        enabled = colCount > 1,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("- Col") }
                                    Button(
                                        onClick = {
                                            val md = formatMarkdownTable(tableRows)
                                            val range = editingTableRange
                                            if (range != null) {
                                                val full = bodyField.text
                                                val s = range.first.coerceIn(0, full.length)
                                                val e = range.last.coerceIn(s, full.length)
                                                val updated = full.substring(0, s) + md + full.substring(e)
                                                pushBodyEdit(updated, s + md.length)
                                            } else {
                                                val prefix = if (bodyField.text.isBlank()) "" else bodyField.text.trimEnd('\n') + "\n\n"
                                                val updated = prefix + md + "\n"
                                                pushBodyEdit(updated, updated.length)
                                            }
                                            editingTableRange = null
                                            showTableEditor = false
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("table_insert_btn")
                                    ) {
                                        Text(if (editingTableRange != null) "Update" else "Insert")
                                    }
                                    IconButton(onClick = {
                                        editingTableRange = null
                                        showTableEditor = false
                                    }) {
                                        Icon(Icons.Rounded.Close, "Close table")
                                    }
                                }

                                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        tableRows.forEachIndexed { rIdx, row ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                row.forEachIndexed { cIdx, cell ->
                                                    OutlinedTextField(
                                                        value = cell,
                                                        onValueChange = { updated ->
                                                            tableRows = tableRows.mapIndexed { rr, list ->
                                                                if (rr == rIdx) {
                                                                    list.mapIndexed { cc, existing ->
                                                                        if (cc == cIdx) updated else existing
                                                                    }
                                                                } else list
                                                            }
                                                        },
                                                        placeholder = {
                                                            Text(
                                                                if (rIdx == 0) "Header ${cIdx + 1}" else "Cell",
                                                                style = MaterialTheme.typography.bodySmall
                                                            )
                                                        },
                                                        singleLine = true,
                                                        modifier = Modifier.width(126.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                // Clean Checklist cleanly stacked inside main Column (never overlaps Title/Body!)
                if (isChecklistVisible) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                            checklistItems.forEach { item ->
                                var itemMenuExpanded by remember(item.id) { mutableStateOf(false) }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable { scope.launch { notesRepository.toggleChecklistItem(item) } }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (item.isChecked) MaterialTheme.colorScheme.primary
                                                    else Color.Transparent
                                                )
                                                .border(
                                                    width = if (item.isChecked) 0.dp else 1.5.dp,
                                                    color = if (item.isChecked) Color.Transparent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                                    shape = CircleShape
                                                )
                                        ) {
                                            if (item.isChecked) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = "Checked",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (item.isChecked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurface
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { editingChecklistItem = item }
                                    )
                                    Box {
                                        IconButton(onClick = { itemMenuExpanded = true }) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "Item options",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = itemMenuExpanded,
                                            onDismissRequest = { itemMenuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Edit") },
                                                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    editingChecklistItem = item
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    scope.launch { notesRepository.deleteChecklistItem(item) }
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                                BasicTextField(
                                    value = newChecklistInput,
                                    onValueChange = { newChecklistInput = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = {
                                        if (newChecklistInput.isNotBlank()) {
                                            val txt = newChecklistInput.trim()
                                            newChecklistInput = ""
                                            scope.launch { notesRepository.addChecklistItem(noteId, txt) }
                                        }
                                    }),
                                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                                    decorationBox = { inner ->
                                        if (newChecklistInput.isEmpty()) {
                                            Text(
                                                "Add checklist item…",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                            )
                                        }
                                        inner()
                                    }
                                )
                                if (newChecklistInput.isNotBlank()) {
                                    TextButton(onClick = {
                                        val txt = newChecklistInput.trim()
                                        newChecklistInput = ""
                                        scope.launch { notesRepository.addChecklistItem(noteId, txt) }
                                    }) {
                                        Text("Add")
                                    }
                                } else if (checklistItems.isEmpty() && note?.noteType != NoteType.CHECKLIST.name) {
                                    IconButton(onClick = { showChecklistComposer = false }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Close checklist", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                }

                // Inline Apple Notes-style Photos (Small / Medium / Large, Tap for Crop/Resize/Delete)
                val imageAttachments = remember(attachments) { attachments.filter { it.attachmentType == "IMAGE" } }
                val otherAttachments = remember(attachments) { attachments.filterNot { it.attachmentType == "IMAGE" } }

                if (imageAttachments.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        imageAttachments.forEach { att ->
                            key(att.id, inlineImageTierVersion) {
                                val sizeTier = remember(att.id, inlineImageTierVersion) {
                                    overlayStore.getNoteImageSizeTier(att.id)
                                }
                                val isImgSelected = selectedInlineImageId == att.id
                                val imgModifier = when (sizeTier) {
                                    "SMALL" -> Modifier.width(116.dp).height(116.dp)
                                    "LARGE" -> Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 380.dp)
                                    else -> Modifier.widthIn(max = 260.dp).fillMaxWidth(0.68f).heightIn(min = 120.dp, max = 240.dp)
                                }

                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = if (sizeTier == "LARGE") Modifier.fillMaxWidth() else Modifier
                                ) {
                                    Box(
                                        modifier = imgModifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(
                                                width = if (isImgSelected) 1.5.dp else 0.5.dp,
                                                color = if (isImgSelected) MaterialTheme.colorScheme.primary else hairlineColor,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable {
                                                selectedInlineImageId = if (isImgSelected) null else att.id
                                            }
                                    ) {
                                        AsyncImage(
                                            model = File(att.localPath),
                                            contentDescription = att.fileName,
                                            contentScale = if (sizeTier == "SMALL") ContentScale.Crop else ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    AnimatedVisibility(visible = isImgSelected) {
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            tonalElevation = 2.dp,
                                            shadowElevation = 2.dp,
                                            border = BorderStroke(0.5.dp, hairlineColor)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                listOf("SMALL" to "S", "MEDIUM" to "M", "LARGE" to "L").forEach { (tier, shortLabel) ->
                                                    val activeTier = sizeTier == tier
                                                    Surface(
                                                        onClick = {
                                                            overlayStore.setNoteImageSizeTier(att.id, tier)
                                                            inlineImageTierVersion++
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = if (activeTier) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                                        modifier = Modifier.minimumInteractiveComponentSize()
                                                    ) {
                                                        Text(
                                                            text = shortLabel,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = if (activeTier) FontWeight.Bold else FontWeight.Medium,
                                                            color = if (activeTier) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                        )
                                                    }
                                                }
                                                IconButton(onClick = { previewImageAttachment = att }) {
                                                    Icon(Icons.Rounded.OpenInFull, contentDescription = "View full photo", modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(onClick = { pendingCropAttachment = att }) {
                                                    Icon(Icons.Rounded.Crop, contentDescription = "Crop photo", modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(onClick = {
                                                    val file = File(att.localPath)
                                                    if (file.exists()) DocumentExportImportManager.shareFile(context, file, att.mimeType)
                                                }) {
                                                    Icon(Icons.Rounded.Share, contentDescription = "Share photo", modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(onClick = {
                                                    selectedInlineImageId = null
                                                    scope.launch { mediaRepository.removeAttachment(att) }
                                                }) {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = "Delete photo",
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Non-image Attachments Section (PDF, Video, Audio, Files, Links)
                if (otherAttachments.isNotEmpty()) {
                    Text(
                        "Files (${otherAttachments.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    otherAttachments.forEach { att ->
                        key(att.id) {
                        Card(
                            border = BorderStroke(0.5.dp, hairlineColor),
                            onClick = {
                                when (att.attachmentType) {
                                    "PDF" -> onOpenPdf(att.localPath)
                                    "LINK" -> {
                                        val url = if (att.localPath.startsWith("http")) att.localPath else "https://${att.localPath}"
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    }
                                    "AUDIO" -> onOpenVoice(noteId)
                                    else -> {
                                        val file = File(att.localPath)
                                        if (file.exists()) {
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(uri, att.mimeType)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
                                                .onFailure { Toast.makeText(context, "No app found for ${att.fileName}", Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                }
                            },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    when (att.attachmentType) {
                                        "PDF" -> Icons.Rounded.PictureAsPdf
                                        "VIDEO" -> Icons.Rounded.VideoFile
                                        "AUDIO" -> Icons.Rounded.AudioFile
                                        "LINK" -> Icons.Rounded.Language
                                        else -> Icons.Rounded.InsertDriveFile
                                    },
                                    contentDescription = att.attachmentType,
                                    modifier = Modifier.size(26.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(att.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${att.attachmentType} • ${formatBytes(att.fileSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                var attMenuExpanded by remember(att.id) { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { attMenuExpanded = true }) {
                                        Icon(
                                            Icons.Rounded.MoreVert,
                                            contentDescription = "Attachment options",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = attMenuExpanded,
                                        onDismissRequest = { attMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Share") },
                                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                            onClick = {
                                                attMenuExpanded = false
                                                val file = File(att.localPath)
                                                if (file.exists()) DocumentExportImportManager.shareFile(context, file, att.mimeType)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                attMenuExpanded = false
                                                scope.launch { mediaRepository.removeAttachment(att) }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                }

                // OCR & Transcripts
                if (ocrResults.isNotEmpty() || transcripts.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(0.5.dp, hairlineColor)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (ocrResults.isNotEmpty()) {
                                Text("Extracted OCR (${ocrResults.size})", style = MaterialTheme.typography.labelLarge)
                                Text(ocrResults.first().extractedText.take(220), style = MaterialTheme.typography.bodySmall)
                            }
                            if (transcripts.isNotEmpty()) {
                                Text("Voice Transcript", style = MaterialTheme.typography.labelLarge)
                                Text(transcripts.first().fullText.take(220), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                // Backlinks & Related Notes
                if (links.isNotEmpty()) {
                    Text("Linked Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(links) { link ->
                            val linkedId = if (link.sourceNoteId == noteId) link.targetNoteId else link.sourceNoteId
                            val linkedNote = allNotes.firstOrNull { it.id == linkedId }
                            if (linkedNote != null) {
                                AssistChip(
                                    onClick = { onOpenNote(linkedNote.id) },
                                    label = { Text(linkedNote.title.ifBlank { "Untitled" }) },
                                    leadingIcon = { Icon(Icons.Rounded.Link, null, Modifier.size(16.dp)) }
                                )
                            }
                        }
                    }
                }
            }

            // Direct-Page Samsung Notes Smooth Bezier Ink Layer (no separate box; scrolls 1:1 with note!)
            val currentDrawMode by rememberUpdatedState(isDrawMode)
            val currentToolNow by rememberUpdatedState(drawTool)
            val currentColorNow by rememberUpdatedState(inkColorHex)
            val currentWidthNow by rememberUpdatedState(inkStrokeWidth)
            val currentEraserNow by rememberUpdatedState(inkEraserSize)
            val currentPaperSizeNow by rememberUpdatedState(notePaperBoxSize)
            val currentPageInk by rememberUpdatedState(pageInkStrokes)

            val directInkModifier = if (isDrawMode) {
                Modifier.pointerInput(noteId) {
                    awaitPointerEventScope {
                        while (true) {
                            val first = awaitPointerEvent()
                            val pressed = first.changes.filter { it.pressed }
                            val down = pressed.firstOrNull() ?: continue

                            // 2-finger scroll OR explicit Pan tool scrolls the note page cleanly
                            if (pressed.size >= 2 || currentToolNow == DrawTool.PAN) {
                                var ev = first
                                while (true) {
                                    val pan = ev.calculatePan()
                                    if (pan.y != 0f) {
                                        noteScrollState.dispatchRawDelta(-pan.y)
                                    }
                                    ev.changes.forEach { it.consume() }
                                    ev = awaitPointerEvent()
                                    if (ev.changes.none { it.pressed }) break
                                }
                                continue
                            }

                            liveInkOverlay.isPointerDown = true
                            val w = currentPaperSizeNow.width.coerceAtLeast(100).toFloat()
                            val baseH = (w / NOTEBOOK_PAGE_ASPECT).coerceAtLeast(100f)

                            fun toNorm(p: Offset, pressure: Float): StrokePoint = StrokePoint(
                                x = (p.x / w).coerceIn(0f, 1f),
                                y = (p.y / baseH).coerceIn(0f, 8f),
                                pressure = pressure.coerceIn(0.4f, 1.4f)
                            )

                            val toolNow = currentToolNow
                            val isEraserNow = toolNow == DrawTool.ERASER_PARTIAL || toolNow == DrawTool.ERASER_STROKE

                            if (isEraserNow) {
                                val undoSnap = currentPageInk
                                var didErase = false
                                fun eraseAt(pt: StrokePoint) {
                                    if (toolNow == DrawTool.ERASER_STROKE) {
                                        val hit = (currentEraserNow / 420f).coerceIn(0.02f, 0.08f)
                                        val rem = pageInkStrokes.filterNot { st ->
                                            st.points.any { hypot(it.x - pt.x, it.y - pt.y) < hit }
                                        }
                                        if (rem.size != pageInkStrokes.size) {
                                            didErase = true
                                            pageInkStrokes = rem
                                        }
                                    } else {
                                        val radius = (currentEraserNow / 280f).coerceIn(0.015f, 0.09f)
                                        var changed = false
                                        val outList = mutableListOf<CanvasStroke>()
                                        pageInkStrokes.forEach { st ->
                                            val segs = splitStrokeOutsideRadius(st, pt.x, pt.y, radius)
                                            if (segs.size != 1 || segs.firstOrNull()?.points?.size != st.points.size) {
                                                changed = true
                                            }
                                            outList.addAll(segs)
                                        }
                                        if (changed) {
                                            didErase = true
                                            pageInkStrokes = outList
                                        }
                                    }
                                }

                                eraseAt(toNorm(down.position, down.pressure))
                                down.consume()
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    eraseAt(toNorm(ch.position, ch.pressure))
                                    ch.consume()
                                }
                                liveInkOverlay.isPointerDown = false
                                if (didErase) {
                                    inkUndoStack.add(undoSnap)
                                    if (inkUndoStack.size > 30) inkUndoStack.removeAt(0)
                                    inkRedoStack.clear()
                                    persistPageInk(pageInkStrokes)
                                }
                                continue
                            }

                            val startPt = toNorm(down.position, down.pressure)
                            liveInkOverlay.activePoints = listOf(startPt)
                            down.consume()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val np = toNorm(ch.position, ch.pressure)
                                val last = liveInkOverlay.activePoints.lastOrNull()
                                if (last == null || hypot(np.x - last.x, np.y - last.y) > 0.0025f) {
                                    liveInkOverlay.activePoints = liveInkOverlay.activePoints + np
                                }
                                ch.consume()
                            }
                            val finished = liveInkOverlay.activePoints
                            liveInkOverlay.activePoints = emptyList()
                            liveInkOverlay.isPointerDown = false
                            if (finished.isNotEmpty() && currentDrawMode) {
                                val newStroke = CanvasStroke(
                                    id = UUID.randomUUID().toString(),
                                    tool = toolNow,
                                    colorHex = currentColorNow,
                                    strokeWidth = when (toolNow) {
                                        DrawTool.HIGHLIGHTER -> currentWidthNow * 2.5f
                                        DrawTool.BRUSH -> currentWidthNow * 1.5f
                                        DrawTool.PENCIL -> currentWidthNow * 0.8f
                                        else -> currentWidthNow
                                    },
                                    alpha = when (toolNow) {
                                        DrawTool.HIGHLIGHTER -> 0.35f
                                        DrawTool.PENCIL -> 0.78f
                                        else -> 1f
                                    },
                                    points = finished
                                )
                                inkUndoStack.add(currentPageInk)
                                if (inkUndoStack.size > 30) inkUndoStack.removeAt(0)
                                inkRedoStack.clear()
                                persistPageInk(currentPageInk + newStroke)
                            }
                        }
                    }
                }
            } else Modifier

            if (pageInkStrokes.isNotEmpty() || isDrawMode) {
                val preparedNoteInk = remember(pageInkStrokes, notePaperBoxSize) {
                    val w = notePaperBoxSize.width.coerceAtLeast(1).toFloat()
                    val baseH = (w / NOTEBOOK_PAGE_ASPECT).coerceAtLeast(1f)
                    prepareCanvasStrokes(pageInkStrokes, originX = 0f, pageWidthPx = w, basePageHeightPx = baseH)
                }
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer()
                        .then(directInkModifier)
                ) {
                    preparedNoteInk.forEach { st ->
                        drawPreparedStroke(st, highlighted = false)
                    }
                }
                LiveNoteInkOverlayCanvas(
                    modifier = Modifier.matchParentSize(),
                    liveState = liveInkOverlay,
                    drawTool = drawTool,
                    inkColorHex = inkColorHex,
                    inkStrokeWidth = inkStrokeWidth
                )
            }
                        }
                    }

                    // Samsung Notes-style slim floating Draw Dock right over the open note page
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isDrawMode,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        SamsungFloatingDrawDock(
                            isExpanded = isDrawDockExpanded,
                            onExpandedChange = { isDrawDockExpanded = it },
                            dragOffset = drawDockOffset,
                            onDragDelta = { drawDockOffset += it },
                            activeTool = drawTool,
                            onSelectTool = { t ->
                                drawTool = t
                                if (t in listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER)) {
                                    toolbarConfig = toolbarConfig.copy(lastPenToolName = t.name)
                                    overlayStore.saveToolbarConfig(toolbarConfig)
                                }
                            },
                            preferredEraserTool = preferredEraserTool,
                            onSelectPreferredEraser = { preferredEraserTool = it },
                            selectedColorHex = inkColorHex,
                            onSelectColorHex = { inkColorHex = it },
                            strokeWidth = inkStrokeWidth,
                            onStrokeWidthChange = { inkStrokeWidth = it },
                            eraserSize = inkEraserSize,
                            onEraserSizeChange = { inkEraserSize = it },
                            canUndo = inkUndoStack.isNotEmpty(),
                            onUndo = {
                                if (inkUndoStack.isNotEmpty()) {
                                    inkRedoStack.add(pageInkStrokes)
                                    persistPageInk(inkUndoStack.removeAt(inkUndoStack.lastIndex))
                                }
                            },
                            canRedo = inkRedoStack.isNotEmpty(),
                            onRedo = {
                                if (inkRedoStack.isNotEmpty()) {
                                    inkUndoStack.add(pageInkStrokes)
                                    persistPageInk(inkRedoStack.removeAt(inkRedoStack.lastIndex))
                                }
                            },
                            onClearPage = {
                                if (pageInkStrokes.isNotEmpty()) {
                                    inkUndoStack.add(pageInkStrokes)
                                    inkRedoStack.clear()
                                    persistPageInk(emptyList())
                                }
                            },
                            toolbarConfig = toolbarConfig,
                            onUpdateToolbarConfig = {
                                toolbarConfig = it
                                overlayStore.saveToolbarConfig(it)
                            },
                            onOpenFullPad = { onOpenDrawing(noteId) },
                            onDoneDrawing = { isDrawMode = false },
                            showShapesInBar = false,
                            isTabletLayout = isTablet,
                            isAutoHidden = isInkDockAutoHidden
                        )
                    }
                }
            }
        }
    }

    // More Options & Note Info Bottom Sheet
    if (showMoreSheet) {
        val current = note
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wideSheet = maxWidth >= 540.dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Note Info & Options", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

                    // Note Stats & Folder/Tags Summary moved cleanly out of editor canvas
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (current != null) {
                                Text(
                                    text = "Created ${dateFormatter.format(Date(current.createdAt))}  •  Edited ${dateFormatter.format(Date(current.modifiedAt))}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "$wordCount words  •  $charCount characters",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { showMoreSheet = false; showFolderTagDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(currentFolderName ?: "Folder & Tags")
                                }
                                if (noteTags.isNotEmpty()) {
                                    Text(
                                        noteTags.joinToString(" ") { "#${it.name}" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Quick Insert Row inside Sheet for immediate discoverability
                    Text("Insert & Attach", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    showMoreSheet = false
                                    delay(90)
                                    runCatching {
                                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }.onFailure {
                                        Toast.makeText(context, "Could not open photo picker", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Image, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photo")
                        }
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    showMoreSheet = false
                                    delay(90)
                                    runCatching {
                                        docPicker.launch(arrayOf("application/pdf", "image/*", "text/*", "*/*"))
                                    }.onFailure {
                                        Toast.makeText(context, "Could not open file picker", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("File / PDF")
                        }
                        FilledTonalButton(
                            onClick = {
                                showMoreSheet = false
                                editingTableRange = null
                                tableRows = listOf(listOf("Column 1", "Column 2"), listOf("", ""))
                                showTableEditor = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.TableChart, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Table")
                        }
                        FilledTonalButton(
                            onClick = {
                                showMoreSheet = false
                                isDrawMode = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Draw, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Draw")
                        }
                    }

                    // Quick Actions Row
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        SheetQuickAction(
                            icon = if (current?.isPinned == true) Icons.Rounded.PushPin else Icons.Rounded.OutlinedFlag,
                            label = if (current?.isPinned == true) "Pinned" else "Pin",
                            active = current?.isPinned == true,
                            onClick = { scope.launch { notesRepository.togglePin(noteId) } }
                        )
                        SheetQuickAction(
                            icon = if (current?.isFavorite == true) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            label = if (current?.isFavorite == true) "Starred" else "Favorite",
                            active = current?.isFavorite == true,
                            onClick = { scope.launch { notesRepository.toggleFavorite(noteId) } }
                        )
                        SheetQuickAction(
                            icon = if (current?.isLocked == true) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                            label = if (current?.isLocked == true) "Unlock" else "Lock",
                            active = current?.isLocked == true,
                            onClick = {
                                scope.launch {
                                    val nextLocked = !(current?.isLocked ?: false)
                                    notesRepository.setNoteLocked(noteId, nextLocked, bodyField.text)
                                    Toast.makeText(context, if (nextLocked) "Note encrypted & locked" else "Note unlocked", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        SheetQuickAction(
                            icon = Icons.Rounded.NotificationsActive,
                            label = "Remind",
                            active = false,
                            onClick = { showReminderDialog = true; showMoreSheet = false }
                        )
                    }

                    Text("Note Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(NoteColorPalette) { opt ->
                            val isSel = cardColorHex.equals(opt.hex, true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(opt.swatchColor)
                                    .border(
                                        width = if (isSel) 2.5.dp else 1.dp,
                                        color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable { cardColorHex = opt.hex }
                            ) {
                                if (isSel) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF102438))
                                }
                            }
                        }
                    }

                    Text("Paper Style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PaperStyle.entries.forEach { ps ->
                            FilterChip(
                                selected = paperStyleKey == ps.key,
                                onClick = { paperStyleKey = ps.key },
                                label = { Text(ps.labelEn) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    HorizontalDivider()

                    if (wideSheet) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showMoreSheet = false; showFindReplace = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.FindReplace, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Find & Replace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { showMoreSheet = false; showExportSheet = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.IosShare, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Export & Share", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showMoreSheet = false; showVersionsSheet = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.History, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("History (${versions.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            notesRepository.duplicateNote(noteId)
                                            Toast.makeText(context, "Note duplicated", Toast.LENGTH_SHORT).show()
                                            showMoreSheet = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Duplicate Note", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showMoreSheet = false; showCopyToNoteDialog = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.DriveFileMove, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy to Note", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            notesRepository.moveToTrash(noteId)
                                            showMoreSheet = false
                                            onBack()
                                        }
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Move to Trash", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    } else {
                        ListItem(
                            headlineContent = { Text("Find & Replace") },
                            leadingContent = { Icon(Icons.Rounded.FindReplace, null) },
                            modifier = Modifier.clickable { showMoreSheet = false; showFindReplace = true }
                        )
                        ListItem(
                            headlineContent = { Text("Export & Share (PDF / DOCX / TXT / MD)") },
                            leadingContent = { Icon(Icons.Rounded.IosShare, null) },
                            modifier = Modifier.clickable { showMoreSheet = false; showExportSheet = true }
                        )
                        ListItem(
                            headlineContent = { Text("Version History & Recovery (${versions.size})") },
                            leadingContent = { Icon(Icons.Rounded.History, null) },
                            modifier = Modifier.clickable { showMoreSheet = false; showVersionsSheet = true }
                        )
                        ListItem(
                            headlineContent = { Text("Duplicate Note") },
                            leadingContent = { Icon(Icons.Rounded.ContentCopy, null) },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    notesRepository.duplicateNote(noteId)
                                    Toast.makeText(context, "Note duplicated", Toast.LENGTH_SHORT).show()
                                    showMoreSheet = false
                                }
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Copy Content into Another Note") },
                            leadingContent = { Icon(Icons.Rounded.DriveFileMove, null) },
                            modifier = Modifier.clickable { showMoreSheet = false; showCopyToNoteDialog = true }
                        )
                        ListItem(
                            headlineContent = { Text("Move to Trash", color = MaterialTheme.colorScheme.error) },
                            leadingContent = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    notesRepository.moveToTrash(noteId)
                                    showMoreSheet = false
                                    onBack()
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (showExportSheet && note != null) {
        NoteExportSheet(
            note = note!!,
            plainContent = bodyField.text,
            checklistItems = checklistItems,
            attachments = attachments,
            strokes = strokes,
            onDismiss = { showExportSheet = false }
        )
    }

    if (showAiSheet && note != null) {
        NoteAiAssistantSheet(
            note = note!!,
            currentTitle = title,
            currentBody = bodyField.text,
            allNotes = allNotes,
            aiRepository = aiRepository,
            aiConsentGranted = aiConsentGranted,
            onGrantConsent = onGrantAiConsent,
            onApplyTitle = { newT -> title = newT },
            onApplyBody = { newB -> pushBodyEdit(newB) },
            onAddTags = { tags -> scope.launch { tags.forEach { notesRepository.addTagToNote(noteId, it) } } },
            onAddChecklist = { items -> scope.launch { items.forEach { notesRepository.addChecklistItem(noteId, it) } } },
            onApplyColorHex = { hex -> if (cardColorHex == "#FFFDF9") cardColorHex = hex },
            onSaveAsTemplate = { tpl -> scope.launch { notesRepository.saveCustomTemplate(tpl) } },
            onOpenNote = onOpenNote,
            onDismiss = { showAiSheet = false }
        )
    }

    if (showVersionsSheet) {
        NoteVersionHistorySheet(
            versions = versions,
            currentTitle = title,
            currentBody = bodyField.text,
            onRestore = { ver ->
                scope.launch {
                    notesRepository.restoreVersion(noteId, ver)
                    title = ver.titleSnapshot
                    pushBodyEdit(ver.contentSnapshot)
                    showVersionsSheet = false
                    Toast.makeText(context, "Restored v${ver.versionNumber}", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showVersionsSheet = false }
        )
    }

    if (showReminderDialog) {
        ReminderSetupDialog(
            noteId = noteId,
            defaultTitle = title.ifBlank { "Note Reminder" },
            onSave = { rem ->
                scope.launch {
                    notesRepository.saveReminder(rem)
                    com.example.domain.reminders.ReminderScheduler.scheduleReminder(context, rem)
                    showReminderDialog = false
                    Toast.makeText(context, "Reminder scheduled", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showReminderDialog = false }
        )
    }

    if (showLinkDialog) {
        var urlInput by remember { mutableStateOf("") }
        var linkTitle by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text("Add Website Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = urlInput, onValueChange = { urlInput = it }, label = { Text("URL (https://...)") })
                    OutlinedTextField(value = linkTitle, onValueChange = { linkTitle = it }, label = { Text("Label (optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (urlInput.isNotBlank()) {
                        scope.launch { mediaRepository.addLinkAttachment(noteId, urlInput, linkTitle) }
                    }
                    showLinkDialog = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showLinkDialog = false }) { Text("Cancel") } }
        )
    }

    if (showWikiLinkDialog) {
        val candidates = allNotes.filter { it.id != noteId && it.title.isNotBlank() }
        AlertDialog(
            onDismissRequest = { showWikiLinkDialog = false },
            title = { Text("Link to Note") },
            text = {
                if (candidates.isEmpty()) {
                    Text("Create another titled note first to link notes together.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(candidates) { target ->
                            ListItem(
                                headlineContent = { Text(target.title) },
                                leadingContent = { Icon(Icons.Rounded.Description, null) },
                                modifier = Modifier.clickable {
                                    val token = "[[${target.title}]]"
                                    val pos = bodyField.selection.start.coerceIn(0, bodyField.text.length)
                                    val updated = bodyField.text.substring(0, pos) + token + bodyField.text.substring(pos)
                                    pushBodyEdit(updated, pos + token.length)
                                    showWikiLinkDialog = false
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showWikiLinkDialog = false }) { Text("Close") } }
        )
    }

    if (showFolderTagDialog) {
        var newTagText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFolderTagDialog = false },
            title = { Text("Folder & Tags") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select Folder", style = MaterialTheme.typography.labelLarge)
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            scope.launch { notesRepository.moveNoteToFolder(noteId, null) }
                            showFolderTagDialog = false
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.FolderOff, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("No Folder")
                    }
                    allFolders.forEach { folder ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                scope.launch { notesRepository.moveNoteToFolder(noteId, folder.id) }
                                showFolderTagDialog = false
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(folder.name)
                        }
                    }
                    HorizontalDivider()
                    OutlinedTextField(
                        value = newTagText,
                        onValueChange = { newTagText = it },
                        label = { Text("Add Tag (e.g. study, urgent)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newTagText.isNotBlank()) {
                        scope.launch { notesRepository.addTagToNote(noteId, newTagText) }
                    }
                    showFolderTagDialog = false
                }) { Text("Done") }
            }
        )
    }

    if (showCopyToNoteDialog) {
        AlertDialog(
            onDismissRequest = { showCopyToNoteDialog = false },
            title = { Text("Copy Content Into Note") },
            text = {
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(allNotes.filter { it.id != noteId }) { target ->
                        ListItem(
                            headlineContent = { Text(target.title.ifBlank { "Untitled Note" }) },
                            modifier = Modifier.clickable {
                                scope.launch {
                                    notesRepository.copyNoteContentToAnotherNote(noteId, target.id)
                                    Toast.makeText(context, "Copied content to ${target.title}", Toast.LENGTH_SHORT).show()
                                    showCopyToNoteDialog = false
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCopyToNoteDialog = false }) { Text("Close") } }
        )
    }

    if (previewImageAttachment != null) {
        val imgAtt = previewImageAttachment!!
        AlertDialog(
            onDismissRequest = { previewImageAttachment = null },
            title = { Text(imgAtt.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                AsyncImage(
                    model = File(imgAtt.localPath),
                    contentDescription = imgAtt.fileName,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Fit
                )
            },
            confirmButton = {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = {
                        previewImageAttachment = null
                        selectedInlineImageId = null
                        scope.launch { mediaRepository.removeAttachment(imgAtt) }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(onClick = {
                        previewImageAttachment = null
                        pendingCropAttachment = imgAtt
                    }) {
                        Icon(Icons.Rounded.Crop, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Crop")
                    }
                    TextButton(onClick = {
                        DocumentExportImportManager.shareFile(context, File(imgAtt.localPath), imgAtt.mimeType)
                    }) { Text("Share") }
                }
            },
            dismissButton = {
                TextButton(onClick = { previewImageAttachment = null }) { Text("Close") }
            }
        )
    }

    quickCellEditState?.let { (range, rowsSnapshot, coords) ->
        val rIdx = coords.first
        val cIdx = coords.second
        var cellDraft by remember(range, rIdx, cIdx) {
            mutableStateOf(rowsSnapshot.getOrNull(rIdx)?.getOrNull(cIdx).orEmpty())
        }
        AlertDialog(
            onDismissRequest = { quickCellEditState = null },
            title = {
                Text(
                    if (rIdx == 0) "Edit Header (Col ${cIdx + 1})" else "Edit Cell (R${rIdx + 1}, C${cIdx + 1})",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = cellDraft,
                        onValueChange = { cellDraft = it },
                        label = { Text("Cell Value") },
                        singleLine = false,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = {
                            quickCellEditState = null
                            tableRows = rowsSnapshot
                            editingTableRange = range
                            showTableEditor = true
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.TableChart, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Full Table Editor (+Row / +Col)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updatedRows = rowsSnapshot.mapIndexed { rr, row ->
                        if (rr == rIdx) {
                            row.mapIndexed { cc, existing ->
                                if (cc == cIdx) cellDraft.replace("|", "/").replace("\n", " ") else existing
                            }
                        } else row
                    }
                    val md = formatMarkdownTable(updatedRows)
                    val full = bodyField.text
                    val s = range.first.coerceIn(0, full.length)
                    val e = range.last.coerceIn(s, full.length)
                    val updated = full.substring(0, s) + md + full.substring(e)
                    pushBodyEdit(updated, s + md.length)
                    quickCellEditState = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { quickCellEditState = null }) { Text("Cancel") }
            }
        )
    }


    pendingCropAttachment?.let { att ->
        ImageCropDialog(
            sourceFile = File(att.localPath),
            title = "Crop Photo",
            confirmLabel = "Save",
            onConfirm = { croppedBmp ->
                pendingCropAttachment = null
                scope.launch {
                    val tempFile = File(context.cacheDir, "recrop_${System.currentTimeMillis()}.png")
                    FileOutputStream(tempFile).use { croppedBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 95, it) }
                    mediaRepository.saveLocalFileAttachment(
                        noteId = noteId,
                        file = tempFile,
                        fileName = att.fileName,
                        mimeType = "image/png",
                        attachmentType = "IMAGE"
                    )
                    mediaRepository.removeAttachment(att)
                    tempFile.delete()
                    Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { pendingCropAttachment = null }
        )
    }

    editingChecklistItem?.let { itemToEdit ->
        var itemText by remember(itemToEdit.id) { mutableStateOf(itemToEdit.text) }
        AlertDialog(
            onDismissRequest = { editingChecklistItem = null },
            title = { Text("Edit Item") },
            text = {
                OutlinedTextField(
                    value = itemText,
                    onValueChange = { itemText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = itemText.isNotBlank(),
                    onClick = {
                        val trimmed = itemText.trim()
                        editingChecklistItem = null
                        scope.launch {
                            notesRepository.deleteChecklistItem(itemToEdit)
                            notesRepository.addChecklistItem(noteId, trimmed)
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        editingChecklistItem = null
                        scope.launch { notesRepository.deleteChecklistItem(itemToEdit) }
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { editingChecklistItem = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun VisualNoteTableCard(
    rows: List<List<String>>,
    onCellClick: (Int, Int) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val thinBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)
    var tableMenuExpanded by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)),
        border = BorderStroke(0.5.dp, thinBorder),
        modifier = Modifier.fillMaxWidth().testTag("visual_note_table_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f))
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Icon(
                    Icons.Rounded.TableChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Table (${rows.size} × $colCount)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(
                        onClick = { tableMenuExpanded = true },
                        modifier = Modifier.testTag("visual_table_more_btn")
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Table options", modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = tableMenuExpanded,
                        onDismissRequest = { tableMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = {
                                tableMenuExpanded = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = {
                                tableMenuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = thinBorder)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val availableW = maxWidth
                val rawWidths = remember(rows, colCount) {
                    List(colCount) { cIdx ->
                        val maxLen = rows.maxOfOrNull { it.getOrNull(cIdx).orEmpty().length } ?: 6
                        (maxLen * 9 + 34).coerceIn(96, 230).dp
                    }
                }
                val totalRaw = rawWidths.fold(0.dp) { acc, w -> acc + w }
                val finalWidths = if (totalRaw < availableW && totalRaw > 0.dp) {
                    val ratio = availableW / totalRaw
                    rawWidths.map { it * ratio }
                } else {
                    rawWidths
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    Column {
                        rows.forEachIndexed { rIdx, row ->
                            val isHeader = rIdx == 0
                            val rowBg = when {
                                isHeader -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                rIdx % 2 == 1 -> MaterialTheme.colorScheme.surface
                                else -> MaterialTheme.colorScheme.surfaceContainerLow
                            }
                            Row(
                                modifier = Modifier
                                    .height(IntrinsicSize.Min)
                                    .background(rowBg)
                            ) {
                                for (cIdx in 0 until colCount) {
                                    val cellText = row.getOrNull(cIdx).orEmpty()
                                    val colW = finalWidths[cIdx]
                                    Box(
                                        contentAlignment = Alignment.CenterStart,
                                        modifier = Modifier
                                            .width(colW)
                                            .fillMaxHeight()
                                            .clickable { onCellClick(rIdx, cIdx) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = cellText.ifBlank { "—" },
                                            style = if (isHeader) {
                                                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                            } else {
                                                MaterialTheme.typography.bodyMedium
                                            },
                                            color = if (cellText.isBlank()) {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                    if (cIdx < colCount - 1) {
                                        VerticalDivider(thickness = 0.5.dp, color = thinBorder)
                                    }
                                }
                            }
                            if (rIdx < rows.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = thinBorder)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorToolbarActionButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    showLabel: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    if (showLabel) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(14.dp),
            color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = 48.dp)
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    } else {
        IconButton(
            onClick = onClick,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.testTag(testTag)
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    }
}

@Composable
private fun SheetQuickAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LiveNoteInkOverlayCanvas(
    modifier: Modifier,
    liveState: LiveInkOverlayState,
    drawTool: DrawTool,
    inkColorHex: String,
    inkStrokeWidth: Float
) {
    Canvas(modifier = modifier) {
        val pts = liveState.activePoints
        if (pts.isEmpty()) return@Canvas
        val w = size.width.coerceAtLeast(1f)
        val baseH = (w / NOTEBOOK_PAGE_ASPECT).coerceAtLeast(1f)
        drawLiveStroke(
            st = CanvasStroke(
                tool = drawTool,
                colorHex = inkColorHex,
                strokeWidth = when (drawTool) {
                    DrawTool.HIGHLIGHTER -> inkStrokeWidth * 2.5f
                    DrawTool.BRUSH -> inkStrokeWidth * 1.5f
                    DrawTool.PENCIL -> inkStrokeWidth * 0.8f
                    else -> inkStrokeWidth
                },
                alpha = when (drawTool) {
                    DrawTool.HIGHLIGHTER -> 0.35f
                    DrawTool.PENCIL -> 0.78f
                    else -> 1f
                },
                points = pts
            ),
            originX = 0f,
            pageWidthPx = w,
            basePageHeightPx = baseH
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.getDefault(), "%.1f KB", kb)
    return String.format(Locale.getDefault(), "%.1f MB", kb / 1024.0)
}
