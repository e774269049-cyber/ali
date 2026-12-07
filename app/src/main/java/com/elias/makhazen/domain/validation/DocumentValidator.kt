package com.elias.makhazen.domain.validation

import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.IssueSeverity
import com.elias.makhazen.domain.model.MatchStatus
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.model.ValidationIssue
import com.elias.makhazen.domain.model.ValidationResult
import java.time.LocalDate
import kotlin.math.abs

object DocumentValidator {

    data class LineDraft(
        val readName: String,
        val matchedItemId: Long?,
        val matchStatus: MatchStatus,
        val quantity: Int,
        val bonus: Int,
        val expiryDate: String?,
        val unitPrice: Double? = null,
        val itemCatalogPrice: Double? = null,
        val currentItemBalance: Int = 0,
        val ocrWarnings: List<String> = emptyList()
    )

    data class DocumentDraft(
        val id: Long = 0,
        val type: DocumentType?,
        val sectionKey: String?,
        val sectionAmbiguous: Boolean = false,
        val number: String,
        val date: String,
        val paymentType: PaymentType,
        val customerCode: String,
        val customerName: String,
        val receivingBranch: String,
        val tempNoticeNumber: String,
        val lines: List<LineDraft>
    )

    data class ValidationContext(
        val today: LocalDate = LocalDate.now(),
        val minAcceptedDate: LocalDate? = null,
        val isDuplicateNumber: Boolean = false,
        val isDuplicateTempNotice: Boolean = false,
        val pricingEnabled: Boolean = false,
        val cashCustomerHasCodeEnabled: Boolean = false,
        val returnTempNoticeEnabled: Boolean = true
    )

