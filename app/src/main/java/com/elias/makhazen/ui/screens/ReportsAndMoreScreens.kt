package com.elias.makhazen.ui.screens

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.elias.makhazen.MakhazenApp
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.excel.XlsxCodec
import com.elias.makhazen.data.export.ReportExporter
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.data.prefs.PortableSettings
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.reports.ReportCalculator
import com.elias.makhazen.domain.stocktake.StocktakeCalculator
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.StatusPill
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import com.elias.makhazen.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

data class MoreMenuItem(val id: String, val group: String, val title: String, val subtitle: String)

val MORE_MENU_CATALOG = listOf(
    MoreMenuItem("attention_expiring", "تحتاج انتباهك", "قريبة الانتهاء", "دفعات تقترب من تاريخ الصلاحية"),
    MoreMenuItem("attention_expired", "تحتاج انتباهك", "المنتهية", "الدفعات والأصناف المنتهية صلاحيتها"),
    MoreMenuItem("attention_low_stock", "تحتاج انتباهك", "على وشك النفاذ", "أصناف وصلت للحد الأدنى (دون المنتهي)"),
    MoreMenuItem("attention_today", "تحتاج انتباهك", "ماذا أفعل اليوم؟", "ملخص المهام والأولويات اليومية"),
    MoreMenuItem("docs_archive", "المستندات", "الأرشيف والسجل", "عرض المستندات المحفوظة"),
    MoreMenuItem("docs_return_notices", "المستندات", "إشعارات المرتجع", "متابعة أرقام الإشعارات المؤقتة للمرتجع"),
    MoreMenuItem("docs_missing", "المستندات", "الفواتير الناقصة", "اكتشاف الفجوات التسلسلية وتجاهل الملغاة"),
    MoreMenuItem("stocktake_center", "الجرد والأرصدة", "الجرد", "جلسات الجرد العادي وبالدفعات والتسوية"),
    MoreMenuItem("batch_integrity", "الجرد والأرصدة", "مطابقة الدفعات", "كشف وإصلاح عدم تطابق مجموع الدفعات مع الرصيد"),
    MoreMenuItem("incoming_admin", "الجرد والأرصدة", "الوارد من الإدارة", "تسجيل وتعديل واردات الإدارة وتواريخها"),
    MoreMenuItem("reports_movement", "التقارير", "تقرير الحركة والمبيعات", "الوارد والمباع والتعويض والمرتجع والتصدير"),
    MoreMenuItem("reports_top_stagnant", "التقارير", "الأكثر مبيعاً والراكدة", "أعلى الأصناف مبيعاً والصالحة التي لم تُبَع"),
    MoreMenuItem("reports_companies", "التقارير", "ملخص الشركات", "مقارنة الفترات وتنبيهات المرتجع والراكد"),
    MoreMenuItem("tools_notes", "أدوات وأمان", "ملاحظاتي", "الملاحظات المرتبطة بالأصناف والمستندات والأرقام الملغاة"),
    MoreMenuItem("tools_export_items", "أدوات وأمان", "تصدير أسماء الأصناف", "تصدير قائمة الأصناف والرصيد والصلاحية"),
    MoreMenuItem("tools_export_docs", "أدوات وأمان", "تصدير المستندات", "تصدير مستقل لكل نوع × قسم × دفع"),
    MoreMenuItem("tools_audit", "أدوات وأمان", "سجل التدقيق", "سجل المعاملات والتعديلات الحساسة"),
    MoreMenuItem("tools_balance_integrity", "أدوات وأمان", "فحص سلامة الأرصدة", "مقارنة رصيد كل صنف بمجموع حركاته"),
    MoreMenuItem("tools_undo", "أدوات وأمان", "التراجع عن آخر عملية", "استعادة آخر 3 لقطات تراجع")
)

