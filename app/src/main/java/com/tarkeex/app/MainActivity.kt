package com.tarkeex.app

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.sp
import com.tarkeex.app.data.FocusSettings
import com.tarkeex.app.data.FocusStore
import com.tarkeex.app.domain.MAX_SESSION_MILLIS
import com.tarkeex.app.domain.formatRemaining
import com.tarkeex.app.service.SessionNotifications
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private val Navy = Color(0xFF142B4A)
private val Teal = Color(0xFF35B8A0)
private val Ink = Color(0xFF1E293B)
private data class AppEntry(val label: String, val packageName: String, val icon: android.graphics.drawable.Drawable)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionNotifications.createChannel(this)
        setContent { TarkeexApp(this) }
    }
}

@Composable
private fun TarkeexApp(activity: Activity) {
    val context = activity as Context
    val store = remember { FocusStore(context) }
    val settings by store.settings.collectAsState(initial = FocusSettings())
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf("home") }
    var durationText by remember { mutableStateOf("30") }
    var unit by remember { mutableStateOf("minutes") }
    var remaining by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.sessionEndTime) {
        while (true) {
            remaining = if (settings.sessionEndTime > System.currentTimeMillis()) formatRemaining(settings.sessionEndTime) else "لا توجد جلسة نشطة"
            delay(1000)
        }
    }
    LaunchedEffect(page) {
        if (page == "picker") {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            apps = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) null else AppEntry(info.loadLabel(pm).toString(), pkg, info.loadIcon(pm))
                }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
            selected = settings.blockedPackages
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Navy, secondary = Teal, background = Color.White, surface = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            when (page) {
                "picker" -> AppPicker(apps, query, { query = it }, selected,
                    { pkg, checked -> selected = if (checked) selected + pkg else selected - pkg },
                    { scope.launch { store.saveBlocked(selected); page = "home" } }, { page = "home" })
                "settings" -> SettingsPage(settings, context,
                    { scope.launch { store.setCommitment(it) } }, { page = "home" })
                else -> HomePage(settings, remaining, durationText, { durationText = it }, unit, { unit = it },
                    onPicker = { page = "picker" }, onSettings = { page = "settings" },
                    onStart = {
                        val n = durationText.toLongOrNull()
                        val multiplier = when (unit) { "hours" -> 60L * 60_000L; "days" -> 24L * 60L * 60_000L; else -> 60_000L }
                        val millis = n?.let { runCatching { Math.multiplyExact(it, multiplier) }.getOrNull() }
                        if (millis == null || millis !in 60_000L..MAX_SESSION_MILLIS) error = "أدخل مدة صحيحة بين دقيقة و7 أيام."
                        else if (settings.blockedPackages.isEmpty()) error = "اختر تطبيقاً واحداً على الأقل لحجبه أولاً."
                        else if (!hasAccessibility(context) || !Settings.canDrawOverlays(context)) error = "يجب تفعيل صلاحية إمكانية الوصول والرسم فوق التطبيقات من الإعدادات أولاً."
                        else showConfirm = true
                    }, onStop = { scope.launch { store.endSession(); SessionNotifications.cancel(context) } })
            }
        }
        if (showConfirm) AlertDialog(onDismissRequest = { showConfirm = false },
            title = { Text("تأكيد جلسة التركيز", color = Navy, fontWeight = FontWeight.Bold) },
            text = { Text("ستُحجب ${settings.blockedPackages.size} تطبيقات حتى انتهاء المدة المحددة. تأكد من اختيار التطبيقات والمدة قبل البدء.") },
            confirmButton = { TextButton(onClick = {
                showConfirm = false
                val n = durationText.toLongOrNull() ?: return@TextButton
                val mul = when (unit) { "hours" -> 3_600_000L; "days" -> 86_400_000L; else -> 60_000L }
                scope.launch {
                    val ms = n * mul
                    store.startSession(ms)
                    SessionNotifications.schedule(context, System.currentTimeMillis() + ms)
                }
            }) { Text("ابدأ الجلسة", color = Teal) } },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("مراجعة") } })
        error?.let { msg -> AlertDialog(onDismissRequest = { error = null }, title = { Text("تنبيه") }, text = { Text(msg) }, confirmButton = { TextButton(onClick = { error = null }) { Text("حسناً") } }) }
    }
    }
}

