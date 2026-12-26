package com.example.ui.pdf

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.local.NoteType
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.domain.ocr.OcrAndScannerManager
import com.example.domain.pdf.PdfAnnotationOverlay
import com.example.domain.pdf.PdfToolkitManager
import kotlinx.coroutines.launch
import java.io.File

enum class PdfAnnotTool(val label: String) {
    VIEW("View"),
    HIGHLIGHT("Highlight"),
    UNDERLINE("Underline"),
    STRIKE("Strike"),
    PEN("Pen"),
    TEXT_BOX("Text Box"),
    STICKY_NOTE("Sticky Note"),
    SIGNATURE("Signature")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    initialPdfPath: String?,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var currentPdfFile by remember { mutableStateOf(initialPdfPath?.let { File(it) }?.takeIf { it.exists() }) }
    var pageOrder by remember { mutableStateOf<List<Int>>(emptyList()) }
    var rotations by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    val overlays = remember { mutableStateListOf<PdfAnnotationOverlay>() }
    val renderedPages = remember { mutableStateMapOf<Int, Bitmap>() }

    var activeTool by remember { mutableStateOf(PdfAnnotTool.VIEW) }
    var zoomFactor by remember { mutableFloatStateOf(1f) }
    var selectedPageIdx by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var embeddedPdfText by remember { mutableStateOf("") }
    var ocrPreviewText by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    var pendingTextAnchor by remember { mutableStateOf<Pair<Int, PointF>?>(null) }
    var pendingTextType by remember { mutableStateOf("TEXT_BOX") }
    var showSplitDialog by remember { mutableStateOf(false) }

    suspend fun loadPdf(file: File) {
        isBusy = true
        currentPdfFile = file
        renderedPages.clear()
        overlays.clear()
        rotations = emptyMap()
        val count = PdfToolkitManager.getPageCount(file)
        pageOrder = (0 until count).toList()
        selectedPageIdx = 0
        embeddedPdfText = PdfToolkitManager.extractEmbeddedPdfText(file)
        for (i in 0 until minOf(count, 10)) {
            PdfToolkitManager.renderPageBitmap(file, i, 1000)?.let { renderedPages[i] = it }
        }
        isBusy = false
    }

    LaunchedEffect(initialPdfPath) {
        initialPdfPath?.let { File(it) }?.takeIf { it.exists() }?.let { loadPdf(it) }
    }

