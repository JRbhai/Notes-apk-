package com.example.ui.drawing

import android.graphics.Bitmap
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class DrawTool(val label: String) {
    PEN("Pen"),
    PENCIL("Pencil"),
    BRUSH("Brush"),
    HIGHLIGHTER("Highlighter"),
    ERASER_STROKE("Stroke Eraser"),
    ERASER_PARTIAL("Partial Eraser"),
    LASSO("Lasso"),
    LINE("Line"),
    ARROW("Arrow"),
    DOUBLE_ARROW("2-Way Arrow"),
    CIRCLE("Circle"),
    OVAL("Oval"),
    RECTANGLE("Rect"),
    ROUNDED_RECT("Rounded"),
    TRIANGLE("Triangle"),
    RIGHT_TRIANGLE("Right Tri"),
    DIAMOND("Diamond"),
    PENTAGON("Pentagon"),
    HEXAGON("Hexagon"),
    STAR("Star"),
    HEART("Heart"),
    WAVE("Wave"),
    ZIGZAG("Zigzag"),
    CLOUD("Cloud"),
    CHECKMARK("Tick"),
    CROSS("Cross"),
    TEXT_BOX("Text Box"),
    PAN("Pan")
}

internal fun isDirectShapeTool(tool: DrawTool): Boolean = tool in listOf(
    DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
    DrawTool.CIRCLE, DrawTool.OVAL, DrawTool.RECTANGLE, DrawTool.ROUNDED_RECT,
    DrawTool.TRIANGLE, DrawTool.RIGHT_TRIANGLE, DrawTool.DIAMOND,
    DrawTool.PENTAGON, DrawTool.HEXAGON, DrawTool.STAR, DrawTool.HEART,
    DrawTool.WAVE, DrawTool.ZIGZAG, DrawTool.CLOUD, DrawTool.CHECKMARK, DrawTool.CROSS
)

enum class CanvasSmartMode(val label: String) {
    FREEHAND("Normal"),
    AUTO_SHAPE("Auto Shape"),
    WRITE_TO_TEXT("Write Text")
}

enum class SnappedShapeKind {
    NONE, LINE, CIRCLE, RECTANGLE, TRIANGLE
}

enum class ResizeHandle {
    MOVE,
    LINE_START,
    LINE_END,
    TOP_LEFT,
    TOP,
    TOP_RIGHT,
    RIGHT,
    BOTTOM_RIGHT,
    BOTTOM,
    BOTTOM_LEFT,
    LEFT
}

data class StrokePoint(val x: Float, val y: Float, val pressure: Float = 1f)

data class CanvasStroke(
    val id: String = UUID.randomUUID().toString(),
    val tool: DrawTool,
    val colorHex: String,
    val strokeWidth: Float,
    val alpha: Float,
    val points: List<StrokePoint>
)

data class SelectionBounds(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val isTwoPointLine: Boolean,
    val lineStart: StrokePoint? = null,
    val lineEnd: StrokePoint? = null
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0.02f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0.02f)
}

data class ShapeSnapResult(
    val points: List<StrokePoint>,
    val kind: SnappedShapeKind
)

internal const val NOTEBOOK_PAGE_ASPECT = 0.75f // Fixed 3:4 portrait paper aspect so Portrait/Landscape never squashes strokes

internal data class PageViewportMetrics(
    val pageWidthPx: Float,
    val basePageHeightPx: Float,
    val totalPageHeightPx: Float,
    val originX: Float
)

internal fun computePageViewportMetrics(
    canvasSize: IntSize,
    pageHeightScale: Float = 1f,
    isFocusMode: Boolean = false
): PageViewportMetrics {
    val cw = canvasSize.width.coerceAtLeast(100).toFloat()
    val ch = canvasSize.height.coerceAtLeast(100).toFloat()
    val isWideLandscape = cw > ch * 1.15f
    val pageW = when {
        isFocusMode -> cw
        isWideLandscape -> cw * 0.990f
        else -> cw * 0.996f
    }
    val baseH = pageW / NOTEBOOK_PAGE_ASPECT
    val totalH = baseH * pageHeightScale.coerceIn(1f, 8f)
    val originX = (cw - pageW) / 2f
    return PageViewportMetrics(
        pageWidthPx = pageW,
        basePageHeightPx = baseH,
        totalPageHeightPx = totalH,
        originX = originX
    )
}

internal fun screenToNormalized(
    pos: Offset,
    canvasSize: IntSize,
    zoom: Float,
    pan: Offset,
    pageHeightScale: Float = 1f,
    isFocusMode: Boolean = false
): Offset {
    val m = computePageViewportMetrics(canvasSize, pageHeightScale, isFocusMode)
    val cx = (pos.x - pan.x) / zoom
    val cy = (pos.y - pan.y) / zoom
    return Offset(
        ((cx - m.originX) / m.pageWidthPx).coerceIn(0f, 1f),
        (cy / m.basePageHeightPx).coerceIn(0f, pageHeightScale.coerceIn(1f, 8f))
    )
}

internal fun snapToRuler(pt: Offset, rulerYNorm: Float, @Suppress("UNUSED_PARAMETER") angleDeg: Float): Offset {
    return if (abs(pt.y - rulerYNorm) < 0.045f) Offset(pt.x, rulerYNorm) else pt
}

internal fun splitStrokeOutsideRadius(stroke: CanvasStroke, cx: Float, cy: Float, radius: Float): List<CanvasStroke> {
    val result = mutableListOf<CanvasStroke>()
    var bucket = mutableListOf<StrokePoint>()
    for (p in stroke.points) {
        if (hypot(p.x - cx, p.y - cy) > radius) {
            bucket.add(p)
        } else {
            if (bucket.size >= 2) result.add(stroke.copy(id = UUID.randomUUID().toString(), points = bucket))
            bucket = mutableListOf()
        }
    }
    if (bucket.size >= 2) result.add(stroke.copy(id = UUID.randomUUID().toString(), points = bucket))
    return result
}

