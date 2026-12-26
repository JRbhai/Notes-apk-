package com.example.ui.scanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.NoteType
import com.example.data.local.OcrResultEntity
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import com.example.domain.ocr.BusinessCardContact
import com.example.domain.ocr.OcrAndScannerManager
import com.example.domain.ocr.ScanFilterMode
import com.example.domain.pdf.PdfToolkitManager
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.hypot

data class ScannedPageItem(
    val id: String = UUID.randomUUID().toString(),
    val originalPath: String,
    val displayPath: String,
    val corners: List<PointF>,
    val filterMode: ScanFilterMode = ScanFilterMode.SHADOW_REDUCED,
    val ocrText: String = "",
    val lowConfidenceLines: List<String> = emptyList(),
    val businessCard: BusinessCardContact? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerOcrScreen(
    targetNoteId: String?,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    onSavedToNote: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }

    var showCameraMode by remember { mutableStateOf(true) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    val pages = remember { mutableStateListOf<ScannedPageItem>() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var replacingIndex by remember { mutableStateOf<Int?>(null) }
    var adjustCornersMode by remember { mutableStateOf(false) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editableOcrText by remember { mutableStateOf("") }
    var editableCard by remember { mutableStateOf<BusinessCardContact?>(null) }
    var showCardDialog by remember { mutableStateOf(false) }

    val currentPage = pages.getOrNull(selectedIdx)

    LaunchedEffect(currentPage?.displayPath, currentPage?.id) {
        if (currentPage != null) {
            previewBitmap = OcrAndScannerManager.loadDownsampledBitmap(currentPage.displayPath, 1400)
            editableOcrText = currentPage.ocrText
            editableCard = currentPage.businessCard
        } else {
            previewBitmap = null
        }
    }

    fun addCapturedFile(file: File, replaceAt: Int? = null) {
        val rawBmp = OcrAndScannerManager.loadDownsampledBitmap(file.absolutePath, 1800) ?: return
        val detectedCorners = OcrAndScannerManager.detectDocumentCorners(rawBmp)
        val filtered = OcrAndScannerManager.applyScanFilter(rawBmp, ScanFilterMode.SHADOW_REDUCED)
        val workFile = File(context.cacheDir, "scan_proc_${System.currentTimeMillis()}.jpg")
        OcrAndScannerManager.saveBitmapJpeg(filtered, workFile)
        rawBmp.recycle()
        filtered.recycle()

        val item = ScannedPageItem(
            originalPath = file.absolutePath,
            displayPath = workFile.absolutePath,
            corners = detectedCorners
        )
        if (replaceAt != null && replaceAt in pages.indices) {
            pages[replaceAt] = item
            selectedIdx = replaceAt
        } else {
            pages.add(item)
            selectedIdx = pages.lastIndex
        }
        showCameraMode = false
    }

    val galleryMultiLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isBusy = true
                uris.forEachIndexed { idx, uri ->
                    val tmp = File(context.cacheDir, "scan_imp_${System.currentTimeMillis()}_$idx.jpg")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { out -> inp.copyTo(out) }
                    }
                    if (tmp.exists()) {
                        addCapturedFile(tmp, if (idx == 0) replacingIndex else null)
                    }
                }
                replacingIndex = null
                isBusy = false
            }
        }
    }

    fun reprocessCurrentPage(newFilter: ScanFilterMode? = null, rotateDegrees: Float = 0f, applyCrop: Boolean = false) {
        val page = pages.getOrNull(selectedIdx) ?: return
        scope.launch {
            isBusy = true
            var bmp = OcrAndScannerManager.loadDownsampledBitmap(page.originalPath, 1800)
            if (bmp != null) {
                if (applyCrop) {
                    val warped = OcrAndScannerManager.applyPerspectiveCrop(bmp, page.corners)
                    bmp.recycle()
                    bmp = warped
                }
                if (rotateDegrees != 0f) {
                    val rot = OcrAndScannerManager.rotateBitmap(bmp, rotateDegrees)
                    bmp.recycle()
                    bmp = rot
                    OcrAndScannerManager.saveBitmapJpeg(bmp, File(page.originalPath))
                }
                val targetFilter = newFilter ?: page.filterMode
                val filtered = OcrAndScannerManager.applyScanFilter(bmp, targetFilter)
                val outFile = File(context.cacheDir, "scan_proc_${System.currentTimeMillis()}.jpg")
                OcrAndScannerManager.saveBitmapJpeg(filtered, outFile)
                bmp.recycle()
                filtered.recycle()

                pages[selectedIdx] = page.copy(
                    displayPath = outFile.absolutePath,
                    filterMode = targetFilter
                )
            }
            isBusy = false
        }
    }

    fun runOcrOnCurrentPage() {
        val page = pages.getOrNull(selectedIdx) ?: return
        val bmp = OcrAndScannerManager.loadDownsampledBitmap(page.displayPath, 1800) ?: return
        scope.launch {
            isBusy = true
            val res = OcrAndScannerManager.recognizeText(bmp)
            bmp.recycle()
            pages[selectedIdx] = page.copy(
                ocrText = res.text,
                lowConfidenceLines = res.lowConfidenceLines,
                businessCard = res.businessCard
            )
            editableOcrText = res.text
            editableCard = res.businessCard
            isBusy = false
            if (res.businessCard != null) {
                snackbarHostState.showSnackbar("Visiting card contact detected! Tap Card icon to review.")
            } else if (res.text.isBlank()) {
                snackbarHostState.showSnackbar("No readable Hindi/English text found.")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Document Scanner & OCR", maxLines = 1)
                        Text(
                            if (pages.isEmpty()) "Camera or Multi-Image Import" else "Page ${selectedIdx + 1}/${pages.size}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("scanner_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showCameraMode = !showCameraMode }) {
                        Icon(
                            if (showCameraMode) Icons.Default.PhotoLibrary else Icons.Default.PhotoCamera,
                            contentDescription = "Toggle Camera/Editor"
                        )
                    }
                    IconButton(onClick = {
                        replacingIndex = null
                        galleryMultiLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, modifier = Modifier.testTag("scanner_gallery_import")) {
                        Icon(Icons.Default.Collections, contentDescription = "Import Gallery Images")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            if (showCameraMode || pages.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                    if (hasCameraPerm) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    runCatching {
                                        val provider = cameraProviderFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val capture = ImageCapture.Builder()
                                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                            .build()
                                        imageCapture = capture
                                        provider.unbindAll()
                                        provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            capture
                                        )
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                            Text("Camera permission lets you scan documents & visiting cards.", color = Color.White)
                            Button(onClick = { camPermLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("Grant Camera Permission")
                            }
                            OutlinedButton(onClick = {
                                galleryMultiLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) {
                                Text("Import from Gallery Instead", color = Color.White)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                galleryMultiLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Gallery") }

                        if (hasCameraPerm) {
                            Button(
                                onClick = {
                                    val cap = imageCapture ?: return@Button
                                    val rawFile = File(context.cacheDir, "cam_raw_${System.currentTimeMillis()}.jpg")
                                    val opts = ImageCapture.OutputFileOptions.Builder(rawFile).build()
                                    isBusy = true
                                    cap.takePicture(
                                        opts,
                                        ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                                addCapturedFile(rawFile, replacingIndex)
                                                replacingIndex = null
                                                isBusy = false
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                isBusy = false
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Capture failed: ${exception.message}")
                                                }
                                            }
                                        }
                                    )
                                },
                                shape = CircleShape,
                                modifier = Modifier.size(72.dp).testTag("scanner_shutter")
                            ) {
                                Icon(Icons.Default.Camera, contentDescription = "Capture Page")
                            }
                        }

                        if (pages.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { showCameraMode = false },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Review (${pages.size})") }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    // Image preview + optional 4-corner adjustment
                    val page = currentPage
                    if (page != null && previewBitmap != null) {
                        var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
                        var dragCornerIdx by remember { mutableIntStateOf(-1) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp)
                                .background(Color(0xFF141820))
                                .onSizeChanged { boxSize = it }
                        ) {
                            Image(
                                bitmap = previewBitmap!!.asImageBitmap(),
                                contentDescription = "Scanned document preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (adjustCornersMode) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(selectedIdx) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    val nx = start.x / boxSize.width.coerceAtLeast(1)
                                                    val ny = start.y / boxSize.height.coerceAtLeast(1)
                                                    val pts = pages[selectedIdx].corners
                                                    dragCornerIdx = pts.indices.minByOrNull { idx ->
                                                        hypot(pts[idx].x - nx, pts[idx].y - ny)
                                                    } ?: -1
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    if (dragCornerIdx in 0..3) {
                                                        val nx = (change.position.x / boxSize.width.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                                                        val ny = (change.position.y / boxSize.height.coerceAtLeast(1)).coerceIn(0.02f, 0.98f)
                                                        val updated = pages[selectedIdx].corners.toMutableList()
                                                        updated[dragCornerIdx] = PointF(nx, ny)
                                                        pages[selectedIdx] = pages[selectedIdx].copy(corners = updated)
                                                    }
                                                },
                                                onDragEnd = { dragCornerIdx = -1 }
                                            )
                                        }
                                ) {
                                    val pts = page.corners
                                    if (pts.size == 4) {
                                        val path = Path().apply {
                                            moveTo(pts[0].x * size.width, pts[0].y * size.height)
                                            lineTo(pts[1].x * size.width, pts[1].y * size.height)
                                            lineTo(pts[2].x * size.width, pts[2].y * size.height)
                                            lineTo(pts[3].x * size.width, pts[3].y * size.height)
                                            close()
                                        }
                                        drawPath(path, Color(0xFF2A9D8F), style = Stroke(width = 5f))
                                        pts.forEach { p ->
                                            drawCircle(Color(0xFFFF6B4A), radius = 16f, center = Offset(p.x * size.width, p.y * size.height))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Multi-page thumbnail strip with Reorder / Replace / Delete
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(pages, key = { _, item -> item.id }) { idx, item ->
                            val isSel = idx == selectedIdx
                            val thumb = remember(item.displayPath) { OcrAndScannerManager.loadDownsampledBitmap(item.displayPath, 160) }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(if (isSel) 2.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    .clickable { selectedIdx = idx }
                                    .padding(4.dp)
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Page ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp, 72.dp).clip(RoundedCornerShape(6.dp))
                                    )
                                }
                                Text("${idx + 1}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        item {
                            FilledTonalIconButton(onClick = { replacingIndex = null; showCameraMode = true }) {
                                Icon(Icons.Default.AddAPhoto, contentDescription = "Scan Another Page")
                            }
                        }
                    }

                    // Tools, Filters, Rotate, Crop, Reorder, Replace, Delete
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = adjustCornersMode,
                            onClick = {
                                if (adjustCornersMode) {
                                    reprocessCurrentPage(applyCrop = true)
                                }
                                adjustCornersMode = !adjustCornersMode
                            },
                            label = { Text(if (adjustCornersMode) "Apply Perspective Crop" else "Crop Corners") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        FilledTonalButton(onClick = { reprocessCurrentPage(rotateDegrees = 90f) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Default.RotateRight, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Rotate")
                        }
                        ScanFilterMode.entries.forEach { mode ->
                            FilterChip(
                                selected = currentPage?.filterMode == mode,
                                onClick = { reprocessCurrentPage(newFilter = mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            ScanFilterMode.COLOR -> "Color"
                                            ScanFilterMode.GRAYSCALE -> "Grayscale"
                                            ScanFilterMode.BLACK_AND_WHITE -> "B&W"
                                            ScanFilterMode.SHADOW_REDUCED -> "Clean Scan"
                                        }
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (selectedIdx > 0) {
                                    val moved = pages.removeAt(selectedIdx)
                                    pages.add(selectedIdx - 1, moved)
                                    selectedIdx--
                                }
                            },
                            enabled = selectedIdx > 0,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Move ←") }
                        OutlinedButton(
                            onClick = {
                                if (selectedIdx < pages.lastIndex) {
                                    val moved = pages.removeAt(selectedIdx)
                                    pages.add(selectedIdx + 1, moved)
                                    selectedIdx++
                                }
                            },
                            enabled = selectedIdx < pages.lastIndex,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Move →") }
                        OutlinedButton(
                            onClick = {
                                replacingIndex = selectedIdx
                                showCameraMode = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Replace") }
                        OutlinedButton(
                            onClick = {
                                if (pages.isNotEmpty()) {
                                    pages.removeAt(selectedIdx)
                                    selectedIdx = (selectedIdx - 1).coerceAtLeast(0)
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Delete Page") }
                    }

                    // OCR & Visiting Card Actions
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { runOcrOnCurrentPage() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("scanner_run_ocr")
                        ) {
                            Icon(Icons.Default.DocumentScanner, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("OCR (HI/EN)")
                        }
                        if (editableCard != null) {
                            FilledTonalButton(
                                onClick = { showCardDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("scanner_visiting_card")
                            ) {
                                Icon(Icons.Default.ContactPhone, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Visiting Card")
                            }
                        }
                    }

                    // Low-confidence review warning
                    val lowConf = currentPage?.lowConfidenceLines.orEmpty()
                    if (lowConf.isNotEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Review Low-Confidence OCR Lines", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                lowConf.take(4).forEach { line ->
                                    Text("• $line", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    if (editableOcrText.isNotBlank() || currentPage != null) {
                        OutlinedTextField(
                            value = editableOcrText,
                            onValueChange = { txt ->
                                editableOcrText = txt
                                currentPage?.let { p -> pages[selectedIdx] = p.copy(ocrText = txt) }
                            },
                            label = { Text("Extracted OCR Text (Editable Hindi / English)") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            minLines = 4
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("ALINE OCR", editableOcrText))
                                    scope.launch { snackbarHostState.showSnackbar("OCR text copied.") }
                                },
                                enabled = editableOcrText.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Copy OCR") }

                            Spacer(Modifier.weight(1f))

                            // Save Scanned Pages + OCR + PDF into a Note
                            Button(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val noteId = targetNoteId ?: notesRepository.createNote(
                                            title = "Scanned Document",
                                            content = "",
                                            noteType = NoteType.SCAN
                                        ).id

                                        val allOcr = pages.mapIndexedNotNull { idx, p ->
                                            p.ocrText.takeIf { it.isNotBlank() }?.let { "--- Page ${idx + 1} ---\n$it" }
                                        }.joinToString("\n\n")

                                        // Keep both original image & extracted OCR text
                                        val bitmaps = mutableListOf<Bitmap>()
                                        pages.forEachIndexed { idx, p ->
                                            val origFile = File(p.originalPath)
                                            val att = mediaRepository.saveLocalFileAttachment(
                                                noteId = noteId,
                                                file = origFile,
                                                fileName = "scan_orig_${idx + 1}.jpg",
                                                mimeType = "image/jpeg",
                                                attachmentType = "IMAGE",
                                                extractedText = p.ocrText
                                            )
                                            val lowArr = JSONArray(p.lowConfidenceLines)
                                            val cardJson = p.businessCard?.let { c ->
                                                JSONObject().apply {
                                                    put("name", c.name); put("mobile", c.mobile); put("email", c.email)
                                                    put("company", c.company); put("address", c.address)
                                                }.toString()
                                            } ?: "{}"
                                            mediaRepository.saveOcrResult(
                                                OcrResultEntity(
                                                    noteId = noteId,
                                                    attachmentId = att.id,
                                                    sourceImagePath = att.localPath,
                                                    extractedText = p.ocrText,
                                                    lowConfidenceSpansJson = lowArr.toString(),
                                                    isBusinessCard = p.businessCard != null,
                                                    extractedContactJson = cardJson
                                                )
                                            )
                                            BitmapFactory.decodeFile(p.displayPath)?.let { bitmaps.add(it) }
                                        }

                                        if (bitmaps.isNotEmpty()) {
                                            val pdfOut = File(context.cacheDir, "Scan_${System.currentTimeMillis()}.pdf")
                                            if (PdfToolkitManager.createPdfFromImages(bitmaps, pdfOut)) {
                                                mediaRepository.saveLocalFileAttachment(
                                                    noteId = noteId,
                                                    file = pdfOut,
                                                    fileName = "Scanned_Document_${pages.size}p.pdf",
                                                    mimeType = "application/pdf",
                                                    attachmentType = "PDF",
                                                    extractedText = allOcr
                                                )
                                            }
                                            bitmaps.forEach { it.recycle() }
                                        }

                                        if (allOcr.isNotBlank()) {
                                            val existing = notesRepository.getNoteById(noteId)
                                            if (existing != null) {
                                                val prev = notesRepository.getDecryptedContent(existing)
                                                val merged = if (prev.isBlank()) allOcr else "$prev\n\n$allOcr"
                                                notesRepository.saveNoteEdits(noteId, existing.title, merged, createVersionSnapshot = true, changeSummary = "Saved Scanned Document + OCR")
                                            }
                                        }
                                        isBusy = false
                                        onSavedToNote(noteId)
                                    }
                                },
                                enabled = pages.isNotEmpty(),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("scanner_save_pdf_note")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Save PDF & Note")
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (showCardDialog && editableCard != null) {
        var card by remember(editableCard) { mutableStateOf(editableCard!!) }
        AlertDialog(
            onDismissRequest = { showCardDialog = false },
            title = { Text("Visiting Card Contact Review") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = card.name, onValueChange = { card = card.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = card.mobile, onValueChange = { card = card.copy(mobile = it) }, label = { Text("Mobile") }, singleLine = true)
                    OutlinedTextField(value = card.email, onValueChange = { card = card.copy(email = it) }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(value = card.company, onValueChange = { card = card.copy(company = it) }, label = { Text("Company") }, singleLine = true)
                    OutlinedTextField(value = card.address, onValueChange = { card = card.copy(address = it) }, label = { Text("Address") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    OcrAndScannerManager.launchInsertContactIntent(context, card)
                    showCardDialog = false
                }) { Text("Save to Contacts") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val vcf = OcrAndScannerManager.saveVcfFile(context, card)
                        DocumentExportImportManager.shareFile(context, vcf, "text/x-vcard")
                        showCardDialog = false
                    }) { Text("Export .VCF") }
                    TextButton(onClick = { showCardDialog = false }) { Text("Close") }
                }
            }
        )
    }
}
