package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.NoteEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiAssistantRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class SmartSuggestionsResult(
    val suggestedTitle: String,
    val suggestedTags: List<String>,
    val suggestedFolder: String,
    val actionItems: List<String>,
    val decisions: List<String>
)

data class FlashcardItem(val front: String, val back: String)
data class QuizQuestionItem(val question: String, val options: List<String>, val answer: String)

data class StudyPackResult(
    val flashcards: List<FlashcardItem>,
    val quiz: List<QuizQuestionItem>
)

data class AskNotesAnswer(
    val foundInNotes: Boolean,
    val answer: String,
    val citedNoteTitle: String,
    val citedPassage: String
)

data class AiTemplateDesign(
    val templateName: String,
    val category: String,
    val description: String,
    val defaultTitle: String,
    val contentTemplate: String,
    val checklistItems: List<String>,
    val suggestedTags: List<String>,
    val designRationale: String,
    val recommendedColorHex: String
)

data class AiStructureSuggestion(
    val layoutName: String,
    val whyItWorks: String,
    val outlineSummary: String,
    val templatePrompt: String
)

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Success(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

class AiAssistantRepository {
    private fun createTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryTextModel by lazy {
        createTextModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackTextModel by lazy {
        createTextModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val smartSuggestionsSchema = Schema.obj(
        properties = mapOf(
            "suggestedTitle" to Schema.string("Concise descriptive title for the note"),
            "suggestedTags" to Schema.array(Schema.string(), "3 to 5 relevant short tags without #"),
            "suggestedFolder" to Schema.string("Recommended folder or category name"),
            "actionItems" to Schema.array(Schema.string(), "Actionable checklist items extracted from text"),
            "decisions" to Schema.array(Schema.string(), "Key decisions found in meeting or project notes")
        )
    )

    private fun smartSuggestionsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = smartSuggestionsSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primarySmartModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = smartSuggestionsConfig(ThinkingLevel.LOW))
    }
    private val fallbackSmartModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = smartSuggestionsConfig(ThinkingLevel.MINIMAL))
    }

    private val studyPackSchema = Schema.obj(
        properties = mapOf(
            "flashcards" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "front" to Schema.string("Question or term"),
                        "back" to Schema.string("Clear concise answer")
                    )
                )
            ),
            "quiz" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string("Multiple-choice question"),
                        "options" to Schema.array(Schema.string(), "4 answer options"),
                        "answer" to Schema.string("Correct option verbatim")
                    )
                )
            )
        )
    )

    private fun studyPackConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = studyPackSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryStudyModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = studyPackConfig(ThinkingLevel.LOW))
    }
    private val fallbackStudyModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = studyPackConfig(ThinkingLevel.MINIMAL))
    }

    private val askNotesSchema = Schema.obj(
        properties = mapOf(
            "foundInNotes" to Schema.boolean("True only if the provided notes contain the answer"),
            "answer" to Schema.string("Answer strictly grounded in the notes, or clear notice if not found"),
            "citedNoteTitle" to Schema.string("Title of the best matching source note, or empty if not found"),
            "citedPassage" to Schema.string("Exact short passage from that note supporting the answer")
        )
    )

    private fun askNotesConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = askNotesSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryAskModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = askNotesConfig(ThinkingLevel.LOW))
    }
    private val fallbackAskModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = askNotesConfig(ThinkingLevel.MINIMAL))
    }

    private val templateDesignSchema = Schema.obj(
        properties = mapOf(
            "templateName" to Schema.string("Short template name, 2-4 words"),
            "category" to Schema.string("Category such as Work, Study, Personal, Finance, Productivity, or Life"),
            "description" to Schema.string("One-line description of what this template helps organize"),
            "defaultTitle" to Schema.string("Suggested default title for a new note using this template"),
            "contentTemplate" to Schema.string("Rich structured Markdown template body with ## headings, bullet prompts, and a compact Markdown table when helpful"),
            "checklistItems" to Schema.array(Schema.string(), "Optional actionable checklist items (empty if none needed)"),
            "suggestedTags" to Schema.array(Schema.string(), "2 to 4 short tags without #"),
            "designRationale" to Schema.string("1-2 sentences explaining how this Notion-style structure fits the user's goal"),
            "recommendedColorHex" to Schema.enumeration(
                listOf("#FFFDF9", "#FFF4DC", "#E4F6F1", "#E6F0FA", "#EEEBFF", "#FFEAE4", "#FCE8F1"),
                "Best subtle card background hex color for this template"
            )
        )
    )

    private fun templateDesignConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = templateDesignSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryTemplateModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = templateDesignConfig(ThinkingLevel.LOW))
    }
    private val fallbackTemplateModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = templateDesignConfig(ThinkingLevel.MINIMAL))
    }

    private val structureSuggestionsSchema = Schema.obj(
        properties = mapOf(
            "suggestions" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "layoutName" to Schema.string("Short catchy name of the Notion-style layout"),
                        "whyItWorks" to Schema.string("Why this design fits the user's need in 1 sentence"),
                        "outlineSummary" to Schema.string("Concise preview of sections, tables, or checklists included"),
                        "templatePrompt" to Schema.string("Specific prompt to generate this exact template")
                    )
                ),
                "3 distinct structure options"
            )
        )
    )

    private fun structureSuggestionsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = structureSuggestionsSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryStructureModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = structureSuggestionsConfig(ThinkingLevel.LOW))
    }
    private val fallbackStructureModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = structureSuggestionsConfig(ThinkingLevel.MINIMAL))
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryTextModel,
        fallback: GenerativeModel = fallbackTextModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun streamTextTransform(prompt: String): Flow<AiStreamState> = flow {
        emit(AiStreamState.Loading)
        try {
            val fullText = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        emit(AiStreamState.Streaming(sb.toString()))
                    }
                }
                sb.toString()
            }
            if (fullText.isNotBlank()) {
                emit(AiStreamState.Success(fullText))
            } else {
                emit(AiStreamState.Error("AI returned an empty response."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI generation timed out", e)
            emit(AiStreamState.Error("AI request timed out. Check connection and try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI generation failed", e)
            emit(AiStreamState.Error(e.localizedMessage ?: "AI request failed."))
        }
    }

    suspend fun generateSmartSuggestions(noteTitle: String, noteBody: String): Result<SmartSuggestionsResult> {
        return try {
            val prompt = "Analyze this note and suggest a title, 3-5 tags, a folder category, action items, and key decisions.\n\nTitle: $noteTitle\n\nBody:\n${noteBody.take(12000)}"
            val jsonStr = runWithFallback(primarySmartModel, fallbackSmartModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val obj = JSONObject(jsonStr)
            val tagsArr = obj.optJSONArray("suggestedTags")
            val actionsArr = obj.optJSONArray("actionItems")
            val decisionsArr = obj.optJSONArray("decisions")
            Result.success(
                SmartSuggestionsResult(
                    suggestedTitle = obj.optString("suggestedTitle", noteTitle),
                    suggestedTags = (0 until (tagsArr?.length() ?: 0)).map { tagsArr!!.getString(it) },
                    suggestedFolder = obj.optString("suggestedFolder", "General"),
                    actionItems = (0 until (actionsArr?.length() ?: 0)).map { actionsArr!!.getString(it) },
                    decisions = (0 until (decisionsArr?.length() ?: 0)).map { decisionsArr!!.getString(it) }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart suggestions failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateStudyPack(noteTitle: String, noteBody: String): Result<StudyPackResult> {
        return try {
            val prompt = "Create 5 study flashcards and 4 multiple-choice quiz questions from these study notes (keep the same language as the notes: Hindi or English).\n\nTitle: $noteTitle\n\nNotes:\n${noteBody.take(14000)}"
            val jsonStr = runWithFallback(primaryStudyModel, fallbackStudyModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val obj = JSONObject(jsonStr)
            val fcArr = obj.optJSONArray("flashcards")
            val quizArr = obj.optJSONArray("quiz")
            val flashcards = (0 until (fcArr?.length() ?: 0)).map { i ->
                val o = fcArr!!.getJSONObject(i)
                FlashcardItem(o.getString("front"), o.getString("back"))
            }
            val quiz = (0 until (quizArr?.length() ?: 0)).map { i ->
                val o = quizArr!!.getJSONObject(i)
                val optsArr = o.getJSONArray("options")
                val opts = (0 until optsArr.length()).map { optsArr.getString(it) }
                QuizQuestionItem(o.getString("question"), opts, o.getString("answer"))
            }
            Result.success(StudyPackResult(flashcards, quiz))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Study pack generation failed", e)
            Result.failure(e)
        }
    }

    // Ask My Notes — strictly excludes locked notes!
    suspend fun askMyNotes(question: String, unlockedNotes: List<NoteEntity>): Result<AskNotesAnswer> {
        return try {
            val safeUnlocked = unlockedNotes.filter { !it.isLocked && !it.isTrashed }
            if (safeUnlocked.isEmpty()) {
                return Result.success(
                    AskNotesAnswer(
                        foundInNotes = false,
                        answer = "No unlocked notes are available to search. (Locked notes are excluded by default for your privacy.)",
                        citedNoteTitle = "",
                        citedPassage = ""
                    )
                )
            }
            val contextCorpus = safeUnlocked.take(25).joinToString("\n\n---\n\n") { n ->
                "NOTE TITLE: ${n.title.ifBlank { "Untitled" }}\nCONTENT:\n${n.content.take(1500)}"
            }
            val prompt = """
                Answer the user's question ONLY using the provided notes below.
                If the answer is not in the notes, set foundInNotes=false and clearly state that the answer was not found in their notes.
                If found, cite the exact note title and a short source passage.
                Respond in the same language as the question (Hindi or English).

                QUESTION: $question

                NOTES:
                $contextCorpus
            """.trimIndent()

            val jsonStr = runWithFallback(primaryAskModel, fallbackAskModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val obj = JSONObject(jsonStr)
            Result.success(
                AskNotesAnswer(
                    foundInNotes = obj.optBoolean("foundInNotes", false),
                    answer = obj.optString("answer", ""),
                    citedNoteTitle = obj.optString("citedNoteTitle", ""),
                    citedPassage = obj.optString("citedPassage", "")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Ask My Notes failed", e)
            Result.failure(e)
        }
    }

    suspend fun suggestNoteStructures(
        userNeed: String,
        currentTitle: String = "",
        currentBody: String = ""
    ): Result<List<AiStructureSuggestion>> {
        return try {
            val existingContext = if (currentTitle.isNotBlank() || currentBody.isNotBlank()) {
                "\n\nExisting Note Context:\nTitle: $currentTitle\nBody:\n${currentBody.take(2000)}"
            } else ""
            val prompt = """
                You are a Notion-style workspace & note-architecture designer.
                Suggest 3 distinct, practical note/template design structures tailored to the user's need.
                Respond in the same language as the user's request (Hindi, English, or Hinglish).
                Each option should propose a thoughtful structure (e.g., Kanban/Tracker, Cornell Notes, Table + Checklist, Decision Matrix, Daily Reflection).

                USER NEED: $userNeed$existingContext
            """.trimIndent()

            val jsonStr = runWithFallback(primaryStructureModel, fallbackStructureModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val obj = JSONObject(jsonStr.trim())
            val arr = obj.optJSONArray("suggestions")
            val list = (0 until (arr?.length() ?: 0)).map { i ->
                val item = arr!!.getJSONObject(i)
                AiStructureSuggestion(
                    layoutName = item.optString("layoutName"),
                    whyItWorks = item.optString("whyItWorks"),
                    outlineSummary = item.optString("outlineSummary"),
                    templatePrompt = item.optString("templatePrompt")
                )
            }.filter { it.layoutName.isNotBlank() }
            if (list.isEmpty()) {
                Result.failure(IllegalStateException("AI returned no layout ideas. Please try rephrasing."))
            } else {
                Result.success(list)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Suggest note structures failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateCustomTemplate(
        userNeed: String,
        existingTitle: String = "",
        existingBody: String = ""
    ): Result<AiTemplateDesign> {
        return try {
            val existingContext = if (existingTitle.isNotBlank() || existingBody.isNotBlank()) {
                "\n\nIncorporate or improve upon the user's existing draft:\nTitle: $existingTitle\nBody:\n${existingBody.take(4000)}"
            } else ""
            val prompt = """
                Design a clean, Notion-style reusable note template tailored strictly to the user's request.
                Match the language of the request (Hindi, English, or Hinglish).
                Make `contentTemplate` crisp and immediately usable with clear `##` headings, bullet prompts, and a Markdown table (`| Col | Col |`) whenever tracking or comparison helps.
                Keep `checklistItems` practical and concise (0 to 6 items).

                USER NEED: $userNeed$existingContext
            """.trimIndent()

            val jsonStr = runWithFallback(primaryTemplateModel, fallbackTemplateModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { buf.append(it.text.orEmpty()) }
                buf.toString()
            }
            val obj = JSONObject(jsonStr.trim())
            val checkArr = obj.optJSONArray("checklistItems")
            val tagsArr = obj.optJSONArray("suggestedTags")
            val checklist = (0 until (checkArr?.length() ?: 0)).map { checkArr!!.getString(it) }.filter { it.isNotBlank() }
            val content = obj.optString("contentTemplate", "")
            if (content.isBlank() && checklist.isEmpty()) {
                return Result.failure(IllegalStateException("AI returned an empty template. Please try again."))
            }
            Result.success(
                AiTemplateDesign(
                    templateName = obj.optString("templateName", "Custom Template"),
                    category = obj.optString("category", "Custom"),
                    description = obj.optString("description", ""),
                    defaultTitle = obj.optString("defaultTitle", "New Note"),
                    contentTemplate = content,
                    checklistItems = checklist,
                    suggestedTags = (0 until (tagsArr?.length() ?: 0)).map { tagsArr!!.getString(it) }.filter { it.isNotBlank() },
                    designRationale = obj.optString("designRationale", ""),
                    recommendedColorHex = obj.optString("recommendedColorHex", "#FFFDF9")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Generate custom template failed", e)
            Result.failure(e)
        }
    }

    suspend fun transcribeHandwritingBitmap(bitmap: Bitmap): Result<String> {
        return try {
            val prompt = content {
                image(bitmap)
                text(
                    "Transcribe the handwritten text in this image accurately in its original language " +
                        "(Hindi/Devanagari, English, or numbers). Return ONLY the transcribed text without extra commentary or quotes. " +
                        "If there is no readable handwriting (only blank space or simple geometric shapes), return an empty string."
                )
            }
            val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
                model.generateContent(prompt).text.orEmpty()
            }.trim()
            Result.success(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Handwriting bitmap transcription failed", e)
            Result.failure(e)
        }
    }

    // Local/offline duplicate & similar notes detector (works even without AI or internet!)
    fun findSimilarNotesLocally(target: NoteEntity, candidates: List<NoteEntity>): List<Pair<NoteEntity, Int>> {
        val targetTokens = tokenize(target.title + " " + target.content)
        if (targetTokens.isEmpty()) return emptyList()
        return candidates
            .filter { it.id != target.id && !it.isLocked && !it.isTrashed }
            .mapNotNull { other ->
                val otherTokens = tokenize(other.title + " " + other.content)
                if (otherTokens.isEmpty()) null else {
                    val inter = targetTokens.intersect(otherTokens).size.toFloat()
                    val union = targetTokens.union(otherTokens).size.toFloat()
                    val pct = ((inter / union) * 100f).toInt()
                    if (pct >= 28) other to pct else null
                }
            }
            .sortedByDescending { it.second }
            .take(5)
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase().split(Regex("\\s+"))
            .map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }
            .filter { it.length > 2 }
            .toSet()
}