internal fun buildLinePoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> = listOf(a, b)

internal fun buildArrowPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val angle = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
    val headLen = 0.04
    val p1 = StrokePoint((b.x - headLen * cos(angle - PI / 6)).toFloat(), (b.y - headLen * sin(angle - PI / 6)).toFloat())
    val p2 = StrokePoint((b.x - headLen * cos(angle + PI / 6)).toFloat(), (b.y - headLen * sin(angle + PI / 6)).toFloat())
    return listOf(a, b, p1, b, p2)
}

internal fun buildDoubleArrowPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val angleF = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
    val angleR = angleF + PI
    val headLen = 0.036
    val a1 = StrokePoint((a.x - headLen * cos(angleR - PI / 6)).toFloat(), (a.y - headLen * sin(angleR - PI / 6)).toFloat())
    val a2 = StrokePoint((a.x - headLen * cos(angleR + PI / 6)).toFloat(), (a.y - headLen * sin(angleR + PI / 6)).toFloat())
    val b1 = StrokePoint((b.x - headLen * cos(angleF - PI / 6)).toFloat(), (b.y - headLen * sin(angleF - PI / 6)).toFloat())
    val b2 = StrokePoint((b.x - headLen * cos(angleF + PI / 6)).toFloat(), (b.y - headLen * sin(angleF + PI / 6)).toFloat())
    return listOf(a1, a, a2, a, b, b1, b, b2)
}

internal fun buildRectPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    return listOf(
        StrokePoint(minX, minY),
        StrokePoint(maxX, minY),
        StrokePoint(maxX, maxY),
        StrokePoint(minX, maxY),
        StrokePoint(minX, minY)
    )
}

internal fun buildRoundedRectPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = (maxX - minX).coerceAtLeast(0.01f)
    val h = (maxY - minY).coerceAtLeast(0.01f)
    val r = min(w, h) * 0.24f
    val pts = mutableListOf<StrokePoint>()
    val corners = listOf(
        Triple(maxX - r, minY + r, -PI / 2.0),
        Triple(maxX - r, maxY - r, 0.0),
        Triple(minX + r, maxY - r, PI / 2.0),
        Triple(minX + r, minY + r, PI)
    )
    corners.forEach { (cx, cy, startAng) ->
        for (step in 0..5) {
            val ang = startAng + (step / 5.0) * (PI / 2.0)
            pts.add(StrokePoint((cx + r * cos(ang)).toFloat(), (cy + r * sin(ang)).toFloat()))
        }
    }
    pts.add(pts.first())
    return pts
}

internal fun buildTrianglePoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val top = StrokePoint((a.x + b.x) / 2f, min(a.y, b.y))
    val br = StrokePoint(max(a.x, b.x), max(a.y, b.y))
    val bl = StrokePoint(min(a.x, b.x), max(a.y, b.y))
    return listOf(top, br, bl, top)
}

internal fun buildRightTrianglePoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    return listOf(
        StrokePoint(minX, minY),
        StrokePoint(maxX, maxY),
        StrokePoint(minX, maxY),
        StrokePoint(minX, minY)
    )
}

internal fun buildDiamondPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val cx = (a.x + b.x) / 2f
    val cy = (a.y + b.y) / 2f
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val top = StrokePoint(cx, minY)
    return listOf(top, StrokePoint(maxX, cy), StrokePoint(cx, maxY), StrokePoint(minX, cy), top)
}

internal fun buildPolygonPoints(a: StrokePoint, b: StrokePoint, sides: Int): List<StrokePoint> {
    val cx = (a.x + b.x) / 2f
    val cy = (a.y + b.y) / 2f
    val rx = (abs(b.x - a.x) / 2f).coerceAtLeast(0.01f)
    val ry = (abs(b.y - a.y) / 2f).coerceAtLeast(0.01f)
    return (0..sides).map { i ->
        val ang = -PI / 2.0 + (2.0 * PI * (i % sides)) / sides
        StrokePoint((cx + rx * cos(ang)).toFloat(), (cy + ry * sin(ang)).toFloat())
    }
}

internal fun buildStarPoints(a: StrokePoint, b: StrokePoint, spikes: Int = 5): List<StrokePoint> {
    val cx = (a.x + b.x) / 2f
    val cy = (a.y + b.y) / 2f
    val rxOuter = (abs(b.x - a.x) / 2f).coerceAtLeast(0.01f)
    val ryOuter = (abs(b.y - a.y) / 2f).coerceAtLeast(0.01f)
    val rxInner = rxOuter * 0.42f
    val ryInner = ryOuter * 0.42f
    val totalVerts = spikes * 2
    return (0..totalVerts).map { i ->
        val isOuter = i % 2 == 0
        val rx = if (isOuter) rxOuter else rxInner
        val ry = if (isOuter) ryOuter else ryInner
        val ang = -PI / 2.0 + (PI * i) / spikes
        StrokePoint((cx + rx * cos(ang)).toFloat(), (cy + ry * sin(ang)).toFloat())
    }
}

internal fun buildHeartPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = (maxX - minX).coerceAtLeast(0.02f)
    val h = (maxY - minY).coerceAtLeast(0.02f)
    val raw = (0..48).map { i ->
        val t = (i / 48.0) * 2.0 * PI
        val x = 16.0 * sin(t) * sin(t) * sin(t)
        val y = -(13.0 * cos(t) - 5.0 * cos(2.0 * t) - 2.0 * cos(3.0 * t) - cos(4.0 * t))
        x.toFloat() to y.toFloat()
    }
    val rMinX = raw.minOf { it.first }
    val rMaxX = raw.maxOf { it.first }
    val rMinY = raw.minOf { it.second }
    val rMaxY = raw.maxOf { it.second }
    val rw = (rMaxX - rMinX).coerceAtLeast(1e-4f)
    val rh = (rMaxY - rMinY).coerceAtLeast(1e-4f)
    return raw.map { (rx, ry) ->
        StrokePoint(
            minX + ((rx - rMinX) / rw) * w,
            minY + ((ry - rMinY) / rh) * h
        )
    }
}

