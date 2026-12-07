package com.elias.makhazen.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.excel.TabularImporter
import com.elias.makhazen.data.repository.WarehouseRepository
import com.elias.makhazen.domain.matching.ItemMatcher
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.ExpiryCalendarDialog
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusWarning
import com.elias.makhazen.ui.viewmodel.MainViewModel
import com.elias.makhazen.ui.viewmodel.ReviewDocumentUi
import com.elias.makhazen.ui.viewmodel.ReviewLineUi
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportCenterScreen(
    viewModel: MainViewModel,
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    onOpenInvoiceInReview: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf("inventory") } // inventory, unified, invoice
    var parsedTable by remember { mutableStateOf<TabularImporter.ParsedTable?>(null) }
    var fileName by remember { mutableStateOf("") }
    var duplicateHashWarning by remember { mutableStateOf<ImportRecordEntity?>(null) }

    // Inventory import state
    var mapping by remember { mutableStateOf<TabularImporter.ColumnMapping?>(null) }
    var targetSectionKey by remember { mutableStateOf(sections.firstOrNull()?.key.orEmpty()) }
    var saveMode by remember { mutableStateOf(ImportSaveMode.ADD) }

    // Unified import preview
    var unifiedPreview by remember { mutableStateOf<List<TabularImporter.UnifiedRow>>(emptyList()) }

    // Invoice import preview
    var invoicePreview by remember { mutableStateOf<TabularImporter.InvoiceImportPreview?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val docName = DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment ?: "import.xlsx"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
                val table = TabularImporter.parseBytes(docName, bytes)
                fileName = docName
                parsedTable = table
                duplicateHashWarning = viewModel.repo.findImportByHash(table.sha256Hash)

                when (mode) {
                    "inventory" -> {
                        mapping = TabularImporter.detectInventoryColumns(table.rows)
                    }
                    "unified" -> {
                        unifiedPreview = TabularImporter.parseUnifiedRows(table.rows, items.map { it.name })
                    }
                    "invoice" -> {
                        invoicePreview = TabularImporter.parseInvoiceExcel(
                            fileName = docName,
                            rows = table.rows,
                            sections = sections.map { it.key to it.displayName },
                            itemDescriptors = viewModel.buildItemDescriptors()
                        )
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الاستيراد من Excel و CSV") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(selected = mode == "inventory", onClick = { mode = "inventory"; parsedTable = null }, label = { Text("استيراد المخزون") })
                    }
                    item {
                        FilterChip(selected = mode == "unified", onClick = { mode = "unified"; parsedTable = null }, label = { Text("استيراد موحّد") })
                    }
                    item {
                        FilterChip(selected = mode == "invoice", onClick = { mode = "invoice"; parsedTable = null }, label = { Text("استيراد فاتورة Excel") })
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        filePicker.launch(arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "text/csv",
                            "text/comma-separated-values",
                            "*/*"
                        ))
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار ملف (xlsx / xls / csv)")
                }
            }

            duplicateHashWarning?.let { prev ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = StatusWarning.copy(alpha = 0.14f))) {
                        Text(
                            "⚠ تنبيه: هذا الملف (${prev.fileName}) تم استيراده مسبقاً بنفس البصمة!",
                            color = StatusWarning,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (mode == "inventory" && parsedTable != null && mapping != null) {
                val tbl = parsedTable!!
                val m = mapping!!
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("الملف: $fileName (${tbl.rows.size} صف)", fontWeight = FontWeight.Bold)
                            if (m.isAmbiguous) {
                                Text("تعذر الجزم بالأعمدة تلقائياً — اختر عمود الاسم وعمود الرصيد:", color = StatusWarning)
                            }
                            val colCount = tbl.rows.maxOfOrNull { it.size } ?: 0
                            Text("عمود الاسم:")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items((0 until colCount).toList()) { c ->
                                    FilterChip(
                                        selected = m.nameCol == c,
                                        onClick = { mapping = m.copy(nameCol = c, isAmbiguous = false) },
                                        label = { Text(tbl.rows.firstOrNull()?.getOrNull(c)?.ifBlank { "عمود ${c + 1}" } ?: "عمود ${c + 1}") }
                                    )
                                }
                            }
                            Text("عمود الرصيد:")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items((0 until colCount).toList()) { c ->
                                    FilterChip(
                                        selected = m.qtyCol == c,
                                        onClick = { mapping = m.copy(qtyCol = c, isAmbiguous = false) },
                                        label = { Text(tbl.rows.firstOrNull()?.getOrNull(c)?.ifBlank { "عمود ${c + 1}" } ?: "عمود ${c + 1}") }
                                    )
                                }
                            }
                            Text("القسم المستهدف:")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(sections) { s ->
                                    FilterChip(
                                        selected = targetSectionKey == s.key,
                                        onClick = { targetSectionKey = s.key },
                                        label = { Text(s.displayName) }
                                    )
                                }
                            }
                            Text("وضع الرصيد:")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf(ImportSaveMode.ADD, ImportSaveMode.REPLACE)) { sm ->
                                    FilterChip(selected = saveMode == sm, onClick = { saveMode = sm }, label = { Text(sm.arabicLabel) })
                                }
                            }
                            Button(
                                enabled = m.nameCol != null && m.qtyCol != null && targetSectionKey.isNotEmpty(),
                                onClick = {
                                    scope.launch {
                                        val start = if (m.hasHeaderRow) 1 else 0
                                        val rowsToSave = tbl.rows.drop(start).mapNotNull { r ->
                                            val name = r.getOrNull(m.nameCol!!)?.trim().orEmpty()
                                            if (name.isEmpty()) return@mapNotNull null
                                            val qty = ArabicNormalizer.toLatinDigits(r.getOrNull(m.qtyCol!!).orEmpty())
                                                .toDoubleOrNull()?.toInt()?.coerceAtLeast(0) ?: 0
                                            val exp = m.expiryCol?.let { r.getOrNull(it)?.trim()?.ifEmpty { null } }
                                            WarehouseRepository.ImportItemRow(
                                                sectionKey = targetSectionKey,
                                                companyName = null,
                                                itemName = name,
                                                quantity = qty,
                                                expiryDate = exp
                                            )
                                        }
                                        viewModel.repo.applyInventoryImport(fileName, tbl.sha256Hash, "inventory", rowsToSave, saveMode)
                                        viewModel.emitMessage("تم استيراد ${rowsToSave.size} صنف مع حفظ لقطة تراجع")
                                        onBack()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("تنفيذ الاستيراد") }
                        }
                    }
                }
            }

            if (mode == "unified" && parsedTable != null) {
                item {
                    Text("معاينة الاستيراد الموحّد (القسم | الشركة | الصنف | الرصيد | الانتهاء): ${unifiedPreview.size} صف", fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ImportSaveMode.entries) { sm ->
                            FilterChip(selected = saveMode == sm, onClick = { saveMode = sm }, label = { Text(sm.arabicLabel) })
                        }
                    }
                }
                items(unifiedPreview.take(40)) { r ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("${r.sectionName} / ${r.companyName ?: "—"} / ${r.itemName}", fontWeight = FontWeight.Bold)
                            Text("الرصيد: ${r.balance}" + (r.expiryDate?.let { " | الانتهاء: $it" } ?: ""))
                            if (r.similarExistingSuggestions.isNotEmpty()) {
                                Text("هل تقصد: ${r.similarExistingSuggestions.joinToString("، ")}؟ (لن يُدمج تلقائياً)", color = StatusWarning, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                item {
                    Button(
                        enabled = unifiedPreview.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                val secMap = sections.associateBy { ArabicNormalizer.normalizeArabic(it.displayName) }.toMutableMap()
                                val rowsToSave = mutableListOf<WarehouseRepository.ImportItemRow>()
                                for (row in unifiedPreview) {
                                    val secNorm = ArabicNormalizer.normalizeArabic(row.sectionName)
                                    val sec = secMap[secNorm] ?: viewModel.repo.addSection(row.sectionName).also { secMap[secNorm] = it }
                                    rowsToSave += WarehouseRepository.ImportItemRow(
                                        sectionKey = sec.key,
                                        companyName = row.companyName,
                                        itemName = row.itemName,
                                        quantity = row.balance,
                                        expiryDate = row.expiryDate
                                    )
                                }
                                viewModel.repo.applyInventoryImport(fileName, parsedTable!!.sha256Hash, "unified", rowsToSave, saveMode)
                                viewModel.emitMessage("تم الاستيراد الموحّد (${rowsToSave.size} سطر) مع لقطة تراجع")
                                onBack()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("تأكيد وحفظ الاستيراد الموحّد") }
                }
            }

            if (mode == "invoice" && invoicePreview != null) {
                val inv = invoicePreview!!
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("استيراد فاتورة: $fileName", fontWeight = FontWeight.Bold)
                            inv.inferenceNotes.forEach { n ->
                                Text("ℹ $n", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("النوع: ${inv.type?.arabicLabel ?: "غير محدد"} | السطور: ${inv.lines.size}")
                            Button(
                                onClick = {
                                    val descriptors = viewModel.buildItemDescriptors()
                                    val reviewLines = inv.lines.map { l ->
                                        val m = ItemMatcher.matchItem(l.name, inv.sectionKey, descriptors)
                                        ReviewLineUi(
                                            readName = l.name,
                                            matchedItemId = m.matchedItemId,
                                            matchStatus = m.status,
                                            candidates = m.candidates,
                                            quantity = l.quantity,
                                            bonus = l.bonus,
                                            expiryDate = l.expiryDate
                                        )
                                    }
                                    viewModel.setReviewDrafts(
                                        listOf(
                                            ReviewDocumentUi(
                                                jobId = null,
                                                imagePaths = emptyList(),
                                                type = inv.type,
                                                sectionKey = inv.sectionKey,
                                                number = inv.number,
                                                date = inv.date.ifBlank { LocalDate.now().toString() },
                                                paymentType = inv.paymentType,
                                                customerCode = inv.customerCode,
                                                customerName = inv.customerName,
                                                receivingBranch = inv.receivingBranch,
                                                tempNoticeNumber = "",
                                                extractionWarnings = inv.inferenceNotes,
                                                lines = reviewLines
                                            )
                                        )
                                    )
                                    onOpenInvoiceInReview()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("فتح في شاشة المراجعة") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomingAdminScreen(
    viewModel: MainViewModel,
    entries: List<IncomingEntryEntity>,
    items: List<ItemEntity>,
    sections: List<SectionEntity>,
    onRequestSensitiveAction: (String, () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedEntryId by remember { mutableStateOf<Long?>(null) }
    var showNewEntry by remember { mutableStateOf(false) }

    val selectedEntry = entries.firstOrNull { it.id == selectedEntryId }
    if (selectedEntry != null) {
        val lines by viewModel.repo.observeIncomingLines(selectedEntry.id).collectAsState(initial = emptyList())
        var editingLine by remember { mutableStateOf<IncomingLineEntity?>(null) }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("وارد إدارة #${selectedEntry.entryNumber}") },
                    navigationIcon = {
                        IconButton(onClick = { selectedEntryId = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                        }
                    }
                )
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(lines, key = { it.id }) { line ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(line.itemName, fontWeight = FontWeight.Bold)
                                Text("الكمية: ${line.quantity} | الانتهاء: ${line.expiryDate ?: "—"}")
                            }
                            TextButton(onClick = {
                                onRequestSensitiveAction("تعديل سطر وارد الإدارة") {
                                    editingLine = line
                                }
                            }) { Text("تعديل") }
                        }
                    }
                }
            }
        }

        editingLine?.let { line ->
            var newItemId by remember { mutableStateOf(line.itemId) }
            var newQty by remember { mutableStateOf(line.quantity.toString()) }
            var newExp by remember { mutableStateOf(line.expiryDate.orEmpty()) }
            var showCal by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { editingLine = null },
                title = { Text("تعديل سطر الوارد") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(items.filter { !it.isArchived }.take(30)) { itItem ->
                                FilterChip(selected = newItemId == itItem.id, onClick = { newItemId = itItem.id }, label = { Text(itItem.name) })
                            }
                        }
                        OutlinedTextField(value = newQty, onValueChange = { newQty = it.filter { c -> c.isDigit() } }, label = { Text("الكمية") })
                        OutlinedButton(onClick = { showCal = true }) { Text("الانتهاء: ${newExp.ifBlank { "اختر" }}") }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            viewModel.repo.updateIncomingLine(line.id, selectedEntry.id, newItemId, newQty.toIntOrNull() ?: 0, newExp.ifBlank { null })
                            viewModel.emitMessage("تم تعديل سطر الوارد ومزامنة الدفعات")
                            editingLine = null
                        }
                    }) { Text("حفظ") }
                },
                dismissButton = { TextButton(onClick = { editingLine = null }) { Text("إلغاء") } }
            )
            if (showCal) {
                ExpiryCalendarDialog(initialValue = newExp.ifBlank { null }, onSelect = { newExp = it; showCal = false }, onDismiss = { showCal = false })
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الوارد من الإدارة") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewEntry = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("تسجيل وارد جديد") }
            )
        }
    ) { padding ->
        if (entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("لا توجد واردات مسجلة من الإدارة")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(entries, key = { it.id }) { e ->
                    ElevatedCard(onClick = { selectedEntryId = e.id }, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("وارد #${e.entryNumber}", fontWeight = FontWeight.Bold)
                                Text("${e.date} • ${e.sourceNote.ifBlank { "الإدارة" }}", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronLeft, contentDescription = null)
                        }
                    }
                }
            }
        }
    }

    if (showNewEntry) {
        var entryNo by remember { mutableStateOf((entries.size + 1).toString()) }
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var note by remember { mutableStateOf("") }
        var pickedItem by remember { mutableStateOf(items.firstOrNull { !it.isArchived }) }
        var qty by remember { mutableStateOf("10") }
        var exp by remember { mutableStateOf(LocalDate.now().plusYears(1).toString().substring(0, 7)) }
        val draftLines = remember { mutableStateListOf<WarehouseRepository.IncomingLineDraft>() }

        AlertDialog(
            onDismissRequest = { showNewEntry = false },
            title = { Text("تسجيل وارد من الإدارة") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedTextField(value = entryNo, onValueChange = { entryNo = it }, label = { Text("رقم الوارد") })
                        OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("التاريخ") })
                        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة") })
                    }
                    item {
                        Text("إضافة صنف للوارد:", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(items.filter { !it.isArchived }.take(30)) { itItem ->
                                FilterChip(selected = pickedItem?.id == itItem.id, onClick = { pickedItem = itItem }, label = { Text(itItem.name) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = qty, onValueChange = { qty = it.filter { c -> c.isDigit() } }, label = { Text("الكمية") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = exp, onValueChange = { exp = it }, label = { Text("الانتهاء") }, modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = {
                            val it = pickedItem ?: return@TextButton
                            val q = qty.toIntOrNull() ?: 0
                            if (q > 0) draftLines += WarehouseRepository.IncomingLineDraft(it.id, it.name, it.sectionKey, q, exp)
                        }) { Text("+ إضافة سطر (${draftLines.size})") }
                    }
                    items(draftLines) { dl ->
                        Text("• ${dl.itemName}: ${dl.quantity} (${dl.expiryDate})")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = draftLines.isNotEmpty() && entryNo.isNotBlank(),
                    onClick = {
                        scope.launch {
                            viewModel.repo.saveIncomingEntry(entryNo, date, note, draftLines.toList())
                            viewModel.emitMessage("تم حفظ الوارد وتحديث الدفعات")
                            showNewEntry = false
                        }
                    }
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showNewEntry = false }) { Text("إلغاء") } }
        )
    }
}
