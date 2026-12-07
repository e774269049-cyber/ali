package com.elias.makhazen.data.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Google Drive client operating strictly with the least-privilege `drive.file` scope.
 */
class DriveSyncClient {

    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    }

    @Serializable
    data class DriveBackupFile(
        val id: String,
        val name: String,
        val modifiedTime: String = "",
        val sizeBytes: Long = 0L
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun uploadBackupZip(accessToken: String, zipFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val metadata = buildJsonObject {
                put("name", zipFile.name)
                put("mimeType", "application/zip")
            }.toString()

            val body = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addPart(zipFile.asRequestBody("application/zip".toMediaType()))
                .build()

            val req = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                .header("Authorization", "Bearer $accessToken")
                .post(body)
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("فشل الرفع إلى Google Drive (${resp.code})")
                json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.content ?: ""
            }
        }
    }

    suspend fun listBackups(accessToken: String): Result<List<DriveBackupFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = java.net.URLEncoder.encode("mimeType='application/zip' and trashed=false", "UTF-8")
            val url = "https://www.googleapis.com/drive/v3/files?q=$q&orderBy=modifiedTime desc&fields=files(id,name,modifiedTime,size)"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("تعذر جلب قائمة نسخ Google Drive (${resp.code})")
                val files = json.parseToJsonElement(text).jsonObject["files"]?.jsonArray ?: return@use emptyList()
                files.map { el ->
                    val obj = el.jsonObject
                    DriveBackupFile(
                        id = obj["id"]?.jsonPrimitive?.content.orEmpty(),
                        name = obj["name"]?.jsonPrimitive?.content.orEmpty(),
                        modifiedTime = obj["modifiedTime"]?.jsonPrimitive?.content.orEmpty(),
                        sizeBytes = obj["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    )
                }
            }
        }
    }

    suspend fun downloadBackup(accessToken: String, fileId: String, destFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("تعذر تنزيل النسخة من Google Drive (${resp.code})")
                val stream: InputStream = resp.body?.byteStream() ?: error("استجابة فارغة")
                destFile.outputStream().use { out -> stream.copyTo(out) }
                destFile
            }
        }
    }
}