internal fun buildWavePoints(a: StrokePoint, b: StrokePoint, cycles: Int = 3): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = maxX - minX
    val h = maxY - minY
    val steps = 48
    return if (h > w * 1.45f) {
        val cx = (minX + maxX) / 2f
        val amp = max(w / 2f, 0.025f)
        (0..steps).map { i ->
            val t = i.toFloat() / steps
            val y = minY + t * h
            val x = cx + amp * sin(t * cycles * 2.0 * PI).toFloat()
            StrokePoint(x, y)
        }
    } else {
        val cy = (minY + maxY) / 2f
        val amp = max(h / 2f, 0.025f)
        (0..steps).map { i ->
            val t = i.toFloat() / steps
            val x = minX + t * max(w, 0.02f)
            val y = cy - amp * sin(t * cycles * 2.0 * PI).toFloat()
            StrokePoint(x, y)
        }
    }
}

internal fun buildZigzagPoints(a: StrokePoint, b: StrokePoint, peaks: Int = 7): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = maxX - minX
    val h = maxY - minY
    return if (h > w * 1.45f) {
        val amp = max(w / 2f, 0.025f)
        val cx = (minX + maxX) / 2f
        (0..peaks).map { i ->
            val t = i.toFloat() / peaks
            val y = minY + t * h
            val x = when {
                i == 0 || i == peaks -> cx
                i % 2 == 1 -> cx + amp
                else -> cx - amp
            }
            StrokePoint(x, y)
        }
    } else {
        val amp = max(h / 2f, 0.025f)
        val cy = (minY + maxY) / 2f
        (0..peaks).map { i ->
            val t = i.toFloat() / peaks
            val x = minX + t * max(w, 0.02f)
            val y = when {
                i == 0 || i == peaks -> cy
                i % 2 == 1 -> cy - amp
                else -> cy + amp
            }
            StrokePoint(x, y)
        }
    }
}

internal fun buildCloudPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = (maxX - minX).coerceAtLeast(0.02f)
    val h = (maxY - minY).coerceAtLeast(0.02f)
    val lobes = listOf(
        Triple(0.24f, 0.62f, 0.22f) to (PI * 0.65..PI * 1.45),
        Triple(0.38f, 0.36f, 0.24f) to (PI * 1.05..PI * 1.85),
        Triple(0.62f, 0.36f, 0.24f) to (PI * 1.15..PI * 1.95),
        Triple(0.78f, 0.60f, 0.21f) to (PI * 1.55..PI * 2.35)
    )
    val pts = mutableListOf<StrokePoint>()
    pts.add(StrokePoint(minX + 0.18f * w, minY + 0.84f * h))
    lobes.forEach { (center, range) ->
        val (cx, cy, r) = center
        for (i in 0..8) {
            val ang = range.start + (i / 8.0) * (range.endInclusive - range.start)
            pts.add(
                StrokePoint(
                    minX + (cx + r * cos(ang).toFloat()) * w,
                    minY + (cy + r * sin(ang).toFloat()) * h
                )
            )
        }
    }
    pts.add(StrokePoint(minX + 0.78f * w, minY + 0.84f * h))
    pts.add(pts.first())
    return pts
}

internal fun buildCheckmarkPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val w = (maxX - minX).coerceAtLeast(0.02f)
    val h = (maxY - minY).coerceAtLeast(0.02f)
    return listOf(
        StrokePoint(minX, minY + h * 0.56f),
        StrokePoint(minX + w * 0.38f, maxY),
        StrokePoint(maxX, minY)
    )
}

internal fun buildCrossPoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val minX = min(a.x, b.x)
    val maxX = max(a.x, b.x)
    val minY = min(a.y, b.y)
    val maxY = max(a.y, b.y)
    val mid = StrokePoint((minX + maxX) / 2f, (minY + maxY) / 2f)
    return listOf(
        StrokePoint(minX, minY),
        StrokePoint(maxX, maxY),
        mid,
        StrokePoint(maxX, minY),
        StrokePoint(minX, maxY)
    )
}

internal fun buildShapePointsForTool(tool: DrawTool, a: StrokePoint, b: StrokePoint): List<StrokePoint> = when (tool) {
    DrawTool.LINE -> buildLinePoints(a, b)
    DrawTool.ARROW -> buildArrowPoints(a, b)
    DrawTool.DOUBLE_ARROW -> buildDoubleArrowPoints(a, b)
    DrawTool.CIRCLE, DrawTool.OVAL -> buildCirclePoints(a, b)
    DrawTool.RECTANGLE -> buildRectPoints(a, b)
    DrawTool.ROUNDED_RECT -> buildRoundedRectPoints(a, b)
    DrawTool.TRIANGLE -> buildTrianglePoints(a, b)
    DrawTool.RIGHT_TRIANGLE -> buildRightTrianglePoints(a, b)
    DrawTool.DIAMOND -> buildDiamondPoints(a, b)
    DrawTool.PENTAGON -> buildPolygonPoints(a, b, 5)
    DrawTool.HEXAGON -> buildPolygonPoints(a, b, 6)
    DrawTool.STAR -> buildStarPoints(a, b, 5)
    DrawTool.HEART -> buildHeartPoints(a, b)
    DrawTool.WAVE -> buildWavePoints(a, b, 3)
    DrawTool.ZIGZAG -> buildZigzagPoints(a, b, 7)
    DrawTool.CLOUD -> buildCloudPoints(a, b)
    DrawTool.CHECKMARK -> buildCheckmarkPoints(a, b)
    DrawTool.CROSS -> buildCrossPoints(a, b)
    else -> listOf(a, b)
}

