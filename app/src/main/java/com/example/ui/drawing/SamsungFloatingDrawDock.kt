package com.example.ui.drawing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.prefs.PaperStyle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class ActiveDockPopover {
    NONE,
    PEN_STYLE,
    ERASER,
    COLOR,
    SHAPES,
    INSERT,
    PAGE_MORE
}

private val DOCK_INK_PALETTE = listOf(
    "#161C24", "#F8FAFC", "#1B3B5A", "#D94E34", "#2A9D8F",
    "#5E5CE6", "#D97706", "#DC2626", "#16A34A", "#EC4899"
)

private val PEN_TOOLS = listOf(
    DrawTool.PEN, DrawTool.PENCIL, DrawTool.BRUSH, DrawTool.HIGHLIGHTER
)

internal fun penToolIcon(tool: DrawTool): ImageVector = when (tool) {
    DrawTool.PENCIL -> Icons.Rounded.Create
    DrawTool.BRUSH -> Icons.Rounded.Brush
    DrawTool.HIGHLIGHTER -> Icons.Rounded.Highlight
    else -> Icons.Rounded.Edit
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SamsungFloatingDrawDock(
    modifier: Modifier = Modifier,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    dragOffset: Offset,
    onDragDelta: (Offset) -> Unit,
    activeTool: DrawTool,
    onSelectTool: (DrawTool) -> Unit,
    preferredEraserTool: DrawTool,
    onSelectPreferredEraser: (DrawTool) -> Unit,
    selectedColorHex: String,
    onSelectColorHex: (String) -> Unit,
    strokeWidth: Float,
    onStrokeWidthChange: (Float) -> Unit,
    eraserSize: Float,
    onEraserSizeChange: (Float) -> Unit,
    canUndo: Boolean,
    onUndo: () -> Unit,
    canRedo: Boolean,
    onRedo: () -> Unit,
    onClearPage: () -> Unit,
    toolbarConfig: CanvasToolbarConfig,
    onUpdateToolbarConfig: (CanvasToolbarConfig) -> Unit,
    onOpenCustomColorDialog: (() -> Unit)? = null,
    onImportPhotoClick: (() -> Unit)? = null,
    onImportPdfClick: (() -> Unit)? = null,
    smartMode: CanvasSmartMode? = null,
    onSelectSmartMode: ((CanvasSmartMode) -> Unit)? = null,
    paperStyle: PaperStyle? = null,
    onSelectPaperStyle: ((PaperStyle) -> Unit)? = null,
    paperTheme: CanvasPaperTheme? = null,
    onSelectPaperTheme: ((CanvasPaperTheme) -> Unit)? = null,
    showRuler: Boolean? = null,
    onToggleRuler: (() -> Unit)? = null,
    pageHeightScale: Float? = null,
    onExtendPage: (() -> Unit)? = null,
    onOpenFullPad: (() -> Unit)? = null,
    onDoneDrawing: (() -> Unit)? = null,
    showShapesInBar: Boolean = true,
    isTabletLayout: Boolean = false,
    isAutoHidden: Boolean = false,
    eraseHighlighterOnly: Boolean = false,
    onToggleEraseHighlighterOnly: (() -> Unit)? = null,
    eraseObjects: Boolean = false,
    onToggleEraseObjects: (() -> Unit)? = null
) {
    var activePopover by remember { mutableStateOf(ActiveDockPopover.NONE) }
    var showCustomizeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isAutoHidden) {
        if (isAutoHidden) {
            activePopover = ActiveDockPopover.NONE
        }
    }

    val activeInkColor = remember(selectedColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(selectedColorHex)) }.getOrDefault(Color(0xFF161C24))
    }
    val recentPen = toolbarConfig.lastPenTool
    val isPenFamilyActive = activeTool in PEN_TOOLS
    val isEraserActive = activeTool == DrawTool.ERASER_PARTIAL || activeTool == DrawTool.ERASER_STROKE
    val hairlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.14f)
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = if (isTabletLayout) 16.dp else 8.dp, vertical = if (isTabletLayout) 12.dp else 8.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        val safeMaxWidth = maxWidth
        val containerWPx = with(density) { safeMaxWidth.toPx() }.coerceAtLeast(100f)
        val containerHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(100f)
        var dockSize by remember { mutableStateOf(IntSize.Zero) }

        val dockW = dockSize.width.toFloat().coerceAtMost(containerWPx)
        val dockH = dockSize.height.toFloat().coerceAtMost(containerHPx)
        val maxHalfX = ((containerWPx - dockW) / 2f).coerceAtLeast(0f)
        val minY = -(containerHPx - dockH).coerceAtLeast(0f)

        val clampedX = dragOffset.x.coerceIn(-maxHalfX, maxHalfX)
        val clampedY = dragOffset.y.coerceIn(minY, 0f)

        val currentOffsetNow by rememberUpdatedState(dragOffset)
        val currentMaxHalfXNow by rememberUpdatedState(maxHalfX)
        val currentMinYNow by rememberUpdatedState(minY)
        val currentOnDragDelta by rememberUpdatedState(onDragDelta)
        val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)

        // Keep stored drag offset safely clamped when switching bubble <-> bar or popover width changes
        LaunchedEffect(dockSize, containerWPx, containerHPx, isExpanded, activePopover) {
            if (dockSize != IntSize.Zero) {
                val dx = clampedX - dragOffset.x
                val dy = clampedY - dragOffset.y
                if (abs(dx) > 1f || abs(dy) > 1f) {
                    currentOnDragDelta(Offset(dx, dy))
                }
            }
        }

        fun applyClampedDrag(delta: Offset) {
            val baseX = currentOffsetNow.x.coerceIn(-currentMaxHalfXNow, currentMaxHalfXNow)
            val baseY = currentOffsetNow.y.coerceIn(currentMinYNow, 0f)
            val nextX = (baseX + delta.x).coerceIn(-currentMaxHalfXNow, currentMaxHalfXNow)
            val nextY = (baseY + delta.y).coerceIn(currentMinYNow, 0f)
            currentOnDragDelta(Offset(nextX - currentOffsetNow.x, nextY - currentOffsetNow.y))
        }

        AnimatedVisibility(
            visible = !isAutoHidden,
            enter = fadeIn(tween(190)) + scaleIn(initialScale = 0.96f, animationSpec = tween(190)),
            exit = fadeOut(tween(130))
        ) {
        Column(
            modifier = Modifier
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .onSizeChanged { dockSize = it }
                .widthIn(max = safeMaxWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnimatedVisibility(
                visible = isExpanded && activePopover != ActiveDockPopover.NONE,
                enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f, animationSpec = tween(160)),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.94f, animationSpec = tween(120))
            ) {
                val maxPopoverW = (safeMaxWidth - 4.dp).coerceAtMost(if (isTabletLayout) 432.dp else 356.dp)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.5.dp, hairlineColor),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                    modifier = Modifier.widthIn(max = maxPopoverW)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (activePopover) {
                            ActiveDockPopover.PEN_STYLE -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Pen", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    Text("${strokeWidth.toInt()} px", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PEN_TOOLS.forEach { tool ->
                                        val selected = activeTool == tool
                                        Surface(
                                            onClick = {
                                                onSelectTool(tool)
                                                activePopover = ActiveDockPopover.NONE
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                            border = if (selected) BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)) else null,
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = penToolIcon(tool),
                                                    contentDescription = tool.label,
                                                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = if (tool == DrawTool.HIGHLIGHTER) "Marker" else tool.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                                Slider(
                                    value = strokeWidth,
                                    onValueChange = onStrokeWidthChange,
                                    valueRange = 2f..28f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            ActiveDockPopover.ERASER -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Eraser", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    TextButton(
                                        onClick = {
                                            onClearPage()
                                            activePopover = ActiveDockPopover.NONE
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Clear", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = activeTool == DrawTool.ERASER_PARTIAL,
                                        onClick = {
                                            onSelectPreferredEraser(DrawTool.ERASER_PARTIAL)
                                            onSelectTool(DrawTool.ERASER_PARTIAL)
                                            activePopover = ActiveDockPopover.NONE
                                        },
                                        label = { Text("Area") },
                                        border = null,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    )
                                    FilterChip(
                                        selected = activeTool == DrawTool.ERASER_STROKE,
                                        onClick = {
                                            onSelectPreferredEraser(DrawTool.ERASER_STROKE)
                                            onSelectTool(DrawTool.ERASER_STROKE)
                                            activePopover = ActiveDockPopover.NONE
                                        },
                                        label = { Text("Stroke") },
                                        border = null,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Size", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = eraserSize,
                                        onValueChange = onEraserSizeChange,
                                        valueRange = 6f..32f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${eraserSize.toInt()}", style = MaterialTheme.typography.labelSmall)
                                }
                                if (onToggleEraseHighlighterOnly != null || onToggleEraseObjects != null) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (onToggleEraseHighlighterOnly != null) {
                                            FilterChip(
                                                selected = eraseHighlighterOnly,
                                                onClick = onToggleEraseHighlighterOnly,
                                                label = { Text("Highlighter only", style = MaterialTheme.typography.labelSmall) },
                                                border = null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            )
                                        }
                                        if (onToggleEraseObjects != null) {
                                            FilterChip(
                                                selected = eraseObjects,
                                                onClick = onToggleEraseObjects,
                                                label = { Text("Erase photos/text", style = MaterialTheme.typography.labelSmall) },
                                                border = null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            ActiveDockPopover.COLOR -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Color", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    if (onOpenCustomColorDialog != null) {
                                        IconButton(
                                            onClick = {
                                                activePopover = ActiveDockPopover.NONE
                                                onOpenCustomColorDialog()
                                            }
                                        ) {
                                            Icon(Icons.Rounded.Palette, contentDescription = "Custom Color", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DOCK_INK_PALETTE.forEach { hex ->
                                        val c = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
                                        val chosen = selectedColorHex.equals(hex, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                                .border(
                                                    if (chosen) 1.5.dp else 0.5.dp,
                                                    if (chosen) MaterialTheme.colorScheme.primary else hairlineColor,
                                                    CircleShape
                                                )
                                                .clickable {
                                                    onSelectColorHex(hex)
                                                    val nextRecent = (listOf(hex) + toolbarConfig.recentColors.filterNot { it.equals(hex, true) }).take(4)
                                                    onUpdateToolbarConfig(toolbarConfig.copy(recentColors = nextRecent))
                                                    activePopover = ActiveDockPopover.NONE
                                                }
                                        )
                                    }
                                }
                            }

                            ActiveDockPopover.SHAPES -> {
                                Text("Shapes", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                val allShapes = remember { DrawTool.entries.filter { isDirectShapeTool(it) } }
                                val colCount = if (isTabletLayout) 5 else 4
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    allShapes.chunked(colCount).forEach { rowShapes ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            rowShapes.forEach { shapeTool ->
                                                val selected = activeTool == shapeTool
                                                Surface(
                                                    onClick = {
                                                        onSelectTool(shapeTool)
                                                        activePopover = ActiveDockPopover.NONE
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                                    border = if (selected) BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)) else null,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .minimumInteractiveComponentSize()
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                                    ) {
                                                        DockShapePreviewIcon(
                                                            tool = shapeTool,
                                                            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.size(if (isTabletLayout) 21.dp else 18.dp)
                                                        )
                                                        Text(
                                                            text = shapeTool.label,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            repeat(colCount - rowShapes.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            ActiveDockPopover.INSERT -> {
                                Text("Add", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = activeTool == DrawTool.TEXT_BOX,
                                        onClick = {
                                            onSelectTool(DrawTool.TEXT_BOX)
                                            activePopover = ActiveDockPopover.NONE
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Title, null, Modifier.size(16.dp)) },
                                        label = { Text("Text") },
                                        border = null,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                    if (onImportPhotoClick != null) {
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                activePopover = ActiveDockPopover.NONE
                                                onImportPhotoClick()
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(16.dp)) },
                                            label = { Text("Photo") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                    if (onImportPdfClick != null) {
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                activePopover = ActiveDockPopover.NONE
                                                onImportPdfClick()
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp)) },
                                            label = { Text("PDF") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                            }

                            ActiveDockPopover.PAGE_MORE -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Options", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    TextButton(
                                        onClick = {
                                            activePopover = ActiveDockPopover.NONE
                                            showCustomizeDialog = true
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Customize")
                                    }
                                }
                                if (smartMode != null && onSelectSmartMode != null) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        CanvasSmartMode.entries.forEach { mode ->
                                            FilterChip(
                                                selected = smartMode == mode,
                                                onClick = {
                                                    onSelectSmartMode(mode)
                                                    activePopover = ActiveDockPopover.NONE
                                                },
                                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                                border = null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            )
                                        }
                                    }
                                }
                                if (paperStyle != null && onSelectPaperStyle != null) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        PaperStyle.entries.forEach { ps ->
                                            FilterChip(
                                                selected = paperStyle == ps,
                                                onClick = {
                                                    onSelectPaperStyle(ps)
                                                    activePopover = ActiveDockPopover.NONE
                                                },
                                                label = { Text(ps.labelEn, style = MaterialTheme.typography.labelSmall) },
                                                border = null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            )
                                        }
                                    }
                                }
                                if (paperTheme != null && onSelectPaperTheme != null) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        CanvasPaperTheme.entries.forEach { th ->
                                            FilterChip(
                                                selected = paperTheme == th,
                                                onClick = {
                                                    onSelectPaperTheme(th)
                                                    activePopover = ActiveDockPopover.NONE
                                                },
                                                label = { Text(th.label, style = MaterialTheme.typography.labelSmall) },
                                                border = null,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            )
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (showRuler != null && onToggleRuler != null) {
                                        FilterChip(
                                            selected = showRuler,
                                            onClick = {
                                                onToggleRuler()
                                                activePopover = ActiveDockPopover.NONE
                                            },
                                            label = { Text("Ruler") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                    if (onExtendPage != null && pageHeightScale != null) {
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                activePopover = ActiveDockPopover.NONE
                                                onExtendPage()
                                            },
                                            label = { Text("Extend") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                    if (onOpenFullPad != null) {
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                activePopover = ActiveDockPopover.NONE
                                                onOpenFullPad()
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.Fullscreen, null, Modifier.size(16.dp)) },
                                            label = { Text("Full Pad") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                    if (!showShapesInBar) {
                                        FilterChip(
                                            selected = isDirectShapeTool(activeTool),
                                            onClick = { activePopover = ActiveDockPopover.SHAPES },
                                            leadingIcon = { Icon(Icons.Rounded.Category, null, Modifier.size(16.dp)) },
                                            label = { Text("Shapes") },
                                            border = null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        )
                                    }
                                }
                            }

                            ActiveDockPopover.NONE -> Unit
                        }
                    }
                }
            }

            // Root-coordinate drag tracker eliminates feedback jitter completely!
            var bubbleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var barHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

            if (!isExpanded) {
                Surface(
                    shape = CircleShape,
                    tonalElevation = 2.dp,
                    shadowElevation = 3.dp,
                    border = BorderStroke(0.5.dp, hairlineColor),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("samsung_dock_bubble")
                        .onGloballyPositioned { bubbleCoords = it }
                        .pointerInput(touchSlop) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val coordsAtDown = bubbleCoords
                                var lastRoot = coordsAtDown?.localToRoot(down.position) ?: down.position
                                var totalMoved = 0f
                                var isDragging = false

                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) {
                                        if (!isDragging) {
                                            currentOnExpandedChange(true)
                                        }
                                        break
                                    }
                                    val coordsNow = bubbleCoords
                                    val currRoot = coordsNow?.localToRoot(ch.position) ?: ch.position
                                    val delta = currRoot - lastRoot
                                    lastRoot = currRoot
                                    totalMoved += hypot(delta.x, delta.y)
                                    if (!isDragging && totalMoved > touchSlop) {
                                        isDragging = true
                                    }
                                    if (isDragging && (delta.x != 0f || delta.y != 0f)) {
                                        applyClampedDrag(delta)
                                        ch.consume()
                                    }
                                }
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isEraserActive) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_eraser),
                                contentDescription = "Open Draw Toolbar",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        } else {
                            Icon(
                                imageVector = penToolIcon(if (isPenFamilyActive) activeTool else recentPen),
                                contentDescription = "Open Draw Toolbar",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(activeInkColor)
                                .border(0.5.dp, Color.White, CircleShape)
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.5.dp, hairlineColor),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    modifier = Modifier.testTag("samsung_floating_draw_dock")
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = if (isTabletLayout) 8.dp else 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isTabletLayout) 3.dp else 1.dp)
                    ) {
                        // Dedicated jitter-free root-coordinate drag handle (tap to collapse to Dragon-Ball!)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .testTag("dock_collapse_bubble")
                                .onGloballyPositioned { barHandleCoords = it }
                                .pointerInput(touchSlop) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val coordsAtDown = barHandleCoords
                                        var lastRoot = coordsAtDown?.localToRoot(down.position) ?: down.position
                                        var totalMoved = 0f
                                        var isDragging = false

                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) {
                                                if (!isDragging) {
                                                    activePopover = ActiveDockPopover.NONE
                                                    currentOnExpandedChange(false)
                                                }
                                                break
                                            }
                                            val coordsNow = barHandleCoords
                                            val currRoot = coordsNow?.localToRoot(ch.position) ?: ch.position
                                            val delta = currRoot - lastRoot
                                            lastRoot = currRoot
                                            totalMoved += hypot(delta.x, delta.y)
                                            if (!isDragging && totalMoved > touchSlop) {
                                                isDragging = true
                                            }
                                            if (isDragging && (delta.x != 0f || delta.y != 0f)) {
                                                applyClampedDrag(delta)
                                                ch.consume()
                                            }
                                        }
                                    }
                                }
                        ) {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = "Drag or Minimize",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Highlighted Core Controls: Undo, Redo, Recent Pen, Eraser
                        DockToolPill(
                            highlighted = canUndo,
                            enabled = canUndo,
                            onClick = {
                                activePopover = ActiveDockPopover.NONE
                                onUndo()
                            },
                            testTag = "dock_undo"
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
                        }

                        DockToolPill(
                            highlighted = canRedo,
                            enabled = canRedo,
                            onClick = {
                                activePopover = ActiveDockPopover.NONE
                                onRedo()
                            },
                            testTag = "dock_redo"
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo", modifier = Modifier.size(20.dp))
                        }

                        DockToolPill(
                            highlighted = isPenFamilyActive,
                            onClick = {
                                if (isPenFamilyActive) {
                                    activePopover = if (activePopover == ActiveDockPopover.PEN_STYLE) ActiveDockPopover.NONE else ActiveDockPopover.PEN_STYLE
                                } else {
                                    onSelectTool(recentPen)
                                    activePopover = ActiveDockPopover.NONE
                                }
                            },
                            testTag = "dock_recent_pen"
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = penToolIcon(if (isPenFamilyActive) activeTool else recentPen),
                                    contentDescription = "Recent Pen",
                                    modifier = Modifier.size(20.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .offset(x = 3.dp, y = 3.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(activeInkColor)
                                        .border(0.5.dp, Color.White, CircleShape)
                                )
                            }
                        }

                        DockToolPill(
                            highlighted = isEraserActive,
                            subtleEmphasis = true,
                            onClick = {
                                if (isEraserActive) {
                                    activePopover = if (activePopover == ActiveDockPopover.ERASER) ActiveDockPopover.NONE else ActiveDockPopover.ERASER
                                } else {
                                    onSelectTool(preferredEraserTool)
                                    activePopover = ActiveDockPopover.NONE
                                }
                            },
                            testTag = "dock_eraser"
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_eraser),
                                contentDescription = "Eraser",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (toolbarConfig.showQuickColors) {
                            if (isTabletLayout) {
                                toolbarConfig.recentColors.take(4).forEach { hex ->
                                    val c = remember(hex) {
                                        runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
                                    }
                                    val chosen = selectedColorHex.equals(hex, ignoreCase = true)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                onSelectColorHex(hex)
                                                activePopover = ActiveDockPopover.NONE
                                            }
                                            .testTag("dock_tablet_color_${hex.removePrefix("#")}")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(if (chosen) 22.dp else 18.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                                .border(
                                                    if (chosen) 1.5.dp else 0.5.dp,
                                                    if (chosen) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.75f),
                                                    CircleShape
                                                )
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    activePopover = if (activePopover == ActiveDockPopover.COLOR) ActiveDockPopover.NONE else ActiveDockPopover.COLOR
                                },
                                modifier = Modifier.testTag("dock_color")
                            ) {
                                if (isTabletLayout) {
                                    Icon(Icons.Rounded.Palette, contentDescription = "More Colors", modifier = Modifier.size(19.dp))
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(activeInkColor)
                                            .border(0.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                    )
                                }
                            }
                        }

                        if (showShapesInBar && toolbarConfig.showShapes) {
                            DockToolPill(
                                highlighted = isDirectShapeTool(activeTool),
                                onClick = {
                                    activePopover = if (activePopover == ActiveDockPopover.SHAPES) ActiveDockPopover.NONE else ActiveDockPopover.SHAPES
                                },
                                testTag = "dock_shapes"
                            ) {
                                Icon(Icons.Rounded.Category, contentDescription = "Shapes", modifier = Modifier.size(19.dp))
                            }
                        }

                        if (toolbarConfig.showLasso) {
                            DockToolPill(
                                highlighted = activeTool == DrawTool.LASSO,
                                onClick = {
                                    onSelectTool(DrawTool.LASSO)
                                    activePopover = ActiveDockPopover.NONE
                                },
                                testTag = "dock_lasso"
                            ) {
                                Icon(Icons.Rounded.Gesture, contentDescription = "Lasso", modifier = Modifier.size(19.dp))
                            }
                        }

                        if (toolbarConfig.showTextBox) {
                            DockToolPill(
                                highlighted = activeTool == DrawTool.TEXT_BOX,
                                onClick = {
                                    onSelectTool(DrawTool.TEXT_BOX)
                                    activePopover = ActiveDockPopover.NONE
                                },
                                testTag = "dock_textbox"
                            ) {
                                Icon(Icons.Rounded.Title, contentDescription = "Text", modifier = Modifier.size(19.dp))
                            }
                        }

                        if (toolbarConfig.showPanZoom) {
                            DockToolPill(
                                highlighted = activeTool == DrawTool.PAN,
                                onClick = {
                                    onSelectTool(DrawTool.PAN)
                                    activePopover = ActiveDockPopover.NONE
                                },
                                testTag = "dock_pan"
                            ) {
                                Icon(Icons.Rounded.PanTool, contentDescription = "Scroll", modifier = Modifier.size(18.dp))
                            }
                        }

                        if (toolbarConfig.showInsert && (onImportPhotoClick != null || onImportPdfClick != null)) {
                            IconButton(
                                onClick = {
                                    activePopover = if (activePopover == ActiveDockPopover.INSERT) ActiveDockPopover.NONE else ActiveDockPopover.INSERT
                                },
                                modifier = Modifier.testTag("dock_insert")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add", modifier = Modifier.size(20.dp))
                            }
                        }

                        IconButton(
                            onClick = {
                                activePopover = if (activePopover == ActiveDockPopover.PAGE_MORE) ActiveDockPopover.NONE else ActiveDockPopover.PAGE_MORE
                            },
                            modifier = Modifier.testTag("dock_more")
                        ) {
                            Icon(Icons.Rounded.MoreHoriz, contentDescription = "More", modifier = Modifier.size(19.dp))
                        }

                        if (onDoneDrawing != null) {
                            IconButton(
                                onClick = {
                                    activePopover = ActiveDockPopover.NONE
                                    onDoneDrawing()
                                },
                                modifier = Modifier.testTag("dock_done_drawing")
                            ) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "Done",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    activePopover = ActiveDockPopover.NONE
                                    onExpandedChange(false)
                                },
                                modifier = Modifier.testTag("dock_minimize_chevron")
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Minimize", modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showCustomizeDialog) {
        CustomizeToolbarDialog(
            config = toolbarConfig,
            onUpdate = onUpdateToolbarConfig,
            onDismiss = { showCustomizeDialog = false }
        )
    }
}

