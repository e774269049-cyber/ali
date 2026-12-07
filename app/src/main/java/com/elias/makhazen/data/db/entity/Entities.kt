package com.elias.makhazen.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.MovementType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.model.ScanJobStatus
import com.elias.makhazen.domain.model.StocktakeMode
import com.elias.makhazen.domain.model.StocktakeScope
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "sections",
    indices = [Index(value = ["sortOrder"])]
)
data class SectionEntity(
    @PrimaryKey val key: String,
    val displayName: String,
    val sortOrder: Int
)

@Serializable
@Entity(
    tableName = "items",
    indices = [
        Index(value = ["sectionKey", "normalizedName"], unique = true),
        Index(value = ["barcode"], unique = true),
        Index(value = ["companyName"])
    ]
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sectionKey: String,
    val name: String,
    val normalizedName: String,
    val balance: Int = 0,
    val displayOrder: Int = 0,
    val isArchived: Boolean = false,
    val companyName: String? = null,
    val price: Double? = null,
    val barcode: String? = null
)

@Serializable
@Entity(
    tableName = "aliases",
    indices = [
        Index(value = ["sectionKey", "normalizedAlias"], unique = true),
        Index(value = ["itemId"])
    ]
)
data class AliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sectionKey: String,
    val aliasName: String,
    val normalizedAlias: String,
    val itemId: Long
)

@Serializable
@Entity(
    tableName = "item_batches",
    indices = [Index(value = ["itemId", "expiryDate"])]
)
data class ItemBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val expiryDate: String,
    val quantity: Int,
    val isHidden: Boolean = false
)

@Serializable
@Entity(
    tableName = "documents",
    indices = [
        Index(value = ["sectionKey", "type", "number", "paymentType"], unique = true),
        Index(value = ["date"]),
        Index(value = ["customerCode"])
    ]
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: DocumentType,
    val sectionKey: String, // "" for TRANSFER so UNIQUE index works reliably in SQLite
    val number: String,
    val date: String,
    val customerCode: String = "",
    val customerName: String = "",
    val receivingBranch: String = "",
    val imagePaths: String = "", // pipe-separated relative paths
    val createdAt: Long = System.currentTimeMillis(),
    val paymentType: PaymentType = PaymentType.UNSPECIFIED,
    val tempNoticeNumber: String = ""
)

@Serializable
@Entity(
    tableName = "document_lines",
    indices = [Index(value = ["documentId"]), Index(value = ["itemId"])]
)
data class DocumentLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val readName: String,
    val itemId: Long,
    val sectionKey: String,
    val quantity: Int,
    val bonus: Int = 0,
    val expiryDate: String? = null,
    val batchDeductionsJson: String = "[]",
    val unitPrice: Double? = null
)

@Serializable
@Entity(
    tableName = "stock_movements",
    indices = [Index(value = ["itemId", "timestampMillis"]), Index(value = ["documentId"])]
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val movementType: MovementType,
    val delta: Int,
    val documentId: Long? = null,
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val unitPriceAtMovement: Double? = null
)

@Serializable
@Entity(
    tableName = "customers",
    indices = [Index(value = ["code"]), Index(value = ["normalizedName"])]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String = "",
    val name: String,
    val normalizedName: String,
    val phone: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "import_records",
    indices = [Index(value = ["fileHash"])]
)
data class ImportRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val fileHash: String,
    val importType: String,
    val itemCount: Int,
    val importedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "companies",
    indices = [Index(value = ["normalizedName"], unique = true)]
)
data class CompanyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val normalizedName: String,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0
)

@Serializable
@Entity(tableName = "stocktakes")
data class StocktakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val mode: StocktakeMode,
    val scope: StocktakeScope,
    val sectionKey: String? = null,
    val companyName: String? = null,
    val includeExpired: Boolean = false,
    val hideZeroBalance: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val settledAt: Long? = null,
    val isSettled: Boolean = false
)

@Serializable
@Entity(
    tableName = "stocktake_lines",
    indices = [Index(value = ["stocktakeId"]), Index(value = ["itemId"])]
)
data class StocktakeLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stocktakeId: Long,
    val itemId: Long,
    val itemName: String,
    val sectionKey: String,
    val systemQtyAtCount: Int,
    val countedQty: Int? = null,
    val isCounted: Boolean = false,
    val countedAt: Long? = null
)

@Serializable
@Entity(
    tableName = "stocktake_batch_lines",
    indices = [Index(value = ["stocktakeId"]), Index(value = ["itemId"])]
)
data class StocktakeBatchLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stocktakeId: Long,
    val itemId: Long,
    val batchId: Long,
    val expiryDate: String,
    val systemQtyAtCount: Int,
    val countedQty: Int? = null,
    val isCounted: Boolean = false
)

@Serializable
@Entity(tableName = "scan_jobs")
data class ScanJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val imagePaths: String, // pipe-separated
    val status: ScanJobStatus = ScanJobStatus.PENDING,
    val errorMessage: String? = null,
    val extractedPass1Json: String? = null,
    val extractedPass2Json: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "audit_log", indices = [Index(value = ["timestampMillis"])])
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val details: String,
    val entityType: String = "",
    val entityId: Long? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "cancelled_numbers",
    indices = [Index(value = ["type", "sectionKey", "paymentType", "number"], unique = true)]
)
data class CancelledNumberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: DocumentType,
    val sectionKey: String,
    val paymentType: PaymentType,
    val number: Long,
    val reason: String,
    val noteId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "user_notes")
data class UserNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val linkedItemId: Long? = null,
    val linkedDocumentId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "incoming_entries")
data class IncomingEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryNumber: String,
    val date: String,
    val sourceNote: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "incoming_lines",
    indices = [Index(value = ["entryId"]), Index(value = ["itemId"])]
)
data class IncomingLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val itemId: Long,
    val itemName: String,
    val sectionKey: String,
    val quantity: Int,
    val expiryDate: String? = null
)

@Entity(tableName = "undo_snapshots")
data class UndoSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val payloadJson: String,
    val createdAt: Long = System.currentTimeMillis()
)
