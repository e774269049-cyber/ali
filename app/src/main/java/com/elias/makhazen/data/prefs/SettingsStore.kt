package com.elias.makhazen.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.elias.makhazen.domain.model.BackupFrequency
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.ThemePalette
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "makhazen_prefs")

@Serializable
data class PortableSettings(
    val themePalette: String = ThemePalette.WARM_BROWN.name,
    val darkMode: Boolean = false,
    val enableCompanies: Boolean = false,
    val enablePricing: Boolean = false,
    val enableBarcode: Boolean = false,
    val cashHasCustomerCode: Boolean = false,
    val returnTempNoticeEnabled: Boolean = true,
    val minAcceptedDate: String = "2020-01-01",
    val expiryWarningDays: Int = 90,
    val lowStockThreshold: Int = 5,
    val geminiModel: String = "gemini-2.5-flash",
    val backupFrequency: String = BackupFrequency.OFF.name,
    val preferredFileManagerUri: String = "",
    val preferredFileManagerLabel: String = "",
    val homeShortcuts: List<String> = listOf("scan", "manual_doc", "stocktake", "reports", "missing_invoices"),
    val moreOrder: List<String> = listOf(
        "attention_expiring",
        "attention_expired",
        "attention_low_stock",
        "attention_today",
        "docs_archive",
        "docs_return_notices",
        "docs_missing",
        "stocktake_center",
        "batch_integrity",
        "incoming_admin",
        "reports_movement",
        "reports_top_stagnant",
        "reports_companies",
        "tools_notes",
        "tools_export_items",
        "tools_export_docs",
        "tools_audit",
        "tools_undo"
    )
)

@Serializable
data class CalcHistoryEntry(
    val expression: String,
    val result: String,
    val timestamp: Long
)

data class AppSettingsState(
    val themePalette: ThemePalette = ThemePalette.WARM_BROWN,
    val darkMode: Boolean = false,
    val enableCompanies: Boolean = false,
    val enablePricing: Boolean = false,
    val enableBarcode: Boolean = false,
    val cashHasCustomerCode: Boolean = false,
    val returnTempNoticeEnabled: Boolean = true,
    val minAcceptedDate: String = "2020-01-01",
    val expiryWarningDays: Int = 90,
    val lowStockThreshold: Int = 5,
    val geminiModel: String = "gemini-2.5-flash",
    val backupFrequency: BackupFrequency = BackupFrequency.OFF,
    val lastBackupTimestamp: Long = 0L,
    val backupSequenceCounter: Int = 0,
    val preferredFileManagerUri: String = "",
    val preferredFileManagerLabel: String = "",
    val onboardingCompleted: Boolean = false,
    val onboardingStep: Int = 0,
    val lastInventorySectionKey: String = "",
    val lastInventorySearch: String = "",
    val lastManualDocType: String = DocumentType.SALE.name,
    val lastManualSectionKey: String = "",
    val homeShortcuts: List<String> = PortableSettings().homeShortcuts,
    val moreOrder: List<String> = PortableSettings().moreOrder,
    val appLockEnabled: Boolean = false,
    val lockSessionMinutes: Int = 5,
    val biometricConfirmSensitive: Boolean = false,
    val driveSyncEnabled: Boolean = false,
    val driveAccountEmail: String = "",
    val lastDriveSyncTimestamp: Long = 0L,
    val calcHistory: List<CalcHistoryEntry> = emptyList()
)

class SettingsStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val THEME_PALETTE = stringPreferencesKey("theme_palette")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val ENABLE_COMPANIES = booleanPreferencesKey("enable_companies")
        val ENABLE_PRICING = booleanPreferencesKey("enable_pricing")
        val ENABLE_BARCODE = booleanPreferencesKey("enable_barcode")
        val CASH_HAS_CODE = booleanPreferencesKey("cash_has_code")
        val RETURN_TEMP_NOTICE = booleanPreferencesKey("return_temp_notice")
        val MIN_ACCEPTED_DATE = stringPreferencesKey("min_accepted_date")
        val EXPIRY_WARNING_DAYS = intPreferencesKey("expiry_warning_days")
        val LOW_STOCK_THRESHOLD = intPreferencesKey("low_stock_threshold")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val BACKUP_FREQ = stringPreferencesKey("backup_freq")
        val LAST_BACKUP_TS = longPreferencesKey("last_backup_ts")
        val BACKUP_SEQ = intPreferencesKey("backup_seq")
        val FILE_MGR_URI = stringPreferencesKey("file_mgr_uri")
        val FILE_MGR_LABEL = stringPreferencesKey("file_mgr_label")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val ONBOARDING_STEP = intPreferencesKey("onboarding_step")
        val LAST_INV_SECTION = stringPreferencesKey("last_inv_section")
        val LAST_INV_SEARCH = stringPreferencesKey("last_inv_search")
        val LAST_MANUAL_TYPE = stringPreferencesKey("last_manual_type")
        val LAST_MANUAL_SECTION = stringPreferencesKey("last_manual_section")
        val HOME_SHORTCUTS = stringPreferencesKey("home_shortcuts_json")
        val MORE_ORDER = stringPreferencesKey("more_order_json")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val LOCK_SESSION_MINUTES = intPreferencesKey("lock_session_minutes")
        val BIOMETRIC_SENSITIVE = booleanPreferencesKey("biometric_sensitive")
        val DRIVE_SYNC_ENABLED = booleanPreferencesKey("drive_sync_enabled")
        val DRIVE_ACCOUNT_EMAIL = stringPreferencesKey("drive_account_email")
        val LAST_DRIVE_SYNC_TS = longPreferencesKey("last_drive_sync_ts")
        val CALC_HISTORY = stringPreferencesKey("calc_history_json")
        val LAST_DOC_EXPORT_BY_GROUP = stringPreferencesKey("last_doc_export_by_group")
    }

    val stateFlow: Flow<AppSettingsState> = context.dataStore.data.map { p ->
        val defaults = PortableSettings()
        AppSettingsState(
            themePalette = p[Keys.THEME_PALETTE]?.let { runCatching { ThemePalette.valueOf(it) }.getOrNull() }
                ?: ThemePalette.WARM_BROWN,
            darkMode = p[Keys.DARK_MODE] ?: false,
            enableCompanies = p[Keys.ENABLE_COMPANIES] ?: false,
            enablePricing = p[Keys.ENABLE_PRICING] ?: false,
            enableBarcode = p[Keys.ENABLE_BARCODE] ?: false,
            cashHasCustomerCode = p[Keys.CASH_HAS_CODE] ?: false,
            returnTempNoticeEnabled = p[Keys.RETURN_TEMP_NOTICE] ?: true,
            minAcceptedDate = p[Keys.MIN_ACCEPTED_DATE] ?: "2020-01-01",
            expiryWarningDays = p[Keys.EXPIRY_WARNING_DAYS] ?: 90,
            lowStockThreshold = p[Keys.LOW_STOCK_THRESHOLD] ?: 5,
            geminiModel = p[Keys.GEMINI_MODEL] ?: "gemini-2.5-flash",
            backupFrequency = p[Keys.BACKUP_FREQ]?.let { runCatching { BackupFrequency.valueOf(it) }.getOrNull() }
                ?: BackupFrequency.OFF,
            lastBackupTimestamp = p[Keys.LAST_BACKUP_TS] ?: 0L,
            backupSequenceCounter = p[Keys.BACKUP_SEQ] ?: 0,
            preferredFileManagerUri = p[Keys.FILE_MGR_URI] ?: "",
            preferredFileManagerLabel = p[Keys.FILE_MGR_LABEL] ?: "",
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false,
            onboardingStep = p[Keys.ONBOARDING_STEP] ?: 0,
            lastInventorySectionKey = p[Keys.LAST_INV_SECTION] ?: "",
            lastInventorySearch = p[Keys.LAST_INV_SEARCH] ?: "",
            lastManualDocType = p[Keys.LAST_MANUAL_TYPE] ?: DocumentType.SALE.name,
            lastManualSectionKey = p[Keys.LAST_MANUAL_SECTION] ?: "",
            homeShortcuts = p[Keys.HOME_SHORTCUTS]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
            } ?: defaults.homeShortcuts,
            moreOrder = p[Keys.MORE_ORDER]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
            } ?: defaults.moreOrder,
            appLockEnabled = p[Keys.APP_LOCK_ENABLED] ?: false,
            lockSessionMinutes = p[Keys.LOCK_SESSION_MINUTES] ?: 5,
            biometricConfirmSensitive = p[Keys.BIOMETRIC_SENSITIVE] ?: false,
            driveSyncEnabled = p[Keys.DRIVE_SYNC_ENABLED] ?: false,
            driveAccountEmail = p[Keys.DRIVE_ACCOUNT_EMAIL] ?: "",
            lastDriveSyncTimestamp = p[Keys.LAST_DRIVE_SYNC_TS] ?: 0L,
            calcHistory = p[Keys.CALC_HISTORY]?.let {
                runCatching { json.decodeFromString<List<CalcHistoryEntry>>(it) }.getOrNull()
            } ?: emptyList()
        )
    }

    suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }

    suspend fun setThemePalette(palette: ThemePalette) = update { it[Keys.THEME_PALETTE] = palette.name }
    suspend fun setDarkMode(enabled: Boolean) = update { it[Keys.DARK_MODE] = enabled }
    suspend fun setEnableCompanies(enabled: Boolean) = update { it[Keys.ENABLE_COMPANIES] = enabled }
    suspend fun setEnablePricing(enabled: Boolean) = update { it[Keys.ENABLE_PRICING] = enabled }
    suspend fun setEnableBarcode(enabled: Boolean) = update { it[Keys.ENABLE_BARCODE] = enabled }
    suspend fun setCashHasCustomerCode(enabled: Boolean) = update { it[Keys.CASH_HAS_CODE] = enabled }
    suspend fun setReturnTempNoticeEnabled(enabled: Boolean) = update { it[Keys.RETURN_TEMP_NOTICE] = enabled }
    suspend fun setMinAcceptedDate(dateIso: String) = update { it[Keys.MIN_ACCEPTED_DATE] = dateIso }
    suspend fun setExpiryWarningDays(days: Int) = update { it[Keys.EXPIRY_WARNING_DAYS] = days }
    suspend fun setLowStockThreshold(threshold: Int) = update { it[Keys.LOW_STOCK_THRESHOLD] = threshold }
    suspend fun setGeminiModel(model: String) = update { it[Keys.GEMINI_MODEL] = model }
    suspend fun setBackupFrequency(freq: BackupFrequency) = update { it[Keys.BACKUP_FREQ] = freq.name }

    suspend fun nextBackupSequenceAndRecord(timestamp: Long): Int {
        var next = 1
        context.dataStore.edit { p ->
            next = (p[Keys.BACKUP_SEQ] ?: 0) + 1
            p[Keys.BACKUP_SEQ] = next
            p[Keys.LAST_BACKUP_TS] = timestamp
        }
        return next
    }

    suspend fun setPreferredFileManager(uri: String, label: String) = update {
        it[Keys.FILE_MGR_URI] = uri
        it[Keys.FILE_MGR_LABEL] = label
    }

    suspend fun setOnboardingStep(step: Int) = update { it[Keys.ONBOARDING_STEP] = step }
    suspend fun setOnboardingCompleted(done: Boolean) = update {
        it[Keys.ONBOARDING_DONE] = done
        if (!done) it[Keys.ONBOARDING_STEP] = 0
    }

    suspend fun setLastInventoryState(sectionKey: String, search: String) = update {
        it[Keys.LAST_INV_SECTION] = sectionKey
        it[Keys.LAST_INV_SEARCH] = search
    }

    suspend fun setLastManualDocDefaults(type: DocumentType, sectionKey: String) = update {
        it[Keys.LAST_MANUAL_TYPE] = type.name
        it[Keys.LAST_MANUAL_SECTION] = sectionKey
    }

    suspend fun setHomeShortcuts(ids: List<String>) = update {
        it[Keys.HOME_SHORTCUTS] = json.encodeToString(ids)
    }

    suspend fun setMoreOrder(ids: List<String>) = update {
        it[Keys.MORE_ORDER] = json.encodeToString(ids)
    }

    suspend fun setAppLockSettings(enabled: Boolean, sessionMinutes: Int, biometricSensitive: Boolean) = update {
        it[Keys.APP_LOCK_ENABLED] = enabled
        it[Keys.LOCK_SESSION_MINUTES] = sessionMinutes
        it[Keys.BIOMETRIC_SENSITIVE] = biometricSensitive
    }

    suspend fun setDriveSync(enabled: Boolean, email: String, timestamp: Long? = null) = update {
        it[Keys.DRIVE_SYNC_ENABLED] = enabled
        it[Keys.DRIVE_ACCOUNT_EMAIL] = email
        if (timestamp != null) it[Keys.LAST_DRIVE_SYNC_TS] = timestamp
    }

    suspend fun addCalcHistory(entry: CalcHistoryEntry) {
        context.dataStore.edit { p ->
            val current = p[Keys.CALC_HISTORY]?.let {
                runCatching { json.decodeFromString<List<CalcHistoryEntry>>(it) }.getOrNull()
            }.orEmpty()
            val updated = (listOf(entry) + current).take(100)
            p[Keys.CALC_HISTORY] = json.encodeToString(updated)
        }
    }

    suspend fun clearCalcHistory() = update { it.remove(Keys.CALC_HISTORY) }

    suspend fun getLastDocExportMap(): Map<String, Long> {
        val raw = context.dataStore.data.first()[Keys.LAST_DOC_EXPORT_BY_GROUP] ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun setLastDocExport(groupKey: String, maxNumber: Long) {
        context.dataStore.edit { p ->
            val map = p[Keys.LAST_DOC_EXPORT_BY_GROUP]?.let {
                runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull()
            }?.toMutableMap() ?: mutableMapOf()
            map[groupKey] = maxNumber
            p[Keys.LAST_DOC_EXPORT_BY_GROUP] = json.encodeToString(map)
        }
    }

    suspend fun exportPortableSettings(): PortableSettings {
        val s = stateFlow.first()
        return PortableSettings(
            themePalette = s.themePalette.name,
            darkMode = s.darkMode,
            enableCompanies = s.enableCompanies,
            enablePricing = s.enablePricing,
            enableBarcode = s.enableBarcode,
            cashHasCustomerCode = s.cashHasCustomerCode,
            returnTempNoticeEnabled = s.returnTempNoticeEnabled,
            minAcceptedDate = s.minAcceptedDate,
            expiryWarningDays = s.expiryWarningDays,
            lowStockThreshold = s.lowStockThreshold,
            geminiModel = s.geminiModel,
            backupFrequency = s.backupFrequency.name,
            preferredFileManagerUri = s.preferredFileManagerUri,
            preferredFileManagerLabel = s.preferredFileManagerLabel,
            homeShortcuts = s.homeShortcuts,
            moreOrder = s.moreOrder
        )
    }

    suspend fun importPortableSettings(portable: PortableSettings) {
        context.dataStore.edit { p ->
            p[Keys.THEME_PALETTE] = portable.themePalette
            p[Keys.DARK_MODE] = portable.darkMode
            p[Keys.ENABLE_COMPANIES] = portable.enableCompanies
            p[Keys.ENABLE_PRICING] = portable.enablePricing
            p[Keys.ENABLE_BARCODE] = portable.enableBarcode
            p[Keys.CASH_HAS_CODE] = portable.cashHasCustomerCode
            p[Keys.RETURN_TEMP_NOTICE] = portable.returnTempNoticeEnabled
            p[Keys.MIN_ACCEPTED_DATE] = portable.minAcceptedDate
            p[Keys.EXPIRY_WARNING_DAYS] = portable.expiryWarningDays
            p[Keys.LOW_STOCK_THRESHOLD] = portable.lowStockThreshold
            p[Keys.GEMINI_MODEL] = portable.geminiModel
            p[Keys.BACKUP_FREQ] = portable.backupFrequency
            p[Keys.FILE_MGR_URI] = portable.preferredFileManagerUri
            p[Keys.FILE_MGR_LABEL] = portable.preferredFileManagerLabel
            p[Keys.HOME_SHORTCUTS] = json.encodeToString(portable.homeShortcuts)
            p[Keys.MORE_ORDER] = json.encodeToString(portable.moreOrder)
        }
    }
}
