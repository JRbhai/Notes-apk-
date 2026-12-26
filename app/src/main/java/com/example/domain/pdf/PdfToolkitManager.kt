package com.example.domain.pdf

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.Inflater

data class PdfAnnotationOverlay(
    val pageIndex: Int,
    val type: String, // HIGHLIGHT, UNDERLINE, STRIKE, PEN, TEXT_BOX, STICKY_NOTE, SIGNATURE
    val colorArgb: Int,
    val strokeWidth: Float = 5f,
    val normPoints: List<PointF> = emptyList(), // normalized 0..1 coordinates
    val text: String = ""
)

object PdfToolkitManager {

    suspend fun getPageCount(pdfFile: File): Int = withContext(Dispatchers.IO) {
        if (!pdfFile.exists()) return@withContext 0
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.getOrDefault(0)
    }

    suspend fun renderPageBitmap(pdfFile: File, pageIndex: Int, maxWidth: Int = 1200): Bitmap? = withContext(Dispatchers.IO) {
        if (!pdfFile.exists()) return@withContext null
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withContext null
                    renderer.openPage(pageIndex).use { page ->
                        val scale = minOf(maxWidth.toFloat() / page.width.coerceAtLeast(1), 2.0f)
                        val w = (page.width * scale).toInt().coerceAtLeast(100)
                        val h = (page.height * scale).toInt().coerceAtLeast(100)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    // Pure-Kotlin digital PDF text stream extractor for quick search before falling back to OCR
    suspend fun extractEmbeddedPdfText(pdfFile: File): String = withContext(Dispatchers.IO) {
        if (!pdfFile.exists()) return@withContext ""
        runCatching {
            val bytes = pdfFile.readBytes()
            val latin1 = String(bytes, Charsets.ISO_8859_1)
            val sb = StringBuilder()

            val streamRegex = Regex("stream\\r?\\n([\\s\\S]*?)\\r?\\nendstream")
            streamRegex.findAll(latin1).forEach { match ->
                val rawStream = match.groupValues[1].toByteArray(Charsets.ISO_8859_1)
                val decoded = inflateOrRaw(rawStream)
                extractPdfTextOperators(decoded, sb)
            }
            extractPdfTextOperators(latin1, sb)
            sb.toString().replace(Regex("\\s+"), " ").trim()
        }.getOrDefault("")
    }

    private fun inflateOrRaw(raw: ByteArray): String {
        return try {
            val inflater = Inflater()
            inflater.setInput(raw)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) break
                out.write(buf, 0, count)
            }
            inflater.end()
            out.toString("UTF-8")
        } catch (_: Exception) {
            String(raw, Charsets.ISO_8859_1)
        }
    }

