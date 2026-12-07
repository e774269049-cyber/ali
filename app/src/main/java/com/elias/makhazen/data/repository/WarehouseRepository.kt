package com.elias.makhazen.data.repository

import androidx.room.withTransaction
import com.elias.makhazen.data.db.AppDatabase
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.stocktake.StocktakeCalculator
import com.elias.makhazen.domain.text.ArabicNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID

class WarehouseRepository(private val db: AppDatabase) {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    // Shared hot flows so screens never flicker with empty state
    val sectionsFlow: StateFlow<List<SectionEntity>> = db.sectionDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val itemsFlow: StateFlow<List<ItemEntity>> = db.itemDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val batchesFlow: StateFlow<List<ItemBatchEntity>> = db.batchDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val aliasesFlow: StateFlow<List<AliasEntity>> = db.aliasDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val documentsFlow: StateFlow<List<DocumentEntity>> = db.documentDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val documentLinesFlow: StateFlow<List<DocumentLineEntity>> = db.documentDao().observeAllLines()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val movementsFlow: StateFlow<List<StockMovementEntity>> = db.movementDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val customersFlow: StateFlow<List<CustomerEntity>> = db.customerDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val companiesFlow: StateFlow<List<CompanyEntity>> = db.companyDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val stocktakesFlow: StateFlow<List<StocktakeEntity>> = db.stocktakeDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val scanJobsFlow: StateFlow<List<ScanJobEntity>> = db.scanJobDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val auditLogFlow: StateFlow<List<AuditLogEntity>> = db.auditAndNotesDao().observeAuditLog()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val notesFlow: StateFlow<List<UserNoteEntity>> = db.auditAndNotesDao().observeNotes()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val cancelledNumbersFlow: StateFlow<List<CancelledNumberEntity>> = db.auditAndNotesDao().observeCancelledNumbers()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val incomingEntriesFlow: StateFlow<List<IncomingEntryEntity>> = db.incomingDao().observeEntries()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    val undoSnapshotsFlow: StateFlow<List<UndoSnapshotEntity>> = db.undoSnapshotDao().observeAll()
        .stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    fun observeItemMovements(itemId: Long): Flow<List<StockMovementEntity>> =
        db.movementDao().observeForItem(itemId)

    fun observeStocktakeLines(stocktakeId: Long): Flow<List<StocktakeLineEntity>> =
        db.stocktakeDao().observeLines(stocktakeId)

    fun observeStocktakeBatchLines(stocktakeId: Long): Flow<List<StocktakeBatchLineEntity>> =
        db.stocktakeDao().observeBatchLines(stocktakeId)

    fun observeIncomingLines(entryId: Long): Flow<List<IncomingLineEntity>> =
        db.incomingDao().observeLines(entryId)

    suspend fun getDocumentLines(documentId: Long): List<DocumentLineEntity> =
        db.documentDao().getLinesForDocument(documentId)

    // --- Sections ---
    suspend fun addSection(displayName: String): SectionEntity = db.withTransaction {
        val clean = displayName.trim()
        require(clean.isNotEmpty()) { "اسم القسم لا يمكن أن يكون فارغاً" }
        val existing = db.sectionDao().getAll()
        val key = "sec_${UUID.randomUUID().toString().take(8)}"
        val entity = SectionEntity(
            key = key,
            displayName = clean,
            sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        )
        db.sectionDao().insert(entity)
        logAuditInternal("إضافة قسم", "تمت إضافة القسم: $clean", "section", null)
        entity
    }

    suspend fun renameSection(key: String, newDisplayName: String) = db.withTransaction {
        val clean = newDisplayName.trim()
        require(clean.isNotEmpty()) { "اسم القسم لا يمكن أن يكون فارغاً" }
        db.sectionDao().rename(key, clean)
        logAuditInternal("إعادة تسمية قسم", "تم تعديل اسم القسم ($key) إلى $clean", "section", null)
    }

    suspend fun reorderSections(keysInOrder: List<String>) = db.withTransaction {
        val all = db.sectionDao().getAll().associateBy { it.key }
        keysInOrder.forEachIndexed { idx, k ->
            all[k]?.let { db.sectionDao().update(it.copy(sortOrder = idx)) }
        }
    }

    suspend fun deleteSection(key: String) = db.withTransaction {
        val hasItems = db.itemDao().getAll().any { it.sectionKey == key }
        require(!hasItems) { "لا يمكن حذف قسم يحتوي على أصناف" }
        db.sectionDao().deleteByKey(key)
        logAuditInternal("حذف قسم", "تم حذف القسم $key", "section", null)
    }

    // --- Items & Batches & Aliases ---
    suspend fun createOrGetItem(
        sectionKey: String,
        name: String,
        initialBalance: Int = 0,
        companyName: String? = null,
        price: Double? = null,
        barcode: String? = null,
        expiryDate: String? = null
    ): Long = db.withTransaction {
        val cleanName = name.trim()
        val norm = ArabicNormalizer.normalizeArabic(cleanName)
        require(norm.isNotEmpty()) { "اسم الصنف غير صالح" }
        val existing = db.itemDao().findBySectionAndNorm(sectionKey, norm)
        if (existing != null) return@withTransaction existing.id

        val cleanBarcode = barcode?.trim()?.ifEmpty { null }
        if (cleanBarcode != null) {
            val dupBarcode = db.itemDao().findByBarcode(cleanBarcode)
            require(dupBarcode == null) { "الباركود مستخدم لصنف آخر (${dupBarcode?.name})" }
        }
        val cleanCompany = companyName?.trim()?.ifEmpty { null }
        if (cleanCompany != null) ensureCompanyInternal(cleanCompany)

        val itemId = db.itemDao().insert(
            ItemEntity(
                sectionKey = sectionKey,
                name = cleanName,
                normalizedName = norm,
                balance = initialBalance,
                companyName = cleanCompany,
                price = price,
                barcode = cleanBarcode
            )
        )
        if (initialBalance != 0) {
            if (!expiryDate.isNullOrBlank()) {
                val parsed = ExpiryDateParser.parseExpiry(expiryDate)?.storedDate ?: expiryDate
                db.batchDao().insert(ItemBatchEntity(itemId = itemId, expiryDate = parsed, quantity = initialBalance))
            }
            db.movementDao().insert(
                StockMovementEntity(
                    itemId = itemId,
                    movementType = MovementType.MANUAL_ADJUST,
                    delta = initialBalance,
                    note = "رصيد ابتدائي عند إضافة الصنف",
                    unitPriceAtMovement = price
                )
            )
        }
        logAuditInternal("إضافة صنف", "تمت إضافة الصنف: $cleanName", "item", itemId)
        itemId
    }

