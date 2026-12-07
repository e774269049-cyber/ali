package com.elias.makhazen.domain.ocr

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.ExtractedDocument
import com.elias.makhazen.domain.model.ExtractedLine
import com.elias.makhazen.domain.model.MergedDocument
import com.elias.makhazen.domain.model.MergedLine
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.text.ArabicNormalizer
import kotlin.math.abs

object ExtractionMerger {

    fun buildDynamicPrompt(
        sectionNames: List<String>,
        enablePricing: Boolean,
        passMode: PassMode
    ): String {
        val sectionsClause = if (sectionNames.isEmpty()) {
            "لا توجد أقسام مسجلة حالياً؛ اقرأ اسم القسم المطبوع إن وُجد."
        } else {
            "الأقسام المتاحة في المخزن: ${sectionNames.joinToString("، ")}."
        }
        val priceClause = if (enablePricing) {
            "اقرأ سعر الوحدة (unitPrice) لكل سطر إن وُجد، وتجاهل التواقيع والكتابة اليدوية غير السعر."
        } else {
            "تجاهل الأسعار تماماً وضع unitPrice = null، وتجاهل التواقيع والكتابة اليدوية."
        }
        val orderInstruction = when (passMode) {
            PassMode.ROW_BY_ROW -> "اقرأ الفاتورة سطراً بسطر من الأعلى إلى الأسفل مع حساب الموضع الرأسي النسبي yPosition بين 0.0 و 1.0."
            PassMode.COLUMN_BY_COLUMN -> "اقرأ الفاتورة عموداً بعمود (الأسماء ثم الكميات ثم العروض ثم التواريخ) وطابق كل صف بدقة حسب موقعه الرأسي yPosition بين 0.0 و 1.0."
        }
        return """
أنت قارئ دقيق لفواتير مستودعات الأدوية. أخرج كائن JSON صالح فقط مطابقاً للمخطط المحدد دون أي نص إضافي.
$sectionsClause
قواعد التعرّف على النوع والقسم من العنوان المطبوع:
- "مبيعات X" -> documentType = "بيع", sectionName = "X"
- "تعويضات X" -> documentType = "تعويض", sectionName = "X"
- "مرتجعات X" -> documentType = "مرتجع", sectionName = "X"
- "فاتورة نقل بضاعة" أو "مناقلة" -> documentType = "مناقلة", sectionName = null

قواعد القراءة الصارمة:
1. $orderInstruction
2. انسخ اسم الصنف حرفاً بحرف كما هو مطبوع دون تصحيح إملائي.
3. اقرأ الأرقام رقماً رقماً وحوّل أي أرقام هندية (٠١٢٣٤٥٦٧٨٩) إلى أرقام لاتينية (0-9).
4. $priceClause
5. ضع null لأي حقل غير واضح أو غير موجود، ولا تخمّن أبداً.
6. tempNoticeNumber يقرأ لرقم الإشعار المؤقت في المرتجع فقط، وإلا null.
        """.trimIndent()
    }

    enum class PassMode { ROW_BY_ROW, COLUMN_BY_COLUMN }

    fun parseDocumentType(raw: String?): DocumentType? {
        val norm = ArabicNormalizer.normalizeArabic(raw.orEmpty())
        return when {
            norm.contains("مبيعات") || norm == "بيع" || norm == "sale" -> DocumentType.SALE
            norm.contains("تعويض") || norm == "compensation" -> DocumentType.COMPENSATION
            norm.contains("مناقله") || norm.contains("نقل") || norm == "transfer" -> DocumentType.TRANSFER
            norm.contains("مرتجع") || norm == "return" -> DocumentType.RETURN
            else -> null
        }
    }

    fun parsePaymentType(raw: String?): PaymentType {
        val norm = ArabicNormalizer.normalizeArabic(raw.orEmpty())
        return when {
            norm.contains("نقد") || norm == "cash" -> PaymentType.CASH
            norm.contains("اجل") || norm.contains("ذمم") || norm == "credit" -> PaymentType.CREDIT
            else -> PaymentType.UNSPECIFIED
        }
    }

