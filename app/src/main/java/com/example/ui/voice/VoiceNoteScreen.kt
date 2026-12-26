package com.example.ui.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.AiAssistantRepository
import com.example.data.ai.AiStreamState
import com.example.data.local.AudioRecordingEntity
import com.example.data.local.NoteType
import com.example.data.local.TranscriptEntity
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.export.DocumentExportImportManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.util.UUID

data class TimestampNote(val millis: Long, val text: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceNoteScreen(
    targetNoteId: String?,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    aiRepository: AiAssistantRepository,
    aiAllowed: Boolean,
    onSavedToNote: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasAudioPerm = granted
    }

    var activeNoteId by remember { mutableStateOf(targetNoteId) }
    val recordings by (activeNoteId?.let { mediaRepository.observeRecordingsForNote(it) }
        ?: kotlinx.coroutines.flow.flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    val transcripts by (activeNoteId?.let { mediaRepository.observeTranscriptsForNote(it) }
        ?: kotlinx.coroutines.flow.flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())

    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var currentFile by remember { mutableStateOf<File?>(null) }
    val waveform = remember { mutableStateListOf<Float>() }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }

    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playingRecordingId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playPositionMs by remember { mutableIntStateOf(0) }
    var playDurationMs by remember { mutableIntStateOf(1) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var speechLanguage by remember { mutableStateOf("hi-IN") }
    var isListeningSpeech by remember { mutableStateOf(false) }
    var editableTranscript by remember { mutableStateOf("") }
    val timestampNotes = remember { mutableStateListOf<TimestampNote>() }
    var timestampDraft by remember { mutableStateOf("") }

    var aiStreamState by remember { mutableStateOf<AiStreamState>(AiStreamState.Idle) }

    LaunchedEffect(transcripts) {
        if (editableTranscript.isBlank() && transcripts.isNotEmpty()) {
            editableTranscript = transcripts.first().fullText
        }
    }

    // Live timer + amplitude polling + checkpoint interrupt recovery
    LaunchedEffect(isRecording, isPaused) {
        while (isRecording && !isPaused) {
            delay(150L)
            elapsedMs += 150L
            val amp = runCatching { (recorder?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0.05f)
            waveform.add(amp.coerceIn(0.05f, 1f))
            if (waveform.size > 120) waveform.removeAt(0)
        }
    }

    LaunchedEffect(isPlaying, playingRecordingId) {
        while (isPlaying) {
            delay(200L)
            player?.let { p ->
                if (p.isPlaying) {
                    playPositionMs = p.currentPosition
                    playDurationMs = p.duration.coerceAtLeast(1)
                } else {
                    isPlaying = false
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { player?.release() }
        }
    }

    fun startRecording() {
        if (!hasAudioPerm) {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        scope.launch {
            val nId = activeNoteId ?: notesRepository.createNote(
                title = "Voice Note",
                content = "",
                noteType = NoteType.VOICE
            ).id.also { activeNoteId = it }

            val dir = File(context.filesDir, "aline_audio/$nId").apply { mkdirs() }
            val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            currentFile = outFile
            waveform.clear()
            elapsedMs = 0L

            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            try {
                mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioSamplingRate(44100)
                mr.setAudioEncodingBitRate(96000)
                mr.setOutputFile(outFile.absolutePath)
                mr.prepare()
                mr.start()
                recorder = mr
                isRecording = true
                isPaused = false
            } catch (e: Exception) {
                runCatching { mr.release() }
                snackbarHostState.showSnackbar("Unable to start recorder: ${e.localizedMessage}")
            }
        }
    }

    fun stopAndSaveRecording(recovered: Boolean = false) {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        isRecording = false
        isPaused = false

        val file = currentFile ?: return
        val nId = activeNoteId ?: return
        if (!file.exists() || file.length() == 0L) return

        scope.launch {
            val recId = UUID.randomUUID().toString()
            val wfJson = JSONArray(waveform.map { it.toDouble() }).toString()
            mediaRepository.saveRecording(
                AudioRecordingEntity(
                    id = recId,
                    noteId = nId,
                    filePath = file.absolutePath,
                    durationMillis = elapsedMs,
                    waveformJson = wfJson,
                    isRecovered = recovered
                )
            )
            mediaRepository.saveLocalFileAttachment(
                noteId = nId,
                file = file,
                fileName = file.name,
                mimeType = "audio/mp4",
                attachmentType = "AUDIO",
                extractedText = editableTranscript
            )
            if (editableTranscript.isNotBlank()) {
                mediaRepository.saveTranscript(
                    TranscriptEntity(
                        recordingId = recId,
                        noteId = nId,
                        language = speechLanguage,
                        fullText = editableTranscript
                    )
                )
            }
            snackbarHostState.showSnackbar("Voice recording saved safely.")
        }
    }

    fun toggleSpeechRecognition() {
        if (!hasAudioPerm) {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            scope.launch { snackbarHostState.showSnackbar("On-device speech recognition service unavailable.") }
            return
        }
        isListeningSpeech = true
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { isListeningSpeech = false }
            override fun onError(error: Int) {
                isListeningSpeech = false
                sr.destroy()
            }
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) {
                    editableTranscript = if (editableTranscript.isBlank()) spoken else "$editableTranscript\n$spoken"
                }
                isListeningSpeech = false
                sr.destroy()
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLanguage)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        sr.startListening(intent)
    }

    fun playOrSeekRecording(rec: AudioRecordingEntity, seekToMs: Int? = null) {
        if (playingRecordingId == rec.id && player != null) {
            if (seekToMs != null) {
                player?.seekTo(seekToMs)
                if (player?.isPlaying != true) {
                    player?.start()
                    isPlaying = true
                }
            } else if (isPlaying) {
                player?.pause()
                isPlaying = false
            } else {
                player?.start()
                isPlaying = true
            }
            return
        }
        runCatching { player?.release() }
        val mp = MediaPlayer().apply {
            setDataSource(rec.filePath)
            prepare()
            if (seekToMs != null) seekTo(seekToMs)
            playbackParams = PlaybackParams().setSpeed(playbackSpeed)
            start()
        }
        player = mp
        playingRecordingId = rec.id
        playDurationMs = mp.duration.coerceAtLeast(1)
        isPlaying = true
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Voice Studio & Transcript") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (isRecording) stopAndSaveRecording(recovered = true)
                        onBack()
                    }, modifier = Modifier.testTag("voice_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (activeNoteId != null) {
                        TextButton(onClick = {
                            scope.launch {
                                val id = activeNoteId!!
                                val note = notesRepository.getNoteById(id)
                                if (note != null) {
                                    val tsBlock = timestampNotes.joinToString("\n") { "[${formatDuration(it.millis)}] ${it.text}" }
                                    val combined = listOf(editableTranscript, tsBlock).filter { it.isNotBlank() }.joinToString("\n\n")
                                    notesRepository.saveNoteEdits(id, note.title, combined, createVersionSnapshot = true, changeSummary = "Saved Voice Transcript")
                                }
                                onSavedToNote(id)
                            }
                        }) {
                            Text("Save Note")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Recorder Card
            item {
                Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            formatDuration(elapsedMs),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold
                        )
                        // Waveform visual
                        val primaryColor = MaterialTheme.colorScheme.primary
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            val barCount = waveform.size.coerceAtLeast(1)
                            val step = size.width / barCount.coerceAtLeast(30)
                            val midY = size.height / 2f
                            waveform.forEachIndexed { idx, amp ->
                                val barH = amp * size.height * 0.8f
                                val x = idx * step + 6f
                                drawLine(
                                    color = primaryColor,
                                    start = Offset(x, midY - barH / 2f),
                                    end = Offset(x, midY + barH / 2f),
                                    strokeWidth = 5f
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!isRecording) {
                                Button(
                                    onClick = { startRecording() },
                                    shape = CircleShape,
                                    modifier = Modifier.size(64.dp).testTag("voice_record_btn")
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = "Start Recording")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        if (isPaused) {
                                            recorder?.resume()
                                            isPaused = false
                                        } else {
                                            recorder?.pause()
                                            isPaused = true
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isPaused) "Resume" else "Pause")
                                }
                                Button(
                                    onClick = { stopAndSaveRecording() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("voice_stop_btn")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop & Save")
                                }
                            }
                        }

                        // Timestamp note quick entry
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = timestampDraft,
                                onValueChange = { timestampDraft = it },
                                label = { Text("Add Timestamp Note (${formatDuration(elapsedMs)})") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalIconButton(onClick = {
                                if (timestampDraft.isNotBlank()) {
                                    timestampNotes.add(TimestampNote(elapsedMs, timestampDraft.trim()))
                                    timestampDraft = ""
                                }
                            }) {
                                Icon(Icons.Default.AddComment, contentDescription = "Add Timestamp Note")
                            }
                        }
                    }
                }
            }

            if (timestampNotes.isNotEmpty()) {
                item {
                    Text("Timestamp Bookmarks (Tap to Jump Audio)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                items(timestampNotes) { ts ->
                    Surface(
                        tonalElevation = 1.dp,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            recordings.firstOrNull()?.let { rec -> playOrSeekRecording(rec, ts.millis.toInt()) }
                        }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(formatDuration(ts.millis), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text(ts.text)
                        }
                    }
                }
            }

            // Saved recordings playback list
            if (recordings.isNotEmpty()) {
                item {
                    Text("Recorded Clips (${recordings.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                items(recordings, key = { it.id }) { rec ->
                    val isThisPlaying = playingRecordingId == rec.id && isPlaying
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(onClick = { playOrSeekRecording(rec) }) {
                                    Icon(if (isThisPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle, contentDescription = "Play/Pause")
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(File(rec.filePath).name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    Text("Duration: ${formatDuration(rec.durationMillis)}", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = {
                                    playbackSpeed = when (playbackSpeed) {
                                        1.0f -> 1.25f
                                        1.25f -> 1.5f
                                        1.5f -> 2.0f
                                        2.0f -> 0.75f
                                        else -> 1.0f
                                    }
                                    runCatching {
                                        player?.let { p -> if (playingRecordingId == rec.id) p.playbackParams = PlaybackParams().setSpeed(playbackSpeed) }
                                    }
                                }) {
                                    Text("${playbackSpeed}x")
                                }
                            }
                            if (playingRecordingId == rec.id) {
                                Slider(
                                    value = playPositionMs.toFloat(),
                                    onValueChange = { pos ->
                                        playPositionMs = pos.toInt()
                                        player?.seekTo(playPositionMs)
                                    },
                                    valueRange = 0f..playDurationMs.toFloat().coerceAtLeast(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Speech-to-Text + Editable Transcript + Export + AI Summary
            item {
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Transcript", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            FilterChip(
                                selected = speechLanguage == "hi-IN",
                                onClick = { speechLanguage = "hi-IN" },
                                label = { Text("हिन्दी") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = speechLanguage == "en-IN",
                                onClick = { speechLanguage = "en-IN" },
                                label = { Text("English") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { toggleSpeechRecognition() },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("voice_dictate_btn")
                            ) {
                                Icon(Icons.Default.RecordVoiceOver, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isListeningSpeech) "Listening..." else "Speech to Text")
                            }
                            OutlinedButton(
                                onClick = {
                                    val txtFile = File(context.cacheDir, "transcript_${System.currentTimeMillis()}.txt")
                                    txtFile.writeText(editableTranscript)
                                    DocumentExportImportManager.shareFile(context, txtFile, "text/plain")
                                },
                                enabled = editableTranscript.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Export TXT") }
                        }

                        OutlinedTextField(
                            value = editableTranscript,
                            onValueChange = { editableTranscript = it },
                            label = { Text("Editable & Searchable Transcript") },
                            minLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (aiAllowed && editableTranscript.isNotBlank()) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val prompt = "Summarize this voice transcript and extract clear action items in the same language (Hindi or English):\n\n$editableTranscript"
                                        aiRepository.streamTextTransform(prompt).collect { aiStreamState = it }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("AI Summary & Action Items")
                            }
                        }

                        when (val st = aiStreamState) {
                            AiStreamState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            is AiStreamState.Streaming -> Text(st.text, style = MaterialTheme.typography.bodyMedium)
                            is AiStreamState.Success -> {
                                Surface(tonalElevation = 2.dp, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(st.text, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            is AiStreamState.Error -> Text(st.message, color = MaterialTheme.colorScheme.error)
                            AiStreamState.Idle -> Unit
                        }
                    }
                }
            }
        }
    }
}

private fun formatDuration(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
