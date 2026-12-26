package com.example.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.prefs.PaperStyle
import com.example.core.prefs.UserPreferencesRepository
import com.example.core.prefs.UserSettings
import com.example.core.security.BiometricHelper
import com.example.core.strings.AppLanguage
import com.example.data.local.AlineDatabase
import com.example.data.repository.MediaAttachmentRepository
import com.example.data.repository.NotesRepository
import com.example.domain.backup.AutoBackupWorker
import com.example.domain.export.DocumentExportImportManager
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.NoteColorPalette
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    prefsRepository: UserPreferencesRepository,
    db: AlineDatabase,
    notesRepository: NotesRepository,
    mediaRepository: MediaAttachmentRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var storageUsageBytes by remember { mutableLongStateOf(mediaRepository.calculateStorageUsageBytes()) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }

    val restoreFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    pendingRestoreBytes = bytes
                } else {
                    snackbarHostState.showSnackbar("Unable to read backup file.")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings & Vault") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(innerPadding).navigationBarsPadding()
        ) {
            val isTablet = maxWidth >= 600.dp
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(if (isTablet) 2 else 1),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(if (isTablet) 20.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalItemSpacing = 14.dp
            ) {
                // Security Vault Hero Banner
                item(span = StaggeredGridItemSpan.FullLine) {
                    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_vault_1798033675190),
                            contentDescription = "ALINE Security & Cloud Sync Vault",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(125.dp)
                        )
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("ALINE Notes Workspace", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("100% offline-first local storage with optional AES-256 vault & cloud sync.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Theme, Accent, Language
            item {
                SettingsSectionCard("Appearance & Language") {
                    Text("Theme Mode", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { scope.launch { prefsRepository.setThemeMode(mode) } },
                                label = { Text(mode.key) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Text("Accent Theme", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AccentPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = settings.accentPreset == preset,
                                onClick = { scope.launch { prefsRepository.setAccentPreset(preset) } },
                                label = { Text(preset.labelEn) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Text("UI Language (भाषा)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.appLanguage == lang,
                                onClick = { scope.launch { prefsRepository.setLanguage(lang) } },
                                label = { Text(lang.label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Default Note Preferences
            item {
                SettingsSectionCard("Editor & Canvas Defaults") {
                    val selectedColorOpt = NoteColorPalette.firstOrNull { it.hex.equals(settings.defaultNoteColorHex, true) }
                    Text(
                        "Default Note Color" + (selectedColorOpt?.let { " • ${it.labelEn}" }.orEmpty()),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NoteColorPalette.forEach { opt ->
                            val isSel = settings.defaultNoteColorHex.equals(opt.hex, true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(opt.swatchColor)
                                    .border(
                                        if (isSel) 3.dp else 1.5.dp,
                                        if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        CircleShape
                                    )
                                    .clickable { scope.launch { prefsRepository.setDefaultNoteColor(opt.hex) } }
                            ) {
                                if (isSel) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Selected ${opt.labelEn}",
                                        modifier = Modifier.size(18.dp),
                                        tint = Color(0xFF102438)
                                    )
                                }
                            }
                        }
                    }
                    Text("Default Paper Style", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaperStyle.entries.forEach { ps ->
                            FilterChip(
                                selected = settings.defaultPaperStyle == ps,
                                onClick = { scope.launch { prefsRepository.setDefaultPaperStyle(ps) } },
                                label = { Text(ps.labelEn) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Text("Default Font Size: ${settings.defaultFontSizeSp}sp", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = settings.defaultFontSizeSp.toFloat(),
                        onValueChange = { scope.launch { prefsRepository.setDefaultFontSize(it.toInt()) } },
                        valueRange = 12f..26f
                    )
                    SwitchRow(
                        title = "Stylus Palm Rejection",
                        subtitle = "Ignore unintended palm touches while drawing",
                        checked = settings.palmRejectionEnabled,
                        onCheckedChange = { scope.launch { prefsRepository.setPalmRejectionEnabled(it) } }
                    )
                }
            }

            // Privacy & Security
            item {
                SettingsSectionCard("Privacy & Security (Vault)") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Lock (PIN / Password)", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (settings.pinHash.isBlank()) "No PIN configured yet" else "PIN active • Auto-lock ${settings.autoLockSeconds}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = { showPinSetupDialog = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("settings_pin_btn")) {
                            Text(if (settings.pinHash.isBlank()) "Set PIN" else "Change PIN")
                        }
                    }

                    if (settings.pinHash.isNotBlank()) {
                        SwitchRow(
                            title = "Require Lock on Launch",
                            subtitle = "Lock ALINE Notes when opening or after inactivity",
                            checked = settings.appLockEnabled,
                            onCheckedChange = { scope.launch { prefsRepository.setAppLockEnabled(it) } }
                        )
                    }

                    if (BiometricHelper.canAuthenticate(context)) {
                        SwitchRow(
                            title = "Biometric / Fingerprint Unlock",
                            subtitle = "Use device Fingerprint or Face unlock",
                            checked = settings.biometricEnabled,
                            onCheckedChange = { scope.launch { prefsRepository.setBiometricEnabled(it) } }
                        )
                    }

                    Text("Auto-Lock Inactivity Timer", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Immediate", 30 to "30s", 60 to "1 min", 300 to "5 min").forEach { (sec, lbl) ->
                            FilterChip(
                                selected = settings.autoLockSeconds == sec,
                                onClick = { scope.launch { prefsRepository.setAutoLockSeconds(sec) } },
                                label = { Text(lbl) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    SwitchRow(
                        title = "Hide Locked Titles & Previews",
                        subtitle = "Mask locked note cards on Home & Smart Folders",
                        checked = settings.hideLockedPreviews,
                        onCheckedChange = { scope.launch { prefsRepository.setHideLockedPreviews(it) } }
                    )
                    SwitchRow(
                        title = "Hide Screen in Recent Apps (FLAG_SECURE)",
                        subtitle = "Blocks screenshots, screen capture & streaming previews",
                        checked = settings.hideInRecents,
                        onCheckedChange = { scope.launch { prefsRepository.setHideInRecents(it) } }
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Security Notice: Locked notes are encrypted locally with Android Keystore AES-256-GCM. If you forget your PIN and device biometric is disabled, locked notes cannot be recovered without an earlier backup.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // Offline Backup & Restore
            item {
                SettingsSectionCard("Offline Backup & Restore") {
                    val lastBackupStr = if (settings.lastLocalBackupTime > 0L) {
                        val dt = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(settings.lastLocalBackupTime))
                        val sz = Formatter.formatShortFileSize(context, settings.lastLocalBackupSizeBytes)
                        "$dt ($sz) • ${settings.lastLocalBackupStatus}"
                    } else settings.lastLocalBackupStatus

                    Text("Last Backup: $lastBackupStr", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    SwitchRow(
                        title = "Automatic Daily Local Backup",
                        subtitle = "Save offline backup daily via WorkManager",
                        checked = settings.autoLocalBackupEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                prefsRepository.setAutoLocalBackupEnabled(enabled)
                                AutoBackupWorker.schedulePeriodicBackup(context, enabled)
                            }
                        }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { showBackupExportDialog = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("settings_backup_now")
                        ) { Text("Backup / Export") }
                        OutlinedButton(
                            onClick = { restoreFileLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("settings_restore_backup")
                        ) { Text("Restore File") }
                    }
                }
            }

            // AI Preferences
            item {
                SettingsSectionCard("AI Smart Assistant") {
                    SwitchRow(
                        title = "Enable AI Assistant",
                        subtitle = "Uses Firebase AI Logic online when you tap an AI tool; locked notes stay excluded.",
                        checked = settings.aiEnabled,
                        onCheckedChange = { scope.launch { prefsRepository.setAiEnabled(it) } }
                    )
                    SwitchRow(
                        title = "Allow Sending Note Text to AI",
                        subtitle = "Required consent before summarizing, translating, or asking notes",
                        checked = settings.aiConsentGranted,
                        onCheckedChange = { scope.launch { prefsRepository.setAiConsent(it) } }
                    )
                }
            }

            // Storage, Export All & About
            item {
                SettingsSectionCard("Storage, Bulk Export & About") {
                    Text(
                        "Local Storage Used: ${Formatter.formatShortFileSize(context, storageUsageBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val freed = mediaRepository.clearThumbnailCache()
                                storageUsageBytes = mediaRepository.calculateStorageUsageBytes()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Cleared ${Formatter.formatShortFileSize(context, freed)} thumbnail cache.")
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Clear Cache") }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val file = DocumentExportImportManager.createFullBackupFile(context, db, password = null)
                                    DocumentExportImportManager.shareFile(context, file, "application/json")
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Export All JSON") }
                    }
                    Text("ALINE Notes v1.0 • Offline-First Multi-Modal Workspace", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
        }
    }

    if (showPinSetupDialog) {
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPinSetupDialog = false },
            title = { Text("Configure App & Vault PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = newPin, onValueChange = { newPin = it; err = null }, label = { Text("New PIN (4+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = confirmPin, onValueChange = { confirmPin = it; err = null }, label = { Text("Confirm PIN") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    when {
                        newPin.length < 4 -> err = "PIN must be at least 4 characters."
                        newPin != confirmPin -> err = "PINs do not match."
                        else -> {
                            scope.launch {
                                prefsRepository.configurePin(newPin, enableAppLock = true)
                                showPinSetupDialog = false
                                snackbarHostState.showSnackbar("PIN saved & App Lock enabled.")
                            }
                        }
                    }
                }) { Text("Save PIN") }
            },
            dismissButton = { TextButton(onClick = { showPinSetupDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBackupExportDialog) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBackupExportDialog = false },
            title = { Text("Create Backup File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Optional password creates an AES-256 encrypted .alinebak file. Leave blank for standard .json backup.")
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Backup Password (Optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBackupExportDialog = false
                    scope.launch {
                        val file = DocumentExportImportManager.createFullBackupFile(context, db, password.takeIf { it.isNotBlank() })
                        prefsRepository.recordLocalBackup(System.currentTimeMillis(), file.length(), "Manual backup (${file.name})")
                        DocumentExportImportManager.shareFile(context, file, "application/octet-stream")
                        snackbarHostState.showSnackbar("Backup created: ${file.name}")
                    }
                }) { Text("Create & Share") }
            },
            dismissButton = { TextButton(onClick = { showBackupExportDialog = false }) { Text("Cancel") } }
        )
    }

    pendingRestoreBytes?.let { bytes ->
        var password by remember { mutableStateOf("") }
        var replaceExisting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingRestoreBytes = null },
            title = { Text("Validate & Restore Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose whether to merge restored notes with existing ones or replace all local notes.")
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (if .alinebak encrypted)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                        Text("Replace existing notes instead of merging")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val data = bytes
                    pendingRestoreBytes = null
                    scope.launch {
                        val res = DocumentExportImportManager.validateAndRestoreBackup(
                            data,
                            password.takeIf { it.isNotBlank() },
                            replaceExisting,
                            db,
                            notesRepository
                        )
                        val msg = res.fold(
                            onSuccess = { count -> "Restored $count notes cleanly!" },
                            onFailure = { e -> "Restore failed: ${e.localizedMessage}" }
                        )
                        snackbarHostState.showSnackbar(msg)
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreBytes = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