internal fun buildCirclePoints(a: StrokePoint, b: StrokePoint): List<StrokePoint> {
    val cx = (a.x + b.x) / 2f
    val cy = (a.y + b.y) / 2f
    val rx = abs(b.x - a.x) / 2f
    val ry = abs(b.y - a.y) / 2f
    return (0..40).map { deg ->
        val rad = deg * 9.0 * PI / 180.0
        StrokePoint((cx + rx * cos(rad)).toFloat(), (cy + ry * sin(rad)).toFloat())
    }
}

private data class Vec2(val x: Float, val y: Float)

private fun distToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq < 1e-8f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * dx
    val projY = a.y + t * dy
    return hypot(p.x - projX, p.y - projY)
}

private fun segmentIntersection(a1: Vec2, a2: Vec2, b1: Vec2, b2: Vec2): Vec2? {
    val dax = a2.x - a1.x
    val day = a2.y - a1.y
    val dbx = b2.x - b1.x
    val dby = b2.y - b1.y
    val denom = dax * dby - day * dbx
    if (abs(denom) < 1e-7f) return null
    val dx = b1.x - a1.x
    val dy = b1.y - a1.y
    val t = (dx * dby - dy * dbx) / denom
    val u = (dx * day - dy * dax) / denom
    return if (t in 0f..1f && u in 0f..1f) {
        Vec2(a1.x + t * dax, a1.y + t * day)
    } else null
}

private fun trimOvershootLoop(ptsA: List<Vec2>): List<Vec2> {
    if (ptsA.size < 10) return ptsA
    val startLimit = (ptsA.size * 0.25f).toInt().coerceAtLeast(2)
    val endStart = (ptsA.size * 0.75f).toInt().coerceAtMost(ptsA.size - 2)
    val minKeep = (ptsA.size * 0.55f).toInt().coerceAtLeast(6)
    for (i in 0 until startLimit) {
        for (j in ptsA.size - 2 downTo endStart) {
            if (j <= i + 3) continue
            val hit = segmentIntersection(ptsA[i], ptsA[i + 1], ptsA[j], ptsA[j + 1])
            if (hit != null) {
                val inner = ptsA.subList(i + 1, j + 1)
                if (inner.size >= minKeep) {
                    return listOf(hit) + inner + listOf(hit)
                }
            }
        }
    }
    return ptsA
}

private fun hasComplexSelfIntersections(sampled: List<Vec2>): Boolean {
    if (sampled.size < 8) return false
    var hits = 0
    val n = sampled.size
    for (i in 0 until n - 3) {
        for (j in i + 2 until n - 1) {
            // Skip closing junction near start/end
            if (i <= 1 && j >= n - 3) continue
            if (segmentIntersection(sampled[i], sampled[i + 1], sampled[j], sampled[j + 1]) != null) {
                hits++
                if (hits >= 1) return true
            }
        }
    }
    return false
}

internal fun isClosedPolygonPoints(points: List<StrokePoint>): Boolean {
    if (points.size < 4) return false
    val f = points.first()
    val l = points.last()
    return hypot(l.x - f.x, l.y - f.y) < 0.003f
}

internal fun isSharpGeometricStroke(st: CanvasStroke): Boolean {
    if (st.tool in listOf(
            DrawTool.LINE, DrawTool.ARROW, DrawTool.DOUBLE_ARROW,
            DrawTool.RECTANGLE, DrawTool.TRIANGLE, DrawTool.RIGHT_TRIANGLE,
            DrawTool.DIAMOND, DrawTool.PENTAGON, DrawTool.HEXAGON,
            DrawTool.STAR, DrawTool.ZIGZAG, DrawTool.CHECKMARK, DrawTool.CROSS
        )
    ) return true
    if (st.points.size == 2) return true
    if (st.points.size in 4..6 && isClosedPolygonPoints(st.points)) return true
    return false
}

