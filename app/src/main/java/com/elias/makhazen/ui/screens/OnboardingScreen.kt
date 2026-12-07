package com.elias.makhazen.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.elias.makhazen.data.prefs.AppSettingsState
import com.elias.makhazen.ui.components.ExpiryCalendarDialog
import com.example.R

@Composable
fun OnboardingScreen(
    settings: AppSettingsState,
    onStepChange: (Int) -> Unit,
    onSetPreferredFolder: (String, String) -> Unit,
    onToggleCompanies: (Boolean) -> Unit,
    onTogglePricing: (Boolean) -> Unit,
    onToggleBarcode: (Boolean) -> Unit,
    onToggleCashCode: (Boolean) -> Unit,
    onToggleReturnTempNotice: (Boolean) -> Unit,
    onSetMinAcceptedDate: (String) -> Unit,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val step = settings.onboardingStep.coerceIn(0, 4)
    var showDatePicker by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> onStepChange(3) }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "المجلد المختار"
            onSetPreferredFolder(uri.toString(), label)
        }
    }

    Scaffold(
        topBar = {
            LinearProgressIndicator(
                progress = { (step + 1) / 5f },
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (step) {
                0 -> {
                    Image(
                        painter = painterResource(id = R.drawable.img_warehouse_hero),
                        contentDescription = "مخازن إلياس",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                    Text("مرحباً بك في مخازن إلياس", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "نظام متكامل لإدارة مخزن شركة الأدوية محلياً بالكامل على جهازك، دون الاعتماد على خادم خارجي.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("• تتبع الصلاحية وخصم الدفعات تلقائياً (FEFO)")
                            Text("• قراءة الفواتير بالصور عبر Gemini بمراجعة مزدوجة")
                            Text("• جرد عادي وبالدفعات واستيراد وتصدير Excel وPDF")
                            Text("• نسخ احتياطي ZIP مع مزامنة Google Drive اختيارية")
                        }
                    }
                }
                1 -> {
                    Text("إرشادات التشغيل السريع", style = MaterialTheme.typography.headlineMedium)
                    Card {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("1. يبدأ التطبيق بدون أقسام افتراضية — أضف أقسامك أو استورد ملف المخزون مباشرة.")
                            Text("2. لا يُخصم أي رصيد قبل مراجعة المستند وتأكيده.")
                            Text("3. أدخل مفتاح Gemini في الإعدادات لتفعيل قراءة صور الفواتير (يُحفظ مشفراً ولا يدخل النسخ الاحتياطي).")
                            Text("4. تُنشأ كلمة مرور العمليات الحساسة عند أول عملية تتطلبها ولا توجد كلمة مرور افتراضية.")
                        }
                    }
                }
                2 -> {
                    Text("إذن الإشعارات", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "يُستخدم إذن الإشعارات لتنبيهات النسخ الاحتياطي التلقائي واكتمال عمليات المسح.",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Button(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("منح إذن الإشعارات")
                        }
                    } else {
                        Text("الإصدار الحالي لا يتطلب طلب إذن إشعارات يدوي.", color = MaterialTheme.colorScheme.primary)
                    }
                }
                3 -> {
                    Text("مجلد الملفات المفضل", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "اختر مجلداً دائماً لحفظ ملفات التصدير والنسخ الاحتياطي عبر مدير الملفات المفضل.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = settings.preferredFileManagerLabel.ifBlank { "لم يتم اختيار مجلد بعد (يمكنك الاختيار لاحقاً)" },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Button(
                                onClick = { folderLauncher.launch(null) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("اختيار المجلد ومدير الملفات")
                            }
                        }
                    }
                }
                4 -> {
                    Text("أسلوب عملك والتاريخ المقبول", style = MaterialTheme.typography.headlineMedium)
                    Text("جميع الميزات الإضافية مغلقة افتراضياً — فعّل ما يناسب مخزنك:", style = MaterialTheme.typography.bodyMedium)
                    OnboardingSwitch("تصنيف الشركات", "ربط الأصناف بالشركات وتقاريرها", settings.enableCompanies, onToggleCompanies)
                    OnboardingSwitch("التسعير", "سعر الصنف ومقارنة سعر الفاتورة وقيمة المخزون", settings.enablePricing, onTogglePricing)
                    OnboardingSwitch("الباركود", "حقل فريد لكل صنف ومسح بالكاميرا", settings.enableBarcode, onToggleBarcode)
                    OnboardingSwitch("النقدي يحمل رقم عميل", "مطالبة أو تنبيه برقم العميل في النقدي", settings.cashHasCustomerCode, onToggleCashCode)
                    OnboardingSwitch("الإشعار المؤقت للمرتجع", "تتبع رقم الإشعار المؤقت في المرتجعات", settings.returnTempNoticeEnabled, onToggleReturnTempNotice)

                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("أقدم تاريخ مقبول للمستندات: ${settings.minAcceptedDate}")
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { onStepChange(step - 1) },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text("السابق") }
                }
                Button(
                    onClick = {
                        if (step < 4) onStepChange(step + 1) else onComplete()
                    },
                    modifier = Modifier.weight(2f).height(50.dp).testTag("onboarding_next")
                ) {
                    Text(if (step < 4) "التالي" else "ابدأ العمل الآن")
                }
            }
        }
    }

    if (showDatePicker) {
        ExpiryCalendarDialog(
            initialValue = settings.minAcceptedDate,
            allowMonthOnly = false,
            onSelect = {
                onSetMinAcceptedDate(it)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun OnboardingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onCheckedChange) }
    )
}
