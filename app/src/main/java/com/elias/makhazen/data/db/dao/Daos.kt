package com.elias.makhazen.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.model.ScanJobStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SectionDao {
    @Query("SELECT * FROM sections ORDER BY sortOrder ASC, displayName ASC")
    fun observeAll(): Flow<List<SectionEntity>>

    @Query("SELECT * FROM sections ORDER BY sortOrder ASC, displayName ASC")
    suspend fun getAll(): List<SectionEntity>

    @Query("SELECT * FROM sections WHERE key = :key LIMIT 1")
    suspend fun getByKey(key: String): SectionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(section: SectionEntity)

    @Update
    suspend fun update(section: SectionEntity)

    @Query("UPDATE sections SET displayName = :displayName WHERE key = :key")
    suspend fun rename(key: String, displayName: String)

    @Query("DELETE FROM sections WHERE key = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY displayOrder ASC, name ASC")
    fun observeAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items ORDER BY displayOrder ASC, name ASC")
    suspend fun getAll(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ItemEntity?

    @Query("SELECT * FROM items WHERE sectionKey = :sectionKey AND normalizedName = :norm LIMIT 1")
    suspend fun findBySectionAndNorm(sectionKey: String, norm: String): ItemEntity?

    @Query("SELECT * FROM items WHERE barcode = :barcode LIMIT 1")
    suspend fun findByBarcode(barcode: String): ItemEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ItemEntity): Long

    @Update
    suspend fun update(item: ItemEntity)

    @Query("UPDATE items SET balance = :balance WHERE id = :itemId")
    suspend fun updateBalance(itemId: Long, balance: Int)

    @Query("UPDATE items SET isArchived = :archived WHERE id = :itemId")
    suspend fun setArchived(itemId: Long, archived: Boolean)

    @Query("UPDATE items SET companyName = :companyName WHERE id IN (:itemIds)")
    suspend fun updateCompanyBulk(itemIds: List<Long>, companyName: String?)

    @Query("UPDATE items SET companyName = :newName WHERE companyName = :oldName")
    suspend fun renameCompanyOnItems(oldName: String, newName: String)

    @Query("DELETE FROM items WHERE id = :itemId")
    suspend fun deleteById(itemId: Long)

    @Query("DELETE FROM items")
    suspend fun deleteAll()
}

@Dao
interface AliasDao {
    @Query("SELECT * FROM aliases")
    fun observeAll(): Flow<List<AliasEntity>>

    @Query("SELECT * FROM aliases")
    suspend fun getAll(): List<AliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alias: AliasEntity): Long

    @Query("UPDATE aliases SET itemId = :targetItemId WHERE itemId = :sourceItemId")
    suspend fun reassignItem(sourceItemId: Long, targetItemId: Long)

    @Query("DELETE FROM aliases WHERE itemId = :itemId")
    suspend fun deleteByItem(itemId: Long)

    @Query("DELETE FROM aliases")
    suspend fun deleteAll()
}

@Dao
interface BatchDao {
    @Query("SELECT * FROM item_batches ORDER BY expiryDate ASC, id ASC")
    fun observeAll(): Flow<List<ItemBatchEntity>>

    @Query("SELECT * FROM item_batches WHERE itemId = :itemId ORDER BY expiryDate ASC, id ASC")
    suspend fun getForItem(itemId: Long): List<ItemBatchEntity>

    @Query("SELECT * FROM item_batches")
    suspend fun getAll(): List<ItemBatchEntity>