internal fun recognizeAndSnapShape(
    points: List<StrokePoint>,
    aspectRatio: Float = NOTEBOOK_PAGE_ASPECT,
    maxYNorm: Float = 1f
): ShapeSnapResult {
    if (points.size < 5) return ShapeSnapResult(points, SnappedShapeKind.NONE)

    val aspect = aspectRatio.coerceIn(0.35f, 2.5f)
    val ptsA = points.map { Vec2(it.x * aspect, it.y) }
    val firstA = ptsA.first()
    val lastA = ptsA.last()

    var pathLenA = 0f
    for (i in 1 until ptsA.size) {
        pathLenA += hypot(ptsA[i].x - ptsA[i - 1].x, ptsA[i].y - ptsA[i - 1].y)
    }
    val minAx = ptsA.minOf { it.x }
    val maxAx = ptsA.maxOf { it.x }
    val minAy = ptsA.minOf { it.y }
    val maxAy = ptsA.maxOf { it.y }
    val wA = (maxAx - minAx).coerceAtLeast(1e-4f)
    val hA = (maxAy - minAy).coerceAtLeast(1e-4f)
    val diagA = hypot(wA, hA)

    if (pathLenA < 0.03f || diagA < 0.025f) return ShapeSnapResult(points, SnappedShapeKind.NONE)

    val directDistA = hypot(lastA.x - firstA.x, lastA.y - firstA.y)

    // 1. Straight Line Detection (catches crooked/wobbly hand-drawn lines!)
    val perpDists = ptsA.map { distToSegment(it, firstA, lastA) }
    val avgPerp = perpDists.average().toFloat()
    val maxPerp = perpDists.maxOrNull() ?: 0f
    val isStraightLine = directDistA > diagA * 0.56f &&
        ((avgPerp < directDistA * 0.09f && maxPerp < directDistA * 0.22f) || directDistA / pathLenA > 0.78f)

    if (isStraightLine) {
        var x1 = points.first().x
        var y1 = points.first().y
        var x2 = points.last().x
        var y2 = points.last().y
        val dxA = abs(lastA.x - firstA.x)
        val dyA = abs(lastA.y - firstA.y)
        if (dyA < dxA * 0.096f) { // within ~5.5° of horizontal
            val midY = (y1 + y2) / 2f
            y1 = midY; y2 = midY
        } else if (dxA < dyA * 0.096f) { // within ~5.5° of vertical
            val midX = (x1 + x2) / 2f
            x1 = midX; x2 = midX
        }
        return ShapeSnapResult(
            points = listOf(
                StrokePoint(x1.coerceIn(0f, 1f), y1.coerceIn(0f, maxYNorm), points.first().pressure),
                StrokePoint(x2.coerceIn(0f, 1f), y2.coerceIn(0f, maxYNorm), points.last().pressure)
            ),
            kind = SnappedShapeKind.LINE
        )
    }

    // 2. Closed Shape Classification: Circle/Oval vs Triangle (any orientation) vs Rectangle/Square
    val trimmedA = trimOvershootLoop(ptsA)
    val didTrimTail = trimmedA.size != ptsA.size
    val loopFirst = trimmedA.first()
    val loopLast = trimmedA.last()
    val loopDirectDist = hypot(loopLast.x - loopFirst.x, loopLast.y - loopFirst.y)
    var loopPathLen = 0f
    for (i in 1 until trimmedA.size) {
        loopPathLen += hypot(trimmedA[i].x - trimmedA[i - 1].x, trimmedA[i].y - trimmedA[i - 1].y)
    }
    val lMinX = trimmedA.minOf { it.x }
    val lMaxX = trimmedA.maxOf { it.x }
    val lMinY = trimmedA.minOf { it.y }
    val lMaxY = trimmedA.maxOf { it.y }
    val lW = (lMaxX - lMinX).coerceAtLeast(1e-4f)
    val lH = (lMaxY - lMinY).coerceAtLeast(1e-4f)
    val lDiag = hypot(lW, lH)

    val isClosedLoop = (didTrimTail && lDiag >= 0.04f) ||
        (loopDirectDist < max(lDiag * 0.45f, loopPathLen * 0.36f) && lDiag >= 0.04f)
    if (!isClosedLoop) return ShapeSnapResult(points, SnappedShapeKind.NONE)

    // Downsample to <= 48 evenly spaced points for fast, clean geometric fitting
    val sampleCount = min(48, trimmedA.size)
    val sampled = (0 until sampleCount).map { idx ->
        val srcIdx = ((idx.toFloat() / (sampleCount - 1).coerceAtLeast(1)) * (trimmedA.size - 1)).toInt()
        trimmedA[srcIdx]
    }

    // Butterflies, figure-8s, flowers, stars cross internally — keep exact freehand!
    if (hasComplexSelfIntersections(sampled)) {
        return ShapeSnapResult(points, SnappedShapeKind.NONE)
    }

    val cxA = (lMinX + lMaxX) / 2f
    val cyA = (lMinY + lMaxY) / 2f
    val rxA = (lW / 2f).coerceAtLeast(0.01f)
    val ryA = (lH / 2f).coerceAtLeast(0.01f)

    // Fit A: Ellipse / Circle
    val radialErrors = sampled.map { p ->
        abs(hypot((p.x - cxA) / rxA, (p.y - cyA) / ryA) - 1f)
    }
    val errEllipse = radialErrors.average().toFloat()
    val maxRadialErr = radialErrors.maxOrNull() ?: 1f
    val quadrantsVisited = sampled.map { p ->
        val qx = if (p.x >= cxA) 1 else 0
        val qy = if (p.y >= cyA) 2 else 0
        qx + qy
    }.toSet().size

    // Fit B: Arbitrary-orientation Triangle via farthest-point 3-vertex simplex refinement
    var idxA = 0
    var bestD = -1f
    for (i in sampled.indices) {
        val d = hypot(sampled[i].x - sampled[0].x, sampled[i].y - sampled[0].y)
        if (d > bestD) { bestD = d; idxA = i }
    }
    var idxB = idxA
    bestD = -1f
    for (i in sampled.indices) {
        val d = hypot(sampled[i].x - sampled[idxA].x, sampled[i].y - sampled[idxA].y)
        if (d > bestD) { bestD = d; idxB = i }
    }
    var vA = sampled[idxA]
    var vB = sampled[idxB]
    var vC = sampled.maxByOrNull { distToSegment(it, vA, vB) } ?: vA
    // One refinement pass so the true 3 triangle corners snap accurately regardless of draw start
    vA = sampled.maxByOrNull { distToSegment(it, vB, vC) } ?: vA
    vB = sampled.maxByOrNull { distToSegment(it, vA, vC) } ?: vB
    vC = sampled.maxByOrNull { distToSegment(it, vA, vB) } ?: vC

    val triEdges = listOf(vA to vB, vB to vC, vC to vA)
    val triDists = sampled.map { p ->
        triEdges.minOf { (e1, e2) -> distToSegment(p, e1, e2) }
    }
    val triEdgeHitCounts = IntArray(3)
    sampled.forEach { p ->
        var bestIdx = 0
        var bestEdgeD = Float.MAX_VALUE
        for (eIdx in 0..2) {
            val d = distToSegment(p, triEdges[eIdx].first, triEdges[eIdx].second)
            if (d < bestEdgeD) { bestEdgeD = d; bestIdx = eIdx }
        }
        triEdgeHitCounts[bestIdx]++
    }
    val minTriCoverage = triEdgeHitCounts.min() / sampled.size.toFloat()
    val maxTriDistNorm = (triDists.maxOrNull() ?: lDiag) / lDiag
    val errTri = (triDists.average().toFloat() / lDiag) * 2.8f +
        (if (minTriCoverage < 0.12f || maxTriDistNorm > 0.15f) 0.25f else 0f)

    // Fit C: Axis-Aligned Rectangle / Square
    val rectEdges = listOf(
        Vec2(lMinX, lMinY) to Vec2(lMaxX, lMinY),
        Vec2(lMaxX, lMinY) to Vec2(lMaxX, lMaxY),
        Vec2(lMaxX, lMaxY) to Vec2(lMinX, lMaxY),
        Vec2(lMinX, lMaxY) to Vec2(lMinX, lMinY)
    )
    val rectDists = sampled.map { p ->
        rectEdges.minOf { (e1, e2) -> distToSegment(p, e1, e2) }
    }
    val rectEdgeHitCounts = IntArray(4)
    sampled.forEach { p ->
        var bestIdx = 0
        var bestEdgeD = Float.MAX_VALUE
        for (eIdx in 0..3) {
            val d = distToSegment(p, rectEdges[eIdx].first, rectEdges[eIdx].second)
            if (d < bestEdgeD) { bestEdgeD = d; bestIdx = eIdx }
        }
        rectEdgeHitCounts[bestIdx]++
    }
    val minRectCoverage = rectEdgeHitCounts.min() / sampled.size.toFloat()
    val maxRectDistNorm = (rectDists.maxOrNull() ?: lDiag) / lDiag
    val errRect = (rectDists.average().toFloat() / lDiag) * 2.8f +
        (if (minRectCoverage < 0.10f || maxRectDistNorm > 0.15f) 0.25f else 0f)

    val ellipseScore = if (quadrantsVisited == 4 && maxRadialErr < 0.30f) errEllipse else 1f

    val bestScore = minOf(ellipseScore, errTri, errRect)
    if (bestScore > 0.17f) return ShapeSnapResult(points, SnappedShapeKind.NONE)

    return when (bestScore) {
        errTri -> {
            val p1 = StrokePoint((vA.x / aspect).coerceIn(0f, 1f), vA.y.coerceIn(0f, maxYNorm))
            val p2 = StrokePoint((vB.x / aspect).coerceIn(0f, 1f), vB.y.coerceIn(0f, maxYNorm))
            val p3 = StrokePoint((vC.x / aspect).coerceIn(0f, 1f), vC.y.coerceIn(0f, maxYNorm))
            ShapeSnapResult(listOf(p1, p2, p3, p1), SnappedShapeKind.TRIANGLE)
        }
        errRect -> {
            val isNearlySquare = abs(lW - lH) / max(lW, lH) < 0.16f
            val finalHalfW = if (isNearlySquare) (lW + lH) / 4f else lW / 2f
            val finalHalfH = if (isNearlySquare) (lW + lH) / 4f else lH / 2f
            val a = StrokePoint(((cxA - finalHalfW) / aspect).coerceIn(0f, 1f), (cyA - finalHalfH).coerceIn(0f, maxYNorm))
            val b = StrokePoint(((cxA + finalHalfW) / aspect).coerceIn(0f, 1f), (cyA + finalHalfH).coerceIn(0f, maxYNorm))
            ShapeSnapResult(buildRectPoints(a, b), SnappedShapeKind.RECTANGLE)
        }
        else -> {
            val isNearlyCircle = abs(rxA - ryA) / max(rxA, ryA) < 0.20f
            val finalRx = if (isNearlyCircle) (rxA + ryA) / 2f else rxA
            val finalRy = if (isNearlyCircle) (rxA + ryA) / 2f else ryA
            val a = StrokePoint(((cxA - finalRx) / aspect).coerceIn(0f, 1f), (cyA - finalRy).coerceIn(0f, maxYNorm))
            val b = StrokePoint(((cxA + finalRx) / aspect).coerceIn(0f, 1f), (cyA + finalRy).coerceIn(0f, maxYNorm))
            ShapeSnapResult(buildCirclePoints(a, b), SnappedShapeKind.CIRCLE)
        }
    }
}

