package com.elias.makhazen.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.elias.makhazen.data.backup.DriveSyncClient
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.model.BackupFrequency
import com.elias.makhazen.domain.model.ThemePalette
import com.elias.makhazen.ui.components.ExpiryCalendarDialog
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.viewmodel.MainViewModel
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    settings: AppSettingsState,
    initialSectionAnchor: String?,
    onRequestSensitiveAction: (String, () -> Unit) -> Unit,
    onOpenBalanceIntegrity: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val geminiModels by viewModel.availableGeminiModels.collectAsState()
    val geminiTestStatus by viewModel.geminiTestStatus.collectAsState()
    val localBackups by viewModel.localBackups.collectAsState()
    val driveFiles by viewModel.driveFiles.collectAsState()

    var apiKeyInput by remember { mutableStateOf(viewModel.securePrefs.getGeminiApiKey()) }
    var modelInput by remember(settings.geminiModel) { mutableStateOf(settings.geminiModel) }
    var showMinDateCalendar by remember { mutableStateOf(false) }
    var driveAccessToken by remember { mutableStateOf<String?>(null) }

    val restoreFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onRequestSensitiveAction("استعادة نسخة احتياطية") {
                viewModel.restoreBackupFromUri(uri)
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "مجلد مخصص"
            scope.launch { viewModel.settingsStore.setPreferredFileManager(uri.toString(), label) }
        }
    }

    val driveConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        runCatching {
            val authRes = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
            val tok = authRes.accessToken
            if (!tok.isNullOrBlank()) {
                driveAccessToken = tok
                scope.launch { viewModel.settingsStore.setDriveSync(true, settings.driveAccountEmail) }
                viewModel.listDriveBackups(tok)
            }
        }
    }

    fun requestDriveAuthorization(onToken: (String) -> Unit) {
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveSyncClient.SCOPE_DRIVE_FILE)))
            .build()
        Identity.getAuthorizationClient(context)
            .authorize(req)
            .addOnSuccessListener { res ->
                if (res.hasResolution()) {
                    res.pendingIntent?.let { pi ->
                        driveConsentLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    }
                } else {
                    val tok = res.accessToken
                    if (!tok.isNullOrBlank()) {
                        driveAccessToken = tok
                        onToken(tok)
                    }
                }
            }
            .addOnFailureListener {
                viewModel.emitMessage("تعذر ربط Google Drive: ${it.localizedMessage ?: "خدمات Google غير متاحة"}")
            }
    }

    // Jump to specific Settings section from Home shortcuts
    LaunchedEffect(initialSectionAnchor) {
        val targetIdx = when (initialSectionAnchor) {
            "settings_gemini" -> 2
            "settings_backup" -> 4
            else -> null
        }
        if (targetIdx != null) {
            listState.animateScrollToItem(targetIdx)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0: Work Style ("أسلوب عملك")
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("أسلوب عملك (ميزات اختيارية)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsSwitchRow("تصنيف الشركات", settings.enableCompanies) {
                        scope.launch { viewModel.settingsStore.setEnableCompanies(it) }
                    }
                    SettingsSwitchRow("التسعير وقيمة المخزون", settings.enablePricing) {
                        scope.launch { viewModel.settingsStore.setEnablePricing(it) }
                    }
                    SettingsSwitchRow("الباركود والماسح", settings.enableBarcode) {
                        scope.launch { viewModel.settingsStore.setEnableBarcode(it) }
                    }
                    SettingsSwitchRow("النقدي يحمل رقم عميل", settings.cashHasCustomerCode) {
                        scope.launch { viewModel.settingsStore.setCashHasCustomerCode(it) }
                    }
                    SettingsSwitchRow("الإشعار المؤقت للمرتجع", settings.returnTempNoticeEnabled) {
                        scope.launch { viewModel.settingsStore.setReturnTempNoticeEnabled(it) }
                    }
                }
            }
        }

        // 1: Theme & Appearance
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("المظهر والألوان", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsSwitchRow("الوضع الداكن", settings.darkMode) {
                        scope.launch { viewModel.settingsStore.setDarkMode(it) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ThemePalette.entries) { p ->
                            FilterChip(
                                selected = settings.themePalette == p,
                                onClick = { scope.launch { viewModel.settingsStore.setThemePalette(p) } },
                                label = { Text(p.arabicLabel) },
                                leadingIcon = {
                                    Surface(color = Color(p.primaryHex), shape = MaterialTheme.shapes.small, modifier = Modifier.size(14.dp)) {}
                                }
                            )
                        }
                    }
                }
            }
        }

        // 2: Gemini OCR Settings
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("قراءة الفواتير بالصور (Gemini)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "يُحفظ المفتاح مشفراً محلياً فقط ولا يدخل النسخ الاحتياطي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("مفتاح Gemini API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_gemini_key_input")
                    )
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("النموذج (افتراضي: gemini-2.5-flash)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.securePrefs.setGeminiApiKey(apiKeyInput)
                                scope.launch { viewModel.settingsStore.setGeminiModel(modelInput) }
                                viewModel.emitMessage("تم حفظ إعدادات Gemini المشفرة")
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("حفظ") }
                        FilledTonalButton(
                            onClick = { viewModel.testGeminiConnection(apiKeyInput) },
                            modifier = Modifier.weight(1f).testTag("settings_gemini_test_btn")
                        ) { Text("اختبار الاتصال") }
                    }
                    geminiTestStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (geminiModels.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(geminiModels.take(10)) { m ->
                                AssistChip(onClick = { modelInput = m }, label = { Text(m) })
                            }
                        }
                    }
                }
            }
        }

        // 3: Dates & Alerts
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("التواريخ والتنبيهات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { showMinDateCalendar = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("أقدم تاريخ مقبول للمستندات: ${settings.minAcceptedDate}")
                    }
                    var expDays by remember(settings.expiryWarningDays) { mutableStateOf(settings.expiryWarningDays.toString()) }
                    var lowThresh by remember(settings.lowStockThreshold) { mutableStateOf(settings.lowStockThreshold.toString()) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = expDays,
                            onValueChange = {
                                expDays = it.filter { c -> c.isDigit() }
                                expDays.toIntOrNull()?.let { d -> scope.launch { viewModel.settingsStore.setExpiryWarningDays(d) } }
                            },
                            label = { Text("أيام تنبيه الصلاحية") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lowThresh,
                            onValueChange = {
                                lowThresh = it.filter { c -> c.isDigit() }
                                lowThresh.toIntOrNull()?.let { t -> scope.launch { viewModel.settingsStore.setLowStockThreshold(t) } }
                            },
                            label = { Text("حد النفاذ") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 4: Backup & Google Drive Sync
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("النسخ الاحتياطي والمزامنة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("النسخ التلقائي الدوري (يحتفظ بآخر 7):", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(BackupFrequency.entries) { freq ->
                            FilterChip(
                                selected = settings.backupFrequency == freq,
                                onClick = { viewModel.updateBackupFrequency(freq) },
                                label = { Text(freq.arabicLabel) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.createManualBackup() }, modifier = Modifier.weight(1f)) {
                            Text("إنشاء نسخة ZIP")
                        }
                        FilledTonalButton(
                            onClick = { restoreFileLauncher.launch(arrayOf("application/zip", "*/*")) },
                            modifier = Modifier.weight(1f)
                        ) { Text("استعادة ZIP") }
                    }
                    if (localBackups.isNotEmpty()) {
                        Text("النسخ المحلية (${localBackups.size}):", style = MaterialTheme.typography.labelLarge)
                        localBackups.take(5).forEach { file: File ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(file.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    onRequestSensitiveAction("استعادة ${file.name}") { viewModel.restoreBackupFromFile(file) }
                                }) { Text("استعادة") }
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("نسخ Google Drive (صلاحية drive.file فقط)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                requestDriveAuthorization { tok ->
                                    viewModel.uploadLatestBackupToDrive(tok)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("رفع لـ Drive") }
                        OutlinedButton(
                            onClick = {
                                requestDriveAuthorization { tok ->
                                    viewModel.listDriveBackups(tok)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("جلب نسخ Drive") }
                    }
                    driveFiles.take(5).forEach { df ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(df.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                val tok = driveAccessToken
                                if (tok != null) {
                                    onRequestSensitiveAction("استعادة ${df.name} من Drive") {
                                        viewModel.restoreFromDriveFile(tok, df)
                                    }
                                }
                            }) { Text("استعادة") }
                        }
                    }
                }
            }
        }

        // 5: Security & Lock
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الأمان والقفل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    SettingsSwitchRow("قفل التطبيق بالبصمة / قفل الهاتف", settings.appLockEnabled) { enabled ->
                        if (enabled && !viewModel.hasPassword()) {
                            onRequestSensitiveAction("تفعيل قفل التطبيق") {
                                scope.launch { viewModel.settingsStore.setAppLockSettings(true, settings.lockSessionMinutes, settings.biometricConfirmSensitive) }
                            }
                        } else {
                            scope.launch { viewModel.settingsStore.setAppLockSettings(enabled, settings.lockSessionMinutes, settings.biometricConfirmSensitive) }
                        }
                    }
                    SettingsSwitchRow("تأكيد العمليات الحساسة بالبصمة", settings.biometricConfirmSensitive) { bio ->
                        scope.launch { viewModel.settingsStore.setAppLockSettings(settings.appLockEnabled, settings.lockSessionMinutes, bio) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenBalanceIntegrity, modifier = Modifier.weight(1f)) {
                            Text("فحص سلامة الأرصدة")
                        }
                        OutlinedButton(
                            onClick = {
                                onRequestSensitiveAction("تصفير جميع الأرصدة") {
                                    viewModel.clearAllBalances()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("تصفير الأرصدة", color = StatusError) }
                    }
                }
            }
        }

        // 6: File Manager & Onboarding
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مدير الملفات والبدء", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("المجلد المفضل: ${settings.preferredFileManagerLabel.ifBlank { "غير محدد" }}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { folderLauncher.launch(null) }, modifier = Modifier.weight(1f)) {
                            Text("اختيار مجلد دائم")
                        }
                        OutlinedButton(onClick = onReplayOnboarding, modifier = Modifier.weight(1f)) {
                            Text("إعادة عرض البدء")
                        }
                    }
                }
            }
        }
    }

    if (showMinDateCalendar) {
        ExpiryCalendarDialog(
            initialValue = settings.minAcceptedDate,
            allowMonthOnly = false,
            onSelect = { d ->
                scope.launch { viewModel.settingsStore.setMinAcceptedDate(d) }
                showMinDateCalendar = false
            },
            onDismiss = { showMinDateCalendar = false }
        )
    }
}

@Composable
private fun SettingsSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
