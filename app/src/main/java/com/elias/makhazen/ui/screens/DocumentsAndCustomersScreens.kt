package com.elias.makhazen.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.ExpiryCalendarDialog
import com.elias.makhazen.ui.components.InvoicePhotoViewerDialog
import com.elias.makhazen.ui.components.StatusPill
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusInfo
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import java.time.LocalDate

@Composable
fun DocumentsHistoryScreen(
    documents: List<DocumentEntity>,
    documentLines: List<DocumentLineEntity>,
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    settings: AppSettingsState,
    onEditDocument: (DocumentEntity) -> Unit,
    onDeleteDocument: (Long) -> Unit,
    onExportDocuments: (List<DocumentEntity>) -> Unit
) {
    val today = remember { LocalDate.now() }
    var search by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf<DocumentType?>(null) }
    var filterSection by remember { mutableStateOf<String?>(null) }
    var filterPayment by remember { mutableStateOf<PaymentType?>(null) }
    var fromDate by remember { mutableStateOf(today.minusDays(30).toString()) }
    var toDate by remember { mutableStateOf(today.toString()) }
    var pickDateField by remember { mutableStateOf<String?>(null) }
    var viewingDocPhotos by remember { mutableStateOf<List<String>?>(null) }
    var detailDoc by remember { mutableStateOf<DocumentEntity?>(null) }

    val sectionMap = remember(sections) { sections.associate { it.key to it.displayName } }
    val linesByDoc = remember(documentLines) { documentLines.groupBy { it.documentId } }
    val itemsMap = remember(items) { items.associateBy { it.id } }

    val filtered = remember(documents, search, filterType, filterSection, filterPayment, fromDate, toDate) {
        val norm = ArabicNormalizer.normalizeArabic(search)
        val fromLd = ExpiryDateParser.parseDocumentDate(fromDate)
        val toLd = ExpiryDateParser.parseDocumentDate(toDate)
        documents.filter { d ->
            if (filterType != null && d.type != filterType) return@filter false
            if (filterSection != null && d.sectionKey != filterSection) return@filter false
            if (filterPayment != null && d.paymentType != filterPayment) return@filter false
            val dDate = ExpiryDateParser.parseDocumentDate(d.date)
            if (fromLd != null && dDate != null && dDate.isBefore(fromLd)) return@filter false
            if (toLd != null && dDate != null && dDate.isAfter(toLd)) return@filter false
            if (norm.isEmpty()) true
            else d.number.contains(search, ignoreCase = true) ||
                ArabicNormalizer.normalizeArabic(d.customerName).contains(norm) ||
                d.customerCode.contains(search, ignoreCase = true) ||
                ArabicNormalizer.normalizeArabic(d.receivingBranch).contains(norm)
        }.sortedWith(compareByDescending<DocumentEntity> { it.date }.thenByDescending { it.createdAt })
    }

    val groupedByDay = remember(filtered) { filtered.groupBy { it.date } }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("بحث برقم الفاتورة أو العميل...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(
                    onClick = { onExportDocuments(filtered) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = "تصدير")
                }
            }

            // Period presets & calendar
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    AssistChip(onClick = { fromDate = today.toString(); toDate = today.toString() }, label = { Text("اليوم") })
                }
                item {
                    AssistChip(onClick = { fromDate = today.minusDays(7).toString(); toDate = today.toString() }, label = { Text("7 أيام") })
                }
                item {
                    AssistChip(onClick = { fromDate = today.withDayOfMonth(1).toString(); toDate = today.toString() }, label = { Text("هذا الشهر") })
                }
                item {
                    AssistChip(onClick = { fromDate = "2000-01-01"; toDate = today.plusYears(1).toString() }, label = { Text("الكل") })
                }
                item {
                    OutlinedButton(onClick = { pickDateField = "from" }) { Text("من: $fromDate") }
                }
                item {
                    OutlinedButton(onClick = { pickDateField = "to" }) { Text("إلى: $toDate") }
                }
            }

            // Type / Section / Payment filters
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected = filterType == null, onClick = { filterType = null }, label = { Text("كل الأنواع") })
                }
                items(DocumentType.entries) { t ->
                    FilterChip(
                        selected = filterType == t,
                        onClick = { filterType = if (filterType == t) null else t },
                        label = { Text(t.arabicLabel) }
                    )
                }
                items(sections) { s ->
                    FilterChip(
                        selected = filterSection == s.key,
                        onClick = { filterSection = if (filterSection == s.key) null else s.key },
                        label = { Text(s.displayName) }
                    )
                }
                items(listOf(PaymentType.CASH, PaymentType.CREDIT)) { pt ->
                    FilterChip(
                        selected = filterPayment == pt,
                        onClick = { filterPayment = if (filterPayment == pt) null else pt },
                        label = { Text(pt.arabicLabel) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("لا توجد مستندات مطابقة", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedByDay.forEach { (day, docsInDay) ->
                    item(key = "day_$day") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(day, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text("${docsInDay.size} مستند", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(docsInDay, key = { it.id }) { doc ->
                        val lines = linesByDoc[doc.id].orEmpty()
                        val secLabel = if (doc.sectionKey.isBlank()) "عام" else (sectionMap[doc.sectionKey] ?: doc.sectionKey)
                        val color = when (doc.type) {
                            DocumentType.SALE -> MaterialTheme.colorScheme.primary
                            DocumentType.RETURN -> StatusSuccess
                            DocumentType.COMPENSATION -> StatusWarning
                            DocumentType.TRANSFER -> StatusInfo
                        }
                        val docTotalValue = if (settings.enablePricing) {
                            lines.sumOf {
                                val q = InventoryRules.effectiveLineQuantity(it.quantity, it.bonus)
                                q * (it.unitPrice ?: itemsMap[it.itemId]?.price ?: 0.0)
                            }
                        } else 0.0

                        ElevatedCard(
                            onClick = { detailDoc = doc },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${doc.type.arabicLabel} #${doc.number}", fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (doc.imagePaths.isNotBlank()) {
                                            IconButton(
                                                onClick = { viewingDocPhotos = doc.imagePaths.split("|").filter { it.isNotBlank() } },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Default.Image, contentDescription = "عرض الصور", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        StatusPill(secLabel, color)
                                    }
                                }
                                val sub = if (doc.type == DocumentType.TRANSFER) {
                                    "إلى فرع: ${doc.receivingBranch.ifBlank { "—" }}"
                                } else {
                                    "${doc.paymentType.arabicLabel} • ${doc.customerName.ifBlank { "عميل غير مسمى" }} ${if (doc.customerCode.isNotBlank()) "(${doc.customerCode})" else ""}"
                                }
                                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "الأصناف: ${lines.size}" + if (settings.enablePricing) " • القيمة: %.2f".format(docTotalValue) else "",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pickDateField?.let { field ->
        ExpiryCalendarDialog(
            initialValue = if (field == "from") fromDate else toDate,
            allowMonthOnly = false,
            onSelect = { d ->
                if (field == "from") fromDate = d else toDate = d
                pickDateField = null
            },
            onDismiss = { pickDateField = null }
        )
    }

    viewingDocPhotos?.let { paths ->
        InvoicePhotoViewerDialog(imagePaths = paths, onDismiss = { viewingDocPhotos = null })
    }

    detailDoc?.let { doc ->
        val lines = linesByDoc[doc.id].orEmpty()
        AlertDialog(
            onDismissRequest = { detailDoc = null },
            title = { Text("${doc.type.arabicLabel} #${doc.number}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("التاريخ: ${doc.date}")
                    if (doc.customerName.isNotBlank()) Text("العميل: ${doc.customerName} (${doc.customerCode})")
                    if (doc.tempNoticeNumber.isNotBlank()) Text("الإشعار المؤقت: ${doc.tempNoticeNumber}")
                    HorizontalDivider()
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(lines) { l ->
                            val itemName = itemsMap[l.itemId]?.name ?: l.readName
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(itemName, modifier = Modifier.weight(1f))
                                Text("${l.quantity} + ${l.bonus}", fontFamily = MonoFontFamily)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onEditDocument(doc)
                    detailDoc = null
                }) { Text("تعديل") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteDocument(doc.id)
                    detailDoc = null
                }) { Text("حذف وعكس الأثر", color = StatusError) }
            }
        )
    }
}

@Composable
fun CustomersScreen(
    customers: List<CustomerEntity>,
    documents: List<DocumentEntity>,
    documentLines: List<DocumentLineEntity>,
    items: List<ItemEntity>,
    settings: AppSettingsState
) {
    var search by remember { mutableStateOf("") }
    var selectedCustomerKey by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Combine registered customers with cash customers extracted from saved documents
    val mergedCustomers = remember(customers, documents) {
        val map = linkedMapOf<String, Triple<String, String, Int>>() // key -> (code, name, docCount)
        documents.filter { it.type != DocumentType.TRANSFER }.forEach { doc ->
            val key = if (doc.customerCode.isNotBlank()) "C:${doc.customerCode}" else "N:${ArabicNormalizer.normalizeArabic(doc.customerName)}"
            if (key == "N:") return@forEach
            val prev = map[key]
            map[key] = Triple(
                doc.customerCode.ifBlank { prev?.first.orEmpty() },
                doc.customerName.ifBlank { prev?.second.orEmpty() },
                (prev?.third ?: 0) + 1
            )
        }
        customers.forEach { c ->
            val key = if (c.code.isNotBlank()) "C:${c.code}" else "N:${c.normalizedName}"
            if (key !in map) {
                map[key] = Triple(c.code, c.name, 0)
            }
        }
        map.values.toList().sortedByDescending { it.third }
    }

    val filtered = remember(mergedCustomers, search) {
        val norm = ArabicNormalizer.normalizeArabic(search)
        mergedCustomers.filter { (code, name, _) ->
            norm.isEmpty() || ArabicNormalizer.normalizeArabic(name).contains(norm) || code.contains(search, ignoreCase = true)
        }
    }

    if (selectedCustomerKey != null) {
        val (code, name) = selectedCustomerKey!!
        CustomerDetailReport(
            code = code,
            name = name,
            documents = documents,
            documentLines = documentLines,
            items = items,
            settings = settings,
            onBack = { selectedCustomerKey = null }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("بحث في العملاء (نقدي وآجل)...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("لا يوجد عملاء مسجلون بعد", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered) { (code, name, count) ->
                    ElevatedCard(
                        onClick = { selectedCustomerKey = code to name },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(name.ifBlank { "عميل بدون اسم" }, fontWeight = FontWeight.Bold)
                                Text(
                                    if (code.isBlank()) "عميل نقدي مستخرج من الفواتير" else "رقم العميل: $code",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill("$count مستند", MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomerDetailReport(
    code: String,
    name: String,
    documents: List<DocumentEntity>,
    documentLines: List<DocumentLineEntity>,
    items: List<ItemEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit
) {
    val itemsMap = remember(items) { items.associateBy { it.id } }
    val customerDocs = remember(documents, code, name) {
        val normName = ArabicNormalizer.normalizeArabic(name)
        documents.filter {
            (code.isNotBlank() && it.customerCode == code) ||
                (normName.isNotBlank() && ArabicNormalizer.normalizeArabic(it.customerName) == normName)
        }
    }
    val docIds = remember(customerDocs) { customerDocs.map { it.id }.toSet() }
    val docById = remember(customerDocs) { customerDocs.associateBy { it.id } }
    val custLines = remember(documentLines, docIds) { documentLines.filter { it.documentId in docIds } }

    var soldQty = 0
    var returnQty = 0
    val byCompany = mutableMapOf<String, Int>()
    val byItem = mutableMapOf<Long, Int>()

    custLines.forEach { l ->
        val doc = docById[l.documentId] ?: return@forEach
        val eff = InventoryRules.effectiveLineQuantity(l.quantity, l.bonus)
        if (doc.type == DocumentType.SALE) {
            soldQty += eff
            byItem[l.itemId] = (byItem[l.itemId] ?: 0) + eff
            val comp = itemsMap[l.itemId]?.companyName ?: "بدون شركة"
            byCompany[comp] = (byCompany[comp] ?: 0) + eff
        } else if (doc.type == DocumentType.RETURN) {
            returnQty += eff
        }
    }
    val returnRatio = if (soldQty > 0) (returnQty.toDouble() / soldQty.toDouble()) * 100.0 else 0.0

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name.ifBlank { code }) },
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("إجمالي المبيعات (وحدة): $soldQty", fontWeight = FontWeight.Bold)
                        Text("إجمالي المرتجعات: $returnQty (نسبة المرتجع: %.1f%%)".format(returnRatio), color = if (returnRatio > 15) StatusError else MaterialTheme.colorScheme.onSurface)
                        Text("عدد الفواتير: ${customerDocs.size}")
                    }
                }
            }
            if (settings.enableCompanies && byCompany.isNotEmpty()) {
                item { Text("التفصيل حسب الشركة", style = MaterialTheme.typography.titleMedium) }
                items(byCompany.entries.sortedByDescending { it.value }) { (comp, qty) ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(comp)
                        Text("$qty وحدة", fontFamily = MonoFontFamily)
                    }
                }
            }
            item { Text("الأصناف الأكثر شراءً", style = MaterialTheme.typography.titleMedium) }
            items(byItem.entries.sortedByDescending { it.value }.take(20)) { (itemId, qty) ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(itemsMap[itemId]?.name ?: "#$itemId", modifier = Modifier.weight(1f))
                    Text("$qty", fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider()
            }
        }
    }
}