    suspend fun updateItemDetails(
        itemId: Long,
        name: String,
        companyName: String?,
        price: Double?,
        barcode: String?,
        archived: Boolean
    ) = db.withTransaction {
        val current = db.itemDao().getById(itemId) ?: return@withTransaction
        val cleanName = name.trim()
        val norm = ArabicNormalizer.normalizeArabic(cleanName)
        val cleanBarcode = barcode?.trim()?.ifEmpty { null }
        if (cleanBarcode != null) {
            val dup = db.itemDao().findByBarcode(cleanBarcode)
            require(dup == null || dup.id == itemId) { "الباركود مستخدم لصنف آخر" }
        }
        val cleanCompany = companyName?.trim()?.ifEmpty { null }
        if (cleanCompany != null) ensureCompanyInternal(cleanCompany)
        db.itemDao().update(
            current.copy(
                name = cleanName,
                normalizedName = norm,
                companyName = cleanCompany,
                price = price,
                barcode = cleanBarcode,
                isArchived = archived
            )
        )
        logAuditInternal("تعديل صنف", "تم تعديل بيانات $cleanName", "item", itemId)
    }

    suspend fun adjustItemBalanceManually(itemId: Long, newBalance: Int, reason: String) = db.withTransaction {
        val current = db.itemDao().getById(itemId) ?: return@withTransaction
        val delta = newBalance - current.balance
        if (delta == 0) return@withTransaction
        db.itemDao().updateBalance(itemId, newBalance)
        db.movementDao().insert(
            StockMovementEntity(
                itemId = itemId,
                movementType = MovementType.MANUAL_ADJUST,
                delta = delta,
                note = reason.ifBlank { "تعديل يدوي للرصيد" },
                unitPriceAtMovement = current.price
            )
        )
        logAuditInternal("تعديل رصيد يدوي", "${current.name}: ${current.balance} -> $newBalance ($reason)", "item", itemId)
    }

    suspend fun saveAlias(sectionKey: String, aliasName: String, itemId: Long) = db.withTransaction {
        val norm = ArabicNormalizer.normalizeArabic(aliasName)
        if (norm.isEmpty()) return@withTransaction
        db.aliasDao().insert(
            AliasEntity(
                sectionKey = sectionKey,
                aliasName = aliasName.trim(),
                normalizedAlias = norm,
                itemId = itemId
            )
        )
    }

    suspend fun mergeItems(sourceItemId: Long, targetItemId: Long) = db.withTransaction {
        require(sourceItemId != targetItemId) { "لا يمكن دمج الصنف مع نفسه" }
        val source = db.itemDao().getById(sourceItemId) ?: return@withTransaction
        val target = db.itemDao().getById(targetItemId) ?: return@withTransaction
        val newBalance = target.balance + source.balance

        db.itemDao().updateBalance(target.id, newBalance)
        db.batchDao().reassignItem(source.id, target.id)
        db.documentDao().reassignLinesItem(source.id, target.id)
        db.movementDao().reassignItem(source.id, target.id)
        db.aliasDao().reassignItem(source.id, target.id)
        // Save old name as alias on target
        if (source.normalizedName != target.normalizedName) {
            db.aliasDao().insert(
                AliasEntity(
                    sectionKey = target.sectionKey,
                    aliasName = source.name,
                    normalizedAlias = source.normalizedName,
                    itemId = target.id
                )
            )
        }
        db.itemDao().deleteById(source.id)
        logAuditInternal("دمج صنفين", "تم دمج (${source.name}) في (${target.name})", "item", target.id)
    }

    suspend fun upsertBatch(itemId: Long, batchId: Long?, expiryDate: String, quantity: Int, isHidden: Boolean) =
        db.withTransaction {
            val parsed = ExpiryDateParser.parseExpiry(expiryDate)?.storedDate ?: expiryDate.trim()
            if (batchId != null && batchId > 0) {
                val existing = db.batchDao().getById(batchId) ?: return@withTransaction
                db.batchDao().update(existing.copy(expiryDate = parsed, quantity = quantity, isHidden = isHidden))
            } else {
                db.batchDao().insert(
                    ItemBatchEntity(itemId = itemId, expiryDate = parsed, quantity = quantity, isHidden = isHidden)
                )
            }
            logAuditInternal("تعديل دفعة", "صنف #$itemId - تاريخ $parsed - كمية $quantity", "batch", itemId)
        }

    suspend fun deleteBatch(batchId: Long) = db.withTransaction {
        db.batchDao().deleteById(batchId)
    }