@Composable
private fun HomePage(settings: FocusSettings, remaining: String, duration: String, onDuration: (String) -> Unit,
                     unit: String, onUnit: (String) -> Unit, onPicker: () -> Unit, onSettings: () -> Unit,
                     onStart: () -> Unit, onStop: () -> Unit) {
    val active = settings.sessionEndTime > System.currentTimeMillis()
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("تركيز", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
                Text("مساحة هادئة لأهدافك", color = Color.Gray, fontSize = 13.sp)
            }
            Icon(Icons.Default.Lock, contentDescription = null, tint = Teal, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(36.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Navy), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (active) "جلسة التركيز مستمرة" else "حالتك الحالية", color = Color.White.copy(alpha = .8f))
                Spacer(Modifier.height(12.dp))
                Text(if (active) remaining else "جاهز للتركيز؟", color = Teal, fontSize = if (active) 27.sp else 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (active) Text("لن تُحجب التطبيقات بعد انتهاء الوقت", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(28.dp))
        Text("مدة الجلسة", color = Ink, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = duration, onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) onDuration(it) },
            modifier = Modifier.fillMaxWidth(), label = { Text("المدة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        Spacer(Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("minutes" to "دقائق", "hours" to "ساعات", "days" to "أيام").forEachIndexed { index, pair ->
                SegmentedButton(selected = unit == pair.first, onClick = { onUnit(pair.first) }, shape = SegmentedButtonDefaults.itemShape(index, 3)) { Text(pair.second) }
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("التطبيقات المحظورة: ${settings.blockedPackages.size}", color = Ink, modifier = Modifier.weight(1f))
            TextButton(onClick = onPicker) { Text("تعديل", color = Teal) }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = if (active) onStop else onStart, enabled = !(active && settings.strictCommitment),
            modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = if (active) Color(0xFFB54747) else Navy), shape = RoundedCornerShape(16.dp)) {
            Text(if (active && settings.strictCommitment) "وضع الالتزام مفعّل" else if (active) "إنهاء الجلسة" else "ابدأ التركيز", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        if (active && settings.strictCommitment) {
            Text("لن يظهر خيار الإنهاء داخل التطبيق حتى تنتهي الجلسة.", color = Color.Gray, fontSize = 11.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onSettings) { Icon(Icons.Default.Settings, null); Spacer(Modifier.width(6.dp)); Text("الإعدادات", color = Navy) }
    }
}

@Composable
private fun AppPicker(apps: List<AppEntry>, query: String, onQuery: (String) -> Unit, selected: Set<String>,
                      onToggle: (String, Boolean) -> Unit, onSave: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "رجوع", tint = Navy) }
            Text("اختيار التطبيقات", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Navy)
        }
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), label = { Text("ابحث عن تطبيق") }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        Text("اختر التطبيقات التي تريد حجبها أثناء الجلسة", color = Color.Gray, fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f)) {
            items(apps.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }, key = { it.packageName }) { app ->
                Row(Modifier.fillMaxWidth().clickable { onToggle(app.packageName, app.packageName !in selected) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        bitmap = app.icon.toBitmap(width = 96, height = 96).asImageBitmap(),
                        contentDescription = app.label,
                        modifier = Modifier.size(42.dp).padding(end = 10.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = Ink, fontWeight = FontWeight.Medium)
                        Text(app.packageName, color = Color.Gray, fontSize = 10.sp)
                    }
                    Checkbox(checked = app.packageName in selected, onCheckedChange = { onToggle(app.packageName, it) }, colors = CheckboxDefaults.colors(checkedColor = Teal))
                }
                HorizontalDivider(color = Color(0xFFE9EDF2))
            }
        }
        Button(onClick = onSave, Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Navy)) { Text("حفظ التطبيقات") }
    }
}

@Composable
private fun SettingsPage(settings: FocusSettings, context: Context, onCommitment: (Boolean) -> Unit, onBack: () -> Unit) {
    val active = settings.sessionEndTime > System.currentTimeMillis()
    val accessibility = hasAccessibility(context)
    val overlay = Settings.canDrawOverlays(context)
    val notifications = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Navy) }
            Text("الإعدادات", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Navy)
        }
        Spacer(Modifier.height(20.dp))
        Text("الصلاحيات المطلوبة", fontWeight = FontWeight.Bold, color = Ink)
        PermissionRow("إمكانية الوصول", accessibility) { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        PermissionRow("الرسم فوق التطبيقات", overlay) { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).setData(android.net.Uri.parse("package:${context.packageName}" )).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        PermissionRow("الإشعارات", notifications) {
            if (Build.VERSION.SDK_INT >= 33) context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Spacer(Modifier.height(22.dp))
        Text("الالتزام", fontWeight = FontWeight.Bold, color = Ink)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("وضع الالتزام", color = Ink)
                Text("إخفاء زر إنهاء الجلسة داخل التطبيق أثناء النشاط", color = Color.Gray, fontSize = 11.sp)
            }
            Switch(checked = settings.strictCommitment, onCheckedChange = onCommitment, enabled = !active,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Teal))
        }
        Spacer(Modifier.height(12.dp))
        if (active) Text("لا يمكن تغيير وضع الالتزام أثناء جلسة نشطة من داخل التطبيق.", color = Teal, fontSize = 12.sp)
        Text("تنبيه أمني: لا يستطيع تطبيق أندرويد عادي منع صاحبه من إيقاف خدمة إمكانية الوصول أو سحب صلاحية الظهور فوق التطبيقات أو إلغاء تثبيت التطبيق من إعدادات النظام. وضع الالتزام يمنع الإنهاء والتغيير من داخل واجهة التطبيق فقط.", color = Color.Gray, fontSize = 12.sp)
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, color = Ink); Text(if (granted) "مفعّلة" else "اضغط لمنح الصلاحية", color = if (granted) Teal else Color.Gray, fontSize = 11.sp) }
        Text(if (granted) "✓" else "غير مفعّلة", color = if (granted) Teal else Color(0xFFB54747), fontWeight = FontWeight.Bold)
    }
    HorizontalDivider(color = Color(0xFFE9EDF2))
}

private fun hasAccessibility(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val expected = ComponentName(context, com.tarkeex.app.service.FocusAccessibilityService::class.java)
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { it.resolveInfo.serviceInfo.let { s -> s.packageName == expected.packageName && s.name == expected.className } }
}
