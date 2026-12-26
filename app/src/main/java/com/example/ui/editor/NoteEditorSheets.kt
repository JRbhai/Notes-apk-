package com.example.ui.editor

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AiStreamState
import com.example.data.ai.StudyPackResult
import com.example.data.local.*
import com.example.domain.export.DocumentExportImportManager
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteExportSheet(
    note: NoteEntity,
    plainContent: String,
    checklistItems: List<ChecklistItemEntity>,
    attachments: List<AttachmentEntity>,
    strokes: List<DrawingStrokeEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Export & Share Note", style = MaterialTheme.typography.titleLarge)
            Text(
                "Hindi & English Unicode text, images, tables, drawings, and checklists are preserved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (exporting) LinearProgressIndicator(Modifier.fillMaxWidth())

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        exporting = true
                        scope.launch {
                            val file = DocumentExportImportManager.exportNoteToPdf(context, note, plainContent, checklistItems, attachments, strokes)
                            exporting = false
                            DocumentExportImportManager.shareFile(context, file, "application/pdf")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("PDF") }

                FilledTonalButton(
                    onClick = {
                        exporting = true
                        scope.launch {
                            val file = DocumentExportImportManager.exportNoteToDocx(context, note, plainContent, checklistItems)
                            exporting = false
                            DocumentExportImportManager.shareFile(context, file, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("DOCX") }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val file = DocumentExportImportManager.exportNoteToTextOrMarkdown(context, note, plainContent, checklistItems, asMarkdown = false)
                        DocumentExportImportManager.shareFile(context, file, "text/plain")
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("TXT") }

                OutlinedButton(
                    onClick = {
                        val file = DocumentExportImportManager.exportNoteToTextOrMarkdown(context, note, plainContent, checklistItems, asMarkdown = true)
                        DocumentExportImportManager.shareFile(context, file, "text/markdown")
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Markdown") }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        exporting = true
                        scope.launch {
                            val file = DocumentExportImportManager.exportNoteOrDrawingAsImage(context, note, plainContent, strokes, asJpeg = false)
                            exporting = false
                            DocumentExportImportManager.shareFile(context, file, "image/png")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("PNG Image") }

                OutlinedButton(
                    onClick = {
                        exporting = true
                        scope.launch {
                            val file = DocumentExportImportManager.exportNoteOrDrawingAsImage(context, note, plainContent, strokes, asJpeg = true)
                            exporting = false
                            DocumentExportImportManager.shareFile(context, file, "image/jpeg")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("JPEG Image") }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteVersionHistorySheet(
    versions: List<NoteVersionEntity>,
    currentTitle: String,
    currentBody: String,
    onRestore: (NoteVersionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault()) }
    var selectedCompare by remember { mutableStateOf<NoteVersionEntity?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Version History & Diff", style = MaterialTheme.typography.titleLarge)
            Text(
                "Current note is automatically saved as a safety snapshot before restoring an older version.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (versions.isEmpty()) {
                Text("No saved version snapshots yet. Snapshots are created automatically when saving edits.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(versions, key = { it.id }) { ver ->
                        Card(onClick = { selectedCompare = ver }) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("v${ver.versionNumber} • ${ver.changeSummary}", style = MaterialTheme.typography.titleSmall)
                                    Text(fmt.format(Date(ver.createdAt)), style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { onRestore(ver) }) { Text("Restore") }
                            }
                        }
                    }
                }
            }

            if (selectedCompare != null) {
                val ver = selectedCompare!!
                HorizontalDivider()
                Text("Comparison: v${ver.versionNumber} vs Current", style = MaterialTheme.typography.titleSmall)
                Text("Old (${ver.titleSnapshot}): ${ver.contentSnapshot.take(180)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Text("Current ($currentTitle): ${currentBody.take(180)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteAiAssistantSheet(
    note: NoteEntity,
    currentTitle: String,
    currentBody: String,
    allNotes: List<NoteEntity>,
    aiRepository: AiAssistantRepository,
    aiConsentGranted: Boolean,
    onGrantConsent: () -> Unit,
    onApplyTitle: (String) -> Unit,
    onApplyBody: (String) -> Unit,
    onAddTags: (List<String>) -> Unit,
    onAddChecklist: (List<String>) -> Unit,
    onApplyColorHex: ((String) -> Unit)? = null,
    onSaveAsTemplate: ((TemplateEntity) -> Unit)? = null,
    onOpenNote: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var aiState by remember { mutableStateOf<AiStreamState>(AiStreamState.Idle) }
    var studyPack by remember { mutableStateOf<StudyPackResult?>(null) }
    var showTemplateDesigner by remember { mutableStateOf(false) }
    val similarNotes = remember(note.id, currentBody) {
        aiRepository.findSimilarNotesLocally(note.copy(title = currentTitle, content = currentBody), allNotes)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(20.dp).heightIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp))
                Text("AI Smart Assistant (Optional)", style = MaterialTheme.typography.titleLarge)
            }

            if (note.isLocked) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(
                        "Locked notes are excluded from cloud AI processing by default for your privacy.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else if (!aiConsentGranted) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Privacy & Data Consent", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "ALINE Notes works 100% offline. Cloud AI features (Gemini via Firebase AI Logic) are optional and require internet. Nothing is sent without your tap & consent.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = onGrantConsent) { Text("Allow Optional AI Processing") }
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        FilledTonalButton(
                            onClick = { showTemplateDesigner = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.DashboardCustomize, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Design Note / Template with AI")
                        }
                    }

                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        aiRepository.streamTextTransform("Summarize this note clearly in bullet points (same language as input):\n\n$currentTitle\n$currentBody")
                                            .collect { aiState = it }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Summary") }
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        aiRepository.streamTextTransform("Fix grammar, spelling, and clarity while preserving the meaning and language:\n\n$currentBody")
                                            .collect { aiState = it }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Grammar & Rewrite") }
                        }
                    }

                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        aiRepository.streamTextTransform("Translate this note between Hindi and English naturally:\n\n$currentBody")
                                            .collect { aiState = it }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Translate HI ↔ EN") }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        aiState = AiStreamState.Loading
                                        val res = aiRepository.generateSmartSuggestions(currentTitle, currentBody)
                                        res.onSuccess { sug ->
                                            val preview = buildString {
                                                appendLine("Suggested Title: ${sug.suggestedTitle}")
                                                appendLine("Folder: ${sug.suggestedFolder}")
                                                appendLine("Tags: ${sug.suggestedTags.joinToString(", ")}")
                                                if (sug.decisions.isNotEmpty()) appendLine("Decisions:\n- ${sug.decisions.joinToString("\n- ")}")
                                                if (sug.actionItems.isNotEmpty()) appendLine("Tasks:\n- ${sug.actionItems.joinToString("\n- ")}")
                                            }
                                            aiState = AiStreamState.Success(preview)
                                            onAddTags(sug.suggestedTags)
                                            if (sug.actionItems.isNotEmpty()) onAddChecklist(sug.actionItems)
                                        }.onFailure { err ->
                                            aiState = AiStreamState.Error(err.localizedMessage ?: "Failed")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Title, Tags & Tasks") }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    aiState = AiStreamState.Loading
                                    val res = aiRepository.generateStudyPack(currentTitle, currentBody)
                                    res.onSuccess { pack ->
                                        studyPack = pack
                                        aiState = AiStreamState.Success("Generated ${pack.flashcards.size} flashcards & ${pack.quiz.size} quiz questions below.")
                                    }.onFailure {
                                        aiState = AiStreamState.Error(it.localizedMessage ?: "Failed")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Create Study Flashcards & Quiz") }
                    }

                    when (val state = aiState) {
                        is AiStreamState.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        is AiStreamState.Streaming -> item {
                            Card { Text(state.text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
                        }
                        is AiStreamState.Success -> item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Preview Before Applying", style = MaterialTheme.typography.labelLarge)
                                    Text(state.text, style = MaterialTheme.typography.bodyMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = {
                                            onApplyBody(state.text)
                                            Toast.makeText(context, "Replaced note body", Toast.LENGTH_SHORT).show()
                                            onDismiss()
                                        }) { Text("Replace Note") }
                                        OutlinedButton(onClick = {
                                            onApplyBody("$currentBody\n\n---\n${state.text}")
                                            Toast.makeText(context, "Appended to note", Toast.LENGTH_SHORT).show()
                                            onDismiss()
                                        }) { Text("Append") }
                                    }
                                }
                            }
                        }
                        is AiStreamState.Error -> item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Text(state.message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        AiStreamState.Idle -> Unit
                    }

                    if (studyPack != null) {
                        item {
                            Text("Flashcards & Quiz", style = MaterialTheme.typography.titleMedium)
                            studyPack!!.flashcards.forEach { fc ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text("Q: ${fc.front}", style = MaterialTheme.typography.titleSmall)
                                        Text("A: ${fc.back}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            studyPack!!.quiz.forEach { q ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(q.question, style = MaterialTheme.typography.titleSmall)
                                        Text("Answer: ${q.answer}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (similarNotes.isNotEmpty()) {
                HorizontalDivider()
                Text("Similar / Potential Duplicate Notes (Offline Check)", style = MaterialTheme.typography.labelLarge)
                similarNotes.forEach { (sim, pct) ->
                    TextButton(onClick = { onDismiss(); onOpenNote(sim.id) }) {
                        Text("${sim.title.ifBlank { "Untitled" }} ($pct% match)")
                    }
                }
            }
        }
    }

    if (showTemplateDesigner) {
        AiTemplateArchitectSheet(
            aiRepository = aiRepository,
            aiConsentGranted = aiConsentGranted,
            onGrantConsent = onGrantConsent,
            existingTitle = currentTitle,
            existingBody = currentBody,
            primaryActionLabel = "Apply to Note",
            secondaryActionLabel = if (onSaveAsTemplate != null) "Save as Template" else null,
            onSecondaryAction = { design ->
                val tpl = TemplateEntity(
                    id = UUID.randomUUID().toString(),
                    name = design.templateName.ifBlank { "AI Template" },
                    category = design.category.ifBlank { "Custom" },
                    description = design.description.ifBlank { design.designRationale },
                    defaultTitle = design.defaultTitle.ifBlank { design.templateName },
                    contentTemplate = design.contentTemplate,
                    checklistTemplateJson = JSONArray(design.checklistItems).toString(),
                    noteType = if (design.checklistItems.isNotEmpty() && design.contentTemplate.isBlank()) NoteType.CHECKLIST.name else NoteType.TEXT.name,
                    colorHex = design.recommendedColorHex,
                    isBuiltIn = false
                )
                onSaveAsTemplate?.invoke(tpl)
                Toast.makeText(context, "Saved \"${tpl.name}\" to Templates", Toast.LENGTH_SHORT).show()
            },
            onPrimaryAction = { design ->
                if (currentTitle.isBlank()) onApplyTitle(design.defaultTitle)
                val nextBody = if (currentBody.isBlank()) {
                    design.contentTemplate
                } else {
                    "$currentBody\n\n${design.contentTemplate}"
                }
                onApplyBody(nextBody)
                if (design.suggestedTags.isNotEmpty()) onAddTags(design.suggestedTags)
                if (design.checklistItems.isNotEmpty()) onAddChecklist(design.checklistItems)
                onApplyColorHex?.invoke(design.recommendedColorHex)
                showTemplateDesigner = false
                Toast.makeText(context, "Applied AI layout to note", Toast.LENGTH_SHORT).show()
                onDismiss()
            },
            onDismiss = { showTemplateDesigner = false }
        )
    }
}

@Composable
fun ReminderSetupDialog(
    noteId: String,
    defaultTitle: String,
    onSave: (ReminderEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(defaultTitle) }
    var delayMinutes by remember { mutableIntStateOf(60) }
    var repeatType by remember { mutableStateOf(RepeatType.ONE_TIME) }
    var priority by remember { mutableStateOf(PriorityLevel.MEDIUM) }
    var customDays by remember { mutableStateOf("3") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set Note Reminder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Reminder Title") })
                Text("Remind in", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15 to "15m", 60 to "1h", 180 to "3h", 1440 to "1d").forEach { (m, label) ->
                        FilterChip(selected = delayMinutes == m, onClick = { delayMinutes = m }, label = { Text(label) })
                    }
                }
                Text("Repeat", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    RepeatType.entries.take(4).forEach { rt ->
                        FilterChip(selected = repeatType == rt, onClick = { repeatType = rt }, label = { Text(rt.labelEn) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = repeatType == RepeatType.CUSTOM,
                        onClick = { repeatType = RepeatType.CUSTOM },
                        label = { Text("Custom days") }
                    )
                    if (repeatType == RepeatType.CUSTOM) {
                        OutlinedTextField(
                            value = customDays,
                            onValueChange = { customDays = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Days") },
                            modifier = Modifier.width(90.dp)
                        )
                    }
                }
                Text("Priority", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriorityLevel.entries.forEach { p ->
                        FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(p.labelEn) })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val trigger = System.currentTimeMillis() + delayMinutes * 60_000L
                onSave(
                    ReminderEntity(
                        noteId = noteId,
                        title = title.ifBlank { defaultTitle },
                        triggerAtMillis = trigger,
                        repeatType = repeatType.name,
                        repeatIntervalDays = customDays.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                        priority = priority.name
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
