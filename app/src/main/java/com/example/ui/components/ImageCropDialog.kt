package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CropDragMode {
    NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, TOP, RIGHT, BOTTOM
}

private enum class CropAspectOption(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f)
}

@Composable
fun ImageCropDialog(
    sourceBitmap: Bitmap? = null,
    sourceUri: Uri? = null,
    sourceFile: File? = null,
    title: String = "Crop & Adjust Image",
    confirmLabel: String = "Crop & Insert",
    onConfirm: (Bitmap) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var loadedBitmap by remember(sourceBitmap, sourceUri, sourceFile) { mutableStateOf(sourceBitmap) }
    var loadFailed by remember(sourceBitmap, sourceUri, sourceFile) { mutableStateOf(false) }

    LaunchedEffect(sourceBitmap, sourceUri, sourceFile) {
        if (sourceBitmap != null) {
            loadedBitmap = sourceBitmap
            loadFailed = false
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    sourceFile != null && sourceFile.exists() -> decodeSampledFile(sourceFile, 1800)
                    sourceUri != null -> decodeSampledUri(context, sourceUri, 1800)
                    else -> null
                }
            }.getOrNull()
        }
        if (decoded != null) {
            loadedBitmap = decoded
            loadFailed = false
        } else {
            loadFailed = true
        }
    }

    var rotationSteps by remember { mutableIntStateOf(0) }
    val workingBitmap = remember(loadedBitmap, rotationSteps) {
        val base = loadedBitmap ?: return@remember null
        val deg = (rotationSteps % 4) * 90
        if (deg == 0) base else {
            val m = Matrix().apply { postRotate(deg.toFloat()) }
            Bitmap.createBitmap(base, 0, 0, base.width, base.height, m, true)
        }
    }

    // Normalized crop rect [0..1]
    var cropLeft by remember(workingBitmap) { mutableFloatStateOf(0.05f) }
    var cropTop by remember(workingBitmap) { mutableFloatStateOf(0.05f) }
    var cropRight by remember(workingBitmap) { mutableFloatStateOf(0.95f) }
    var cropBottom by remember(workingBitmap) { mutableFloatStateOf(0.95f) }
    var selectedAspect by remember { mutableStateOf(CropAspectOption.FREE) }

    fun applyAspectPreset(option: CropAspectOption) {
        selectedAspect = option
        val ratio = option.ratio ?: return
        val bmp = workingBitmap ?: return
        val bmpAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
        val normRatio = ratio / bmpAspect
        val cx = (cropLeft + cropRight) / 2f
        val cy = (cropTop + cropBottom) / 2f
        var w = (cropRight - cropLeft).coerceIn(0.2f, 0.9f)
        var h = w / normRatio
        if (h > 0.9f) {
            h = 0.9f
            w = (h * normRatio).coerceIn(0.2f, 0.9f)
        }
        val halfW = (w / 2f).coerceAtMost(0.45f)
        val halfH = (h / 2f).coerceAtMost(0.45f)
        val clampedCx = cx.coerceIn(halfW, 1f - halfW)
        val clampedCy = cy.coerceIn(halfH, 1f - halfH)
        cropLeft = clampedCx - halfW
        cropRight = clampedCx + halfW
        cropTop = clampedCy - halfH
        cropBottom = clampedCy + halfH
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 680.dp)
                .fillMaxHeight(0.88f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Crop, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel crop")
                    }
                }

                // Crop Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0E1319)),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        loadFailed -> {
                            Text(
                                "Could not load image for cropping.",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        workingBitmap == null -> {
                            CircularProgressIndicator()
                        }
                        else -> {
                            val imgBmp = remember(workingBitmap) { workingBitmap.asImageBitmap() }
                            val currentLeft by rememberUpdatedState(cropLeft)
                            val currentTop by rememberUpdatedState(cropTop)
                            val currentRight by rememberUpdatedState(cropRight)
                            val currentBottom by rememberUpdatedState(cropBottom)
                            val currentAspect by rememberUpdatedState(selectedAspect)

                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(workingBitmap) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val first = awaitPointerEvent()
                                                val down = first.changes.firstOrNull { it.pressed } ?: continue

                                                val cw = size.width.toFloat().coerceAtLeast(1f)
                                                val ch = size.height.toFloat().coerceAtLeast(1f)
                                                val pad = 28f
                                                val availW = (cw - pad * 2).coerceAtLeast(40f)
                                                val availH = (ch - pad * 2).coerceAtLeast(40f)
                                                val scale = min(availW / imgBmp.width, availH / imgBmp.height)
                                                val drawW = imgBmp.width * scale
                                                val drawH = imgBmp.height * scale
                                                val imgLeft = (cw - drawW) / 2f
                                                val imgTop = (ch - drawH) / 2f

                                                val lPx = imgLeft + currentLeft * drawW
                                                val tPx = imgTop + currentTop * drawH
                                                val rPx = imgLeft + currentRight * drawW
                                                val bPx = imgTop + currentBottom * drawH
                                                val hitR = 46f

                                                fun near(x: Float, y: Float) =
                                                    hypot(down.position.x - x, down.position.y - y) <= hitR

                                                val mode = when {
                                                    near(lPx, tPx) -> CropDragMode.TOP_LEFT
                                                    near(rPx, tPx) -> CropDragMode.TOP_RIGHT
                                                    near(lPx, bPx) -> CropDragMode.BOTTOM_LEFT
                                                    near(rPx, bPx) -> CropDragMode.BOTTOM_RIGHT
                                                    near((lPx + rPx) / 2f, tPx) -> CropDragMode.TOP
                                                    near((lPx + rPx) / 2f, bPx) -> CropDragMode.BOTTOM
                                                    near(lPx, (tPx + bPx) / 2f) -> CropDragMode.LEFT
                                                    near(rPx, (tPx + bPx) / 2f) -> CropDragMode.RIGHT
                                                    down.position.x in (lPx - 16f)..(rPx + 16f) &&
                                                        down.position.y in (tPx - 16f)..(bPx + 16f) -> CropDragMode.MOVE
                                                    else -> CropDragMode.NONE
                                                }
                                                if (mode == CropDragMode.NONE) continue

                                                val startL = currentLeft
                                                val startT = currentTop
                                                val startR = currentRight
                                                val startB = currentBottom
                                                val minSpan = 0.10f

                                                while (true) {
                                                    val ev = awaitPointerEvent()
                                                    val chg = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!chg.pressed) break
                                                    val dxNorm = (chg.position.x - down.position.x) / drawW
                                                    val dyNorm = (chg.position.y - down.position.y) / drawH

                                                    when (mode) {
                                                        CropDragMode.MOVE -> {
                                                            val w = startR - startL
                                                            val h = startB - startT
                                                            val nl = (startL + dxNorm).coerceIn(0f, 1f - w)
                                                            val nt = (startT + dyNorm).coerceIn(0f, 1f - h)
                                                            cropLeft = nl
                                                            cropTop = nt
                                                            cropRight = nl + w
                                                            cropBottom = nt + h
                                                        }
                                                        CropDragMode.TOP_LEFT -> {
                                                            cropLeft = (startL + dxNorm).coerceIn(0f, startR - minSpan)
                                                            cropTop = (startT + dyNorm).coerceIn(0f, startB - minSpan)
                                                        }
                                                        CropDragMode.TOP_RIGHT -> {
                                                            cropRight = (startR + dxNorm).coerceIn(startL + minSpan, 1f)
                                                            cropTop = (startT + dyNorm).coerceIn(0f, startB - minSpan)
                                                        }
                                                        CropDragMode.BOTTOM_LEFT -> {
                                                            cropLeft = (startL + dxNorm).coerceIn(0f, startR - minSpan)
                                                            cropBottom = (startB + dyNorm).coerceIn(startT + minSpan, 1f)
                                                        }
                                                        CropDragMode.BOTTOM_RIGHT -> {
                                                            cropRight = (startR + dxNorm).coerceIn(startL + minSpan, 1f)
                                                            cropBottom = (startB + dyNorm).coerceIn(startT + minSpan, 1f)
                                                        }
                                                        CropDragMode.LEFT -> {
                                                            cropLeft = (startL + dxNorm).coerceIn(0f, startR - minSpan)
                                                        }
                                                        CropDragMode.RIGHT -> {
                                                            cropRight = (startR + dxNorm).coerceIn(startL + minSpan, 1f)
                                                        }
                                                        CropDragMode.TOP -> {
                                                            cropTop = (startT + dyNorm).coerceIn(0f, startB - minSpan)
                                                        }
                                                        CropDragMode.BOTTOM -> {
                                                            cropBottom = (startB + dyNorm).coerceIn(startT + minSpan, 1f)
                                                        }
                                                        CropDragMode.NONE -> Unit
                                                    }
                                                    currentAspect.ratio?.let { targetRatio ->
                                                        if (mode != CropDragMode.MOVE) {
                                                            val bmpAspect = workingBitmap.width.toFloat() / workingBitmap.height.coerceAtLeast(1)
                                                            val normRatio = targetRatio / bmpAspect
                                                            val w = (cropRight - cropLeft).coerceAtLeast(minSpan)
                                                            val h = (w / normRatio).coerceIn(minSpan, 1f - cropTop)
                                                            cropBottom = (cropTop + h).coerceAtMost(1f)
                                                        }
                                                    }
                                                    chg.consume()
                                                }
                                            }
                                        }
                                    }
                            ) {
                                val pad = 28f
                                val availW = (size.width - pad * 2).coerceAtLeast(40f)
                                val availH = (size.height - pad * 2).coerceAtLeast(40f)
                                val scale = min(availW / imgBmp.width, availH / imgBmp.height)
                                val drawW = imgBmp.width * scale
                                val drawH = imgBmp.height * scale
                                val imgLeft = (size.width - drawW) / 2f
                                val imgTop = (size.height - drawH) / 2f

                                drawImage(
                                    image = imgBmp,
                                    dstOffset = IntOffset(imgLeft.roundToInt(), imgTop.roundToInt()),
                                    dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                                )

                                val l = imgLeft + cropLeft * drawW
                                val t = imgTop + cropTop * drawH
                                val r = imgLeft + cropRight * drawW
                                val b = imgTop + cropBottom * drawH

                                // Dim outside area
                                val dim = Color.Black.copy(alpha = 0.56f)
                                drawRect(dim, topLeft = Offset(imgLeft, imgTop), size = Size(drawW, (t - imgTop).coerceAtLeast(0f)))
                                drawRect(dim, topLeft = Offset(imgLeft, b), size = Size(drawW, (imgTop + drawH - b).coerceAtLeast(0f)))
                                drawRect(dim, topLeft = Offset(imgLeft, t), size = Size((l - imgLeft).coerceAtLeast(0f), (b - t).coerceAtLeast(0f)))
                                drawRect(dim, topLeft = Offset(r, t), size = Size((imgLeft + drawW - r).coerceAtLeast(0f), (b - t).coerceAtLeast(0f)))

                                // Rule-of-thirds guides
                                val thirdW = (r - l) / 3f
                                val thirdH = (b - t) / 3f
                                val gridColor = Color.White.copy(alpha = 0.35f)
                                for (k in 1..2) {
                                    drawLine(gridColor, Offset(l + thirdW * k, t), Offset(l + thirdW * k, b), strokeWidth = 1.5f)
                                    drawLine(gridColor, Offset(l, t + thirdH * k), Offset(r, t + thirdH * k), strokeWidth = 1.5f)
                                }

                                // Crop border
                                drawRect(
                                    color = Color(0xFF7CB4E8),
                                    topLeft = Offset(l, t),
                                    size = Size(r - l, b - t),
                                    style = Stroke(width = 3.5f)
                                )

                                // Corner & Edge handles
                                val handleColor = Color.White
                                val borderColor = Color(0xFF1B3B5A)
                                listOf(
                                    Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b),
                                    Offset((l + r) / 2f, t), Offset((l + r) / 2f, b),
                                    Offset(l, (t + b) / 2f), Offset(r, (t + b) / 2f)
                                ).forEach { pt ->
                                    drawCircle(handleColor, radius = 14f, center = pt)
                                    drawCircle(borderColor, radius = 14f, center = pt, style = Stroke(width = 3.5f))
                                }
                            }
                        }
                    }
                }

                // Aspect Ratio & Rotate controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CropAspectOption.entries.forEach { opt ->
                        FilterChip(
                            selected = selectedAspect == opt,
                            onClick = { applyAspectPreset(opt) },
                            label = { Text(opt.label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    FilledTonalButton(
                        onClick = { rotationSteps = (rotationSteps + 1) % 4 },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate 90°")
                    }
                    TextButton(
                        onClick = {
                            selectedAspect = CropAspectOption.FREE
                            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Full")
                    }
                }

                // Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = workingBitmap != null,
                        onClick = {
                            val bmp = workingBitmap ?: return@Button
                            val x = (cropLeft * bmp.width).roundToInt().coerceIn(0, bmp.width - 2)
                            val y = (cropTop * bmp.height).roundToInt().coerceIn(0, bmp.height - 2)
                            val w = ((cropRight - cropLeft) * bmp.width).roundToInt().coerceIn(2, bmp.width - x)
                            val h = ((cropBottom - cropTop) * bmp.height).roundToInt().coerceIn(2, bmp.height - y)
                            val cropped = Bitmap.createBitmap(bmp, x, y, w, h)
                            onConfirm(cropped)
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(confirmLabel)
                    }
                }
            }
        }
    }
}

private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    var sample = 1
    while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

internal fun decodeSampledUri(context: android.content.Context, uri: Uri, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
        sample *= 2
    }
    return context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
