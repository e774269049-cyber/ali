package com.elias.makhazen.data.excel

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Lightweight pure-Kotlin XLSX reader & writer using Zip + XmlPullParser + sharedStrings.xml
 * so generated spreadsheets open cleanly in Excel, LibreOffice, Google Sheets, and WPS.
 */
object XlsxCodec {

    data class SheetData(
        val name: String,
        val rows: List<List<String>>
    )

    fun readFirstSheet(inputStream: InputStream): List<List<String>> {
        var sharedStrings = emptyList<String>()
        var sheet1Bytes: ByteArray? = null

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> {
                        sharedStrings = parseSharedStrings(zis.readBytes())
                    }
                    "xl/worksheets/sheet1.xml" -> {
                        sheet1Bytes = zis.readBytes()
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sheetBytes = sheet1Bytes ?: return emptyList()
        return parseSheet(sheetBytes, sharedStrings)
    }

    fun writeWorkbook(outputStream: OutputStream, sheets: List<SheetData>) {
        require(sheets.isNotEmpty()) { "يجب وجود ورقة واحدة على الأقل" }

        // Build global sharedStrings table
        val stringToIndex = linkedMapOf<String, Int>()
        val sharedList = mutableListOf<String>()
        fun intern(value: String): Int {
            return stringToIndex.getOrPut(value) {
                val idx = sharedList.size
                sharedList.add(value)
                idx
            }
        }
        sheets.forEach { sheet ->
            sheet.rows.forEach { row ->
                row.forEach { cell ->
                    if (cell.isNotEmpty() && cell.toDoubleOrNull() == null) {
                        intern(cell)
                    }
                }
            }
        }

        ZipOutputStream(outputStream).use { zos ->
            // 1. [Content_Types].xml
            writeEntry(zos, "[Content_Types].xml", buildContentTypesXml(sheets.size))
            // 2. _rels/.rels
            writeEntry(zos, "_rels/.rels", ROOT_RELS_XML)
            // 3. xl/workbook.xml
            writeEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheets))
            // 4. xl/_rels/workbook.xml.rels
            writeEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
            // 5. xl/styles.xml
            writeEntry(zos, "xl/styles.xml", STYLES_XML)
            // 6. xl/sharedStrings.xml
            writeEntry(zos, "xl/sharedStrings.xml", buildSharedStringsXml(sharedList))
            // 7. xl/worksheets/sheet{i}.xml
            sheets.forEachIndexed { idx, sheet ->
                writeEntry(zos, "xl/worksheets/sheet${idx + 1}.xml", buildSheetXml(sheet, stringToIndex))
            }
        }
    }

    private fun writeEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")
        var inSi = false
        var inT = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> { inSi = true; current.clear() }
                        "t" -> if (inSi) inT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inT) current.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inT = false
                        "si" -> { inSi = false; list.add(current.toString()) }
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseSheet(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")

        var currentRow: MutableMap<Int, String>? = null
        var colIdx = 0
        var cellType = ""
        var inValue = false
        var inInlineT = false
        val valueBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = sortedMapOf()
                            colIdx = 0
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r")
                            colIdx = if (ref != null) columnIndexFromRef(ref) else colIdx
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            valueBuf.clear()
                        }
                        "v" -> inValue = true
                        "t" -> if (cellType == "inlineStr") inInlineT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineT) valueBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v" -> inValue = false
                        "t" -> inInlineT = false
                        "c" -> {
                            val raw = valueBuf.toString()
                            val resolved = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                else -> raw
                            }
                            currentRow?.set(colIdx, resolved)
                            colIdx++
                        }
                        "row" -> {
                            val map = currentRow
                            if (map != null && map.isNotEmpty()) {
                                val maxCol = map.keys.maxOrNull() ?: 0
                                val rowList = (0..maxCol).map { map[it].orEmpty() }
                                rows.add(rowList)
                            }
                            currentRow = null
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnIndexFromRef(ref: String): Int {
        var idx = 0
        for (ch in ref) {
            if (ch.isLetter()) {
                idx = idx * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else break
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun columnName(index: Int): String {
        val sb = StringBuilder()
        var n = index + 1
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun escapeXml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun buildContentTypesXml(sheetCount: Int): String {
        val sheetOverrides = (1..sheetCount).joinToString("\n") { i ->
            """  <Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  <Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
$sheetOverrides
</Types>"""
    }

    private fun buildWorkbookXml(sheets: List<SheetData>): String {
        val sheetTags = sheets.mapIndexed { idx, s ->
            val safeName = escapeXml(s.name.take(31).replace(Regex("[\\\\/?*\\[\\]:]"), "_"))
            """    <sheet name="$safeName" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
        }.joinToString("\n")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
$sheetTags
  </sheets>
</workbook>"""
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String {
        val sheetRels = (1..sheetCount).joinToString("\n") { i ->
            """  <Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>"""
        }
        val stylesId = sheetCount + 1
        val stringsId = sheetCount + 2
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$sheetRels
  <Relationship Id="rId$stylesId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
  <Relationship Id="rId$stringsId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
</Relationships>"""
    }

    private fun buildSharedStringsXml(strings: List<String>): String {
        val items = strings.joinToString("\n") { s ->
            """  <si><t xml:space="preserve">${escapeXml(s)}</t></si>"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${strings.size}" uniqueCount="${strings.size}">
$items
</sst>"""
    }

    private fun buildSheetXml(sheet: SheetData, stringToIndex: Map<String, Int>): String {
        val rowsXml = sheet.rows.mapIndexed { rIdx, row ->
            val rNum = rIdx + 1
            val cellsXml = row.mapIndexedNotNull { cIdx, value ->
                if (value.isEmpty()) return@mapIndexedNotNull null
                val ref = "${columnName(cIdx)}$rNum"
                val num = value.toDoubleOrNull()
                if (num != null && !value.startsWith("0") || value == "0") {
                    """<c r="$ref"><v>$value</v></c>"""
                } else {
                    val sIdx = stringToIndex[value] ?: 0
                    """<c r="$ref" t="s"><v>$sIdx</v></c>"""
                }
            }.joinToString("")
            """    <row r="$rNum">$cellsXml</row>"""
        }.joinToString("\n")

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetViews>
    <sheetView rightToLeft="1" workbookViewId="0"/>
  </sheetViews>
  <sheetData>
$rowsXml
  </sheetData>
</worksheet>"""
    }

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/package/2006/main">
  <fonts count="1"><font><sz val="11"/><name val="Arial"/></font></fonts>
  <fills count="1"><fill><patternFill patternType="none"/></fill></fills>
  <borders count="1"><border/></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs>
</styleSheet>"""
}