internal fun computeSelectionBounds(selectedStrokes: List<CanvasStroke>): SelectionBounds? {
    if (selectedStrokes.isEmpty()) return null
    val allPts = selectedStrokes.flatMap { it.points }
    if (allPts.isEmpty()) return null
    val minX = allPts.minOf { it.x }
    val maxX = allPts.maxOf { it.x }
    val minY = allPts.minOf { it.y }
    val maxY = allPts.maxOf { it.y }
    val single = selectedStrokes.singleOrNull()
    val isTwoPointLine = single != null && (
        single.tool == DrawTool.LINE ||
            single.tool == DrawTool.ARROW ||
            (single.points.size == 2)
        )
    val lineStart = if (isTwoPointLine) single.points.first() else null
    val lineEnd = if (isTwoPointLine) {
        if (single.tool == DrawTool.ARROW && single.points.size >= 2) single.points[1] else single.points.last()
    } else null
    return SelectionBounds(
        minX = minX,
        minY = minY,
        maxX = maxX,
        maxY = maxY,
        isTwoPointLine = isTwoPointLine,
        lineStart = lineStart,
        lineEnd = lineEnd
    )
}

internal fun hitTestResizeHandle(
    pt: Offset,
    bounds: SelectionBounds,
    canvasSize: IntSize,
    zoomScale: Float,
    maxYNorm: Float = 1f
): ResizeHandle? {
    val w = canvasSize.width.coerceAtLeast(1).toFloat()
    val h = canvasSize.height.coerceAtLeast(1).toFloat()
    val hitPx = 44f / zoomScale.coerceAtLeast(0.6f)
    val rx = hitPx / w
    val ry = hitPx / h

    fun near(hx: Float, hy: Float): Boolean {
        val dx = (pt.x - hx) / rx
        val dy = (pt.y - hy) / ry
        return dx * dx + dy * dy <= 1f
    }

    if (bounds.isTwoPointLine && bounds.lineStart != null && bounds.lineEnd != null) {
        if (near(bounds.lineStart.x, bounds.lineStart.y)) return ResizeHandle.LINE_START
        if (near(bounds.lineEnd.x, bounds.lineEnd.y)) return ResizeHandle.LINE_END
        val segDist = distToSegment(
            Vec2(pt.x * (w / h), pt.y),
            Vec2(bounds.lineStart.x * (w / h), bounds.lineStart.y),
            Vec2(bounds.lineEnd.x * (w / h), bounds.lineEnd.y)
        )
        return if (segDist <= ry) ResizeHandle.MOVE else null
    }

    val padX = max(0.014f, 12f / w)
    val padY = max(0.014f, 12f / h)
    val l = (bounds.minX - padX).coerceAtLeast(0f)
    val r = (bounds.maxX + padX).coerceAtMost(1f)
    val t = (bounds.minY - padY).coerceAtLeast(0f)
    val b = (bounds.maxY + padY).coerceAtMost(maxYNorm)
    val mx = (l + r) / 2f
    val my = (t + b) / 2f

    if (near(l, t)) return ResizeHandle.TOP_LEFT
    if (near(r, t)) return ResizeHandle.TOP_RIGHT
    if (near(r, b)) return ResizeHandle.BOTTOM_RIGHT
    if (near(l, b)) return ResizeHandle.BOTTOM_LEFT
    if (near(mx, t)) return ResizeHandle.TOP
    if (near(r, my)) return ResizeHandle.RIGHT
    if (near(mx, b)) return ResizeHandle.BOTTOM
    if (near(l, my)) return ResizeHandle.LEFT

    return if (pt.x in (l - rx * 0.35f)..(r + rx * 0.35f) && pt.y in (t - ry * 0.35f)..(b + ry * 0.35f)) {
        ResizeHandle.MOVE
    } else null
}

