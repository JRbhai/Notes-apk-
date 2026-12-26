package com.example.domain.ocr

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.provider.ContactsContract
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class ScanFilterMode {
    COLOR, GRAYSCALE, BLACK_AND_WHITE, SHADOW_REDUCED
}

data class BusinessCardContact(
    val name: String = "",
    val mobile: String = "",
    val email: String = "",
    val company: String = "",
    val address: String = ""
)

data class OcrExtractionResult(
    val text: String,
    val lowConfidenceLines: List<String>,
    val businessCard: BusinessCardContact?
)

object OcrAndScannerManager {
    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    private data class ScoredOcr(
        val result: OcrExtractionResult,
        val letterCount: Int,
        val score: Int
    )

    private suspend fun runSingleRecognizer(
        recognizer: TextRecognizer,
        safeBitmap: Bitmap,
        rotationDegrees: Int = 0
    ): OcrExtractionResult = suspendCancellableCoroutine { cont ->
        if (safeBitmap.isRecycled) {
            if (cont.isActive) cont.resume(OcrExtractionResult("", emptyList(), null))
            return@suspendCancellableCoroutine
        }
        val input = InputImage.fromBitmap(safeBitmap, rotationDegrees)
        recognizer.process(input)
            .addOnSuccessListener { visionText ->
                val lowConf = mutableListOf<String>()
                visionText.textBlocks.forEach { block ->
                    block.lines.forEach { line ->
                        val conf = line.confidence
                        if (conf != null && conf < 0.72f) {
                            lowConf.add("${line.text} (${(conf * 100).toInt()}%)")
                        }
                    }
                }
                val card = parseVisitingCard(visionText.text)
                if (cont.isActive) {
                    cont.resume(OcrExtractionResult(visionText.text, lowConf.distinct(), card))
                }
            }
            .addOnFailureListener { e ->
                if (cont.isActive) {
                    cont.resume(OcrExtractionResult("", listOf("OCR Error: ${e.localizedMessage ?: "Failed"}"), null))
                }
            }
    }

    private fun isDevanagariLetter(ch: Char): Boolean =
        (ch in '\u0900'..'\u0963') || (ch in '\u0970'..'\u097F')

    private suspend fun recognizeAtRotation(safeBitmap: Bitmap, rotationDegrees: Int): ScoredOcr {
        val latinRes = runSingleRecognizer(latinRecognizer, safeBitmap, rotationDegrees)
        val devRes = runSingleRecognizer(devanagariRecognizer, safeBitmap, rotationDegrees)

        val devLetters = devRes.text.count(::isDevanagariLetter)
        val latinLetters = latinRes.text.count { it.isLetter() }
        val chosen = when {
            devLetters >= 2 && devLetters >= latinLetters / 2 -> devRes
            latinRes.text.isNotBlank() && (latinLetters > 0 || devLetters == 0) -> latinRes
            devRes.text.isNotBlank() -> devRes
            else -> latinRes
        }
        val clean = chosen.text.trim()
        val letters = clean.count { it.isLetter() }
        val words = clean.split(Regex("\\s+")).count { tok -> tok.any { it.isLetterOrDigit() } }
        val digits = clean.count { it.isDigit() }
        val penalty = chosen.lowConfidenceLines.size * 3
        val uprightBonus = if (rotationDegrees == 0) 2 else 0
        val score = letters * 10 + words * 4 + digits - penalty + uprightBonus
        return ScoredOcr(chosen, letters, score)
    }