    private fun extractPdfTextOperators(content: String, out: StringBuilder) {
        val tjRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)\\s*Tj")
        tjRegex.findAll(content).forEach { m ->
            out.append(m.groupValues[1]).append(' ')
        }
        val tjArrayRegex = Regex("\\[(.*?)]\\s*TJ")
        tjArrayRegex.findAll(content).forEach { m ->
            Regex("\\(([^()\\\\]*)\\)").findAll(m.groupValues[1]).forEach { inner ->
                out.append(inner.groupValues[1])
            }
            out.append(' ')
        }
    }

    suspend fun createPdfFromImages(images: List<Bitmap>, outFile: File): Boolean = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext false
        runCatching {
            val doc = PdfDocument()
            images.forEachIndexed { idx, bmp ->
                val pageW = 1080
                val pageH = ((bmp.height.toFloat() / bmp.width.coerceAtLeast(1)) * pageW).toInt().coerceIn(600, 1920)
                val info = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                val page = doc.startPage(info)
                val destRect = Rect(0, 0, pageW, pageH)
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawBitmap(bmp, null, destRect, Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            doc.close()
            true
        }.getOrDefault(false)
    }

    // Never overwrites original PDF: saves a new edited copy with page order, rotations, deletions & annotations
    suspend fun saveEditedPdfCopy(
        sourcePdf: File,
        outFile: File,
        pageIndicesOrder: List<Int>,
        rotationsDeg: Map<Int, Int>,
        overlays: List<PdfAnnotationOverlay>
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val doc = PdfDocument()
                    pageIndicesOrder.forEachIndexed { outputIdx, origPageIdx ->
                        if (origPageIdx in 0 until renderer.pageCount) {
                            renderer.openPage(origPageIdx).use { srcPage ->
                                val rot = (rotationsDeg[origPageIdx] ?: 0) % 360
                                val baseW = (srcPage.width * 1.5f).toInt().coerceIn(400, 1600)
                                val baseH = (srcPage.height * 1.5f).toInt().coerceIn(400, 2200)
                                val rawBmp = Bitmap.createBitmap(baseW, baseH, Bitmap.Config.ARGB_8888)
                                rawBmp.eraseColor(Color.WHITE)
                                srcPage.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val rotated = if (rot != 0) {
                                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                                    Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also { rawBmp.recycle() }
                                } else rawBmp

                                val info = PdfDocument.PageInfo.Builder(rotated.width, rotated.height, outputIdx + 1).create()
                                val outPage = doc.startPage(info)
                                outPage.canvas.drawBitmap(rotated, 0f, 0f, null)

                                drawOverlaysOnCanvas(
                                    outPage.canvas,
                                    rotated.width.toFloat(),
                                    rotated.height.toFloat(),
                                    overlays.filter { it.pageIndex == origPageIdx }
                                )

                                doc.finishPage(outPage)
                                rotated.recycle()
                            }
                        }
                    }
                    FileOutputStream(outFile).use { doc.writeTo(it) }
                    doc.close()
                }
            }
            true
        }.getOrDefault(false)
    }

    suspend fun mergePdfs(sourcePdfs: List<File>, outFile: File): Boolean = withContext(Dispatchers.IO) {
        if (sourcePdfs.isEmpty()) return@withContext false
        runCatching {
            val doc = PdfDocument()
            var pageNum = 1
            sourcePdfs.forEach { pdf ->
                if (pdf.exists()) {
                    ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { renderer ->
                            for (i in 0 until renderer.pageCount) {
                                renderer.openPage(i).use { page ->
                                    val w = (page.width * 1.4f).toInt().coerceIn(400, 1400)
                                    val h = (page.height * 1.4f).toInt().coerceIn(400, 2000)
                                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val info = PdfDocument.PageInfo.Builder(w, h, pageNum++).create()
                                    val outPage = doc.startPage(info)
                                    outPage.canvas.drawBitmap(bmp, 0f, 0f, null)
                                    doc.finishPage(outPage)
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            doc.close()
            true
        }.getOrDefault(false)
    }

    suspend fun splitPdf(sourcePdf: File, startPageZeroBased: Int, endPageZeroBased: Int, outFile: File): Boolean {
        val total = getPageCount(sourcePdf)
        if (total == 0) return false
        val range = (startPageZeroBased.coerceIn(0, total - 1)..endPageZeroBased.coerceIn(0, total - 1)).toList()
        if (range.isEmpty()) return false
        return saveEditedPdfCopy(sourcePdf, outFile, range, emptyMap(), emptyList())
    }

    suspend fun exportPagesAsImages(context: Context, sourcePdf: File, pageIndices: List<Int>): List<File> = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "pdf_export_pages").apply { mkdirs() }
        val result = mutableListOf<File>()
        pageIndices.forEach { idx ->
            val bmp = renderPageBitmap(sourcePdf, idx, 1400)
            if (bmp != null) {
                val out = File(outDir, "${sourcePdf.nameWithoutExtension}_page_${idx + 1}.png")
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                bmp.recycle()
                result.add(out)
            }
        }
        result
    }

    private fun drawOverlaysOnCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        overlays: List<PdfAnnotationOverlay>
    ) {
        overlays.forEach { ov ->
            when (ov.type) {
                "HIGHLIGHT", "PEN", "SIGNATURE" -> {
                    if (ov.normPoints.size >= 2) {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ov.colorArgb
                            alpha = if (ov.type == "HIGHLIGHT") 95 else 255
                            style = Paint.Style.STROKE
                            strokeWidth = if (ov.type == "HIGHLIGHT") ov.strokeWidth * 3f else ov.strokeWidth
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                        }
                        val path = Path()
                        path.moveTo(ov.normPoints[0].x * width, ov.normPoints[0].y * height)
                        for (i in 1 until ov.normPoints.size) {
                            path.lineTo(ov.normPoints[i].x * width, ov.normPoints[i].y * height)
                        }
                        canvas.drawPath(path, p)
                    }
                }
                "UNDERLINE", "STRIKE" -> {
                    if (ov.normPoints.size >= 2) {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ov.colorArgb
                            style = Paint.Style.STROKE
                            strokeWidth = 4f
                        }
                        val start = ov.normPoints.first()
                        val end = ov.normPoints.last()
                        canvas.drawLine(start.x * width, start.y * height, end.x * width, start.y * height, p)
                    }
                }
                "TEXT_BOX", "STICKY_NOTE" -> {
                    val anchor = ov.normPoints.firstOrNull() ?: PointF(0.2f, 0.2f)
                    val x = anchor.x * width
                    val y = anchor.y * height
                    if (ov.type == "STICKY_NOTE") {
                        val bg = Paint().apply { color = Color.parseColor("#FFF2A6"); style = Paint.Style.FILL }
                        canvas.drawRoundRect(x, y, x + 260f, y + 110f, 16f, 16f, bg)
                    }
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ov.colorArgb
                        textSize = 28f
                    }
                    canvas.drawText(ov.text, x + 14f, y + 42f, tp)
                }
            }
        }
    }
}