internal fun transformSelectedStrokes(
    snapshot: List<CanvasStroke>,
    selectedIds: Set<String>,
    handle: ResizeHandle,
    startNorm: Offset,
    currentNorm: Offset,
    initialBounds: SelectionBounds,
    maxYNorm: Float = 1f
): List<CanvasStroke> {
    val dx = currentNorm.x - startNorm.x
    val dy = currentNorm.y - startNorm.y
    val minSize = 0.025f

    return snapshot.map { st ->
        if (st.id !in selectedIds) return@map st

        when (handle) {
            ResizeHandle.MOVE -> {
                val clampedDx = dx.coerceIn(-initialBounds.minX, 1f - initialBounds.maxX)
                val clampedDy = dy.coerceIn(-initialBounds.minY, maxYNorm - initialBounds.maxY)
                st.copy(
                    points = st.points.map { p ->
                        StrokePoint((p.x + clampedDx).coerceIn(0f, 1f), (p.y + clampedDy).coerceIn(0f, maxYNorm), p.pressure)
                    }
                )
            }
            ResizeHandle.LINE_START -> {
                val startPt = StrokePoint(currentNorm.x.coerceIn(0f, 1f), currentNorm.y.coerceIn(0f, maxYNorm), st.points.first().pressure)
                val endPt = initialBounds.lineEnd ?: st.points.last()
                val newPts = if (st.tool == DrawTool.ARROW) buildArrowPoints(startPt, endPt) else listOf(startPt, endPt)
                st.copy(points = newPts)
            }
            ResizeHandle.LINE_END -> {
                val startPt = initialBounds.lineStart ?: st.points.first()
                val endPt = StrokePoint(currentNorm.x.coerceIn(0f, 1f), currentNorm.y.coerceIn(0f, maxYNorm), st.points.last().pressure)
                val newPts = if (st.tool == DrawTool.ARROW) buildArrowPoints(startPt, endPt) else listOf(startPt, endPt)
                st.copy(points = newPts)
            }
            else -> {
                var newMinX = initialBounds.minX
                var newMaxX = initialBounds.maxX
                var newMinY = initialBounds.minY
                var newMaxY = initialBounds.maxY

                when (handle) {
                    ResizeHandle.TOP_LEFT -> {
                        newMinX = (initialBounds.minX + dx).coerceIn(0f, initialBounds.maxX - minSize)
                        newMinY = (initialBounds.minY + dy).coerceIn(0f, initialBounds.maxY - minSize)
                    }
                    ResizeHandle.TOP -> {
                        newMinY = (initialBounds.minY + dy).coerceIn(0f, initialBounds.maxY - minSize)
                    }
                    ResizeHandle.TOP_RIGHT -> {
                        newMaxX = (initialBounds.maxX + dx).coerceIn(initialBounds.minX + minSize, 1f)
                        newMinY = (initialBounds.minY + dy).coerceIn(0f, initialBounds.maxY - minSize)
                    }
                    ResizeHandle.RIGHT -> {
                        newMaxX = (initialBounds.maxX + dx).coerceIn(initialBounds.minX + minSize, 1f)
                    }
                    ResizeHandle.BOTTOM_RIGHT -> {
                        newMaxX = (initialBounds.maxX + dx).coerceIn(initialBounds.minX + minSize, 1f)
                        newMaxY = (initialBounds.maxY + dy).coerceIn(initialBounds.minY + minSize, maxYNorm)
                    }
                    ResizeHandle.BOTTOM -> {
                        newMaxY = (initialBounds.maxY + dy).coerceIn(initialBounds.minY + minSize, maxYNorm)
                    }
                    ResizeHandle.BOTTOM_LEFT -> {
                        newMinX = (initialBounds.minX + dx).coerceIn(0f, initialBounds.maxX - minSize)
                        newMaxY = (initialBounds.maxY + dy).coerceIn(initialBounds.minY + minSize, maxYNorm)
                    }
                    ResizeHandle.LEFT -> {
                        newMinX = (initialBounds.minX + dx).coerceIn(0f, initialBounds.maxX - minSize)
                    }
                    ResizeHandle.MOVE,
                    ResizeHandle.LINE_START,
                    ResizeHandle.LINE_END -> Unit
                }

                val oldW = (initialBounds.maxX - initialBounds.minX).coerceAtLeast(1e-4f)
                val oldH = (initialBounds.maxY - initialBounds.minY).coerceAtLeast(1e-4f)
                val newW = (newMaxX - newMinX).coerceAtLeast(minSize)
                val newH = (newMaxY - newMinY).coerceAtLeast(minSize)

                st.copy(
                    points = st.points.map { p ->
                        val nx = newMinX + ((p.x - initialBounds.minX) / oldW) * newW
                        val ny = newMinY + ((p.y - initialBounds.minY) / oldH) * newH
                        StrokePoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, maxYNorm), p.pressure)
                    }
                )
            }
        }
    }
}

