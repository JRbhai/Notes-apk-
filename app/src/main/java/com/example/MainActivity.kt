package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.firebase.configureAppCheck
import com.example.core.prefs.UserPreferencesRepository
import com.example.core.prefs.UserSettings
import com.example.core.strings.LocalStrings
import com.example.core.strings.ProvideAppStrings
import com.example.data.ai.AiAssistantRepository
import com.example.data.local.AlineDatabase
import com.example.data.local.NoteType
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.reminders.ReminderScheduler
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.drawing.DrawingCanvasScreen
import com.example.ui.editor.NoteEditorScreen
import com.example.ui.organize.OrganizeAndTemplatesScreen
import com.example.ui.organize.OrganizeTab
import com.example.ui.pdf.PdfReaderScreen
import com.example.ui.scanner.ScannerOcrScreen
import com.example.ui.search.GlobalSearchScreen
import com.example.ui.security.AppLockOverlay
import com.example.ui.settings.SettingsScreen
import com.example.ui.tasks.TasksCalendarScreen
import com.example.ui.theme.AlineNotesTheme
import com.example.ui.tools.StudioHubScreen
import com.example.ui.voice.VoiceNoteScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

sealed interface AlineRoute {
    @Serializable data object Dashboard : AlineRoute
    @Serializable data class Organize(val initialTab: String = OrganizeTab.FOLDERS.name) : AlineRoute
    @Serializable data object Tasks : AlineRoute
    @Serializable data object Studio : AlineRoute
    @Serializable data object Settings : AlineRoute
    @Serializable data object Search : AlineRoute
    @Serializable data class Editor(val noteId: String) : AlineRoute
    @Serializable data class Drawing(val noteId: String) : AlineRoute
    @Serializable data class Scanner(val targetNoteId: String? = null) : AlineRoute
    @Serializable data class PdfReader(val pdfPath: String? = null) : AlineRoute
    @Serializable data class Voice(val targetNoteId: String? = null) : AlineRoute
}

class MainActivity : FragmentActivity() {

    private var pendingIncomingIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // App Check MUST be configured before Firebase AI / Firestore calls or setContent
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        ReminderScheduler.ensureChannels(this)
        pendingIncomingIntent = intent

