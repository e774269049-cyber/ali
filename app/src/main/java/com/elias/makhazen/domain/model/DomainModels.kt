package com.elias.makhazen.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DocumentType(val arabicLabel: String, val isOutgoing: Boolean, val requiresSection: Boolean, val requiresCustomer: Boolean) {
    SALE("بيع", true, true, true),
    COMPENSATION("تعويض", true, true, true),
    TRANSFER("مناقلة", true, false, false),
    RETURN("مرتجع", false, true, true)
}

@Serializable
enum class PaymentType(val arabicLabel: String) {
    CASH("نقدي"),
    CREDIT("آجل"),
    UNSPECIFIED("غير محدد")
}

@Serializable
enum class MovementType(val arabicLabel: String) {
    SALE("بيع"),
    COMPENSATION("تعويض"),
    TRANSFER_OUT("مناقلة صادرة"),
    RETURN_IN("مرتجع"),
    INCOMING("وارد من الإدارة"),
    STOCKTAKE_ADJUST("تسوية جرد"),
    IMPORT_ADD("استيراد (جمع)"),
    IMPORT_REPLACE("استيراد (استبدال)"),
    MANUAL_ADJUST("تعديل يدوي"),
    BATCH_RECONCILE("مطابقة دفعات"),
    REVERSAL("عكس مستند")
}

@Serializable
enum class ScanJobStatus(val arabicLabel: String) {
    PENDING("في الانتظار"),
    PROCESSING("قيد المعالجة"),
    READY("جاهز للمراجعة"),
    FAILED("فاشل")
}

@Serializable
enum class MatchStatus(val arabicLabel: String) {
    EXACT("تطابق تام"),
    FUZZY("تطابق تقريبي"),
    MANUAL("مطابقة يدوية"),
    NEW("صنف جديد"),
    AMBIGUOUS("غامض")
}

@Serializable
enum class StocktakeScope(val arabicLabel: String) {
    NON_EXPIRED("المخزون الصالح"),
    EXPIRED_ONLY("المنتهيات فقط"),
    ALL("الكل")
}

@Serializable
enum class StocktakeMode(val arabicLabel: String) {
    REGULAR("جرد عادي"),
    BATCHES("جرد بالدفعات"),
    COMPANY("جرد شركة"),
    CUSTOM_ITEMS("جرد أصناف محددة"),
    INIT("جرد التهيئة"),
    TEMPORARY("جرد مؤقت")
}

@Serializable
enum class StocktakeLineStatus(val arabicLabel: String) {
    UNCOUNTED("لم يُجرد"),
    MATCHED("مطابق"),
    SHORTAGE("ناقص"),
    SURPLUS("زائد")
}

@Serializable
enum class ImportSaveMode(val arabicLabel: String) {
    ADD("جمع الرصيد"),
    REPLACE("استبدال الرصيد"),
    DISTRIBUTE_ONLY("توزيع الدفعات فقط")
}

@Serializable
enum class BackupFrequency(val arabicLabel: String, val intervalDays: Long) {
    OFF("إيقاف", 0),
    DAILY("يومياً", 1),
    EVERY_3_DAYS("كل 3 أيام", 3),
    WEEKLY("أسبوعياً", 7)
}

@Serializable
enum class ThemePalette(val arabicLabel: String, val primaryHex: Long, val secondaryHex: Long, val tertiaryHex: Long) {
    WARM_BROWN("بني دافئ", 0xFF7B3F10, 0xFF2E6B4F, 0xFFB06D2D),
    PHARMA_GREEN("أخضر صيدلاني", 0xFF1B6B4D, 0xFF7B3F10, 0xFF3E7B8C),
    DEEP_NAVY("أزرق داكن", 0xFF1E4E79, 0xFF2E6B4F, 0xFF8C5A2B),
    TERRACOTTA("طيني دافئ", 0xFF964226, 0xFF3B6E5C, 0xFFC07D3E)
}

@Serializable
data class BatchInfo(
    val id: Long,
    val itemId: Long,
    val expiryDate: String,
    val quantity: Int,
    val isHidden: Boolean = false
)

@Serializable
data class BatchDeduction(
    val batchId: Long,
    val expiryDate: String,
    val quantity: Int
)

data class FefoResult(
    val deductions: List<BatchDeduction>,
    val totalDeducted: Int,
    val unallocated: Int
)

data class ExpiryDateInfo(
    val raw: String,
    val storedDate: String,
    val effectiveEndDate: String,
    val isMonthOnly: Boolean
)

data class MatchCandidate(
    val itemId: Long,
    val itemName: String,
    val sectionKey: String,
    val score: Double
)

data class MatchResult(
    val status: MatchStatus,
    val matchedItemId: Long? = null,
    val matchedSectionKey: String? = null,
    val candidates: List<MatchCandidate> = emptyList(),
    val confidence: Double = 0.0
)

enum class IssueSeverity { ERROR, WARNING }

data class ValidationIssue(
    val severity: IssueSeverity,
    val code: String,
    val messageAr: String,
    val lineIndex: Int? = null,
    val field: String? = null
)

data class ValidationResult(
    val errors: List<ValidationIssue>,
    val warnings: List<ValidationIssue>
) {
    val canSave: Boolean get() = errors.isEmpty()
    val canAutoSave: Boolean get() = errors.isEmpty() && warnings.isEmpty()
}

@Serializable
data class ExtractedLine(
    val name: String = "",
    val quantity: Int? = null,
    val bonus: Int? = null,
    val expiry: String? = null,
    val unitPrice: Double? = null,
    val yPosition: Double? = null
)

@Serializable
data class ExtractedDocument(
    val documentType: String? = null,
    val sectionName: String? = null,
    val documentNumber: String? = null,
    val date: String? = null,
    val customerCode: String? = null,
    val customerName: String? = null,
    val receivingBranch: String? = null,
    val paymentType: String? = null,
    val tempNoticeNumber: String? = null,
    val lines: List<ExtractedLine> = emptyList()
)

data class MergedLine(
    val readName: String,
    val quantity: Int,
    val bonus: Int,
    val expiry: String?,
    val unitPrice: Double?,
    val yPosition: Double?,
    val warnings: List<String> = emptyList()
)

data class MergedDocument(
    val documentType: DocumentType?,
    val rawSectionName: String?,
    val documentNumber: String?,
    val date: String?,
    val customerCode: String?,
    val customerName: String?,
    val receivingBranch: String?,
    val paymentType: PaymentType,
    val tempNoticeNumber: String?,
    val lines: List<MergedLine>,
    val extractionWarnings: List<String> = emptyList()
)

data class MissingInvoiceResult(
    val groupLabel: String,
    val type: DocumentType,
    val sectionKey: String,
    val paymentType: PaymentType,
    val minNumber: Long,
    val maxNumber: Long,
    val missingNumbers: List<Long>,
    val ignoredNumbers: Map<Long, String>
)

data class BatchIntegrityIssue(
    val itemId: Long,
    val itemName: String,
    val sectionKey: String,
    val itemBalance: Int,
    val batchSum: Int
)

data class BalanceIntegrityIssue(
    val itemId: Long,
    val itemName: String,
    val sectionKey: String,
    val currentBalance: Int,
    val movementSum: Int
)
