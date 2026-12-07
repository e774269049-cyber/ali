package com.elias.makhazen.data.ocr

import com.elias.makhazen.domain.model.ExtractedDocument
import com.elias.makhazen.domain.ocr.ExtractionMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class GeminiRestClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mediaTypeJson = "application/json; charset=utf-8".toMediaType()

    sealed interface ApiResult<out T> {
        data class Success<T>(val data: T) : ApiResult<T>
        data class Error(val messageAr: String) : ApiResult<Nothing>
    }

    suspend fun testConnectionAndListModels(apiKey: String): ApiResult<List<String>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext ApiResult.Error("يرجى إدخال مفتاح Gemini أولاً في الإعدادات")
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .header("x-goog-api-key", apiKey.trim())
            .get()
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Error(translateHttpError(resp.code, body, ""))
                }
                val root = json.parseToJsonElement(body).jsonObject
                val models = root["models"]?.jsonArray?.mapNotNull { el ->
                    val name = el.jsonObject["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val methods = el.jsonObject["supportedGenerationMethods"]?.jsonArray
                        ?.map { it.jsonPrimitive.content }.orEmpty()
                    if ("generateContent" in methods) name.removePrefix("models/") else null
                } ?: emptyList()
                ApiResult.Success(models)
            }
        } catch (e: Exception) {
            ApiResult.Error(translateNetworkException(e))
        }
    }

    suspend fun extractDocumentPass(
        apiKey: String,
        model: String,
        imageFiles: List<File>,
        sectionNames: List<String>,
        enablePricing: Boolean,
        passMode: ExtractionMerger.PassMode
    ): ApiResult<ExtractedDocument> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext ApiResult.Error("مفتاح Gemini غير مُعدّ في الإعدادات")
        }
        if (imageFiles.isEmpty()) {
            return@withContext ApiResult.Error("لا توجد صور للقراءة")
        }
        val prompt = ExtractionMerger.buildDynamicPrompt(sectionNames, enablePricing, passMode)
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", prompt) })
            for (file in imageFiles) {
                val b64 = ImageProcessor.encodeFileAsBase64Jpeg(file)
                add(buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", b64)
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", parts)
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.0)
                put("responseMimeType", "application/json")
                put("responseSchema", buildResponseSchema())
            })
        }

        val cleanModel = model.trim().ifEmpty { "gemini-2.5-flash" }.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey.trim())
            .post(payload.toString().toRequestBody(mediaTypeJson))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ApiResult.Error(translateHttpError(resp.code, body, cleanModel))
                }
                val root = json.parseToJsonElement(body).jsonObject
                val text = root["candidates"]?.jsonArray
                    ?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray
                    ?.firstOrNull()?.jsonObject
                    ?.get("text")?.jsonPrimitive?.content
                    ?: return@withContext ApiResult.Error("لم يُرجع Gemini أي بيانات نصية")

                val cleanedJson = text.trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                val extracted = json.decodeFromString<ExtractedDocument>(cleanedJson)
                ApiResult.Success(extracted)
            }
        } catch (e: Exception) {
            ApiResult.Error(translateNetworkException(e))
        }
    }

    private fun buildResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put("properties", buildJsonObject {
            put("documentType", nullableString())
            put("sectionName", nullableString())
            put("documentNumber", nullableString())
            put("date", nullableString())
            put("customerCode", nullableString())
            put("customerName", nullableString())
            put("receivingBranch", nullableString())
            put("paymentType", nullableString())
            put("tempNoticeNumber", nullableString())
            put("lines", buildJsonObject {
                put("type", "ARRAY")
                put("items", buildJsonObject {
                    put("type", "OBJECT")
                    put("properties", buildJsonObject {
                        put("name", buildJsonObject { put("type", "STRING") })
                        put("quantity", nullableInt())
                        put("bonus", nullableInt())
                        put("expiry", nullableString())
                        put("unitPrice", nullableNumber())
                        put("yPosition", nullableNumber())
                    })
                    put("required", JsonArray(listOf(JsonPrimitive("name"))))
                })
            })
        })
        put("required", JsonArray(listOf(JsonPrimitive("lines"))))
    }

    private fun nullableString() = buildJsonObject {
        put("type", "STRING")
        put("nullable", true)
    }

    private fun nullableInt() = buildJsonObject {
        put("type", "INTEGER")
        put("nullable", true)
    }

    private fun nullableNumber() = buildJsonObject {
        put("type", "NUMBER")
        put("nullable", true)
    }

    private fun translateHttpError(code: Int, body: String, model: String): String {
        val lower = body.lowercase()
        return when {
            code == 400 && (lower.contains("api key") || lower.contains("api_key")) ->
                "مفتاح Gemini غير صحيح"
            code == 401 || code == 403 ->
                "مفتاح Gemini خاطئ أو غير مصرح له بالوصول"
            code == 404 ->
                "النموذج ($model) غير موجود أو غير مدعوم"
            code == 429 || lower.contains("quota") || lower.contains("resource_exhausted") ->
                "انتهت حصة Gemini الحالية (Quota) — حاول لاحقاً أو راجع خطة الاستخدام"
            code >= 500 ->
                "خادم Gemini يواجه عطلاً مؤقتاً ($code) — أعد المحاولة لاحقاً"
            else ->
                "خطأ من خدمة Gemini (رمز $code)"
        }
    }

    private fun translateNetworkException(e: Exception): String {
        return when (e) {
            is UnknownHostException -> "لا يوجد اتصال بالإنترنت — تعذر الوصول إلى Gemini"
            is SocketTimeoutException -> "انتهت مهلة الاتصال بـ Gemini — تحقق من سرعة الشبكة وأعد المحاولة"
            is IOException -> "تعذر الاتصال بالشبكة أثناء قراءة الفاتورة"
            else -> "تعذر تحليل استجابة Gemini: ${e.localizedMessage ?: "خطأ غير معروف"}"
        }
    }
}