    @Query("SELECT * FROM item_batches WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ItemBatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(batch: ItemBatchEntity): Long

    @Update
    suspend fun update(batch: ItemBatchEntity)

    @Query("UPDATE item_batches SET quantity = :qty WHERE id = :id")
    suspend fun updateQuantity(id: Long, qty: Int)

    @Query("UPDATE item_batches SET itemId = :targetItemId WHERE itemId = :sourceItemId")
    suspend fun reassignItem(sourceItemId: Long, targetItemId: Long)

    @Query("DELETE FROM item_batches WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM item_batches WHERE itemId = :itemId")
    suspend fun deleteByItem(itemId: Long)

    @Query("DELETE FROM item_batches")
    suspend fun deleteAll()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY date DESC, createdAt DESC, id DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY date DESC, createdAt DESC, id DESC")
    suspend fun getAll(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DocumentEntity?

    @Query("SELECT * FROM document_lines ORDER BY id ASC")
    fun observeAllLines(): Flow<List<DocumentLineEntity>>

    @Query("SELECT * FROM document_lines")
    suspend fun getAllLines(): List<DocumentLineEntity>

    @Query("SELECT * FROM document_lines WHERE documentId = :docId ORDER BY id ASC")
    suspend fun getLinesForDocument(docId: Long): List<DocumentLineEntity>

    @Query(
        "SELECT COUNT(*) FROM documents WHERE sectionKey = :sectionKey AND type = :type AND number = :number AND paymentType = :paymentType AND id != :excludeId"
    )
    suspend fun countDuplicate(
        sectionKey: String,
        type: DocumentType,
        number: String,
        paymentType: PaymentType,
        excludeId: Long = 0
    ): Int

    @Query("SELECT COUNT(*) FROM documents WHERE type = :type AND number = :number AND id != :excludeId")
    suspend fun countDuplicateTransfer(type: DocumentType, number: String, excludeId: Long = 0): Int

    @Query("SELECT COUNT(*) FROM documents WHERE type = :type AND tempNoticeNumber = :tempNotice AND tempNoticeNumber != '' AND id != :excludeId")
    suspend fun countDuplicateTempNotice(type: DocumentType, tempNotice: String, excludeId: Long = 0): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocument(doc: DocumentEntity): Long

    @Update
    suspend fun updateDocument(doc: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLines(lines: List<DocumentLineEntity>)

    @Query("DELETE FROM document_lines WHERE documentId = :docId")
    suspend fun deleteLinesForDocument(docId: Long)

    @Query("DELETE FROM documents WHERE id = :docId")
    suspend fun deleteDocumentById(docId: Long)

    @Query("UPDATE document_lines SET itemId = :targetItemId WHERE itemId = :sourceItemId")
    suspend fun reassignLinesItem(sourceItemId: Long, targetItemId: Long)
}

@Dao
interface MovementDao {
    @Query("SELECT * FROM stock_movements ORDER BY timestampMillis DESC, id DESC")
    fun observeAll(): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE itemId = :itemId ORDER BY timestampMillis DESC, id DESC")
    fun observeForItem(itemId: Long): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements")
    suspend fun getAll(): List<StockMovementEntity>

    @Insert
    suspend fun insert(movement: StockMovementEntity): Long

    @Query("DELETE FROM stock_movements WHERE documentId = :documentId")
    suspend fun deleteByDocumentId(documentId: Long)

    @Query("UPDATE stock_movements SET itemId = :targetItemId WHERE itemId = :sourceItemId")
    suspend fun reassignItem(sourceItemId: Long, targetItemId: Long)

    @Query("DELETE FROM stock_movements")
    suspend fun deleteAll()
}

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers ORDER BY name ASC")
    fun observeAll(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers ORDER BY name ASC")
    suspend fun getAll(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE code = :code AND code != '' LIMIT 1")
    suspend fun findByCode(code: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE normalizedName = :norm LIMIT 1")
    suspend fun findByNormName(norm: String): CustomerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(customer: CustomerEntity): Long

    @Update
    suspend fun update(customer: CustomerEntity)

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CompanyDao {
    @Query("SELECT * FROM companies ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<CompanyEntity>>

    @Query("SELECT * FROM companies ORDER BY sortOrder ASC, name ASC")
    suspend fun getAll(): List<CompanyEntity>

    @Query("SELECT * FROM companies WHERE normalizedName = :norm LIMIT 1")
    suspend fun findByNorm(norm: String): CompanyEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(company: CompanyEntity): Long

    @Update
    suspend fun update(company: CompanyEntity)

    @Query("DELETE FROM companies WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ImportRecordDao {
    @Query("SELECT * FROM import_records ORDER BY importedAt DESC")
    fun observeAll(): Flow<List<ImportRecordEntity>>

    @Query("SELECT * FROM import_records WHERE fileHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): ImportRecordEntity?

    @Insert
    suspend fun insert(record: ImportRecordEntity): Long
}

@Dao
interface StocktakeDao {
    @Query("SELECT * FROM stocktakes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<StocktakeEntity>>

    @Query("SELECT * FROM stocktakes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): StocktakeEntity?

    @Query("SELECT * FROM stocktake_lines WHERE stocktakeId = :stocktakeId ORDER BY id ASC")
    fun observeLines(stocktakeId: Long): Flow<List<StocktakeLineEntity>>

    @Query("SELECT * FROM stocktake_lines WHERE stocktakeId = :stocktakeId")
    suspend fun getLines(stocktakeId: Long): List<StocktakeLineEntity>

    @Query("SELECT * FROM stocktake_lines")
    suspend fun getAllLines(): List<StocktakeLineEntity>

    @Query("SELECT * FROM stocktake_batch_lines WHERE stocktakeId = :stocktakeId ORDER BY expiryDate ASC")
    fun observeBatchLines(stocktakeId: Long): Flow<List<StocktakeBatchLineEntity>>

    @Query("SELECT * FROM stocktake_batch_lines WHERE stocktakeId = :stocktakeId")
    suspend fun getBatchLines(stocktakeId: Long): List<StocktakeBatchLineEntity>

    @Insert
    suspend fun insertStocktake(stocktake: StocktakeEntity): Long

    @Update
    suspend fun updateStocktake(stocktake: StocktakeEntity)

    @Insert
    suspend fun insertLines(lines: List<StocktakeLineEntity>)

    @Insert
    suspend fun insertBatchLines(lines: List<StocktakeBatchLineEntity>)

    @Update
    suspend fun updateLine(line: StocktakeLineEntity)

    @Update
    suspend fun updateBatchLine(line: StocktakeBatchLineEntity)

    @Query("DELETE FROM stocktake_lines WHERE stocktakeId = :stocktakeId")
    suspend fun deleteLines(stocktakeId: Long)

    @Query("DELETE FROM stocktake_batch_lines WHERE stocktakeId = :stocktakeId")
    suspend fun deleteBatchLines(stocktakeId: Long)

    @Query("DELETE FROM stocktakes WHERE id = :stocktakeId")
    suspend fun deleteStocktake(stocktakeId: Long)
}

@Dao
interface ScanJobDao {
    @Query("SELECT * FROM scan_jobs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ScanJobEntity>>

    @Query("SELECT * FROM scan_jobs")
    suspend fun getAll(): List<ScanJobEntity>

    @Query("SELECT * FROM scan_jobs WHERE status = :status")
    suspend fun getByStatus(status: ScanJobStatus): List<ScanJobEntity>

    @Query("SELECT * FROM scan_jobs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScanJobEntity?

    @Insert
    suspend fun insert(job: ScanJobEntity): Long

    @Update
    suspend fun update(job: ScanJobEntity)

    @Query("UPDATE scan_jobs SET status = :toStatus, errorMessage = :errorMessage, updatedAt = :now WHERE status = :fromStatus")
    suspend fun transitionStatus(fromStatus: ScanJobStatus, toStatus: ScanJobStatus, errorMessage: String?, now: Long)

    @Query("DELETE FROM scan_jobs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AuditAndNotesDao {
    @Query("SELECT * FROM audit_log ORDER BY timestampMillis DESC, id DESC")
    fun observeAuditLog(): Flow<List<AuditLogEntity>>

    @Insert
    suspend fun insertAudit(entry: AuditLogEntity): Long

    @Query("SELECT * FROM user_notes ORDER BY updatedAt DESC")
    fun observeNotes(): Flow<List<UserNoteEntity>>

    @Insert
    suspend fun insertNote(note: UserNoteEntity): Long

    @Update
    suspend fun updateNote(note: UserNoteEntity)

    @Query("DELETE FROM user_notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("SELECT * FROM cancelled_numbers ORDER BY createdAt DESC")
    fun observeCancelledNumbers(): Flow<List<CancelledNumberEntity>>

    @Query("SELECT * FROM cancelled_numbers")
    suspend fun getAllCancelledNumbers(): List<CancelledNumberEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCancelledNumber(entry: CancelledNumberEntity): Long

    @Query("DELETE FROM cancelled_numbers WHERE id = :id")
    suspend fun deleteCancelledNumber(id: Long)
}

@Dao
interface IncomingDao {
    @Query("SELECT * FROM incoming_entries ORDER BY date DESC, createdAt DESC")
    fun observeEntries(): Flow<List<IncomingEntryEntity>>

    @Query("SELECT * FROM incoming_lines WHERE entryId = :entryId ORDER BY id ASC")
    fun observeLines(entryId: Long): Flow<List<IncomingLineEntity>>

    @Query("SELECT * FROM incoming_lines WHERE entryId = :entryId")
    suspend fun getLines(entryId: Long): List<IncomingLineEntity>

    @Query("SELECT * FROM incoming_entries WHERE id = :entryId LIMIT 1")
    suspend fun getEntry(entryId: Long): IncomingEntryEntity?

    @Insert
    suspend fun insertEntry(entry: IncomingEntryEntity): Long

    @Insert
    suspend fun insertLines(lines: List<IncomingLineEntity>)

    @Update
    suspend fun updateLine(line: IncomingLineEntity)

    @Query("DELETE FROM incoming_lines WHERE id = :lineId")
    suspend fun deleteLine(lineId: Long)

    @Query("DELETE FROM incoming_lines WHERE entryId = :entryId")
    suspend fun deleteLinesByEntry(entryId: Long)

    @Query("DELETE FROM incoming_entries WHERE id = :entryId")
    suspend fun deleteEntry(entryId: Long)
}

@Dao
interface UndoSnapshotDao {
    @Query("SELECT * FROM undo_snapshots ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<UndoSnapshotEntity>>

    @Query("SELECT * FROM undo_snapshots ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getLatest(): UndoSnapshotEntity?

    @Query("SELECT * FROM undo_snapshots ORDER BY createdAt DESC, id DESC")
    suspend fun getAll(): List<UndoSnapshotEntity>

    @Insert
    suspend fun insert(snapshot: UndoSnapshotEntity): Long

    @Query("DELETE FROM undo_snapshots WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM undo_snapshots WHERE id NOT IN (SELECT id FROM undo_snapshots ORDER BY createdAt DESC, id DESC LIMIT 3)")
    suspend fun trimToLastThree()
}