    suspend fun recognizeText(bitmap: Bitmap): OcrExtractionResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext OcrExtractionResult("", listOf("Invalid bitmap for OCR"), null)
        }
        val safeBitmap = runCatching {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }.getOrNull() ?: return@withContext OcrExtractionResult("", listOf("Unable to read bitmap pixels"), null)

        try {
            recognizeAtRotation(safeBitmap, 0).result
        } finally {
            if (!safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
        }
    }

    suspend fun recognizeHandwriting(bitmap: Bitmap): OcrExtractionResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext OcrExtractionResult("", listOf("Invalid bitmap for OCR"), null)
        }
        val safeBitmap = runCatching {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }.getOrNull() ?: return@withContext OcrExtractionResult("", listOf("Unable to read bitmap pixels"), null)

        try {
            val upright = recognizeAtRotation(safeBitmap, 0)
            if (upright.letterCount >= 3 && upright.result.lowConfidenceLines.isEmpty()) {
                return@withContext upright.result
            }
            val rot270 = recognizeAtRotation(safeBitmap, 270)
            val rot90 = recognizeAtRotation(safeBitmap, 90)
            listOf(upright, rot270, rot90).maxByOrNull { it.score }?.result ?: upright.result
        } finally {
            if (!safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
        }
    }

    // Detects approximate document bounds using luminance contrast sampling on downscaled frame
    fun detectDocumentCorners(bitmap: Bitmap): List<PointF> {
        val w = bitmap.width
        val h = bitmap.height
        val targetW = 160
        val targetH = (h.toFloat() / w * targetW).toInt().coerceIn(80, 240)
        val small = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        val pixels = IntArray(targetW * targetH)
        small.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        small.recycle()

        var minX = targetW
        var minY = targetH
        var maxX = 0
        var maxY = 0
        var brightCount = 0
        for (y in 4 until targetH - 4) {
            for (x in 4 until targetW - 4) {
                val c = pixels[y * targetW + x]
                val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                if (lum > 155) {
                    brightCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (brightCount > (targetW * targetH) * 0.15f && maxX - minX > 30 && maxY - minY > 30) {
            listOf(
                PointF((minX.toFloat() / targetW).coerceIn(0.03f, 0.4f), (minY.toFloat() / targetH).coerceIn(0.03f, 0.4f)),
                PointF((maxX.toFloat() / targetW).coerceIn(0.6f, 0.97f), (minY.toFloat() / targetH).coerceIn(0.03f, 0.4f)),
                PointF((maxX.toFloat() / targetW).coerceIn(0.6f, 0.97f), (maxY.toFloat() / targetH).coerceIn(0.6f, 0.97f)),
                PointF((minX.toFloat() / targetW).coerceIn(0.03f, 0.4f), (maxY.toFloat() / targetH).coerceIn(0.6f, 0.97f))
            )
        } else {
            listOf(
                PointF(0.06f, 0.06f),
                PointF(0.94f, 0.06f),
                PointF(0.94f, 0.94f),
                PointF(0.06f, 0.94f)
            )
        }
    }

    // Perspective warp using 4 normalized corners (TL, TR, BR, BL)
    fun applyPerspectiveCrop(source: Bitmap, normalizedCorners: List<PointF>): Bitmap {
        if (normalizedCorners.size != 4) return source
        val w = source.width.toFloat()
        val h = source.height.toFloat()
        val srcPts = floatArrayOf(
            normalizedCorners[0].x * w, normalizedCorners[0].y * h,
            normalizedCorners[1].x * w, normalizedCorners[1].y * h,
            normalizedCorners[2].x * w, normalizedCorners[2].y * h,
            normalizedCorners[3].x * w, normalizedCorners[3].y * h
        )
        val topW = hypot(srcPts[2] - srcPts[0], srcPts[3] - srcPts[1])
        val botW = hypot(srcPts[4] - srcPts[6], srcPts[5] - srcPts[7])
        val leftH = hypot(srcPts[6] - srcPts[0], srcPts[7] - srcPts[1])
        val rightH = hypot(srcPts[4] - srcPts[2], srcPts[5] - srcPts[3])

        val outW = max(topW, botW).toInt().coerceIn(200, 2200)
        val outH = max(leftH, rightH).toInt().coerceIn(200, 2800)
        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val matrix = Matrix()
        matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val m = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    fun applyScanFilter(source: Bitmap, mode: ScanFilterMode): Bitmap {
        if (mode == ScanFilterMode.COLOR) return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (mode) {
            ScanFilterMode.GRAYSCALE -> {
                val cm = ColorMatrix().apply { setSaturation(0f) }
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }
            ScanFilterMode.SHADOW_REDUCED -> {
                // Boost white point & contrast for crisp paper readability
                val cm = ColorMatrix(
                    floatArrayOf(
                        1.35f, 0f, 0f, 0f, 18f,
                        0f, 1.35f, 0f, 0f, 18f,
                        0f, 0f, 1.35f, 0f, 18f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(source, 0f, 0f, paint)
            }
            ScanFilterMode.BLACK_AND_WHITE -> {
                val w = source.width
                val h = source.height
                val px = IntArray(w * h)
                source.getPixels(px, 0, w, 0, 0, w, h)
                for (i in px.indices) {
                    val c = px[i]
                    val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                    px[i] = if (lum > 132) Color.WHITE else Color.rgb(20, 24, 30)
                }
                out.setPixels(px, 0, w, 0, 0, w, h)
            }
            ScanFilterMode.COLOR -> Unit
        }
        return out
    }

    fun parseVisitingCard(rawText: String): BusinessCardContact? {
        if (rawText.isBlank()) return null
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val emailRegex = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
        val phoneRegex = Regex("(\\+?\\d[\\d\\s\\-()]{7,15}\\d)")

        val email = emailRegex.find(rawText)?.value.orEmpty()
        val phone = phoneRegex.find(rawText)?.value?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

        val remaining = lines.filter { line ->
            !line.contains(email.ifEmpty { "___NONE___" }) &&
                !line.contains(phone.ifEmpty { "___NONE___" })
        }
        val companyKeywords = listOf("pvt", "ltd", "inc", "corp", "llc", "llp", "technologies", "solutions", "studio", "enterprises", "group", "india", "services")
        val addressKeywords = listOf("road", "rd", "street", "st", "nagar", "marg", "floor", "sector", "block", "pin", "india", "delhi", "mumbai", "bengaluru", "pune", "jaipur")

        val company = remaining.firstOrNull { l -> companyKeywords.any { k -> l.lowercase().contains(k) } }.orEmpty()
        val addressLines = remaining.filter { l ->
            l != company && (addressKeywords.any { k -> l.lowercase().contains(k) } || Regex("\\b\\d{6}\\b").containsMatchIn(l))
        }
        val name = remaining.firstOrNull { l ->
            l != company && !addressLines.contains(l) && l.length in 3..45 && l.count { it.isDigit() } <= 1
        }.orEmpty()

        if (email.isBlank() && phone.isBlank() && company.isBlank()) return null
        return BusinessCardContact(
            name = name,
            mobile = phone,
            email = email,
            company = company,
            address = addressLines.joinToString(", ")
        )
    }

    fun buildVcfContent(contact: BusinessCardContact): String {
        return buildString {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            appendLine("FN:${contact.name}")
            if (contact.company.isNotBlank()) appendLine("ORG:${contact.company}")
            if (contact.mobile.isNotBlank()) appendLine("TEL;TYPE=CELL:${contact.mobile}")
            if (contact.email.isNotBlank()) appendLine("EMAIL;TYPE=WORK:${contact.email}")
            if (contact.address.isNotBlank()) appendLine("ADR;TYPE=WORK:;;${contact.address};;;;")
            appendLine("END:VCARD")
        }
    }

    fun saveVcfFile(context: Context, contact: BusinessCardContact): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "${contact.name.ifBlank { "contact" }.replace(" ", "_")}.vcf")
        file.writeText(buildVcfContent(contact))
        return file
    }

    fun launchInsertContactIntent(context: Context, contact: BusinessCardContact) {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, contact.name)
            putExtra(ContactsContract.Intents.Insert.PHONE, contact.mobile)
            putExtra(ContactsContract.Intents.Insert.EMAIL, contact.email)
            putExtra(ContactsContract.Intents.Insert.COMPANY, contact.company)
            putExtra(ContactsContract.Intents.Insert.POSTAL, contact.address)
        }
        context.startActivity(intent)
    }

    fun loadDownsampledBitmap(filePath: String, maxDim: Int = 1600): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, opts)
            var sample = 1
            while (max(opts.outWidth, opts.outHeight) / sample > maxDim) {
                sample *= 2
            }
            BitmapFactory.decodeFile(filePath, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        }
    }

    fun saveBitmapJpeg(bitmap: Bitmap, destFile: File, quality: Int = 92) {
        FileOutputStream(destFile).use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }
}
