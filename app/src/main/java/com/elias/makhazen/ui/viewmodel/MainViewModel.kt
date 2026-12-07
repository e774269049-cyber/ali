package com.elias.makhazen.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elias.makhazen.MakhazenApp
import com.elias.makhazen.data.backup.AutoBackupWorker
import com.elias.makhazen.data.backup.BackupManager
import com.elias.makhazen.data.backup.DriveSyncClient
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.excel.TabularImporter
import com.elias.makhazen.data.excel.XlsxCodec
import com.elias.makhazen.data.export.ReportExporter
import com.elias.makhazen.data.ocr.GeminiRestClient
import com.elias.makhazen.data.ocr.ImageProcessor
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.data.prefs.CalcHistoryEntry
import com.elias.makhazen.data.repository.WarehouseRepository
import com.elias.makhazen.domain.calculator.ExpressionEvaluator
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.matching.ItemMatcher
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.ocr.ExtractionMerger
import com.elias.makhazen.domain.stocktake.StocktakeCalculator
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.domain.validation.DocumentValidator
import com.example.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

data class ReviewLineUi(
    val readName: String,
    val matchedItemId: Long?,
    val matchStatus: MatchStatus,
    val candidates: List<MatchCandidate> = emptyList(),
    val spellingSuggestions: List<Pair<Long, String>> = emptyList(),
    val quantity: Int,
    val bonus: Int,
    val expiryDate: String?,
    val unitPrice: Double? = null,
    val ocrWarnings: List<String> = emptyList()
)