    suspend fun reconcileBatchesToBalance(itemId: Long) = db.withTransaction {
        val item = db.itemDao().getById(itemId) ?: return@withTransaction
        val batches = db.batchDao().getForItem(itemId)
        val batchSum = batches.sumOf { it.quantity }
        val diff = item.balance - batchSum
        if (diff == 0) return@withTransaction
        if (batches.isEmpty()) {
            if (item.balance > 0) {
                db.batchDao().insert(
                    ItemBatchEntity(
                        itemId = itemId,
                        expiryDate = LocalDate.now().plusYears(1).toString().substring(0, 7),
                        quantity = item.balance
                    )
                )
            }
        } else {
            val target = batches.last()
            val newQty = (target.quantity + diff).coerceAtLeast(0)
            db.batchDao().updateQuantity(target.id, newQty)
        }
        logAuditInternal("مطابقة الدفعات", "تمت مطابقة دفعات ${item.name} لتساوي الرصيد ${item.balance}", "item", itemId)
    }

    suspend fun repairBalanceFromMovements(itemId: Long) = db.withTransaction {
        val item = db.itemDao().getById(itemId) ?: return@withTransaction
        val sum = db.movementDao().getAll().filter { it.itemId == itemId }.sumOf { it.delta }
        db.itemDao().updateBalance(itemId, sum)
        logAuditInternal("إصلاح سلامة الرصيد", "${item.name}: ${item.balance} -> $sum", "item", itemId)
    }

    // --- Documents (Save, Update, Delete with exact FEFO deduction & restoration) ---
    data class DocumentLineInput(
        val readName: String,
        val itemId: Long,
        val sectionKey: String,
        val quantity: Int,
        val bonus: Int,
        val expiryDate: String?,
        val unitPrice: Double?
    )

    suspend fun saveOrUpdateDocument(
        existingDocId: Long = 0,
        type: DocumentType,
        sectionKey: String,
        number: String,
        date: String,
        customerCode: String,
        customerName: String,
        receivingBranch: String,
        imagePaths: String,
        paymentType: PaymentType,
        tempNoticeNumber: String,
        lines: List<DocumentLineInput>,
        today: LocalDate = LocalDate.now()
    ): Long = db.withTransaction {
        val effectiveSection = if (type == DocumentType.TRANSFER) "" else sectionKey
        val effectivePayment = if (type == DocumentType.TRANSFER) PaymentType.UNSPECIFIED else paymentType

        // Duplicate checks inside transaction
        val dupCount = if (type == DocumentType.TRANSFER) {
            db.documentDao().countDuplicateTransfer(type, number.trim(), existingDocId)
        } else {
            db.documentDao().countDuplicate(effectiveSection, type, number.trim(), effectivePayment, existingDocId)
        }
        require(dupCount == 0) { "رقم المستند (${number.trim()}) مكرر مسبقاً" }

        // If updating an existing document, first reverse its previous effect cleanly!
        if (existingDocId > 0) {
            reverseDocumentEffectInternal(existingDocId)
            db.documentDao().deleteLinesForDocument(existingDocId)
            db.movementDao().deleteByDocumentId(existingDocId)
        }

        val docEntity = DocumentEntity(
            id = existingDocId,
            type = type,
            sectionKey = effectiveSection,
            number = number.trim(),
            date = date.trim(),
            customerCode = if (type == DocumentType.TRANSFER) "" else customerCode.trim(),
            customerName = if (type == DocumentType.TRANSFER) "" else customerName.trim(),
            receivingBranch = if (type == DocumentType.TRANSFER) receivingBranch.trim() else "",
            imagePaths = imagePaths,
            paymentType = effectivePayment,
            tempNoticeNumber = if (type == DocumentType.RETURN) tempNoticeNumber.trim() else ""
        )

        val docId = if (existingDocId > 0) {
            db.documentDao().updateDocument(docEntity)
            existingDocId
        } else {
            db.documentDao().insertDocument(docEntity)
        }

        // Upsert customer if non-transfer and has name or code
        if (type != DocumentType.TRANSFER && (customerName.isNotBlank() || customerCode.isNotBlank())) {
            upsertCustomerInternal(customerCode.trim(), customerName.trim())
        }

        // Apply each line to item balance + FEFO batches + movements
        val savedLines = mutableListOf<DocumentLineEntity>()
        val movementType = when (type) {
            DocumentType.SALE -> MovementType.SALE
            DocumentType.COMPENSATION -> MovementType.COMPENSATION
            DocumentType.TRANSFER -> MovementType.TRANSFER_OUT
            DocumentType.RETURN -> MovementType.RETURN_IN
        }

        for (line in lines) {
            val item = db.itemDao().getById(line.itemId)
                ?: throw IllegalStateException("الصنف غير موجود (#${line.itemId})")
            val effQty = InventoryRules.effectiveLineQuantity(line.quantity, line.bonus)
            val delta = InventoryRules.balanceDeltaForDocument(type, effQty)
            val newBalance = item.balance + delta
            db.itemDao().updateBalance(item.id, newBalance)

            val deductions: List<BatchDeduction> = if (effQty > 0) {
                if (type.isOutgoing) {
                    val batches = db.batchDao().getForItem(item.id).map {
                        BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden)
                    }
                    val fefo = InventoryRules.deductFefo(
                        batches = batches,
                        requestedQty = effQty,
                        today = today,
                        preferredExpiryDate = line.expiryDate
                    )
                    for (d in fefo.deductions) {
                        val b = db.batchDao().getById(d.batchId)
                        if (b != null) {
                            db.batchDao().updateQuantity(b.id, (b.quantity - d.quantity).coerceAtLeast(0))
                        }
                    }
                    fefo.deductions
                } else {
                    // RETURN: add to matching expiry batch or create one
                    val exp = ExpiryDateParser.parseExpiry(line.expiryDate)?.storedDate
                        ?: today.plusYears(1).toString().substring(0, 7)
                    val existingBatch = db.batchDao().getForItem(item.id).firstOrNull { it.expiryDate == exp }
                    val batchId = if (existingBatch != null) {
                        db.batchDao().updateQuantity(existingBatch.id, existingBatch.quantity + effQty)
                        existingBatch.id
                    } else {
                        db.batchDao().insert(ItemBatchEntity(itemId = item.id, expiryDate = exp, quantity = effQty))
                    }
                    listOf(BatchDeduction(batchId, exp, effQty))
                }
            } else emptyList()

            val recordedPrice = line.unitPrice ?: item.price
            db.movementDao().insert(
                StockMovementEntity(
                    itemId = item.id,
                    movementType = movementType,
                    delta = delta,
                    documentId = docId,
                    note = "${type.arabicLabel} #${docEntity.number}",
                    unitPriceAtMovement = recordedPrice
                )
            )

            savedLines += DocumentLineEntity(
                documentId = docId,
                readName = line.readName.ifBlank { item.name },
                itemId = item.id,
                sectionKey = line.sectionKey.ifBlank { item.sectionKey },
                quantity = line.quantity.coerceAtLeast(0),
                bonus = line.bonus.coerceAtLeast(0),
                expiryDate = line.expiryDate?.let { ExpiryDateParser.parseExpiry(it)?.storedDate ?: it },
                batchDeductionsJson = json.encodeToString(deductions),
                unitPrice = recordedPrice
            )
        }

