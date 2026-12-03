package com.getquickness.quickness

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

private val Ink = Color(0xFF080E16)
private val Panel = Color(0xFF111B28)
private val PanelSoft = Color(0xFF0D1722)
private val Mint = Color(0xFF67F0C3)
private val Lavender = Color(0xFF9B92FF)
private val MainText = Color(0xFFF1F5FA)
private val MutedText = Color(0xFF91A0B3)
private val Border = Color(0xFF263446)
private val ErrorText = Color(0xFFFF818B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 14, 22)
        window.navigationBarColor = android.graphics.Color.rgb(8, 14, 22)
        setContent {
            QuicknessTheme {
                QuicknessHome()
            }
        }
    }
}

@Composable
private fun QuicknessTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mint,
            secondary = Lavender,
            background = Ink,
            surface = Panel,
            onPrimary = Ink,
            onBackground = MainText,
            onSurface = MainText,
            error = ErrorText,
        ),
        content = content,
    )
}

@Composable
private fun QuicknessHome() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("quickness", 0) }
    val state by ProxyService.uiState.collectAsState()
    var workerUrl by rememberSaveable { mutableStateOf(prefs.getString("worker_url", "") ?: "") }
    var isPersian by rememberSaveable { mutableStateOf(false) }
    var startAfterPermission by remember { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        if (startAfterPermission) {
            startAfterPermission = false
            ProxyService.start(context, workerUrl)
        }
    }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(workerUrl) {
        prefs.edit().putString("worker_url", workerUrl).apply()
    }

    val startProxy = {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            startAfterPermission = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ProxyService.start(context, workerUrl)
        }
    }

    Surface(color = Ink) {
        CompositionLocalProvider(
            LocalLayoutDirection provides if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Header(isPersian = isPersian, onToggleLanguage = { isPersian = !isPersian })
                StatusCard(state = state, isPersian = isPersian)
                WorkerField(
                    value = workerUrl,
                    onValueChange = { workerUrl = it },
                    isPersian = isPersian,
                )
                ConnectButton(
                    isConnected = state.phase == ProxyPhase.LISTENING || state.phase == ProxyPhase.STARTING,
                    isPersian = isPersian,
                    onClick = {
                        if (state.phase == ProxyPhase.LISTENING || state.phase == ProxyPhase.STARTING) {
                            ProxyService.stop(context)
                        } else if (workerUrl.isBlank()) {
                            workerUrl = ""
                        } else {
                            startProxy()
                        }
                    },
                )
                LocalProxyCard(
                    isPersian = isPersian,
                    onCopy = { clipboard.setText(AnnotatedString("127.0.0.1:1080")) },
                )
                SpeedSection(state = state, isPersian = isPersian)
                LogsCard(logs = state.logs, isPersian = isPersian)
                Text(
                    text = tr(
                        "QUICKNESS · based on the original postcard protocol",
                        "QUICKNESS · بر پایهٔ پروتکل اصلی postcard",
                        isPersian,
                    ),
                    color = MutedText,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Header(isPersian: Boolean, onToggleLanguage: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "QUICKNESS",
                color = MainText,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.6.sp,
            )
            Text(
                text = tr("PRIVATE CONNECTION · ANDROID", "اتصال خصوصی · اندروید", isPersian),
                color = MutedText,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.3.sp,
            )
        }
        OutlinedButton(
            onClick = onToggleLanguage,
            shape = RoundedCornerShape(50),
            border = androidx.compose.foundation.BorderStroke(1.dp, Border),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MainText),
        ) {
            Text(if (isPersian) "فارسی  ·  EN" else "EN  ·  فارسی", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun StatusCard(state: ProxyUiState, isPersian: Boolean) {
    val color = when (state.phase) {
        ProxyPhase.LISTENING -> Mint
        ProxyPhase.STARTING -> Lavender
        ProxyPhase.ERROR -> ErrorText
        ProxyPhase.STOPPED -> MutedText
    }
    val status = when (state.phase) {
        ProxyPhase.LISTENING -> tr("Listening", "در حال گوش‌دادن", isPersian)
        ProxyPhase.STARTING -> tr("Starting", "در حال راه‌اندازی", isPersian)
        ProxyPhase.ERROR -> tr("Needs attention", "نیازمند بررسی", isPersian)
        ProxyPhase.STOPPED -> tr("Disconnected", "قطع‌شده", isPersian)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Border.copy(alpha = 0.72f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(46.dp).clip(CircleShape).background(color.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(11.dp).clip(CircleShape).background(color))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr("PROXY STATUS", "وضعیت پروکسی", isPersian),
                    color = MutedText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                )
                Text(status, color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = when (state.phase) {
                        ProxyPhase.LISTENING -> tr("Local port 1080 is ready", "درگاه محلی ۱۰۸۰ آماده است", isPersian)
                        ProxyPhase.STARTING -> tr("Opening local proxy…", "در حال بازکردن پروکسی محلی…", isPersian)
                        ProxyPhase.ERROR -> tr("Check the Worker URL and try again", "نشانی Worker را بررسی و دوباره تلاش کنید", isPersian)
                        ProxyPhase.STOPPED -> tr("Your proxy is currently off", "پروکسی اکنون خاموش است", isPersian)
                    },
                    color = MutedText,
                    fontSize = 12.sp,
                )
            }
            if (state.activeConnections > 0) {
                Text(
                    text = state.activeConnections.toString(),
                    color = Mint,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.clip(CircleShape).background(Mint.copy(alpha = 0.12f)).padding(horizontal = 11.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun WorkerField(value: String, onValueChange: (String) -> Unit, isPersian: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = tr("CLOUDFLARE WORKER URL", "نشانی Cloudflare Worker", isPersian),
            color = MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.3.sp,
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("https://your-worker.workers.dev", color = MutedText.copy(alpha = 0.7f), fontSize = 13.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(17.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Mint,
                    unfocusedBorderColor = Border,
                    focusedTextColor = MainText,
                    unfocusedTextColor = MainText,
                    cursorColor = Mint,
                    focusedContainerColor = PanelSoft,
                    unfocusedContainerColor = PanelSoft,
                ),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            )
        }
        Text(
            text = tr("Use the HTTPS Worker URL; it is upgraded to secure WebSockets.", "نشانی HTTPS مربوط به Worker را وارد کنید؛ اتصال به WebSocket امن تبدیل می‌شود.", isPersian),
            color = MutedText,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
    }
}

@Composable
private fun ConnectButton(isConnected: Boolean, isPersian: Boolean, onClick: () -> Unit) {
    val colors = if (isConnected) {
        listOf(Color(0xFFB45B7E), Color(0xFF7953A9))
    } else {
        listOf(Color(0xFF74F0C2), Color(0xFF8BBEFF))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(colors))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, tint = Ink, modifier = Modifier.size(21.dp))
            Text(
                text = if (isConnected) tr("Disconnect", "قطع اتصال", isPersian) else tr("Connect", "اتصال", isPersian),
                color = Ink,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
            )
        }
    }
}

@Composable
private fun LocalProxyCard(isPersian: Boolean, onCopy: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(21.dp),
        colors = CardDefaults.cardColors(containerColor = PanelSoft),
        border = androidx.compose.foundation.BorderStroke(1.dp, Border),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr("LOCAL HTTP PROXY", "پروکسی HTTP محلی", isPersian),
                color = MutedText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "127.0.0.1:1080",
                    modifier = Modifier.weight(1f),
                    color = MainText,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                )
                OutlinedButton(
                    onClick = onCopy,
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Mint),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Copy", "کپی", isPersian), fontSize = 12.sp)
                }
            }
            Text(
                text = tr("Set this as your app’s HTTP proxy. HTTPS uses CONNECT tunnels.", "این نشانی را به‌عنوان پروکسی HTTP برنامه تنظیم کنید. HTTPS از تونل CONNECT استفاده می‌کند.", isPersian),
                color = MutedText,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun SpeedSection(state: ProxyUiState, isPersian: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MetricCard(
            modifier = Modifier.weight(1f),
            label = tr("RECEIVED", "دریافتی", isPersian),
            value = formatRate(state.downloadBytesPerSecond),
            tint = Mint,
            isPersian = isPersian,
        )
        MetricCard(
            modifier = Modifier.weight(1f),
            label = tr("SENT", "ارسالی", isPersian),
            value = formatRate(state.uploadBytesPerSecond),
            tint = Lavender,
            isPersian = isPersian,
        )
    }
}

@Composable
private fun MetricCard(modifier: Modifier, label: String, value: String, tint: Color, isPersian: Boolean) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Border),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Filled.Speed, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
                Text(label, color = MutedText, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Text(
                text = tr("Live · bytes/sec", "زنده · بایت بر ثانیه", isPersian),
                color = MutedText,
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun LogsCard(logs: List<ProxyLogLine>, isPersian: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Border),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Terminal, contentDescription = null, tint = Mint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("LIVE ACTIVITY", "گزارش زنده", isPersian),
                    color = MainText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(Modifier.weight(1f))
                Text("${logs.size}", color = MutedText, fontSize = 11.sp)
            }
            if (logs.isEmpty()) {
                Text(
                    text = tr("Activity will appear here when the proxy starts.", "پس از شروع پروکسی، فعالیت‌ها اینجا نمایش داده می‌شوند.", isPersian),
                    color = MutedText,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 230.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    logs.asReversed().forEach { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(line.time, color = MutedText, fontSize = 10.sp)
                            Text(
                                line.message,
                                color = if (line.isError) ErrorText else MainText.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatRate(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_000_000 -> String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1_000_000.0)
    bytesPerSecond >= 1_000 -> String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1_000.0)
    else -> "$bytesPerSecond B/s"
}

private fun tr(english: String, persian: String, isPersian: Boolean): String = if (isPersian) persian else english
