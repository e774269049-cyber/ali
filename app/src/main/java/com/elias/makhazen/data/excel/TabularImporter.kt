package com.elias.makhazen.data.excel

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.matching.ItemMatcher
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.ocr.ExtractionMerger
import com.elias.makhazen.domain.text.ArabicNormalizer
import jxl.Workbook
import java.io.ByteArrayInputStream
import java.security.MessageDigest

object TabularImporter {

    enum class FileFormat { XLSX, XLS, CSV }

    data class ParsedTable(
        val rows: List<List<String>>,
        val sha256Hash: String,
        val detectedFormat: FileFormat
    )

    data class ColumnMapping(
        val nameCol: Int?,
        val qtyCol: Int?,
        val sectionCol: Int? = null,
        val companyCol: Int? = null,
        val expiryCol: Int? = null,
        val bonusCol: Int? = null,
        val hasHeaderRow: Boolean = true,
        val isAmbiguous: Boolean = false
    )

    data class UnifiedRow(
        val sectionName: String,
        val companyName: String?,
        val itemName: String,
        val balance: Int,
        val expiryDate: String?,
        val similarExistingSuggestions: List<String> = emptyList()
    )

    data class InvoiceImportPreview(
        val type: DocumentType?,
        val sectionKey: String?,
        val number: String,
        val date: String,
        val paymentType: PaymentType,
        val customerCode: String,
        val customerName: String,
        val receivingBranch: String,
        val inferenceNotes: List<String>,
        val lines: List<InvoiceImportLine>
    )

    data class InvoiceImportLine(
        val name: String,
        val quantity: Int,
        val bonus: Int,
        val expiryDate: String?
    )

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun parseBytes(fileName: String, bytes: ByteArray): ParsedTable {
        val hash = sha256(bytes)
        val lower = fileName.lowercase()
        val format = when {
            lower.endsWith(".xlsx") -> FileFormat.XLSX
            lower.endsWith(".xls") -> FileFormat.XLS
            lower.endsWith(".csv") || lower.endsWith(".txt") -> FileFormat.CSV
            bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() -> FileFormat.XLSX
            else -> FileFormat.CSV
        }
        val rows = when (format) {
            FileFormat.XLSX -> XlsxCodec.readFirstSheet(ByteArrayInputStream(bytes))
            FileFormat.XLS -> readXls(bytes)
            FileFormat.CSV -> readCsv(bytes)
        }
        return ParsedTable(rows = rows.filter { row -> row.any { it.isNotBlank() } }, sha256Hash = hash, detectedFormat = format)
    }

    private fun readXls(bytes: ByteArray): List<List<String>> {
        val wb = Workbook.getWorkbook(ByteArrayInputStream(bytes))
        return try {
            val sheet = wb.getSheet(0)
            (0 until sheet.rows).map { r ->
                (0 until sheet.columns).map { c ->
                    sheet.getCell(c, r).contents.orEmpty().trim()
                }
            }
        } finally {
            wb.close()
        }
    }

    fun readCsv(bytes: ByteArray): List<List<String>> {
        val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val lines = raw.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val first = lines.first()
        val delimiter = if (first.count { it == ';' } > first.count { it == ',' }) ';' else ','
        return lines.map { parseCsvLine(it, delimiter) }
    }

