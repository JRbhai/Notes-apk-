package com.example.ui.drawing

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class CanvasPaperTheme(
    val key: String,
    val label: String,
    val bgColor: Color,
    val androidColor: Int,
    val ruleColor: Color,
    val dotColor: Color,
    val marginColor: Color,
    val isDark: Boolean
) {
    CLASSIC_WHITE(
        key = "WHITE",
        label = "White",
        bgColor = Color(0xFFFFFDF9),
        androidColor = android.graphics.Color.parseColor("#FFFDF9"),
        ruleColor = Color(0xFFC2CEE0),
        dotColor = Color(0xFF94A3B8),
        marginColor = Color(0xFFE08E8E),
        isDark = false
    ),
    WARM_CREAM(
        key = "CREAM",
        label = "Cream",
        bgColor = Color(0xFFF9F3E3),
        androidColor = android.graphics.Color.parseColor("#F9F3E3"),
        ruleColor = Color(0xFFD2C7AE),
        dotColor = Color(0xFFA3957A),
        marginColor = Color(0xFFD47B7B),
        isDark = false
    ),
    DARK_CHALKBOARD(
        key = "DARK_SLATE",
        label = "Dark",
        bgColor = Color(0xFF1A222D),
        androidColor = android.graphics.Color.parseColor("#1A222D"),
        ruleColor = Color(0xFF334155),
        dotColor = Color(0xFF475569),
        marginColor = Color(0xFF7F3F48),
        isDark = true
    ),
    MIDNIGHT_BLACK(
        key = "MIDNIGHT",
        label = "Midnight",
        bgColor = Color(0xFF0E131A),
        androidColor = android.graphics.Color.parseColor("#0E131A"),
        ruleColor = Color(0xFF232E3E),
        dotColor = Color(0xFF38475C),
        marginColor = Color(0xFF6B323A),
        isDark = true
    );

    companion object {
        fun fromKey(key: String?): CanvasPaperTheme =
            entries.firstOrNull { it.key == key } ?: CLASSIC_WHITE
    }
}

data class CanvasTextBox(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int = 0,
    val xNorm: Float,
    val yNorm: Float,
    val widthNorm: Float = 0.42f,
    val text: String,
    val colorHex: String = "#161C24",
    val fontSizeSp: Float = 16f,
    val isBold: Boolean = false
)

data class CanvasImageItem(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int = 0,
    val localPath: String,
    val xNorm: Float,
    val yNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float
)

data class CanvasPageOverlays(
    val textBoxes: List<CanvasTextBox> = emptyList(),
    val images: List<CanvasImageItem> = emptyList()
)

data class CanvasToolbarConfig(
    val lastPenToolName: String = DrawTool.PEN.name,
    val showQuickColors: Boolean = true,
    val showShapes: Boolean = true,
    val showLasso: Boolean = true,
    val showTextBox: Boolean = false,
    val showInsert: Boolean = true,
    val showPanZoom: Boolean = false,
    val autoHideWhileDrawing: Boolean = true,
    val recentColors: List<String> = listOf("#161C24", "#1B3B5A", "#D94E34", "#2A9D8F")
) {
    val lastPenTool: DrawTool
        get() = DrawTool.entries.firstOrNull { it.name == lastPenToolName }
            ?.takeIf { it in listOf(DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER) }
            ?: DrawTool.PEN
}

internal class CanvasOverlayStore(private val context: Context) {
    private val overlaysDir = File(context.filesDir, "aline_canvas_overlays").apply { mkdirs() }
    private val imagesRoot = File(context.filesDir, "aline_canvas_images").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("aline_canvas_themes", Context.MODE_PRIVATE)

    fun loadPaperTheme(noteId: String, systemDark: Boolean): CanvasPaperTheme {
        val saved = prefs.getString("theme_$noteId", null)
        return if (saved != null) {
            CanvasPaperTheme.fromKey(saved)
        } else {
            if (systemDark) CanvasPaperTheme.CLASSIC_WHITE else CanvasPaperTheme.CLASSIC_WHITE
        }
    }

    fun savePaperTheme(noteId: String, theme: CanvasPaperTheme) {
        prefs.edit().putString("theme_$noteId", theme.key).apply()
    }

    fun loadToolbarConfig(): CanvasToolbarConfig {
        val raw = prefs.getString("toolbar_config_v1", null) ?: return CanvasToolbarConfig()
        return runCatching {
            val o = JSONObject(raw)
            val colsArr = o.optJSONArray("recentColors")
            val cols = if (colsArr != null && colsArr.length() > 0) {
                (0 until colsArr.length()).mapNotNull { idx -> colsArr.optString(idx).takeIf { it.isNotBlank() } }
            } else {
                listOf("#161C24", "#1B3B5A", "#D94E34", "#2A9D8F")
            }
            CanvasToolbarConfig(
                lastPenToolName = o.optString("lastPen", DrawTool.PEN.name),
                showQuickColors = o.optBoolean("quickColors", true),
                showShapes = o.optBoolean("shapes", true),
                showLasso = o.optBoolean("lasso", true),
                showTextBox = o.optBoolean("textBox", false),
                showInsert = o.optBoolean("insert", true),
                showPanZoom = o.optBoolean("panZoom", false),
                autoHideWhileDrawing = o.optBoolean("autoHide", true),
                recentColors = cols
            )
        }.getOrDefault(CanvasToolbarConfig())
    }

