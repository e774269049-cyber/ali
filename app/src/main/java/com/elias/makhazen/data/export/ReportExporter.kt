package com.elias.makhazen.data.export

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.elias.makhazen.data.excel.XlsxCodec
import java.io.File
import java.io.FileOutputStream

object ReportExporter {

    enum class ExportFormat(val extension: String, val mimeType: String, val arabicLabel: String) {
        XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel (XLSX)"),
        PDF("pdf", "application/pdf", "PDF للطباعة"),
        MARKDOWN("md", "text/markdown", "Markdown")
    }

    fun getExportsDir(context: Context): File {
        return File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }
    }

    fun writeXlsx(file: File, sheets: List<XlsxCodec.SheetData>): File {
        FileOutputStream(file).use { XlsxCodec.writeWorkbook(it, sheets) }
        return file
    }

    fun writeMarkdown(file: File, title: String, headers: List<String>, rows: List<List<String>>): File {
        val sb = StringBuilder()
        sb.appendLine("# $title")
        sb.appendLine()
        if (headers.isNotEmpty()) {
            sb.appendLine("| ${headers.joinToString(" | ")} |")
            sb.appendLine("| ${headers.joinToString(" | ") { "---" }} |")
        }
        for (r in rows) {
            sb.appendLine("| ${r.joinToString(" | ") { it.replace("|", "/") }} |")
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun writePdf(file: File, title: String, subtitle: String, headers: List<String>, rows: List<List<String>>): File {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        val lineHeight = 18f

        val titlePaint = Paint().apply {
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            textSize = 10f
            textAlign = Paint.Align.RIGHT
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            textSize = 9.5f
            textAlign = Paint.Align.RIGHT
            isAntiAlias = true
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 44f

        canvas.drawText(title, pageWidth - margin, y, titlePaint)
        y += 20f
        if (subtitle.isNotBlank()) {
            canvas.drawText(subtitle, pageWidth - margin, y, subPaint)
            y += 18f
        }
        canvas.drawText(headers.joinToString("  |  "), pageWidth - margin, y, titlePaint.apply { textSize = 10f })
        y += 16f
        canvas.drawLine(margin, y, pageWidth - margin, y, bodyPaint)
        y += 14f

        for (r in rows) {
            if (y > pageHeight - 40f) {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = 44f
            }
            val lineText = r.joinToString("  |  ").take(95)
            canvas.drawText(lineText, pageWidth - margin, y, bodyPaint)
            y += lineHeight
        }

        pdf.finishPage(page)
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        return file
    }

    fun saveToDocumentTree(
        context: Context,
        treeUriString: String,
        sourceFile: File,
        mimeType: String
    ): Boolean {
        if (treeUriString.isBlank()) return false
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return false
            val target = dir.createFile(mimeType, sourceFile.name) ?: return false
            context.contentResolver.openOutputStream(target.uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            true
        }.getOrDefault(false)
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String = "مشاركة التقرير") {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
