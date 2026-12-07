package com.elias.makhazen.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

object ImageProcessor {

    private const val MAX_DIMENSION = 1600

    fun getInvoicesDir(context: Context): File {
        return File(context.filesDir, "invoices").apply { if (!exists()) mkdirs() }
    }

    /**
     * Copies an image URI into app-private invoices directory, corrects EXIF rotation,
     * downscales to max 1600px, and returns the relative filename inside invoices/.
     */
    fun importAndNormalizeImage(context: Context, sourceUri: Uri): String {
        val dir = getInvoicesDir(context)
        val outName = "inv_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg"
        val outFile = File(dir, outName)

        val tempBytes = context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: throw IllegalStateException("تعذر قراءة ملف الصورة")

        val orientation = runCatching {
            tempBytes.inputStream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(tempBytes, 0, tempBytes.size, bounds)
        val maxSide = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxSide / sample > MAX_DIMENSION * 2) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(tempBytes, 0, tempBytes.size, decodeOpts)
            ?: throw IllegalStateException("ملف الصورة غير صالح")

        val rotated = applyExifRotation(decoded, orientation)
        if (rotated !== decoded) decoded.recycle()

        val scaled = scaleDownIfNeeded(rotated, MAX_DIMENSION)
        if (scaled !== rotated) rotated.recycle()

        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        scaled.recycle()
        return outName
    }

    fun resolveInvoiceFile(context: Context, relativePath: String): File {
        return File(getInvoicesDir(context), relativePath)
    }

    fun encodeFileAsBase64Jpeg(file: File): String {
        val bytes = file.readBytes()
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun applyExifRotation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }
}