    /**
     * Merges Pass 1 (authoritative) and Pass 2. Any field discrepancy or single-pass line becomes a warning.
     */
    fun merge(pass1: ExtractedDocument, pass2: ExtractedDocument?): MergedDocument {
        val docWarnings = mutableListOf<String>()
        val docType1 = parseDocumentType(pass1.documentType)
        val docType2 = pass2?.let { parseDocumentType(it.documentType) }
        if (pass2 != null && docType1 != docType2 && docType2 != null) {
            docWarnings += "اختلاف نوع المستند بين القراءتين (${pass1.documentType} مقابل ${pass2.documentType})"
        }

        val num1 = ArabicNormalizer.toLatinDigits(pass1.documentNumber?.trim().orEmpty()).ifEmpty { null }
        val num2 = pass2?.documentNumber?.let { ArabicNormalizer.toLatinDigits(it.trim()).ifEmpty { null } }
        if (pass2 != null && num1 != num2 && num2 != null) {
            docWarnings += "اختلاف رقم المستند بين القراءتين ($num1 مقابل $num2)"
        }

        val date1 = ExpiryDateParser.parseDocumentDate(pass1.date)?.toString() ?: pass1.date?.trim()?.ifEmpty { null }
        val date2 = pass2?.date?.let { ExpiryDateParser.parseDocumentDate(it)?.toString() ?: it.trim().ifEmpty { null } }
        if (pass2 != null && date1 != date2 && date2 != null) {
            docWarnings += "اختلاف التاريخ بين القراءتين ($date1 مقابل $date2)"
        }

        if (pass2 == null) {
            val lines = pass1.lines.map { l1 ->
                MergedLine(
                    readName = l1.name.trim(),
                    quantity = (l1.quantity ?: 0).coerceAtLeast(0),
                    bonus = (l1.bonus ?: 0).coerceAtLeast(0),
                    expiry = ExpiryDateParser.parseExpiry(l1.expiry)?.storedDate ?: l1.expiry?.trim()?.ifEmpty { null },
                    unitPrice = l1.unitPrice,
                    yPosition = l1.yPosition
                )
            }
            return MergedDocument(
                documentType = docType1,
                rawSectionName = pass1.sectionName?.trim()?.ifEmpty { null },
                documentNumber = num1,
                date = date1,
                customerCode = pass1.customerCode?.let { ArabicNormalizer.toLatinDigits(it.trim()).ifEmpty { null } },
                customerName = pass1.customerName?.trim()?.ifEmpty { null },
                receivingBranch = pass1.receivingBranch?.trim()?.ifEmpty { null },
                paymentType = parsePaymentType(pass1.paymentType),
                tempNoticeNumber = pass1.tempNoticeNumber?.let { ArabicNormalizer.toLatinDigits(it.trim()).ifEmpty { null } },
                lines = lines,
                extractionWarnings = docWarnings
            )
        }

        val usedPass2Indices = mutableSetOf<Int>()
        val mergedLines = mutableListOf<MergedLine>()

        for (l1 in pass1.lines) {
            val matchIdx = findMatchingLineIndex(l1, pass2.lines, usedPass2Indices)
            val lineWarnings = mutableListOf<String>()
            val q1 = (l1.quantity ?: 0).coerceAtLeast(0)
            val b1 = (l1.bonus ?: 0).coerceAtLeast(0)
            val exp1 = ExpiryDateParser.parseExpiry(l1.expiry)?.storedDate ?: l1.expiry?.trim()?.ifEmpty { null }

            if (matchIdx == null) {
                lineWarnings += "ظهر السطر في القراءة الأولى فقط"
            } else {
                usedPass2Indices += matchIdx
                val l2 = pass2.lines[matchIdx]
                val q2 = (l2.quantity ?: 0).coerceAtLeast(0)
                val b2 = (l2.bonus ?: 0).coerceAtLeast(0)
                val exp2 = ExpiryDateParser.parseExpiry(l2.expiry)?.storedDate ?: l2.expiry?.trim()?.ifEmpty { null }
                if (q1 != q2) {
                    lineWarnings += "اختلاف الكمية بين القراءتين ($q1 مقابل $q2)"
                }
                if (b1 != b2) {
                    lineWarnings += "اختلاف العرض بين القراءتين ($b1 مقابل $b2)"
                }
                if (exp1 != exp2) {
                    lineWarnings += "اختلاف تاريخ الانتهاء بين القراءتين (${exp1 ?: "فارغ"} مقابل ${exp2 ?: "فارغ"})"
                }
                if (InventoryRules.effectiveLineQuantity(q1, b1) == 0 && InventoryRules.effectiveLineQuantity(q2, b2) > 0) {
                    lineWarnings += "القراءة الثانية قرأت كمية ${InventoryRules.effectiveLineQuantity(q2, b2)}"
                }
            }

            mergedLines += MergedLine(
                readName = l1.name.trim(),
                quantity = q1,
                bonus = b1,
                expiry = exp1,
                unitPrice = l1.unitPrice,
                yPosition = l1.yPosition,
                warnings = lineWarnings
            )
        }

        // Lines that appeared ONLY in pass 2 -> added with warning so user never misses a row
        pass2.lines.forEachIndexed { idx, l2 ->
            if (idx !in usedPass2Indices && l2.name.isNotBlank()) {
                mergedLines += MergedLine(
                    readName = l2.name.trim(),
                    quantity = (l2.quantity ?: 0).coerceAtLeast(0),
                    bonus = (l2.bonus ?: 0).coerceAtLeast(0),
                    expiry = ExpiryDateParser.parseExpiry(l2.expiry)?.storedDate ?: l2.expiry?.trim()?.ifEmpty { null },
                    unitPrice = l2.unitPrice,
                    yPosition = l2.yPosition,
                    warnings = listOf("ظهر السطر في القراءة الثانية فقط — يرجى المراجعة")
                )
            }
        }

        return MergedDocument(
            documentType = docType1,
            rawSectionName = pass1.sectionName?.trim()?.ifEmpty { null },
            documentNumber = num1,
            date = date1,
            customerCode = pass1.customerCode?.let { ArabicNormalizer.toLatinDigits(it.trim()).ifEmpty { null } },
            customerName = pass1.customerName?.trim()?.ifEmpty { null },
            receivingBranch = pass1.receivingBranch?.trim()?.ifEmpty { null },
            paymentType = parsePaymentType(pass1.paymentType),
            tempNoticeNumber = pass1.tempNoticeNumber?.let { ArabicNormalizer.toLatinDigits(it.trim()).ifEmpty { null } },
            lines = mergedLines,
            extractionWarnings = docWarnings
        )
    }

    private fun findMatchingLineIndex(
        target: ExtractedLine,
        candidates: List<ExtractedLine>,
        usedIndices: Set<Int>
    ): Int? {
        val normTarget = ArabicNormalizer.normalizeArabic(target.name)
        var bestIdx: Int? = null
        var bestScore = 0.0
        candidates.forEachIndexed { idx, cand ->
            if (idx in usedIndices) return@forEachIndexed
            val nameScore = ArabicNormalizer.similarityScore(normTarget, cand.name)
            val yBonus = if (target.yPosition != null && cand.yPosition != null) {
                val dy = abs(target.yPosition - cand.yPosition)
                if (dy < 0.05) 0.15 else 0.0
            } else 0.0
            val total = nameScore + yBonus
            if (total >= 0.68 && total > bestScore) {
                bestScore = total
                bestIdx = idx
            }
        }
        return bestIdx
    }
}
