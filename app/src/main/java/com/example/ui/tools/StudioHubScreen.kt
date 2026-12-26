package com.example.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class StudioToolSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val tag: String,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioHubScreen(
    onOpenDrawing: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenPdfReader: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenTemplates: () -> Unit
) {
    val tools = listOf(
        StudioToolSpec(
            icon = Icons.Default.Brush,
            title = "Handwriting & Drawing Studio",
            subtitle = "Pen, Pencil, Brush, Highlighter, Erasers, Lasso, Shapes, Ruler, Paper Styles, Multi-Page & HTR",
            tag = "studio_drawing",
            onClick = onOpenDrawing
        ),
        StudioToolSpec(
            icon = Icons.Default.DocumentScanner,
            title = "Document Scanner & Hindi/English OCR",
            subtitle = "CameraX capture, multi-image import, perspective corners, filters, PDF export & Visiting Card extractor",
            tag = "studio_scanner",
            onClick = onOpenScanner
        ),
        StudioToolSpec(
            icon = Icons.Default.PictureAsPdf,
            title = "PDF Reader & Annotator",
            subtitle = "Read, search, highlight, sign, sticky notes, rotate/reorder pages, merge, split & OCR",
            tag = "studio_pdf",
            onClick = onOpenPdfReader
        ),
        StudioToolSpec(
            icon = Icons.Default.Mic,
            title = "Voice Studio & Transcripts",
            subtitle = "Pause/Resume audio, live waveform, playback speed, timestamps, Hindi/English speech-to-text",
            tag = "studio_voice",
            onClick = onOpenVoice
        ),
        StudioToolSpec(
            icon = Icons.Default.AutoAwesomeMosaic,
            title = "13+ Smart Note Templates",
            subtitle = "Meeting Notes, Daily Planner, Study Notes, Lecture, Invoice, Journal & Custom Templates",
            tag = "studio_templates",
            onClick = onOpenTemplates
        )
    )

    Scaffold(
        topBar = { TopAppBar(title = { Text("ALINE Studio Tools") }) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(innerPadding)
        ) {
            val isTablet = maxWidth >= 600.dp
            if (isTablet) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(tools, key = { it.tag }) { tool ->
                        StudioToolCard(
                            icon = tool.icon,
                            title = tool.title,
                            subtitle = tool.subtitle,
                            tag = tool.tag,
                            onClick = tool.onClick,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(tools.size, key = { tools[it].tag }) { idx ->
                        val tool = tools[idx]
                        StudioToolCard(
                            icon = tool.icon,
                            title = tool.title,
                            subtitle = tool.subtitle,
                            tag = tool.tag,
                            onClick = tool.onClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioToolCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag)
    ) {
        ListItem(
            headlineContent = { Text(title, fontWeight = FontWeight.Bold) },
            supportingContent = { Text(subtitle) },
            leadingContent = {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(48.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
        )
    }
}