    val openPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val dest = File(context.cacheDir, "imported_pdf_${System.currentTimeMillis()}.pdf")
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    dest.outputStream().use { out -> inp.copyTo(out) }
                }
                if (dest.exists()) loadPdf(dest)
            }
        }
    }

    val mergePdfsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isBusy = true
                val sources = mutableListOf<File>()
                currentPdfFile?.let { sources.add(it) }
                uris.forEachIndexed { idx, uri ->
                    val f = File(context.cacheDir, "merge_src_${idx}_${System.currentTimeMillis()}.pdf")
                    context.contentResolver.openInputStream(uri)?.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                    if (f.exists()) sources.add(f)
                }
                val mergedOut = File(context.cacheDir, "ALINE_Merged_${System.currentTimeMillis()}.pdf")
                if (PdfToolkitManager.mergePdfs(sources, mergedOut)) {
                    loadPdf(mergedOut)
                    snackbarHostState.showSnackbar("PDFs merged into new copy.")
                }
                isBusy = false
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(currentPdfFile?.name ?: "PDF Reader & Annotator", maxLines = 1)
                        if (pageOrder.isNotEmpty()) {
                            Text("${pageOrder.size} pages • ${(zoomFactor * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("pdf_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { openPdfLauncher.launch(arrayOf("application/pdf")) }, modifier = Modifier.testTag("pdf_open")) {
                        Icon(Icons.Default.FileOpen, contentDescription = "Import PDF")
                    }
                    if (currentPdfFile != null) {
                        IconButton(onClick = { showSearchBar = !showSearchBar }) {
                            Icon(Icons.Default.Search, contentDescription = "Search inside PDF")
                        }
                        var toolsMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { toolsMenu = true }, modifier = Modifier.testTag("pdf_tools_menu")) {
                                Icon(Icons.Default.MoreVert, contentDescription = "PDF Tools")
                            }
                            DropdownMenu(expanded = toolsMenu, onDismissRequest = { toolsMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Save Edited PDF Copy") },
                                    leadingIcon = { Icon(Icons.Default.SaveAs, contentDescription = null) },
                                    onClick = {
                                        toolsMenu = false
                                        val src = currentPdfFile ?: return@DropdownMenuItem
                                        scope.launch {
                                            isBusy = true
                                            // NEVER overwrite original PDF — always write a new edited copy!
                                            val copyOut = File(context.cacheDir, "${src.nameWithoutExtension}_edited_${System.currentTimeMillis()}.pdf")
                                            val ok = PdfToolkitManager.saveEditedPdfCopy(src, copyOut, pageOrder, rotations, overlays)
                                            if (ok) {
                                                val note = notesRepository.createNote(title = copyOut.nameWithoutExtension, content = "Annotated PDF copy", noteType = NoteType.PDF)
                                                mediaRepository.saveLocalFileAttachment(note.id, copyOut, copyOut.name, "application/pdf", "PDF", embeddedPdfText)
                                                snackbarHostState.showSnackbar("Saved edited copy (original untouched).")
                                            }
                                            isBusy = false
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Merge Another PDF") },
                                    onClick = { toolsMenu = false; mergePdfsLauncher.launch(arrayOf("application/pdf")) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Split PDF Pages") },
                                    onClick = { toolsMenu = false; showSplitDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Current Page as PNG") },
                                    onClick = {
                                        toolsMenu = false
                                        val src = currentPdfFile ?: return@DropdownMenuItem
                                        val targetPage = pageOrder.getOrNull(selectedPageIdx) ?: 0
                                        scope.launch {
                                            val files = PdfToolkitManager.exportPagesAsImages(context, src, listOf(targetPage))
                                            files.firstOrNull()?.let { DocumentExportImportManager.shareFile(context, it, "image/png") }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Run Hindi/English OCR on Page") },
                                    onClick = {
                                        toolsMenu = false
                                        val origIdx = pageOrder.getOrNull(selectedPageIdx) ?: return@DropdownMenuItem
                                        val bmp = renderedPages[origIdx] ?: return@DropdownMenuItem
                                        scope.launch {
                                            isBusy = true
                                            val res = OcrAndScannerManager.recognizeText(bmp)
                                            ocrPreviewText = res.text.ifBlank { "No text recognized on this page." }
                                            isBusy = false
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share PDF") },
                                    onClick = {
                                        toolsMenu = false
                                        currentPdfFile?.let { DocumentExportImportManager.shareFile(context, it, "application/pdf") }
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (currentPdfFile != null) {
                Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PdfAnnotTool.entries.forEach { tool ->
                                FilterChip(
                                    selected = activeTool == tool,
                                    onClick = { activeTool = tool },
                                    label = { Text(tool.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { zoomFactor = (zoomFactor + 0.25f).coerceAtMost(2.5f) }) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom In")
                            }
                            IconButton(onClick = { zoomFactor = (zoomFactor - 0.25f).coerceAtLeast(0.75f) }) {
                                Icon(Icons.Default.ZoomOut, contentDescription = "Zoom Out")
                            }
                            OutlinedButton(
                                onClick = {
                                    val orig = pageOrder.getOrNull(selectedPageIdx) ?: return@OutlinedButton
                                    val curRot = rotations[orig] ?: 0
                                    rotations = rotations + (orig to (curRot + 90) % 360)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Rotate Page") }
                            OutlinedButton(
                                onClick = {
                                    if (selectedPageIdx > 0) {
                                        val mutable = pageOrder.toMutableList()
                                        val moved = mutable.removeAt(selectedPageIdx)
                                        mutable.add(selectedPageIdx - 1, moved)
                                        pageOrder = mutable
                                        selectedPageIdx--
                                    }
                                },
                                enabled = selectedPageIdx > 0,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Move ↑") }
                            OutlinedButton(
                                onClick = {
                                    if (pageOrder.size > 1 && selectedPageIdx in pageOrder.indices) {
                                        val mutable = pageOrder.toMutableList()
                                        mutable.removeAt(selectedPageIdx)
                                        pageOrder = mutable
                                        selectedPageIdx = selectedPageIdx.coerceAtMost(pageOrder.lastIndex)
                                    }
                                },
                                enabled = pageOrder.size > 1,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Remove Page") }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            if (showSearchBar) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search text in PDF...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    val matches = remember(searchQuery, embeddedPdfText) {
                        if (searchQuery.isBlank()) 0 else Regex(Regex.escape(searchQuery), RegexOption.IGNORE_CASE).findAll(embeddedPdfText).count()
                    }
                    Text("$matches hits", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (currentPdfFile == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Import a PDF to read, annotate, search, merge, split, or OCR.", style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { openPdfLauncher.launch(arrayOf("application/pdf")) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Choose PDF File")
                        }
                    }
                }
            } else {
                // Page thumbnails strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(pageOrder) { displayIdx, origIdx ->
                        val bmp = renderedPages[origIdx]
                        val isSel = displayIdx == selectedPageIdx
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(if (isSel) 2.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable {
                                selectedPageIdx = displayIdx
                                scope.launch { listState.animateScrollToItem(displayIdx) }
                            }
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(4.dp)) {
                                if (bmp != null) {
                                    Image(bmp.asImageBitmap(), contentDescription = "Thumbnail ${displayIdx + 1}", modifier = Modifier.size(44.dp, 58.dp), contentScale = ContentScale.Crop)
                                } else {
                                    Box(Modifier.size(44.dp, 58.dp).background(MaterialTheme.colorScheme.surfaceVariant))
                                }
                                Text("P${displayIdx + 1}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // Vertical PDF pages canvas
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    itemsIndexed(pageOrder) { displayIdx, origIdx ->
                        LaunchedEffect(origIdx) {
                            if (renderedPages[origIdx] == null) {
                                currentPdfFile?.let { f ->
                                    PdfToolkitManager.renderPageBitmap(f, origIdx, 1100)?.let { renderedPages[origIdx] = it }
                                }
                            }
                        }

                        val pageBmp = renderedPages[origIdx]
                        val rotDeg = rotations[origIdx] ?: 0
                        var pageBoxSize by remember { mutableStateOf(IntSize(1, 1)) }
                        var livePoints by remember { mutableStateOf<List<PointF>>(emptyList()) }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPageIdx = displayIdx },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    "Page ${displayIdx + 1}" + if (rotDeg != 0) " (${rotDeg}°)" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((460 * zoomFactor).dp)
                                        .onSizeChanged { pageBoxSize = it }
                                        .pointerInput(activeTool, origIdx, pageBoxSize) {
                                            if (activeTool != PdfAnnotTool.VIEW) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
                                                        val w = pageBoxSize.width.coerceAtLeast(1).toFloat()
                                                        val h = pageBoxSize.height.coerceAtLeast(1).toFloat()
                                                        val normStart = PointF((down.position.x / w).coerceIn(0f, 1f), (down.position.y / h).coerceIn(0f, 1f))

                                                        if (activeTool == PdfAnnotTool.TEXT_BOX || activeTool == PdfAnnotTool.STICKY_NOTE) {
                                                            pendingTextType = activeTool.name
                                                            pendingTextAnchor = origIdx to normStart
                                                            down.consume()
                                                            continue
                                                        }

                                                        livePoints = listOf(normStart)
                                                        while (true) {
                                                            val ev = awaitPointerEvent()
                                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                            if (!ch.pressed) break
                                                            val pt = PointF((ch.position.x / w).coerceIn(0f, 1f), (ch.position.y / h).coerceIn(0f, 1f))
                                                            livePoints = livePoints + pt
                                                            ch.consume()
                                                        }
                                                        if (livePoints.size >= 2) {
                                                            val colorArgb = when (activeTool) {
                                                                PdfAnnotTool.HIGHLIGHT -> android.graphics.Color.YELLOW
                                                                PdfAnnotTool.UNDERLINE -> android.graphics.Color.BLUE
                                                                PdfAnnotTool.STRIKE -> android.graphics.Color.RED
                                                                PdfAnnotTool.SIGNATURE -> android.graphics.Color.rgb(27, 59, 90)
                                                                else -> android.graphics.Color.rgb(217, 78, 52)
                                                            }
                                                            overlays.add(
                                                                PdfAnnotationOverlay(
                                                                    pageIndex = origIdx,
                                                                    type = activeTool.name,
                                                                    colorArgb = colorArgb,
                                                                    strokeWidth = 6f,
                                                                    normPoints = livePoints
                                                                )
                                                            )
                                                        }
                                                        livePoints = emptyList()
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    if (pageBmp != null) {
                                        Image(
                                            bitmap = pageBmp.asImageBitmap(),
                                            contentDescription = "PDF Page ${displayIdx + 1}",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        overlays.filter { it.pageIndex == origIdx }.forEach { ov ->
                                            val c = Color(ov.colorArgb).copy(alpha = if (ov.type == "HIGHLIGHT") 0.35f else 1f)
                                            if (ov.type == "TEXT_BOX" || ov.type == "STICKY_NOTE") {
                                                val anchor = ov.normPoints.firstOrNull()
                                                if (anchor != null) {
                                                    drawCircle(
                                                        if (ov.type == "STICKY_NOTE") Color(0xFFFFD54F) else Color(0xFF1B3B5A),
                                                        radius = 18f,
                                                        center = Offset(anchor.x * size.width, anchor.y * size.height)
                                                    )
                                                }
                                            } else if (ov.normPoints.size >= 2) {
                                                val path = Path().apply {
                                                    moveTo(ov.normPoints[0].x * size.width, ov.normPoints[0].y * size.height)
                                                    for (i in 1 until ov.normPoints.size) {
                                                        lineTo(ov.normPoints[i].x * size.width, ov.normPoints[i].y * size.height)
                                                    }
                                                }
                                                drawPath(path, c, style = Stroke(width = if (ov.type == "HIGHLIGHT") 24f else 6f))
                                            }
                                        }
                                        if (livePoints.size >= 2) {
                                            val path = Path().apply {
                                                moveTo(livePoints[0].x * size.width, livePoints[0].y * size.height)
                                                for (i in 1 until livePoints.size) lineTo(livePoints[i].x * size.width, livePoints[i].y * size.height)
                                            }
                                            drawPath(path, Color(0xFFFF6B4A), style = Stroke(width = 8f))
                                        }
                                    }
                                }
                                // Show sticky notes / text annotations summary below page
                                val notesOnPage = overlays.filter { it.pageIndex == origIdx && it.text.isNotBlank() }
                                notesOnPage.forEach { noteOv ->
                                    Surface(
                                        color = if (noteOv.type == "STICKY_NOTE") Color(0xFFFFF3B0) else MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    ) {
                                        Text("${noteOv.type}: ${noteOv.text}", color = Color.Black, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingTextAnchor?.let { (pageIdx, pt) ->
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingTextAnchor = null },
            title = { Text(if (pendingTextType == "STICKY_NOTE") "Add Sticky Note" else "Add Text Box") },
            text = {
                OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("Annotation Text") })
            },
            confirmButton = {
                Button(onClick = {
                    if (input.isNotBlank()) {
                        overlays.add(
                            PdfAnnotationOverlay(
                                pageIndex = pageIdx,
                                type = pendingTextType,
                                colorArgb = android.graphics.Color.rgb(22, 28, 36),
                                normPoints = listOf(pt),
                                text = input
                            )
                        )
                    }
                    pendingTextAnchor = null
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { pendingTextAnchor = null }) { Text("Cancel") } }
        )
    }

    if (showSplitDialog && currentPdfFile != null) {
        var startStr by remember { mutableStateOf("1") }
        var endStr by remember { mutableStateOf("${pageOrder.size.coerceAtLeast(1)}") }
        AlertDialog(
            onDismissRequest = { showSplitDialog = false },
            title = { Text("Split PDF Range") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startStr, onValueChange = { startStr = it }, label = { Text("Start Page (1-based)") }, singleLine = true)
                    OutlinedTextField(value = endStr, onValueChange = { endStr = it }, label = { Text("End Page (1-based)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val src = currentPdfFile!!
                    val s = (startStr.toIntOrNull() ?: 1) - 1
                    val e = (endStr.toIntOrNull() ?: pageOrder.size) - 1
                    showSplitDialog = false
                    scope.launch {
                        val out = File(context.cacheDir, "${src.nameWithoutExtension}_split_${System.currentTimeMillis()}.pdf")
                        if (PdfToolkitManager.splitPdf(src, s, e, out)) {
                            loadPdf(out)
                            snackbarHostState.showSnackbar("Split PDF saved & loaded.")
                        }
                    }
                }) { Text("Split & Open") }
            },
            dismissButton = { TextButton(onClick = { showSplitDialog = false }) { Text("Cancel") } }
        )
    }

    ocrPreviewText?.let { text ->
        AlertDialog(
            onDismissRequest = { ocrPreviewText = null },
            title = { Text("PDF Page OCR (Hindi / English)") },
            text = { Text(text) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val n = notesRepository.createNote(title = "OCR from ${currentPdfFile?.nameWithoutExtension ?: "PDF"}", content = text)
                        ocrPreviewText = null
                        snackbarHostState.showSnackbar("Saved OCR text into note '${n.title}'.")
                    }
                }) { Text("Save as Note") }
            },
            dismissButton = { TextButton(onClick = { ocrPreviewText = null }) { Text("Close") } }
        )
    }
}