        db.documentDao().insertLines(savedLines)
        logAuditInternal(
            action = if (existingDocId > 0) "تعديل مستند" else "حفظ مستند",
            details = "${type.arabicLabel} #${docEntity.number} (${savedLines.size} أسطر)",
            entityType = "document",
            entityId = docId
        )
        docId
    }

    suspend fun deleteDocument(docId: Long) = db.withTransaction {
        val doc = db.documentDao().getById(docId) ?: return@withTransaction
        reverseDocumentEffectInternal(docId)
        db.documentDao().deleteLinesForDocument(docId)
        db.movementDao().deleteByDocumentId(docId)
        db.documentDao().deleteDocumentById(docId)
        logAuditInternal("حذف مستند", "تم حذف ${doc.type.arabicLabel} #${doc.number} وعكس أثره بالكامل", "document", docId)
    }

    private suspend fun reverseDocumentEffectInternal(docId: Long) {
        val doc = db.documentDao().getById(docId) ?: return
        val lines = db.documentDao().getLinesForDocument(docId)
        for (line in lines) {
            val item = db.itemDao().getById(line.itemId) ?: continue
            val effQty = InventoryRules.effectiveLineQuantity(line.quantity, line.bonus)
            val originalDelta = InventoryRules.balanceDeltaForDocument(doc.type, effQty)
            // Reverse balance
            db.itemDao().updateBalance(item.id, item.balance - originalDelta)
            // Reverse exact batch deductions
            val deductions = runCatching {
                json.decodeFromString<List<BatchDeduction>>(line.batchDeductionsJson)
            }.getOrDefault(emptyList())
            for (d in deductions) {
                val batch = db.batchDao().getById(d.batchId)
                if (batch != null) {
                    val restored = if (doc.type.isOutgoing) {
                        batch.quantity + d.quantity
                    } else {
                        (batch.quantity - d.quantity).coerceAtLeast(0)
                    }
                    db.batchDao().updateQuantity(batch.id, restored)
                } else if (doc.type.isOutgoing && d.quantity > 0) {
                    db.batchDao().insert(
                        ItemBatchEntity(itemId = item.id, expiryDate = d.expiryDate, quantity = d.quantity)
                    )
                }
            }
        }
    }

    private suspend fun upsertCustomerInternal(code: String, name: String) {
        val normName = ArabicNormalizer.normalizeArabic(name)
        val byCode = if (code.isNotBlank()) db.customerDao().findByCode(code) else null
        if (byCode != null) {
            if (name.isNotBlank() && byCode.name != name) {
                db.customerDao().update(byCode.copy(name = name, normalizedName = normName))
            }
            return
        }
        if (normName.isNotBlank()) {
            val byName = db.customerDao().findByNormName(normName)
            if (byName != null) {
                if (code.isNotBlank() && byName.code.isBlank()) {
                    db.customerDao().update(byName.copy(code = code))
                }
                return
            }
            db.customerDao().insert(
                CustomerEntity(code = code, name = name, normalizedName = normName)
            )
        }
    }

    // --- Companies ---
    suspend fun ensureCompanyInternal(name: String) {
        val clean = name.trim()
        val norm = ArabicNormalizer.normalizeArabic(clean)
        if (norm.isEmpty()) return
        if (db.companyDao().findByNorm(norm) == null) {
            db.companyDao().insert(CompanyEntity(name = clean, normalizedName = norm))
        }
    }

    suspend fun addCompany(name: String) = db.withTransaction {
        ensureCompanyInternal(name)
        logAuditInternal("إضافة شركة", name.trim(), "company", null)
    }

    suspend fun renameCompany(companyId: Long, newName: String) = db.withTransaction {
        val all = db.companyDao().getAll()
        val target = all.firstOrNull { it.id == companyId } ?: return@withTransaction
        val clean = newName.trim()
        require(clean.isNotEmpty())
        db.companyDao().update(target.copy(name = clean, normalizedName = ArabicNormalizer.normalizeArabic(clean)))
        db.itemDao().renameCompanyOnItems(target.name, clean)
        logAuditInternal("تعديل شركة", "${target.name} -> $clean", "company", companyId)
    }

    suspend fun toggleCompanyArchive(companyId: Long, archived: Boolean) = db.withTransaction {
        val target = db.companyDao().getAll().firstOrNull { it.id == companyId } ?: return@withTransaction
        db.companyDao().update(target.copy(isArchived = archived))
    }

    suspend fun bulkMoveItemsToCompany(itemIds: List<Long>, targetCompany: String?) = db.withTransaction {
        if (itemIds.isEmpty()) return@withTransaction
        createUndoSnapshotInternal("نقل جماعي للشركة (${itemIds.size} صنف)")
        val clean = targetCompany?.trim()?.ifEmpty { null }
        if (clean != null) ensureCompanyInternal(clean)
        itemIds.chunked(500).forEach { chunk ->
            db.itemDao().updateCompanyBulk(chunk, clean)
        }
        logAuditInternal("نقل جماعي للشركة", "نقل ${itemIds.size} صنف إلى ${clean ?: "بدون شركة"}", "company", null)
    }

    // --- Stocktakes ---
    suspend fun createStocktakeSession(
        title: String,
        mode: StocktakeMode,
        scope: StocktakeScope,
        sectionKey: String?,
        companyName: String?,
        includeExpired: Boolean,
        hideZeroBalance: Boolean,
        customItemIds: List<Long> = emptyList(),
        carryOverFromSessionId: Long? = null,
        today: LocalDate = LocalDate.now()
    ): Long = db.withTransaction {
        val allItems = db.itemDao().getAll().filter { !it.isArchived }
        val allBatches = db.batchDao().getAll().groupBy { it.itemId }

        val selectedItems = when (mode) {
            StocktakeMode.CUSTOM_ITEMS -> {
                val idSet = customItemIds.take(900).toSet()
                allItems.filter { it.id in idSet }
            }
            StocktakeMode.COMPANY -> allItems.filter {
                companyName == null || it.companyName == companyName
            }
            else -> allItems.filter { item ->
                (sectionKey.isNullOrBlank() || item.sectionKey == sectionKey) &&
                    (companyName.isNullOrBlank() || item.companyName == companyName)
            }
        }.filter { item ->
            val batches = allBatches[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            val sysQty = StocktakeCalculator.systemQtyForScope(item.balance, batches, scope, today)
            if (hideZeroBalance && sysQty == 0) false else true
        }

        val carryMap = if (carryOverFromSessionId != null) {
            db.stocktakeDao().getLines(carryOverFromSessionId).filter { it.isCounted }.associateBy { it.itemId }
        } else emptyMap()

        val stocktakeId = db.stocktakeDao().insertStocktake(
            StocktakeEntity(
                title = title.ifBlank { mode.arabicLabel },
                mode = mode,
                scope = scope,
                sectionKey = sectionKey,
                companyName = companyName,
                includeExpired = includeExpired,
                hideZeroBalance = hideZeroBalance
            )
        )

        val lines = selectedItems.map { item ->
            val batches = allBatches[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            val sysQty = StocktakeCalculator.systemQtyForScope(item.balance, batches, scope, today)
            val prev = carryMap[item.id]
            StocktakeLineEntity(
                stocktakeId = stocktakeId,
                itemId = item.id,
                itemName = item.name,
                sectionKey = item.sectionKey,
                systemQtyAtCount = sysQty,
                countedQty = prev?.countedQty,
                isCounted = prev?.isCounted ?: false,
                countedAt = prev?.countedAt
            )
        }
        db.stocktakeDao().insertLines(lines)

        if (mode == StocktakeMode.BATCHES) {
            val batchLines = selectedItems.flatMap { item ->
                val batches = allBatches[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
                StocktakeCalculator.filterForBatchStocktake(batches, includeExpired, today).map { b ->
                    StocktakeBatchLineEntity(
                        stocktakeId = stocktakeId,
                        itemId = item.id,
                        batchId = b.id,
                        expiryDate = b.expiryDate,
                        systemQtyAtCount = b.quantity
                    )
                }
            }
            db.stocktakeDao().insertBatchLines(batchLines)
        }

        logAuditInternal("بدء جلسة جرد", "${title} (${lines.size} صنف)", "stocktake", stocktakeId)
        stocktakeId
    }

    suspend fun updateStocktakeCount(lineId: Long, countedQty: Int?) = db.withTransaction {
        val lines = db.stocktakeDao().getAllLines()
        val line = lines.firstOrNull { it.id == lineId } ?: return@withTransaction
        val item = db.itemDao().getById(line.itemId)
        val batches = db.batchDao().getForItem(line.itemId).map {
            BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden)
        }
        val session = db.stocktakeDao().getById(line.stocktakeId)
        val sysNow = if (item != null && session != null) {
            StocktakeCalculator.systemQtyForScope(item.balance, batches, session.scope)
        } else line.systemQtyAtCount

        db.stocktakeDao().updateLine(
            line.copy(
                systemQtyAtCount = if (!line.isCounted) sysNow else line.systemQtyAtCount,
                countedQty = countedQty,
                isCounted = countedQty != null,
                countedAt = if (countedQty != null) System.currentTimeMillis() else null
            )
        )
    }

    suspend fun updateStocktakeBatchCount(batchLineId: Long, countedQty: Int?, stocktakeId: Long) = db.withTransaction {
        val batchLines = db.stocktakeDao().getBatchLines(stocktakeId)
        val bl = batchLines.firstOrNull { it.id == batchLineId } ?: return@withTransaction
        db.stocktakeDao().updateBatchLine(bl.copy(countedQty = countedQty, isCounted = countedQty != null))
        // Sync parent item stocktake line sum
        val updatedItemBatchLines = db.stocktakeDao().getBatchLines(stocktakeId).filter { it.itemId == bl.itemId }
        val anyCounted = updatedItemBatchLines.any { it.isCounted }
        val totalCounted = if (anyCounted) updatedItemBatchLines.sumOf { it.countedQty ?: it.systemQtyAtCount } else null
        val parentLine = db.stocktakeDao().getLines(stocktakeId).firstOrNull { it.itemId == bl.itemId }
        if (parentLine != null) {
            db.stocktakeDao().updateLine(
                parentLine.copy(
                    countedQty = totalCounted,
                    isCounted = anyCounted,
                    countedAt = if (anyCounted) System.currentTimeMillis() else null
                )
            )
        }
    }

    suspend fun applyImportToStocktake(
        stocktakeId: Long,
        countsByItemId: Map<Long, Int>,
        markUnmentionedAsZero: Boolean
    ) = db.withTransaction {
        val lines = db.stocktakeDao().getLines(stocktakeId)
        val now = System.currentTimeMillis()
        for (line in lines) {
            val importedQty = countsByItemId[line.itemId]
            if (importedQty != null) {
                db.stocktakeDao().updateLine(line.copy(countedQty = importedQty, isCounted = true, countedAt = now))
            } else if (markUnmentionedAsZero && !line.isCounted) {
                db.stocktakeDao().updateLine(line.copy(countedQty = 0, isCounted = true, countedAt = now))
            }
        }
    }

    suspend fun settleStocktake(stocktakeId: Long) = db.withTransaction {
        val session = db.stocktakeDao().getById(stocktakeId) ?: return@withTransaction
        if (session.mode == StocktakeMode.TEMPORARY || session.isSettled) return@withTransaction
        createUndoSnapshotInternal("تسوية جرد: ${session.title}")

        val lines = db.stocktakeDao().getLines(stocktakeId).filter { it.isCounted && it.countedQty != null }
        for (line in lines) {
            val item = db.itemDao().getById(line.itemId) ?: continue
            val counted = line.countedQty ?: continue
            val diff = StocktakeCalculator.variance(counted, line.systemQtyAtCount)
            if (diff != 0) {
                val newBalance = StocktakeCalculator.settledBalance(item.balance, counted, line.systemQtyAtCount)
                db.itemDao().updateBalance(item.id, newBalance)
                db.movementDao().insert(
                    StockMovementEntity(
                        itemId = item.id,
                        movementType = MovementType.STOCKTAKE_ADJUST,
                        delta = diff,
                        note = "تسوية جرد (${session.title})",
                        unitPriceAtMovement = item.price
                    )
                )
            }
        }

        if (session.mode == StocktakeMode.BATCHES) {
            val batchLines = db.stocktakeDao().getBatchLines(stocktakeId).filter { it.isCounted && it.countedQty != null }
            for (bl in batchLines) {
                val batch = db.batchDao().getById(bl.batchId) ?: continue
                val diff = (bl.countedQty ?: continue) - bl.systemQtyAtCount
                if (diff != 0) {
                    db.batchDao().updateQuantity(batch.id, (batch.quantity + diff).coerceAtLeast(0))
                }
            }
        }

        db.stocktakeDao().updateStocktake(session.copy(isSettled = true, settledAt = System.currentTimeMillis()))
        logAuditInternal("تسوية جرد", "تم اعتماد وتسوية ${session.title} (${lines.size} صنف)", "stocktake", stocktakeId)
    }

    suspend fun deleteStocktake(stocktakeId: Long) = db.withTransaction {
        db.stocktakeDao().deleteBatchLines(stocktakeId)
        db.stocktakeDao().deleteLines(stocktakeId)
        db.stocktakeDao().deleteStocktake(stocktakeId)
    }

    // --- Incoming from HQ (الوارد من الإدارة) ---
    data class IncomingLineDraft(val itemId: Long, val itemName: String, val sectionKey: String, val quantity: Int, val expiryDate: String?)

    suspend fun saveIncomingEntry(entryNumber: String, date: String, sourceNote: String, lines: List<IncomingLineDraft>): Long =
        db.withTransaction {
            val entryId = db.incomingDao().insertEntry(
                IncomingEntryEntity(entryNumber = entryNumber.trim(), date = date.trim(), sourceNote = sourceNote.trim())
            )
            val saved = mutableListOf<IncomingLineEntity>()
            for (l in lines) {
                val item = db.itemDao().getById(l.itemId) ?: continue
                val qty = l.quantity.coerceAtLeast(0)
                if (qty > 0) {
                    db.itemDao().updateBalance(item.id, item.balance + qty)
                    val exp = ExpiryDateParser.parseExpiry(l.expiryDate)?.storedDate
                        ?: LocalDate.now().plusYears(1).toString().substring(0, 7)
                    val existingBatch = db.batchDao().getForItem(item.id).firstOrNull { it.expiryDate == exp }
                    if (existingBatch != null) {
                        db.batchDao().updateQuantity(existingBatch.id, existingBatch.quantity + qty)
                    } else {
                        db.batchDao().insert(ItemBatchEntity(itemId = item.id, expiryDate = exp, quantity = qty))
                    }
                    db.movementDao().insert(
                        StockMovementEntity(
                            itemId = item.id,
                            movementType = MovementType.INCOMING,
                            delta = qty,
                            note = "وارد إدارة #$entryNumber",
                            unitPriceAtMovement = item.price
                        )
                    )
                    saved += IncomingLineEntity(
                        entryId = entryId,
                        itemId = item.id,
                        itemName = item.name,
                        sectionKey = item.sectionKey,
                        quantity = qty,
                        expiryDate = exp
                    )
                }
            }
            db.incomingDao().insertLines(saved)
            logAuditInternal("تسجيل وارد من الإدارة", "وارد #$entryNumber (${saved.size} أصناف)", "incoming", entryId)
            entryId
        }

    suspend fun updateIncomingLine(lineId: Long, entryId: Long, newItemId: Long, newQty: Int, newExpiry: String?) =
        db.withTransaction {
            val oldLine = db.incomingDao().getLines(entryId).firstOrNull { it.id == lineId } ?: return@withTransaction
            val oldItem = db.itemDao().getById(oldLine.itemId)
            if (oldItem != null) {
                db.itemDao().updateBalance(oldItem.id, oldItem.balance - oldLine.quantity)
                oldLine.expiryDate?.let { exp ->
                    db.batchDao().getForItem(oldItem.id).firstOrNull { it.expiryDate == exp }?.let { b ->
                        db.batchDao().updateQuantity(b.id, (b.quantity - oldLine.quantity).coerceAtLeast(0))
                    }
                }
                db.movementDao().insert(
                    StockMovementEntity(
                        itemId = oldItem.id,
                        movementType = MovementType.INCOMING,
                        delta = -oldLine.quantity,
                        note = "تعديل سطر وارد #$entryId",
                        unitPriceAtMovement = oldItem.price
                    )
                )
            }
            val newItem = db.itemDao().getById(newItemId) ?: return@withTransaction
            val cleanQty = newQty.coerceAtLeast(0)
            val exp = ExpiryDateParser.parseExpiry(newExpiry)?.storedDate ?: oldLine.expiryDate ?: LocalDate.now().plusYears(1).toString().substring(0, 7)
            db.itemDao().updateBalance(newItem.id, newItem.balance + cleanQty)
            val existingBatch = db.batchDao().getForItem(newItem.id).firstOrNull { it.expiryDate == exp }
            if (existingBatch != null) {
                db.batchDao().updateQuantity(existingBatch.id, existingBatch.quantity + cleanQty)
            } else {
                db.batchDao().insert(ItemBatchEntity(itemId = newItem.id, expiryDate = exp, quantity = cleanQty))
            }
            db.movementDao().insert(
                StockMovementEntity(
                    itemId = newItem.id,
                    movementType = MovementType.INCOMING,
                    delta = cleanQty,
                    note = "تعديل سطر وارد #$entryId",
                    unitPriceAtMovement = newItem.price
                )
            )
            db.incomingDao().updateLine(
                oldLine.copy(
                    itemId = newItem.id,
                    itemName = newItem.name,
                    sectionKey = newItem.sectionKey,
                    quantity = cleanQty,
                    expiryDate = exp
                )
            )
            logAuditInternal("تعديل وارد الإدارة", "سطر #$lineId -> ${newItem.name} ($cleanQty)", "incoming", entryId)
        }

    // --- Stock Imports (with auto undo snapshot & file hash record) ---
    data class ImportItemRow(
        val sectionKey: String,
        val companyName: String?,
        val itemName: String,
        val quantity: Int,
        val expiryDate: String?
    )

    suspend fun findImportByHash(fileHash: String): ImportRecordEntity? = db.importRecordDao().findByHash(fileHash)

    suspend fun applyInventoryImport(
        fileName: String,
        fileHash: String,
        importType: String,
        rows: List<ImportItemRow>,
        mode: ImportSaveMode
    ) = db.withTransaction {
        createUndoSnapshotInternal("قبل استيراد: $fileName")

        for (row in rows) {
            val cleanName = row.itemName.trim()
            val norm = ArabicNormalizer.normalizeArabic(cleanName)
            if (norm.isEmpty()) continue
            val cleanCompany = row.companyName?.trim()?.ifEmpty { null }
            if (cleanCompany != null) ensureCompanyInternal(cleanCompany)

            val existing = db.itemDao().findBySectionAndNorm(row.sectionKey, norm)
            val itemId = if (existing != null) {
                val newBalance = when (mode) {
                    ImportSaveMode.ADD -> existing.balance + row.quantity
                    ImportSaveMode.REPLACE -> row.quantity
                    ImportSaveMode.DISTRIBUTE_ONLY -> existing.balance
                }
                if (cleanCompany != null && existing.companyName != cleanCompany) {
                    db.itemDao().update(existing.copy(balance = newBalance, companyName = cleanCompany))
                } else if (newBalance != existing.balance) {
                    db.itemDao().updateBalance(existing.id, newBalance)
                }
                val delta = newBalance - existing.balance
                if (delta != 0) {
                    db.movementDao().insert(
                        StockMovementEntity(
                            itemId = existing.id,
                            movementType = if (mode == ImportSaveMode.REPLACE) MovementType.IMPORT_REPLACE else MovementType.IMPORT_ADD,
                            delta = delta,
                            note = "استيراد ($fileName)",
                            unitPriceAtMovement = existing.price
                        )
                    )
                }
                existing.id
            } else {
                val initial = if (mode == ImportSaveMode.DISTRIBUTE_ONLY) 0 else row.quantity
                val id = db.itemDao().insert(
                    ItemEntity(
                        sectionKey = row.sectionKey,
                        name = cleanName,
                        normalizedName = norm,
                        balance = initial,
                        companyName = cleanCompany
                    )
                )
                if (initial != 0) {
                    db.movementDao().insert(
                        StockMovementEntity(
                            itemId = id,
                            movementType = MovementType.IMPORT_ADD,
                            delta = initial,
                            note = "استيراد جديد ($fileName)"
                        )
                    )
                }
                id
            }

            if (!row.expiryDate.isNullOrBlank() && row.quantity > 0) {
                val exp = ExpiryDateParser.parseExpiry(row.expiryDate)?.storedDate ?: row.expiryDate.trim()
                val existingBatch = db.batchDao().getForItem(itemId).firstOrNull { it.expiryDate == exp }
                if (existingBatch != null) {
                    val qty = if (mode == ImportSaveMode.REPLACE) row.quantity else existingBatch.quantity + row.quantity
                    db.batchDao().updateQuantity(existingBatch.id, qty)
                } else {
                    db.batchDao().insert(ItemBatchEntity(itemId = itemId, expiryDate = exp, quantity = row.quantity))
                }
            }
        }

        db.importRecordDao().insert(
            ImportRecordEntity(
                fileName = fileName,
                fileHash = fileHash,
                importType = importType,
                itemCount = rows.size
            )
        )
        logAuditInternal("استيراد مخزون", "$fileName (${rows.size} سطر - ${mode.arabicLabel})", "import", null)
    }

    // --- Scan Jobs Queue ---
    suspend fun enqueueScanJob(imagePaths: String): Long = db.withTransaction {
        db.scanJobDao().insert(ScanJobEntity(imagePaths = imagePaths, status = ScanJobStatus.PENDING))
    }

    suspend fun updateScanJob(job: ScanJobEntity) = db.withTransaction {
        db.scanJobDao().update(job.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteScanJob(jobId: Long) = db.withTransaction {
        db.scanJobDao().deleteById(jobId)
    }

    suspend fun recoverInterruptedScanJobs() = db.withTransaction {
        db.scanJobDao().transitionStatus(
            fromStatus = ScanJobStatus.PROCESSING,
            toStatus = ScanJobStatus.FAILED,
            errorMessage = "انقطعت القراءة السابقة — اضغط إعادة المحاولة",
            now = System.currentTimeMillis()
        )
    }

    // --- Notes, Cancelled Numbers, Clear Balances ---
    suspend fun saveNote(id: Long = 0, title: String, body: String, linkedItemId: Long? = null, linkedDocumentId: Long? = null): Long =
        db.withTransaction {
            val now = System.currentTimeMillis()
            if (id > 0) {
                val entity = UserNoteEntity(id = id, title = title.trim(), body = body.trim(), linkedItemId = linkedItemId, linkedDocumentId = linkedDocumentId, createdAt = now, updatedAt = now)
                db.auditAndNotesDao().updateNote(entity)
                id
            } else {
                db.auditAndNotesDao().insertNote(
                    UserNoteEntity(title = title.trim(), body = body.trim(), linkedItemId = linkedItemId, linkedDocumentId = linkedDocumentId, createdAt = now, updatedAt = now)
                )
            }
        }

    suspend fun deleteNote(id: Long) = db.withTransaction { db.auditAndNotesDao().deleteNote(id) }

    suspend fun ignoreMissingNumber(
        type: DocumentType,
        sectionKey: String,
        paymentType: PaymentType,
        number: Long,
        reason: String
    ) = db.withTransaction {
        val cleanReason = reason.trim().ifEmpty { "فاتورة ملغاة" }
        val noteId = db.auditAndNotesDao().insertNote(
            UserNoteEntity(
                title = "رقم متجاهل: ${type.arabicLabel} #$number",
                body = "القسم: $sectionKey | الدفع: ${paymentType.arabicLabel}\nالسبب: $cleanReason"
            )
        )
        db.auditAndNotesDao().insertCancelledNumber(
            CancelledNumberEntity(
                type = type,
                sectionKey = sectionKey,
                paymentType = paymentType,
                number = number,
                reason = cleanReason,
                noteId = noteId
            )
        )
        logAuditInternal("تجاهل رقم فاتورة ناقصة", "${type.arabicLabel} #$number: $cleanReason", "cancelled_number", noteId)
    }

    suspend fun clearAllBalances() = db.withTransaction {
        createUndoSnapshotInternal("قبل تصفير جميع الأرصدة")
        val items = db.itemDao().getAll()
        for (item in items) {
            if (item.balance != 0) {
                db.itemDao().updateBalance(item.id, 0)
                db.movementDao().insert(
                    StockMovementEntity(
                        itemId = item.id,
                        movementType = MovementType.MANUAL_ADJUST,
                        delta = -item.balance,
                        note = "تصفير شامل للأرصدة"
                    )
                )
            }
        }
        val batches = db.batchDao().getAll()
        for (b in batches) {
            if (b.quantity != 0) db.batchDao().updateQuantity(b.id, 0)
        }
        logAuditInternal("تصفير الأرصدة", "تم تصفير أرصدة ${items.size} صنف", "warehouse", null)
    }

    // --- Undo Snapshots (keeps last 3) ---
    @Serializable
    private data class WarehouseUndoPayload(
        val sections: List<SectionEntity>,
        val items: List<ItemEntity>,
        val batches: List<ItemBatchEntity>,
        val companies: List<CompanyEntity>
    )

    private suspend fun createUndoSnapshotInternal(label: String) {
        val payload = WarehouseUndoPayload(
            sections = db.sectionDao().getAll(),
            items = db.itemDao().getAll(),
            batches = db.batchDao().getAll(),
            companies = db.companyDao().getAll()
        )
        db.undoSnapshotDao().insert(
            UndoSnapshotEntity(label = label, payloadJson = json.encodeToString(payload))
        )
        db.undoSnapshotDao().trimToLastThree()
    }

    suspend fun restoreUndoSnapshot(snapshotId: Long) = db.withTransaction {
        val snap = db.undoSnapshotDao().getAll().firstOrNull { it.id == snapshotId } ?: return@withTransaction
        val payload = json.decodeFromString<WarehouseUndoPayload>(snap.payloadJson)
        db.batchDao().deleteAll()
        db.itemDao().deleteAll()
        payload.sections.forEach {
            if (db.sectionDao().getByKey(it.key) == null) db.sectionDao().insert(it)
        }
        payload.companies.forEach { db.companyDao().insert(it) }
        payload.items.forEach { db.itemDao().insert(it) }
        payload.batches.forEach { db.batchDao().insert(it) }
        db.undoSnapshotDao().deleteById(snapshotId)
        logAuditInternal("تراجع عن عملية", "تم استرجاع اللقطة: ${snap.label}", "undo", snapshotId)
    }

    private suspend fun logAuditInternal(action: String, details: String, entityType: String, entityId: Long?) {
        db.auditAndNotesDao().insertAudit(
            AuditLogEntity(
                action = action,
                details = details,
                entityType = entityType,
                entityId = entityId
            )
        )
    }
}