internal fun hitTestStroke(pt: Offset, strokes: List<CanvasStroke>, canvasSize: IntSize): CanvasStroke? {
    val w = canvasSize.width.coerceAtLeast(1).toFloat()
    val h = canvasSize.height.coerceAtLeast(1).toFloat()
    val aspect = w / h
    val ptA = Vec2(pt.x * aspect, pt.y)
    val maxDist = 28f / h

    for (st in strokes.asReversed()) {
        if (st.points.isEmpty()) continue
        if (st.points.size == 1) {
            val pA = Vec2(st.points[0].x * aspect, st.points[0].y)
            if (hypot(ptA.x - pA.x, ptA.y - pA.y) <= maxDist) return st
        } else {
            for (i in 1 until st.points.size) {
                val a = Vec2(st.points[i - 1].x * aspect, st.points[i - 1].y)
                val b = Vec2(st.points[i].x * aspect, st.points[i].y)
                if (distToSegment(ptA, a, b) <= maxDist) return st
            }
        }
    }
    return null
}

internal fun renderStrokesForOcr(
    targetStrokes: List<CanvasStroke>,
    @Suppress("UNUSED_PARAMETER") canvasSize: IntSize = IntSize(1080, 1440)
): Bitmap {
    val allPts = targetStrokes.flatMap { it.points }
    if (allPts.isEmpty()) {
        return Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
    }
    val minX = allPts.minOf { it.x }
    val maxX = allPts.maxOf { it.x }
    val minY = allPts.minOf { it.y }
    val maxY = allPts.maxOf { it.y }

    val refW = 1080f
    val refH = 1080f / NOTEBOOK_PAGE_ASPECT
    val spanX = (maxX - minX).coerceAtLeast(0.04f) * refW
    val spanY = (maxY - minY).coerceAtLeast(0.04f) * refH
    val scale = min(1040f / max(spanX, spanY), 2.4f).coerceAtLeast(0.85f)
    val pad = 72f
    val outW = (spanX * scale + pad * 2).toInt().coerceIn(280, 1400)
    val outH = (spanY * scale + pad * 2).toInt().coerceIn(220, 1400)

    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(android.graphics.Color.WHITE)

    val drawW = outW - pad * 2
    val drawH = outH - pad * 2
    val normSpanX = (maxX - minX).coerceAtLeast(0.04f)
    val normSpanY = (maxY - minY).coerceAtLeast(0.04f)

    targetStrokes.forEach { st ->
        if (st.points.isEmpty()) return@forEach
        val strokePx = max(7.5f, st.strokeWidth * 1.4f * sqrt(scale))
        val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            alpha = 255
            style = AndroidPaint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = AndroidPaint.Cap.ROUND
            strokeJoin = AndroidPaint.Join.ROUND
        }
        if (st.points.size == 1) {
            val dotPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.BLACK
                style = AndroidPaint.Style.FILL
            }
            val cx = pad + ((st.points[0].x - minX) / normSpanX) * drawW
            val cy = pad + ((st.points[0].y - minY) / normSpanY) * drawH
            c.drawCircle(cx, cy, strokePx * 0.6f, dotPaint)
        } else {
            val path = AndroidPath()
            val x0 = pad + ((st.points[0].x - minX) / normSpanX) * drawW
            val y0 = pad + ((st.points[0].y - minY) / normSpanY) * drawH
            path.moveTo(x0, y0)
            for (i in 1 until st.points.size) {
                val xi = pad + ((st.points[i].x - minX) / normSpanX) * drawW
                val yi = pad + ((st.points[i].y - minY) / normSpanY) * drawH
                path.lineTo(xi, yi)
            }
            c.drawPath(path, p)
        }
    }
    return bmp
}

internal fun encodePoints(points: List<StrokePoint>): String {
    val arr = JSONArray()
    points.forEach { p ->
        arr.put(JSONObject().apply {
            put("x", p.x.toDouble())
            put("y", p.y.toDouble())
            put("p", p.pressure.toDouble())
        })
    }
    return arr.toString()
}

internal fun decodePoints(json: String): List<StrokePoint> = runCatching {
    val arr = JSONArray(json)
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        StrokePoint(o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.optDouble("p", 1.0).toFloat())
    }
}.getOrDefault(emptyList())
