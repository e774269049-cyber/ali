package com.elias.makhazen.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.excel.TabularImporter
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.matching.ItemMatcher
import com.elias.makhazen.domain.model.*
import com.elias.makhazen.domain.stocktake.StocktakeCalculator
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.AppNumericField
import com.elias.makhazen.ui.components.InAppNumericKeypad
import com.elias.makhazen.ui.components.StatusPill
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import com.elias.makhazen.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StocktakeCenterScreen(
    viewModel: MainViewModel,
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    companies: List<CompanyEntity>,
    stocktakes: List<StocktakeEntity>,
    settings: AppSettingsState,
    onRequestSensitiveAction: (String, () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    var activeSessionId by remember { mutableStateOf<Long?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showRemainingCard by remember { mutableStateOf(false) }
    var showRepeatedVariance by remember { mutableStateOf(false) }

    val allStocktakeLines by produceState<List<StocktakeLineEntity>>(initialValue = emptyList(), stocktakes) {
        value = viewModel.repo.let {
            // Load via DAO safely on IO
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val app = viewModel.getApplication<com.elias.makhazen.MakhazenApp>()
                app.database.stocktakeDao().getAllLines()
            }
        }
    }

    val activeSession = stocktakes.firstOrNull { it.id == activeSessionId }
    if (activeSession != null) {
        StocktakeSessionDetailScreen(
            viewModel = viewModel,
            session = activeSession,
            items = items,
            onRequestSensitiveAction = onRequestSensitiveAction,
            onBack = { activeSessionId = null }
        )
        return
    }

    val countedItemIds = remember(allStocktakeLines) {
        allStocktakeLines.filter { it.isCounted }.map { it.itemId }.toSet()
    }
    val remainingItems = remember(items, countedItemIds) {
        items.filter { !it.isArchived && it.id !in countedItemIds }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مركز الجرد") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    TextButton(onClick = { showRepeatedVariance = true }) { Text("فروقات متكررة") }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("جلسة جرد جديدة") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ElevatedCard(
                    onClick = { showRemainingCard = !showRemainingCard },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("الأصناف المتبقية للجرد: ${remainingItems.size}", fontWeight = FontWeight.Bold)
                        if (showRemainingCard && remainingItems.isNotEmpty()) {
                            val grouped = remainingItems.groupBy {
                                if (settings.enableCompanies) (it.companyName ?: "بدون شركة")
                                else (sections.firstOrNull { s -> s.key == it.sectionKey }?.displayName ?: it.sectionKey)
                            }
                            grouped.forEach { (grp, list) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("$grp (${list.size})")
                                    TextButton(onClick = {
                                        viewModel.createStocktake(
                                            title = "جرد المتبقي: $grp",
                                            mode = StocktakeMode.CUSTOM_ITEMS,
                                            scope = StocktakeScope.NON_EXPIRED,
                                            sectionKey = null,
                                            companyName = null,
                                            includeExpired = false,
                                            hideZeroBalance = false,
                                            customItemIds = list.map { it.id }
                                        ) { newId -> activeSessionId = newId }
                                    }) { Text("إنشاء جلسة") }
                                }
                            }
                        }
                    }
                }
            }

            items(stocktakes, key = { it.id }) { st ->
                ElevatedCard(
                    onClick = { activeSessionId = st.id },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${st.mode.arabicLabel} • ${st.scope.arabicLabel}", style = MaterialTheme.typography.bodySmall)
                        }
                        StatusPill(
                            text = when {
                                st.mode == StocktakeMode.TEMPORARY -> "مؤقت"
                                st.isSettled -> "مُسوّى"
                                else -> "مفتوح"
                            },
                            color = if (st.isSettled) StatusSuccess else StatusWarning
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateStocktakeDialog(
            sections = sections,
            items = items.filter { !it.isArchived },
            companies = companies.filter { !it.isArchived },
            previousSessions = stocktakes,
            settings = settings,
            onCreate = { title, mode, scope, sec, comp, incExp, hideZero, customIds, carryId ->
                viewModel.createStocktake(title, mode, scope, sec, comp, incExp, hideZero, customIds, carryId) { newId ->
                    activeSessionId = newId
                }
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    if (showRepeatedVariance) {
        val varianceCounts = allStocktakeLines
            .filter { it.isCounted && (it.countedQty ?: 0) != it.systemQtyAtCount }
            .groupBy { it.itemName }
            .mapValues { it.value.size }
            .entries.sortedByDescending { it.value }
        AlertDialog(
            onDismissRequest = { showRepeatedVariance = false },
            title = { Text("فروقات الجرد المتكررة") },
            text = {
                if (varianceCounts.isEmpty()) Text("لا توجد فروقات متكررة مسجلة.")
                else LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(varianceCounts) { (name, count) ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(name, modifier = Modifier.weight(1f))
                            Text("$count مرات", color = StatusError, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRepeatedVariance = false }) { Text("إغلاق") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StocktakeSessionDetailScreen(
    viewModel: MainViewModel,
    session: StocktakeEntity,
    items: List<ItemEntity>,
    onRequestSensitiveAction: (String, () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines by viewModel.repo.observeStocktakeLines(session.id).collectAsState(initial = emptyList())
    val batchLines by viewModel.repo.observeStocktakeBatchLines(session.id).collectAsState(initial = emptyList())
    val itemsMap = remember(items) { items.associateBy { it.id } }

    var activeNumpadLineId by remember { mutableStateOf<Long?>(null) }
    var activeBatchLineId by remember { mutableStateOf<Long?>(null) }
    var search by remember { mutableStateOf("") }
    var pendingImportPairs by remember { mutableStateOf<Map<Long, Int>?>(null) }
    var markUnmentionedZero by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
                val parsed = TabularImporter.parseBytes(uri.lastPathSegment ?: "stocktake.xlsx", bytes)
                val mapping = TabularImporter.detectInventoryColumns(parsed.rows)
                val nameCol = mapping.nameCol ?: 0
                val qtyCol = mapping.qtyCol ?: 1
                val descriptors = viewModel.buildItemDescriptors()
                val map = mutableMapOf<Long, Int>()
                parsed.rows.drop(if (mapping.hasHeaderRow) 1 else 0).forEach { r ->
                    val rawName = r.getOrNull(nameCol)?.trim().orEmpty()
                    val qty = ArabicNormalizer.toLatinDigits(r.getOrNull(qtyCol).orEmpty()).toDoubleOrNull()?.toInt() ?: return@forEach
                    val m = ItemMatcher.matchItem(rawName, session.sectionKey, descriptors)
                    if (m.matchedItemId != null) {
                        map[m.matchedItemId] = (map[m.matchedItemId] ?: 0) + qty
                    }
                }
                pendingImportPairs = map
            }
        }
    }

    val filteredLines = remember(lines, search) {
        val norm = ArabicNormalizer.normalizeArabic(search)
        lines.filter { norm.isEmpty() || ArabicNormalizer.normalizeArabic(it.itemName).contains(norm) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        importLauncher.launch(arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "text/csv",
                            "*/*"
                        ))
                    }) {
                        Icon(Icons.Default.FileUpload, contentDescription = "استيراد جرد Excel")
                    }
                    IconButton(onClick = { viewModel.exportStocktakeXlsx(session, lines) }) {
                        Icon(Icons.Default.FileDownload, contentDescription = "تصدير Excel")
                    }
                }
            )
        },
        bottomBar = {
            activeNumpadLineId?.let { lid ->
                val line = lines.firstOrNull { it.id == lid }
                if (line != null) {
                    InAppNumericKeypad(
                        title = "المعدود: ${line.itemName}",
                        currentValue = (line.countedQty ?: 0).toString(),
                        onValueChange = { s -> viewModel.updateStocktakeCount(lid, s.toIntOrNull()) },
                        onDone = { activeNumpadLineId = null }
                    )
                }
            }
            activeBatchLineId?.let { blid ->
                val bl = batchLines.firstOrNull { it.id == blid }
                if (bl != null) {
                    InAppNumericKeypad(
                        title = "معدود الدفعة (${bl.expiryDate})",
                        currentValue = (bl.countedQty ?: 0).toString(),
                        onValueChange = { s -> viewModel.updateStocktakeBatchCount(blid, s.toIntOrNull(), session.id) },
                        onDone = { activeBatchLineId = null }
                    )
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("بحث في أصناف الجرد...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredLines, key = { it.id }) { line ->
                    val status = StocktakeCalculator.lineStatus(line.countedQty, line.systemQtyAtCount)
                    val variance = if (line.isCounted) StocktakeCalculator.variance(line.countedQty ?: 0, line.systemQtyAtCount) else 0
                    val currentItem = itemsMap[line.itemId]
                    val movedSinceCount = line.isCounted && currentItem != null &&
                        StocktakeCalculator.hasMovedSinceCount(currentItem.balance, line.systemQtyAtCount)

                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(line.itemName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                StatusPill(
                                    status.arabicLabel,
                                    when (status) {
                                        StocktakeLineStatus.UNCOUNTED -> MaterialTheme.colorScheme.outline
                                        StocktakeLineStatus.MATCHED -> StatusSuccess
                                        StocktakeLineStatus.SHORTAGE -> StatusError
                                        StocktakeLineStatus.SURPLUS -> StatusWarning
                                    }
                                )
                            }
                            if (movedSinceCount) {
                                Text("⚠ تحرك الرصيد بعد العدّ (الآن ${currentItem?.balance})", color = StatusWarning, style = MaterialTheme.typography.bodySmall)
                            }
                            if (session.mode == StocktakeMode.BATCHES) {
                                val bls = batchLines.filter { it.itemId == line.itemId }
                                bls.forEach { bl ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("انتهاء ${bl.expiryDate} (النظام: ${bl.systemQtyAtCount})")
                                        AppNumericField(
                                            label = "المعدود",
                                            value = bl.countedQty?.toString() ?: "—",
                                            onClick = { activeNumpadLineId = null; activeBatchLineId = bl.id },
                                            modifier = Modifier.width(110.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("النظام وقت العد: ${line.systemQtyAtCount} | الفرق: $variance")
                                    AppNumericField(
                                        label = "المعدود",
                                        value = line.countedQty?.toString() ?: "—",
                                        onClick = { activeBatchLineId = null; activeNumpadLineId = line.id },
                                        modifier = Modifier.width(120.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (session.mode != StocktakeMode.TEMPORARY && !session.isSettled) {
                Button(
                    onClick = {
                        onRequestSensitiveAction("تسوية الجرد (${session.title})") {
                            viewModel.settleStocktake(session.id)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(12.dp).height(50.dp)
                ) {
                    Text("اعتماد التسوية بالفرق")
                }
            }
        }
    }

    pendingImportPairs?.let { map ->
        AlertDialog(
            onDismissRequest = { pendingImportPairs = null },
            title = { Text("معاينة استيراد الجرد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تمت مطابقة ${map.size} صنف من ملف Excel.")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("اعتبار الأصناف غير المذكورة صفراً")
                        Switch(checked = markUnmentionedZero, onCheckedChange = { markUnmentionedZero = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        viewModel.repo.applyImportToStocktake(session.id, map, markUnmentionedZero)
                        viewModel.emitMessage("تم استيراد أرقام الجرد")
                        pendingImportPairs = null
                    }
                }) { Text("تطبيق") }
            },
            dismissButton = { TextButton(onClick = { pendingImportPairs = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun CreateStocktakeDialog(
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    companies: List<CompanyEntity>,
    previousSessions: List<StocktakeEntity>,
    settings: AppSettingsState,
    onCreate: (String, StocktakeMode, StocktakeScope, String?, String?, Boolean, Boolean, List<Long>, Long?) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(StocktakeMode.REGULAR) }
    var scope by remember { mutableStateOf(StocktakeScope.NON_EXPIRED) }
    var sectionKey by remember { mutableStateOf<String?>(null) }
    var companyName by remember { mutableStateOf<String?>(null) }
    var includeExpired by remember { mutableStateOf(false) }
    var hideZero by remember { mutableStateOf(false) }
    var carryOverId by remember { mutableStateOf<Long?>(null) }
    val customIds = remember { mutableStateListOf<Long>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء جلسة جرد") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الجلسة (اختياري)") }, singleLine = true)
                }
                item {
                    Text("نوع الجرد", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(StocktakeMode.entries) { m ->
                            if (m == StocktakeMode.COMPANY && !settings.enableCompanies) return@items
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.arabicLabel) })
                        }
                    }
                }
                item {
                    Text("نطاق الجرد", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(StocktakeScope.entries) { s ->
                            FilterChip(selected = scope == s, onClick = { scope = s }, label = { Text(s.arabicLabel) })
                        }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = sectionKey == null, onClick = { sectionKey = null }, label = { Text("كل الأقسام") }) }
                        items(sections) { s ->
                            FilterChip(selected = sectionKey == s.key, onClick = { sectionKey = s.key }, label = { Text(s.displayName) })
                        }
                    }
                }
                if (settings.enableCompanies && companies.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected = companyName == null, onClick = { companyName = null }, label = { Text("كل الشركات") }) }
                            items(companies) { c ->
                                FilterChip(selected = companyName == c.name, onClick = { companyName = c.name }, label = { Text(c.name) })
                            }
                        }
                    }
                }
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("تضمين المنتهية")
                        Switch(checked = includeExpired, onCheckedChange = { includeExpired = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("إخفاء عديم الرصيد")
                        Switch(checked = hideZero, onCheckedChange = { hideZero = it })
                    }
                }
                if (mode == StocktakeMode.CUSTOM_ITEMS) {
                    item { Text("اختر حتى 900 صنف (${customIds.size}):", style = MaterialTheme.typography.labelLarge) }
                    items(items.take(100)) { item ->
                        val checked = item.id in customIds
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (checked) customIds.remove(item.id) else if (customIds.size < 900) customIds.add(item.id)
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                if (it && customIds.size < 900) customIds.add(item.id) else customIds.remove(item.id)
                            })
                            Text(item.name)
                        }
                    }
                }
                if (previousSessions.isNotEmpty()) {
                    item {
                        Text("نقل نتائج من جلسة سابقة (اختياري):", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(previousSessions.take(5)) { prev ->
                                FilterChip(
                                    selected = carryOverId == prev.id,
                                    onClick = { carryOverId = if (carryOverId == prev.id) null else prev.id },
                                    label = { Text(prev.title) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onCreate(title, mode, scope, sectionKey, companyName, includeExpired, hideZero, customIds.toList(), carryOverId)
            }) { Text("بدء الجرد") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchIntegrityScreen(
    viewModel: MainViewModel,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    sections: List<SectionEntity>,
    onBack: () -> Unit
) {
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    val issues = remember(items, batchesByItem) {
        StocktakeCalculator.detectBatchIntegrityIssues(
            items.filter { !it.isArchived }.map { item ->
                StocktakeCalculator.ItemSnapshot(
                    itemId = item.id,
                    itemName = item.name,
                    sectionKey = item.sectionKey,
                    balance = item.balance,
                    batches = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) },
                    movementSum = item.balance
                )
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مطابقة الدفعات") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { padding ->
        if (issues.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("جميع دفعات الأصناف مطابقة لأرصدتها بالكامل ✓", color = StatusSuccess, fontWeight = FontWeight.Bold)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(issues, key = { it.itemId }) { issue ->
                    val sec = sections.firstOrNull { it.key == issue.sectionKey }?.displayName ?: issue.sectionKey
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(issue.itemName, fontWeight = FontWeight.Bold)
                                Text("$sec • الرصيد: ${issue.itemBalance} | مجموع الدفعات: ${issue.batchSum}", color = StatusWarning)
                            }
                            Button(onClick = { viewModel.reconcileBatches(issue.itemId) }) { Text("إصلاح") }
                        }
                    }
                }
            }
        }
    }
}