    fun validate(draft: DocumentDraft, context: ValidationContext): ValidationResult {
        val errors = mutableListOf<ValidationIssue>()
        val warnings = mutableListOf<ValidationIssue>()

        val type = draft.type
        if (type == null) {
            errors += ValidationIssue(IssueSeverity.ERROR, "MISSING_TYPE", "نوع المستند غير محدد", field = "type")
        }

        if (draft.sectionAmbiguous) {
            errors += ValidationIssue(IssueSeverity.ERROR, "AMBIGUOUS_SECTION", "القسم غامض بين أكثر من قسم", field = "section")
        } else if (type != null && type.requiresSection && draft.sectionKey.isNullOrBlank()) {
            errors += ValidationIssue(IssueSeverity.ERROR, "MISSING_SECTION", "القسم غير محدد", field = "section")
        }

        if (draft.number.isBlank()) {
            errors += ValidationIssue(IssueSeverity.ERROR, "MISSING_NUMBER", "رقم المستند مفقود", field = "number")
        } else if (context.isDuplicateNumber) {
            errors += ValidationIssue(IssueSeverity.ERROR, "DUPLICATE_NUMBER", "رقم المستند مكرر مسبقاً", field = "number")
        }

        val parsedDocDate = ExpiryDateParser.parseDocumentDate(draft.date)
        if (parsedDocDate == null) {
            errors += ValidationIssue(IssueSeverity.ERROR, "INVALID_DATE", "تاريخ المستند ناقص أو غير صالح", field = "date")
        } else {
            if (context.minAcceptedDate != null && parsedDocDate.isBefore(context.minAcceptedDate)) {
                errors += ValidationIssue(
                    IssueSeverity.ERROR,
                    "DATE_TOO_OLD",
                    "تاريخ المستند أقدم من أقدم تاريخ مقبول (${context.minAcceptedDate})",
                    field = "date"
                )
            }
            if (parsedDocDate.isAfter(context.today)) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "FUTURE_DATE",
                    "تاريخ المستند مستقبلي (${parsedDocDate})",
                    field = "date"
                )
            }
        }

        if (draft.lines.isEmpty()) {
            errors += ValidationIssue(IssueSeverity.ERROR, "NO_LINES", "المستند لا يحتوي على أي أصناف", field = "lines")
        }

        // Payment type and customer checks
        if (type != null && type != DocumentType.TRANSFER) {
            if (draft.paymentType == PaymentType.UNSPECIFIED) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "UNSPECIFIED_PAYMENT",
                    "نوع الدفع (نقدي/آجل) غير محدد",
                    field = "paymentType"
                )
            }
            if (draft.paymentType == PaymentType.CASH && draft.customerName.isBlank()) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "CASH_NO_CUSTOMER_NAME",
                    "فاتورة نقدي بدون اسم عميل",
                    field = "customerName"
                )
            }
            if (draft.paymentType == PaymentType.CREDIT && draft.customerCode.isBlank()) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "CREDIT_NO_CUSTOMER_CODE",
                    "فاتورة آجل بدون رقم عميل",
                    field = "customerCode"
                )
            }
            if (context.cashCustomerHasCodeEnabled && draft.paymentType == PaymentType.CASH && draft.customerCode.isBlank()) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "CASH_NO_CUSTOMER_CODE",
                    "تفعيل رقم العميل للنقدي مفعّل ولكن الرقم فارغ",
                    field = "customerCode"
                )
            }
        }

        if (type == DocumentType.RETURN && context.returnTempNoticeEnabled) {
            if (draft.tempNoticeNumber.isBlank()) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "MISSING_TEMP_NOTICE",
                    "رقم الإشعار المؤقت للمرتجع غير مقروء أو فارغ",
                    field = "tempNoticeNumber"
                )
            } else if (context.isDuplicateTempNotice) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "DUPLICATE_TEMP_NOTICE",
                    "رقم الإشعار المؤقت (${draft.tempNoticeNumber}) مكرر",
                    field = "tempNoticeNumber"
                )
            }
        }

        // Aggregate per item to check negative balance after save
        val deltaByItem = mutableMapOf<Long, Pair<Int, Int>>() // itemId -> (currentBalance, totalDelta)

        draft.lines.forEachIndexed { index, line ->
            when (line.matchStatus) {
                MatchStatus.NEW -> {
                    errors += ValidationIssue(
                        IssueSeverity.ERROR,
                        "UNMATCHED_LINE",
                        "السطر ${index + 1} (${line.readName}) غير مطابق لأي صنف",
                        lineIndex = index
                    )
                }
                MatchStatus.AMBIGUOUS -> {
                    errors += ValidationIssue(
                        IssueSeverity.ERROR,
                        "AMBIGUOUS_LINE",
                        "السطر ${index + 1} (${line.readName}) غامض ويطابق أكثر من صنف",
                        lineIndex = index
                    )
                }
                MatchStatus.FUZZY -> {
                    warnings += ValidationIssue(
                        IssueSeverity.WARNING,
                        "FUZZY_LINE",
                        "السطر ${index + 1} (${line.readName}) بتطابق تقريبي — يرجى التأكد",
                        lineIndex = index
                    )
                }
                MatchStatus.EXACT, MatchStatus.MANUAL -> Unit
            }

            if (line.matchedItemId == null && line.matchStatus !in listOf(MatchStatus.NEW, MatchStatus.AMBIGUOUS)) {
                errors += ValidationIssue(
                    IssueSeverity.ERROR,
                    "MISSING_ITEM_ID",
                    "السطر ${index + 1} غير مربوط بصنف",
                    lineIndex = index
                )
            }

            val effQty = InventoryRules.effectiveLineQuantity(line.quantity, line.bonus)
            if (effQty <= 0) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "ZERO_QTY",
                    "السطر ${index + 1} (${line.readName}) كميته الفعلية صفر",
                    lineIndex = index
                )
            }

            if (type != null && type.isOutgoing && line.expiryDate.isNullOrBlank()) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "OUTGOING_NO_EXPIRY",
                    "السطر ${index + 1} (${line.readName}) صادر بدون تاريخ انتهاء",
                    lineIndex = index
                )
            }

            if (context.pricingEnabled && line.unitPrice != null && line.itemCatalogPrice != null) {
                if (abs(line.unitPrice - line.itemCatalogPrice) > 0.009) {
                    warnings += ValidationIssue(
                        IssueSeverity.WARNING,
                        "PRICE_MISMATCH",
                        "سعر الفاتورة (${line.unitPrice}) يختلف عن سعر الصنف (${line.itemCatalogPrice}) في السطر ${index + 1}",
                        lineIndex = index
                    )
                }
            }

            for (w in line.ocrWarnings) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "OCR_DISCREPANCY",
                    "السطر ${index + 1}: $w",
                    lineIndex = index
                )
            }

            if (type != null && line.matchedItemId != null) {
                val delta = InventoryRules.balanceDeltaForDocument(type, effQty)
                val prev = deltaByItem[line.matchedItemId]
                deltaByItem[line.matchedItemId] = (line.currentItemBalance) to ((prev?.second ?: 0) + delta)
            }
        }

        for ((_, pair) in deltaByItem) {
            val (currentBalance, delta) = pair
            if (currentBalance + delta < 0) {
                warnings += ValidationIssue(
                    IssueSeverity.WARNING,
                    "NEGATIVE_BALANCE",
                    "الرصيد سيصبح سالباً (${currentBalance + delta}) بعد حفظ المستند"
                )
            }
        }

        return ValidationResult(errors = errors, warnings = warnings)
    }
}