    private fun parseCsvLine(line: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    out.add(sb.toString().trim())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    /**
     * Auto-detects Name and Quantity columns while explicitly ignoring Price columns.
     */
    fun detectInventoryColumns(rows: List<List<String>>): ColumnMapping {
        if (rows.isEmpty()) return ColumnMapping(null, null, isAmbiguous = true)
        val header = rows.first()
        var nameCol: Int? = null
        var qtyCol: Int? = null
        var sectionCol: Int? = null
        var companyCol: Int? = null
        var expiryCol: Int? = null
        var hasHeader = false

        val priceKeywords = listOf("سعر", "السعر", "قيمه", "مبلغ", "price", "cost", "amount", "total")
        val nameKeywords = listOf("اسم", "الصنف", "صنف", "ماده", "دواء", "name", "item", "product")
        val qtyKeywords = listOf("رصيد", "الرصيد", "كميه", "الكميه", "المعدود", "جرد", "qty", "quantity", "balance", "stock", "count")
        val sectionKeywords = listOf("قسم", "القسم", "section", "category")
        val companyKeywords = listOf("شركه", "الشركه", "company", "brand")
        val expiryKeywords = listOf("انتهاء", "الانتهاء", "صلاحيه", "تاريخ الانتهاء", "expiry", "exp")

        header.forEachIndexed { idx, cell ->
            val norm = ArabicNormalizer.normalizeArabic(cell)
            if (norm.isEmpty()) return@forEachIndexed
            if (priceKeywords.any { norm.contains(it) }) return@forEachIndexed // explicitly ignore price columns
            when {
                nameKeywords.any { norm.contains(it) } && nameCol == null -> { nameCol = idx; hasHeader = true }
                qtyKeywords.any { norm.contains(it) } && qtyCol == null -> { qtyCol = idx; hasHeader = true }
                sectionKeywords.any { norm.contains(it) } && sectionCol == null -> { sectionCol = idx; hasHeader = true }
                companyKeywords.any { norm.contains(it) } && companyCol == null -> { companyCol = idx; hasHeader = true }
                expiryKeywords.any { norm.contains(it) } && expiryCol == null -> { expiryCol = idx; hasHeader = true }
            }
        }

        if (nameCol != null && qtyCol != null) {
            return ColumnMapping(nameCol, qtyCol, sectionCol, companyCol, expiryCol, hasHeaderRow = hasHeader, isAmbiguous = false)
        }

        // Heuristic fallback on data rows when header is absent or unclear
        val sampleRows = rows.take(10)
        val colCount = rows.maxOf { it.size }
        val textCols = mutableListOf<Int>()
        val numCols = mutableListOf<Int>()
        for (c in 0 until colCount) {
            val headerNorm = ArabicNormalizer.normalizeArabic(header.getOrNull(c).orEmpty())
            if (priceKeywords.any { headerNorm.contains(it) }) continue
            val vals = sampleRows.mapNotNull { it.getOrNull(c)?.trim()?.takeIf { v -> v.isNotEmpty() } }
            if (vals.isEmpty()) continue
            val numericRatio = vals.count { ArabicNormalizer.toLatinDigits(it).toIntOrNull() != null }.toDouble() / vals.size
            if (numericRatio >= 0.7) numCols += c else textCols += c
        }

        val resolvedName = nameCol ?: textCols.singleOrNull()
        val resolvedQty = qtyCol ?: numCols.singleOrNull()
        val ambiguous = resolvedName == null || resolvedQty == null || textCols.size > 2 || numCols.size > 2

        return ColumnMapping(
            nameCol = resolvedName,
            qtyCol = resolvedQty,
            sectionCol = sectionCol,
            companyCol = companyCol,
            expiryCol = expiryCol,
            hasHeaderRow = hasHeader,
            isAmbiguous = ambiguous
        )
    }

    /**
     * Parses unified format: Section | Company | Item | Balance | Expiry
     * Sequential fill-down: empty Section or Company inherits previous row's value!
     */
    fun parseUnifiedRows(
        rows: List<List<String>>,
        existingItemNames: List<String>
    ): List<UnifiedRow> {
        if (rows.isEmpty()) return emptyList()
        val firstNorm = rows.first().joinToString(" ") { ArabicNormalizer.normalizeArabic(it) }
        val startIdx = if (firstNorm.contains("صنف") || firstNorm.contains("قسم") || firstNorm.contains("item")) 1 else 0

        var lastSection = ""
        var lastCompany: String? = null
        val out = mutableListOf<UnifiedRow>()

        for (i in startIdx until rows.size) {
            val r = rows[i]
            val rawSection = r.getOrNull(0)?.trim().orEmpty()
            val rawCompany = r.getOrNull(1)?.trim().orEmpty()
            val rawItem = r.getOrNull(2)?.trim().orEmpty()
            val rawQty = ArabicNormalizer.toLatinDigits(r.getOrNull(3)?.trim().orEmpty())
            val rawExp = r.getOrNull(4)?.trim()?.ifEmpty { null }

            if (rawSection.isNotEmpty()) lastSection = rawSection
            if (rawCompany.isNotEmpty()) lastCompany = rawCompany

            if (rawItem.isEmpty() || lastSection.isEmpty()) continue
            val qty = rawQty.toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0
            val exp = rawExp?.let { ExpiryDateParser.parseExpiry(it)?.storedDate ?: it }

            val normItem = ArabicNormalizer.normalizeArabic(rawItem)
            val exact = existingItemNames.any { ArabicNormalizer.normalizeArabic(it) == normItem }
            val suggestions = if (!exact) {
                existingItemNames
                    .map { it to ArabicNormalizer.similarityScore(rawItem, it) }
                    .filter { it.second >= 0.72 }
                    .sortedByDescending { it.second }
                    .take(2)
                    .map { it.first }
            } else emptyList()

            out += UnifiedRow(
                sectionName = lastSection,
                companyName = lastCompany,
                itemName = rawItem,
                balance = qty,
                expiryDate = exp,
                similarExistingSuggestions = suggestions
            )
        }
        return out
    }

    /**
     * Parses an invoice Excel sheet with auto-inference of DocumentType and SectionKey
     * (header -> fields -> filename -> item-name voting) and emits explanatory notes.
     */
    fun parseInvoiceExcel(
        fileName: String,
        rows: List<List<String>>,
        sections: List<Pair<String, String>>,
        itemDescriptors: List<ItemMatcher.ItemDescriptor>
    ): InvoiceImportPreview {
        val notes = mutableListOf<String>()
        val topText = rows.take(6).flatten().joinToString(" ")
        val topNorm = ArabicNormalizer.normalizeArabic(topText)
        val fileNorm = ArabicNormalizer.normalizeArabic(fileName)

        // 1. Detect DocumentType: header -> fields -> filename
        var docType: DocumentType? = ExtractionMerger.parseDocumentType(topText)
        if (docType != null) {
            notes += "تم استنتاج نوع المستند (${docType.arabicLabel}) من الترويسة"
        } else {
            docType = ExtractionMerger.parseDocumentType(fileName)
            if (docType != null) {
                notes += "تم استنتاج نوع المستند (${docType.arabicLabel}) من اسم الملف"
            }
        }

        // 2. Extract metadata key-values from first rows
        var number = ""
        var date = ""
        var customerCode = ""
        var customerName = ""
        var receivingBranch = ""
        var paymentType = PaymentType.UNSPECIFIED
        var explicitSection: String? = null

        for (r in rows.take(8)) {
            for (c in r.indices) {
                val cell = r[c].trim()
                val norm = ArabicNormalizer.normalizeArabic(cell)
                val nextVal = r.getOrNull(c + 1)?.trim().orEmpty()
                when {
                    (norm.contains("رقم الفاتوره") || norm.contains("رقم المستند")) && nextVal.isNotEmpty() ->
                        number = ArabicNormalizer.toLatinDigits(nextVal)
                    norm == "التاريخ" || norm.contains("تاريخ المستند") ->
                        if (nextVal.isNotEmpty()) date = ExpiryDateParser.parseDocumentDate(nextVal)?.toString() ?: nextVal
                    norm.contains("رقم العميل") && nextVal.isNotEmpty() ->
                        customerCode = ArabicNormalizer.toLatinDigits(nextVal)
                    (norm.contains("اسم العميل") || norm == "العميل") && nextVal.isNotEmpty() ->
                        customerName = nextVal
                    norm.contains("الفرع") && nextVal.isNotEmpty() ->
                        receivingBranch = nextVal
                    norm.contains("القسم") && nextVal.isNotEmpty() ->
                        explicitSection = nextVal
                    norm.contains("نقدي") -> paymentType = PaymentType.CASH
                    norm.contains("اجل") -> paymentType = PaymentType.CREDIT
                }
            }
        }

        // 3. Find table header row for lines
        val headerIdx = rows.indexOfFirst { r ->
            val joined = r.joinToString(" ") { ArabicNormalizer.normalizeArabic(it) }
            (joined.contains("صنف") || joined.contains("اسم")) && (joined.contains("كميه") || joined.contains("عدد"))
        }.takeIf { it >= 0 } ?: 0

        val tableRows = rows.drop(headerIdx)
        val mapping = detectInventoryColumns(tableRows)
        val nameCol = mapping.nameCol ?: 0
        val qtyCol = mapping.qtyCol ?: 1
        val bonusCol = tableRows.firstOrNull()?.indexOfFirst {
            val n = ArabicNormalizer.normalizeArabic(it)
            n.contains("عرض") || n.contains("بونص") || n.contains("bonus")
        }?.takeIf { it >= 0 }
        val expCol = mapping.expiryCol

        val lines = tableRows.drop(if (mapping.hasHeaderRow) 1 else 0).mapNotNull { r ->
            val name = r.getOrNull(nameCol)?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val qty = ArabicNormalizer.toLatinDigits(r.getOrNull(qtyCol).orEmpty()).toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0
            val bonus = bonusCol?.let { ArabicNormalizer.toLatinDigits(r.getOrNull(it).orEmpty()).toDoubleOrNull()?.toInt()?.coerceAtLeast(0) } ?: 0
            val exp = expCol?.let { r.getOrNull(it)?.trim()?.ifEmpty { null } }
            InvoiceImportLine(name = name, quantity = qty, bonus = bonus, expiryDate = exp)
        }

        // 4. Detect Section: header -> explicit field -> filename -> item-name voting
        var sectionKey: String? = null
        if (docType != DocumentType.TRANSFER) {
            val headerMatch = sections.firstOrNull { (_, disp) -> topNorm.contains(ArabicNormalizer.normalizeArabic(disp)) }
            if (headerMatch != null) {
                sectionKey = headerMatch.first
                notes += "تم استنتاج القسم (${headerMatch.second}) من عنوان الملف"
            } else if (!explicitSection.isNullOrBlank()) {
                sectionKey = ItemMatcher.matchSection(explicitSection, sections).first
                if (sectionKey != null) notes += "تم تحديد القسم من حقل القسم"
            }
            if (sectionKey == null) {
                val fileMatch = sections.firstOrNull { (_, disp) -> fileNorm.contains(ArabicNormalizer.normalizeArabic(disp)) }
                if (fileMatch != null) {
                    sectionKey = fileMatch.first
                    notes += "تم استنتاج القسم (${fileMatch.second}) من اسم الملف"
                }
            }
            if (sectionKey == null && lines.isNotEmpty()) {
                val voted = ItemMatcher.voteSectionFromItemNames(lines.map { it.name }, itemDescriptors)
                if (voted != null) {
                    sectionKey = voted
                    val label = sections.firstOrNull { it.first == voted }?.second ?: voted
                    notes += "تم استنتاج القسم ($label) عبر تصويت أسماء الأصناف"
                }
            }
        }

        return InvoiceImportPreview(
            type = docType,
            sectionKey = sectionKey,
            number = number,
            date = date,
            paymentType = paymentType,
            customerCode = customerCode,
            customerName = customerName,
            receivingBranch = receivingBranch,
            inferenceNotes = notes,
            lines = lines
        )
    }
}
