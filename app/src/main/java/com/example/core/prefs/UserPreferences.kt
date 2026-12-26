package com.example.core.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.security.CryptoManager
import com.example.core.strings.AppLanguage
import com.example.ui.theme.AccentPreset
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "aline_notes_prefs")

enum class PaperStyle(val key: String, val labelEn: String, val labelHi: String) {
    BLANK("BLANK", "Blank", "सादा"),
    RULED("RULED", "Ruled", "रेखादार"),
    GRID("GRID", "Grid", "ग्रिड"),
    DOTTED("DOTTED", "Dotted", "बिंदुदार");

    companion object {
        fun fromKey(key: String): PaperStyle = entries.firstOrNull { it.key == key } ?: BLANK
    }
}

enum class SortOption(val key: String, val labelEn: String, val labelHi: String) {
    MODIFIED_DESC("MODIFIED_DESC", "Modified Date", "संशोधन तिथि"),
    CREATED_DESC("CREATED_DESC", "Created Date", "निर्माण तिथि"),
    TITLE_ASC("TITLE_ASC", "Title A-Z", "शीर्षक A-Z"),
    COLOR("COLOR", "Color", "रंग");

    companion object {
        fun fromKey(key: String): SortOption = entries.firstOrNull { it.key == key } ?: MODIFIED_DESC
    }
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPreset: AccentPreset = AccentPreset.INK_NAVY,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val defaultNoteColorHex: String = "#FFFDF9",
    val defaultPaperStyle: PaperStyle = PaperStyle.BLANK,
    val defaultFontSizeSp: Int = 16,
    val isGridView: Boolean = true,
    val sortOption: SortOption = SortOption.MODIFIED_DESC,
    val appLockEnabled: Boolean = false,
    val pinHash: String = "",
    val pinSalt: String = "",
    val biometricEnabled: Boolean = false,
    val autoLockSeconds: Int = 60,
    val hideLockedPreviews: Boolean = true,
    val hideInRecents: Boolean = false,
    val autoLocalBackupEnabled: Boolean = false,
    val lastLocalBackupTime: Long = 0L,
    val lastLocalBackupSizeBytes: Long = 0L,
    val lastLocalBackupStatus: String = "Never backed up",
    val cloudSyncEnabled: Boolean = false,
    val lastCloudSyncTime: Long = 0L,
    val lastCloudSyncStatus: String = "Not synced",
    val aiConsentGranted: Boolean = false,
    val aiEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val floatingQuickNoteEnabled: Boolean = false,
    val palmRejectionEnabled: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DEFAULT_NOTE_COLOR = stringPreferencesKey("default_note_color")
        val DEFAULT_PAPER_STYLE = stringPreferencesKey("default_paper_style")
        val DEFAULT_FONT_SIZE = intPreferencesKey("default_font_size")
        val IS_GRID_VIEW = booleanPreferencesKey("is_grid_view")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_SECONDS = intPreferencesKey("auto_lock_seconds")
        val HIDE_LOCKED_PREVIEWS = booleanPreferencesKey("hide_locked_previews")
        val HIDE_IN_RECENTS = booleanPreferencesKey("hide_in_recents")
        val AUTO_LOCAL_BACKUP = booleanPreferencesKey("auto_local_backup")
        val LAST_LOCAL_BACKUP_TIME = longPreferencesKey("last_local_backup_time")
        val LAST_LOCAL_BACKUP_SIZE = longPreferencesKey("last_local_backup_size")
        val LAST_LOCAL_BACKUP_STATUS = stringPreferencesKey("last_local_backup_status")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val LAST_CLOUD_SYNC_TIME = longPreferencesKey("last_cloud_sync_time")
        val LAST_CLOUD_SYNC_STATUS = stringPreferencesKey("last_cloud_sync_status")
        val AI_CONSENT_GRANTED = booleanPreferencesKey("ai_consent_granted")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val FLOATING_QUICK_NOTE = booleanPreferencesKey("floating_quick_note")
        val PALM_REJECTION = booleanPreferencesKey("palm_rejection")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.key),
            accentPreset = AccentPreset.fromKey(prefs[Keys.ACCENT_PRESET] ?: AccentPreset.INK_NAVY.key),
            appLanguage = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE] ?: AppLanguage.ENGLISH.code),
            defaultNoteColorHex = prefs[Keys.DEFAULT_NOTE_COLOR] ?: "#FFFDF9",
            defaultPaperStyle = PaperStyle.fromKey(prefs[Keys.DEFAULT_PAPER_STYLE] ?: PaperStyle.BLANK.key),
            defaultFontSizeSp = prefs[Keys.DEFAULT_FONT_SIZE] ?: 16,
            isGridView = prefs[Keys.IS_GRID_VIEW] ?: true,
            sortOption = SortOption.fromKey(prefs[Keys.SORT_OPTION] ?: SortOption.MODIFIED_DESC.key),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            pinHash = prefs[Keys.PIN_HASH] ?: "",
            pinSalt = prefs[Keys.PIN_SALT] ?: "",
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            autoLockSeconds = prefs[Keys.AUTO_LOCK_SECONDS] ?: 60,
            hideLockedPreviews = prefs[Keys.HIDE_LOCKED_PREVIEWS] ?: true,
            hideInRecents = prefs[Keys.HIDE_IN_RECENTS] ?: false,
            autoLocalBackupEnabled = prefs[Keys.AUTO_LOCAL_BACKUP] ?: false,
            lastLocalBackupTime = prefs[Keys.LAST_LOCAL_BACKUP_TIME] ?: 0L,
            lastLocalBackupSizeBytes = prefs[Keys.LAST_LOCAL_BACKUP_SIZE] ?: 0L,
            lastLocalBackupStatus = prefs[Keys.LAST_LOCAL_BACKUP_STATUS] ?: "Never backed up",
            cloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            lastCloudSyncTime = prefs[Keys.LAST_CLOUD_SYNC_TIME] ?: 0L,
            lastCloudSyncStatus = prefs[Keys.LAST_CLOUD_SYNC_STATUS] ?: "Not synced",
            aiConsentGranted = prefs[Keys.AI_CONSENT_GRANTED] ?: false,
            aiEnabled = prefs[Keys.AI_ENABLED] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            floatingQuickNoteEnabled = prefs[Keys.FLOATING_QUICK_NOTE] ?: false,
            palmRejectionEnabled = prefs[Keys.PALM_REJECTION] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.dataStore.edit { it[Keys.ACCENT_PRESET] = preset.key }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.code }
    }

    suspend fun setDefaultNoteColor(hex: String) {
        context.dataStore.edit { it[Keys.DEFAULT_NOTE_COLOR] = hex }
    }

    suspend fun setDefaultPaperStyle(style: PaperStyle) {
        context.dataStore.edit { it[Keys.DEFAULT_PAPER_STYLE] = style.key }
    }

    suspend fun setDefaultFontSize(sizeSp: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_FONT_SIZE] = sizeSp.coerceIn(12, 28) }
    }

    suspend fun setGridView(isGrid: Boolean) {
        context.dataStore.edit { it[Keys.IS_GRID_VIEW] = isGrid }
    }

    suspend fun setSortOption(sort: SortOption) {
        context.dataStore.edit { it[Keys.SORT_OPTION] = sort.key }
    }

    suspend fun configurePin(pin: String, enableAppLock: Boolean) {
        val salt = CryptoManager.generateSaltBase64()
        val hash = CryptoManager.hashSecret(pin, salt)
        context.dataStore.edit {
            it[Keys.PIN_SALT] = salt
            it[Keys.PIN_HASH] = hash
            it[Keys.APP_LOCK_ENABLED] = enableAppLock
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.AUTO_LOCK_SECONDS] = seconds }
    }

    suspend fun setHideLockedPreviews(hide: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_LOCKED_PREVIEWS] = hide }
    }

    suspend fun setHideInRecents(hide: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_IN_RECENTS] = hide }
    }

    suspend fun setAutoLocalBackupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_LOCAL_BACKUP] = enabled }
    }

    suspend fun recordLocalBackup(time: Long, sizeBytes: Long, status: String) {
        context.dataStore.edit {
            it[Keys.LAST_LOCAL_BACKUP_TIME] = time
            it[Keys.LAST_LOCAL_BACKUP_SIZE] = sizeBytes
            it[Keys.LAST_LOCAL_BACKUP_STATUS] = status
        }
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CLOUD_SYNC_ENABLED] = enabled }
    }

    suspend fun recordCloudSync(time: Long, status: String) {
        context.dataStore.edit {
            it[Keys.LAST_CLOUD_SYNC_TIME] = time
            it[Keys.LAST_CLOUD_SYNC_STATUS] = status
        }
    }

    suspend fun setAiConsent(granted: Boolean) {
        context.dataStore.edit { it[Keys.AI_CONSENT_GRANTED] = granted }
    }

    suspend fun setAiEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AI_ENABLED] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setFloatingQuickNoteEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FLOATING_QUICK_NOTE] = enabled }
    }

    suspend fun setPalmRejectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PALM_REJECTION] = enabled }
    }
}
