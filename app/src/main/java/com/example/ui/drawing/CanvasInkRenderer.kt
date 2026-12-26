package com.example.ui.drawing

import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

@Stable
internal class LiveInkOverlayState {
    var activePoints by mutableStateOf<List<StrokePoint>>(emptyList())
    var eraserCursorNorm by mutableStateOf<Offset?>(null)
    var lassoPolygon by mutableStateOf<List<StrokePoint>>(emptyList())
    var isPointerDown by mutableStateOf(false)
}

internal data class PreparedCanvasStroke(
    val id: String,
    val color: Color,
    val widthPx: Float,
    val isSharp: Boolean,
    val path: Path?,
    val dotCenter: Offset?
)

internal data class PreparedTextBoxLayout(
    val item: CanvasTextBox,
    val leftPx: Float,
    val topPx: Float,
    val maxWidthPx: Int,
    val staticLayout: StaticLayout
)

internal fun buildNormalizedStrokePath(
    st: CanvasStroke,
    originX: Float,
    pageWidthPx: Float,
    basePageHeightPx: Float
): Path? {
    val pts = st.points
    if (pts.size < 2) return null

    fun pxX(nx: Float) = originX + nx * pageWidthPx
    fun pxY(ny: Float) = ny * basePageHeightPx

    val path = Path()
    val sharp = isSharpGeometricStroke(st)

    if (st.tool == DrawTool.CROSS && pts.size >= 5) {
        // Draw two clean independent diagonals without center miter spike
        path.moveTo(pxX(pts[0].x), pxY(pts[0].y))
        path.lineTo(pxX(pts[1].x), pxY(pts[1].y))
        path.moveTo(pxX(pts[3].x), pxY(pts[3].y))
        path.lineTo(pxX(pts[4].x), pxY(pts[4].y))
        return path
    }

    if (st.tool == DrawTool.ARROW && pts.size == 5) {
        // Shaft: 0 -> 1, Arrowhead chevron: 2 -> 1 -> 4
        path.moveTo(pxX(pts[0].x), pxY(pts[0].y))
        path.lineTo(pxX(pts[1].x), pxY(pts[1].y))
        path.moveTo(pxX(pts[2].x), pxY(pts[2].y))
        path.lineTo(pxX(pts[1].x), pxY(pts[1].y))
        path.lineTo(pxX(pts[4].x), pxY(pts[4].y))
        return path
    }

    if (st.tool == DrawTool.DOUBLE_ARROW && pts.size == 8) {
        // Start head: 0 -> 1 -> 2, Shaft: 1 -> 4, End head: 5 -> 4 -> 7
        path.moveTo(pxX(pts[0].x), pxY(pts[0].y))
        path.lineTo(pxX(pts[1].x), pxY(pts[1].y))
        path.lineTo(pxX(pts[2].x), pxY(pts[2].y))
        path.moveTo(pxX(pts[1].x), pxY(pts[1].y))
        path.lineTo(pxX(pts[4].x), pxY(pts[4].y))
        path.moveTo(pxX(pts[5].x), pxY(pts[5].y))
        path.lineTo(pxX(pts[4].x), pxY(pts[4].y))
        path.lineTo(pxX(pts[7].x), pxY(pts[7].y))
        return path
    }

    val closedPoly = sharp && st.tool !in listOf(
        DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
        DrawTool.ZIGZAG, DrawTool.CHECKMARK, DrawTool.CROSS
    ) && isClosedPolygonPoints(pts)

    path.moveTo(pxX(pts[0].x), pxY(pts[0].y))
    if (sharp) {
        val endIdx = if (closedPoly) pts.size - 1 else pts.size
        for (i in 1 until endIdx) {
            path.lineTo(pxX(pts[i].x), pxY(pts[i].y))
        }
        if (closedPoly) path.close()
    } else {
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val mx = pxX((prev.x + curr.x) / 2f)
            val my = pxY((prev.y + curr.y) / 2f)
            path.quadraticTo(pxX(prev.x), pxY(prev.y), mx, my)
        }
        path.lineTo(pxX(pts.last().x), pxY(pts.last().y))
    }
    return path
}

