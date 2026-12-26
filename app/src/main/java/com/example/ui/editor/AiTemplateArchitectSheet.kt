package com.example.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AiStructureSuggestion
import com.example.data.ai.AiTemplateDesign
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiTemplateArchitectSheet(
    aiRepository: AiAssistantRepository,
    aiConsentGranted: Boolean,
    onGrantConsent: () -> Unit,
    existingTitle: String = "",
    existingBody: String = "",
    primaryActionLabel: String,
    secondaryActionLabel: String? = null,
    onPrimaryAction: (AiTemplateDesign) -> Unit,
    onSecondaryAction: ((AiTemplateDesign) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var needInput by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var loadingMessage by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var structureIdeas by remember { mutableStateOf<List<AiStructureSuggestion>>(emptyList()) }
    var generatedDesign by remember { mutableStateOf<AiTemplateDesign?>(null) }

    fun dismissKeyboard() {
        focusManager.clearFocus()
        keyboard?.hide()
    }

    fun runGenerate(promptText: String) {
        val clean = promptText.trim().ifBlank {
            if (existingTitle.isNotBlank() || existingBody.isNotBlank()) {
                "Organize and structure this note cleanly"
            } else ""
        }
        if (clean.isBlank()) {
            errorMsg = "Please describe what you need first."
            return
        }
        dismissKeyboard()
        scope.launch {
            isLoading = true
            loadingMessage = "Building template…"
            errorMsg = null
            val res = aiRepository.generateCustomTemplate(clean, existingTitle, existingBody)
            isLoading = false
            res.onSuccess { design ->
                generatedDesign = design
                structureIdeas = emptyList()
                scrollState.animateScrollTo(0)
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Failed to build template. Check internet connection."
            }
        }
    }

    fun runSuggestLayouts() {
        val clean = needInput.trim().ifBlank {
            if (existingTitle.isNotBlank() || existingBody.isNotBlank()) {
                "Suggest clean layouts for: $existingTitle"
            } else ""
        }
        if (clean.isBlank()) {
            errorMsg = "Describe your note or template goal first."
            return
        }
        dismissKeyboard()
        scope.launch {
            isLoading = true
            loadingMessage = "Finding layout ideas…"
            errorMsg = null
            val res = aiRepository.suggestNoteStructures(clean, existingTitle, existingBody)
            isLoading = false
            res.onSuccess { list ->
                structureIdeas = list
                generatedDesign = null
            }.onFailure { err ->
                errorMsg = err.localizedMessage ?: "Failed to load suggestions. Check internet connection."
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("AI Designer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Create a structured note or reusable template",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!aiConsentGranted) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Optional AI Feature", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "ALINE Notes works offline. Enable optional Gemini AI to design layouts and templates from your prompt.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = onGrantConsent, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Enable AI")
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = needInput,
                    onValueChange = { needInput = it },
                    placeholder = { Text("Describe what you want to create") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("ai_template_prompt_input")
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        enabled = !isLoading,
                        onClick = { runSuggestLayouts() },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_suggest_layouts_btn")
                    ) {
                        Icon(Icons.Rounded.Lightbulb, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ideas")
                    }
                    Button(
                        enabled = !isLoading,
                        onClick = { runGenerate(needInput) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_generate_template_btn")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Build")
                    }
                }

                if (isLoading) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            loadingMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (errorMsg != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            errorMsg!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Generated template preview appears immediately at top
                generatedDesign?.let { design ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    design.templateName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    design.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (design.designRationale.isNotBlank()) {
                                Text(
                                    design.designRationale,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider()
                            Text(design.defaultTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(design.contentTemplate, style = MaterialTheme.typography.bodySmall)
                            if (design.checklistItems.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    design.checklistItems.forEach { item ->
                                        Text("☐ $item", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if (design.suggestedTags.isNotEmpty()) {
                                Text(
                                    design.suggestedTags.joinToString(" ") { "#$it" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (secondaryActionLabel != null && onSecondaryAction != null) {
                            OutlinedButton(
                                onClick = { onSecondaryAction(design) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text(secondaryActionLabel)
                            }
                        }
                        Button(
                            onClick = { onPrimaryAction(design) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_template_apply_btn")
                        ) {
                            Text(primaryActionLabel)
                        }
                    }
                }

                // Suggested layouts (shown cleanly with proper spacing and arrow icon)
                if (structureIdeas.isNotEmpty()) {
                    Text(
                        "Layout Ideas",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    structureIdeas.forEach { idea ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !isLoading) {
                                val chosenPrompt = idea.templatePrompt.ifBlank { idea.layoutName }
                                needInput = chosenPrompt
                                runGenerate(chosenPrompt)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        idea.layoutName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        idea.whyItWorks,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (idea.outlineSummary.isNotBlank()) {
                                        Text(
                                            idea.outlineSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "Build layout",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