@Composable
private fun DockToolPill(
    highlighted: Boolean,
    enabled: Boolean = true,
    subtleEmphasis: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val bg = when {
        highlighted && subtleEmphasis -> MaterialTheme.colorScheme.tertiaryContainer
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        subtleEmphasis -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
        highlighted && subtleEmphasis -> MaterialTheme.colorScheme.onTertiaryContainer
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = bg,
        contentColor = fg,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.size(38.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun CustomizeToolbarDialog(
    config: CanvasToolbarConfig,
    onUpdate: (CanvasToolbarConfig) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("Customize Toolbar")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CustomizeToggleRow("Colors", config.showQuickColors) {
                    onUpdate(config.copy(showQuickColors = it))
                }
                CustomizeToggleRow("Shapes", config.showShapes) {
                    onUpdate(config.copy(showShapes = it))
                }
                CustomizeToggleRow("Lasso", config.showLasso) {
                    onUpdate(config.copy(showLasso = it))
                }
                CustomizeToggleRow("Add (+)", config.showInsert) {
                    onUpdate(config.copy(showInsert = it))
                }
                CustomizeToggleRow("Text Box", config.showTextBox) {
                    onUpdate(config.copy(showTextBox = it))
                }
                CustomizeToggleRow("Scroll / Pan", config.showPanZoom) {
                    onUpdate(config.copy(showPanZoom = it))
                }
                CustomizeToggleRow("Auto-Hide while drawing", config.autoHideWhileDrawing) {
                    onUpdate(config.copy(autoHideWhileDrawing = it))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun CustomizeToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun DockShapePreviewIcon(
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
                    StrokePoint(ax, ay), StrokePoint(bx, by),
                    StrokePoint(0.50f, 0.22f), StrokePoint(bx, by), StrokePoint(0.82f, 0.54f)
                )
            }
            DrawTool.DOUBLE_ARROW -> {
                val ax = 0.14f; val ay = 0.50f
                val bx = 0.86f; val by = 0.50f
                listOf(
                    StrokePoint(0.36f, 0.26f), StrokePoint(ax, ay), StrokePoint(0.36f, 0.74f),
                    StrokePoint(ax, ay), StrokePoint(bx, by),
                    StrokePoint(0.64f, 0.26f), StrokePoint(bx, by), StrokePoint(0.64f, 0.74f)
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
        drawShapePreviewVector(tool = tool, pts = pts, tint = tint, strokeWidthPx = 3.0f)
    }
}