data class ReviewDocumentUi(
    val jobId: Long?,
    val existingDocId: Long = 0,
    val imagePaths: List<String>,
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
    val extractionWarnings: List<String> = emptyList(),
    val lines: List<ReviewLineUi> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MakhazenApp
    val repo: WarehouseRepository = app.repository
    val settingsStore = app.settingsStore
    val securePrefs = app.securePrefs
    private val json = Json { ignoreUnknownKeys = true }

    val settings: StateFlow<AppSettingsState> = settingsStore.stateFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsState())

    val sections = repo.sectionsFlow
    val items = repo.itemsFlow
    val batches = repo.batchesFlow
    val aliases = repo.aliasesFlow
    val documents = repo.documentsFlow
    val documentLines = repo.documentLinesFlow
    val movements = repo.movementsFlow
    val customers = repo.customersFlow
    val companies = repo.companiesFlow
    val stocktakes = repo.stocktakesFlow
    val scanJobs = repo.scanJobsFlow
    val auditLog = repo.auditLogFlow
    val notes = repo.notesFlow
    val cancelledNumbers = repo.cancelledNumbersFlow
    val incomingEntries = repo.incomingEntriesFlow
    val undoSnapshots = repo.undoSnapshotsFlow

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _isAppUnlocked = MutableStateFlow(true)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()
    private var lastUnlockTimestamp: Long = System.currentTimeMillis()

    private val _reviewDrafts = MutableStateFlow<List<ReviewDocumentUi>>(emptyList())
    val reviewDrafts: StateFlow<List<ReviewDocumentUi>> = _reviewDrafts.asStateFlow()

    private val _availableGeminiModels = MutableStateFlow<List<String>>(emptyList())
    val availableGeminiModels: StateFlow<List<String>> = _availableGeminiModels.asStateFlow()

    private val _geminiTestStatus = MutableStateFlow<String?>(null)
    val geminiTestStatus: StateFlow<String?> = _geminiTestStatus.asStateFlow()

    private val _driveFiles = MutableStateFlow<List<DriveSyncClient.DriveBackupFile>>(emptyList())
    val driveFiles: StateFlow<List<DriveSyncClient.DriveBackupFile>> = _driveFiles.asStateFlow()

    private val _localBackups = MutableStateFlow<List<File>>(emptyList())
    val localBackups: StateFlow<List<File>> = _localBackups.asStateFlow()

    init {
        refreshLocalBackups()
        viewModelScope.launch {
            settings.first().let { s ->
                if (s.appLockEnabled) _isAppUnlocked.value = false
            }
        }
    }

    fun emitMessage(msg: String) {
        _snackbarMessage.tryEmit(msg)
    }

    fun checkLockOnResume() {
        val s = settings.value
        if (!s.appLockEnabled) {
            _isAppUnlocked.value = true
            return
        }
        val elapsedMin = (System.currentTimeMillis() - lastUnlockTimestamp) / 60_000L
        if (elapsedMin >= s.lockSessionMinutes) {
            _isAppUnlocked.value = false
        }
    }

    fun markUnlocked() {
        lastUnlockTimestamp = System.currentTimeMillis()
        _isAppUnlocked.value = true
    }

    fun hasPassword(): Boolean = securePrefs.hasPassword()

    fun setPassword(raw: String) {
        securePrefs.setPassword(raw)
    }

    fun verifyPassword(raw: String): Boolean = securePrefs.verifyPassword(raw)

    fun refreshLocalBackups() {
        _localBackups.value = app.backupManager.listLocalBackups()
    }

    // --- Sections & Items ---
    fun addSection(name: String, onSuccess: (SectionEntity) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repo.addSection(name) }
                .onSuccess {
                    emitMessage("تمت إضافة القسم «${it.displayName}»")
                    onSuccess(it)
                }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر إضافة القسم") }
        }
    }

    fun renameSection(key: String, newName: String) {
        viewModelScope.launch {
            runCatching { repo.renameSection(key, newName) }
                .onSuccess { emitMessage("تم تعديل اسم القسم") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر التعديل") }
        }
    }

    fun reorderSections(keys: List<String>) {
        viewModelScope.launch { repo.reorderSections(keys) }
    }

    fun deleteSection(key: String) {
        viewModelScope.launch {
            runCatching { repo.deleteSection(key) }
                .onSuccess { emitMessage("تم حذف القسم") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر حذف القسم") }
        }
    }

    fun addItem(
        sectionKey: String,
        name: String,
        balance: Int,
        companyName: String?,
        price: Double?,
        barcode: String?,
        expiry: String?,
        onDone: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                repo.createOrGetItem(sectionKey, name, balance, companyName, price, barcode, expiry)
            }.onSuccess { id ->
                emitMessage("تم حفظ الصنف «$name»")
                onDone(id)
            }.onFailure { emitMessage(it.localizedMessage ?: "تعذر إضافة الصنف") }
        }
    }

    fun updateItemDetails(
        itemId: Long,
        name: String,
        companyName: String?,
        price: Double?,
        barcode: String?,
        archived: Boolean
    ) {
        viewModelScope.launch {
            runCatching { repo.updateItemDetails(itemId, name, companyName, price, barcode, archived) }
                .onSuccess { emitMessage("تم تحديث بيانات الصنف") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر التحديث") }
        }
    }

    fun adjustItemBalance(itemId: Long, newBalance: Int, reason: String) {
        viewModelScope.launch {
            runCatching { repo.adjustItemBalanceManually(itemId, newBalance, reason) }
                .onSuccess { emitMessage("تم تعديل الرصيد وتسجيل الحركة") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر تعديل الرصيد") }
        }
    }

    fun mergeItems(sourceId: Long, targetId: Long) {
        viewModelScope.launch {
            runCatching { repo.mergeItems(sourceId, targetId) }
                .onSuccess { emitMessage("تم دمج الصنفين وحفظ الاسم القديم كمستعار") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر الدمج") }
        }
    }

    fun upsertBatch(itemId: Long, batchId: Long?, expiryDate: String, quantity: Int, isHidden: Boolean) {
        viewModelScope.launch {
            runCatching { repo.upsertBatch(itemId, batchId, expiryDate, quantity, isHidden) }
                .onSuccess { emitMessage("تم حفظ الدفعة") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر حفظ الدفعة") }
        }
    }

    fun deleteBatch(batchId: Long) {
        viewModelScope.launch { repo.deleteBatch(batchId) }
    }

    fun reconcileBatches(itemId: Long) {
        viewModelScope.launch {
            repo.reconcileBatchesToBalance(itemId)
            emitMessage("تمت مطابقة دفعات الصنف مع الرصيد")
        }
    }

    fun repairBalance(itemId: Long) {
        viewModelScope.launch {
            repo.repairBalanceFromMovements(itemId)
            emitMessage("تم إصلاح الرصيد وفق الحركات")
        }
    }

    // --- Companies ---
    fun addCompany(name: String) {
        viewModelScope.launch {
            repo.addCompany(name)
            emitMessage("تمت إضافة الشركة")
        }
    }

    fun renameCompany(id: Long, newName: String) {
        viewModelScope.launch {
            repo.renameCompany(id, newName)
            emitMessage("تم تعديل اسم الشركة")
        }
    }

    fun toggleCompanyArchive(id: Long, archived: Boolean) {
        viewModelScope.launch { repo.toggleCompanyArchive(id, archived) }
    }

    fun bulkMoveCompany(itemIds: List<Long>, targetCompany: String?) {
        viewModelScope.launch {
            repo.bulkMoveItemsToCompany(itemIds, targetCompany)
            emitMessage("تم النقل الجماعي بنجاح مع حفظ لقطة تراجع")
        }
    }

    // --- Gemini & Scan Queue (NO auto retry!) ---
    fun testGeminiConnection(apiKey: String) {
        viewModelScope.launch {
            _geminiTestStatus.value = "جاري اختبار الاتصال وجلب النماذج..."
            when (val res = app.geminiClient.testConnectionAndListModels(apiKey)) {
                is GeminiRestClient.ApiResult.Success -> {
                    _availableGeminiModels.value = res.data
                    _geminiTestStatus.value = "تم الاتصال بنجاح (${res.data.size} نموذج متاح)"
                }
                is GeminiRestClient.ApiResult.Error -> {
                    _geminiTestStatus.value = res.messageAr
                }
            }
        }
    }

    fun enqueueScanImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val relPaths = uris.map { ImageProcessor.importAndNormalizeImage(app, it) }
                val jobId = repo.enqueueScanJob(relPaths.joinToString("|"))
                val job = ScanJobEntity(id = jobId, imagePaths = relPaths.joinToString("|"), status = ScanJobStatus.PENDING)
                processSingleScanJob(job)
            }.onFailure {
                emitMessage(it.localizedMessage ?: "تعذر استيراد الصور")
            }
        }
    }

    fun retryScanJob(job: ScanJobEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            processSingleScanJob(job)
        }
    }

    fun deleteScanJob(jobId: Long) {
        viewModelScope.launch { repo.deleteScanJob(jobId) }
    }

    private suspend fun processSingleScanJob(job: ScanJobEntity) {
        val apiKey = securePrefs.getGeminiApiKey()
        if (apiKey.isBlank()) {
            repo.updateScanJob(
                job.copy(
                    status = ScanJobStatus.FAILED,
                    errorMessage = "يرجى إدخال مفتاح Gemini في الإعدادات أولاً"
                )
            )
            return
        }

        repo.updateScanJob(job.copy(status = ScanJobStatus.PROCESSING, errorMessage = null))
        val files = job.imagePaths.split("|").filter { it.isNotBlank() }.map {
            ImageProcessor.resolveInvoiceFile(app, it)
        }
        val sectionNames = sections.value.map { it.displayName }
        val model = settings.value.geminiModel
        val enablePricing = settings.value.enablePricing

        val pass1Res = app.geminiClient.extractDocumentPass(
            apiKey = apiKey,
            model = model,
            imageFiles = files,
            sectionNames = sectionNames,
            enablePricing = enablePricing,
            passMode = ExtractionMerger.PassMode.ROW_BY_ROW
        )
        if (pass1Res is GeminiRestClient.ApiResult.Error) {
            repo.updateScanJob(
                job.copy(status = ScanJobStatus.FAILED, errorMessage = pass1Res.messageAr)
            )
            return
        }
        val pass1 = (pass1Res as GeminiRestClient.ApiResult.Success).data

        val pass2Res = app.geminiClient.extractDocumentPass(
            apiKey = apiKey,
            model = model,
            imageFiles = files,
            sectionNames = sectionNames,
            enablePricing = enablePricing,
            passMode = ExtractionMerger.PassMode.COLUMN_BY_COLUMN
        )
        val pass2 = (pass2Res as? GeminiRestClient.ApiResult.Success)?.data

        repo.updateScanJob(
            job.copy(
                status = ScanJobStatus.READY,
                errorMessage = null,
                extractedPass1Json = json.encodeToString(pass1),
                extractedPass2Json = pass2?.let { json.encodeToString(it) }
            )
        )
    }

    fun loadReadyJobsIntoReview() {
        val ready = scanJobs.value.filter { it.status == ScanJobStatus.READY }
        val drafts = ready.mapNotNull { job -> buildReviewFromJob(job) }
        _reviewDrafts.value = drafts
    }

    fun openJobInReview(job: ScanJobEntity) {
        buildReviewFromJob(job)?.let { draft ->
            _reviewDrafts.value = listOf(draft)
        }
    }

    fun openExistingDocumentInReview(doc: DocumentEntity) {
        viewModelScope.launch {
            val lines = repo.getDocumentLines(doc.id)
            val descriptors = buildItemDescriptors()
            val reviewLines = lines.map { l ->
                val item = items.value.firstOrNull { it.id == l.itemId }
                ReviewLineUi(
                    readName = l.readName,
                    matchedItemId = l.itemId,
                    matchStatus = if (item != null) MatchStatus.MANUAL else MatchStatus.NEW,
                    quantity = l.quantity,
                    bonus = l.bonus,
                    expiryDate = l.expiryDate,
                    unitPrice = l.unitPrice
                )
            }
            _reviewDrafts.value = listOf(
                ReviewDocumentUi(
                    jobId = null,
                    existingDocId = doc.id,
                    imagePaths = doc.imagePaths.split("|").filter { it.isNotBlank() },
                    type = doc.type,
                    sectionKey = doc.sectionKey.ifEmpty { null },
                    number = doc.number,
                    date = doc.date,
                    paymentType = doc.paymentType,
                    customerCode = doc.customerCode,
                    customerName = doc.customerName,
                    receivingBranch = doc.receivingBranch,
                    tempNoticeNumber = doc.tempNoticeNumber,
                    lines = reviewLines
                )
            )
        }
    }

    fun setReviewDrafts(drafts: List<ReviewDocumentUi>) {
        _reviewDrafts.value = drafts
    }

    fun updateReviewDraft(index: Int, transform: (ReviewDocumentUi) -> ReviewDocumentUi) {
        val list = _reviewDrafts.value.toMutableList()
        if (index in list.indices) {
            list[index] = transform(list[index])
            _reviewDrafts.value = list
        }
    }

    fun rematchDraftLines(index: Int) {
        val list = _reviewDrafts.value.toMutableList()
        val draft = list.getOrNull(index) ?: return
        val descriptors = buildItemDescriptors()
        val knownNames = items.value.map { it.id to it.name }
        val updatedLines = draft.lines.map { line ->
            if (line.matchStatus == MatchStatus.MANUAL && line.matchedItemId != null) line
            else {
                val res = ItemMatcher.matchItem(line.readName, draft.sectionKey, descriptors)
                val spells = if (res.status != MatchStatus.EXACT) {
                    ArabicNormalizer.findSpellingAlerts(line.readName, knownNames)
                } else emptyList()
                line.copy(
                    matchedItemId = res.matchedItemId,
                    matchStatus = res.status,
                    candidates = res.candidates,
                    spellingSuggestions = spells
                )
            }
        }
        list[index] = draft.copy(lines = updatedLines)
        _reviewDrafts.value = list
    }

    private fun buildReviewFromJob(job: ScanJobEntity): ReviewDocumentUi? {
        val p1 = job.extractedPass1Json?.let {
            runCatching { json.decodeFromString<ExtractedDocument>(it) }.getOrNull()
        } ?: return null
        val p2 = job.extractedPass2Json?.let {
            runCatching { json.decodeFromString<ExtractedDocument>(it) }.getOrNull()
        }
        val merged = ExtractionMerger.merge(p1, p2)
        val secPairs = sections.value.map { it.key to it.displayName }
        val (secKey, secAmbiguous) = ItemMatcher.matchSection(merged.rawSectionName, secPairs)
        val descriptors = buildItemDescriptors()
        val knownNames = items.value.map { it.id to it.name }

        val reviewLines = merged.lines.map { ml ->
            val match = ItemMatcher.matchItem(ml.readName, secKey, descriptors)
            val spells = if (match.status != MatchStatus.EXACT) {
                ArabicNormalizer.findSpellingAlerts(ml.readName, knownNames)
            } else emptyList()
            ReviewLineUi(
                readName = ml.readName,
                matchedItemId = match.matchedItemId,
                matchStatus = match.status,
                candidates = match.candidates,
                spellingSuggestions = spells,
                quantity = ml.quantity,
                bonus = ml.bonus,
                expiryDate = ml.expiry,
                unitPrice = ml.unitPrice,
                ocrWarnings = ml.warnings
            )
        }

        return ReviewDocumentUi(
            jobId = job.id,
            imagePaths = job.imagePaths.split("|").filter { it.isNotBlank() },
            type = merged.documentType,
            sectionKey = secKey,
            sectionAmbiguous = secAmbiguous,
            number = merged.documentNumber.orEmpty(),
            date = merged.date ?: LocalDate.now().toString(),
            paymentType = merged.paymentType,
            customerCode = merged.customerCode.orEmpty(),
            customerName = merged.customerName.orEmpty(),
            receivingBranch = merged.receivingBranch.orEmpty(),
            tempNoticeNumber = merged.tempNoticeNumber.orEmpty(),
            extractionWarnings = merged.extractionWarnings,
            lines = reviewLines
        )
    }

    fun buildItemDescriptors(): List<ItemMatcher.ItemDescriptor> {
        val aliasByItem = aliases.value.groupBy { it.itemId }
        return items.value.filter { !it.isArchived }.map { item ->
            ItemMatcher.ItemDescriptor(
                id = item.id,
                sectionKey = item.sectionKey,
                name = item.name,
                normalizedName = item.normalizedName,
                aliasesNormalized = aliasByItem[item.id].orEmpty().map { it.normalizedAlias }
            )
        }
    }

    fun validateDraft(draft: ReviewDocumentUi): ValidationResult {
        val s = settings.value
        val docs = documents.value
        val effSection = if (draft.type == DocumentType.TRANSFER) "" else draft.sectionKey.orEmpty()
        val effPayment = if (draft.type == DocumentType.TRANSFER) PaymentType.UNSPECIFIED else draft.paymentType
        val isDup = draft.number.isNotBlank() && draft.type != null && docs.any {
            it.id != draft.existingDocId &&
                it.type == draft.type &&
                it.number == draft.number.trim() &&
                (draft.type == DocumentType.TRANSFER || (it.sectionKey == effSection && it.paymentType == effPayment))
        }
        val isDupTemp = draft.type == DocumentType.RETURN && draft.tempNoticeNumber.isNotBlank() && docs.any {
            it.id != draft.existingDocId && it.type == DocumentType.RETURN && it.tempNoticeNumber == draft.tempNoticeNumber.trim()
        }
        val itemsMap = items.value.associateBy { it.id }

        val valDraft = DocumentValidator.DocumentDraft(
            id = draft.existingDocId,
            type = draft.type,
            sectionKey = draft.sectionKey,
            sectionAmbiguous = draft.sectionAmbiguous,
            number = draft.number,
            date = draft.date,
            paymentType = draft.paymentType,
            customerCode = draft.customerCode,
            customerName = draft.customerName,
            receivingBranch = draft.receivingBranch,
            tempNoticeNumber = draft.tempNoticeNumber,
            lines = draft.lines.map { l ->
                val item = l.matchedItemId?.let { itemsMap[it] }
                DocumentValidator.LineDraft(
                    readName = l.readName,
                    matchedItemId = l.matchedItemId,
                    matchStatus = l.matchStatus,
                    quantity = l.quantity,
                    bonus = l.bonus,
                    expiryDate = l.expiryDate,
                    unitPrice = l.unitPrice,
                    itemCatalogPrice = item?.price,
                    currentItemBalance = item?.balance ?: 0,
                    ocrWarnings = l.ocrWarnings
                )
            }
        )
        val ctx = DocumentValidator.ValidationContext(
            today = LocalDate.now(),
            minAcceptedDate = ExpiryDateParser.parseDocumentDate(s.minAcceptedDate),
            isDuplicateNumber = isDup,
            isDuplicateTempNotice = isDupTemp,
            pricingEnabled = s.enablePricing,
            cashCustomerHasCodeEnabled = s.cashHasCustomerCode,
            returnTempNoticeEnabled = s.returnTempNoticeEnabled
        )
        return DocumentValidator.validate(valDraft, ctx)
    }

    fun saveSingleDraft(index: Int, onSaved: () -> Unit = {}) {
        val draft = _reviewDrafts.value.getOrNull(index) ?: return
        val valRes = validateDraft(draft)
        if (!valRes.canSave) {
            emitMessage(valRes.errors.firstOrNull()?.messageAr ?: "يوجد أخطاء تمنع الحفظ")
            return
        }
        viewModelScope.launch {
            runCatching {
                persistDraftInternal(draft)
            }.onSuccess {
                val list = _reviewDrafts.value.toMutableList()
                list.removeAt(index)
                _reviewDrafts.value = list
                emitMessage("تم حفظ المستند بنجاح")
                onSaved()
            }.onFailure {
                emitMessage(it.localizedMessage ?: "تعذر حفظ المستند")
            }
        }
    }

    /**
     * Saves only clean documents (zero errors and zero warnings), each in an independent transaction.
     */
    fun saveAllCleanDrafts() {
        val drafts = _reviewDrafts.value
        viewModelScope.launch {
            var savedCount = 0
            var failedCount = 0
            val remaining = mutableListOf<ReviewDocumentUi>()

            for (draft in drafts) {
                val check = validateDraft(draft)
                if (!check.canAutoSave) {
                    remaining += draft
                    continue
                }
                val res = runCatching { persistDraftInternal(draft) }
                if (res.isSuccess) {
                    savedCount++
                } else {
                    failedCount++
                    remaining += draft
                }
            }
            _reviewDrafts.value = remaining
            emitMessage("تم حفظ $savedCount مستند نظيف" + if (failedCount > 0) " (فشل $failedCount)" else "")
        }
    }

    private suspend fun persistDraftInternal(draft: ReviewDocumentUi) {
        val type = draft.type ?: error("النوع غير محدد")
        val secKey = if (type == DocumentType.TRANSFER) "" else (draft.sectionKey ?: error("القسم غير محدد"))

        // Save manual aliases automatically so future matching is automatic
        for (l in draft.lines) {
            val itemId = l.matchedItemId ?: continue
            val item = items.value.firstOrNull { it.id == itemId }
            if (l.matchStatus == MatchStatus.MANUAL && item != null &&
                ArabicNormalizer.normalizeArabic(l.readName) != item.normalizedName
            ) {
                repo.saveAlias(item.sectionKey, l.readName, item.id)
            }
        }

        // Aggregate repeated lines for the same item & expiry/price
        val groupedLines = draft.lines.filter { it.matchedItemId != null }
            .groupBy { Triple(it.matchedItemId!!, it.expiryDate.orEmpty(), it.unitPrice) }
            .map { (key, group) ->
                val itemId = key.first
                val item = items.value.firstOrNull { it.id == itemId }
                WarehouseRepository.DocumentLineInput(
                    readName = group.first().readName,
                    itemId = itemId,
                    sectionKey = item?.sectionKey ?: secKey,
                    quantity = group.sumOf { it.quantity.coerceAtLeast(0) },
                    bonus = group.sumOf { it.bonus.coerceAtLeast(0) },
                    expiryDate = key.second.ifEmpty { null },
                    unitPrice = key.third
                )
            }

        repo.saveOrUpdateDocument(
            existingDocId = draft.existingDocId,
            type = type,
            sectionKey = secKey,
            number = draft.number,
            date = draft.date,
            customerCode = draft.customerCode,
            customerName = draft.customerName,
            receivingBranch = draft.receivingBranch,
            imagePaths = draft.imagePaths.joinToString("|"),
            paymentType = draft.paymentType,
            tempNoticeNumber = draft.tempNoticeNumber,
            lines = groupedLines
        )

        draft.jobId?.let { repo.deleteScanJob(it) }
    }

    fun adoptInvoicePrice(itemId: Long, newPrice: Double) {
        viewModelScope.launch {
            val item = items.value.firstOrNull { it.id == itemId } ?: return@launch
            repo.updateItemDetails(item.id, item.name, item.companyName, newPrice, item.barcode, item.isArchived)
            emitMessage("تم اعتماد السعر الجديد (${newPrice}) للصنف ${item.name}")
        }
    }

    fun deleteDocument(docId: Long) {
        viewModelScope.launch {
            runCatching { repo.deleteDocument(docId) }
                .onSuccess { emitMessage("تم حذف المستند وعكس حركاته ودفعاته") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر حذف المستند") }
        }
    }

    // --- Suggest next document number ---
    fun suggestNextDocNumber(type: DocumentType, sectionKey: String, paymentType: PaymentType): String {
        val effSec = if (type == DocumentType.TRANSFER) "" else sectionKey
        val effPay = if (type == DocumentType.TRANSFER) PaymentType.UNSPECIFIED else paymentType
        val maxNum = documents.value
            .filter { it.type == type && it.sectionKey == effSec && it.paymentType == effPay }
            .mapNotNull { ArabicNormalizer.toLatinDigits(it.number).toLongOrNull() }
            .maxOrNull() ?: 0L
        return (maxNum + 1L).toString()
    }

    // --- Stocktake ---
    fun createStocktake(
        title: String,
        mode: StocktakeMode,
        scope: StocktakeScope,
        sectionKey: String?,
        companyName: String?,
        includeExpired: Boolean,
        hideZeroBalance: Boolean,
        customItemIds: List<Long> = emptyList(),
        carryOverId: Long? = null,
        onCreated: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            val id = repo.createStocktakeSession(
                title = title,
                mode = mode,
                scope = scope,
                sectionKey = sectionKey,
                companyName = companyName,
                includeExpired = includeExpired,
                hideZeroBalance = hideZeroBalance,
                customItemIds = customItemIds,
                carryOverFromSessionId = carryOverId
            )
            emitMessage("تم إنشاء جلسة الجرد")
            onCreated(id)
        }
    }

    fun updateStocktakeCount(lineId: Long, countedQty: Int?) {
        viewModelScope.launch { repo.updateStocktakeCount(lineId, countedQty) }
    }

    fun updateStocktakeBatchCount(batchLineId: Long, countedQty: Int?, stocktakeId: Long) {
        viewModelScope.launch { repo.updateStocktakeBatchCount(batchLineId, countedQty, stocktakeId) }
    }

    fun settleStocktake(stocktakeId: Long) {
        viewModelScope.launch {
            repo.settleStocktake(stocktakeId)
            emitMessage("تمت تسوية الجرد بالفرق وحفظ لقطة تراجع")
        }
    }

    fun exportStocktakeXlsx(stocktake: StocktakeEntity, lines: List<StocktakeLineEntity>) {
        viewModelScope.launch(Dispatchers.IO) {
            val sheetImportable = XlsxCodec.SheetData(
                name = "الجرد",
                rows = listOf(listOf("اسم الصنف", "الكمية")) +
                    lines.map { listOf(it.itemName, (it.countedQty ?: 0).toString()) }
            )
            val matched = lines.filter { it.isCounted && StocktakeCalculator.variance(it.countedQty ?: 0, it.systemQtyAtCount) == 0 }
            val shortage = lines.filter { it.isCounted && StocktakeCalculator.variance(it.countedQty ?: 0, it.systemQtyAtCount) < 0 }
            val surplus = lines.filter { it.isCounted && StocktakeCalculator.variance(it.countedQty ?: 0, it.systemQtyAtCount) > 0 }
            val uncounted = lines.filter { !it.isCounted }

            val summarySheet = XlsxCodec.SheetData(
                name = "الملخص",
                rows = listOf(
                    listOf("الجلسة", stocktake.title),
                    listOf("إجمالي الأصناف", lines.size.toString()),
                    listOf("مطابق", matched.size.toString()),
                    listOf("نواقص", shortage.size.toString()),
                    listOf("زوائد", surplus.size.toString()),
                    listOf("لم يُجرد", uncounted.size.toString())
                )
            )
            fun detailSheet(title: String, list: List<StocktakeLineEntity>) = XlsxCodec.SheetData(
                name = title,
                rows = listOf(listOf("الصنف", "رصيد النظام", "المعدود", "الفرق")) +
                    list.map {
                        val c = it.countedQty ?: 0
                        listOf(it.itemName, it.systemQtyAtCount.toString(), if (it.isCounted) c.toString() else "", if (it.isCounted) (c - it.systemQtyAtCount).toString() else "")
                    }
            )

            val file = File(ReportExporter.getExportsDir(app), "جرد_${stocktake.id}_${LocalDate.now()}.xlsx")
            ReportExporter.writeXlsx(
                file,
                listOf(
                    sheetImportable,
                    summarySheet,
                    detailSheet("النواقص", shortage),
                    detailSheet("الزوائد", surplus),
                    detailSheet("المطابق", matched),
                    detailSheet("لم يُجرد", uncounted)
                )
            )
            deliverExportedFile(file, ReportExporter.ExportFormat.XLSX.mimeType)
        }
    }

    // --- Export helpers ---
    fun deliverExportedFile(file: File, mimeType: String, shareDirectly: Boolean = true) {
        val treeUri = settings.value.preferredFileManagerUri
        var savedToFolder = false
        if (treeUri.isNotBlank()) {
            savedToFolder = ReportExporter.saveToDocumentTree(app, treeUri, file, mimeType)
        }
        if (shareDirectly || !savedToFolder) {
            ReportExporter.shareFile(app, file, mimeType)
        } else {
            emitMessage("تم حفظ الملف في المجلد المفضل: ${file.name}")
        }
    }

    // --- Backup & Restore & Drive ---
    fun createManualBackup() {
        viewModelScope.launch {
            runCatching {
                val zip = app.backupManager.createBackupZip(isAuto = false)
                val tree = settings.value.preferredFileManagerUri
                if (tree.isNotBlank()) {
                    ReportExporter.saveToDocumentTree(app, tree, zip, "application/zip")
                }
                refreshLocalBackups()
                zip
            }.onSuccess { zip ->
                emitMessage("تم إنشاء النسخة الاحتياطية: ${zip.name}")
            }.onFailure {
                emitMessage("فشل النسخ الاحتياطي: ${it.localizedMessage}")
            }
        }
    }

    fun restoreBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val res = app.backupManager.restoreFromUri(uri)) {
                is BackupManager.RestoreResult.Success -> {
                    emitMessage("تمت الاستعادة بنجاح — جاري إعادة تشغيل التطبيق...")
                    restartApplication()
                }
                is BackupManager.RestoreResult.Error -> emitMessage(res.messageAr)
            }
        }
    }

    fun restoreBackupFromFile(file: File) {
        viewModelScope.launch {
            when (val res = app.backupManager.restoreFromFile(file)) {
                is BackupManager.RestoreResult.Success -> {
                    emitMessage("تمت الاستعادة بنجاح — جاري إعادة تشغيل التطبيق...")
                    restartApplication()
                }
                is BackupManager.RestoreResult.Error -> emitMessage(res.messageAr)
            }
        }
    }

    private fun restartApplication() {
        val intent = Intent(app, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        app.startActivity(intent)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    fun updateBackupFrequency(freq: BackupFrequency) {
        viewModelScope.launch {
            settingsStore.setBackupFrequency(freq)
            AutoBackupWorker.schedule(app, freq)
        }
    }

    fun uploadLatestBackupToDrive(accessToken: String) {
        viewModelScope.launch {
            val zip = app.backupManager.createBackupZip(isAuto = false)
            refreshLocalBackups()
            app.driveSyncClient.uploadBackupZip(accessToken, zip)
                .onSuccess {
                    settingsStore.setDriveSync(true, settings.value.driveAccountEmail, System.currentTimeMillis())
                    emitMessage("تم رفع النسخة إلى Google Drive بنجاح")
                    listDriveBackups(accessToken)
                }
                .onFailure { emitMessage(it.localizedMessage ?: "فشل الرفع إلى Drive") }
        }
    }

    fun listDriveBackups(accessToken: String) {
        viewModelScope.launch {
            app.driveSyncClient.listBackups(accessToken)
                .onSuccess { _driveFiles.value = it }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر جلب نسخ Drive") }
        }
    }

    fun restoreFromDriveFile(accessToken: String, driveFile: DriveSyncClient.DriveBackupFile) {
        viewModelScope.launch {
            val dest = File(app.cacheDir, driveFile.name)
            app.driveSyncClient.downloadBackup(accessToken, driveFile.id, dest)
                .onSuccess { file -> restoreBackupFromFile(file) }
                .onFailure { emitMessage(it.localizedMessage ?: "فشل التنزيل من Drive") }
        }
    }

    // --- Calculator ---
    fun evaluateAndRecordCalc(expr: String): ExpressionEvaluator.EvalResult {
        val res = ExpressionEvaluator.evaluate(expr)
        if (res is ExpressionEvaluator.EvalResult.Success) {
            viewModelScope.launch {
                settingsStore.addCalcHistory(
                    CalcHistoryEntry(expression = expr, result = res.formatted, timestamp = System.currentTimeMillis())
                )
            }
        }
        return res
    }

    // --- Undo & Notes & Clear ---
    fun restoreUndoSnapshot(snapshotId: Long) {
        viewModelScope.launch {
            runCatching { repo.restoreUndoSnapshot(snapshotId) }
                .onSuccess { emitMessage("تم التراجع واستعادة الحالة السابقة") }
                .onFailure { emitMessage(it.localizedMessage ?: "تعذر التراجع") }
        }
    }

    fun clearAllBalances() {
        viewModelScope.launch {
            repo.clearAllBalances()
            emitMessage("تم تصفير جميع الأرصدة مع حفظ لقطة تراجع")
        }
    }

    fun ignoreMissingNumber(type: DocumentType, sectionKey: String, paymentType: PaymentType, number: Long, reason: String) {
        viewModelScope.launch {
            repo.ignoreMissingNumber(type, sectionKey, paymentType, number, reason)
            emitMessage("تم تجاهل الرقم #$number وحفظه في ملاحظاتي")
        }
    }
}
