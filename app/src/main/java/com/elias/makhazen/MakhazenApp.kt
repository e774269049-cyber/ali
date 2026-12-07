package com.elias.makhazen

import android.app.Application
import android.os.Build
import com.elias.makhazen.crash.CrashHandler
import com.elias.makhazen.data.backup.AutoBackupWorker
import com.elias.makhazen.data.backup.BackupManager
import com.elias.makhazen.data.backup.DriveSyncClient
import com.elias.makhazen.data.db.AppDatabase
import com.elias.makhazen.data.ocr.GeminiRestClient
import com.elias.makhazen.data.prefs.SettingsStore
import com.elias.makhazen.data.repository.WarehouseRepository
import com.elias.makhazen.data.security.SecurePrefsStore
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MakhazenApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var repository: WarehouseRepository
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var securePrefs: SecurePrefsStore
        private set
    lateinit var geminiClient: GeminiRestClient
        private set
    lateinit var backupManager: BackupManager
        private set
    lateinit var driveSyncClient: DriveSyncClient
        private set

    override fun onCreate() {
        super.onCreate()
        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            CrashHandler.install(this)
        }

        database = AppDatabase.create(this)
        repository = WarehouseRepository(database)
        settingsStore = SettingsStore(this)
        securePrefs = SecurePrefsStore(this)
        geminiClient = GeminiRestClient()
        backupManager = BackupManager(this, database, settingsStore)
        driveSyncClient = DriveSyncClient()

        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            appScope.launch {
                runCatching {
                    repository.recoverInterruptedScanJobs()
                    val settings = settingsStore.stateFlow.first()
                    AutoBackupWorker.schedule(this@MakhazenApp, settings.backupFrequency)
                }
            }
        }
    }

    suspend fun driveAuthTokenProvider(): String? = suspendCancellableCoroutine { cont ->
        val req = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveSyncClient.SCOPE_DRIVE_FILE)))
            .build()
        Identity.getAuthorizationClient(this)
            .authorize(req)
            .addOnSuccessListener { res ->
                if (!res.hasResolution()) {
                    cont.resume(res.accessToken)
                } else {
                    cont.resume(null)
                }
            }
            .addOnFailureListener {
                cont.resume(null)
            }
    }
}
