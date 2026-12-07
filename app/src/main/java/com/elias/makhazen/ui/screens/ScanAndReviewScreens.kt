package com.elias.makhazen.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.ocr.ImageProcessor
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.*
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusInfo
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import com.elias.makhazen.ui.viewmodel.MainViewModel
import com.elias.makhazen.ui.viewmodel.ReviewDocumentUi
import com.elias.makhazen.ui.viewmodel.ReviewLineUi
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanQueueScreen(
    jobs: List<ScanJobEntity>,
    onEnqueueImages: (List<Uri>) -> Unit,
    onRetryJob: (ScanJobEntity) -> Unit,
    onDeleteJob: (Long) -> Unit,
    onOpenJobReview: (ScanJobEntity) -> Unit,
    onOpenAllReady: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            onEnqueueImages(listOf(uri))
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) onEnqueueImages(uris)
    }

    val readyCount = jobs.count { it.status == ScanJobStatus.READY }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("طابور مسح الفواتير (Gemini)") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    if (readyCount > 0) {
                        TextButton(onClick = onOpenAllReady) {
                            Text("مراجعة الجاهز ($readyCount)")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val camDir = File(context.cacheDir, "camera").apply { mkdirs() }
                        val photoFile = File(camDir, "cam_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                        pendingCameraUri = uri
                        cameraLauncher.launch(uri)
                    },
                    modifier = Modifier.weight(1f).height(50.dp).testTag("scan_camera_btn")
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("التقاط صورة")
                }
                FilledTonalButton(
                    onClick = {
                        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f).height(50.dp).testTag("scan_gallery_btn")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("من المعرض")
                }
            }

            if (jobs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("الطابور فارغ. التقط أو اختر صورة فاتورة للبدء.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(jobs, key = { it.id }) { job ->
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("مهمة مسح #${job.id}", fontWeight = FontWeight.Bold)
                                    val color = when (job.status) {
                                        ScanJobStatus.PENDING -> StatusInfo
                                        ScanJobStatus.PROCESSING -> StatusWarning
                                        ScanJobStatus.READY -> StatusSuccess
                                        ScanJobStatus.FAILED -> StatusError
                                    }
                                    StatusPill(job.status.arabicLabel, color)
                                }
                                job.errorMessage?.let {
                                    Text(it, color = StatusError, style = MaterialTheme.typography.bodySmall)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (job.status == ScanJobStatus.READY) {
                                        Button(onClick = { onOpenJobReview(job) }) { Text("مراجعة") }
                                    }
                                    if (job.status == ScanJobStatus.FAILED) {
                                        Button(onClick = { onRetryJob(job) }) { Text("إعادة المحاولة") }
                                    }
                                    OutlinedButton(onClick = { onDeleteJob(job.id) }) { Text("حذف") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentReviewScreen(
    viewModel: MainViewModel,
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    customers: List<CustomerEntity>,
    documents: List<DocumentEntity>,
    companies: List<CompanyEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val drafts by viewModel.reviewDrafts.collectAsState()
    var activeIndex by remember { mutableStateOf(0) }
    val draft = drafts.getOrNull(activeIndex)

    if (draft == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("مراجعة المستندات") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                        }
                    }
                )
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("لا توجد مستندات قيد المراجعة")
            }
        }
        return
    }

    val validation = remember(draft, items, documents, settings) { viewModel.validateDraft(draft) }
    var headerExpanded by remember(draft.jobId, validation.errors.isNotEmpty()) {
        mutableStateOf(validation.errors.isNotEmpty())
    }
    var showPhotos by remember { mutableStateOf(false) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var pickingLineIndex by remember { mutableStateOf<Int?>(null) }
    var creatingItemForLine by remember { mutableStateOf<Int?>(null) }
    var calendarLineIndex by remember { mutableStateOf<Int?>(null) }
    var showDocDateCalendar by remember { mutableStateOf(false) }
    var replacePhotoIndex by remember { mutableStateOf<Int?>(null) }

    val addPhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching { ImageProcessor.importAndNormalizeImage(context, uri) }.onSuccess { rel ->
                val repIdx = replacePhotoIndex
                viewModel.updateReviewDraft(activeIndex) { d ->
                    val imgs = d.imagePaths.toMutableList()
                    if (repIdx != null && repIdx in imgs.indices) imgs[repIdx] = rel else imgs.add(rel)
                    d.copy(imagePaths = imgs)
                }
                replacePhotoIndex = null
            }
        }
    }

    val cleanCount = remember(drafts, items, documents, settings) {
        drafts.count { viewModel.validateDraft(it).canAutoSave }
    }

    // All customers = saved Customers + cash customers extracted from Documents
    val allCustomerChoices = remember(customers, documents) {
        val map = linkedMapOf<String, Pair<String, String>>() // key -> (code, name)
        customers.forEach { c ->
            map["${c.code}|${c.name}"] = c.code to c.name
        }
        documents.forEach { d ->
            if (d.customerName.isNotBlank() || d.customerCode.isNotBlank()) {
                map["${d.customerCode}|${d.customerName}"] = d.customerCode to d.customerName
            }
        }
        map.values.toList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (drafts.size > 1) "مراجعة (${activeIndex + 1}/${drafts.size})"
                        else "مراجعة المستند"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    if (draft.imagePaths.isNotEmpty() || draft.jobId != null) {
                        IconButton(onClick = { showPhotos = true }) {
                            Icon(Icons.Default.Image, contentDescription = "صور الفاتورة")
                        }
                    }
                    if (cleanCount > 0 && drafts.size > 1) {
                        TextButton(
                            onClick = { viewModel.saveAllCleanDrafts() },
                            modifier = Modifier.testTag("save_all_clean_btn")
                        ) {
                            Text("حفظ كل المطابقة ($cleanCount)")
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (drafts.size > 1) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(drafts) { idx, d ->
                            FilterChip(
                                selected = idx == activeIndex,
                                onClick = { activeIndex = idx },
                                label = { Text("#${d.number.ifBlank { (idx + 1).toString() }}") }
                            )
                        }
                    }
                }
            }

            // Validation Banner
            if (validation.errors.isNotEmpty() || validation.warnings.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (validation.errors.isNotEmpty()) StatusError.copy(alpha = 0.10f)
                            else StatusWarning.copy(alpha = 0.12f)
                        )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            validation.errors.forEach {
                                Text("• خطأ: ${it.messageAr}", color = StatusError, style = MaterialTheme.typography.bodySmall)
                            }
                            validation.warnings.forEach {
                                Text("• تنبيه: ${it.messageAr}", color = StatusWarning, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // Collapsible Header Card
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { headerExpanded = !headerExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val secLabel = sections.firstOrNull { it.key == draft.sectionKey }?.displayName ?: "—"
                            Text(
                                "${draft.type?.arabicLabel ?: "غير محدد"} | $secLabel | #${draft.number.ifBlank { "بدون رقم" }}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                if (headerExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = "توسيع الرأس"
                            )
                        }

                        AnimatedVisibility(visible = headerExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Type chips
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(DocumentType.entries) { t ->
                                        FilterChip(
                                            selected = draft.type == t,
                                            onClick = {
                                                viewModel.updateReviewDraft(activeIndex) { it.copy(type = t) }
                                            },
                                            label = { Text(t.arabicLabel) }
                                        )
                                    }
                                }
                                // Section chips
                                if (draft.type != DocumentType.TRANSFER) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(sections) { s ->
                                            FilterChip(
                                                selected = draft.sectionKey == s.key,
                                                onClick = {
                                                    viewModel.updateReviewDraft(activeIndex) {
                                                        it.copy(sectionKey = s.key, sectionAmbiguous = false)
                                                    }
                                                    viewModel.rematchDraftLines(activeIndex)
                                                },
                                                label = { Text(s.displayName) }
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = draft.number,
                                        onValueChange = { v -> viewModel.updateReviewDraft(activeIndex) { it.copy(number = v) } },
                                        label = { Text("رقم المستند") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { showDocDateCalendar = true },
                                        modifier = Modifier.weight(1f).height(56.dp)
                                    ) {
                                        Text("التاريخ: ${draft.date}")
                                    }
                                }
                                if (draft.type == DocumentType.TRANSFER) {
                                    OutlinedTextField(
                                        value = draft.receivingBranch,
                                        onValueChange = { v -> viewModel.updateReviewDraft(activeIndex) { it.copy(receivingBranch = v) } },
                                        label = { Text("الفرع المستقبل") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(PaymentType.entries) { pt ->
                                            FilterChip(
                                                selected = draft.paymentType == pt,
                                                onClick = { viewModel.updateReviewDraft(activeIndex) { it.copy(paymentType = pt) } },
                                                label = { Text(pt.arabicLabel) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = draft.customerCode,
                                            onValueChange = { code ->
                                                val matchedName = allCustomerChoices.firstOrNull { it.first == code.trim() }?.second
                                                viewModel.updateReviewDraft(activeIndex) {
                                                    it.copy(customerCode = code, customerName = matchedName ?: it.customerName)
                                                }
                                            },
                                            label = { Text("رقم العميل") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = draft.customerName,
                                            onValueChange = { v -> viewModel.updateReviewDraft(activeIndex) { it.copy(customerName = v) } },
                                            label = { Text("اسم العميل") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.6f)
                                        )
                                        IconButton(onClick = { showCustomerPicker = true }) {
                                            Icon(Icons.Default.People, contentDescription = "اختيار عميل سابق")
                                        }
                                    }
                                    if (draft.type == DocumentType.RETURN && settings.returnTempNoticeEnabled) {
                                        OutlinedTextField(
                                            value = draft.tempNoticeNumber,
                                            onValueChange = { v -> viewModel.updateReviewDraft(activeIndex) { it.copy(tempNoticeNumber = v) } },
                                            label = { Text("رقم الإشعار المؤقت") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Lines
            itemsIndexed(draft.lines) { lIdx, line ->
                val matchedItem = line.matchedItemId?.let { id -> items.firstOrNull { it.id == id } }
                val badgeColor = when (line.matchStatus) {
                    MatchStatus.EXACT -> StatusSuccess
                    MatchStatus.MANUAL -> StatusInfo
                    MatchStatus.FUZZY -> StatusWarning
                    MatchStatus.AMBIGUOUS, MatchStatus.NEW -> StatusError
                }

                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("المقروء: ${line.readName}", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "المطابق: ${matchedItem?.name ?: "غير مطابق"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(line.matchStatus.arabicLabel, badgeColor)
                        }

                        if (line.spellingSuggestions.isNotEmpty() && line.matchStatus != MatchStatus.EXACT) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(line.spellingSuggestions) { (sugId, sugName) ->
                                    AssistChip(
                                        onClick = {
                                            viewModel.updateReviewDraft(activeIndex) { d ->
                                                val ls = d.lines.toMutableList()
                                                ls[lIdx] = ls[lIdx].copy(matchedItemId = sugId, matchStatus = MatchStatus.MANUAL)
                                                d.copy(lines = ls)
                                            }
                                        },
                                        label = { Text("هل تقصد: $sugName؟") }
                                    )
                                }
                            }
                        }

                        line.ocrWarnings.forEach { w ->
                            Text("⚠ $w", color = StatusWarning, style = MaterialTheme.typography.bodySmall)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = line.quantity.toString(),
                                onValueChange = { v ->
                                    val q = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                                    viewModel.updateReviewDraft(activeIndex) { d ->
                                        val ls = d.lines.toMutableList()
                                        ls[lIdx] = ls[lIdx].copy(quantity = q)
                                        d.copy(lines = ls)
                                    }
                                },
                                label = { Text("الكمية") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = line.bonus.toString(),
                                onValueChange = { v ->
                                    val b = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                                    viewModel.updateReviewDraft(activeIndex) { d ->
                                        val ls = d.lines.toMutableList()
                                        ls[lIdx] = ls[lIdx].copy(bonus = b)
                                        d.copy(lines = ls)
                                    }
                                },
                                label = { Text("العرض") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { calendarLineIndex = lIdx },
                                modifier = Modifier.weight(1.3f).height(56.dp)
                            ) {
                                Text(line.expiryDate ?: "الانتهاء")
                            }
                        }

                        if (settings.enablePricing && line.unitPrice != null && matchedItem?.price != null && line.unitPrice != matchedItem.price) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("سعر الفاتورة ${line.unitPrice} ≠ ${matchedItem.price}", color = StatusWarning, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { viewModel.adoptInvoicePrice(matchedItem.id, line.unitPrice) }) {
                                    Text("اعتماد سعر الفاتورة")
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(
                                onClick = { pickingLineIndex = lIdx },
                                modifier = Modifier.weight(1f)
                            ) { Text("اختيار صنف") }
                            FilledTonalButton(
                                onClick = { creatingItemForLine = lIdx },
                                modifier = Modifier.weight(1f)
                            ) { Text("صنف جديد") }
                            IconButton(onClick = {
                                viewModel.updateReviewDraft(activeIndex) { d ->
                                    val ls = d.lines.toMutableList()
                                    ls.removeAt(lIdx)
                                    d.copy(lines = ls)
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف السطر", tint = StatusError)
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    enabled = validation.canSave,
                    onClick = { viewModel.saveSingleDraft(activeIndex) { if (drafts.size <= 1) onBack() } },
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("review_save_doc_btn")
                ) {
                    Text(if (validation.warnings.isEmpty()) "تأكيد وحفظ المستند" else "حفظ المستند مع التنبيهات")
                }
            }
        }
    }

    if (showPhotos) {
        InvoicePhotoViewerDialog(
            imagePaths = draft.imagePaths,
            onAddPhoto = {
                replacePhotoIndex = null
                addPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onReplacePhoto = { idx ->
                replacePhotoIndex = idx
                addPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDeletePhoto = { idx ->
                viewModel.updateReviewDraft(activeIndex) { d ->
                    val imgs = d.imagePaths.toMutableList()
                    if (idx in imgs.indices) imgs.removeAt(idx)
                    d.copy(imagePaths = imgs)
                }
            },
            onDismiss = { showPhotos = false }
        )
    }

    if (showDocDateCalendar) {
        ExpiryCalendarDialog(
            initialValue = draft.date,
            allowMonthOnly = false,
            onSelect = {
                viewModel.updateReviewDraft(activeIndex) { d -> d.copy(date = it) }
                showDocDateCalendar = false
            },
            onDismiss = { showDocDateCalendar = false }
        )
    }

    calendarLineIndex?.let { lIdx ->
        ExpiryCalendarDialog(
            initialValue = draft.lines.getOrNull(lIdx)?.expiryDate,
            onSelect = { exp ->
                viewModel.updateReviewDraft(activeIndex) { d ->
                    val ls = d.lines.toMutableList()
                    if (lIdx in ls.indices) ls[lIdx] = ls[lIdx].copy(expiryDate = exp)
                    d.copy(lines = ls)
                }
                calendarLineIndex = null
            },
            onDismiss = { calendarLineIndex = null }
        )
    }

    pickingLineIndex?.let { lIdx ->
        var q by remember { mutableStateOf("") }
        val scoped = items.filter {
            !it.isArchived && (draft.sectionKey.isNullOrBlank() || it.sectionKey == draft.sectionKey) &&
                (q.isBlank() || it.normalizedName.contains(ArabicNormalizer.normalizeArabic(q)))
        }
        AlertDialog(
            onDismissRequest = { pickingLineIndex = null },
            title = { Text("اختيار الصنف") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("بحث...") }, singleLine = true)
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(scoped, key = { it.id }) { item ->
                            ListItem(
                                headlineContent = { Text(item.name) },
                                supportingContent = { Text("الرصيد: ${item.balance}") },
                                modifier = Modifier.clickable {
                                    viewModel.updateReviewDraft(activeIndex) { d ->
                                        val ls = d.lines.toMutableList()
                                        ls[lIdx] = ls[lIdx].copy(matchedItemId = item.id, matchStatus = MatchStatus.MANUAL)
                                        d.copy(lines = ls)
                                    }
                                    pickingLineIndex = null
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickingLineIndex = null }) { Text("إغلاق") } }
        )
    }

    creatingItemForLine?.let { lIdx ->
        val line = draft.lines.getOrNull(lIdx)
        AddItemDialog(
            sections = sections,
            companies = companies.filter { !it.isArchived },
            initialSectionKey = draft.sectionKey ?: sections.firstOrNull()?.key.orEmpty(),
            settings = settings,
            onConfirm = { sec, name, bal, comp, price, barcode, exp ->
                viewModel.addItem(sec, name, bal, comp, price, barcode, exp) { newItemId ->
                    viewModel.updateReviewDraft(activeIndex) { d ->
                        val ls = d.lines.toMutableList()
                        if (lIdx in ls.indices) {
                            ls[lIdx] = ls[lIdx].copy(matchedItemId = newItemId, matchStatus = MatchStatus.MANUAL)
                        }
                        d.copy(lines = ls)
                    }
                }
                creatingItemForLine = null
            },
            onDismiss = { creatingItemForLine = null }
        )
        line?.let { }
    }

    if (showCustomerPicker) {
        AlertDialog(
            onDismissRequest = { showCustomerPicker = false },
            title = { Text("اختيار عميل سابق") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(allCustomerChoices) { (code, cname) ->
                        ListItem(
                            headlineContent = { Text(cname.ifBlank { "بدون اسم" }) },
                            supportingContent = { Text(if (code.isBlank()) "نقدي" else "رقم: $code") },
                            modifier = Modifier.clickable {
                                viewModel.updateReviewDraft(activeIndex) {
                                    it.copy(customerCode = code, customerName = cname)
                                }
                                showCustomerPicker = false
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCustomerPicker = false }) { Text("إغلاق") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualDocumentScreen(
    viewModel: MainViewModel,
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    customers: List<CustomerEntity>,
    documents: List<DocumentEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit
) {
    val today = remember { LocalDate.now() }
    var docType by remember {
        mutableStateOf(
            runCatching { DocumentType.valueOf(settings.lastManualDocType) }.getOrDefault(DocumentType.SALE)
        )
    }
    var sectionKey by remember {
        mutableStateOf(settings.lastManualSectionKey.ifBlank { sections.firstOrNull()?.key.orEmpty() })
    }
    var paymentType by remember { mutableStateOf(PaymentType.CASH) }
    var docNumber by remember { mutableStateOf(viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)) }
    var docDate by remember { mutableStateOf(today.toString()) }
    var customerCode by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var receivingBranch by remember { mutableStateOf("") }
    var tempNotice by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<ReviewLineUi>>(emptyList()) }

    var showMultiItemPicker by remember { mutableStateOf(false) }
    var showDocCalendar by remember { mutableStateOf(false) }
    var activeNumpadTarget by remember { mutableStateOf<Pair<Int, Boolean>?>(null) } // (lineIndex, isBonus)

    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }

    fun resetForNext() {
        docNumber = viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)
        customerCode = ""
        customerName = ""
        receivingBranch = ""
        tempNotice = ""
        lines = emptyList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("إدخال مستند يدوي") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        docNumber = viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)
                    }) { Text("الرقم التالي") }
                }
            )
        },
        bottomBar = {
            activeNumpadTarget?.let { (idx, isBonus) ->
                val line = lines.getOrNull(idx)
                if (line != null) {
                    val currentStr = if (isBonus) line.bonus.toString() else line.quantity.toString()
                    InAppNumericKeypad(
                        title = if (isBonus) "العرض (${line.readName})" else "الكمية (${line.readName})",
                        currentValue = currentStr,
                        onValueChange = { next ->
                            val v = next.toIntOrNull() ?: 0
                            lines = lines.toMutableList().also {
                                it[idx] = if (isBonus) line.copy(bonus = v) else line.copy(quantity = v)
                            }
                        },
                        onDone = { activeNumpadTarget = null }
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("نوع المستند", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DocumentType.entries) { t ->
                        FilterChip(
                            selected = docType == t,
                            onClick = {
                                docType = t
                                docNumber = viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)
                            },
                            label = { Text(t.arabicLabel) }
                        )
                    }
                }
            }

            if (docType != DocumentType.TRANSFER) {
                item {
                    Text("القسم", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sections) { s ->
                            FilterChip(
                                selected = sectionKey == s.key,
                                onClick = {
                                    sectionKey = s.key
                                    docNumber = viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)
                                },
                                label = { Text(s.displayName) }
                            )
                        }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(PaymentType.CASH, PaymentType.CREDIT)) { pt ->
                            FilterChip(
                                selected = paymentType == pt,
                                onClick = {
                                    paymentType = pt
                                    docNumber = viewModel.suggestNextDocNumber(docType, sectionKey, paymentType)
                                },
                                label = { Text(pt.arabicLabel) }
                            )
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = docNumber,
                        onValueChange = { docNumber = it },
                        label = { Text("رقم المستند") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { showDocCalendar = true },
                        modifier = Modifier.weight(1f).height(56.dp)
                    ) { Text(docDate) }
                }
            }

            item {
                if (docType == DocumentType.TRANSFER) {
                    OutlinedTextField(
                        value = receivingBranch,
                        onValueChange = { receivingBranch = it },
                        label = { Text("الفرع المستقبل") },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customerCode,
                            onValueChange = { code ->
                                customerCode = code
                                customers.firstOrNull { it.code == code.trim() }?.let { customerName = it.name }
                            },
                            label = { Text("رقم العميل") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("اسم العميل") },
                            modifier = Modifier.weight(1.5f)
                        )
                    }
                    if (docType == DocumentType.RETURN && settings.returnTempNoticeEnabled) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = tempNotice,
                            onValueChange = { tempNotice = it },
                            label = { Text("رقم الإشعار المؤقت") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = { showMultiItemPicker = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("manual_pick_items_btn")
                ) {
                    Icon(Icons.Default.PlaylistAdd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("اختيار عدة أصناف دفعة واحدة (${lines.size})")
                }
            }

            itemsIndexed(lines) { idx, line ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(line.readName, fontWeight = FontWeight.Bold)
                            Text(line.expiryDate ?: "بدون تاريخ", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppNumericField(
                                label = "الكمية",
                                value = line.quantity.toString(),
                                isActive = activeNumpadTarget == (idx to false),
                                onClick = { activeNumpadTarget = idx to false },
                                modifier = Modifier.weight(1f)
                            )
                            AppNumericField(
                                label = "العرض",
                                value = line.bonus.toString(),
                                isActive = activeNumpadTarget == (idx to true),
                                onClick = { activeNumpadTarget = idx to true },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                lines = lines.toMutableList().also { it.removeAt(idx) }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف", tint = StatusError)
                            }
                        }
                    }
                }
            }

            item {
                val draft = ReviewDocumentUi(
                    jobId = null,
                    imagePaths = emptyList(),
                    type = docType,
                    sectionKey = if (docType == DocumentType.TRANSFER) "" else sectionKey,
                    number = docNumber,
                    date = docDate,
                    paymentType = if (docType == DocumentType.TRANSFER) PaymentType.UNSPECIFIED else paymentType,
                    customerCode = customerCode,
                    customerName = customerName,
                    receivingBranch = receivingBranch,
                    tempNoticeNumber = tempNotice,
                    lines = lines
                )
                val valRes = viewModel.validateDraft(draft)
                if (valRes.errors.isNotEmpty()) {
                    Text(valRes.errors.first().messageAr, color = StatusError, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = valRes.canSave,
                        onClick = {
                            viewModel.setReviewDrafts(listOf(draft))
                            viewModel.saveSingleDraft(0) {
                                onBack()
                            }
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text("حفظ") }
                    FilledTonalButton(
                        enabled = valRes.canSave,
                        onClick = {
                            viewModel.setReviewDrafts(listOf(draft))
                            viewModel.saveSingleDraft(0) {
                                resetForNext()
                            }
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text("حفظ + جديد") }
                }
            }
        }
    }

    if (showDocCalendar) {
        ExpiryCalendarDialog(
            initialValue = docDate,
            allowMonthOnly = false,
            onSelect = { docDate = it; showDocCalendar = false },
            onDismiss = { showDocCalendar = false }
        )
    }

    if (showMultiItemPicker) {
        val selectedBatchRows = remember { mutableStateListOf<Pair<ItemEntity, String?>>() }
        var q by remember { mutableStateOf("") }
        val scoped = items.filter {
            !it.isArchived &&
                (docType == DocumentType.TRANSFER || it.sectionKey == sectionKey) &&
                (q.isBlank() || it.normalizedName.contains(ArabicNormalizer.normalizeArabic(q)))
        }

        AlertDialog(
            onDismissRequest = { showMultiItemPicker = false },
            title = { Text("اختيار أصناف ودفعات") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("بحث...") }, singleLine = true)
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                        scoped.forEach { item ->
                            val validBatches = batchesByItem[item.id].orEmpty().filter {
                                !it.isHidden && it.quantity > 0 && !com.elias.makhazen.domain.date.ExpiryDateParser.isExpired(it.expiryDate, today)
                            }
                            if (validBatches.isEmpty()) {
                                item(key = "i_${item.id}") {
                                    val pair = item to null
                                    val checked = pair in selectedBatchRows
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            if (checked) selectedBatchRows.remove(pair) else selectedBatchRows.add(pair)
                                        },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(checked = checked, onCheckedChange = {
                                            if (it) selectedBatchRows.add(pair) else selectedBatchRows.remove(pair)
                                        })
                                        Text("${item.name} (الرصيد: ${item.balance})")
                                    }
                                }
                            } else {
                                items(validBatches, key = { "b_${it.id}" }) { b ->
                                    val pair = item to b.expiryDate
                                    val checked = pair in selectedBatchRows
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            if (checked) selectedBatchRows.remove(pair) else selectedBatchRows.add(pair)
                                        },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(checked = checked, onCheckedChange = {
                                            if (it) selectedBatchRows.add(pair) else selectedBatchRows.remove(pair)
                                        })
                                        Text("${item.name} — انتهاء ${b.expiryDate} (متاح ${b.quantity})")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val added = selectedBatchRows.map { (item, exp) ->
                        ReviewLineUi(
                            readName = item.name,
                            matchedItemId = item.id,
                            matchStatus = MatchStatus.MANUAL,
                            quantity = 1,
                            bonus = 0,
                            expiryDate = exp,
                            unitPrice = item.price
                        )
                    }
                    lines = lines + added
                    showMultiItemPicker = false
                }) { Text("إضافة (${selectedBatchRows.size})") }
            },
            dismissButton = { TextButton(onClick = { showMultiItemPicker = false }) { Text("إلغاء") } }
        )
    }
}
