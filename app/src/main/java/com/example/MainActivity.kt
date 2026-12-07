package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.elias.makhazen.data.excel.XlsxCodec
import com.elias.makhazen.data.export.ReportExporter
import com.elias.makhazen.domain.model.ScanJobStatus
import com.elias.makhazen.ui.components.AppLockScreen
import com.elias.makhazen.ui.components.FloatingCalculatorDialog
import com.elias.makhazen.ui.components.SensitiveAuthDialog
import com.elias.makhazen.ui.screens.*
import com.elias.makhazen.ui.theme.MakhazenTheme
import com.elias.makhazen.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

enum class BottomTab(val title: String) {
    HOME("الرئيسية"),
    INVENTORY("المخزون"),
    CUSTOMERS("العملاء"),
    HISTORY("السجل"),
    MORE("المزيد"),
    SETTINGS("الإعدادات")
}

sealed interface AppScreen {
    data object TabRoot : AppScreen
    data class ItemDetail(val itemId: Long) : AppScreen
    data object ScanQueue : AppScreen
    data object DocumentReview : AppScreen
    data object ManualDocument : AppScreen
    data object ImportCenter : AppScreen
    data class MoreSubPage(val pageId: String) : AppScreen
}

class MainActivity : FragmentActivity() {

    private var vmRef: MainViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val viewModel: MainViewModel = viewModel()
            vmRef = viewModel

            val settings by viewModel.settings.collectAsState()
            val isUnlocked by viewModel.isAppUnlocked.collectAsState()
            val sections by viewModel.sections.collectAsState()
            val items by viewModel.items.collectAsState()
            val batches by viewModel.batches.collectAsState()
            val documents by viewModel.documents.collectAsState()
            val documentLines by viewModel.documentLines.collectAsState()
            val movements by viewModel.movements.collectAsState()
            val customers by viewModel.customers.collectAsState()
            val companies by viewModel.companies.collectAsState()
            val stocktakes by viewModel.stocktakes.collectAsState()
            val scanJobs by viewModel.scanJobs.collectAsState()
            val auditLog by viewModel.auditLog.collectAsState()
            val notes by viewModel.notes.collectAsState()
            val cancelledNumbers by viewModel.cancelledNumbers.collectAsState()
            val incomingEntries by viewModel.incomingEntries.collectAsState()
            val undoSnapshots by viewModel.undoSnapshots.collectAsState()

            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(Unit) {
                viewModel.snackbarMessage.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }

