package com.elias.makhazen.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.elias.makhazen.data.db.entity.ItemBatchEntity
import com.elias.makhazen.data.db.entity.ItemEntity
import com.elias.makhazen.data.db.entity.SectionEntity
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.domain.date.ExpiryDateParser
import com.elias.makhazen.domain.inventory.InventoryRules
import com.elias.makhazen.domain.model.BackupFrequency
import com.elias.makhazen.domain.model.BatchInfo
import com.elias.makhazen.ui.components.MetricBadge
import com.elias.makhazen.ui.components.ShortcutActionTile
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import com.example.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ShortcutDef(val id: String, val label: String)

val ALL_SHORTCUTS = listOf(
    ShortcutDef("scan", "مسح فاتورة (Gemini)"),
    ShortcutDef("manual_doc", "مستند يدوي"),
    ShortcutDef("stocktake", "الجرد"),
    ShortcutDef("reports", "تقرير الحركة"),
    ShortcutDef("missing_invoices", "الفواتير الناقصة"),
    ShortcutDef("import_stock", "استيراد المخزون"),
    ShortcutDef("settings_gemini", "إعدادات Gemini"),
    ShortcutDef("settings_backup", "إعدادات النسخ")
)

@Composable
fun HomeScreen(
    sections: List<SectionEntity>,
    items: List<ItemEntity>,
    batches: List<ItemBatchEntity>,
    settings: AppSettingsState,
    readyScanCount: Int,
    onAddSection: (String) -> Unit,
    onOpenImport: () -> Unit,
    onNavigateShortcut: (String) -> Unit,
    onOpenAttentionPage: (String) -> Unit,
    onBackupNow: () -> Unit,
    onSaveShortcuts: (List<String>) -> Unit
) {
    val today = remember { LocalDate.now() }
    val batchesByItem = remember(batches) { batches.groupBy { it.itemId } }

    var showAddSectionDialog by remember { mutableStateOf(false) }
    var showEditShortcuts by remember { mutableStateOf(false) }

    val activeItems = remember(items) { items.filter { !it.isArchived } }

    val lowStockCount = remember(activeItems, batchesByItem, settings.lowStockThreshold) {
        activeItems.count { item ->
            val bs = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            val salable = InventoryRules.salableStock(item.balance, bs, today)
            !InventoryRules.isFullyExpiredItem(item.balance, bs, today) && salable in 0..settings.lowStockThreshold
        }
    }

    val expiredCount = remember(activeItems, batchesByItem) {
        activeItems.count { item ->
            val bs = batchesByItem[item.id].orEmpty().map { BatchInfo(it.id, it.itemId, it.expiryDate, it.quantity, it.isHidden) }
            InventoryRules.expiredBatchQuantity(bs, today) > 0
        }
    }

    val expiringSoonCount = remember(activeItems, batchesByItem, settings.expiryWarningDays) {
        activeItems.count { item ->
            batchesByItem[item.id].orEmpty().any { b ->
                b.quantity > 0 && ExpiryDateParser.isExpiringSoon(b.expiryDate, today, settings.expiryWarningDays.toLong())
            }
        }
    }

    val backupOverdue = remember(settings.lastBackupTimestamp, settings.backupFrequency) {
        val days = when (settings.backupFrequency) {
            BackupFrequency.OFF -> 7L
            else -> settings.backupFrequency.intervalDays + 1L
        }
        settings.lastBackupTimestamp == 0L ||
            (System.currentTimeMillis() - settings.lastBackupTimestamp) > days * 86_400_000L
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (sections.isEmpty()) {
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_warehouse_hero),
                            contentDescription = "بداية المخزن",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Text("المخزن فارغ — لا توجد أقسام بعد", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "أضف أول قسم في مخزنك أو استورد ملف المخزون الموجود لتبدأ العمل فوراً.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { showAddSectionDialog = true },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("empty_add_section_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("إضافة قسم")
                            }
                            FilledTonalButton(
                                onClick = onOpenImport,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("empty_import_stock_btn")
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("استيراد المخزون")
                            }
                        }
                    }
                }
            }
        }

        // Alert cards: Low stock, Expired, Expiring soon
        item {
            Text("حالة المخزن السريعة", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { onOpenAttentionPage("attention_low_stock") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    MetricBadge("على وشك النفاذ", lowStockCount.toString(), StatusWarning, Modifier.fillMaxWidth())
                }
                Surface(
                    onClick = { onOpenAttentionPage("attention_expired") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    MetricBadge("المنتهي", expiredCount.toString(), StatusError, Modifier.fillMaxWidth())
                }
                Surface(
                    onClick = { onOpenAttentionPage("attention_expiring") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    MetricBadge("قريب الانتهاء", expiringSoonCount.toString(), MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth())
                }
            }
        }

        // Backup status card
        item {
            ElevatedCard(
                colors = CardDefaults.elevatedCardColors(
                    containerColor = if (backupOverdue) StatusWarning.copy(alpha = 0.12f)
                    else StatusSuccess.copy(alpha = 0.10f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (backupOverdue) "تنبيه: النسخ الاحتياطي متأخر" else "النسخ الاحتياطي محدّث",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (backupOverdue) StatusWarning else StatusSuccess
                        )
                        val lastStr = if (settings.lastBackupTimestamp == 0L) {
                            "لم تُنشأ نسخة احتياطية بعد"
                        } else {
                            val d = Instant.ofEpochMilli(settings.lastBackupTimestamp)
                                .atZone(ZoneId.systemDefault()).toLocalDate()
                            "آخر نسخة: $d"
                        }
                        Text(lastStr, style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(
                        onClick = onBackupNow,
                        modifier = Modifier.testTag("home_backup_now_btn")
                    ) {
                        Text("نسخ الآن")
                    }
                }
            }
        }

        // Customizable shortcuts
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الاختصارات السريعة", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showEditShortcuts = true }) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تخصيص")
                }
            }
            val shortcutChunks = settings.homeShortcuts.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shortcutChunks.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { sid ->
                            val label = ALL_SHORTCUTS.firstOrNull { it.id == sid }?.label ?: sid
                            val icon = when (sid) {
                                "scan" -> Icons.Default.DocumentScanner
                                "manual_doc" -> Icons.Default.EditNote
                                "stocktake" -> Icons.Default.FactCheck
                                "reports" -> Icons.Default.Assessment
                                "missing_invoices" -> Icons.Default.FindInPage
                                "import_stock" -> Icons.Default.FileUpload
                                "settings_gemini" -> Icons.Default.AutoAwesome
                                else -> Icons.Default.Backup
                            }
                            ShortcutActionTile(
                                title = label,
                                icon = icon,
                                badgeCount = if (sid == "scan") readyScanCount else 0,
                                onClick = { onNavigateShortcut(sid) },
                                modifier = Modifier.weight(1f).testTag("shortcut_$sid")
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showAddSectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddSectionDialog = false },
            title = { Text("إضافة قسم جديد") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم القسم (مثال: أدوية أطفال)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_section_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onAddSection(name)
                            showAddSectionDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_add_section_btn")
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showAddSectionDialog = false }) { Text("إلغاء") }
            }
        )
    }

    if (showEditShortcuts) {
        val selected = remember { mutableStateListOf<String>().apply { addAll(settings.homeShortcuts) } }
        AlertDialog(
            onDismissRequest = { showEditShortcuts = false },
            title = { Text("تخصيص اختصارات الرئيسية") },
            text = {
                Column {
                    ALL_SHORTCUTS.forEach { def ->
                        val isChecked = def.id in selected
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(def.label, style = MaterialTheme.typography.bodyMedium)
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    if (checked) selected.add(def.id) else selected.remove(def.id)
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveShortcuts(selected.toList())
                    showEditShortcuts = false
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showEditShortcuts = false }) { Text("إلغاء") }
            }
        )
    }
}