    fun saveToolbarConfig(config: CanvasToolbarConfig) {
        runCatching {
            val o = JSONObject().apply {
                put("lastPen", config.lastPenToolName)
                put("quickColors", config.showQuickColors)
                put("shapes", config.showShapes)
                put("lasso", config.showLasso)
                put("textBox", config.showTextBox)
                put("insert", config.showInsert)
                put("panZoom", config.showPanZoom)
                put("autoHide", config.autoHideWhileDrawing)
                put("recentColors", JSONArray(config.recentColors.take(4)))
            }
            prefs.edit().putString("toolbar_config_v1", o.toString()).apply()
        }
    }

    private fun overlayFile(noteId: String): File = File(overlaysDir, "${noteId}.json")

    fun loadAllOverlays(noteId: String): Map<Int, CanvasPageOverlays> {
        val file = overlayFile(noteId)
        if (!file.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(file.readText())
            val pagesObj = root.optJSONObject("pages") ?: return emptyMap()
            val result = mutableMapOf<Int, CanvasPageOverlays>()
            pagesObj.keys().forEach { key ->
                val pageIdx = key.toIntOrNull() ?: return@forEach
                val pageJson = pagesObj.optJSONObject(key) ?: return@forEach
                val textsArr = pageJson.optJSONArray("texts") ?: JSONArray()
                val imgsArr = pageJson.optJSONArray("images") ?: JSONArray()
                val texts = (0 until textsArr.length()).mapNotNull { i ->
                    val o = textsArr.optJSONObject(i) ?: return@mapNotNull null
                    CanvasTextBox(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        pageIndex = pageIdx,
                        xNorm = o.optDouble("x", 0.1).toFloat(),
                        yNorm = o.optDouble("y", 0.1).toFloat(),
                        widthNorm = o.optDouble("w", 0.42).toFloat(),
                        text = o.optString("text", ""),
                        colorHex = o.optString("color", "#161C24"),
                        fontSizeSp = o.optDouble("size", 16.0).toFloat(),
                        isBold = o.optBoolean("bold", false)
                    )
                }
                val imgs = (0 until imgsArr.length()).mapNotNull { i ->
                    val o = imgsArr.optJSONObject(i) ?: return@mapNotNull null
                    val path = o.optString("path", "")
                    if (path.isBlank() || !File(path).exists()) return@mapNotNull null
                    CanvasImageItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        pageIndex = pageIdx,
                        localPath = path,
                        xNorm = o.optDouble("x", 0.1).toFloat(),
                        yNorm = o.optDouble("y", 0.1).toFloat(),
                        widthNorm = o.optDouble("w", 0.5).toFloat(),
                        heightNorm = o.optDouble("h", 0.3).toFloat()
                    )
                }
                result[pageIdx] = CanvasPageOverlays(textBoxes = texts, images = imgs)
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveAllOverlays(noteId: String, pages: Map<Int, CanvasPageOverlays>) {
        runCatching {
            val pagesJson = JSONObject()
            pages.forEach { (pageIdx, data) ->
                if (data.textBoxes.isEmpty() && data.images.isEmpty()) return@forEach
                val pageObj = JSONObject()
                val textsArr = JSONArray()
                data.textBoxes.forEach { tb ->
                    textsArr.put(JSONObject().apply {
                        put("id", tb.id)
                        put("x", tb.xNorm.toDouble())
                        put("y", tb.yNorm.toDouble())
                        put("w", tb.widthNorm.toDouble())
                        put("text", tb.text)
                        put("color", tb.colorHex)
                        put("size", tb.fontSizeSp.toDouble())
                        put("bold", tb.isBold)
                    })
                }
                val imgsArr = JSONArray()
                data.images.forEach { im ->
                    imgsArr.put(JSONObject().apply {
                        put("id", im.id)
                        put("path", im.localPath)
                        put("x", im.xNorm.toDouble())
                        put("y", im.yNorm.toDouble())
                        put("w", im.widthNorm.toDouble())
                        put("h", im.heightNorm.toDouble())
                    })
                }
                pageObj.put("texts", textsArr)
                pageObj.put("images", imgsArr)
                pagesJson.put(pageIdx.toString(), pageObj)
            }
            val root = JSONObject().apply { put("pages", pagesJson) }
            overlayFile(noteId).writeText(root.toString())
        }
    }

    fun deletePageAndShift(noteId: String, deletedIdx: Int) {
        val current = loadAllOverlays(noteId)
        val shifted = buildMap {
            current.forEach { (pIdx, data) ->
                when {
                    pIdx < deletedIdx -> put(pIdx, data)
                    pIdx > deletedIdx -> put(
                        pIdx - 1,
                        CanvasPageOverlays(
                            textBoxes = data.textBoxes.map { it.copy(pageIndex = pIdx - 1) },
                            images = data.images.map { it.copy(pageIndex = pIdx - 1) }
                        )
                    )
                }
            }
        }
        saveAllOverlays(noteId, shifted)
    }

    fun saveCanvasBitmap(noteId: String, bitmap: Bitmap): File {
        val dir = File(imagesRoot, noteId).apply { mkdirs() }
        val file = File(dir, "canvas_img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return file
    }

    fun getNoteImageSizeTier(attachmentId: String): String =
        prefs.getString("note_img_size_$attachmentId", "MEDIUM") ?: "MEDIUM"

    fun setNoteImageSizeTier(attachmentId: String, tier: String) {
        prefs.edit().putString("note_img_size_$attachmentId", tier).apply()
    }
}