            // Force complete Arabic RTL layout direction across the entire app
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MakhazenTheme(
                    palette = settings.themePalette,
                    darkTheme = settings.darkMode
                ) {
                    if (!isUnlocked && settings.appLockEnabled) {
                        AppLockScreen(
                            hasPassword = viewModel.hasPassword(),
                            onCreatePassword = { viewModel.setPassword(it) },
                            onVerifyPassword = { viewModel.verifyPassword(it) },
                            onUnlocked = { viewModel.markUnlocked() }
                        )
                        return@MakhazenTheme
                    }

                    if (!settings.onboardingCompleted) {
                        OnboardingScreen(
                            settings = settings,
                            onStepChange = { s -> scope.launch { viewModel.settingsStore.setOnboardingStep(s) } },
                            onSetPreferredFolder = { uri, lbl -> scope.launch { viewModel.settingsStore.setPreferredFileManager(uri, lbl) } },
                            onToggleCompanies = { v -> scope.launch { viewModel.settingsStore.setEnableCompanies(v) } },
                            onTogglePricing = { v -> scope.launch { viewModel.settingsStore.setEnablePricing(v) } },
                            onToggleBarcode = { v -> scope.launch { viewModel.settingsStore.setEnableBarcode(v) } },
                            onToggleCashCode = { v -> scope.launch { viewModel.settingsStore.setCashHasCustomerCode(v) } },
                            onToggleReturnTempNotice = { v -> scope.launch { viewModel.settingsStore.setReturnTempNoticeEnabled(v) } },
                            onSetMinAcceptedDate = { d -> scope.launch { viewModel.settingsStore.setMinAcceptedDate(d) } },
                            onComplete = { scope.launch { viewModel.settingsStore.setOnboardingCompleted(true) } }
                        )
                        return@MakhazenTheme
                    }

                    var currentTab by remember { mutableStateOf(BottomTab.HOME) }
                    // Independent per-tab navigation stacks that remember their position
                    val tabStacks = remember {
                        mutableStateMapOf(
                            BottomTab.HOME to listOf<AppScreen>(AppScreen.TabRoot),
                            BottomTab.INVENTORY to listOf<AppScreen>(AppScreen.TabRoot),
                            BottomTab.CUSTOMERS to listOf<AppScreen>(AppScreen.TabRoot),
                            BottomTab.HISTORY to listOf<AppScreen>(AppScreen.TabRoot),
                            BottomTab.MORE to listOf<AppScreen>(AppScreen.TabRoot),
                            BottomTab.SETTINGS to listOf<AppScreen>(AppScreen.TabRoot)
                        )
                    }
                    var settingsAnchor by remember { mutableStateOf<String?>(null) }
                    var showCalculator by remember { mutableStateOf(false) }
                    var pendingSensitiveAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

                    val currentStack = tabStacks[currentTab] ?: listOf(AppScreen.TabRoot)
                    val topScreen = currentStack.lastOrNull() ?: AppScreen.TabRoot

                    fun pushScreen(screen: AppScreen) {
                        val stack = tabStacks[currentTab] ?: listOf(AppScreen.TabRoot)
                        tabStacks[currentTab] = stack + screen
                    }

                    fun popScreen() {
                        val stack = tabStacks[currentTab] ?: listOf(AppScreen.TabRoot)
                        if (stack.size > 1) {
                            tabStacks[currentTab] = stack.dropLast(1)
                        }
                    }

                    fun selectTab(tab: BottomTab) {
                        if (currentTab == tab) {
                            // Re-tapping highlighted tab pops back to first screen in that tab
                            tabStacks[tab] = listOf(AppScreen.TabRoot)
                        } else {
                            currentTab = tab
                        }
                    }

                    BackHandler(enabled = currentStack.size > 1 || currentTab != BottomTab.HOME) {
                        if (currentStack.size > 1) {
                            popScreen()
                        } else {
                            currentTab = BottomTab.HOME
                        }
                    }

                    val hideBottomBar = topScreen is AppScreen.ScanQueue ||
                        topScreen is AppScreen.DocumentReview ||
                        topScreen is AppScreen.ManualDocument ||
                        topScreen is AppScreen.ImportCenter ||
                        (topScreen is AppScreen.MoreSubPage && topScreen.pageId in listOf("stocktake_center", "tools_notes"))

                    val readyScanCount = scanJobs.count { it.status == ScanJobStatus.READY }

                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        floatingActionButton = {
                            FloatingActionButton(
                                onClick = { showCalculator = true },
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.testTag("floating_calculator_fab")
                            ) {
                                Icon(Icons.Default.Calculate, contentDescription = "الحاسبة")
                            }
                        },
                        bottomBar = {
                            if (!hideBottomBar) {
                                NavigationBar(windowInsets = WindowInsets.navigationBars) {
                                    BottomTab.entries.forEach { tab ->
                                        val selected = currentTab == tab
                                        val icon = when (tab) {
                                            BottomTab.HOME -> Icons.Default.Home
                                            BottomTab.INVENTORY -> Icons.Default.Inventory2
                                            BottomTab.CUSTOMERS -> Icons.Default.People
                                            BottomTab.HISTORY -> Icons.Default.ReceiptLong
                                            BottomTab.MORE -> Icons.Default.GridView
                                            BottomTab.SETTINGS -> Icons.Default.Settings
                                        }
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { selectTab(tab) },
                                            icon = { Icon(icon, contentDescription = tab.title) },
                                            label = { Text(tab.title, maxLines = 1) },
                                            modifier = Modifier.testTag("tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                            when (topScreen) {
                                is AppScreen.TabRoot -> {
                                    when (currentTab) {
                                        BottomTab.HOME -> HomeScreen(
                                            sections = sections,
                                            items = items,
                                            batches = batches,
                                            settings = settings,
                                            readyScanCount = readyScanCount,
                                            onAddSection = { viewModel.addSection(it) },
                                            onOpenImport = { pushScreen(AppScreen.ImportCenter) },
                                            onNavigateShortcut = { sid ->
                                                when (sid) {
                                                    "scan" -> pushScreen(AppScreen.ScanQueue)
                                                    "manual_doc" -> pushScreen(AppScreen.ManualDocument)
                                                    "stocktake" -> pushScreen(AppScreen.MoreSubPage("stocktake_center"))
                                                    "reports" -> pushScreen(AppScreen.MoreSubPage("reports_movement"))
                                                    "missing_invoices" -> pushScreen(AppScreen.MoreSubPage("docs_missing"))
                                                    "import_stock" -> pushScreen(AppScreen.ImportCenter)
                                                    "settings_gemini", "settings_backup" -> {
                                                        settingsAnchor = sid
                                                        currentTab = BottomTab.SETTINGS
                                                    }
                                                }
                                            },
                                            onOpenAttentionPage = { pageId -> pushScreen(AppScreen.MoreSubPage(pageId)) },
                                            onBackupNow = { viewModel.createManualBackup() },
                                            onSaveShortcuts = { list -> scope.launch { viewModel.settingsStore.setHomeShortcuts(list) } }
                                        )
                                        BottomTab.INVENTORY -> InventoryScreen(
                                            sections = sections,
                                            items = items,
                                            batches = batches,
                                            companies = companies,
                                            settings = settings,
                                            onSaveLastState = { s, q -> scope.launch { viewModel.settingsStore.setLastInventoryState(s, q) } },
                                            onOpenItem = { itemId -> pushScreen(AppScreen.ItemDetail(itemId)) },
                                            onAddSection = { viewModel.addSection(it) },
                                            onRenameSection = { k, n -> viewModel.renameSection(k, n) },
                                            onReorderSections = { keys -> viewModel.reorderSections(keys) },
                                            onDeleteSection = { k -> viewModel.deleteSection(k) },
                                            onAddItem = { s, n, b, c, p, bc, e -> viewModel.addItem(s, n, b, c, p, bc, e) },
                                            onMergeItems = { src, dst -> viewModel.mergeItems(src, dst) },
                                            onBulkMoveCompany = { ids, c -> viewModel.bulkMoveCompany(ids, c) },
                                            onManageCompanies = { act, id, name, arch ->
                                                when (act) {
                                                    "add" -> name?.let { viewModel.addCompany(it) }
                                                    "archive" -> if (id != null && arch != null) viewModel.toggleCompanyArchive(id, arch)
                                                }
                                            }
                                        )
                                        BottomTab.CUSTOMERS -> CustomersScreen(
                                            customers = customers,
                                            documents = documents,
                                            documentLines = documentLines,
                                            items = items,
                                            settings = settings
                                        )
                                        BottomTab.HISTORY -> DocumentsHistoryScreen(
                                            documents = documents,
                                            documentLines = documentLines,
                                            sections = sections,
                                            items = items,
                                            settings = settings,
                                            onEditDocument = { doc ->
                                                viewModel.openExistingDocumentInReview(doc)
                                                pushScreen(AppScreen.DocumentReview)
                                            },
                                            onDeleteDocument = { id -> viewModel.deleteDocument(id) },
                                            onExportDocuments = { docs ->
                                                val itemsMap = items.associateBy { it.id }
                                                val linesMap = documentLines.groupBy { it.documentId }
                                                val rows = docs.flatMap { d ->
                                                    linesMap[d.id].orEmpty().map { l ->
                                                        listOf(d.type.arabicLabel, d.number, d.date, d.customerName, itemsMap[l.itemId]?.name ?: l.readName, l.quantity.toString(), l.bonus.toString())
                                                    }
                                                }
                                                val file = File(ReportExporter.getExportsDir(this@MainActivity), "سجل_المستندات_${LocalDate.now()}.xlsx")
                                                ReportExporter.writeXlsx(file, listOf(XlsxCodec.SheetData("السجل", listOf(listOf("النوع", "الرقم", "التاريخ", "العميل", "الصنف", "الكمية", "العرض")) + rows)))
                                                viewModel.deliverExportedFile(file, ReportExporter.ExportFormat.XLSX.mimeType)
                                            }
                                        )
                                        BottomTab.MORE -> MoreHubScreen(
                                            settings = settings,
                                            onReorderMore = { list -> scope.launch { viewModel.settingsStore.setMoreOrder(list) } },
                                            onOpenPage = { pageId ->
                                                if (pageId == "docs_archive") {
                                                    currentTab = BottomTab.HISTORY
                                                } else {
                                                    pushScreen(AppScreen.MoreSubPage(pageId))
                                                }
                                            }
                                        )
                                        BottomTab.SETTINGS -> SettingsScreen(
                                            viewModel = viewModel,
                                            settings = settings,
                                            initialSectionAnchor = settingsAnchor,
                                            onRequestSensitiveAction = { title, action ->
                                                pendingSensitiveAction = title to action
                                            },
                                            onOpenBalanceIntegrity = { pushScreen(AppScreen.MoreSubPage("tools_balance_integrity")) },
                                            onReplayOnboarding = {
                                                scope.launch { viewModel.settingsStore.setOnboardingCompleted(false) }
                                            }
                                        )
                                    }
                                }
                                is AppScreen.ItemDetail -> {
                                    val item = items.firstOrNull { it.id == topScreen.itemId }
                                    if (item == null) {
                                        popScreen()
                                    } else {
                                        val itemMovements by viewModel.repo.observeItemMovements(item.id).collectAsState(initial = emptyList())
                                        ItemDetailScreen(
                                            item = item,
                                            sectionName = sections.firstOrNull { it.key == item.sectionKey }?.displayName ?: item.sectionKey,
                                            batches = batches.filter { it.itemId == item.id },
                                            movements = itemMovements,
                                            notes = notes.filter { it.linkedItemId == item.id },
                                            companies = companies,
                                            settings = settings,
                                            onBack = { popScreen() },
                                            onUpdateDetails = { n, c, p, bc, arch -> viewModel.updateItemDetails(item.id, n, c, p, bc, arch) },
                                            onRequestBalanceAdjust = { newBal, reason ->
                                                pendingSensitiveAction = "تعديل رصيد ${item.name}" to {
                                                    viewModel.adjustItemBalance(item.id, newBal, reason)
                                                }
                                            },
                                            onUpsertBatch = { bid, exp, qty, hid -> viewModel.upsertBatch(item.id, bid, exp, qty, hid) },
                                            onDeleteBatch = { bid -> viewModel.deleteBatch(bid) },
                                            onAddNote = { t, b -> scope.launch { viewModel.repo.saveNote(title = t, body = b, linkedItemId = item.id) } }
                                        )
                                    }
                                }
                                is AppScreen.ScanQueue -> ScanQueueScreen(
                                    jobs = scanJobs,
                                    onEnqueueImages = { viewModel.enqueueScanImages(it) },
                                    onRetryJob = { viewModel.retryScanJob(it) },
                                    onDeleteJob = { viewModel.deleteScanJob(it) },
                                    onOpenJobReview = { job ->
                                        viewModel.openJobInReview(job)
                                        pushScreen(AppScreen.DocumentReview)
                                    },
                                    onOpenAllReady = {
                                        viewModel.loadReadyJobsIntoReview()
                                        pushScreen(AppScreen.DocumentReview)
                                    },
                                    onBack = { popScreen() }
                                )
                                is AppScreen.DocumentReview -> DocumentReviewScreen(
                                    viewModel = viewModel,
                                    sections = sections,
                                    items = items,
                                    customers = customers,
                                    documents = documents,
                                    companies = companies,
                                    settings = settings,
                                    onBack = { popScreen() }
                                )
                                is AppScreen.ManualDocument -> ManualDocumentScreen(
                                    viewModel = viewModel,
                                    sections = sections,
                                    items = items,
                                    batches = batches,
                                    customers = customers,
                                    documents = documents,
                                    settings = settings,
                                    onBack = { popScreen() }
                                )
                                is AppScreen.ImportCenter -> ImportCenterScreen(
                                    viewModel = viewModel,
                                    sections = sections,
                                    items = items,
                                    onOpenInvoiceInReview = { pushScreen(AppScreen.DocumentReview) },
                                    onBack = { popScreen() }
                                )
                                is AppScreen.MoreSubPage -> {
                                    when (topScreen.pageId) {
                                        "attention_expiring", "attention_expired", "attention_low_stock", "attention_today" -> {
                                            AttentionListScreen(
                                                mode = topScreen.pageId,
                                                items = items,
                                                batches = batches,
                                                sections = sections,
                                                settings = settings,
                                                onOpenItem = { pushScreen(AppScreen.ItemDetail(it)) },
                                                onBack = { popScreen() }
                                            )
                                        }
                                        "docs_return_notices" -> ReturnNoticesScreen(documents, sections) { popScreen() }
                                        "docs_missing" -> MissingInvoicesScreen(viewModel, documents, cancelledNumbers, sections) { popScreen() }
                                        "stocktake_center" -> StocktakeCenterScreen(
                                            viewModel = viewModel,
                                            sections = sections,
                                            items = items,
                                            companies = companies,
                                            stocktakes = stocktakes,
                                            settings = settings,
                                            onRequestSensitiveAction = { title, act -> pendingSensitiveAction = title to act },
                                            onBack = { popScreen() }
                                        )
                                        "batch_integrity" -> BatchIntegrityScreen(viewModel, items, batches, sections) { popScreen() }
                                        "incoming_admin" -> IncomingAdminScreen(
                                            viewModel = viewModel,
                                            entries = incomingEntries,
                                            items = items,
                                            sections = sections,
                                            onRequestSensitiveAction = { title, act -> pendingSensitiveAction = title to act },
                                            onBack = { popScreen() }
                                        )
                                        "reports_movement" -> MovementAndSalesReportScreen(viewModel, items, batches, movements, sections, settings) { popScreen() }
                                        "reports_top_stagnant" -> TopAndStagnantReportScreen(items, batches, movements) { popScreen() }
                                        "reports_companies" -> CompanySummaryScreen(viewModel, items, batches, movements, documents, documentLines) { popScreen() }
                                        "tools_notes" -> NotesScreen(viewModel, notes) { popScreen() }
                                        "tools_export_items", "tools_export_docs" -> ExportItemsAndDocsScreen(
                                            mode = topScreen.pageId,
                                            viewModel = viewModel,
                                            items = items,
                                            batches = batches,
                                            sections = sections,
                                            documents = documents,
                                            documentLines = documentLines,
                                            settings = settings,
                                            onBack = { popScreen() }
                                        )
                                        "tools_audit", "tools_balance_integrity", "tools_undo" -> AuditAndIntegrityAndUndoScreens(
                                            mode = topScreen.pageId,
                                            viewModel = viewModel,
                                            auditLog = auditLog,
                                            items = items,
                                            movements = movements,
                                            undoSnapshots = undoSnapshots,
                                            onRequestSensitiveAction = { title, act -> pendingSensitiveAction = title to act },
                                            onBack = { popScreen() }
                                        )
                                        else -> popScreen()
                                    }
                                }
                            }
                        }
                    }

                    if (showCalculator) {
                        FloatingCalculatorDialog(
                            history = settings.calcHistory,
                            onEvaluate = { viewModel.evaluateAndRecordCalc(it) },
                            onClearHistory = { scope.launch { viewModel.settingsStore.clearCalcHistory() } },
                            onDismiss = { showCalculator = false }
                        )
                    }

                    pendingSensitiveAction?.let { (title, action) ->
                        SensitiveAuthDialog(
                            actionTitle = title,
                            hasPassword = viewModel.hasPassword(),
                            biometricEnabled = settings.biometricConfirmSensitive,
                            onCreatePassword = { viewModel.setPassword(it) },
                            onVerifyPassword = { viewModel.verifyPassword(it) },
                            onSuccess = {
                                pendingSensitiveAction = null
                                action()
                            },
                            onDismiss = { pendingSensitiveAction = null }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vmRef?.checkLockOnResume()
    }
}
