package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.example.ui.drawing.CanvasStroke
import com.example.ui.drawing.CanvasToolbarConfig
import com.example.ui.drawing.DrawTool
import com.example.ui.drawing.NOTEBOOK_PAGE_ASPECT
import com.example.ui.drawing.ResizeHandle
import com.example.ui.drawing.SnappedShapeKind
import com.example.ui.drawing.StrokePoint
import com.example.ui.drawing.buildCirclePoints
import com.example.ui.drawing.buildDoubleArrowPoints
import com.example.ui.drawing.buildHeartPoints
import com.example.ui.drawing.buildRectPoints
import com.example.ui.drawing.buildShapePointsForTool
import com.example.ui.drawing.buildStarPoints
import com.example.ui.drawing.buildWavePoints
import com.example.ui.drawing.buildZigzagPoints
import com.example.ui.drawing.computePageViewportMetrics
import com.example.ui.drawing.computeSelectionBounds
import com.example.ui.drawing.isClosedPolygonPoints
import com.example.ui.drawing.isDirectShapeTool
import com.example.ui.drawing.isSharpGeometricStroke
import com.example.ui.drawing.recognizeAndSnapShape
import com.example.ui.drawing.screenToNormalized
import com.example.ui.drawing.transformSelectedStrokes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class DrawingShapeGeometryTest {

    @Test
    fun crookedLineSnapsStraight() {
        val pts = (0..12).map { i ->
            val t = i / 12f
            val wobble = if (i % 2 == 0) 0.012f else -0.012f
            StrokePoint(0.15f + t * 0.6f, 0.50f + wobble)
        }
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.LINE, res.kind)
        assertEquals(2, res.points.size)
        // Within ~5.5 degrees of horizontal, both Y endpoints level nicely
        assertEquals(res.points[0].y, res.points[1].y, 0.001f)
    }

    @Test
    fun handDrawnCircleSnapsToCircle() {
        val pts = (0..28).map { i ->
            val rad = (i / 28.0) * 2.0 * PI
            val jitter = if (i % 3 == 0) 0.008f else -0.006f
            StrokePoint(
                (0.50f + (0.20f + jitter) * cos(rad)).toFloat(),
                (0.50f + (0.15f + jitter) * sin(rad)).toFloat()
            )
        }
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.CIRCLE, res.kind)
        assertTrue(res.points.size >= 30)
    }

    @Test
    fun invertedTriangleAlsoSnapsToTriangle() {
        // Upside-down triangle: top-left -> top-right -> bottom-center -> top-left
        val v1 = StrokePoint(0.25f, 0.25f)
        val v2 = StrokePoint(0.75f, 0.25f)
        val v3 = StrokePoint(0.50f, 0.70f)
        val pts = interpolatePoly(listOf(v1, v2, v3, v1), stepsPerEdge = 8)
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.TRIANGLE, res.kind)
        assertEquals(4, res.points.size)
    }

    @Test
    fun rightTriangleSnapsToTriangle() {
        val v1 = StrokePoint(0.25f, 0.25f)
        val v2 = StrokePoint(0.25f, 0.70f)
        val v3 = StrokePoint(0.72f, 0.70f)
        val pts = interpolatePoly(listOf(v1, v2, v3, v1), stepsPerEdge = 8)
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.TRIANGLE, res.kind)
        assertEquals(4, res.points.size)
    }

    @Test
    fun handDrawnRectangleSnapsToRectangle() {
        val raw = buildRectPoints(StrokePoint(0.20f, 0.30f), StrokePoint(0.70f, 0.65f))
        val pts = interpolatePoly(raw, stepsPerEdge = 7)
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.RECTANGLE, res.kind)
        assertEquals(5, res.points.size)
    }

    @Test
    fun resizeHandleGrowsAndShrinksCircleAndRectSmoothly() {
        val circle = CanvasStroke(
            id = "c1",
            tool = DrawTool.PEN,
            colorHex = "#161C24",
            strokeWidth = 6f,
            alpha = 1f,
            points = buildCirclePoints(StrokePoint(0.30f, 0.30f), StrokePoint(0.60f, 0.60f))
        )
        val bounds = computeSelectionBounds(listOf(circle))
        assertNotNull(bounds)

        // Grow via BOTTOM_RIGHT handle
        val grown = transformSelectedStrokes(
            snapshot = listOf(circle),
            selectedIds = setOf("c1"),
            handle = ResizeHandle.BOTTOM_RIGHT,
            startNorm = Offset(bounds!!.maxX, bounds.maxY),
            currentNorm = Offset(0.80f, 0.80f),
            initialBounds = bounds
        )
        val grownBounds = computeSelectionBounds(grown)!!
        assertTrue(grownBounds.width > bounds.width + 0.15f)
        assertTrue(grownBounds.height > bounds.height + 0.15f)

        // Shrink via BOTTOM_RIGHT handle
        val shrunk = transformSelectedStrokes(
            snapshot = grown,
            selectedIds = setOf("c1"),
            handle = ResizeHandle.BOTTOM_RIGHT,
            startNorm = Offset(grownBounds.maxX, grownBounds.maxY),
            currentNorm = Offset(0.42f, 0.42f),
            initialBounds = grownBounds
        )
        val shrunkBounds = computeSelectionBounds(shrunk)!!
        assertTrue(shrunkBounds.width < grownBounds.width - 0.30f)
        assertTrue(shrunkBounds.height < grownBounds.height - 0.30f)
    }

    @Test
    fun overshootTriangleSnapsCleanlyAndRendersSharp() {
        val v1 = StrokePoint(0.50f, 0.22f)
        val v2 = StrokePoint(0.75f, 0.72f)
        val v3 = StrokePoint(0.22f, 0.65f)
        // Simulate hand crossing slightly past start corner
        val startWithLeadIn = StrokePoint(0.18f, 0.69f)
        val endWithOvershoot = StrokePoint(0.56f, 0.19f)
        val pts = interpolatePoly(listOf(startWithLeadIn, v1, v2, v3, v1, endWithOvershoot), stepsPerEdge = 7)
        val res = recognizeAndSnapShape(pts, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.TRIANGLE, res.kind)
        assertTrue(isClosedPolygonPoints(res.points))
        // Even when saved under DrawTool.PEN (e.g., reloaded from Room), sharp polygon check stays true!
        val stroke = CanvasStroke(tool = DrawTool.PEN, colorHex = "#161C24", strokeWidth = 6f, alpha = 1f, points = res.points)
        assertTrue(isSharpGeometricStroke(stroke))
    }

    @Test
    fun sharpClassificationKeepsCirclesSmooth() {
        val rect = CanvasStroke(
            tool = DrawTool.PEN,
            colorHex = "#161C24",
            strokeWidth = 6f,
            alpha = 1f,
            points = buildRectPoints(StrokePoint(0.2f, 0.2f), StrokePoint(0.7f, 0.6f))
        )
        val circle = CanvasStroke(
            tool = DrawTool.PEN,
            colorHex = "#161C24",
            strokeWidth = 6f,
            alpha = 1f,
            points = buildCirclePoints(StrokePoint(0.2f, 0.2f), StrokePoint(0.7f, 0.7f))
        )
        assertTrue(isSharpGeometricStroke(rect))
        assertFalse(isSharpGeometricStroke(circle))
    }

    @Test
    fun butterflyAndFlowerStayFreehand() {
        // Figure-8 butterfly wings loop
        val butterfly = (0..40).map { i ->
            val t = (i / 40.0) * 2.0 * PI
            val x = 0.50f + (0.20f * sin(t)).toFloat()
            val y = 0.50f + (0.14f * sin(2.0 * t)).toFloat()
            StrokePoint(x, y)
        }
        val bRes = recognizeAndSnapShape(butterfly, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.NONE, bRes.kind)

        // 5-petal scalloped flower
        val flower = (0..60).map { i ->
            val t = (i / 60.0) * 2.0 * PI
            val r = 0.14f + 0.06f * cos(5.0 * t).toFloat()
            StrokePoint(
                (0.50f + r * cos(t)).toFloat(),
                (0.50f + r * sin(t)).toFloat()
            )
        }
        val fRes = recognizeAndSnapShape(flower, aspectRatio = 0.75f)
        assertEquals(SnappedShapeKind.NONE, fRes.kind)
    }

    @Test
    fun notebookPaperViewportLocksAspectAcrossPortraitAndLandscape() {
        val portrait = computePageViewportMetrics(IntSize(1080, 2200), pageHeightScale = 1f)
        val landscape = computePageViewportMetrics(IntSize(2400, 1080), pageHeightScale = 2.0f)

        assertEquals(NOTEBOOK_PAGE_ASPECT, portrait.pageWidthPx / portrait.basePageHeightPx, 0.001f)
        assertEquals(NOTEBOOK_PAGE_ASPECT, landscape.pageWidthPx / landscape.basePageHeightPx, 0.001f)
        assertEquals(landscape.basePageHeightPx * 2f, landscape.totalPageHeightPx, 0.5f)
    }

    @Test
    fun extendedPageAndZoomMapCoordinatesAccurately() {
        val canvasSize = IntSize(1000, 1400)
        val m = computePageViewportMetrics(canvasSize, pageHeightScale = 2.5f)
        val zoom = 1.5f
        val pan = Offset(0f, -m.basePageHeightPx * zoom) // scrolled down 1 full page height

        val pt = screenToNormalized(
            pos = Offset(m.originX * zoom + m.pageWidthPx * 0.5f * zoom, m.basePageHeightPx * 0.5f * zoom),
            canvasSize = canvasSize,
            zoom = zoom,
            pan = pan,
            pageHeightScale = 2.5f
        )
        assertEquals(0.5f, pt.x, 0.01f)
        assertEquals(1.5f, pt.y, 0.02f)
    }

    @Test
    fun expandedShapesAndWavesGenerateValidGeometry() {
        val a = StrokePoint(0.2f, 0.2f)
        val b = StrokePoint(0.8f, 0.6f)

        val star = buildStarPoints(a, b)
        assertEquals(11, star.size)
        assertTrue(isClosedPolygonPoints(star))

        val wave = buildWavePoints(a, b)
        assertTrue(wave.size >= 40)
        assertFalse(isClosedPolygonPoints(wave))

        val zigzag = buildZigzagPoints(a, b)
        assertEquals(8, zigzag.size)

        val heart = buildHeartPoints(a, b)
        assertTrue(heart.size >= 40)

        val dArrow = buildDoubleArrowPoints(a, b)
        assertEquals(8, dArrow.size)

        DrawTool.entries.filter { isDirectShapeTool(it) }.forEach { tool ->
            val pts = buildShapePointsForTool(tool, a, b)
            assertTrue("Expected >= 2 points for ${tool.name}", pts.size >= 2)
        }
    }

    @Test
    fun edgeToEdgeOpenFrameUsesMaximumWidth() {
        val focus = computePageViewportMetrics(IntSize(1080, 2200), pageHeightScale = 1f, isFocusMode = true)
        val portrait = computePageViewportMetrics(IntSize(1080, 2200), pageHeightScale = 1f, isFocusMode = false)
        assertTrue(focus.pageWidthPx >= 1080f * 0.99f)
        assertTrue(portrait.pageWidthPx >= 1080f * 0.985f)
    }

    @Test
    fun toolbarConfigResolvesRecentPenAndSafeFallback() {
        val pencilCfg = CanvasToolbarConfig(lastPenToolName = DrawTool.PENCIL.name)
        assertEquals(DrawTool.PENCIL, pencilCfg.lastPenTool)

        val highlighterCfg = CanvasToolbarConfig(lastPenToolName = DrawTool.HIGHLIGHTER.name)
        assertEquals(DrawTool.HIGHLIGHTER, highlighterCfg.lastPenTool)

        val invalidCfg = CanvasToolbarConfig(lastPenToolName = DrawTool.ERASER_STROKE.name)
        assertEquals(DrawTool.PEN, invalidCfg.lastPenTool)
        assertTrue(invalidCfg.autoHideWhileDrawing)
    }

    @Test
    fun parseHexColorAndLiveInkStateWorkOnJvm() {
        val parsed = com.example.ui.drawing.parseHexColorFast("#D94E34")
        assertEquals(0xD9 / 255f, parsed.red, 0.01f)
        assertEquals(0x4E / 255f, parsed.green, 0.01f)
        assertEquals(0x34 / 255f, parsed.blue, 0.01f)

        val fallback = com.example.ui.drawing.parseHexColorFast("bad-hex", androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color.White, fallback)

        val liveState = com.example.ui.drawing.LiveInkOverlayState()
        assertFalse(liveState.isPointerDown)
        assertTrue(liveState.activePoints.isEmpty())
        liveState.isPointerDown = true
        liveState.activePoints = listOf(StrokePoint(0.1f, 0.2f), StrokePoint(0.3f, 0.4f))
        assertTrue(liveState.isPointerDown)
        assertEquals(2, liveState.activePoints.size)
    }

    private fun interpolatePoly(vertices: List<StrokePoint>, stepsPerEdge: Int): List<StrokePoint> {
        val out = mutableListOf<StrokePoint>()
        for (i in 0 until vertices.size - 1) {
            val a = vertices[i]
            val b = vertices[i + 1]
            for (s in 0 until stepsPerEdge) {
                val t = s.toFloat() / stepsPerEdge
                out.add(StrokePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
            }
        }
        out.add(vertices.last())
        return out
    }
}