        setContent {
            val context = applicationContext
            val db = remember { AlineDatabase.getInstance(context) }
            val prefsRepository = remember { UserPreferencesRepository(context) }
            val notesRepository = remember { NotesRepository(db) }
            val mediaRepository = remember { MediaAttachmentRepository(context, db, notesRepository) }
            val aiRepository = remember { AiAssistantRepository() }

            val settings by prefsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

            // Sync FLAG_SECURE with hideInRecents setting (defaults to false so screen casting / streaming works)
            LaunchedEffect(settings.hideInRecents) {
                if (settings.hideInRecents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            AlineNotesTheme(
                themeMode = settings.themeMode,
                accentPreset = settings.accentPreset
            ) {
                ProvideAppStrings(language = settings.appLanguage) {
                    AlineRootApp(
                        settings = settings,
                        prefsRepository = prefsRepository,
                        db = db,
                        notesRepository = notesRepository,
                        mediaRepository = mediaRepository,
                        aiRepository = aiRepository,
                        incomingIntent = pendingIncomingIntent,
                        onIntentConsumed = { pendingIncomingIntent = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingIncomingIntent = intent
    }
}

@Composable
private fun AlineRootApp(
    settings: UserSettings,
    prefsRepository: UserPreferencesRepository,
    db: AlineDatabase,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    aiRepository: AiAssistantRepository,
    incomingIntent: Intent?,
    onIntentConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isAppLocked by remember(settings.appLockEnabled) { mutableStateOf(settings.appLockEnabled) }
    var lastBackgroundedAt by remember { mutableLongStateOf(0L) }
    var dirtyDraftRecoveryTitle by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Crash / dirty-draft recovery check on startup
    LaunchedEffect(Unit) {
        val dirty = notesRepository.getDirtyDrafts().firstOrNull()
        if (dirty != null) {
            dirtyDraftRecoveryTitle = dirty.id to dirty.title.ifBlank { "Unsaved Draft" }
        }
    }

    // Auto-lock inactivity lifecycle observer
    DisposableEffect(lifecycleOwner, settings.appLockEnabled, settings.autoLockSeconds) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                lastBackgroundedAt = System.currentTimeMillis()
            } else if (event == Lifecycle.Event.ON_START && settings.appLockEnabled && lastBackgroundedAt > 0L) {
                val elapsedSec = (System.currentTimeMillis() - lastBackgroundedAt) / 1000L
                if (elapsedSec >= settings.autoLockSeconds) {
                    isAppLocked = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openNoteSmartly(id: String) {
        scope.launch {
            val n = notesRepository.getNoteById(id)
            val isDrawingBook = n?.noteType == NoteType.DRAWING.name ||
                (n != null && notesRepository.getDecryptedContent(n).isBlank() &&
                    mediaRepository.getAllStrokesForNote(id).isNotEmpty())
            if (isDrawingBook) {
                navController.navigate(AlineRoute.Drawing(id))
            } else {
                navController.navigate(AlineRoute.Editor(id))
            }
        }
    }

    // Handle Widget actions, App Shortcuts, Notification taps, and Share Sheet intents
    LaunchedEffect(incomingIntent) {
        val intent = incomingIntent ?: return@LaunchedEffect
        val openNoteId = intent.getStringExtra("open_note_id")
        val quickAction = intent.getStringExtra("quick_action")

        when {
            !openNoteId.isNullOrBlank() -> {
                openNoteSmartly(openNoteId)
            }
            quickAction == "ACTION_NEW_TEXT" -> {
                val n = notesRepository.createNote(colorHex = settings.defaultNoteColorHex, paperStyle = settings.defaultPaperStyle.key, fontSizeSp = settings.defaultFontSizeSp)
                navController.navigate(AlineRoute.Editor(n.id))
            }
            quickAction == "ACTION_NEW_CHECKLIST" -> {
                val n = notesRepository.createNote(title = "Checklist", noteType = NoteType.CHECKLIST, colorHex = settings.defaultNoteColorHex, checklistItems = listOf("First item"))
                navController.navigate(AlineRoute.Editor(n.id))
            }
            quickAction == "ACTION_NEW_VOICE" -> {
                navController.navigate(AlineRoute.Voice(null))
            }
            quickAction == "ACTION_NEW_SCAN" -> {
                navController.navigate(AlineRoute.Scanner(null))
            }
            intent.action == Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                @Suppress("DEPRECATION")
                val streamUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                val mime = intent.type.orEmpty()
                val note = notesRepository.createNote(
                    title = if (sharedText != null) "Shared Clip" else "Shared Attachment",
                    content = sharedText.orEmpty(),
                    noteType = if (mime.contains("pdf")) NoteType.PDF else NoteType.TEXT,
                    colorHex = settings.defaultNoteColorHex
                )
                if (streamUri != null) {
                    val attType = when {
                        mime.startsWith("image/") -> "IMAGE"
                        mime.contains("pdf") -> "PDF"
                        else -> "OTHER"
                    }
                    val fname = navController.context.contentResolver.query(streamUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: "shared_file"
                    mediaRepository.importUriAttachment(note.id, streamUri, attType, fname)
                }
                navController.navigate(AlineRoute.Editor(note.id))
            }
            intent.action == Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (!uris.isNullOrEmpty()) {
                    val note = notesRepository.createNote(title = "Shared Images (${uris.size})", noteType = NoteType.SCAN, colorHex = settings.defaultNoteColorHex)
                    uris.forEachIndexed { idx, u ->
                        mediaRepository.importUriAttachment(note.id, u, "IMAGE", "shared_image_${idx + 1}.jpg")
                    }
                    navController.navigate(AlineRoute.Editor(note.id))
                }
            }
        }
        onIntentConsumed()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination?.route.orEmpty()
    val showTopLevelBar = currentDestination.contains("Dashboard") ||
        currentDestination.contains("Organize") ||
        currentDestination.contains("Tasks") ||
        currentDestination.contains("Studio")

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp && showTopLevelBar
            Scaffold(
                bottomBar = {
                    if (showTopLevelBar && !useRail) {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentDestination.contains("Dashboard"),
                                onClick = {
                                    navController.navigate(AlineRoute.Dashboard) {
                                        popUpTo(AlineRoute.Dashboard) { inclusive = true }
                                    }
                                },
                                icon = { Icon(Icons.Default.Description, contentDescription = strings.homeTab) },
                                label = { Text(strings.homeTab) }
                            )
                            NavigationBarItem(
                                selected = currentDestination.contains("Organize"),
                                onClick = { navController.navigate(AlineRoute.Organize()) },
                                icon = { Icon(Icons.Default.FolderCopy, contentDescription = strings.foldersTab) },
                                label = { Text(strings.foldersTab) }
                            )
                            NavigationBarItem(
                                selected = currentDestination.contains("Tasks"),
                                onClick = { navController.navigate(AlineRoute.Tasks) },
                                icon = { Icon(Icons.Default.CheckCircleOutline, contentDescription = strings.tasksTab) },
                                label = { Text(strings.tasksTab) }
                            )
                            NavigationBarItem(
                                selected = currentDestination.contains("Studio"),
                                onClick = { navController.navigate(AlineRoute.Studio) },
                                icon = { Icon(Icons.Default.AutoFixHigh, contentDescription = strings.toolsTab) },
                                label = { Text(strings.toolsTab) }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    if (useRail) {
                        NavigationRail {
                            NavigationRailItem(
                                selected = currentDestination.contains("Dashboard"),
                                onClick = {
                                    navController.navigate(AlineRoute.Dashboard) {
                                        popUpTo(AlineRoute.Dashboard) { inclusive = true }
                                    }
                                },
                                icon = { Icon(Icons.Default.Description, contentDescription = strings.homeTab) },
                                label = { Text(strings.homeTab) }
                            )
                            NavigationRailItem(
                                selected = currentDestination.contains("Organize"),
                                onClick = { navController.navigate(AlineRoute.Organize()) },
                                icon = { Icon(Icons.Default.FolderCopy, contentDescription = strings.foldersTab) },
                                label = { Text(strings.foldersTab) }
                            )
                            NavigationRailItem(
                                selected = currentDestination.contains("Tasks"),
                                onClick = { navController.navigate(AlineRoute.Tasks) },
                                icon = { Icon(Icons.Default.CheckCircleOutline, contentDescription = strings.tasksTab) },
                                label = { Text(strings.tasksTab) }
                            )
                            NavigationRailItem(
                                selected = currentDestination.contains("Studio"),
                                onClick = { navController.navigate(AlineRoute.Studio) },
                                icon = { Icon(Icons.Default.AutoFixHigh, contentDescription = strings.toolsTab) },
                                label = { Text(strings.toolsTab) }
                            )
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = AlineRoute.Dashboard,
                        modifier = Modifier.weight(1f).fillMaxSize()
                    ) {
                        composable<AlineRoute.Dashboard> {
                            DashboardScreen(
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                prefsRepository = prefsRepository,
                                settings = settings,
                                onOpenNote = { id -> openNoteSmartly(id) },
                                onNewTextNote = {
                                    scope.launch {
                                        val n = notesRepository.createNote(
                                            colorHex = settings.defaultNoteColorHex,
                                            paperStyle = settings.defaultPaperStyle.key,
                                            fontSizeSp = settings.defaultFontSizeSp
                                        )
                                        navController.navigate(AlineRoute.Editor(n.id))
                                    }
                                },
                                onNewChecklistNote = {
                                    scope.launch {
                                        val n = notesRepository.createNote(
                                            title = "Checklist",
                                            noteType = NoteType.CHECKLIST,
                                            colorHex = settings.defaultNoteColorHex,
                                            checklistItems = listOf("First task")
                                        )
                                        navController.navigate(AlineRoute.Editor(n.id))
                                    }
                                },
                                onNewDrawingNote = {
                                    scope.launch {
                                        val n = notesRepository.createNote(
                                            title = "Sketch & Handwriting",
                                            noteType = NoteType.DRAWING,
                                            colorHex = settings.defaultNoteColorHex,
                                            paperStyle = settings.defaultPaperStyle.key
                                        )
                                        navController.navigate(AlineRoute.Drawing(n.id))
                                    }
                                },
                                onOpenScanner = { navController.navigate(AlineRoute.Scanner(null)) },
                                onOpenVoice = { navController.navigate(AlineRoute.Voice(null)) },
                                onOpenPdfReader = { navController.navigate(AlineRoute.PdfReader(null)) },
                                onOpenSearch = { navController.navigate(AlineRoute.Search) },
                                onOpenSettings = { navController.navigate(AlineRoute.Settings) },
                                onOpenTemplates = { navController.navigate(AlineRoute.Organize(OrganizeTab.TEMPLATES.name)) }
                            )
                        }

                        composable<AlineRoute.Organize> { backStack ->
                            val args = backStack.toRoute<AlineRoute.Organize>()
                            val initial = OrganizeTab.entries.firstOrNull { it.name == args.initialTab } ?: OrganizeTab.FOLDERS
                            OrganizeAndTemplatesScreen(
                                initialTab = initial,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                aiRepository = aiRepository,
                                aiConsentGranted = settings.aiConsentGranted && settings.aiEnabled,
                                onGrantAiConsent = { scope.launch { prefsRepository.setAiConsent(true) } },
                                settings = settings,
                                onOpenNote = { id -> openNoteSmartly(id) }
                            )
                        }

                        composable<AlineRoute.Tasks> {
                            TasksCalendarScreen(
                                notesRepository = notesRepository,
                                onOpenNote = { id -> openNoteSmartly(id) }
                            )
                        }

                        composable<AlineRoute.Studio> {
                            StudioHubScreen(
                                onOpenDrawing = {
                                    scope.launch {
                                        val n = notesRepository.createNote(title = "Drawing Notebook", noteType = NoteType.DRAWING, paperStyle = settings.defaultPaperStyle.key)
                                        navController.navigate(AlineRoute.Drawing(n.id))
                                    }
                                },
                                onOpenScanner = { navController.navigate(AlineRoute.Scanner(null)) },
                                onOpenPdfReader = { navController.navigate(AlineRoute.PdfReader(null)) },
                                onOpenVoice = { navController.navigate(AlineRoute.Voice(null)) },
                                onOpenTemplates = { navController.navigate(AlineRoute.Organize(OrganizeTab.TEMPLATES.name)) }
                            )
                        }

                        composable<AlineRoute.Settings> {
                            SettingsScreen(
                                settings = settings,
                                prefsRepository = prefsRepository,
                                db = db,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AlineRoute.Search> {
                            GlobalSearchScreen(
                                notesRepository = notesRepository,
                                aiRepository = aiRepository,
                                aiAllowed = settings.aiEnabled,
                                onOpenNote = { id -> openNoteSmartly(id) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AlineRoute.Editor> { backStack ->
                            val args = backStack.toRoute<AlineRoute.Editor>()
                            NoteEditorScreen(
                                noteId = args.noteId,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                aiRepository = aiRepository,
                                aiConsentGranted = settings.aiConsentGranted && settings.aiEnabled,
                                onGrantAiConsent = { scope.launch { prefsRepository.setAiConsent(true) } },
                                onBack = { navController.popBackStack() },
                                onOpenDrawing = { id -> navController.navigate(AlineRoute.Drawing(id)) },
                                onOpenPdf = { path -> navController.navigate(AlineRoute.PdfReader(path)) },
                                onOpenVoice = { id -> navController.navigate(AlineRoute.Voice(id)) },
                                onOpenNote = { id -> openNoteSmartly(id) }
                            )
                        }

                        composable<AlineRoute.Drawing> { backStack ->
                            val args = backStack.toRoute<AlineRoute.Drawing>()
                            DrawingCanvasScreen(
                                noteId = args.noteId,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                aiRepository = aiRepository,
                                aiEnabled = settings.aiEnabled,
                                defaultPaperStyle = settings.defaultPaperStyle,
                                initialPalmRejection = settings.palmRejectionEnabled,
                                onOpenNoteEditor = { id -> navController.navigate(AlineRoute.Editor(id)) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AlineRoute.Scanner> { backStack ->
                            val args = backStack.toRoute<AlineRoute.Scanner>()
                            ScannerOcrScreen(
                                targetNoteId = args.targetNoteId,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                onSavedToNote = { savedId ->
                                    navController.popBackStack()
                                    navController.navigate(AlineRoute.Editor(savedId))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AlineRoute.PdfReader> { backStack ->
                            val args = backStack.toRoute<AlineRoute.PdfReader>()
                            PdfReaderScreen(
                                initialPdfPath = args.pdfPath,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AlineRoute.Voice> { backStack ->
                            val args = backStack.toRoute<AlineRoute.Voice>()
                            VoiceNoteScreen(
                                targetNoteId = args.targetNoteId,
                                notesRepository = notesRepository,
                                mediaRepository = mediaRepository,
                                aiRepository = aiRepository,
                                aiAllowed = settings.aiEnabled && settings.aiConsentGranted,
                                onSavedToNote = { savedId ->
                                    navController.popBackStack()
                                    navController.navigate(AlineRoute.Editor(savedId))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }

        if (isAppLocked && settings.appLockEnabled) {
            AppLockOverlay(
                settings = settings,
                onUnlocked = { isAppLocked = false }
            )
        }

        dirtyDraftRecoveryTitle?.let { (draftId, draftTitle) ->
            AlertDialog(
                onDismissRequest = { dirtyDraftRecoveryTitle = null },
                title = { Text("Recover Unsaved Draft?") },
                text = { Text("ALINE Notes found an interrupted edit for \"$draftTitle\". Would you like to resume editing it?") },
                confirmButton = {
                    Button(onClick = {
                        dirtyDraftRecoveryTitle = null
                        openNoteSmartly(draftId)
                    }) { Text("Resume Note") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        scope.launch { notesRepository.markDraftDirty(draftId, false) }
                        dirtyDraftRecoveryTitle = null
                    }) { Text("Dismiss") }
                }
            )
        }
    }
}