@Composable
fun MoreHubScreen(
    settings: AppSettingsState,
    onReorderMore: (List<String>) -> Unit,
    onOpenPage: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var reorderMode by remember { mutableStateOf(false) }

    val orderedItems = remember(settings.moreOrder, settings.enableCompanies, settings.returnTempNoticeEnabled, search) {
        val catalogMap = MORE_MENU_CATALOG.associateBy { it.id }
        val baseIds = (settings.moreOrder + MORE_MENU_CATALOG.map { it.id }).distinct()
        val norm = ArabicNormalizer.normalizeArabic(search)
        baseIds.mapNotNull { id ->
            val item = catalogMap[id] ?: return@mapNotNull null
            if (id == "reports_companies" && !settings.enableCompanies) return@mapNotNull null
            if (id == "docs_return_notices" && !settings.returnTempNoticeEnabled) return@mapNotNull null
            if (norm.isNotEmpty() && !ArabicNormalizer.normalizeArabic(item.title + " " + item.subtitle).contains(norm)) {
                return@mapNotNull null
            }
            item
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("بحث في صفحات المزيد...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { reorderMode = !reorderMode }) {
                Icon(Icons.Default.SwapVert, contentDescription = "إعادة الترتيب")
            }
        }
        if (reorderMode) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("وضع الترتيب اليدوي", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { onReorderMore(PortableSettings().moreOrder); reorderMode = false }) {
                    Text("استعادة الافتراضي")
                }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(orderedItems, key = { it.id }) { menu ->
                ElevatedCard(onClick = { if (!reorderMode) onOpenPage(menu.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(menu.group, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(menu.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(menu.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (reorderMode) {
                            val idx = orderedItems.indexOf(menu)
                            Row {
                                IconButton(enabled = idx > 0, onClick = {
                                    val list = orderedItems.map { it.id }.toMutableList()
                                    val prev = list[idx - 1]; list[idx - 1] = list[idx]; list[idx] = prev
                                    onReorderMore(list)
                                }) { Icon(Icons.Default.ArrowUpward, contentDescription = "رفع") }
                                IconButton(enabled = idx < orderedItems.lastIndex, onClick = {
                                    val list = orderedItems.map { it.id }.toMutableList()
                                    val next = list[idx + 1]; list[idx + 1] = list[idx]; list[idx] = next
                                    onReorderMore(list)
                                }) { Icon(Icons.Default.ArrowDownward, contentDescription = "خفض") }
                            }
                        } else {
                            Icon(Icons.Default.ChevronLeft, contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttentionListScreen(
    mode: String,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    sections: List<SectionEntity>,
    settings: AppSettingsState,
    onOpenItem: (Long) -> Unit,
    onBack: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    val secMap = remember(sections) { sections.associate { it.key to it.displayName } }

    val title = when (mode) {
        "attention_expiring" -> "أصناف قريبة الانتهاء"
        "attention_expired" -> "الأصناف والدفعات المنتهية"
        "attention_low_stock" -> "على وشك النفاذ"
        else -> "ماذا أفعل اليوم؟"
    }

    val filtered = remember(mode, items, batchesByItem, settings) {
        items.filter { !it.isArchived }.filter { item ->
            val bs = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            when (mode) {
                "attention_expiring" -> bs.any { it.quantity > 0 && ExpiryDateParser.isExpiringSoon(it.expiryDate, today, settings.expiryWarningDays.toLong()) }
                "attention_expired" -> InventoryRules.expiredBatchQuantity(bs, today) > 0
                "attention_low_stock" -> {
                    val salable = InventoryRules.salableStock(item.balance, bs, today)
                    !InventoryRules.isFullyExpiredItem(item.balance, bs, today) && salable in 0..settings.lowStockThreshold
                }
                else -> {
                    val salable = InventoryRules.salableStock(item.balance, bs, today)
                    InventoryRules.expiredBatchQuantity(bs, today) > 0 || salable <= settings.lowStockThreshold
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("لا توجد عناصر تحتاج انتباهك حالياً ✓", color = StatusSuccess, fontWeight = FontWeight.Bold)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val bs = batchesByItem[item.id].orEmpty()
                    ElevatedCard(onClick = { onOpenItem(item.id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(item.name, fontWeight = FontWeight.Bold)
                            Text("${secMap[item.sectionKey] ?: item.sectionKey} • الرصيد: ${item.balance}", style = MaterialTheme.typography.bodySmall)
                            bs.filter { it.quantity > 0 }.take(3).forEach { b ->
                                Text("دفعة ${b.expiryDate}: ${b.quantity}", style = MaterialTheme.typography.labelSmall)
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
fun MissingInvoicesScreen(
    viewModel: MainViewModel,
    documents: List<DocumentEntity>,
    cancelledNumbers: List<CancelledNumberEntity>,
    sections: List<SectionEntity>,
    onBack: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val secMap = remember(sections) { sections.associate { it.key to it.displayName } }
    var ignoreDialogTarget by remember { mutableStateOf<Pair<ReportCalculator.ArchivedDocKey, Long>?>(null) }

    val results = remember(documents, cancelledNumbers, secMap) {
        ReportCalculator.findMissingInvoices(
            archivedDocs = documents.map {
                ReportCalculator.ArchivedDocKey(it.type, it.sectionKey, it.paymentType, it.number)
            },
            cancelled = cancelledNumbers.map {
                ReportCalculator.CancelledNumberEntry(it.type, it.sectionKey, it.paymentType, it.number, it.reason)
            },
            sectionDisplayMap = secMap
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الفواتير الناقصة") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (today.dayOfMonth <= 5) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = StatusWarning.copy(alpha = 0.14f))) {
                        Text(
                            "تنبيه بداية الشهر: قد تكون الفجوات ناتجة عن بدء ترقيم شهري جديد — تأكد من نطاق الأرقام.",
                            color = StatusWarning,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            if (results.isEmpty()) {
                item { Text("لا توجد أرقام ناقصة في الأرشيف حالياً ✓", color = StatusSuccess, fontWeight = FontWeight.Bold) }
            }
            items(results) { res ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(res.groupLabel, fontWeight = FontWeight.Bold)
                        Text("المدى: ${res.minNumber} إلى ${res.maxNumber}", style = MaterialTheme.typography.bodySmall)
                        if (res.missingNumbers.isNotEmpty()) {
                            Text("الأرقام الناقصة (${res.missingNumbers.size}):", color = StatusError)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(res.missingNumbers.take(30)) { num ->
                                    AssistChip(
                                        onClick = {
                                            ignoreDialogTarget = ReportCalculator.ArchivedDocKey(res.type, res.sectionKey, res.paymentType, num.toString()) to num
                                        },
                                        label = { Text("#$num (تجاهل)") }
                                    )
                                }
                            }
                        }
                        if (res.ignoredNumbers.isNotEmpty()) {
                            Text("متجاهلة: ${res.ignoredNumbers.entries.joinToString("، ") { "#${it.key} (${it.value})" }}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    ignoreDialogTarget?.let { (key, num) ->
        var reason by remember { mutableStateOf("ملغاة من الدفتر") }
        AlertDialog(
            onDismissRequest = { ignoreDialogTarget = null },
            title = { Text("تجاهل الرقم #$num") },
            text = {
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("السبب (سيُحفظ تلقائياً في ملاحظاتي)") })
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.ignoreMissingNumber(key.type, key.sectionKey, key.paymentType, num, reason)
                    ignoreDialogTarget = null
                }) { Text("تجاهل وحفظ") }
            },
            dismissButton = { TextButton(onClick = { ignoreDialogTarget = null }) { Text("إلغاء") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovementAndSalesReportScreen(
    viewModel: MainViewModel,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    movements: List<StockMovementEntity>,
    sections: List<SectionEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    var selectedSection by remember { mutableStateOf<String?>(null) }

    val reportRows = remember(items, batchesByItem, movements, selectedSection) {
        val scoped = items.filter { !it.isArchived && (selectedSection == null || it.sectionKey == selectedSection) }
        ReportCalculator.buildMovementReport(
            items = scoped.map { item ->
                ReportCalculator.ItemReportInput(
                    itemId = item.id,
                    itemName = item.name,
                    sectionKey = item.sectionKey,
                    companyName = item.companyName,
                    currentBalance = item.balance,
                    currentPrice = item.price,
                    batches = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
                )
            },
            movements = movements.map {
                ReportCalculator.MovementRecord(it.itemId, it.movementType, it.delta, it.unitPriceAtMovement, it.timestampMillis)
            },
            today = today
        )
    }

    fun export(format: ReportExporter.ExportFormat) {
        val dir = ReportExporter.getExportsDir(context)
        val headers = listOf("الصنف", "الوارد", "المباع", "التعويضات", "المناقلات", "المرتجع", "الرصيد", "المنتهي", "الصلاحية")
        val dataRows = reportRows.map {
            listOf(
                it.itemName,
                it.incomingQty.toString(),
                it.soldQty.toString(),
                it.compensationQty.toString(),
                it.transferOutQty.toString(),
                it.returnQty.toString(),
                it.endingBalance.toString(),
                it.expiredQty.toString(),
                it.earliestValidExpiry ?: "—"
            )
        }
        val file = File(dir, "تقرير_الحركة_${today}.${format.extension}")
        when (format) {
            ReportExporter.ExportFormat.XLSX -> ReportExporter.writeXlsx(
                file,
                listOf(XlsxCodec.SheetData("الحركة والمبيعات", listOf(headers) + dataRows))
            )
            ReportExporter.ExportFormat.PDF -> ReportExporter.writePdf(file, "تقرير الحركة والمبيعات", "تاريخ: $today", headers, dataRows)
            ReportExporter.ExportFormat.MARKDOWN -> ReportExporter.writeMarkdown(file, "تقرير الحركة والمبيعات", headers, dataRows)
        }
        viewModel.deliverExportedFile(file, format.mimeType)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تقرير الحركة والمبيعات") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { AssistChip(onClick = { export(ReportExporter.ExportFormat.XLSX) }, label = { Text("تصدير Excel") }) }
                item { AssistChip(onClick = { export(ReportExporter.ExportFormat.PDF) }, label = { Text("تصدير PDF") }) }
                item { AssistChip(onClick = { export(ReportExporter.ExportFormat.MARKDOWN) }, label = { Text("تصدير MD") }) }
                item { FilterChip(selected = selectedSection == null, onClick = { selectedSection = null }, label = { Text("كل الأقسام") }) }
                items(sections) { s ->
                    FilterChip(selected = selectedSection == s.key, onClick = { selectedSection = s.key }, label = { Text(s.displayName) })
                }
            }
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(reportRows, key = { it.itemId }) { r ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(r.itemName, fontWeight = FontWeight.Bold)
                            Text("وارد: ${r.incomingQty} | مباع: ${r.soldQty} | تعويض: ${r.compensationQty} | مناقلة: ${r.transferOutQty} | مرتجع: ${r.returnQty}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "الرصيد: ${r.endingBalance} | المنتهي: ${r.expiredQty} | أقرب صلاحية: ${r.earliestValidExpiry ?: "—"}" +
                                    if (settings.enablePricing) " | قيمة المبيعات: %.2f".format(r.soldValueAtMovement) else "",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopAndStagnantReportScreen(
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    movements: List<StockMovementEntity>,
    onBack: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    val rows = remember(items, batchesByItem, movements) {
        ReportCalculator.buildMovementReport(
            items = items.filter { !it.isArchived }.map {
                ReportCalculator.ItemReportInput(it.id, it.name, it.sectionKey, it.companyName, it.balance, it.price,
                    batchesByItem[it.id].orEmpty().map { b -> BatchInfo(b.id, b.itemId, b.expiryDate, b.quantity, b.isHidden) })
            },
            movements = movements.map { ReportCalculator.MovementRecord(it.itemId, it.movementType, it.delta, it.unitPriceAtMovement, it.timestampMillis) },
            today = today
        )
    }
    var tab by remember { mutableStateOf(0) } // 0 = top selling, 1 = salable unsold

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الأكثر مبيعاً والراكدة") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("الأكثر مبيعاً") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("صالحة لم تُبَع") })
            }
            val list = if (tab == 0) {
                rows.filter { it.soldQty > 0 }.sortedByDescending { it.soldQty }
            } else {
                rows.filter { it.soldQty == 0 && (it.endingBalance - it.expiredQty) > 0 }
            }
            LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.itemId }) { r ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(r.itemName, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(if (tab == 0) "مباع: ${r.soldQty}" else "صالح: ${r.endingBalance - r.expiredQty}", fontFamily = MonoFontFamily)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompanySummaryScreen(
    viewModel: MainViewModel,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    movements: List<StockMovementEntity>,
    documents: List<DocumentEntity>,
    documentLines: List<DocumentLineEntity>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    val nowMs = System.currentTimeMillis()
    val thirtyDaysMs = 30L * 86_400_000L

    val currentMovements = remember(movements) {
        movements.filter { it.timestampMillis >= nowMs - thirtyDaysMs }
            .map { ReportCalculator.MovementRecord(it.itemId, it.movementType, it.delta, it.unitPriceAtMovement, it.timestampMillis) }
    }
    val previousMovements = remember(movements) {
        movements.filter { it.timestampMillis in (nowMs - 2 * thirtyDaysMs) until (nowMs - thirtyDaysMs) }
            .map { ReportCalculator.MovementRecord(it.itemId, it.movementType, it.delta, it.unitPriceAtMovement, it.timestampMillis) }
    }

    val rows = remember(items, batchesByItem, currentMovements, previousMovements, documents, documentLines) {
        val itemsMap = items.associateBy { it.id }
        val docMap = documents.associateBy { it.id }
        val custByComp = mutableMapOf<String, MutableSet<String>>()
        documentLines.forEach { l ->
            val doc = docMap[l.documentId]
            val comp = itemsMap[l.itemId]?.companyName
            if (doc != null && !comp.isNullOrBlank() && doc.customerName.isNotBlank()) {
                custByComp.getOrPut(comp) { linkedSetOf() }.add(doc.customerName)
            }
        }
        ReportCalculator.buildCompanySummary(
            items = items.filter { !it.isArchived }.map {
                ReportCalculator.ItemReportInput(it.id, it.name, it.sectionKey, it.companyName, it.balance, it.price,
                    batchesByItem[it.id].orEmpty().map { b -> BatchInfo(b.id, b.itemId, b.expiryDate, b.quantity, b.isHidden) })
            },
            currentMovements = currentMovements,
            previousMovements = previousMovements,
            customerSalesByCompany = custByComp.mapValues { it.value.toList() },
            today = today
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ملخص الشركات") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(rows) { r ->
                val bg = when {
                    r.stagnantAlert -> StatusError.copy(alpha = 0.10f)
                    r.highReturnAlert -> StatusWarning.copy(alpha = 0.14f)
                    else -> MaterialTheme.colorScheme.surface
                }
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(containerColor = bg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(r.companyName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = {
                                val compItems = items.filter { !it.isArchived && it.companyName == r.companyName }
                                val file = File(ReportExporter.getExportsDir(context), "شركة_${r.companyName}_${today}.xlsx")
                                ReportExporter.writeXlsx(
                                    file,
                                    listOf(
                                        XlsxCodec.SheetData(
                                            r.companyName,
                                            listOf(listOf("اسم الصنف", "الرصيد")) + compItems.map { listOf(it.name, it.balance.toString()) }
                                        )
                                    )
                                )
                                viewModel.deliverExportedFile(file, ReportExporter.ExportFormat.XLSX.mimeType)
                            }) { Text("تصدير ملف الشركة") }
                        }
                        Text("مباع الآن: ${r.soldQtyCurrent} (الفترة السابقة: ${r.soldQtyPrevious}) • مرتجع: ${r.returnQtyCurrent} (%.1f%%)".format(r.returnRatioPercent))
                        Text("أصناف راكدة: ${r.stagnantCount} • قيمة المخزون: %.2f".format(r.stockValue))
                        if (r.suggestedCustomers.isNotEmpty()) {
                            Text("عملاء مقترحون للزيارة: ${r.suggestedCustomers.joinToString("، ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReturnNoticesScreen(
    documents: List<DocumentEntity>,
    sections: List<SectionEntity>,
    onBack: () -> Unit
) {
    val returns = remember(documents) { documents.filter { it.type == DocumentType.RETURN } }
    val secMap = remember(sections) { sections.associate { it.key to it.displayName } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("إشعارات المرتجع المؤقتة") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(returns, key = { it.id }) { doc ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("مرتجع #${doc.number} (${secMap[doc.sectionKey] ?: doc.sectionKey})", fontWeight = FontWeight.Bold)
                            Text("${doc.date} • ${doc.customerName.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall)
                        }
                        StatusPill(
                            text = doc.tempNoticeNumber.ifBlank { "بدون إشعار" },
                            color = if (doc.tempNoticeNumber.isBlank()) StatusWarning else StatusSuccess
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    viewModel: MainViewModel,
    notes: List<UserNoteEntity>,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ملاحظاتي") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, contentDescription = "إضافة ملاحظة") }
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(notes, key = { it.id }) { note ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.title, fontWeight = FontWeight.Bold)
                            Text(note.body, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { scope.launch { viewModel.repo.deleteNote(note.id) } }) {
                            Icon(Icons.Default.Delete, contentDescription = "حذف", tint = StatusError)
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("ملاحظة جديدة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") })
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("النص") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank() || body.isNotBlank()) {
                        scope.launch { viewModel.repo.saveNote(title = title.ifBlank { "ملاحظة" }, body = body) }
                        showAdd = false
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("إلغاء") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportItemsAndDocsScreen(
    mode: String, // tools_export_items or tools_export_docs
    viewModel: MainViewModel,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    sections: List<SectionEntity>,
    documents: List<DocumentEntity>,
    documentLines: List<DocumentLineEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val secMap = remember(sections) { sections.associate { it.key to it.displayName } }

    var includeBalance by remember { mutableStateOf(true) }
    var includeExpiry by remember { mutableStateOf(true) }
    var perGroupFiles by remember { mutableStateOf(false) }

    val lastExportMap by produceState<Map<String, Long>>(initialValue = emptyMap()) {
        value = viewModel.settingsStore.getLastDocExportMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (mode == "tools_export_items") "تصدير أسماء الأصناف" else "تصدير المستندات") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (mode == "tools_export_items") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("تضمين الرصيد")
                    Switch(checked = includeBalance, onCheckedChange = { includeBalance = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("تضمين أقرب تاريخ صلاحية")
                    Switch(checked = includeExpiry, onCheckedChange = { includeExpiry = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (settings.enableCompanies) "ملف منفصل لكل شركة" else "ملف منفصل لكل قسم")
                    Switch(checked = perGroupFiles, onCheckedChange = { perGroupFiles = it })
                }
                Button(
                    onClick = {
                        val batchesByItem = batches.groupBy { it.itemId }
                        val active = items.filter { !it.isArchived }
                        val groups = if (perGroupFiles) {
                            active.groupBy { if (settings.enableCompanies) (it.companyName ?: "بدون_شركة") else (secMap[it.sectionKey] ?: it.sectionKey) }
                        } else mapOf("كل_الأصناف" to active)

                        groups.forEach { (grp, grpItems) ->
                            val headers = mutableListOf("اسم الصنف")
                            if (includeBalance) headers += "الرصيد"
                            if (includeExpiry) headers += "الانتهاء"
                            val rows = grpItems.map { item ->
                                val r = mutableListOf(item.name)
                                if (includeBalance) r += item.balance.toString()
                                if (includeExpiry) r += batchesByItem[item.id].orEmpty().minByOrNull { it.expiryDate }?.expiryDate.orEmpty()
                                r
                            }
                            val file = File(ReportExporter.getExportsDir(context), "أصناف_${grp}_${today}.xlsx")
                            ReportExporter.writeXlsx(file, listOf(XlsxCodec.SheetData("الأصناف", listOf(headers) + rows)))
                            viewModel.deliverExportedFile(file, ReportExporter.ExportFormat.XLSX.mimeType)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("تصدير الآن") }
            } else {
                val grouped = documents.groupBy { Triple(it.type, it.sectionKey, it.paymentType) }
                if (grouped.isEmpty()) {
                    Text("لا توجد مستندات للتصدير")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        grouped.entries.toList().forEach { (key, docs) ->
                            item {
                                val (type, secKey, pay) = key
                                val secLabel = if (secKey.isBlank()) "عام" else (secMap[secKey] ?: secKey)
                                val grpKey = "${type.name}|$secKey|${pay.name}"
                                val lastMax = lastExportMap[grpKey] ?: 0L
                                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("${type.arabicLabel} - $secLabel - ${pay.arabicLabel} (${docs.size})", fontWeight = FontWeight.Bold)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = {
                                                val exportDocs = docs.filter { (ArabicNormalizer.toLatinDigits(it.number).toLongOrNull() ?: 0L) > lastMax }
                                                val linesByDoc = documentLines.groupBy { it.documentId }
                                                val itemsMap = items.associateBy { it.id }
                                                val headers = listOf("رقم المستند", "التاريخ", "العميل", "الصنف", "الكمية", "العرض")
                                                val rows = exportDocs.flatMap { d ->
                                                    linesByDoc[d.id].orEmpty().map { l ->
                                                        listOf(d.number, d.date, d.customerName, itemsMap[l.itemId]?.name ?: l.readName, l.quantity.toString(), l.bonus.toString())
                                                    }
                                                }
                                                val file = File(ReportExporter.getExportsDir(context), "${type.arabicLabel}_${secLabel}_${pay.arabicLabel}_${today}.xlsx")
                                                ReportExporter.writeXlsx(file, listOf(XlsxCodec.SheetData("المستندات", listOf(headers) + rows)))
                                                viewModel.deliverExportedFile(file, ReportExporter.ExportFormat.XLSX.mimeType)
                                                val newMax = docs.mapNotNull { ArabicNormalizer.toLatinDigits(it.number).toLongOrNull() }.maxOrNull() ?: lastMax
                                                scope.launch { viewModel.settingsStore.setLastDocExport(grpKey, newMax) }
                                            }) { Text("من آخر تصدير (> $lastMax)") }
                                        }
                                    }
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
fun AuditAndIntegrityAndUndoScreens(
    mode: String, // tools_audit, tools_balance_integrity, tools_undo
    viewModel: MainViewModel,
    auditLog: List<AuditLogEntity>,
    items: List<ItemEntity>,
    movements: List<StockMovementEntity>,
    undoSnapshots: List<UndoSnapshotEntity>,
    onRequestSensitiveAction: (String, () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }

    val title = when (mode) {
        "tools_audit" -> "سجل التدقيق"
        "tools_balance_integrity" -> "فحص سلامة الأرصدة"
        else -> "التراجع عن آخر عملية"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
                actions = {
                    if (mode == "tools_audit") {
                        IconButton(onClick = {
                            val file = File(ReportExporter.getExportsDir(context), "سجل_التدقيق_${LocalDate.now()}.md")
                            ReportExporter.writeMarkdown(
                                file,
                                "سجل التدقيق",
                                listOf("الإجراء", "التفاصيل", "الوقت"),
                                auditLog.map { listOf(it.action, it.details, it.timestampMillis.toString()) }
                            )
                            viewModel.deliverExportedFile(file, ReportExporter.ExportFormat.MARKDOWN.mimeType)
                        }) { Icon(Icons.Default.FileDownload, contentDescription = "تصدير") }
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (mode) {
                "tools_audit" -> {
                    OutlinedTextField(value = search, onValueChange = { search = it }, placeholder = { Text("بحث في السجل...") }, modifier = Modifier.fillMaxWidth())
                    val norm = ArabicNormalizer.normalizeArabic(search)
                    val filtered = auditLog.filter { norm.isEmpty() || ArabicNormalizer.normalizeArabic(it.action + " " + it.details).contains(norm) }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id }) { a ->
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(a.action, fontWeight = FontWeight.Bold)
                                    Text(a.details, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                "tools_balance_integrity" -> {
                    val mvByItem = movements.groupBy { it.itemId }
                    val issues = StocktakeCalculator.detectBalanceIntegrityIssues(
                        items.map { itItem ->
                            StocktakeCalculator.ItemSnapshot(
                                itemId = itItem.id,
                                itemName = itItem.name,
                                sectionKey = itItem.sectionKey,
                                balance = itItem.balance,
                                batches = emptyList(),
                                movementSum = mvByItem[itItem.id].orEmpty().sumOf { it.delta }
                            )
                        }
                    )
                    if (issues.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("جميع الأرصدة تطابق مجموع حركاتها بالكامل ✓", color = StatusSuccess, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(issues, key = { it.itemId }) { iss ->
                                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column {
                                            Text(iss.itemName, fontWeight = FontWeight.Bold)
                                            Text("الرصيد: ${iss.currentBalance} | مجموع الحركات: ${iss.movementSum}", color = StatusError)
                                        }
                                        Button(onClick = { viewModel.repairBalance(iss.itemId) }) { Text("إصلاح") }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (undoSnapshots.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("لا توجد لقطات تراجع محفوظة حالياً")
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(undoSnapshots, key = { it.id }) { snap ->
                                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(snap.label, fontWeight = FontWeight.Bold)
                                            Text("لقطة رقم #${snap.id}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Button(onClick = {
                                            onRequestSensitiveAction("استعادة لقطة تراجع: ${snap.label}") {
                                                viewModel.restoreUndoSnapshot(snap.id)
                                            }
                                        }) { Text("استعادة") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
