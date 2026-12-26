package com.example.ui.drawing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.prefs.PaperStyle
import com.example.data.ai.AiAssistantRepository
import com.example.data.local.DrawingStrokeEntity
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.domain.ocr.OcrAndScannerManager
import com.example.domain.pdf.PdfToolkitManager
import com.example.ui.components.ImageCropDialog
import com.example.ui.components.decodeSampledUri
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val INK_PALETTE = listOf(
    "#161C24", "#1B3B5A", "#D94E34", "#2A9D8F",
    "#5E5CE6", "#D97706", "#B91C1C", "#15803D", "#FFFFFF"
)

private data class CanvasUndoSnapshot(
    val strokes: List<CanvasStroke>,
    val overlays: CanvasPageOverlays
)

private enum class ImgCornerHandle {
    NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
}

private data class CanvasTextBoxDraft(
    val existingId: String? = null,
    val xNorm: Float,
    val yNorm: Float,
    val widthNorm: Float = 0.44f,
    val text: String = "",
    val colorHex: String = "#161C24",
    val fontSizeSp: Float = 18f,
    val isBold: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DrawingCanvasScreen(
    noteId: String,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    aiRepository: AiAssistantRepository? = null,
    aiEnabled: Boolean = false,
    defaultPaperStyle: PaperStyle,
    initialPalmRejection: Boolean,
    onOpenNoteEditor: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val isSystemDark = isSystemInDarkTheme()

    val note by notesRepository.observeNoteById(noteId).collectAsStateWithLifecycle(initialValue = null)
    var currentPage by remember(noteId) { mutableIntStateOf(0) }
    var totalPages by remember(noteId) { mutableIntStateOf(1) }

    val overlayStore = remember(context) { CanvasOverlayStore(context) }
    var allOverlays by remember(noteId) { mutableStateOf(overlayStore.loadAllOverlays(noteId)) }
    var paperTheme by remember(noteId) { mutableStateOf(overlayStore.loadPaperTheme(noteId, isSystemDark)) }

    val pageExtentPrefs = remember(context) {
        context.getSharedPreferences("aline_drawing_extents", Context.MODE_PRIVATE)
    }
    fun loadSavedPageExtent(pageIdx: Int): Float =
        pageExtentPrefs.getFloat("${noteId}_p$pageIdx", 1f).coerceIn(1f, 8f)
    fun savePageExtent(pageIdx: Int, scale: Float) {
        pageExtentPrefs.edit().putFloat("${noteId}_p$pageIdx", scale.coerceIn(1f, 8f)).apply()
    }

    var pageHeightScale by remember(noteId, currentPage) {
        mutableFloatStateOf(loadSavedPageExtent(currentPage))
    }

    // Observe ALL pages in one flow and filter by currentPage in memory so switching pages never leaks stale Flow data!
    val allDbStrokes by remember(noteId) {
        mediaRepository.observeAllStrokesForNote(noteId)
    }.collectAsStateWithLifecycle(initialValue = null)

    var strokes by remember { mutableStateOf<List<CanvasStroke>>(emptyList()) }
    var loadedPageKey by remember { mutableStateOf<Pair<String, Int>?>(null) }

    val undoStack = remember { mutableStateListOf<CanvasUndoSnapshot>() }
    val redoStack = remember { mutableStateListOf<CanvasUndoSnapshot>() }

    LaunchedEffect(allDbStrokes, currentPage, noteId, allOverlays) {
        val allEntities = allDbStrokes ?: return@LaunchedEffect
        val maxExistingPage = maxOf(
            allEntities.maxOfOrNull { it.pageIndex } ?: 0,
            allOverlays.keys.maxOrNull() ?: 0
        )
        totalPages = maxOf(totalPages, maxExistingPage + 1, 1)

        val mapped = allEntities.filter { it.pageIndex == currentPage }.mapNotNull { entity ->
            val pts = decodePoints(entity.pointsJson)
            if (pts.isEmpty()) null else CanvasStroke(
                id = entity.id,
                tool = DrawTool.entries.firstOrNull { it.name == entity.toolType } ?: DrawTool.PEN,
                colorHex = entity.colorHex,
                strokeWidth = entity.strokeWidth,
                alpha = entity.alpha,
                points = pts
            )
        }
        val overlayMaxY = (allOverlays[currentPage]?.images?.maxOfOrNull { it.yNorm + it.heightNorm } ?: 0f)
            .coerceAtLeast(allOverlays[currentPage]?.textBoxes?.maxOfOrNull { it.yNorm + 0.08f } ?: 0f)
        val maxStrokeY = maxOf(mapped.flatMap { it.points }.maxOfOrNull { it.y } ?: 0f, overlayMaxY)
        if (maxStrokeY > 1f) {
            val neededScale = (ceil(maxStrokeY * 2f) / 2f).coerceIn(1f, 8f)
            if (neededScale > pageHeightScale) {
                pageHeightScale = neededScale
                savePageExtent(currentPage, neededScale)
            }
        }
        val key = noteId to currentPage
        if (loadedPageKey != key) {
            strokes = mapped
            undoStack.clear()
            redoStack.clear()
            loadedPageKey = key
        } else if (strokes.isEmpty() && mapped.isNotEmpty() && undoStack.isEmpty()) {
            strokes = mapped
        }
    }

    var toolbarConfig by remember { mutableStateOf(overlayStore.loadToolbarConfig()) }
    var activeTool by remember { mutableStateOf(toolbarConfig.lastPenTool) }
    var smartMode by remember { mutableStateOf(CanvasSmartMode.FREEHAND) }
    var preferredEraserTool by remember { mutableStateOf(DrawTool.ERASER_PARTIAL) }
    var selectedColorHex by remember(noteId) {
        mutableStateOf(if (paperTheme.isDark) "#F8FAFC" else "#161C24")
    }
    var strokeWidth by remember { mutableFloatStateOf(7f) }
    var eraserSize by remember { mutableFloatStateOf(14f) }
    var eraseHighlighterOnly by remember { mutableStateOf(false) }
    var eraseObjects by remember { mutableStateOf(false) }
    var paperStyle by remember(note?.paperStyle) {
        mutableStateOf(PaperStyle.fromKey(note?.paperStyle ?: defaultPaperStyle.key))
    }
    var palmRejection by remember { mutableStateOf(initialPalmRejection) }
    var holdToSnapShape by remember { mutableStateOf(false) }
    var showRuler by remember { mutableStateOf(false) }
    var rulerYNorm by remember { mutableFloatStateOf(0.5f) }
    var rulerAngleDeg by remember { mutableFloatStateOf(0f) }
    var isFocusMode by remember { mutableStateOf(false) }
    var isFocusTopBarCollapsed by remember { mutableStateOf(false) }
    var isFloatingToolsOpen by remember { mutableStateOf(true) }
    var floatingHubOffset by remember { mutableStateOf(Offset.Zero) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize(1080, 1440)) }

    val liveInkState = remember { LiveInkOverlayState() }
    var isDrawingUiHidden by remember { mutableStateOf(false) }
    var activeStylusSeen by remember { mutableStateOf(false) }
    var selectedStrokeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedImageIds by remember(currentPage, noteId) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedTextBoxIds by remember(currentPage, noteId) { mutableStateOf<Set<String>>(emptySet()) }
    var copiedStrokes by remember { mutableStateOf<List<CanvasStroke>>(emptyList()) }

    LaunchedEffect(liveInkState.isPointerDown, toolbarConfig.autoHideWhileDrawing) {
        if (!toolbarConfig.autoHideWhileDrawing) {
            isDrawingUiHidden = false
        } else if (liveInkState.isPointerDown) {
            isDrawingUiHidden = true
        } else {
            delay(480L)
            isDrawingUiHidden = false
        }
    }

    // Canvas Text Boxes & Imported Images state
    var selectedTextBoxId by remember(currentPage, noteId) { mutableStateOf<String?>(null) }
    var selectedImageId by remember(currentPage, noteId) { mutableStateOf<String?>(null) }
    var pendingTextDraft by remember { mutableStateOf<CanvasTextBoxDraft?>(null) }
    var showImportChooserDialog by remember { mutableStateOf(false) }
    var pendingCropBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingRecropImage by remember { mutableStateOf<CanvasImageItem?>(null) }
    var pendingPdfImportFile by remember { mutableStateOf<Pair<File, Int>?>(null) }

    val currentPageOverlays = allOverlays[currentPage] ?: CanvasPageOverlays()
    val currentTextBoxes = currentPageOverlays.textBoxes
    val currentImages = currentPageOverlays.images

    fun updatePageOverlays(pageIdx: Int = currentPage, transform: (CanvasPageOverlays) -> CanvasPageOverlays) {
        val current = allOverlays[pageIdx] ?: CanvasPageOverlays()
        val nextMap = allOverlays.toMutableMap().apply {
            put(pageIdx, transform(current))
        }
        allOverlays = nextMap
        overlayStore.saveAllOverlays(noteId, nextMap)
    }

    fun applyPaperTheme(nextTheme: CanvasPaperTheme) {
        paperTheme = nextTheme
        overlayStore.savePaperTheme(noteId, nextTheme)
        if (nextTheme.isDark && (selectedColorHex == "#161C24" || selectedColorHex == "#1B3B5A")) {
            selectedColorHex = "#F8FAFC"
        } else if (!nextTheme.isDark && (selectedColorHex == "#F8FAFC" || selectedColorHex == "#FFFFFF")) {
            selectedColorHex = "#161C24"
        }
    }

    fun selectDrawingTool(tool: DrawTool) {
        activeTool = tool
        if (tool in listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER)) {
            toolbarConfig = toolbarConfig.copy(lastPenToolName = tool.name)
            overlayStore.saveToolbarConfig(toolbarConfig)
        }
    }

    // Dock popovers & dialogs
    var showEraserMenu by remember { mutableStateOf(false) }
    var showColorPopover by remember { mutableStateOf(false) }
    var showMoreToolsSheet by remember { mutableStateOf(false) }
    var showColorPickerDialog by remember { mutableStateOf(false) }
    var showNoteTextSheet by remember { mutableStateOf(false) }
    var noteTextDraft by remember { mutableStateOf("") }

    // Handwriting recognition state
    var recognizedTextPreview by remember { mutableStateOf<String?>(null) }
    var recognizedTargetStrokeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isProcessingHtr by remember { mutableStateOf(false) }
    var autoConvertedIds by remember(currentPage, noteId) { mutableStateOf<Set<String>>(emptySet()) }
    var liveAutoRecognized by remember { mutableStateOf<Pair<String, Set<String>>?>(null) }
    var htrFailedHint by remember { mutableStateOf(false) }
    var htrRetryCounter by remember { mutableIntStateOf(0) }

    fun pushUndoSnapshot(
        snapshotStrokes: List<CanvasStroke> = strokes,
        snapshotOverlays: CanvasPageOverlays = currentPageOverlays
    ) {
        undoStack.add(CanvasUndoSnapshot(snapshotStrokes, snapshotOverlays))
        if (undoStack.size > 30) undoStack.removeAt(0)
        redoStack.clear()
    }

    val canvasPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { decodeSampledUri(context, uri, 1600) }.getOrNull()
                }
                if (bmp != null) {
                    pushUndoSnapshot()
                    val savedFile = overlayStore.saveCanvasBitmap(noteId, bmp)
                    val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                    val m = computePageViewportMetrics(canvasSize, pageHeightScale, isFocusMode)
                    val visibleTopNorm = ((-panOffset.y) / zoomScale / m.basePageHeightPx).coerceIn(0f, (pageHeightScale - 0.35f).coerceAtLeast(0f))
                    val wNorm = 0.48f
                    val hNorm = (wNorm * NOTEBOOK_PAGE_ASPECT / aspect).coerceIn(0.08f, 0.85f)
                    val yNorm = (visibleTopNorm + 0.08f).coerceIn(0.02f, max(0.02f, pageHeightScale - hNorm - 0.02f))
                    val item = CanvasImageItem(
                        pageIndex = currentPage,
                        localPath = savedFile.absolutePath,
                        xNorm = (1f - wNorm) / 2f,
                        yNorm = yNorm,
                        widthNorm = wNorm,
                        heightNorm = hNorm
                    )
                    updatePageOverlays(currentPage) { ov -> ov.copy(images = ov.images + item) }
                    selectedImageId = item.id
                    selectedTextBoxId = null
                    selectedStrokeIds = emptySet()
                    selectedImageIds = emptySet()
                    selectedTextBoxIds = emptySet()
                    snackbarHostState.showSnackbar("Photo added — drag corners to resize, or tap anytime to crop/delete")
                } else {
                    snackbarHostState.showSnackbar("Could not load selected photo.")
                }
            }
        }
    }

    val canvasPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val cachedPdf = withContext(Dispatchers.IO) {
                    runCatching {
                        val outFile = File(context.cacheDir, "canvas_pdf_${System.currentTimeMillis()}.pdf")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                        }
                        outFile
                    }.getOrNull()
                }
                if (cachedPdf == null || !cachedPdf.exists()) {
                    snackbarHostState.showSnackbar("Could not read selected PDF.")
                    return@launch
                }
                val pageCount = PdfToolkitManager.getPageCount(cachedPdf)
                when {
                    pageCount <= 0 -> {
                        cachedPdf.delete()
                        snackbarHostState.showSnackbar("Selected file is not a readable PDF.")
                    }
                    pageCount == 1 -> {
                        val bmp = PdfToolkitManager.renderPageBitmap(cachedPdf, 0, 1400)
                        cachedPdf.delete()
                        if (bmp != null) {
                            pendingCropBitmap = bmp
                        } else {
                            snackbarHostState.showSnackbar("Failed to render PDF page.")
                        }
                    }
                    else -> {
                        pendingPdfImportFile = cachedPdf to pageCount
                    }
                }
            }
        }
    }

    fun insertBitmapOntoCanvas(bmp: Bitmap, replaceImage: CanvasImageItem? = null) {
        pushUndoSnapshot()
        val savedFile = overlayStore.saveCanvasBitmap(noteId, bmp)
        val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
        if (replaceImage != null) {
            val newH = (replaceImage.widthNorm * NOTEBOOK_PAGE_ASPECT / aspect).coerceIn(0.04f, 1.8f)
            val updated = replaceImage.copy(
                localPath = savedFile.absolutePath,
                heightNorm = newH
            )
            updatePageOverlays(currentPage) { ov ->
                ov.copy(images = ov.images.map { if (it.id == replaceImage.id) updated else it })
            }
            selectedImageId = updated.id
            selectedTextBoxId = null
            selectedStrokeIds = emptySet()
            selectedImageIds = emptySet()
            selectedTextBoxIds = emptySet()
            return
        }
        val m = computePageViewportMetrics(canvasSize, pageHeightScale, isFocusMode)
        val visibleTopNorm = ((-panOffset.y) / zoomScale / m.basePageHeightPx).coerceIn(0f, (pageHeightScale - 0.35f).coerceAtLeast(0f))
        val wNorm = 0.48f
        val hNorm = (wNorm * NOTEBOOK_PAGE_ASPECT / aspect).coerceIn(0.08f, 0.85f)
        val yNorm = (visibleTopNorm + 0.08f).coerceIn(0.02f, max(0.02f, pageHeightScale - hNorm - 0.02f))
        val item = CanvasImageItem(
            pageIndex = currentPage,
            localPath = savedFile.absolutePath,
            xNorm = (1f - wNorm) / 2f,
            yNorm = yNorm,
            widthNorm = wNorm,
            heightNorm = hNorm
        )
        updatePageOverlays(currentPage) { ov -> ov.copy(images = ov.images + item) }
        selectedImageId = item.id
        selectedTextBoxId = null
        selectedStrokeIds = emptySet()
        selectedImageIds = emptySet()
        selectedTextBoxIds = emptySet()
        scope.launch {
            snackbarHostState.showSnackbar("Image inserted! Drag corners to resize or tap anytime to crop/delete.")
        }
    }

    fun clampPanOffset(rawPan: Offset, zoom: Float = zoomScale, extent: Float = pageHeightScale): Offset {
        val m = computePageViewportMetrics(canvasSize, extent, isFocusMode)
        val cw = canvasSize.width.coerceAtLeast(100).toFloat()
        val ch = canvasSize.height.coerceAtLeast(100).toFloat()
        val scaledTotalW = (m.originX * 2f + m.pageWidthPx) * zoom
        val scaledTotalH = m.totalPageHeightPx * zoom
        val minX = if (scaledTotalW > cw) cw - scaledTotalW else 0f
        val maxX = 0f
        val minY = if (scaledTotalH > ch) ch - scaledTotalH - 48f else 0f
        val maxY = 0f
        return Offset(
            rawPan.x.coerceIn(minOf(minX, maxX), maxOf(minX, maxX)),
            rawPan.y.coerceIn(minOf(minY, maxY), maxOf(minY, maxY))
        )
    }

    fun resetPageViewportState() {
        liveInkState.activePoints = emptyList()
        liveInkState.lassoPolygon = emptyList()
        liveInkState.eraserCursorNorm = null
        liveInkState.isPointerDown = false
        selectedStrokeIds = emptySet()
        selectedImageIds = emptySet()
        selectedTextBoxIds = emptySet()
        selectedTextBoxId = null
        selectedImageId = null
        liveAutoRecognized = null
        htrFailedHint = false
        strokes = emptyList()
        loadedPageKey = null
        zoomScale = 1f
        panOffset = Offset.Zero
        undoStack.clear()
        redoStack.clear()
    }

    fun switchToPage(targetPage: Int) {
        val clamped = targetPage.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (clamped == currentPage) return
        resetPageViewportState()
        currentPage = clamped
    }

    fun addNewPage() {
        resetPageViewportState()
        totalPages += 1
        currentPage = totalPages - 1
        scope.launch {
            snackbarHostState.showSnackbar("Page $totalPages added")
        }
    }

    fun extendCurrentPage() {
        val nextScale = (pageHeightScale + 0.5f).coerceAtMost(8.0f)
        if (nextScale == pageHeightScale) {
            scope.launch { snackbarHostState.showSnackbar("Maximum page length (800%) reached; add a new page (+).") }
            return
        }
        pageHeightScale = nextScale
        savePageExtent(currentPage, nextScale)
        val m = computePageViewportMetrics(canvasSize, nextScale, isFocusMode)
        val targetBottomPanY = canvasSize.height.toFloat() - m.totalPageHeightPx * zoomScale - 40f
        panOffset = clampPanOffset(
            Offset(panOffset.x, minOf(panOffset.y, targetBottomPanY)),
            zoomScale,
            nextScale
        )
        scope.launch {
            snackbarHostState.showSnackbar("Page extended downward (${(nextScale * 100).toInt()}%)")
        }
    }

    fun deleteCurrentPage() {
        if (totalPages <= 1) return
        val deletedIdx = currentPage
        resetPageViewportState()
        val newTotal = (totalPages - 1).coerceAtLeast(1)
        val nextPage = deletedIdx.coerceAtMost(newTotal - 1)
        totalPages = newTotal
        currentPage = nextPage
        overlayStore.deletePageAndShift(noteId, deletedIdx)
        allOverlays = overlayStore.loadAllOverlays(noteId)
        scope.launch {
            mediaRepository.deleteDrawingPageAndShift(noteId, deletedIdx)
            snackbarHostState.showSnackbar("Page ${deletedIdx + 1} deleted")
        }
    }

    fun persistStrokesToRoom(newList: List<CanvasStroke>, pageIdx: Int = currentPage) {
        if (pageIdx == currentPage) {
            strokes = newList
        }
        val entities = newList.map { st ->
            DrawingStrokeEntity(
                id = st.id,
                noteId = noteId,
                pageIndex = pageIdx,
                toolType = st.tool.name,
                colorHex = st.colorHex,
                strokeWidth = st.strokeWidth,
                alpha = st.alpha,
                pointsJson = encodePoints(st.points)
            )
        }
        scope.launch {
            mediaRepository.replaceDrawingPage(noteId, pageIdx, entities)
        }
    }

    fun undo() {
        if (undoStack.isNotEmpty()) {
            redoStack.add(CanvasUndoSnapshot(strokes, currentPageOverlays))
            val prev = undoStack.removeAt(undoStack.lastIndex)
            selectedStrokeIds = selectedStrokeIds.intersect(prev.strokes.map { it.id }.toSet())
            selectedImageId = selectedImageId?.takeIf { id -> prev.overlays.images.any { it.id == id } }
            selectedTextBoxId = selectedTextBoxId?.takeIf { id -> prev.overlays.textBoxes.any { it.id == id } }
            updatePageOverlays(currentPage) { prev.overlays }
            persistStrokesToRoom(prev.strokes)
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) {
            undoStack.add(CanvasUndoSnapshot(strokes, currentPageOverlays))
            val next = redoStack.removeAt(redoStack.lastIndex)
            selectedStrokeIds = selectedStrokeIds.intersect(next.strokes.map { it.id }.toSet())
            selectedImageId = selectedImageId?.takeIf { id -> next.overlays.images.any { it.id == id } }
            selectedTextBoxId = selectedTextBoxId?.takeIf { id -> next.overlays.textBoxes.any { it.id == id } }
            updatePageOverlays(currentPage) { next.overlays }
            persistStrokesToRoom(next.strokes)
        }
    }

    fun renderFullPageToBitmap(
        pageStrokes: List<CanvasStroke>,
        pageExtent: Float = pageHeightScale,
        pageOverlays: CanvasPageOverlays = currentPageOverlays
    ): Bitmap {
        val ovMaxY = maxOf(
            pageOverlays.images.maxOfOrNull { it.yNorm + it.heightNorm } ?: 1f,
            pageOverlays.textBoxes.maxOfOrNull { it.yNorm + 0.1f } ?: 1f
        )
        val maxStrokeY = maxOf(pageStrokes.flatMap { it.points }.maxOfOrNull { it.y } ?: 1f, ovMaxY)
        val effectiveExtent = maxOf(1f, pageExtent, ceil(maxStrokeY * 2f) / 2f)
        val w = 1080
        val unitH = (w / NOTEBOOK_PAGE_ASPECT).toInt()
        val h = (unitH * effectiveExtent).toInt().coerceIn(unitH, 11520)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(paperTheme.androidColor)

        // 1. Render imported images behind strokes
        pageOverlays.images.forEach { img ->
            runCatching {
                val imgBmp = BitmapFactory.decodeFile(img.localPath) ?: return@forEach
                val left = img.xNorm * w
                val top = img.yNorm * unitH
                val right = left + img.widthNorm * w
                val bottom = top + img.heightNorm * unitH
                c.drawBitmap(imgBmp, null, android.graphics.RectF(left, top, right, bottom), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                imgBmp.recycle()
            }
        }

        // 2. Render ink strokes
        pageStrokes.forEach { st ->
            if (st.points.isEmpty()) return@forEach
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = runCatching { android.graphics.Color.parseColor(st.colorHex) }.getOrDefault(android.graphics.Color.BLACK)
                alpha = (st.alpha * 255).toInt().coerceIn(20, 255)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = st.strokeWidth * 1.4f
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }
            if (st.points.size == 1) {
                p.style = android.graphics.Paint.Style.FILL
                c.drawCircle(st.points[0].x * w, st.points[0].y * unitH, st.strokeWidth * 0.7f, p)
            } else {
                val sharp = isSharpGeometricStroke(st)
                val closedPoly = sharp && st.tool !in listOf(
                    DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
                    DrawTool.ZIGZAG, DrawTool.CHECKMARK, DrawTool.CROSS
                ) && isClosedPolygonPoints(st.points)
                if (sharp) {
                    p.strokeJoin = android.graphics.Paint.Join.MITER
                    p.strokeMiter = 4f
                }
                val path = android.graphics.Path()
                path.moveTo(st.points[0].x * w, st.points[0].y * unitH)
                val endIdx = if (closedPoly) st.points.size - 1 else st.points.size
                for (i in 1 until endIdx) {
                    path.lineTo(st.points[i].x * w, st.points[i].y * unitH)
                }
                if (closedPoly) path.close()
                c.drawPath(path, p)
            }
        }

        // 3. Render Canvas Text Boxes on top
        pageOverlays.textBoxes.forEach { tb ->
            val tp = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = runCatching { android.graphics.Color.parseColor(tb.colorHex) }.getOrDefault(android.graphics.Color.BLACK)
                textSize = tb.fontSizeSp * 2.2f
                typeface = if (tb.isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val boxW = (tb.widthNorm * w).toInt().coerceAtLeast(120)
            val layout = StaticLayout.Builder.obtain(tb.text, 0, tb.text.length, tp, boxW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .build()
            c.save()
            c.translate(tb.xNorm * w, tb.yNorm * unitH)
            layout.draw(c)
            c.restore()
        }

        return bmp
    }

    suspend fun recognizeHandwriting(targetStrokes: List<CanvasStroke>): String {
        if (targetStrokes.isEmpty()) return ""
        val bmp = renderStrokesForOcr(targetStrokes, canvasSize)
        val offline = OcrAndScannerManager.recognizeHandwriting(bmp).text.trim()
        if (offline.isNotBlank() || !aiEnabled || aiRepository == null) {
            if (!bmp.isRecycled) bmp.recycle()
            return offline
        }
        return if (!bmp.isRecycled) {
            val aiRes = aiRepository.transcribeHandwritingBitmap(bmp).getOrDefault("").trim()
            if (!bmp.isRecycled) bmp.recycle()
            aiRes
        } else {
            ""
        }
    }

    suspend fun appendConvertedTextToNote(newText: String, removeIds: Set<String> = emptySet()) {
        val clean = newText.trim()
        if (clean.isBlank()) return
        val existing = notesRepository.getNoteById(noteId)
        if (existing != null) {
            val currentBody = notesRepository.getDecryptedContent(existing)
            val updated = if (currentBody.isBlank()) clean else "$currentBody\n$clean"
            notesRepository.saveNoteEdits(
                existing.id,
                existing.title,
                updated,
                createVersionSnapshot = true,
                changeSummary = "Converted handwriting"
            )
            noteTextDraft = updated
        }
        if (removeIds.isNotEmpty()) {
            pushUndoSnapshot()
            val remaining = strokes.filterNot { it.id in removeIds }
            autoConvertedIds = autoConvertedIds + removeIds
            selectedStrokeIds = selectedStrokeIds - removeIds
            persistStrokesToRoom(remaining)
        }
    }

    // Write-to-Text mode: automatically recognizes newly drawn writing after a short pause
    LaunchedEffect(smartMode, strokes, liveInkState.isPointerDown, currentPage, htrRetryCounter) {
        if (smartMode != CanvasSmartMode.WRITE_TO_TEXT) {
            liveAutoRecognized = null
            htrFailedHint = false
            return@LaunchedEffect
        }
        if (liveInkState.isPointerDown) return@LaunchedEffect
        val pendingStrokes = strokes.filter {
            it.id !in autoConvertedIds &&
                it.tool in listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH)
        }
        if (pendingStrokes.isEmpty()) {
            liveAutoRecognized = null
            htrFailedHint = false
            return@LaunchedEffect
        }
        htrFailedHint = false
        delay(800L)
        if (liveInkState.isPointerDown) return@LaunchedEffect
        isProcessingHtr = true
        val recognized = try {
            recognizeHandwriting(pendingStrokes)
        } finally {
            isProcessingHtr = false
        }
        if (recognized.isNotBlank()) {
            liveAutoRecognized = recognized to pendingStrokes.map { it.id }.toSet()
            htrFailedHint = false
        } else {
            liveAutoRecognized = null
            htrFailedHint = true
        }
    }

    val isEraserActive = activeTool == DrawTool.ERASER_PARTIAL || activeTool == DrawTool.ERASER_STROKE
    val selectionBounds = remember(strokes, selectedStrokeIds) {
        computeSelectionBounds(strokes.filter { it.id in selectedStrokeIds })
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val isTabletOrWide = maxWidth >= 600.dp
        val showInlineModeChips = maxWidth >= 820.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isFocusMode || isTabletOrWide) paperTheme.bgColor else MaterialTheme.colorScheme.surfaceVariant)
        ) {
            // Portrait Phone Top Bar only (Tablets & Fullscreen open straight into clean borderless paper!)
            AnimatedVisibility(visible = !isFocusMode && !isTabletOrWide) {
                Surface(
                    tonalElevation = 1.dp,
                    shadowElevation = 0.dp,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val pageStripContent: @Composable RowScope.() -> Unit = {
                        IconButton(
                            onClick = { switchToPage(currentPage - 1) },
                            enabled = currentPage > 0,
                            modifier = Modifier.testTag("drawing_prev_page")
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous Page", modifier = Modifier.size(20.dp))
                        }

                        (0 until totalPages).forEach { pIdx ->
                            val isCur = pIdx == currentPage
                            var showPageMenu by remember(pIdx) { mutableStateOf(false) }
                            Box {
                                Surface(
                                    onClick = {
                                        if (isCur) showPageMenu = true else switchToPage(pIdx)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCur) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = if (isCur) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .heightIn(min = 34.dp)
                                        .testTag("drawing_page_tab_${pIdx + 1}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "P${pIdx + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isCur) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (isCur) {
                                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Page options", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                DropdownMenu(expanded = showPageMenu, onDismissRequest = { showPageMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Add New Page (+)") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) },
                                        onClick = { showPageMenu = false; addNewPage() }
                                    )
                                    if (strokes.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Clear Page ${pIdx + 1}") },
                                            leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) },
                                            onClick = {
                                                showPageMenu = false
                                                pushUndoSnapshot()
                                                persistStrokesToRoom(emptyList())
                                            }
                                        )
                                    }
                                    if (totalPages > 1) {
                                        DropdownMenuItem(
                                            text = { Text("Delete Page ${pIdx + 1}", color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = { showPageMenu = false; deleteCurrentPage() }
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = { switchToPage(currentPage + 1) },
                            enabled = currentPage < totalPages - 1,
                            modifier = Modifier.testTag("drawing_next_page")
                        ) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next Page", modifier = Modifier.size(20.dp))
                        }

                        FilledTonalIconButton(
                            onClick = { addNewPage() },
                            modifier = Modifier.testTag("drawing_add_page")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add Page", modifier = Modifier.size(18.dp))
                        }

                        FilledTonalIconButton(
                            onClick = { extendCurrentPage() },
                            modifier = Modifier.testTag("drawing_extend_page_top")
                        ) {
                            Icon(Icons.Rounded.ExpandMore, contentDescription = "Extend Page Height", modifier = Modifier.size(18.dp))
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("drawing_back")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }

                        if (isTabletOrWide) {
                            Text(
                                text = note?.title?.ifBlank { "Notebook" } ?: "Notebook",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 140.dp).padding(end = 6.dp)
                            )

                            // Inline Copy/Notebook Page Strip on Tablets
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .widthIn(min = 160.dp)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                content = pageStripContent
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }

                        // Compact Smart Mode Switcher right inside top bar
                        if (showInlineModeChips) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CanvasSmartMode.entries.forEach { mode ->
                                        val active = smartMode == mode
                                        Surface(
                                            onClick = {
                                                smartMode = mode
                                                if (mode != CanvasSmartMode.WRITE_TO_TEXT) {
                                                    liveAutoRecognized = null
                                                    htrFailedHint = false
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("draw_mode_${mode.name.lowercase()}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = when (mode) {
                                                        CanvasSmartMode.FREEHAND -> Icons.Rounded.Draw
                                                        CanvasSmartMode.AUTO_SHAPE -> Icons.Rounded.Category
                                                        CanvasSmartMode.WRITE_TO_TEXT -> Icons.Rounded.TextFields
                                                    },
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp),
                                                    tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    mode.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            var modeDropdown by remember { mutableStateOf(false) }
                            Box {
                                Surface(
                                    onClick = { modeDropdown = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("draw_mode_compact")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            when (smartMode) {
                                                CanvasSmartMode.FREEHAND -> Icons.Rounded.Draw
                                                CanvasSmartMode.AUTO_SHAPE -> Icons.Rounded.Category
                                                CanvasSmartMode.WRITE_TO_TEXT -> Icons.Rounded.TextFields
                                            },
                                            contentDescription = smartMode.label,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            when (smartMode) {
                                                CanvasSmartMode.FREEHAND -> "Normal"
                                                CanvasSmartMode.AUTO_SHAPE -> "Shapes"
                                                CanvasSmartMode.WRITE_TO_TEXT -> "Text"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Icon(Icons.Rounded.ArrowDropDown, null, modifier = Modifier.size(14.dp))
                                    }
                                }
                                DropdownMenu(expanded = modeDropdown, onDismissRequest = { modeDropdown = false }) {
                                    CanvasSmartMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(mode.label) },
                                            leadingIcon = {
                                                Icon(
                                                    when (mode) {
                                                        CanvasSmartMode.FREEHAND -> Icons.Rounded.Draw
                                                        CanvasSmartMode.AUTO_SHAPE -> Icons.Rounded.Category
                                                        CanvasSmartMode.WRITE_TO_TEXT -> Icons.Rounded.TextFields
                                                    },
                                                    null
                                                )
                                            },
                                            trailingIcon = { if (smartMode == mode) Icon(Icons.Rounded.Check, null) },
                                            onClick = {
                                                smartMode = mode
                                                modeDropdown = false
                                                if (mode != CanvasSmartMode.WRITE_TO_TEXT) {
                                                    liveAutoRecognized = null
                                                    htrFailedHint = false
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(onClick = { undo() }, enabled = undoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { isFocusMode = true; isFloatingToolsOpen = true },
                            modifier = Modifier.testTag("drawing_focus_mode")
                        ) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Reading & Fullscreen Mode", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { onOpenNoteEditor(noteId) },
                            modifier = Modifier.testTag("drawing_open_editor")
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = "Open Full Text Editor", modifier = Modifier.size(20.dp))
                        }

                        var exportMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { exportMenu = true }, modifier = Modifier.testTag("drawing_export_menu")) {
                                Icon(Icons.Rounded.MoreHoriz, contentDescription = "More drawing options", modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Photo") },
                                    leadingIcon = { Icon(Icons.Rounded.AddPhotoAlternate, null) },
                                    onClick = {
                                        exportMenu = false
                                        scope.launch {
                                            delay(80)
                                            canvasPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("PDF") },
                                    leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                                    onClick = {
                                        exportMenu = false
                                        scope.launch {
                                            delay(80)
                                            canvasPdfPicker.launch(arrayOf("application/pdf"))
                                        }
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Convert Handwriting to Text") },
                                    leadingIcon = { Icon(Icons.Rounded.TextFields, null) },
                                    onClick = {
                                        exportMenu = false
                                        if (strokes.isEmpty()) {
                                            scope.launch { snackbarHostState.showSnackbar("Write something on canvas first.") }
                                        } else {
                                            isProcessingHtr = true
                                            scope.launch {
                                                val text = recognizeHandwriting(strokes)
                                                isProcessingHtr = false
                                                recognizedTargetStrokeIds = strokes.map { it.id }.toSet()
                                                recognizedTextPreview = text.ifBlank {
                                                    "No recognizable handwriting detected. Try writing larger or clearer."
                                                }
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("View / Edit Converted Text") },
                                    leadingIcon = { Icon(Icons.Rounded.EditNote, null) },
                                    onClick = {
                                        exportMenu = false
                                        scope.launch {
                                            val existing = notesRepository.getNoteById(noteId)
                                            noteTextDraft = existing?.let { notesRepository.getDecryptedContent(it) }.orEmpty()
                                            showNoteTextSheet = true
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Page as PNG") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                    onClick = {
                                        exportMenu = false
                                        scope.launch {
                                            val bmp = renderFullPageToBitmap(strokes)
                                            val file = File(context.cacheDir, "drawing_${noteId.take(6)}_p${currentPage + 1}.png")
                                            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                                            bmp.recycle()
                                            DocumentExportImportManager.shareFile(context, file, "image/png")
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Notebook as PDF") },
                                    leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                                    onClick = {
                                        exportMenu = false
                                        scope.launch {
                                            val all = mediaRepository.getAllStrokesForNote(noteId)
                                            val byPage = all.groupBy { it.pageIndex }
                                            val bitmaps = (0 until totalPages).map { pIdx ->
                                                val pageCanvasStrokes = (byPage[pIdx] ?: emptyList()).mapNotNull { ent ->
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
                                                renderFullPageToBitmap(
                                                    pageStrokes = pageCanvasStrokes,
                                                    pageExtent = loadSavedPageExtent(pIdx),
                                                    pageOverlays = allOverlays[pIdx] ?: CanvasPageOverlays()
                                                )
                                            }
                                            val outPdf = File(context.cacheDir, "ALINE_Notebook_${noteId.take(6)}.pdf")
                                            PdfToolkitManager.createPdfFromImages(bitmaps, outPdf)
                                            bitmaps.forEach { it.recycle() }
                                            DocumentExportImportManager.shareFile(context, outPdf, "application/pdf")
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (palmRejection) "Palm Rejection: ON" else "Palm Rejection: OFF") },
                                    leadingIcon = { Icon(Icons.Rounded.PanTool, null) },
                                    onClick = {
                                        palmRejection = !palmRejection
                                        exportMenu = false
                                    }
                                )
                            }
                        }
                    }

                    // Dedicated Notebook Page Strip on Portrait Phones so P1/P2/+ /Extend are NEVER squashed!
                    if (!isTabletOrWide) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            pageStripContent()
                            Spacer(Modifier.weight(1f, fill = false))
                            if (zoomScale != 1f || pageHeightScale > 1f) {
                                Surface(
                                    onClick = { zoomScale = 1f; panOffset = Offset.Zero },
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text(
                                        text = "${(zoomScale * 100).toInt()}% • ${(pageHeightScale * 100).toInt()}%H",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }

            // Main Workspace: Uncluttered Full-Width Canvas (no fixed left rail on Tablets!)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (false) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 1.dp,
                        shadowElevation = 1.dp,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)),
                        modifier = Modifier
                            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                            .navigationBarsPadding()
                            .align(Alignment.CenterVertically)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 3.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PinnedToolButton(
                                selected = activeTool == DrawTool.PEN,
                                onClick = {
                                    selectDrawingTool(DrawTool.PEN)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_pen"
                            ) { Icon(Icons.Rounded.Edit, contentDescription = "Pen") }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.PENCIL,
                                onClick = {
                                    selectDrawingTool(DrawTool.PENCIL)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_pencil"
                            ) { Icon(Icons.Rounded.Create, contentDescription = "Pencil") }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.HIGHLIGHTER,
                                onClick = {
                                    selectDrawingTool(DrawTool.HIGHLIGHTER)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_highlighter"
                            ) { Icon(Icons.Rounded.Highlight, contentDescription = "Highlighter") }

                            PinnedToolButton(
                                selected = isEraserActive,
                                onClick = {
                                    if (isEraserActive) showEraserMenu = !showEraserMenu
                                    else {
                                        activeTool = preferredEraserTool
                                        showEraserMenu = false
                                    }
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_eraser"
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_eraser),
                                    contentDescription = "Eraser",
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.LASSO,
                                onClick = {
                                    activeTool = DrawTool.LASSO
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_lasso"
                            ) { Icon(Icons.Rounded.Gesture, contentDescription = "Select / Lasso") }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.TEXT_BOX,
                                onClick = {
                                    activeTool = DrawTool.TEXT_BOX
                                    showEraserMenu = false
                                    showColorPopover = false
                                    scope.launch { snackbarHostState.showSnackbar("Tap anywhere on canvas to type a Text Box") }
                                },
                                testTag = "draw_tool_textbox"
                            ) { Icon(Icons.Rounded.Title, contentDescription = "Text Box") }

                            IconButton(
                                onClick = {
                                    showEraserMenu = false
                                    showColorPopover = false
                                    showImportChooserDialog = true
                                },
                                modifier = Modifier.testTag("draw_tool_import")
                            ) { Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Import Photo or PDF") }

                            val activeColor = runCatching { Color(android.graphics.Color.parseColor(selectedColorHex)) }.getOrDefault(Color.Black)
                            IconButton(
                                onClick = {
                                    showColorPopover = !showColorPopover
                                    showEraserMenu = false
                                },
                                modifier = Modifier.testTag("draw_color_size")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(activeColor)
                                        .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            }

                            PinnedToolButton(
                                selected = activeTool !in listOf(
                                    DrawTool.PEN, DrawTool.PENCIL, DrawTool.HIGHLIGHTER,
                                    DrawTool.ERASER_PARTIAL, DrawTool.ERASER_STROKE, DrawTool.LASSO, DrawTool.TEXT_BOX
                                ),
                                onClick = {
                                    showEraserMenu = false
                                    showColorPopover = false
                                    showMoreToolsSheet = true
                                },
                                testTag = "draw_more_tools"
                            ) { Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Shapes & Canvas Tools") }

                            IconButton(
                                onClick = {
                                    if (zoomScale > 1.01f || zoomScale < 0.99f || panOffset != Offset.Zero) {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        zoomScale = 1.4f
                                    }
                                },
                                modifier = Modifier.testTag("draw_rail_zoom")
                            ) {
                                Icon(
                                    imageVector = if (zoomScale > 1.05f) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                                    contentDescription = "Toggle Zoom",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clipToBounds()
                ) {
            val currentActiveTool by rememberUpdatedState(activeTool)
            val currentSmartMode by rememberUpdatedState(smartMode)
            val currentColorHex by rememberUpdatedState(selectedColorHex)
            val currentStrokeWidth by rememberUpdatedState(strokeWidth)
            val currentEraserSize by rememberUpdatedState(eraserSize)
            val currentPalmRejection by rememberUpdatedState(palmRejection)
            val currentHoldToSnap by rememberUpdatedState(holdToSnapShape)
            val currentShowRuler by rememberUpdatedState(showRuler)
            val currentRulerY by rememberUpdatedState(rulerYNorm)
            val currentRulerAngle by rememberUpdatedState(rulerAngleDeg)
            val currentZoom by rememberUpdatedState(zoomScale)
            val currentPan by rememberUpdatedState(panOffset)
            val currentCanvasSize by rememberUpdatedState(canvasSize)
            val currentExtent by rememberUpdatedState(pageHeightScale)
            val currentFocusMode by rememberUpdatedState(isFocusMode)
            val currentStrokes by rememberUpdatedState(strokes)
            val currentSelectedIds by rememberUpdatedState(selectedStrokeIds)
            val currentSelectedImgIds by rememberUpdatedState(selectedImageIds)
            val currentSelectedTxtIds by rememberUpdatedState(selectedTextBoxIds)
            val currentPageState by rememberUpdatedState(currentPage)
            val currentOverlaysState by rememberUpdatedState(currentPageOverlays)
            val currentImagesState by rememberUpdatedState(currentImages)
            val currentTextBoxesState by rememberUpdatedState(currentTextBoxes)
            val currentSelectedImgId by rememberUpdatedState(selectedImageId)
            val currentSelectedTxtId by rememberUpdatedState(selectedTextBoxId)
            val currentEraseHighlighterOnly by rememberUpdatedState(eraseHighlighterOnly)
            val currentEraseObjects by rememberUpdatedState(eraseObjects)

            val imageBitmapCache = remember(currentImages) {
                currentImages.associate { img ->
                    val decoded = runCatching { BitmapFactory.decodeFile(img.localPath)?.asImageBitmap() }.getOrNull()
                    img.localPath to decoded
                }
            }

            val canvasPointerModifier = Modifier.pointerInput(noteId, currentPage) {
                awaitPointerEventScope {
                    while (true) {
                        val firstEvent = awaitPointerEvent()
                        val pressedChanges = firstEvent.changes.filter { it.pressed }
                        val down = pressedChanges.firstOrNull() ?: continue

                        if (down.type == PointerType.Stylus || down.type == PointerType.Eraser) {
                            activeStylusSeen = true
                        }
                        if (currentPalmRejection && down.type == PointerType.Touch &&
                            (pressedChanges.size >= 3 || activeStylusSeen)
                        ) {
                            continue
                        }

                        val extentNow = currentExtent
                        val focusNow = currentFocusMode || isTabletOrWide
                        val metricsNow = computePageViewportMetrics(currentCanvasSize, extentNow, focusNow)
                        val paperSizeNow = IntSize(
                            metricsNow.pageWidthPx.toInt().coerceAtLeast(1),
                            metricsNow.basePageHeightPx.toInt().coerceAtLeast(1)
                        )
                        val startNorm = screenToNormalized(
                            down.position, currentCanvasSize, currentZoom, currentPan, extentNow, focusNow
                        )

                        // Always allow 2-finger pinch Zoom In/Out & Up-Down/Side Pan with ANY tool active
                        // Single-finger PAN also allows tapping a photo/text box cleanly to select it!
                        if (pressedChanges.size >= 2 || currentActiveTool == DrawTool.PAN) {
                            liveInkState.isPointerDown = false
                            liveInkState.activePoints = emptyList()
                            var navEv = firstEvent
                            var panDragMax = 0f
                            while (true) {
                                val zoom = navEv.calculateZoom()
                                val pan = navEv.calculatePan()
                                val activePressed = navEv.changes.filter { it.pressed }
                                if (activePressed.size == 1) {
                                    panDragMax = max(panDragMax, hypot(activePressed.first().position.x - down.position.x, activePressed.first().position.y - down.position.y))
                                } else {
                                    panDragMax = 999f
                                }
                                if (zoom != 1f || pan != Offset.Zero) {
                                    val newZoom = (currentZoom * zoom).coerceIn(0.6f, 3.5f)
                                    val nextPan = if (zoom != 1f && activePressed.isNotEmpty()) {
                                        val cx = activePressed.map { it.position.x }.average().toFloat()
                                        val cy = activePressed.map { it.position.y }.average().toFloat()
                                        val centroid = Offset(cx, cy)
                                        centroid - (centroid - currentPan) * (newZoom / currentZoom.coerceAtLeast(0.1f)) + pan
                                    } else {
                                        currentPan + pan
                                    }
                                    zoomScale = newZoom
                                    panOffset = clampPanOffset(nextPan, newZoom, currentExtent)
                                }
                                navEv.changes.forEach { it.consume() }
                                navEv = awaitPointerEvent()
                                if (navEv.changes.none { it.pressed }) break
                            }
                            if (currentActiveTool == DrawTool.PAN && panDragMax < 16f) {
                                val hitImg = currentImagesState.lastOrNull { im ->
                                    startNorm.x in im.xNorm..(im.xNorm + im.widthNorm) &&
                                        startNorm.y in im.yNorm..(im.yNorm + im.heightNorm)
                                }
                                if (hitImg != null) {
                                    selectedImageId = hitImg.id
                                    selectedTextBoxId = null
                                    selectedStrokeIds = emptySet()
                                    selectedImageIds = emptySet()
                                    selectedTextBoxIds = emptySet()
                                } else {
                                    val hitTxt = currentTextBoxesState.lastOrNull { tb ->
                                        val estH = (tb.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                                        startNorm.x in tb.xNorm..(tb.xNorm + tb.widthNorm) &&
                                            startNorm.y in tb.yNorm..(tb.yNorm + estH)
                                    }
                                    if (hitTxt != null) {
                                        selectedTextBoxId = hitTxt.id
                                        selectedImageId = null
                                        selectedStrokeIds = emptySet()
                                        selectedImageIds = emptySet()
                                        selectedTextBoxIds = emptySet()
                                    } else {
                                        selectedImageId = null
                                        selectedTextBoxId = null
                                    }
                                }
                            }
                            continue
                        }

                        liveInkState.isPointerDown = true

                        // A. Selected Image 4-Corner Resize or Drag-Move (down to 5% sticker size!)
                        val selImg = currentSelectedImgId?.let { id -> currentImagesState.firstOrNull { it.id == id } }
                        if (selImg != null && !(isEraserActive && currentEraseObjects)) {
                            val leftX = selImg.xNorm
                            val topY = selImg.yNorm
                            val rightX = selImg.xNorm + selImg.widthNorm
                            val bottomY = selImg.yNorm + selImg.heightNorm
                            val cornerHit = (0.068f / currentZoom.coerceAtLeast(1f)).coerceIn(0.025f, 0.085f)
                            val cornerMode = when {
                                hypot(startNorm.x - leftX, startNorm.y - topY) < cornerHit -> ImgCornerHandle.TOP_LEFT
                                hypot(startNorm.x - rightX, startNorm.y - topY) < cornerHit -> ImgCornerHandle.TOP_RIGHT
                                hypot(startNorm.x - leftX, startNorm.y - bottomY) < cornerHit -> ImgCornerHandle.BOTTOM_LEFT
                                hypot(startNorm.x - rightX, startNorm.y - bottomY) < cornerHit -> ImgCornerHandle.BOTTOM_RIGHT
                                startNorm.x in leftX..rightX && startNorm.y in topY..bottomY -> ImgCornerHandle.MOVE
                                else -> ImgCornerHandle.NONE
                            }
                            if (cornerMode != ImgCornerHandle.NONE) {
                                val aspectImg = selImg.heightNorm / selImg.widthNorm.coerceAtLeast(0.04f)
                                val imgUndoOverlays = currentOverlaysState
                                val imgUndoStrokes = currentStrokes
                                var didImgChange = false
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    val cur = screenToNormalized(ch.position, currentCanvasSize, currentZoom, currentPan, extentNow, focusNow)
                                    val dx = cur.x - startNorm.x
                                    val dy = cur.y - startNorm.y
                                    if (hypot(ch.position.x - down.position.x, ch.position.y - down.position.y) > 3f) {
                                        didImgChange = true
                                    }
                                    val nextImg = when (cornerMode) {
                                        ImgCornerHandle.BOTTOM_RIGHT -> {
                                            val nw = (selImg.widthNorm + dx).coerceIn(0.05f, 1f - selImg.xNorm)
                                            val nh = (nw * aspectImg).coerceIn(0.04f, extentNow - selImg.yNorm)
                                            selImg.copy(widthNorm = nw, heightNorm = nh)
                                        }
                                        ImgCornerHandle.TOP_RIGHT -> {
                                            val nw = (selImg.widthNorm + dx).coerceIn(0.05f, 1f - selImg.xNorm)
                                            val nh = (nw * aspectImg).coerceIn(0.04f, bottomY)
                                            val ny = (bottomY - nh).coerceIn(0f, max(0f, bottomY - 0.04f))
                                            selImg.copy(yNorm = ny, widthNorm = nw, heightNorm = nh)
                                        }
                                        ImgCornerHandle.BOTTOM_LEFT -> {
                                            val nw = (selImg.widthNorm - dx).coerceIn(0.05f, rightX)
                                            val nh = (nw * aspectImg).coerceIn(0.04f, extentNow - selImg.yNorm)
                                            val nx = (rightX - nw).coerceIn(0f, max(0f, rightX - 0.05f))
                                            selImg.copy(xNorm = nx, widthNorm = nw, heightNorm = nh)
                                        }
                                        ImgCornerHandle.TOP_LEFT -> {
                                            val nw = (selImg.widthNorm - dx).coerceIn(0.05f, rightX)
                                            val nh = (nw * aspectImg).coerceIn(0.04f, bottomY)
                                            val nx = (rightX - nw).coerceIn(0f, max(0f, rightX - 0.05f))
                                            val ny = (bottomY - nh).coerceIn(0f, max(0f, bottomY - 0.04f))
                                            selImg.copy(xNorm = nx, yNorm = ny, widthNorm = nw, heightNorm = nh)
                                        }
                                        ImgCornerHandle.MOVE -> {
                                            selImg.copy(
                                                xNorm = (selImg.xNorm + dx).coerceIn(0f, 1f - selImg.widthNorm),
                                                yNorm = (selImg.yNorm + dy).coerceIn(0f, max(0f, extentNow - selImg.heightNorm))
                                            )
                                        }
                                        ImgCornerHandle.NONE -> selImg
                                    }
                                    updatePageOverlays(currentPageState) { ov ->
                                        ov.copy(images = ov.images.map { if (it.id == selImg.id) nextImg else it })
                                    }
                                    ch.consume()
                                }
                                if (didImgChange) {
                                    pushUndoSnapshot(imgUndoStrokes, imgUndoOverlays)
                                }
                                liveInkState.isPointerDown = false
                                continue
                            }
                        }

                        // B. Selected Text Box Drag-Move or Width Resize
                        val selTxt = currentSelectedTxtId?.let { id -> currentTextBoxesState.firstOrNull { it.id == id } }
                        if (selTxt != null && !(isEraserActive && currentEraseObjects)) {
                            val estH = (selTxt.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                            val rightX = selTxt.xNorm + selTxt.widthNorm
                            val nearWidthHandle = hypot(startNorm.x - rightX, startNorm.y - (selTxt.yNorm + estH * 0.5f)) < 0.07f
                            val insideTxt = startNorm.x in (selTxt.xNorm - 0.02f)..(rightX + 0.02f) &&
                                startNorm.y in (selTxt.yNorm - 0.02f)..(selTxt.yNorm + estH + 0.02f)
                            if (nearWidthHandle || insideTxt) {
                                val txtUndoOverlays = currentOverlaysState
                                val txtUndoStrokes = currentStrokes
                                var maxDragTxt = 0f
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    maxDragTxt = max(maxDragTxt, hypot(ch.position.x - down.position.x, ch.position.y - down.position.y))
                                    val cur = screenToNormalized(ch.position, currentCanvasSize, currentZoom, currentPan, extentNow, focusNow)
                                    val dx = cur.x - startNorm.x
                                    val dy = cur.y - startNorm.y
                                    val nextTxt = if (nearWidthHandle) {
                                        selTxt.copy(widthNorm = (selTxt.widthNorm + dx).coerceIn(0.18f, 1f - selTxt.xNorm))
                                    } else {
                                        selTxt.copy(
                                            xNorm = (selTxt.xNorm + dx).coerceIn(0f, 1f - selTxt.widthNorm),
                                            yNorm = (selTxt.yNorm + dy).coerceIn(0f, max(0f, extentNow - 0.06f))
                                        )
                                    }
                                    updatePageOverlays(currentPageState) { ov ->
                                        ov.copy(textBoxes = ov.textBoxes.map { if (it.id == selTxt.id) nextTxt else it })
                                    }
                                    ch.consume()
                                }
                                if (maxDragTxt >= 14f) {
                                    pushUndoSnapshot(txtUndoStrokes, txtUndoOverlays)
                                }
                                liveInkState.isPointerDown = false
                                if (maxDragTxt < 14f && insideTxt && currentActiveTool == DrawTool.TEXT_BOX) {
                                    pendingTextDraft = CanvasTextBoxDraft(
                                        existingId = selTxt.id,
                                        xNorm = selTxt.xNorm,
                                        yNorm = selTxt.yNorm,
                                        widthNorm = selTxt.widthNorm,
                                        text = selTxt.text,
                                        colorHex = selTxt.colorHex,
                                        fontSizeSp = selTxt.fontSizeSp,
                                        isBold = selTxt.isBold
                                    )
                                }
                                continue
                            }
                        }

                        // 1. Check if user grabbed a Resize / Move handle on currently selected shape(s)
                        val currentBounds = computeSelectionBounds(currentStrokes.filter { it.id in currentSelectedIds })
                        val grabbedHandle = if (
                            currentBounds != null &&
                            !isEraserActive &&
                            currentActiveTool != DrawTool.PAN &&
                            currentActiveTool != DrawTool.TEXT_BOX
                        ) {
                            hitTestResizeHandle(startNorm, currentBounds, paperSizeNow, currentZoom, extentNow)
                        } else null

                        if (grabbedHandle != null && currentBounds != null) {
                            val transformSnapshot = currentStrokes
                            val transformOverlays = currentOverlaysState
                            var didTransform = false
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val curNorm = screenToNormalized(
                                    ch.position, currentCanvasSize, currentZoom, currentPan, extentNow, focusNow
                                )
                                if (hypot(ch.position.x - down.position.x, ch.position.y - down.position.y) > 3f) {
                                    didTransform = true
                                    strokes = transformSelectedStrokes(
                                        snapshot = transformSnapshot,
                                        selectedIds = currentSelectedIds,
                                        handle = grabbedHandle,
                                        startNorm = startNorm,
                                        currentNorm = curNorm,
                                        initialBounds = currentBounds,
                                        maxYNorm = extentNow
                                    )
                                }
                                ch.consume()
                            }
                            liveInkState.isPointerDown = false
                            if (didTransform) {
                                pushUndoSnapshot(transformSnapshot, transformOverlays)
                                persistStrokesToRoom(strokes, currentPageState)
                            }
                            continue
                        }

                        // Touching outside an active selection clears it before starting new action
                        if (currentSelectedIds.isNotEmpty()) selectedStrokeIds = emptySet()
                        if (currentSelectedImgIds.isNotEmpty()) selectedImageIds = emptySet()
                        if (currentSelectedTxtIds.isNotEmpty()) selectedTextBoxIds = emptySet()
                        if (currentSelectedImgId != null) selectedImageId = null
                        if (currentSelectedTxtId != null) selectedTextBoxId = null

                        // C. TEXT_BOX tool: tap anywhere to place or edit a CanvasTextBox
                        if (currentActiveTool == DrawTool.TEXT_BOX) {
                            var maxDrag = 0f
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                maxDrag = max(maxDrag, hypot(ch.position.x - down.position.x, ch.position.y - down.position.y))
                                ch.consume()
                            }
                            liveInkState.isPointerDown = false
                            if (maxDrag < 26f) {
                                val hitTb = currentTextBoxesState.lastOrNull { tb ->
                                    val estH = (tb.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                                    startNorm.x in tb.xNorm..(tb.xNorm + tb.widthNorm) &&
                                        startNorm.y in tb.yNorm..(tb.yNorm + estH)
                                }
                                if (hitTb != null) {
                                    selectedTextBoxId = hitTb.id
                                    pendingTextDraft = CanvasTextBoxDraft(
                                        existingId = hitTb.id,
                                        xNorm = hitTb.xNorm,
                                        yNorm = hitTb.yNorm,
                                        widthNorm = hitTb.widthNorm,
                                        text = hitTb.text,
                                        colorHex = hitTb.colorHex,
                                        fontSizeSp = hitTb.fontSizeSp,
                                        isBold = hitTb.isBold
                                    )
                                } else {
                                    pendingTextDraft = CanvasTextBoxDraft(
                                        xNorm = startNorm.x.coerceIn(0.04f, 0.65f),
                                        yNorm = startNorm.y.coerceIn(0.02f, max(0.02f, extentNow - 0.06f)),
                                        colorHex = currentColorHex
                                    )
                                }
                            }
                            continue
                        }

                        val toolAtStart = currentActiveTool
                        val smartModeAtStart = currentSmartMode
                        val colorAtStart = currentColorHex
                        val widthAtStart = currentStrokeWidth
                        val eraserAtStart = currentEraserSize
                        val isToolEraser = toolAtStart == DrawTool.ERASER_PARTIAL || toolAtStart == DrawTool.ERASER_STROKE

                        val snappedStart = if (currentShowRuler && toolAtStart in listOf(
                                DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER
                            )
                        ) snapToRuler(startNorm, currentRulerY, currentRulerAngle) else startNorm

                        liveInkState.activePoints = listOf(StrokePoint(snappedStart.x, snappedStart.y, down.pressure.coerceIn(0.3f, 1.5f)))
                        if (toolAtStart == DrawTool.LASSO) liveInkState.lassoPolygon = liveInkState.activePoints

                        val eraseStartSnapshot = currentStrokes
                        val eraseOverlaysSnapshot = currentOverlaysState
                        var didErase = false
                        var lastMovePos = down.position
                        var lastAppendedPx = down.position
                        var lastMoveMs = System.currentTimeMillis()
                        var snappedOnHold = false
                        var selectedPhotoOnHold = false
                        var maxDragPx = 0f
                        var switchedToTwoFingerNav = false

                        fun eraseAtPoint(pt: Offset) {
                            val working = strokes
                            val hlOnly = currentEraseHighlighterOnly
                            if (toolAtStart == DrawTool.ERASER_STROKE) {
                                val hitDist = (eraserAtStart / 420f).coerceIn(0.02f, 0.08f)
                                val remaining = working.filterNot { st ->
                                    (!hlOnly || st.tool == DrawTool.HIGHLIGHTER) &&
                                        st.points.any { p -> hypot(p.x - pt.x, p.y - pt.y) < hitDist }
                                }
                                if (remaining.size != working.size) {
                                    didErase = true
                                    strokes = remaining
                                }
                            } else if (toolAtStart == DrawTool.ERASER_PARTIAL) {
                                val radius = (eraserAtStart / 280f).coerceIn(0.015f, 0.09f)
                                var changed = false
                                val splitList = mutableListOf<CanvasStroke>()
                                working.forEach { st ->
                                    if (hlOnly && st.tool != DrawTool.HIGHLIGHTER) {
                                        splitList.add(st)
                                    } else {
                                        val segments = splitStrokeOutsideRadius(st, pt.x, pt.y, radius)
                                        if (segments.size != 1 || segments.firstOrNull()?.points?.size != st.points.size) {
                                            changed = true
                                        }
                                        splitList.addAll(segments)
                                    }
                                }
                                if (changed) {
                                    didErase = true
                                    strokes = splitList
                                }
                            }

                            if (currentEraseObjects) {
                                val pad = (eraserAtStart / 600f).coerceIn(0.01f, 0.04f)
                                val hitImg = currentImagesState.lastOrNull { im ->
                                    pt.x in (im.xNorm - pad)..(im.xNorm + im.widthNorm + pad) &&
                                        pt.y in (im.yNorm - pad)..(im.yNorm + im.heightNorm + pad)
                                }
                                val hitTxt = currentTextBoxesState.lastOrNull { tb ->
                                    val estH = (tb.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                                    pt.x in (tb.xNorm - pad)..(tb.xNorm + tb.widthNorm + pad) &&
                                        pt.y in (tb.yNorm - pad)..(tb.yNorm + estH + pad)
                                }
                                if (hitImg != null || hitTxt != null) {
                                    didErase = true
                                    updatePageOverlays(currentPageState) { ov ->
                                        ov.copy(
                                            images = if (hitImg != null) ov.images.filterNot { it.id == hitImg.id } else ov.images,
                                            textBoxes = if (hitTxt != null) ov.textBoxes.filterNot { it.id == hitTxt.id } else ov.textBoxes
                                        )
                                    }
                                }
                            }
                        }

                        if (isToolEraser) {
                            liveInkState.eraserCursorNorm = startNorm
                            eraseAtPoint(startNorm)
                        }

                        while (true) {
                            val elapsedHold = System.currentTimeMillis() - lastMoveMs
                            val waitMs = (330L - elapsedHold).coerceIn(25L, 330L)
                            val event = withTimeoutOrNull(waitMs) { awaitPointerEvent() }

                            if (event == null) {
                                // 1. Stationary Hold (~330ms) inside a photo without dragging -> Select Photo immediately!
                                if (!isToolEraser && toolAtStart != DrawTool.LASSO && maxDragPx < 12f && liveInkState.activePoints.size <= 3) {
                                    val hitHoldImg = currentImagesState.lastOrNull { im ->
                                        startNorm.x in im.xNorm..(im.xNorm + im.widthNorm) &&
                                            startNorm.y in im.yNorm..(im.yNorm + im.heightNorm)
                                    }
                                    if (hitHoldImg != null) {
                                        selectedImageId = hitHoldImg.id
                                        selectedTextBoxId = null
                                        selectedStrokeIds = emptySet()
                                        selectedPhotoOnHold = true
                                        liveInkState.activePoints = emptyList()
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        break
                                    }
                                }
                                // 2. Pointer stationary after drawing -> Hold-to-Snap Shape!
                                val canHoldSnap = (currentHoldToSnap || smartModeAtStart == CanvasSmartMode.AUTO_SHAPE) &&
                                    smartModeAtStart != CanvasSmartMode.WRITE_TO_TEXT &&
                                    !snappedOnHold &&
                                    toolAtStart in listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER) &&
                                    liveInkState.activePoints.size >= 5
                                if (canHoldSnap) {
                                    val res = recognizeAndSnapShape(liveInkState.activePoints, NOTEBOOK_PAGE_ASPECT, extentNow)
                                    if (res.kind != SnappedShapeKind.NONE) {
                                        liveInkState.activePoints = res.points
                                        snappedOnHold = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                                continue
                            }

                            // If 2nd finger lands mid-gesture, switch cleanly to Pinch Zoom / Pan!
                            val nowPressedCount = event.changes.count { it.pressed }
                            if (nowPressedCount >= 2) {
                                switchedToTwoFingerNav = true
                                if (maxDragPx < 28f) {
                                    liveInkState.activePoints = emptyList()
                                    if (didErase) {
                                        strokes = eraseStartSnapshot
                                        updatePageOverlays(currentPageState) { eraseOverlaysSnapshot }
                                        didErase = false
                                    }
                                } else if (liveInkState.activePoints.isNotEmpty() && !isToolEraser && toolAtStart != DrawTool.LASSO && !isDirectShapeTool(toolAtStart)) {
                                    val partialStroke = CanvasStroke(
                                        tool = toolAtStart,
                                        colorHex = colorAtStart,
                                        strokeWidth = when (toolAtStart) {
                                            DrawTool.HIGHLIGHTER -> widthAtStart * 2.4f
                                            DrawTool.BRUSH -> widthAtStart * 1.5f
                                            DrawTool.PENCIL -> widthAtStart * 0.8f
                                            else -> widthAtStart
                                        },
                                        alpha = when (toolAtStart) {
                                            DrawTool.HIGHLIGHTER -> 0.35f
                                            DrawTool.PENCIL -> 0.78f
                                            else -> 1f
                                        },
                                        points = liveInkState.activePoints
                                    )
                                    pushUndoSnapshot(eraseStartSnapshot, eraseOverlaysSnapshot)
                                    persistStrokesToRoom(eraseStartSnapshot + partialStroke, currentPageState)
                                }
                                liveInkState.activePoints = emptyList()
                                liveInkState.lassoPolygon = emptyList()
                                liveInkState.eraserCursorNorm = null
                                liveInkState.isPointerDown = false

                                var zoomEv = checkNotNull(event)
                                while (true) {
                                    val zoom = zoomEv.calculateZoom()
                                    val pan = zoomEv.calculatePan()
                                    val pressedList = zoomEv.changes.filter { it.pressed }
                                    if (zoom != 1f || pan != Offset.Zero) {
                                        val newZoom = (currentZoom * zoom).coerceIn(0.6f, 3.5f)
                                        val nextPan = if (pressedList.isNotEmpty()) {
                                            val cx = pressedList.map { it.position.x }.average().toFloat()
                                            val cy = pressedList.map { it.position.y }.average().toFloat()
                                            val centroid = Offset(cx, cy)
                                            centroid - (centroid - currentPan) * (newZoom / currentZoom.coerceAtLeast(0.1f)) + pan
                                        } else {
                                            currentPan + pan
                                        }
                                        zoomScale = newZoom
                                        panOffset = clampPanOffset(nextPan, newZoom, currentExtent)
                                    }
                                    zoomEv.changes.forEach { it.consume() }
                                    zoomEv = awaitPointerEvent()
                                    if (zoomEv.changes.none { it.pressed }) break
                                }
                                break
                            }

                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break

                            val totalDragPx = hypot(change.position.x - down.position.x, change.position.y - down.position.y)
                            maxDragPx = max(maxDragPx, totalDragPx)

                            val norm = screenToNormalized(
                                change.position, currentCanvasSize, currentZoom, currentPan, extentNow, focusNow
                            )
                            val pt = if (currentShowRuler && toolAtStart in listOf(
                                    DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER
                                )
                            ) snapToRuler(norm, currentRulerY, currentRulerAngle) else norm
                            val sp = StrokePoint(pt.x, pt.y, change.pressure.coerceIn(0.3f, 1.5f))

                            when {
                                isToolEraser -> {
                                    liveInkState.eraserCursorNorm = norm
                                    eraseAtPoint(norm)
                                }
                                toolAtStart == DrawTool.LASSO -> {
                                    if (hypot(change.position.x - lastAppendedPx.x, change.position.y - lastAppendedPx.y) >= 2.5f) {
                                        liveInkState.activePoints = liveInkState.activePoints + sp
                                        liveInkState.lassoPolygon = liveInkState.activePoints
                                        lastAppendedPx = change.position
                                    }
                                }
                                isDirectShapeTool(toolAtStart) -> {
                                    liveInkState.activePoints = listOf(liveInkState.activePoints.first(), sp)
                                }
                                else -> {
                                    if (!snappedOnHold && hypot(change.position.x - lastAppendedPx.x, change.position.y - lastAppendedPx.y) >= 1.8f) {
                                        liveInkState.activePoints = liveInkState.activePoints + sp
                                        lastAppendedPx = change.position
                                        val movedPx = hypot(change.position.x - lastMovePos.x, change.position.y - lastMovePos.y)
                                        if (movedPx > 12f) {
                                            lastMovePos = change.position
                                            lastMoveMs = System.currentTimeMillis()
                                        }
                                    }
                                }
                            }
                            change.consume()
                        }

                        liveInkState.isPointerDown = false
                        liveInkState.eraserCursorNorm = null

                        if (switchedToTwoFingerNav || selectedPhotoOnHold) {
                            liveInkState.activePoints = emptyList()
                            continue
                        }

                        val capturedPoints = liveInkState.activePoints
                        val capturedLasso = liveInkState.lassoPolygon

                        if (didErase) {
                            pushUndoSnapshot(eraseStartSnapshot, eraseOverlaysSnapshot)
                            persistStrokesToRoom(strokes, currentPageState)
                        } else if (toolAtStart == DrawTool.LASSO) {
                            if (maxDragPx < 22f) {
                                val hitImg = currentImagesState.lastOrNull { im ->
                                    startNorm.x in im.xNorm..(im.xNorm + im.widthNorm) &&
                                        startNorm.y in im.yNorm..(im.yNorm + im.heightNorm)
                                }
                                if (hitImg != null) {
                                    selectedImageId = hitImg.id
                                } else {
                                    val hitTxt = currentTextBoxesState.lastOrNull { tb ->
                                        val estH = (tb.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                                        startNorm.x in tb.xNorm..(tb.xNorm + tb.widthNorm) &&
                                            startNorm.y in tb.yNorm..(tb.yNorm + estH)
                                    }
                                    if (hitTxt != null) {
                                        selectedTextBoxId = hitTxt.id
                                    } else {
                                        val hitStroke = hitTestStroke(startNorm, strokes, paperSizeNow)
                                        if (hitStroke != null) selectedStrokeIds = setOf(hitStroke.id)
                                    }
                                }
                            } else if (capturedLasso.size >= 3) {
                                val minX = capturedLasso.minOf { it.x }
                                val maxX = capturedLasso.maxOf { it.x }
                                val minY = capturedLasso.minOf { it.y }
                                val maxY = capturedLasso.maxOf { it.y }
                                val matchedStrokes = strokes.filter { st ->
                                    st.points.any { it.x in minX..maxX && it.y in minY..maxY }
                                }.map { it.id }.toSet()
                                val matchedImages = currentImagesState.filter { im ->
                                    im.xNorm <= maxX && (im.xNorm + im.widthNorm) >= minX &&
                                        im.yNorm <= maxY && (im.yNorm + im.heightNorm) >= minY
                                }.map { it.id }.toSet()
                                val matchedTexts = currentTextBoxesState.filter { tb ->
                                    val estH = (tb.text.lines().size.coerceAtLeast(1) * 0.045f + 0.04f).coerceIn(0.07f, 0.35f)
                                    tb.xNorm <= maxX && (tb.xNorm + tb.widthNorm) >= minX &&
                                        tb.yNorm <= maxY && (tb.yNorm + estH) >= minY
                                }.map { it.id }.toSet()

                                if (matchedStrokes.isEmpty() && matchedTexts.isEmpty() && matchedImages.size == 1) {
                                    selectedImageId = matchedImages.first()
                                } else if (matchedStrokes.isEmpty() && matchedImages.isEmpty() && matchedTexts.size == 1) {
                                    selectedTextBoxId = matchedTexts.first()
                                } else {
                                    selectedStrokeIds = matchedStrokes
                                    selectedImageIds = matchedImages
                                    selectedTextBoxIds = matchedTexts
                                }
                            }
                            liveInkState.lassoPolygon = emptyList()
                        } else if (!isToolEraser && toolAtStart != DrawTool.PAN) {
                            // Clean quick Tap inside a photo (instead of leaving an accidental 1px ink dot) -> Select Photo!
                            val tappedImg = if (maxDragPx < 10f) {
                                currentImagesState.lastOrNull { im ->
                                    startNorm.x in im.xNorm..(im.xNorm + im.widthNorm) &&
                                        startNorm.y in im.yNorm..(im.yNorm + im.heightNorm)
                                }
                            } else null

                            if (tappedImg != null) {
                                selectedImageId = tappedImg.id
                                selectedTextBoxId = null
                                selectedStrokeIds = emptySet()
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else {
                                val effectivePoints: List<StrokePoint>
                                var autoSelectCreatedShape = false

                                if (isDirectShapeTool(toolAtStart)) {
                                    effectivePoints = if (capturedPoints.size >= 2) {
                                        buildShapePointsForTool(toolAtStart, capturedPoints.first(), capturedPoints.last())
                                    } else capturedPoints
                                    autoSelectCreatedShape = effectivePoints.size >= 2
                                } else if (snappedOnHold) {
                                    effectivePoints = capturedPoints
                                    autoSelectCreatedShape = true
                                } else if (smartModeAtStart == CanvasSmartMode.AUTO_SHAPE && capturedPoints.size >= 5) {
                                    val snap = recognizeAndSnapShape(capturedPoints, NOTEBOOK_PAGE_ASPECT, extentNow)
                                    effectivePoints = snap.points
                                    autoSelectCreatedShape = snap.kind != SnappedShapeKind.NONE
                                    if (autoSelectCreatedShape) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                } else {
                                    effectivePoints = capturedPoints
                                }

                                if (effectivePoints.isNotEmpty()) {
                                    val effectiveAlpha = when (toolAtStart) {
                                        DrawTool.HIGHLIGHTER -> 0.35f
                                        DrawTool.PENCIL -> 0.78f
                                        else -> 1f
                                    }
                                    val effectiveWidth = when (toolAtStart) {
                                        DrawTool.HIGHLIGHTER -> widthAtStart * 2.4f
                                        DrawTool.BRUSH -> widthAtStart * 1.5f
                                        DrawTool.PENCIL -> widthAtStart * 0.8f
                                        else -> widthAtStart
                                    }
                                    pushUndoSnapshot()
                                    val newStroke = CanvasStroke(
                                        tool = toolAtStart,
                                        colorHex = colorAtStart,
                                        strokeWidth = effectiveWidth,
                                        alpha = effectiveAlpha,
                                        points = effectivePoints
                                    )
                                    persistStrokesToRoom(strokes + newStroke, currentPageState)
                                    if (autoSelectCreatedShape) {
                                        selectedStrokeIds = setOf(newStroke.id)
                                    }
                                }
                            }
                        }
                        liveInkState.activePoints = emptyList()
                    }
                }
            }

            val edgeToEdgePaper = isFocusMode || isTabletOrWide
            val viewportMetrics = remember(canvasSize, pageHeightScale, edgeToEdgePaper) {
                computePageViewportMetrics(
                    IntSize(canvasSize.width.coerceAtLeast(1), canvasSize.height.coerceAtLeast(1)),
                    pageHeightScale,
                    edgeToEdgePaper
                )
            }
            val preparedStrokes = remember(strokes, viewportMetrics) {
                prepareCanvasStrokes(
                    strokes = strokes,
                    originX = viewportMetrics.originX,
                    pageWidthPx = viewportMetrics.pageWidthPx,
                    basePageHeightPx = viewportMetrics.basePageHeightPx
                )
            }
            val preparedTextBoxes = remember(currentTextBoxes, viewportMetrics) {
                prepareTextBoxLayouts(
                    textBoxes = currentTextBoxes,
                    originX = viewportMetrics.originX,
                    pageWidthPx = viewportMetrics.pageWidthPx,
                    basePageHeightPx = viewportMetrics.basePageHeightPx
                )
            }

            // Layer 1: Static GPU-friendly paper + cached images + cached text boxes + cached committed strokes
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (edgeToEdgePaper) paperTheme.bgColor
                        else if (paperTheme.isDark) Color(0xFF0A0E14) else Color(0xFFE9EDF3)
                    )
                    .graphicsLayer()
                    .onSizeChanged { canvasSize = it }
                    .then(canvasPointerModifier)
            ) {
                withTransform({
                    translate(panOffset.x, panOffset.y)
                    scale(zoomScale, zoomScale, pivot = Offset.Zero)
                }) {
                    drawRect(
                        color = paperTheme.bgColor,
                        topLeft = Offset(viewportMetrics.originX, 0f),
                        size = Size(viewportMetrics.pageWidthPx, viewportMetrics.totalPageHeightPx)
                    )
                    if (!edgeToEdgePaper) {
                        drawRect(
                            color = if (paperTheme.isDark) Color(0xFF334155).copy(alpha = 0.25f) else Color(0xFFCBD4E1).copy(alpha = 0.35f),
                            topLeft = Offset(viewportMetrics.originX, 0f),
                            size = Size(viewportMetrics.pageWidthPx, viewportMetrics.totalPageHeightPx),
                            style = Stroke(width = 0.5f)
                        )
                    }

                    drawPaperBackground(paperStyle, paperTheme, viewportMetrics)

                    currentImages.forEach { img ->
                        val imgBmp = imageBitmapCache[img.localPath]
                        val left = viewportMetrics.originX + img.xNorm * viewportMetrics.pageWidthPx
                        val top = img.yNorm * viewportMetrics.basePageHeightPx
                        val wPx = img.widthNorm * viewportMetrics.pageWidthPx
                        val hPx = img.heightNorm * viewportMetrics.basePageHeightPx
                        if (imgBmp != null) {
                            drawImage(
                                image = imgBmp,
                                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize(wPx.roundToInt().coerceAtLeast(1), hPx.roundToInt().coerceAtLeast(1))
                            )
                        }
                        if (img.id == selectedImageId || img.id in selectedImageIds) {
                            drawRect(
                                color = Color(0xFF3B82F6),
                                topLeft = Offset(left, top),
                                size = Size(wPx, hPx),
                                style = Stroke(width = 3.2f / zoomScale.coerceAtLeast(0.7f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                            )
                        }
                        if (img.id == selectedImageId) {
                            val handleR = (13f / zoomScale.coerceAtLeast(0.75f)).coerceIn(7f, 16f)
                            val strokeW = (3.5f / zoomScale.coerceAtLeast(0.75f)).coerceIn(2f, 4.5f)
                            listOf(
                                Offset(left, top),
                                Offset(left + wPx, top),
                                Offset(left, top + hPx),
                                Offset(left + wPx, top + hPx)
                            ).forEach { corner ->
                                drawCircle(Color.White, radius = handleR, center = corner)
                                drawCircle(Color(0xFF3B82F6), radius = handleR, center = corner, style = Stroke(width = strokeW))
                            }
                        }
                    }

                    preparedStrokes.forEach { ps ->
                        drawPreparedStroke(ps, highlighted = ps.id in selectedStrokeIds)
                    }

                    preparedTextBoxes.forEach { cachedTb ->
                        val nc = drawContext.canvas.nativeCanvas
                        nc.save()
                        nc.translate(cachedTb.leftPx, cachedTb.topPx)
                        cachedTb.staticLayout.draw(nc)
                        nc.restore()

                        if (cachedTb.item.id == selectedTextBoxId || cachedTb.item.id in selectedTextBoxIds) {
                            val boxH = cachedTb.staticLayout.height.toFloat().coerceAtLeast(32f)
                            drawRect(
                                color = Color(0xFF3B82F6),
                                topLeft = Offset(cachedTb.leftPx - 6f, cachedTb.topPx - 6f),
                                size = Size(cachedTb.maxWidthPx.toFloat() + 12f, boxH + 12f),
                                style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                            )
                            if (cachedTb.item.id == selectedTextBoxId) {
                                val knob = Offset(cachedTb.leftPx + cachedTb.maxWidthPx.toFloat() + 6f, cachedTb.topPx + boxH / 2f)
                                drawCircle(Color.White, radius = 12f, center = knob)
                                drawCircle(Color(0xFF3B82F6), radius = 12f, center = knob, style = Stroke(width = 3.5f))
                            }
                        }
                    }

                    selectionBounds?.let { b ->
                        drawSelectionHandlesOverlay(b, viewportMetrics, pageHeightScale)
                    }

                    if (showRuler) {
                        val yPx = rulerYNorm * viewportMetrics.basePageHeightPx
                        drawRect(
                            color = Color(0x331B3B5A),
                            topLeft = Offset(viewportMetrics.originX, yPx - 28f),
                            size = Size(viewportMetrics.pageWidthPx, 56f)
                        )
                        drawLine(
                            Color(0xFF1B3B5A),
                            Offset(viewportMetrics.originX, yPx),
                            Offset(viewportMetrics.originX + viewportMetrics.pageWidthPx, yPx),
                            strokeWidth = 3f
                        )
                    }
                }
            }

            // Layer 2: Ultra-lightweight Live Stroke / Cursor / Lasso overlay (zero parent recomposition!)
            LiveDrawingOverlayCanvas(
                liveState = liveInkState,
                activeTool = activeTool,
                selectedColorHex = selectedColorHex,
                strokeWidth = strokeWidth,
                eraserSize = eraserSize,
                metrics = viewportMetrics,
                zoomScale = zoomScale,
                panOffset = panOffset
            )

            if (isProcessingHtr) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    tonalElevation = 4.dp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("Reading handwriting...", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Live Auto-Converted Handwriting Floating Banner
            liveAutoRecognized?.let { (text, strokeIds) ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 5.dp,
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp, start = 10.dp, end = 10.dp)
                        .widthIn(max = 380.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Detected Writing", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                appendConvertedTextToNote(text, removeIds = strokeIds)
                                liveAutoRecognized = null
                                showNoteTextSheet = true
                                snackbarHostState.showSnackbar("Converted to note text.")
                            }
                        }) { Text("Convert") }
                        IconButton(onClick = {
                            autoConvertedIds = autoConvertedIds + strokeIds
                            liveAutoRecognized = null
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (!isProcessingHtr && htrFailedHint && liveAutoRecognized == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Write clearer or tap Retry", style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { htrRetryCounter++ }) { Text("Retry") }
                        IconButton(onClick = { htrFailedHint = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (showRuler) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledTonalButton(onClick = { rulerYNorm = (rulerYNorm - 0.08f).coerceIn(0.1f, pageHeightScale - 0.1f) }) { Text("Ruler ↑") }
                    FilledTonalButton(onClick = { rulerYNorm = (rulerYNorm + 0.08f).coerceIn(0.1f, pageHeightScale - 0.1f) }) { Text("Ruler ↓") }
                }
            }

            // Vertical Page Scroll Indicator on right edge when extended > 100% (auto-hides while drawing)
            androidx.compose.animation.AnimatedVisibility(
                visible = pageHeightScale > 1.05f && !isDrawingUiHidden,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                val m = viewportMetrics
                val totalScaledH = (m.totalPageHeightPx * zoomScale).coerceAtLeast(canvasSize.height.toFloat())
                val viewH = canvasSize.height.toFloat().coerceAtLeast(1f)
                val progress = ((-panOffset.y) / (totalScaledH - viewH).coerceAtLeast(1f)).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .padding(end = 4.dp, top = 60.dp, bottom = 60.dp)
                        .width(4.dp)
                        .fillMaxHeight(0.65f)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((viewH / totalScaledH).coerceIn(0.12f, 0.85f))
                            .align(Alignment.TopCenter)
                            .offset { IntOffset(0, (progress * 260).roundToInt()) }
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                    )
                }
            }

            val hairlinePill = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)

            // Tablet Open-Canvas Top-Left Minimal Navigation Pill (no stripes; auto-hides while drawing!)
            androidx.compose.animation.AnimatedVisibility(
                visible = isTabletOrWide && !isFocusMode && !isDrawingUiHidden,
                enter = fadeIn(tween(190)),
                exit = fadeOut(tween(130)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 1.dp,
                    shadowElevation = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    border = BorderStroke(0.5.dp, hairlinePill)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("tablet_drawing_back")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(19.dp))
                        }
                        Text(
                            text = note?.title?.ifBlank { "Note" } ?: "Note",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp).padding(end = 4.dp)
                        )
                        IconButton(
                            onClick = { onOpenNoteEditor(noteId) },
                            modifier = Modifier.testTag("tablet_open_editor")
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = "Note Text", modifier = Modifier.size(18.dp))
                        }
                        var tabletMoreMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { tabletMoreMenu = true }, modifier = Modifier.testTag("tablet_more_menu")) {
                                Icon(Icons.Rounded.MoreHoriz, contentDescription = "More", modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = tabletMoreMenu, onDismissRequest = { tabletMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Handwriting to Text") },
                                    leadingIcon = { Icon(Icons.Rounded.TextFields, null) },
                                    onClick = {
                                        tabletMoreMenu = false
                                        if (strokes.isEmpty()) {
                                            scope.launch { snackbarHostState.showSnackbar("Write on canvas first.") }
                                        } else {
                                            isProcessingHtr = true
                                            scope.launch {
                                                val text = recognizeHandwriting(strokes)
                                                isProcessingHtr = false
                                                recognizedTargetStrokeIds = strokes.map { it.id }.toSet()
                                                recognizedTextPreview = text.ifBlank { "No handwriting detected." }
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Converted Text") },
                                    leadingIcon = { Icon(Icons.Rounded.EditNote, null) },
                                    onClick = {
                                        tabletMoreMenu = false
                                        scope.launch {
                                            val existing = notesRepository.getNoteById(noteId)
                                            noteTextDraft = existing?.let { notesRepository.getDecryptedContent(it) }.orEmpty()
                                            showNoteTextSheet = true
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export PNG") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                    onClick = {
                                        tabletMoreMenu = false
                                        scope.launch {
                                            val bmp = renderFullPageToBitmap(strokes)
                                            val file = File(context.cacheDir, "drawing_${noteId.take(6)}_p${currentPage + 1}.png")
                                            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                                            bmp.recycle()
                                            DocumentExportImportManager.shareFile(context, file, "image/png")
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export PDF") },
                                    leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                                    onClick = {
                                        tabletMoreMenu = false
                                        scope.launch {
                                            val all = mediaRepository.getAllStrokesForNote(noteId)
                                            val byPage = all.groupBy { it.pageIndex }
                                            val bitmaps = (0 until totalPages).map { pIdx ->
                                                val pageCanvasStrokes = (byPage[pIdx] ?: emptyList()).mapNotNull { ent ->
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
                                                renderFullPageToBitmap(
                                                    pageStrokes = pageCanvasStrokes,
                                                    pageExtent = loadSavedPageExtent(pIdx),
                                                    pageOverlays = allOverlays[pIdx] ?: CanvasPageOverlays()
                                                )
                                            }
                                            val outPdf = File(context.cacheDir, "ALINE_Notebook_${noteId.take(6)}.pdf")
                                            PdfToolkitManager.createPdfFromImages(bitmaps, outPdf)
                                            bitmaps.forEach { it.recycle() }
                                            DocumentExportImportManager.shareFile(context, outPdf, "application/pdf")
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (palmRejection) "Palm Rejection: ON" else "Palm Rejection: OFF") },
                                    leadingIcon = { Icon(Icons.Rounded.PanTool, null) },
                                    onClick = {
                                        palmRejection = !palmRejection
                                        tabletMoreMenu = false
                                    }
                                )
                                if (totalPages > 1) {
                                    DropdownMenuItem(
                                        text = { Text("Delete Page ${currentPage + 1}", color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            tabletMoreMenu = false
                                            deleteCurrentPage()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tablet & Fullscreen Top-Right Collapsible Page Pill (auto-hides automatically while drawing!)
            androidx.compose.animation.AnimatedVisibility(
                visible = (isFocusMode || isTabletOrWide) && !isDrawingUiHidden,
                enter = fadeIn(tween(190)),
                exit = fadeOut(tween(130)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(if (isTabletOrWide) 10.dp else 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 1.dp,
                    shadowElevation = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    border = BorderStroke(0.5.dp, hairlinePill)
                ) {
                    if (isFocusTopBarCollapsed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            TextButton(
                                onClick = { isFocusTopBarCollapsed = false },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("${currentPage + 1}/$totalPages", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            IconButton(
                                onClick = { isFocusMode = !isFocusMode },
                                modifier = Modifier.testTag("drawing_toggle_focus")
                            ) {
                                Icon(
                                    imageVector = if (isFocusMode) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = if (isFocusMode) "Exit Fullscreen" else "Fullscreen",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(1.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            IconButton(onClick = { switchToPage(currentPage - 1) }, enabled = currentPage > 0) {
                                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous Page", modifier = Modifier.size(18.dp))
                            }
                            Text("${currentPage + 1}/$totalPages", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { switchToPage(currentPage + 1) }, enabled = currentPage < totalPages - 1) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Next Page", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { addNewPage() }, modifier = Modifier.testTag("focus_add_page")) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add Page", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { extendCurrentPage() }, modifier = Modifier.testTag("focus_extend_page")) {
                                Icon(Icons.Rounded.ExpandMore, contentDescription = "Extend Page", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { isFocusTopBarCollapsed = true }) {
                                Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = "Minimize Top Pill", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { isFocusMode = !isFocusMode },
                                modifier = Modifier.testTag("drawing_exit_focus")
                            ) {
                                Icon(
                                    imageVector = if (isFocusMode) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = if (isFocusMode) "Exit Fullscreen" else "Fullscreen",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Floating Photo Action Pill anchored cleanly ABOVE/BELOW the selected photo (never buried behind Floating Dock!)
            val selCanvasImg = selectedImageId?.let { id -> currentImages.firstOrNull { it.id == id } }
            if (selCanvasImg != null && !isDrawingUiHidden) {
                val density = LocalDensity.current
                val screenLeft = (viewportMetrics.originX + selCanvasImg.xNorm * viewportMetrics.pageWidthPx) * zoomScale + panOffset.x
                val screenTop = (selCanvasImg.yNorm * viewportMetrics.basePageHeightPx) * zoomScale + panOffset.y
                val screenW = selCanvasImg.widthNorm * viewportMetrics.pageWidthPx * zoomScale
                val screenH = selCanvasImg.heightNorm * viewportMetrics.basePageHeightPx * zoomScale
                var pillSize by remember { mutableStateOf(IntSize(420, 120)) }
                val marginPx = with(density) { 10.dp.toPx() }
                val topSafePx = with(density) { 68.dp.toPx() }
                val bottomSafePx = with(density) { 84.dp.toPx() }
                val targetX = ((screenLeft + screenW / 2f) - pillSize.width / 2f)
                    .coerceIn(marginPx, (canvasSize.width - pillSize.width - marginPx).coerceAtLeast(marginPx))
                val aboveY = screenTop - pillSize.height - marginPx
                val belowY = screenTop + screenH + marginPx
                val targetY = if (aboveY >= topSafePx) {
                    aboveY
                } else {
                    belowY.coerceIn(topSafePx, (canvasSize.height - pillSize.height - bottomSafePx).coerceAtLeast(topSafePx))
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 3.dp,
                    shadowElevation = 4.dp,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    modifier = Modifier
                        .offset { IntOffset(targetX.roundToInt(), targetY.roundToInt()) }
                        .onSizeChanged { pillSize = it }
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            enabled = selCanvasImg.widthNorm > 0.055f,
                            onClick = {
                                pushUndoSnapshot()
                                val aspectImg = selCanvasImg.heightNorm / selCanvasImg.widthNorm.coerceAtLeast(0.04f)
                                val nw = (selCanvasImg.widthNorm * 0.78f).coerceIn(0.05f, 1f - selCanvasImg.xNorm)
                                val nh = (nw * aspectImg).coerceIn(0.04f, pageHeightScale - selCanvasImg.yNorm)
                                updatePageOverlays(currentPage) { ov ->
                                    ov.copy(images = ov.images.map { if (it.id == selCanvasImg.id) selCanvasImg.copy(widthNorm = nw, heightNorm = nh) else it })
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Shrink Photo", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            enabled = selCanvasImg.widthNorm < 0.96f,
                            onClick = {
                                pushUndoSnapshot()
                                val aspectImg = selCanvasImg.heightNorm / selCanvasImg.widthNorm.coerceAtLeast(0.04f)
                                val nw = (selCanvasImg.widthNorm * 1.25f).coerceIn(0.05f, 1f - selCanvasImg.xNorm)
                                val nh = (nw * aspectImg).coerceIn(0.04f, pageHeightScale - selCanvasImg.yNorm)
                                updatePageOverlays(currentPage) { ov ->
                                    ov.copy(images = ov.images.map { if (it.id == selCanvasImg.id) selCanvasImg.copy(widthNorm = nw, heightNorm = nh) else it })
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Enlarge Photo", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { pendingRecropImage = selCanvasImg }) {
                            Icon(Icons.Rounded.Crop, contentDescription = "Crop Photo", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            pushUndoSnapshot()
                            val clone = selCanvasImg.copy(
                                id = UUID.randomUUID().toString(),
                                xNorm = (selCanvasImg.xNorm + 0.04f).coerceIn(0f, 1f - selCanvasImg.widthNorm),
                                yNorm = (selCanvasImg.yNorm + 0.04f).coerceIn(0f, max(0f, pageHeightScale - selCanvasImg.heightNorm))
                            )
                            updatePageOverlays(currentPage) { ov -> ov.copy(images = ov.images + clone) }
                            selectedImageId = clone.id
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate Photo", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            pushUndoSnapshot()
                            updatePageOverlays(currentPage) { ov ->
                                ov.copy(images = ov.images.filterNot { it.id == selCanvasImg.id })
                            }
                            selectedImageId = null
                        }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Photo", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { selectedImageId = null }) {
                            Icon(Icons.Rounded.Check, contentDescription = "Done editing photo", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Unified Samsung Floating Dock for BOTH Tablet Open Canvas & Fullscreen (with Auto-Hide while drawing!)
            if (isFocusMode || isTabletOrWide) {
                SamsungFloatingDrawDock(
                    modifier = Modifier.fillMaxSize(),
                    isExpanded = isFloatingToolsOpen,
                    onExpandedChange = { isFloatingToolsOpen = it },
                    dragOffset = floatingHubOffset,
                    onDragDelta = { floatingHubOffset += it },
                    activeTool = activeTool,
                    onSelectTool = { selectDrawingTool(it) },
                    preferredEraserTool = preferredEraserTool,
                    onSelectPreferredEraser = { preferredEraserTool = it },
                    selectedColorHex = selectedColorHex,
                    onSelectColorHex = { selectedColorHex = it },
                    strokeWidth = strokeWidth,
                    onStrokeWidthChange = { strokeWidth = it },
                    eraserSize = eraserSize,
                    onEraserSizeChange = { eraserSize = it },
                    canUndo = undoStack.isNotEmpty(),
                    onUndo = { undo() },
                    canRedo = redoStack.isNotEmpty(),
                    onRedo = { redo() },
                    onClearPage = {
                        if (strokes.isNotEmpty()) {
                            pushUndoSnapshot()
                            persistStrokesToRoom(emptyList())
                            selectedStrokeIds = emptySet()
                        }
                    },
                    toolbarConfig = toolbarConfig,
                    onUpdateToolbarConfig = {
                        toolbarConfig = it
                        overlayStore.saveToolbarConfig(it)
                    },
                    onOpenCustomColorDialog = { showColorPickerDialog = true },
                    onImportPhotoClick = {
                        scope.launch {
                            delay(80)
                            canvasPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    },
                    onImportPdfClick = {
                        scope.launch {
                            delay(80)
                            canvasPdfPicker.launch(arrayOf("application/pdf"))
                        }
                    },
                    smartMode = smartMode,
                    onSelectSmartMode = { mode ->
                        smartMode = mode
                        if (mode != CanvasSmartMode.WRITE_TO_TEXT) {
                            liveAutoRecognized = null
                            htrFailedHint = false
                        }
                    },
                    paperStyle = paperStyle,
                    onSelectPaperStyle = { ps ->
                        paperStyle = ps
                        scope.launch {
                            note?.let { n ->
                                notesRepository.saveNoteEdits(n.id, n.title, notesRepository.getDecryptedContent(n), paperStyle = ps.key)
                            }
                        }
                    },
                    paperTheme = paperTheme,
                    onSelectPaperTheme = { applyPaperTheme(it) },
                    showRuler = showRuler,
                    onToggleRuler = { showRuler = !showRuler },
                    pageHeightScale = pageHeightScale,
                    onExtendPage = { extendCurrentPage() },
                    showShapesInBar = true,
                    isTabletLayout = isTabletOrWide,
                    isAutoHidden = isDrawingUiHidden,
                    eraseHighlighterOnly = eraseHighlighterOnly,
                    onToggleEraseHighlighterOnly = { eraseHighlighterOnly = !eraseHighlighterOnly },
                    eraseObjects = eraseObjects,
                    onToggleEraseObjects = { eraseObjects = !eraseObjects }
                )
            }

            // Overlay Popovers & Phone Bottom Tool Dock anchored inside Canvas Box
            Column(
                modifier = Modifier
                    .align(if (isTabletOrWide) Alignment.BottomStart else Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = if (isTabletOrWide) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = selectedTextBoxId != null) {
                    val selTxt = currentTextBoxes.firstOrNull { it.id == selectedTextBoxId }
                    if (selTxt != null) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            tonalElevation = 2.dp,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Drag text box",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                                TextButton(onClick = {
                                    pendingTextDraft = CanvasTextBoxDraft(
                                        existingId = selTxt.id,
                                        xNorm = selTxt.xNorm,
                                        yNorm = selTxt.yNorm,
                                        widthNorm = selTxt.widthNorm,
                                        text = selTxt.text,
                                        colorHex = selTxt.colorHex,
                                        fontSizeSp = selTxt.fontSizeSp,
                                        isBold = selTxt.isBold
                                    )
                                }) {
                                    Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit")
                                }
                                IconButton(onClick = {
                                    pushUndoSnapshot()
                                    updatePageOverlays(currentPage) { ov ->
                                        ov.copy(textBoxes = ov.textBoxes.filterNot { it.id == selTxt.id })
                                    }
                                    selectedTextBoxId = null
                                }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Text Box", tint = MaterialTheme.colorScheme.error)
                                }
                                IconButton(onClick = { selectedTextBoxId = null }) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Done editing text box")
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = selectedStrokeIds.isNotEmpty() || selectedImageIds.isNotEmpty() || selectedTextBoxIds.isNotEmpty()) {
                    val totalSelCount = selectedStrokeIds.size + selectedImageIds.size + selectedTextBoxIds.size
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 2.dp,
                        shadowElevation = 2.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "$totalSelCount selected",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            if (selectedStrokeIds.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val chosen = strokes.filter { it.id in selectedStrokeIds }
                                        if (chosen.isNotEmpty()) {
                                            isProcessingHtr = true
                                            scope.launch {
                                                val text = recognizeHandwriting(chosen)
                                                isProcessingHtr = false
                                                recognizedTargetStrokeIds = selectedStrokeIds
                                                recognizedTextPreview = text.ifBlank { "No recognizable text in selection." }
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("drawing_lasso_to_text")
                                ) { Icon(Icons.Rounded.TextFields, contentDescription = "Convert selection to Text") }
                            }
                            IconButton(onClick = {
                                pushUndoSnapshot()
                                copiedStrokes = strokes.filter { it.id in selectedStrokeIds }.map { st ->
                                    st.copy(
                                        id = UUID.randomUUID().toString(),
                                        points = st.points.map { StrokePoint((it.x + 0.04f).coerceIn(0f, 1f), (it.y + 0.04f).coerceIn(0f, pageHeightScale), it.pressure) }
                                    )
                                }
                                if (copiedStrokes.isNotEmpty()) {
                                    persistStrokesToRoom(strokes + copiedStrokes)
                                }
                                val clonedImgs = currentImages.filter { it.id in selectedImageIds }.map { im ->
                                    im.copy(
                                        id = UUID.randomUUID().toString(),
                                        xNorm = (im.xNorm + 0.04f).coerceIn(0f, 1f - im.widthNorm),
                                        yNorm = (im.yNorm + 0.04f).coerceIn(0f, max(0f, pageHeightScale - im.heightNorm))
                                    )
                                }
                                val clonedTxts = currentTextBoxes.filter { it.id in selectedTextBoxIds }.map { tb ->
                                    tb.copy(
                                        id = UUID.randomUUID().toString(),
                                        xNorm = (tb.xNorm + 0.04f).coerceIn(0f, 1f - tb.widthNorm),
                                        yNorm = (tb.yNorm + 0.04f).coerceIn(0f, max(0f, pageHeightScale - 0.06f))
                                    )
                                }
                                if (clonedImgs.isNotEmpty() || clonedTxts.isNotEmpty()) {
                                    updatePageOverlays(currentPage) { ov ->
                                        ov.copy(images = ov.images + clonedImgs, textBoxes = ov.textBoxes + clonedTxts)
                                    }
                                }
                                selectedStrokeIds = copiedStrokes.map { it.id }.toSet()
                                selectedImageIds = clonedImgs.map { it.id }.toSet()
                                selectedTextBoxIds = clonedTxts.map { it.id }.toSet()
                            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate Selection") }
                            IconButton(onClick = {
                                pushUndoSnapshot()
                                if (selectedStrokeIds.isNotEmpty()) {
                                    persistStrokesToRoom(strokes.filterNot { it.id in selectedStrokeIds })
                                }
                                if (selectedImageIds.isNotEmpty() || selectedTextBoxIds.isNotEmpty()) {
                                    updatePageOverlays(currentPage) { ov ->
                                        ov.copy(
                                            images = ov.images.filterNot { it.id in selectedImageIds },
                                            textBoxes = ov.textBoxes.filterNot { it.id in selectedTextBoxIds }
                                        )
                                    }
                                }
                                selectedStrokeIds = emptySet()
                                selectedImageIds = emptySet()
                                selectedTextBoxIds = emptySet()
                            }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Selection", tint = MaterialTheme.colorScheme.error) }
                            IconButton(onClick = {
                                selectedStrokeIds = emptySet()
                                selectedImageIds = emptySet()
                                selectedTextBoxIds = emptySet()
                            }) {
                                Icon(Icons.Rounded.Check, contentDescription = "Done editing selection")
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = !isFocusMode && showEraserMenu) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 3.dp,
                        shadowElevation = 3.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp).widthIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(
                                    selected = activeTool == DrawTool.ERASER_PARTIAL,
                                    onClick = {
                                        preferredEraserTool = DrawTool.ERASER_PARTIAL
                                        activeTool = DrawTool.ERASER_PARTIAL
                                    },
                                    label = { Text("Partial") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                FilterChip(
                                    selected = activeTool == DrawTool.ERASER_STROKE,
                                    onClick = {
                                        preferredEraserTool = DrawTool.ERASER_STROKE
                                        activeTool = DrawTool.ERASER_STROKE
                                    },
                                    label = { Text("Stroke") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                TextButton(
                                    onClick = {
                                        if (strokes.isNotEmpty() || currentImages.isNotEmpty() || currentTextBoxes.isNotEmpty()) {
                                            pushUndoSnapshot()
                                            persistStrokesToRoom(emptyList())
                                            updatePageOverlays(currentPage) { CanvasPageOverlays() }
                                            selectedStrokeIds = emptySet()
                                            selectedImageId = null
                                            selectedImageIds = emptySet()
                                            selectedTextBoxId = null
                                            selectedTextBoxIds = emptySet()
                                        }
                                        showEraserMenu = false
                                    }
                                ) { Text("Clear Page", color = MaterialTheme.colorScheme.error) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Size", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = eraserSize,
                                    onValueChange = { eraserSize = it },
                                    valueRange = 6f..32f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = eraseHighlighterOnly,
                                    onClick = { eraseHighlighterOnly = !eraseHighlighterOnly },
                                    label = { Text("Highlighter only", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                FilterChip(
                                    selected = eraseObjects,
                                    onClick = { eraseObjects = !eraseObjects },
                                    label = { Text("Erase photos/text", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = !isFocusMode && showColorPopover) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 3.dp,
                        shadowElevation = 3.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp).widthIn(max = 340.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                INK_PALETTE.forEach { hex ->
                                    val col = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(col)
                                            .border(
                                                if (selectedColorHex == hex) 2.5.dp else 1.dp,
                                                if (selectedColorHex == hex) MaterialTheme.colorScheme.primary else Color.Gray,
                                                CircleShape
                                            )
                                            .clickable { selectedColorHex = hex }
                                    )
                                }
                                IconButton(onClick = { showColorPopover = false; showColorPickerDialog = true }) {
                                    Icon(Icons.Rounded.Palette, contentDescription = "Custom Color")
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Width", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = strokeWidth,
                                    onValueChange = { strokeWidth = it },
                                    valueRange = 2f..28f,
                                    modifier = Modifier.weight(1f)
                                )
                                Text("${strokeWidth.toInt()}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // Bottom Tool Dock on Portrait Phones only (auto-hides while drawing!)
                if (!isFocusMode && !isTabletOrWide && !isDrawingUiHidden) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        tonalElevation = 1.dp,
                        shadowElevation = 1.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PinnedToolButton(
                                selected = activeTool == DrawTool.PEN,
                                onClick = {
                                    selectDrawingTool(DrawTool.PEN)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_pen"
                            ) { Icon(Icons.Rounded.Edit, contentDescription = "Pen") }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.PENCIL,
                                onClick = {
                                    selectDrawingTool(DrawTool.PENCIL)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_pencil"
                            ) { Icon(Icons.Rounded.Create, contentDescription = "Pencil") }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.HIGHLIGHTER,
                                onClick = {
                                    selectDrawingTool(DrawTool.HIGHLIGHTER)
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_highlighter"
                            ) { Icon(Icons.Rounded.Highlight, contentDescription = "Highlighter") }

                            PinnedToolButton(
                                selected = isEraserActive,
                                onClick = {
                                    if (isEraserActive) showEraserMenu = !showEraserMenu
                                    else {
                                        activeTool = preferredEraserTool
                                        showEraserMenu = false
                                    }
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_eraser"
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_eraser),
                                    contentDescription = "Eraser",
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            PinnedToolButton(
                                selected = activeTool == DrawTool.LASSO,
                                onClick = {
                                    activeTool = DrawTool.LASSO
                                    showEraserMenu = false
                                    showColorPopover = false
                                },
                                testTag = "draw_tool_lasso"
                            ) { Icon(Icons.Rounded.Gesture, contentDescription = "Select / Lasso") }

                            val activeColor = runCatching { Color(android.graphics.Color.parseColor(selectedColorHex)) }.getOrDefault(Color.Black)
                            IconButton(
                                onClick = {
                                    showColorPopover = !showColorPopover
                                    showEraserMenu = false
                                },
                                modifier = Modifier.testTag("draw_color_size")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(activeColor)
                                        .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                            }

                            PinnedToolButton(
                                selected = activeTool !in listOf(
                                    DrawTool.PEN, DrawTool.PENCIL, DrawTool.HIGHLIGHTER,
                                    DrawTool.ERASER_PARTIAL, DrawTool.ERASER_STROKE, DrawTool.LASSO
                                ),
                                onClick = {
                                    showEraserMenu = false
                                    showColorPopover = false
                                    showMoreToolsSheet = true
                                },
                                testTag = "draw_more_tools"
                            ) { Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Shapes & Canvas Tools") }
                        }
                    }
                }
            }
        }
        }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (!isFocusMode && !isTabletOrWide) 76.dp else 12.dp)
        )
    }

    // Secondary Tools, Shapes & Waves & Paper Sheet
    if (showMoreToolsSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreToolsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Drawing, Text, Import & Shapes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

                Text("Insert Media & Text", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            showMoreToolsSheet = false
                            activeTool = DrawTool.TEXT_BOX
                            scope.launch { snackbarHostState.showSnackbar("Tap anywhere on canvas to place Text Box") }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Title, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Text Box")
                    }
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                showMoreToolsSheet = false
                                delay(80)
                                canvasPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Photo")
                    }
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                showMoreToolsSheet = false
                                delay(80)
                                canvasPdfPicker.launch(arrayOf("application/pdf"))
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PDF")
                    }
                }

                Text("Brushes & Navigation", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val navTools = listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER, DrawTool.TEXT_BOX, DrawTool.LASSO, DrawTool.PAN)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    navTools.forEach { tool ->
                        val selected = activeTool == tool
                        FilterChip(
                            selected = selected,
                            onClick = { selectDrawingTool(tool); showMoreToolsSheet = false },
                            label = { Text(tool.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Text("Shapes & Waves", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val allShapes = remember { DrawTool.entries.filter { isDirectShapeTool(it) } }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allShapes.chunked(4).forEach { rowShapes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowShapes.forEach { shapeTool ->
                                val selected = activeTool == shapeTool
                                Surface(
                                    onClick = {
                                        selectDrawingTool(shapeTool)
                                        showMoreToolsSheet = false
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(
                                        if (selected) 1.dp else 0.5.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        MiniShapePreviewIcon(
                                            tool = shapeTool,
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Text(
                                            shapeTool.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            repeat(4 - rowShapes.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Hold to Snap Shape", style = MaterialTheme.typography.titleSmall)
                        Text("In Normal mode, pause briefly after drawing to snap cleanly", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = holdToSnapShape, onCheckedChange = { holdToSnapShape = it })
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Ruler Guide", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(checked = showRuler, onCheckedChange = { showRuler = it })
                }

                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

                Text("Paper Style & Theme", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaperStyle.entries.forEach { ps ->
                        FilterChip(
                            selected = paperStyle == ps,
                            onClick = {
                                paperStyle = ps
                                scope.launch {
                                    note?.let { n ->
                                        notesRepository.saveNoteEdits(n.id, n.title, notesRepository.getDecryptedContent(n), paperStyle = ps.key)
                                    }
                                }
                            },
                            label = { Text(ps.labelEn) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    CanvasPaperTheme.entries.forEach { th ->
                        FilterChip(
                            selected = paperTheme == th,
                            onClick = { applyPaperTheme(th) },
                            label = { Text(th.label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { switchToPage(currentPage - 1) }, enabled = currentPage > 0) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous Page")
                        }
                        Text("Page ${currentPage + 1}/$totalPages", style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { switchToPage(currentPage + 1) }, enabled = currentPage < totalPages - 1) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next Page")
                        }
                        IconButton(onClick = {
                            showMoreToolsSheet = false
                            addNewPage()
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = "Add New Page")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            val nz = (zoomScale - 0.25f).coerceAtLeast(0.6f)
                            zoomScale = nz
                            panOffset = clampPanOffset(panOffset, nz, pageHeightScale)
                        }) { Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom Out") }
                        TextButton(onClick = { zoomScale = 1f; panOffset = Offset.Zero }) {
                            Text("${(zoomScale * 100).toInt()}%")
                        }
                        IconButton(onClick = {
                            val nz = (zoomScale + 0.25f).coerceAtMost(3.5f)
                            zoomScale = nz
                            panOffset = clampPanOffset(panOffset, nz, pageHeightScale)
                        }) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom In")
                        }
                    }
                }

                FilledTonalButton(
                    onClick = {
                        showMoreToolsSheet = false
                        extendCurrentPage()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Extend Page Downward (${(pageHeightScale * 100).toInt()}% height)")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // View / Edit Converted Note Text Sheet
    if (showNoteTextSheet) {
        ModalBottomSheet(onDismissRequest = { showNoteTextSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Converted Note Text", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = noteTextDraft,
                    onValueChange = { noteTextDraft = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 280.dp),
                    placeholder = { Text("Converted handwriting will appear here") }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showNoteTextSheet = false }) { Text("Close") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        scope.launch {
                            note?.let { n ->
                                notesRepository.saveNoteEdits(n.id, n.title, noteTextDraft)
                            }
                            showNoteTextSheet = false
                            snackbarHostState.showSnackbar("Note text saved.")
                        }
                    }) { Text("Save Text") }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showColorPickerDialog) {
        val initHsv = remember(selectedColorHex) {
            FloatArray(3).also { arr ->
                val c = runCatching { android.graphics.Color.parseColor(selectedColorHex) }.getOrDefault(android.graphics.Color.BLACK)
                android.graphics.Color.colorToHSV(c, arr)
            }
        }
        var hue by remember(showColorPickerDialog) { mutableFloatStateOf(initHsv[0]) }
        var sat by remember(showColorPickerDialog) { mutableFloatStateOf(initHsv[1]) }
        var brightness by remember(showColorPickerDialog) { mutableFloatStateOf(initHsv[2]) }
        var customHex by remember(showColorPickerDialog) { mutableStateOf(selectedColorHex) }

        fun syncFromHsv() {
            val rgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, brightness))
            customHex = String.format("#%06X", 0xFFFFFF and rgb)
        }

        val quickSwatches = remember {
            listOf(
                "#161C24", "#475569", "#94A3B8", "#FFFFFF",
                "#DC2626", "#EA580C", "#D97706", "#CA8A04",
                "#16A34A", "#0D9488", "#0284C7", "#2563EB",
                "#4F46E5", "#7C3AED", "#DB2777", "#BE123C"
            )
        }

        AlertDialog(
            onDismissRequest = { showColorPickerDialog = false },
            title = { Text("Pick Ink Color") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 1. Visual Saturation / Brightness Box (2D interactive touch!)
                    val pureHueColor = remember(hue) {
                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val first = awaitPointerEvent()
                                        val down = first.changes.firstOrNull { it.pressed } ?: continue
                                        fun updateAt(pos: Offset) {
                                            sat = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            brightness = (1f - (pos.y / size.height.toFloat())).coerceIn(0f, 1f)
                                            syncFromHsv()
                                        }
                                        updateAt(down.position)
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) break
                                            updateAt(ch.position)
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                    ) {
                        drawRect(
                            brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor))
                        )
                        drawRect(
                            brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                        )
                        val cx = sat * size.width
                        val cy = (1f - brightness) * size.height
                        drawCircle(Color.White, radius = 11f, center = Offset(cx, cy), style = Stroke(width = 3.5f))
                        drawCircle(Color.Black, radius = 7.5f, center = Offset(cx, cy), style = Stroke(width = 1.5f))
                    }

                    // 2. Interactive Rainbow Hue Bar
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(13.dp))
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val first = awaitPointerEvent()
                                        val down = first.changes.firstOrNull { it.pressed } ?: continue
                                        fun updateHue(pos: Offset) {
                                            hue = ((pos.x / size.width.toFloat()).coerceIn(0f, 1f)) * 360f
                                            syncFromHsv()
                                        }
                                        updateHue(down.position)
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) break
                                            updateHue(ch.position)
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                    ) {
                        val rainbow = listOf(
                            Color.Red, Color.Yellow, Color.Green,
                            Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                        )
                        drawRect(brush = Brush.horizontalGradient(rainbow))
                        val hx = (hue / 360f).coerceIn(0f, 1f) * size.width
                        drawCircle(Color.White, radius = 11f, center = Offset(hx, size.height / 2f), style = Stroke(width = 3f))
                    }

                    // 3. Quick Rich Swatch Palette
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickSwatches.chunked(8).forEach { rowHex ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                rowHex.forEach { hex ->
                                    val c = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
                                    val isSel = customHex.equals(hex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(
                                                if (isSel) 2.5.dp else 1.dp,
                                                if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                                CircleShape
                                            )
                                            .clickable {
                                                customHex = hex
                                                val parsed = runCatching { android.graphics.Color.parseColor(hex) }.getOrNull()
                                                if (parsed != null) {
                                                    val arr = FloatArray(3)
                                                    android.graphics.Color.colorToHSV(parsed, arr)
                                                    hue = arr[0]; sat = arr[1]; brightness = arr[2]
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }

                    // 4. Live Preview + Hex Input synced both ways
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val previewColor = runCatching { Color(android.graphics.Color.parseColor(customHex)) }
                            .getOrDefault(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, brightness))))
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(previewColor)
                                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        )
                        OutlinedTextField(
                            value = customHex,
                            onValueChange = { typed ->
                                customHex = typed
                                val parsed = runCatching { android.graphics.Color.parseColor(typed) }.getOrNull()
                                if (parsed != null) {
                                    val arr = FloatArray(3)
                                    android.graphics.Color.colorToHSV(parsed, arr)
                                    hue = arr[0]; sat = arr[1]; brightness = arr[2]
                                }
                            },
                            label = { Text("Hex") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (runCatching { android.graphics.Color.parseColor(customHex) }.isSuccess) {
                        selectedColorHex = customHex
                    } else {
                        syncFromHsv()
                        selectedColorHex = customHex
                    }
                    showColorPickerDialog = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showColorPickerDialog = false }) { Text("Cancel") } }
        )
    }

    recognizedTextPreview?.let { text ->
        AlertDialog(
            onDismissRequest = { recognizedTextPreview = null },
            title = { Text("Handwriting to Text") },
            text = { Text(text) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recognizedTargetStrokeIds.isNotEmpty()) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                appendConvertedTextToNote(text, removeIds = recognizedTargetStrokeIds)
                                recognizedTextPreview = null
                                showNoteTextSheet = true
                                snackbarHostState.showSnackbar("Replaced handwriting with note text.")
                            }
                        }) { Text("Replace Ink") }
                    }
                    Button(onClick = {
                        scope.launch {
                            appendConvertedTextToNote(text)
                            recognizedTextPreview = null
                            showNoteTextSheet = true
                            snackbarHostState.showSnackbar("Text inserted into note.")
                        }
                    }) { Text("Insert") }
                }
            },
            dismissButton = { TextButton(onClick = { recognizedTextPreview = null }) { Text("Close") } }
        )
    }

    if (showImportChooserDialog) {
        AlertDialog(
            onDismissRequest = { showImportChooserDialog = false },
            title = { Text("Import onto Canvas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Pick a photo or PDF page, crop it cleanly, then draw or annotate right over it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                showImportChooserDialog = false
                                delay(80)
                                canvasPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Image, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Import Photo & Crop")
                    }
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                showImportChooserDialog = false
                                delay(80)
                                canvasPdfPicker.launch(arrayOf("application/pdf"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Import PDF Page & Crop")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportChooserDialog = false }) { Text("Cancel") }
            }
        )
    }

    pendingPdfImportFile?.let { (pdfFile, pageCount) ->
        AlertDialog(
            onDismissRequest = {
                pendingPdfImportFile = null
                pdfFile.delete()
            },
            title = { Text("Select PDF Page ($pageCount pages)") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (0 until pageCount).forEach { pIdx ->
                        FilledTonalButton(
                            onClick = {
                                pendingPdfImportFile = null
                                scope.launch {
                                    val bmp = PdfToolkitManager.renderPageBitmap(pdfFile, pIdx, 1400)
                                    pdfFile.delete()
                                    if (bmp != null) {
                                        pendingCropBitmap = bmp
                                    } else {
                                        snackbarHostState.showSnackbar("Failed to render page ${pIdx + 1}.")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Description, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Page ${pIdx + 1}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPdfImportFile = null
                    pdfFile.delete()
                }) { Text("Cancel") }
            }
        )
    }


    pendingCropBitmap?.let { bmp ->
        ImageCropDialog(
            sourceBitmap = bmp,
            title = "Crop PDF Page for Canvas",
            confirmLabel = "Crop & Place",
            onConfirm = { cropped ->
                pendingCropBitmap = null
                insertBitmapOntoCanvas(cropped)
            },
            onDismiss = { pendingCropBitmap = null }
        )
    }

    pendingRecropImage?.let { img ->
        ImageCropDialog(
            sourceFile = File(img.localPath),
            title = "Re-Crop Canvas Image",
            confirmLabel = "Apply Crop",
            onConfirm = { cropped ->
                pendingRecropImage = null
                insertBitmapOntoCanvas(cropped, replaceImage = img)
            },
            onDismiss = { pendingRecropImage = null }
        )
    }

    pendingTextDraft?.let { draft ->
        var textInput by remember(draft) { mutableStateOf(draft.text) }
        var colorHex by remember(draft) { mutableStateOf(draft.colorHex) }
        var sizeSp by remember(draft) { mutableFloatStateOf(draft.fontSizeSp) }
        var boldState by remember(draft) { mutableStateOf(draft.isBold) }

        AlertDialog(
            onDismissRequest = { pendingTextDraft = null },
            title = { Text(if (draft.existingId != null) "Edit Canvas Text" else "Type Text on Canvas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        label = { Text("Text") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        INK_PALETTE.forEach { hex ->
                            val c = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        if (colorHex == hex) 2.5.dp else 1.dp,
                                        if (colorHex == hex) MaterialTheme.colorScheme.primary else Color.Gray,
                                        CircleShape
                                    )
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${sizeSp.toInt()}sp", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = sizeSp,
                            onValueChange = { sizeSp = it },
                            valueRange = 12f..34f,
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = boldState,
                            onClick = { boldState = !boldState },
                            label = { Text("Bold") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = textInput.isNotBlank(),
                    onClick = {
                        val clean = textInput.trim()
                        val box = CanvasTextBox(
                            id = draft.existingId ?: UUID.randomUUID().toString(),
                            pageIndex = currentPage,
                            xNorm = draft.xNorm,
                            yNorm = draft.yNorm,
                            widthNorm = draft.widthNorm,
                            text = clean,
                            colorHex = colorHex,
                            fontSizeSp = sizeSp,
                            isBold = boldState
                        )
                        updatePageOverlays(currentPage) { ov ->
                            val nextList = if (draft.existingId != null) {
                                ov.textBoxes.map { if (it.id == draft.existingId) box else it }
                            } else {
                                ov.textBoxes + box
                            }
                            ov.copy(textBoxes = nextList)
                        }
                        selectedTextBoxId = box.id
                        selectedImageId = null
                        selectedStrokeIds = emptySet()
                        pendingTextDraft = null
                    }
                ) { Text(if (draft.existingId != null) "Update" else "Place") }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextDraft = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PinnedToolButton(
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = Modifier.testTag(testTag)
    ) {
        content()
    }
}

@Composable
private fun LiveDrawingOverlayCanvas(
    liveState: LiveInkOverlayState,
    activeTool: DrawTool,
    selectedColorHex: String,
    strokeWidth: Float,
    eraserSize: Float,
    metrics: PageViewportMetrics,
    zoomScale: Float,
    panOffset: Offset
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val pts = liveState.activePoints
        val eraserCur = liveState.eraserCursorNorm
        val lasso = liveState.lassoPolygon
        if (pts.isEmpty() && eraserCur == null && lasso.size < 2) return@Canvas

        val isEraserActive = activeTool == DrawTool.ERASER_PARTIAL || activeTool == DrawTool.ERASER_STROKE
        withTransform({
            translate(panOffset.x, panOffset.y)
            scale(zoomScale, zoomScale, pivot = Offset.Zero)
        }) {
            if (pts.isNotEmpty() && !isEraserActive && activeTool != DrawTool.LASSO && activeTool != DrawTool.PAN && activeTool != DrawTool.TEXT_BOX) {
                val previewPts = if (isDirectShapeTool(activeTool) && pts.size >= 2) {
                    buildShapePointsForTool(activeTool, pts.first(), pts.last())
                } else {
                    pts
                }
                drawLiveStroke(
                    CanvasStroke(
                        tool = activeTool,
                        colorHex = selectedColorHex,
                        strokeWidth = when (activeTool) {
                            DrawTool.HIGHLIGHTER -> strokeWidth * 2.4f
                            DrawTool.BRUSH -> strokeWidth * 1.5f
                            DrawTool.PENCIL -> strokeWidth * 0.8f
                            else -> strokeWidth
                        },
                        alpha = when (activeTool) {
                            DrawTool.HIGHLIGHTER -> 0.35f
                            DrawTool.PENCIL -> 0.78f
                            else -> 1f
                        },
                        points = previewPts
                    ),
                    originX = metrics.originX,
                    pageWidthPx = metrics.pageWidthPx,
                    basePageHeightPx = metrics.basePageHeightPx
                )
            }

            eraserCur?.let { cur ->
                val radiusNorm = if (activeTool == DrawTool.ERASER_STROKE) {
                    (eraserSize / 420f).coerceIn(0.02f, 0.08f)
                } else {
                    (eraserSize / 280f).coerceIn(0.015f, 0.09f)
                }
                val centerPx = Offset(
                    metrics.originX + cur.x * metrics.pageWidthPx,
                    cur.y * metrics.basePageHeightPx
                )
                val radiusPx = radiusNorm * metrics.pageWidthPx
                drawCircle(color = Color(0x33D94E34), radius = radiusPx, center = centerPx)
                drawCircle(color = Color(0xFFD94E34), radius = radiusPx, center = centerPx, style = Stroke(width = 2.5f))
            }

            if (lasso.size >= 2) {
                val p = Path()
                p.moveTo(
                    metrics.originX + lasso[0].x * metrics.pageWidthPx,
                    lasso[0].y * metrics.basePageHeightPx
                )
                for (i in 1 until lasso.size) {
                    p.lineTo(
                        metrics.originX + lasso[i].x * metrics.pageWidthPx,
                        lasso[i].y * metrics.basePageHeightPx
                    )
                }
                drawPath(
                    p,
                    color = Color(0xFF1B3B5A),
                    style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                )
            }
        }
    }
}

@Composable
private fun MiniShapePreviewIcon(
    tool: DrawTool,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val pts = remember(tool) {
        when (tool) {
            DrawTool.LINE -> listOf(StrokePoint(0.16f, 0.80f), StrokePoint(0.84f, 0.20f))
            DrawTool.ARROW -> {
                val ax = 0.16f; val ay = 0.80f
                val bx = 0.84f; val by = 0.20f
                listOf(
                    StrokePoint(ax, ay),
                    StrokePoint(bx, by),
                    StrokePoint(0.50f, 0.22f),
                    StrokePoint(bx, by),
                    StrokePoint(0.82f, 0.54f)
                )
            }
            DrawTool.DOUBLE_ARROW -> {
                val ax = 0.14f; val ay = 0.50f
                val bx = 0.86f; val by = 0.50f
                listOf(
                    StrokePoint(0.36f, 0.26f),
                    StrokePoint(ax, ay),
                    StrokePoint(0.36f, 0.74f),
                    StrokePoint(ax, ay),
                    StrokePoint(bx, by),
                    StrokePoint(0.64f, 0.26f),
                    StrokePoint(bx, by),
                    StrokePoint(0.64f, 0.74f)
                )
            }
            DrawTool.CIRCLE -> buildCirclePoints(StrokePoint(0.18f, 0.18f), StrokePoint(0.82f, 0.82f))
            DrawTool.OVAL -> buildCirclePoints(StrokePoint(0.08f, 0.28f), StrokePoint(0.92f, 0.72f))
            DrawTool.WAVE -> buildWavePoints(StrokePoint(0.10f, 0.28f), StrokePoint(0.90f, 0.72f), cycles = 2)
            DrawTool.ZIGZAG -> buildZigzagPoints(StrokePoint(0.10f, 0.26f), StrokePoint(0.90f, 0.74f), peaks = 5)
            else -> buildShapePointsForTool(tool, StrokePoint(0.15f, 0.16f), StrokePoint(0.85f, 0.84f))
        }
    }
    Canvas(modifier = modifier) {
        drawShapePreviewVector(tool = tool, pts = pts, tint = tint, strokeWidthPx = 3.5f)
    }
}

private fun DrawScope.drawPaperBackground(style: PaperStyle, theme: CanvasPaperTheme, metrics: PageViewportMetrics) {
    val lineColor = theme.ruleColor
    val left = metrics.originX
    val right = metrics.originX + metrics.pageWidthPx
    val totalH = metrics.totalPageHeightPx
    when (style) {
        PaperStyle.BLANK -> Unit
        PaperStyle.RULED -> {
            val step = (metrics.pageWidthPx * 0.058f).coerceIn(44f, 76f)
            var y = step
            while (y < totalH) {
                drawLine(lineColor, Offset(left, y), Offset(right, y), strokeWidth = 2.4f)
                y += step
            }
            val marginX = left + metrics.pageWidthPx * 0.09f
            drawLine(theme.marginColor, Offset(marginX, 0f), Offset(marginX, totalH), strokeWidth = 2.8f)
        }
        PaperStyle.GRID -> {
            val step = (metrics.pageWidthPx * 0.052f).coerceIn(40f, 68f)
            var x = left + step
            while (x < right) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, totalH), strokeWidth = 1.8f)
                x += step
            }
            var y = step
            while (y < totalH) {
                drawLine(lineColor, Offset(left, y), Offset(right, y), strokeWidth = 1.8f)
                y += step
            }
        }
        PaperStyle.DOTTED -> {
            val step = (metrics.pageWidthPx * 0.045f).coerceIn(36f, 60f)
            var y = step
            while (y < totalH) {
                var x = left + step
                while (x < right) {
                    drawCircle(theme.dotColor, radius = 3.2f, center = Offset(x, y))
                    x += step
                }
                y += step
            }
        }
    }
}

private fun DrawScope.drawSelectionHandlesOverlay(
    bounds: SelectionBounds,
    metrics: PageViewportMetrics,
    maxYNorm: Float
) {
    val accent = Color(0xFF1B3B5A)

    fun pxX(nx: Float) = metrics.originX + nx * metrics.pageWidthPx
    fun pxY(ny: Float) = ny * metrics.basePageHeightPx

    fun drawKnob(cx: Float, cy: Float) {
        drawCircle(color = Color.White, radius = 14f, center = Offset(cx, cy))
        drawCircle(color = accent, radius = 14f, center = Offset(cx, cy), style = Stroke(width = 4f))
    }

    if (bounds.isTwoPointLine && bounds.lineStart != null && bounds.lineEnd != null) {
        val a = Offset(pxX(bounds.lineStart.x), pxY(bounds.lineStart.y))
        val b = Offset(pxX(bounds.lineEnd.x), pxY(bounds.lineEnd.y))
        drawLine(
            color = accent.copy(alpha = 0.6f),
            start = a,
            end = b,
            strokeWidth = 3f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        )
        drawKnob(a.x, a.y)
        drawKnob(b.x, b.y)
        return
    }

    val padX = max(0.014f, 12f / metrics.pageWidthPx)
    val padY = max(0.014f, 12f / metrics.basePageHeightPx)
    val l = pxX((bounds.minX - padX).coerceAtLeast(0f))
    val r = pxX((bounds.maxX + padX).coerceAtMost(1f))
    val t = pxY((bounds.minY - padY).coerceAtLeast(0f))
    val b = pxY((bounds.maxY + padY).coerceAtMost(maxYNorm))
    val mx = (l + r) / 2f
    val my = (t + b) / 2f

    drawRect(
        color = accent,
        topLeft = Offset(l, t),
        size = Size(r - l, b - t),
        style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
    )

    // 4 Corner + 4 Edge Resize Handles
    drawKnob(l, t)
    drawKnob(r, t)
    drawKnob(r, b)
    drawKnob(l, b)
    drawKnob(mx, t)
    drawKnob(r, my)
    drawKnob(mx, b)
    drawKnob(l, my)
}