internal fun parseHexColorFast(hex: String, fallback: Color = Color.Black): Color {
    val clean = hex.trim().removePrefix("#")
    val value = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color((0xFF000000L or value).toInt())
        8 -> Color(value.toInt())
        else -> fallback
    }
}

internal fun prepareCanvasStrokes(
    strokes: List<CanvasStroke>,
    originX: Float,
    pageWidthPx: Float,
    basePageHeightPx: Float
): List<PreparedCanvasStroke> {
    if (strokes.isEmpty()) return emptyList()
    return strokes.map { st ->
        val baseColor = parseHexColorFast(st.colorHex)
        val drawColor = baseColor.copy(alpha = st.alpha.coerceIn(0.15f, 1f))
        var pSum = 0f
        st.points.forEach { pSum += it.pressure }
        val avgPressure = if (st.points.isNotEmpty()) (pSum / st.points.size).coerceIn(0.5f, 1.5f) else 1f
        val widthPx = st.strokeWidth * avgPressure
        val sharp = isSharpGeometricStroke(st)
        if (st.points.size == 1) {
            PreparedCanvasStroke(
                id = st.id,
                color = drawColor,
                widthPx = widthPx,
                isSharp = sharp,
                path = null,
                dotCenter = Offset(originX + st.points[0].x * pageWidthPx, st.points[0].y * basePageHeightPx)
            )
        } else {
            PreparedCanvasStroke(
                id = st.id,
                color = drawColor,
                widthPx = widthPx,
                isSharp = sharp,
                path = buildNormalizedStrokePath(st, originX, pageWidthPx, basePageHeightPx),
                dotCenter = null
            )
        }
    }
}

