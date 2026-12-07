package com.elias.makhazen.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.elias.makhazen.data.ocr.ImageProcessor
import com.elias.makhazen.data.prefs.CalcHistoryEntry
import com.elias.makhazen.domain.calculator.ExpressionEvaluator
import com.elias.makhazen.ui.theme.MonoFontFamily
import com.elias.makhazen.ui.theme.StatusError
import com.elias.makhazen.ui.theme.StatusInfo
import com.elias.makhazen.ui.theme.StatusSuccess
import com.elias.makhazen.ui.theme.StatusWarning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun MetricBadge(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                color = color,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Custom numeric field that opens the app's own numeric keypad instead of the system keyboard.
 */
@Composable
fun AppNumericField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    testTag: String = "numeric_field"
) {
    val borderColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(if (isActive) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value.ifEmpty { "0" },
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun InAppNumericKeypad(
    title: String,
    currentValue: String,
    allowDecimal: Boolean = false,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        tonalElevation = 6.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = currentValue.ifEmpty { "0" },
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(if (allowDecimal) "." else "C", "0", "DEL")
            )
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { key ->
                        FilledTonalButton(
                            onClick = {
                                when (key) {
                                    "DEL" -> onValueChange(if (currentValue.isNotEmpty()) currentValue.dropLast(1) else "")
                                    "C" -> onValueChange("")
                                    "." -> if (allowDecimal && !currentValue.contains(".")) {
                                        onValueChange((currentValue.ifEmpty { "0" }) + ".")
                                    }
                                    else -> {
                                        val next = if (currentValue == "0") key else currentValue + key
                                        onValueChange(next)
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("numpad_$key")
                        ) {
                            if (key == "DEL") {
                                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "حذف")
                            } else {
                                Text(key, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily))
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("مسح")
                }
                Button(
                    onClick = onDone,
                    modifier = Modifier.weight(2f).height(48.dp).testTag("numpad_done")
                ) {
                    Text("تم")
                }
            }
        }
    }
}

@Composable
fun FloatingCalculatorDialog(
    history: List<CalcHistoryEntry>,
    onEvaluate: (String) -> ExpressionEvaluator.EvalResult,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    var expression by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }

    val livePreview by remember(expression) {
        derivedStateOf {
            if (expression.isBlank()) ""
            else when (val r = ExpressionEvaluator.evaluate(expression)) {
                is ExpressionEvaluator.EvalResult.Success -> "= ${r.formatted}"
                is ExpressionEvaluator.EvalResult.Error -> ""
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الحاسبة")
                Row {
                    IconButton(onClick = { showHistory = !showHistory }) {
                        Icon(Icons.Default.History, contentDescription = "سجل العمليات")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = expression.ifEmpty { "0" },
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                            textAlign = TextAlign.End
                        )
                        if (livePreview.isNotEmpty()) {
                            Text(
                                text = livePreview,
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showHistory) {
                    Column(modifier = Modifier.heightIn(max = 160.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("السجل (حتى 100 عملية)", style = MaterialTheme.typography.labelLarge)
                            TextButton(onClick = onClearHistory) { Text("مسح السجل") }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(history) { h ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expression = h.result; showHistory = false }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(h.expression, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily))
                                    Text("= ${h.result}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                val buttons = listOf(
                    listOf("C", "(", ")", "÷"),
                    listOf("7", "8", "9", "×"),
                    listOf("4", "5", "6", "−"),
                    listOf("1", "2", "3", "+"),
                    listOf("%", "0", ".", "=")
                )
                buttons.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { b ->
                            val isOp = b in listOf("÷", "×", "−", "+", "=", "%")
                            val btnModifier = Modifier.weight(1f).height(48.dp).testTag("calc_$b")
                            if (b == "=") {
                                Button(
                                    onClick = {
                                        val res = onEvaluate(expression)
                                        if (res is ExpressionEvaluator.EvalResult.Success) {
                                            expression = res.formatted
                                        }
                                    },
                                    modifier = btnModifier
                                ) { Text("=") }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        when (b) {
                                            "C" -> expression = ""
                                            else -> expression += b
                                        }
                                    },
                                    colors = if (isOp) ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                    ) else ButtonDefaults.filledTonalButtonColors(),
                                    modifier = btnModifier
                                ) {
                                    Text(b, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { if (expression.isNotEmpty()) expression = expression.dropLast(1) }) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "تراجع")
                        Spacer(Modifier.width(4.dp))
                        Text("مسح آخر رقم")
                    }
                }
            }
        },
        confirmButton = {}
    )
}

/**
 * Prompts user to set password on first sensitive operation (no default password!)
 * or verify existing password / biometric.
 */
@Composable
fun SensitiveAuthDialog(
    actionTitle: String,
    hasPassword: Boolean,
    biometricEnabled: Boolean,
    onCreatePassword: (String) -> Unit,
    onVerifyPassword: (String) -> Boolean,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pass1 by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (hasPassword && biometricEnabled) {
            triggerBiometricPrompt(
                context = context,
                title = "تأكيد العملية: $actionTitle",
                onSuccess = onSuccess,
                onError = {}
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (hasPassword) "تأكيد العملية الحساسة" else "إنشاء كلمة مرور لأول مرة")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (hasPassword) {
                        "أدخل كلمة المرور لتنفيذ: $actionTitle"
                    } else {
                        "لا توجد كلمة مرور افتراضية. أنشئ كلمة مرور الآن لتأمين العمليات الحساسة (لا يمكن استرجاعها لاحقاً):"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = pass1,
                    onValueChange = { pass1 = it; errorMsg = null },
                    label = { Text("كلمة المرور") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auth_password_input")
                )
                if (!hasPassword) {
                    OutlinedTextField(
                        value = pass2,
                        onValueChange = { pass2 = it; errorMsg = null },
                        label = { Text("تأكيد كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_password_confirm")
                    )
                }
                errorMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (hasPassword && biometricEnabled) {
                    OutlinedButton(
                        onClick = {
                            triggerBiometricPrompt(
                                context = context,
                                title = "تأكيد بالبصمة",
                                onSuccess = onSuccess,
                                onError = { errorMsg = it }
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تأكيد بالبصمة")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!hasPassword) {
                        if (pass1.length < 4) {
                            errorMsg = "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل"
                        } else if (pass1 != pass2) {
                            errorMsg = "كلمتا المرور غير متطابقتين"
                        } else {
                            onCreatePassword(pass1)
                            onSuccess()
                        }
                    } else {
                        if (onVerifyPassword(pass1)) {
                            onSuccess()
                        } else {
                            errorMsg = "كلمة المرور غير صحيحة"
                        }
                    }
                },
                modifier = Modifier.testTag("auth_confirm_btn")
            ) {
                Text(if (hasPassword) "تأكيد" else "حفظ ومتابعة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
fun AppLockScreen(
    hasPassword: Boolean,
    onCreatePassword: (String) -> Unit,
    onVerifyPassword: (String) -> Boolean,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        triggerBiometricPrompt(
            context = context,
            title = "فتح قفل مخازن إلياس",
            onSuccess = onUnlocked,
            onError = {}
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text("التطبيق مقفل", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "استخدم البصمة / قفل الجهاز أو كلمة المرور للمتابعة",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    triggerBiometricPrompt(
                        context = context,
                        title = "فتح قفل مخازن إلياس",
                        onSuccess = onUnlocked,
                        onError = { errorMsg = it }
                    )
                },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Default.Fingerprint, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("فتح بالبصمة أو قفل الهاتف")
            }
            if (hasPassword) {
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errorMsg = null },
                    label = { Text("أو أدخل كلمة المرور") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = {
                        if (onVerifyPassword(password)) onUnlocked()
                        else errorMsg = "كلمة المرور غير صحيحة"
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("دخول")
                }
            }
            errorMsg?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

fun triggerBiometricPrompt(
    context: Context,
    title: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    val activity = context as? FragmentActivity
    if (activity == null) {
        onError("تعذر تشغيل المصادقة الحيوية")
        return
    }
    val bm = BiometricManager.from(context)
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        onError("البصمة أو قفل الشاشة غير مفعّل على الجهاز")
        return
    }
    val executor = ContextCompat.getMainExecutor(context)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString())
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setAllowedAuthenticators(authenticators)
        .build()
    prompt.authenticate(info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryCalendarDialog(
    initialValue: String?,
    allowMonthOnly: Boolean = true,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var modeMonthOnly by remember { mutableStateOf(allowMonthOnly && (initialValue?.length == 7)) }
    val datePickerState = rememberDatePickerState()
    var year by remember { mutableStateOf(YearMonth.now().year + 1) }
    var month by remember { mutableStateOf(YearMonth.now().monthValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("اختيار التاريخ")
                if (allowMonthOnly) {
                    FilterChip(
                        selected = modeMonthOnly,
                        onClick = { modeMonthOnly = !modeMonthOnly },
                        label = { Text(if (modeMonthOnly) "شهر وسنة" else "يوم كامل") }
                    )
                }
            }
        },
        text = {
            if (modeMonthOnly) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { year-- }) { Icon(Icons.Default.Remove, contentDescription = "سنة سابقة") }
                        Text("$year", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily))
                        IconButton(onClick = { year++ }) { Icon(Icons.Default.Add, contentDescription = "سنة تالية") }
                    }
                    val chunks = (1..12).chunked(4)
                    chunks.forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { m ->
                                val selected = m == month
                                FilterChip(
                                    selected = selected,
                                    onClick = { month = m },
                                    label = { Text("%02d".format(m)) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    Text(
                        "الشهر وحده يُحسب حتى نهاية الشهر (%04d-%02d)".format(year, month),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                DatePicker(state = datePickerState, showModeToggle = false)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (modeMonthOnly) {
                    onSelect("%04d-%02d".format(year, month))
                } else {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val ld = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        onSelect(ld.toString())
                    } else {
                        onSelect(LocalDate.now().toString())
                    }
                }
            }) { Text("اختيار") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
fun InvoicePhotoViewerDialog(
    imagePaths: List<String>,
    onAddPhoto: (() -> Unit)? = null,
    onReplacePhoto: ((Int) -> Unit)? = null,
    onDeletePhoto: ((Int) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedIndex by remember(imagePaths) { mutableStateOf(0.coerceAtMost((imagePaths.size - 1).coerceAtLeast(0))) }
    var scale by remember(selectedIndex) { mutableStateOf(1f) }
    val currentPath = imagePaths.getOrNull(selectedIndex)
    val bitmap = remember(currentPath) {
        currentPath?.let {
            val file = ImageProcessor.resolveInvoiceFile(context, it)
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("صور الفاتورة (${imagePaths.size})")
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "إغلاق") }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.06f))
                        .pointerInput(selectedIndex) {
                            detectTransformGestures { _, _, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 4f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "صورة الفاتورة",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(scaleX = scale, scaleY = scale)
                        )
                    } else {
                        Text("لا توجد صورة")
                    }
                }

                if (imagePaths.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(imagePaths.indices.toList()) { idx ->
                            val f = ImageProcessor.resolveInvoiceFile(context, imagePaths[idx])
                            val thumb = remember(imagePaths[idx]) {
                                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                            }
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (idx == selectedIndex) 2.dp else 1.dp,
                                        color = if (idx == selectedIndex) MaterialTheme.colorScheme.primary else Color.Gray,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { selectedIndex = idx },
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "مصغرة ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onAddPhoto != null) {
                        FilledTonalButton(onClick = onAddPhoto, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إضافة", maxLines = 1)
                        }
                    }
                    if (onReplacePhoto != null && currentPath != null) {
                        FilledTonalButton(onClick = { onReplacePhoto(selectedIndex) }, modifier = Modifier.weight(1f)) {
                            Text("استبدال", maxLines = 1)
                        }
                    }
                    if (onDeletePhoto != null && currentPath != null) {
                        FilledTonalButton(onClick = { onDeletePhoto(selectedIndex) }, modifier = Modifier.weight(1f)) {
                            Text("حذف", maxLines = 1, color = StatusError)
                        }
                    }
                    if (currentPath != null) {
                        FilledTonalButton(
                            onClick = {
                                val f = ImageProcessor.resolveInvoiceFile(context, currentPath)
                                if (f.exists()) {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "مشاركة صورة الفاتورة"))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "مشاركة", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

fun launchGoogleBarcodeScanner(
    context: Context,
    onResult: (String) -> Unit,
    onError: (String) -> Unit
) {
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
        .enableAutoZoom()
        .build()
    val scanner = GmsBarcodeScanning.getClient(context, options)
    scanner.startScan()
        .addOnSuccessListener { barcode ->
            val raw = barcode.rawValue?.trim()
            if (!raw.isNullOrEmpty()) onResult(raw)
        }
        .addOnFailureListener { e ->
            onError(e.localizedMessage ?: "ماسح الباركود غير متاح حالياً")
        }
}

@Composable
fun ShortcutActionTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0
) {
    ElevatedCard(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 64.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2)
            }
            if (badgeCount > 0) {
                Surface(
                    color = StatusWarning,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        badgeCount.toString(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
