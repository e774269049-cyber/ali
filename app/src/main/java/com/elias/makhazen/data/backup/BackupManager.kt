package com.elias.makhazen.data.backup

import android.content.Context
import android.net.Uri
import com.elias.makhazen.data.db.AppDatabase
import com.elias.makhazen.data.db.DatabaseMigrations
import com.elias.makhazen.data.ocr.ImageProcessor
import com.elias.makhazen.data.prefs.PortableSettings
import com.elias.makhazen.data.prefs.SettingsStore
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val settingsStore: SettingsStore
) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    companion object {
        const val CURRENT_BACKUP_FORMAT_VERSION = 1
        const val MAX_AUTO_BACKUPS = 7
    }

    @Serializable
    data class BackupManifest(
        val formatVersion: Int,
        val dbVersion: Int,
        val appVersion: String,
        val createdAtMillis: Long,
        val isAuto: Boolean
    )

    sealed interface RestoreResult {
        data class Success(val manifest: BackupManifest) : RestoreResult
        data class Error(val messageAr: String) : RestoreResult
    }

    fun getBackupsDir(): File {
        return File(context.filesDir, "backups").apply { if (!exists()) mkdirs() }
    }

    suspend fun createBackupZip(isAuto: Boolean): File = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val seq = settingsStore.nextBackupSequenceAndRecord(now)
        val seqPadded = "%03d".format(seq)
        val dateStr = LocalDate.now().toString()
        val fileName = if (isAuto) {
            "نسخة-تلقائية-$seqPadded-$dateStr.zip"
        } else {
            "نسخة-$seqPadded-$dateStr.zip"
        }

        // Flush WAL before copying SQLite file
        runCatching {
            val sqlite = db.openHelper.writableDatabase
            sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
        }

        val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)
        val portableSettings = settingsStore.exportPortableSettings()
        val manifest = BackupManifest(
            formatVersion = CURRENT_BACKUP_FORMAT_VERSION,
            dbVersion = DatabaseMigrations.CURRENT_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            createdAtMillis = now,
            isAuto = isAuto
        )

        val outFile = File(getBackupsDir(), fileName)
        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            // 1. manifest.json
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 2. settings.json (portable ONLY — zero secrets/lock/calc)
            zos.putNextEntry(ZipEntry("settings.json"))
            zos.write(json.encodeToString(portableSettings).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 3. database file
            if (dbFile.exists()) {
                zos.putNextEntry(ZipEntry("db/${AppDatabase.DB_NAME}"))
                FileInputStream(dbFile).use { it.copyTo(zos) }
                zos.closeEntry()
            }

            // 4. invoice images
            val invDir = ImageProcessor.getInvoicesDir(context)
            invDir.listFiles()?.filter { it.isFile }?.forEach { img ->
                zos.putNextEntry(ZipEntry("invoices/${img.name}"))
                FileInputStream(img).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }

        if (isAuto) {
            pruneOldAutoBackups()
        }
        outFile
    }

    private fun pruneOldAutoBackups() {
        val autos = getBackupsDir().listFiles()
            ?.filter { it.isFile && it.name.startsWith("نسخة-تلقائية-") && it.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        autos.drop(MAX_AUTO_BACKUPS).forEach { it.delete() }
    }

    fun listLocalBackups(): List<File> {
        return getBackupsDir().listFiles()
            ?.filter { it.isFile && it.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun restoreFromUri(uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: return@withContext RestoreResult.Error("تعذر فتح ملف النسخة الاحتياطية")
        stream.use { restoreFromStream(it) }
    }

    suspend fun restoreFromFile(file: File): RestoreResult = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext RestoreResult.Error("ملف النسخة غير موجود")
        FileInputStream(file).use { restoreFromStream(it) }
    }

    suspend fun restoreFromStream(input: InputStream): RestoreResult = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "restore_stage_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            var manifest: BackupManifest? = null
            var portableSettings: PortableSettings? = null
            var stagedDb: File? = null
            val stagedInvoices = File(stagingDir, "invoices").apply { mkdirs() }

            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!entry.isDirectory && !name.contains("..")) {
                        when {
                            name == "manifest.json" -> {
                                manifest = json.decodeFromString<BackupManifest>(zis.readBytes().toString(Charsets.UTF_8))
                            }
                            name == "settings.json" -> {
                                portableSettings = json.decodeFromString<PortableSettings>(zis.readBytes().toString(Charsets.UTF_8))
                            }
                            name == "db/${AppDatabase.DB_NAME}" -> {
                                val f = File(stagingDir, AppDatabase.DB_NAME)
                                FileOutputStream(f).use { zis.copyTo(it) }
                                stagedDb = f
                            }
                            name.startsWith("invoices/") -> {
                                val imgName = File(name).name
                                val f = File(stagedInvoices, imgName)
                                FileOutputStream(f).use { zis.copyTo(it) }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val parsedManifest = manifest
                ?: return@withContext RestoreResult.Error("ملف النسخة غير صالح (manifest.json مفقود)")

            // Reject newer backup format or newer DB version BEFORE touching live files
            if (parsedManifest.formatVersion > CURRENT_BACKUP_FORMAT_VERSION) {
                return@withContext RestoreResult.Error(
                    "إصدار صيغة النسخة (${parsedManifest.formatVersion}) أحدث من هذا التطبيق — يرجى تحديث التطبيق أولاً"
                )
            }
            if (parsedManifest.dbVersion > DatabaseMigrations.CURRENT_VERSION) {
                return@withContext RestoreResult.Error(
                    "إصدار قاعدة البيانات في النسخة (${parsedManifest.dbVersion}) أحدث من إصدار التطبيق (${DatabaseMigrations.CURRENT_VERSION})"
                )
            }

            val newDbFile = stagedDb
                ?: return@withContext RestoreResult.Error("قاعدة البيانات مفقودة داخل ملف النسخة")

            // Close live DB, replace database and remove -wal / -shm
            db.close()
            val liveDb = context.getDatabasePath(AppDatabase.DB_NAME)
            liveDb.parentFile?.mkdirs()
            File("${liveDb.path}-wal").delete()
            File("${liveDb.path}-shm").delete()
            newDbFile.copyTo(liveDb, overwrite = true)

            val liveInvoices = ImageProcessor.getInvoicesDir(context)
            liveInvoices.listFiles()?.forEach { it.delete() }
            stagedInvoices.listFiles()?.forEach { img ->
                img.copyTo(File(liveInvoices, img.name), overwrite = true)
            }

            if (portableSettings != null) {
                settingsStore.importPortableSettings(portableSettings!!)
            }

            RestoreResult.Success(parsedManifest)
        } catch (e: Exception) {
            RestoreResult.Error("فشلت الاستعادة: ${e.localizedMessage ?: "خطأ غير معروف"}")
        } finally {
            stagingDir.deleteRecursively()
        }
    }
}