internal fun prepareTextBoxLayouts(
    textBoxes: List<CanvasTextBox>,
    originX: Float,
    pageWidthPx: Float,
    basePageHeightPx: Float
): List<PreparedTextBoxLayout> {
    if (textBoxes.isEmpty()) return emptyList()
    return textBoxes.map { tb ->
        val left = originX + tb.xNorm * pageWidthPx
        val top = tb.yNorm * basePageHeightPx
        val maxW = (tb.widthNorm * pageWidthPx).toInt().coerceAtLeast(80)
        val tp = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = runCatching { android.graphics.Color.parseColor(tb.colorHex) }.getOrDefault(android.graphics.Color.BLACK)
            textSize = tb.fontSizeSp * (pageWidthPx / 500f)
            typeface = if (tb.isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val layout = StaticLayout.Builder.obtain(tb.text, 0, tb.text.length, tp, maxW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
        PreparedTextBoxLayout(
            item = tb,
            leftPx = left,
            topPx = top,
            maxWidthPx = maxW,
            staticLayout = layout
        )
    }
}

internal fun DrawScope.drawPreparedStroke(
    st: PreparedCanvasStroke,
    highlighted: Boolean
) {
    val dot = st.dotCenter
    if (dot != null) {
        if (highlighted) drawCircle(Color(0x55FF6B4A), radius = st.widthPx + 8f, center = dot)
        drawCircle(st.color, radius = st.widthPx * 0.55f, center = dot)
        return
    }
    val p = st.path ?: return
    val joinStyle = if (st.isSharp) StrokeJoin.Miter else StrokeJoin.Round
    if (highlighted) {
        drawPath(
            path = p,
            color = Color(0x441B3B5A),
            style = Stroke(width = st.widthPx + 12f, miter = 4f, cap = StrokeCap.Round, join = joinStyle)
        )
    }
    drawPath(
        path = p,
        color = st.color,
        style = Stroke(width = st.widthPx, miter = 4f, cap = StrokeCap.Round, join = joinStyle)
    )
}

internal fun DrawScope.drawLiveStroke(
    st: CanvasStroke,
    originX: Float,
    pageWidthPx: Float,
    basePageHeightPx: Float
) {
    if (st.points.isEmpty()) return
    val baseColor = parseHexColorFast(st.colorHex)
    val drawColor = baseColor.copy(alpha = st.alpha.coerceIn(0.15f, 1f))
    var pSum = 0f
    st.points.forEach { pSum += it.pressure }
    val avgPressure = (pSum / st.points.size).coerceIn(0.5f, 1.5f)
    val widthPx = st.strokeWidth * avgPressure
    if (st.points.size == 1) {
        drawCircle(
            color = drawColor,
            radius = widthPx * 0.55f,
            center = Offset(originX + st.points[0].x * pageWidthPx, st.points[0].y * basePageHeightPx)
        )
        return
    }
    val path = buildNormalizedStrokePath(st, originX, pageWidthPx, basePageHeightPx) ?: return
    val sharp = isSharpGeometricStroke(st)
    drawPath(
        path = path,
        color = drawColor,
        style = Stroke(
            width = widthPx,
            miter = 4f,
            cap = StrokeCap.Round,
            join = if (sharp) StrokeJoin.Miter else StrokeJoin.Round
        )
    )
}

internal fun DrawScope.drawShapePreviewVector(
    tool: DrawTool,
    pts: List<StrokePoint>,
    tint: Color,
    strokeWidthPx: Float = 3.2f
) {
    if (pts.size < 2) return
    val path = Path()
    val sharp = tool in listOf(
        DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
        DrawTool.RECTANGLE, DrawTool.TRIANGLE, DrawTool.RIGHT_TRIANGLE,
        DrawTool.DIAMOND, DrawTool.PENTAGON, DrawTool.HEXAGON,
        DrawTool.STAR, DrawTool.ZIGZAG, DrawTool.CHECKMARK, DrawTool.CROSS
    )
    when {
        tool == DrawTool.CROSS && pts.size >= 5 -> {
            path.moveTo(pts[0].x * size.width, pts[0].y * size.height)
            path.lineTo(pts[1].x * size.width, pts[1].y * size.height)
            path.moveTo(pts[3].x * size.width, pts[3].y * size.height)
            path.lineTo(pts[4].x * size.width, pts[4].y * size.height)
        }
        tool == DrawTool.ARROW && pts.size == 5 -> {
            path.moveTo(pts[0].x * size.width, pts[0].y * size.height)
            path.lineTo(pts[1].x * size.width, pts[1].y * size.height)
            path.moveTo(pts[2].x * size.width, pts[2].y * size.height)
            path.lineTo(pts[1].x * size.width, pts[1].y * size.height)
            path.lineTo(pts[4].x * size.width, pts[4].y * size.height)
        }
        tool == DrawTool.DOUBLE_ARROW && pts.size == 8 -> {
            path.moveTo(pts[0].x * size.width, pts[0].y * size.height)
            path.lineTo(pts[1].x * size.width, pts[1].y * size.height)
            path.lineTo(pts[2].x * size.width, pts[2].y * size.height)
            path.moveTo(pts[1].x * size.width, pts[1].y * size.height)
            path.lineTo(pts[4].x * size.width, pts[4].y * size.height)
            path.moveTo(pts[5].x * size.width, pts[5].y * size.height)
            path.lineTo(pts[4].x * size.width, pts[4].y * size.height)
            path.lineTo(pts[7].x * size.width, pts[7].y * size.height)
        }
        else -> {
            val closedPoly = sharp && tool !in listOf(
                DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
                DrawTool.ZIGZAG, DrawTool.CHECKMARK, DrawTool.CROSS
            ) && isClosedPolygonPoints(pts)
            val endIdx = if (closedPoly) pts.size - 1 else pts.size
            path.moveTo(pts[0].x * size.width, pts[0].y * size.height)
            for (i in 1 until endIdx) {
                path.lineTo(pts[i].x * size.width, pts[i].y * size.height)
            }
            if (closedPoly) path.close()
        }
    }
    drawPath(
        path = path,
        color = tint,
        style = Stroke(
            width = strokeWidthPx,
            miter = 4f,
            cap = StrokeCap.Round,
            join = if (sharp) StrokeJoin.Miter else StrokeJoin.Round
        )
    )
}
