package com.elias.makhazen.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.elias.makhazen.data.db.entity.*
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.BatchInfo
import com.elias.makhazen.domain.text.ArabicNormalizer
import com.elias.makhazen.ui.components.ExpiryCalendarDialog
import com.elias.makhazen.ui.components.StatusPill
import com.elias.makhazen.ui.components.launchGoogleBarcodeScanner
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import java.time.LocalDate

enum class InventorySortMode(val label: String) {
    ORDER("الترتيب الافتراضي"),
    NAME_ASC("الاسم أ-ي"),
    BALANCE_DESC("الأعلى رصيداً"),
    BALANCE_ASC("الأقل رصيداً")
}

@Composable
fun InventoryScreen(
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    companies: List<CompanyEntity>,
    settings: AppSettingsState,
    onSaveLastState: (String, String) -> Unit,
    onOpenItem: (Long) -> Unit,
    onAddSection: (String) -> Unit,
    onRenameSection: (String, String) -> Unit,
    onReorderSections: (List<String>) -> Unit,
    onDeleteSection: (String) -> Unit,
    onAddItem: (sectionKey: String, name: String, balance: Int, company: String?, price: Double?, barcode: String?, expiry: String?) -> Unit,
    onMergeItems: (Long, Long) -> Unit,
    onBulkMoveCompany: (List<Long>, String?) -> Unit,
    onManageCompanies: (String, Long?, String?, Boolean?) -> Unit
) {
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    var selectedSectionKey by remember(settings.lastInventorySectionKey) { mutableStateOf(settings.lastInventorySectionKey) }
    var searchQuery by remember(settings.lastInventorySearch) { mutableStateOf(settings.lastInventorySearch) }
    var selectedCompany by remember { mutableStateOf<String?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    var showFullyExpired by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(InventorySortMode.ORDER) }

    var showSectionsDialog by remember { mutableStateOf(false) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var showBulkMoveDialog by remember { mutableStateOf(false) }
    var showCompaniesDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedSectionKey, searchQuery) {
        onSaveLastState(selectedSectionKey, searchQuery)
    }

    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }
    val sectionNameMap = remember(sections) { sections.associate { it.key to it.displayName } }

    val filteredItems = remember(
        items, batchesByItem, selectedSectionKey, searchQuery, selectedCompany, showArchived, showFullyExpired, sortMode
    ) {
        val normQ = ArabicNormalizer.normalizeArabic(searchQuery)
        val rawQ = ArabicNormalizer.toLatinDigits(searchQuery.trim())

        val base = items.filter { item ->
            if (!showArchived && item.isArchived) return@filter false
            if (selectedSectionKey.isNotEmpty() && item.sectionKey != selectedSectionKey) return@filter false
            if (settings.enableCompanies && selectedCompany != null && item.companyName != selectedCompany) return@filter false

            val bs = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            if (!showFullyExpired && InventoryRules.isFullyExpiredItem(item.balance, bs, today)) return@filter false

            if (normQ.isEmpty() && rawQ.isEmpty()) true
            else item.normalizedName.contains(normQ) ||
                item.name.contains(searchQuery, ignoreCase = true) ||
                (settings.enableBarcode && !item.barcode.isNullOrBlank() && item.barcode.contains(rawQ, ignoreCase = true))
        }

        when (sortMode) {
            InventorySortMode.ORDER -> base.sortedWith(compareBy<ItemEntity> { it.displayOrder }.thenBy { it.name })
            InventorySortMode.NAME_ASC -> base.sortedBy { it.name }
            InventorySortMode.BALANCE_DESC -> base.sortedByDescending { it.balance }
            InventorySortMode.BALANCE_ASC -> base.sortedBy { it.balance }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Section tabs + "الكل"
        ScrollableTabRow(
            selectedTabIndex = if (selectedSectionKey.isEmpty()) 0
            else (sections.indexOfFirst { it.key == selectedSectionKey } + 1).coerceAtLeast(0),
            edgePadding = 12.dp
        ) {
            Tab(
                selected = selectedSectionKey.isEmpty(),
                onClick = { selectedSectionKey = "" },
                text = { Text("الكل (${items.count { !it.isArchived }})") }
            )
            sections.forEach { sec ->
                Tab(
                    selected = selectedSectionKey == sec.key,
                    onClick = { selectedSectionKey = sec.key },
                    text = { Text(sec.displayName) }
                )
            }
        }

        // Search & Action Bar
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(if (settings.enableBarcode) "بحث بالاسم أو الباركود..." else "بحث بالاسم...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        Row {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                                }
                            }
                            if (settings.enableBarcode) {
                                IconButton(onClick = {
                                    launchGoogleBarcodeScanner(
                                        context = context,
                                        onResult = { searchQuery = it },
                                        onError = {}
                                    )
                                }) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود")
                                }
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("inventory_search_input")
                )
                FilledTonalIconButton(
                    onClick = { showAddItemDialog = true },
                    modifier = Modifier.size(48.dp).testTag("inventory_add_item_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "إضافة صنف")
                }
            }

            // Company filter strip (when enabled)
            if (settings.enableCompanies) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCompany == null,
                            onClick = { selectedCompany = null },
                            label = { Text("كل الشركات") }
                        )
                    }
                    items(companies.filter { !it.isArchived }) { c ->
                        FilterChip(
                            selected = selectedCompany == c.name,
                            onClick = { selectedCompany = if (selectedCompany == c.name) null else c.name },
                            label = { Text(c.name) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { showCompaniesDialog = true },
                            label = { Text("إدارة الشركات") },
                            leadingIcon = { Icon(Icons.Default.Business, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }

            // Utility chips row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    AssistChip(
                        onClick = { showSectionsDialog = true },
                        label = { Text("الأقسام") },
                        leadingIcon = { Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = showFullyExpired,
                        onClick = { showFullyExpired = !showFullyExpired },
                        label = { Text("إظهار المنتهية كلياً") }
                    )
                }
                item {
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = !showArchived },
                        label = { Text("المؤرشفة") }
                    )
                }
                item {
                    AssistChip(
                        onClick = {
                            val next = (sortMode.ordinal + 1) % InventorySortMode.entries.size
                            sortMode = InventorySortMode.entries[next]
                        },
                        label = { Text("ترتيب: ${sortMode.label}") }
                    )
                }
                item {
                    AssistChip(
                        onClick = { showMergeDialog = true },
                        label = { Text("دمج صنفين") }
                    )
                }
                if (settings.enableCompanies) {
                    item {
                        AssistChip(
                            onClick = { showBulkMoveDialog = true },
                            label = { Text("نقل شركة جماعي") }
                        )
                    }
                }
            }
        }

        if (filteredItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (sections.isEmpty()) "أضف قسماً أولاً من زر «الأقسام»" else "لا توجد أصناف مطابقة",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredItems, key = { it.id }) { item ->
                    val bs = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
                    val salable = InventoryRules.salableStock(item.balance, bs, today)
                    val expiredQty = InventoryRules.expiredBatchQuantity(bs, today)

                    ElevatedCard(
                        onClick = { onOpenItem(item.id) },
                        modifier = Modifier.fillMaxWidth().testTag("item_card_${item.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        sectionNameMap[item.sectionKey] ?: item.sectionKey,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (settings.enableCompanies && !item.companyName.isNullOrBlank()) {
                                        StatusPill(item.companyName, MaterialTheme.colorScheme.secondary)
                                    }
                                    if (item.isArchived) {
                                        StatusPill("مؤرشف", StatusWarning)
                                    }
                                }
                                if (settings.enablePricing && item.price != null) {
                                    Text("السعر: ${item.price}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (expiredQty > 0) {
                                    Text("منتهي: $expiredQty | صالح للبيع: $salable", style = MaterialTheme.typography.bodySmall, color = StatusError)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                val balColor = when {
                                    item.balance < 0 -> StatusError
                                    salable <= settings.lowStockThreshold -> StatusWarning
                                    else -> StatusSuccess
                                }
                                Text(
                                    text = item.balance.toString(),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                                    color = balColor
                                )
                                Text("الرصيد", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSectionsDialog) {
        ManageSectionsDialog(
            sections = sections,
            onAdd = onAddSection,
            onRename = onRenameSection,
            onReorder = onReorderSections,
            onDelete = onDeleteSection,
            onDismiss = { showSectionsDialog = false }
        )
    }

    if (showAddItemDialog) {
        AddItemDialog(
            sections = sections,
            companies = companies.filter { !it.isArchived },
            initialSectionKey = selectedSectionKey.ifEmpty { sections.firstOrNull()?.key.orEmpty() },
            settings = settings,
            onConfirm = { sec, name, bal, comp, price, barcode, exp ->
                onAddItem(sec, name, bal, comp, price, barcode, exp)
                showAddItemDialog = false
            },
            onDismiss = { showAddItemDialog = false }
        )
    }

    if (showMergeDialog) {
        MergeItemsDialog(
            items = items.filter { !it.isArchived },
            onMerge = { src, dst ->
                onMergeItems(src, dst)
                showMergeDialog = false
            },
            onDismiss = { showMergeDialog = false }
        )
    }

    if (showBulkMoveDialog) {
        BulkMoveCompanyDialog(
            items = filteredItems,
            companies = companies.filter { !it.isArchived },
            onMove = { ids, comp ->
                onBulkMoveCompany(ids, comp)
                showBulkMoveDialog = false
            },
            onDismiss = { showBulkMoveDialog = false }
        )
    }

    if (showCompaniesDialog) {
        ManageCompaniesDialog(
            companies = companies,
            onAction = onManageCompanies,
            onDismiss = { showCompaniesDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(
    item: ItemEntity,
    sectionName: String,
    batches: List<ItemBatchEntity>,
    movements: List<StockMovementEntity>,
    notes: List<UserNoteEntity>,
    companies: List<CompanyEntity>,
    settings: AppSettingsState,
    onBack: () -> Unit,
    onUpdateDetails: (String, String?, Double?, String?, Boolean) -> Unit,
    onRequestBalanceAdjust: (Int, String) -> Unit,
    onUpsertBatch: (Long?, String, Int, Boolean) -> Unit,
    onDeleteBatch: (Long) -> Unit,
    onAddNote: (String, String) -> Unit
) {
    var name by remember(item) { mutableStateOf(item.name) }
    var company by remember(item) { mutableStateOf(item.companyName.orEmpty()) }
    var priceStr by remember(item) { mutableStateOf(item.price?.toString().orEmpty()) }
    var barcode by remember(item) { mutableStateOf(item.barcode.orEmpty()) }

    var showAddBatch by remember { mutableStateOf(false) }
    var editingBatch by remember { mutableStateOf<ItemBatchEntity?>(null) }
    var showAdjustBalance by remember { mutableStateOf(false) }
    var showAddNote by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        onUpdateDetails(item.name, item.companyName, item.price, item.barcode, !item.isArchived)
                    }) {
                        Text(if (item.isArchived) "إلغاء الأرشفة" else "أرشفة")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("القسم: $sectionName", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "الرصيد: ${item.balance}",
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("اسم الصنف") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (settings.enableCompanies) {
                            OutlinedTextField(
                                value = company,
                                onValueChange = { company = it },
                                label = { Text("الشركة") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (settings.enablePricing) {
                            OutlinedTextField(
                                value = priceStr,
                                onValueChange = { priceStr = it },
                                label = { Text("السعر") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (settings.enableBarcode) {
                            OutlinedTextField(
                                value = barcode,
                                onValueChange = { barcode = it },
                                label = { Text("الباركود") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onUpdateDetails(
                                        name,
                                        company.ifBlank { null },
                                        priceStr.toDoubleOrNull(),
                                        barcode.ifBlank { null },
                                        item.isArchived
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("حفظ البيانات") }
                            FilledTonalButton(
                                onClick = { showAdjustBalance = true },
                                modifier = Modifier.weight(1f)
                            ) { Text("تعديل الرصيد") }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الدفعات وتواريخ الانتهاء (${batches.size})", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { showAddBatch = true }) { Text("+ إضافة دفعة") }
                }
            }

            items(batches, key = { it.id }) { batch ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("تاريخ الانتهاء: ${batch.expiryDate}", fontWeight = FontWeight.Bold)
                            Text("الكمية: ${batch.quantity}" + if (batch.isHidden) " (مخفية)" else "")
                        }
                        Row {
                            IconButton(onClick = { editingBatch = batch }) {
                                Icon(Icons.Default.Edit, contentDescription = "تعديل الدفعة")
                            }
                            IconButton(onClick = { onDeleteBatch(batch.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف الدفعة", tint = StatusError)
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ملاحظات الصنف (${notes.size})", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { showAddNote = true }) { Text("+ ملاحظة") }
                }
            }
            items(notes, key = { it.id }) { note ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                        Text(note.title, fontWeight = FontWeight.Bold)
                        Text(note.body, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Text("سجل الحركات (${movements.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(movements.take(50), key = { it.id }) { mv ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mv.movementType.arabicLabel, fontWeight = FontWeight.SemiBold)
                        if (mv.note.isNotBlank()) Text(mv.note, style = MaterialTheme.typography.bodySmall)
                    }
                    val sign = if (mv.delta > 0) "+${mv.delta}" else mv.delta.toString()
                    Text(
                        text = sign,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                        color = if (mv.delta >= 0) StatusSuccess else StatusError
                    )
                }
                HorizontalDivider()
            }
        }
    }

    if (showAddBatch || editingBatch != null) {
        val target = editingBatch
        var exp by remember(target) { mutableStateOf(target?.expiryDate ?: LocalDate.now().plusYears(1).toString().substring(0, 7)) }
        var qty by remember(target) { mutableStateOf((target?.quantity ?: 0).toString()) }
        var hidden by remember(target) { mutableStateOf(target?.isHidden ?: false) }
        var showCal by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAddBatch = false; editingBatch = null },
            title = { Text(if (target == null) "إضافة دفعة" else "تعديل الدفعة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showCal = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("تاريخ الانتهاء: $exp")
                    }
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it.filter { c -> c.isDigit() } },
                        label = { Text("الكمية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("إخفاء الدفعة من الصرف")
                        Switch(checked = hidden, onCheckedChange = { hidden = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpsertBatch(target?.id, exp, qty.toIntOrNull() ?: 0, hidden)
                    showAddBatch = false
                    editingBatch = null
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showAddBatch = false; editingBatch = null }) { Text("إلغاء") }
            }
        )
        if (showCal) {
            ExpiryCalendarDialog(
                initialValue = exp,
                onSelect = { exp = it; showCal = false },
                onDismiss = { showCal = false }
            )
        }
    }

    if (showAdjustBalance) {
        var newBal by remember { mutableStateOf(item.balance.toString()) }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdjustBalance = false },
            title = { Text("تعديل الرصيد يدوياً") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newBal,
                        onValueChange = { newBal = it },
                        label = { Text("الرصيد الجديد") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("سبب التعديل") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val v = newBal.toIntOrNull()
                    if (v != null) {
                        onRequestBalanceAdjust(v, reason)
                        showAdjustBalance = false
                    }
                }) { Text("اعتماد") }
            },
            dismissButton = {
                TextButton(onClick = { showAdjustBalance = false }) { Text("إلغاء") }
            }
        )
    }

    if (showAddNote) {
        var title by remember { mutableStateOf("ملاحظة على ${item.name}") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddNote = false },
            title = { Text("إضافة ملاحظة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") })
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("التفاصيل") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (body.isNotBlank()) {
                        onAddNote(title, body)
                        showAddNote = false
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddNote = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun ManageSectionsDialog(
    sections: List<SectionEntity>,
    onAdd: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onReorder: (List<String>) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<SectionEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إدارة الأقسام") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("قسم جديد") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (newName.isNotBlank()) {
                            onAdd(newName)
                            newName = ""
                        }
                    }) { Text("إضافة") }
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(sections, key = { it.key }) { sec ->
                        val idx = sections.indexOf(sec)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(sec.displayName, modifier = Modifier.weight(1f))
                            Row {
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val mutable = sections.map { it.key }.toMutableList()
                                        val prev = mutable[idx - 1]
                                        mutable[idx - 1] = mutable[idx]
                                        mutable[idx] = prev
                                        onReorder(mutable)
                                    }
                                ) { Icon(Icons.Default.ArrowUpward, contentDescription = "رفع") }
                                IconButton(
                                    enabled = idx < sections.lastIndex,
                                    onClick = {
                                        val mutable = sections.map { it.key }.toMutableList()
                                        val next = mutable[idx + 1]
                                        mutable[idx + 1] = mutable[idx]
                                        mutable[idx] = next
                                        onReorder(mutable)
                                    }
                                ) { Icon(Icons.Default.ArrowDownward, contentDescription = "خفض") }
                                IconButton(onClick = { renaming = sec; renameText = sec.displayName }) {
                                    Icon(Icons.Default.Edit, contentDescription = "تعديل")
                                }
                                IconButton(onClick = { onDelete(sec.key) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف", tint = StatusError)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )

    renaming?.let { target ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("إعادة تسمية القسم") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (renameText.isNotBlank()) {
                        onRename(target.key, renameText)
                        renaming = null
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun AddItemDialog(
    sections: List<SectionEntity>,
    companies: List<CompanyEntity>,
    initialSectionKey: String,
    settings: AppSettingsState,
    onConfirm: (sectionKey: String, name: String, balance: Int, company: String?, price: Double?, barcode: String?, expiry: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var secKey by remember { mutableStateOf(initialSectionKey) }
    var name by remember { mutableStateOf("") }
    var bal by remember { mutableStateOf("0") }
    var comp by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }
    var showCal by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة صنف جديد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sections.isEmpty()) {
                    Text("يرجى إضافة قسم أولاً", color = StatusError)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sections) { s ->
                            FilterChip(
                                selected = secKey == s.key,
                                onClick = { secKey = s.key },
                                label = { Text(s.displayName) }
                            )
                        }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الصنف *") }, singleLine = true)
                OutlinedTextField(
                    value = bal,
                    onValueChange = { bal = it.filter { c -> c.isDigit() || c == '-' } },
                    label = { Text("الرصيد الابتدائي") },
                    singleLine = true
                )
                if (settings.enableCompanies) {
                    OutlinedTextField(value = comp, onValueChange = { comp = it }, label = { Text("الشركة (اختياري)") }, singleLine = true)
                }
                if (settings.enablePricing) {
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("السعر (اختياري)") }, singleLine = true)
                }
                if (settings.enableBarcode) {
                    OutlinedTextField(value = barcode, onValueChange = { barcode = it }, label = { Text("الباركود (اختياري)") }, singleLine = true)
                }
                OutlinedButton(onClick = { showCal = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (expiry.isEmpty()) "تاريخ انتهاء أول دفعة (اختياري)" else "الانتهاء: $expiry")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = secKey.isNotEmpty() && name.isNotBlank(),
                onClick = {
                    onConfirm(
                        secKey,
                        name,
                        bal.toIntOrNull() ?: 0,
                        comp.ifBlank { null },
                        price.toDoubleOrNull(),
                        barcode.ifBlank { null },
                        expiry.ifBlank { null }
                    )
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )

    if (showCal) {
        ExpiryCalendarDialog(
            initialValue = expiry.ifEmpty { null },
            onSelect = { expiry = it; showCal = false },
            onDismiss = { showCal = false }
        )
    }
}

@Composable
fun MergeItemsDialog(
    items: List<ItemEntity>,
    onMerge: (Long, Long) -> Unit,
    onDismiss: () -> Unit
) {
    var sourceId by remember { mutableStateOf<Long?>(null) }
    var targetId by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(items, query) {
        val norm = ArabicNormalizer.normalizeArabic(query)
        items.filter { norm.isEmpty() || it.normalizedName.contains(norm) }.take(40)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("دمج صنفين") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("يُحذف الصنف المصدر ويُدمج رصيده ودفعاته وحركاته في الهدف مع حفظ اسمه القديم كمستعار.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("بحث...") }, singleLine = true)
                Text("المصدر: ${items.firstOrNull { it.id == sourceId }?.name ?: "اختر"}", fontWeight = FontWeight.Bold)
                Text("الهدف: ${items.firstOrNull { it.id == targetId }?.name ?: "اختر"}", fontWeight = FontWeight.Bold)
                LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.name, modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilterChip(selected = sourceId == item.id, onClick = { sourceId = item.id }, label = { Text("مصدر") })
                                FilterChip(selected = targetId == item.id, onClick = { targetId = item.id }, label = { Text("هدف") })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = sourceId != null && targetId != null && sourceId != targetId,
                onClick = { onMerge(sourceId!!, targetId!!) }
            ) { Text("دمج الآن") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun BulkMoveCompanyDialog(
    items: List<ItemEntity>,
    companies: List<CompanyEntity>,
    onMove: (List<Long>, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedIds = remember { mutableStateListOf<Long>() }
    var targetCompany by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("نقل جماعي إلى شركة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = targetCompany,
                    onValueChange = { targetCompany = it },
                    label = { Text("الشركة الهدف (فارغ = بدون شركة)") },
                    singleLine = true
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(companies) { c ->
                        AssistChip(onClick = { targetCompany = c.name }, label = { Text(c.name) })
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                    items(items.take(80), key = { it.id }) { item ->
                        val checked = item.id in selectedIds
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (checked) selectedIds.remove(item.id) else selectedIds.add(item.id)
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                if (it) selectedIds.add(item.id) else selectedIds.remove(item.id)
                            })
                            Text("${item.name} (${item.companyName ?: "—"})")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = selectedIds.isNotEmpty(), onClick = {
                onMove(selectedIds.toList(), targetCompany.ifBlank { null })
            }) { Text("نقل (${selectedIds.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun ManageCompaniesDialog(
    companies: List<CompanyEntity>,
    onAction: (action: String, id: Long?, name: String?, archived: Boolean?) -> Unit,
    onDismiss: () -> Unit
) {
    var newCompany by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إدارة الشركات") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newCompany, onValueChange = { newCompany = it }, label = { Text("شركة جديدة") }, modifier = Modifier.weight(1f))
                    Button(onClick = {
                        if (newCompany.isNotBlank()) {
                            onAction("add", null, newCompany, null)
                            newCompany = ""
                        }
                    }) { Text("إضافة") }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                    items(companies, key = { it.id }) { c ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(c.name + if (c.isArchived) " (مؤرشفة)" else "")
                            TextButton(onClick = { onAction("archive", c.id, null, !c.isArchived) }) {
                                Text(if (c.isArchived) "استعادة" else "أرشفة")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}
