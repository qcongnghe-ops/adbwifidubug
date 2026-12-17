package com.lcn.adbwifiinstall

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun TimelineItemView(step: TimelineStep, isLast: Boolean) {
    val nodeColor = when (step.status) {
        StepStatus.PENDING -> Color.Gray.copy(alpha = 0.4f)
        StepStatus.RUNNING -> Color(0xFF0066CC)
        StepStatus.SUCCESS -> Color(0xFF2E7D32)
        StepStatus.ERROR -> Color(0xFFD32F2F)
    }

    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(36.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(nodeColor)
            ) {
                when (step.status) {
                    StepStatus.RUNNING -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    StepStatus.SUCCESS -> Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    StepStatus.ERROR -> Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    StepStatus.PENDING -> Text("${step.id}", color = Color.White, fontSize = 12.sp)
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(if (step.status == StepStatus.SUCCESS) Color(0xFF2E7D32) else Color.LightGray)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 18.dp)
        ) {
            Text(
                text = step.title,
                fontWeight = FontWeight.Bold,
                color = if (step.status == StepStatus.PENDING) Color.Gray else MaterialTheme.colorScheme.onSurface
            )

            Surface(
                color = Color(0xFF1E1E1E),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) {
                Text(
                    text = "$ ${step.commandPreview}",
                    color = Color(0xFF00E676),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(8.dp)
                )
            }

            if (step.detailLog.isNotEmpty()) {
                Text(
                    text = step.detailLog,
                    fontSize = 12.sp,
                    color = if (step.status == StepStatus.ERROR) Color(0xFFD32F2F) else Color.DarkGray,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
fun DeviceScannerSection(
    devices: List<DiscoveredDevice>,
    connectionStatus: String,
    isConnecting: Boolean,
    isScanning: Boolean,
    scanMessage: String?,
    onRescanClick: () -> Unit,
    onConnectClick: (String, Int) -> Unit,
    onPairSubmit: (String, Int, String) -> Unit
) {
    var manualIp by remember { mutableStateOf("192.168.1.") }
    var manualPort by remember { mutableStateOf("5555") }
    var deviceToPair by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var pairingCode by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Kết nối thủ công (IP & Port):", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Android 11+: ghép nối bằng cổng và mã ghép nối, sau đó dùng cổng kết nối ở màn hình Gỡ lỗi Wi-Fi. Hai cổng có thể khác nhau. Tivi cũ có thể dùng cổng 5555.", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("IP Máy nhận") },
                        modifier = Modifier.weight(2f),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it },
                        label = { Text("Port") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onConnectClick(manualIp.trim(), manualPort.toInt()) },
                        enabled = !isConnecting && manualIp.isNotBlank() && (manualPort.toIntOrNull()?.let { it in 1..65535 } == true),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066CC)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Kết nối ngay")
                    }
                    OutlinedButton(
                        onClick = {
                            pairingCode = ""
                            deviceToPair = DiscoveredDevice("Thủ công", manualIp.trim(), manualPort.toInt(), true)
                        },
                        enabled = !isConnecting && manualIp.isNotBlank() && (manualPort.toIntOrNull()?.let { it in 1..65535 } == true),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Ghép nối 6 số")
                    }
                }
            }
        }

        Text(connectionStatus, fontSize = 13.sp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Thiết bị tự động quét trong mạng LAN (mDNS):",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onRescanClick,
                enabled = !isScanning,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Đang quét...", fontSize = 12.sp, maxLines = 1)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quét lại", fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        scanMessage?.let {
            Text(it, fontSize = 12.sp, color = Color(0xFFEF6C00))
        }

        if (devices.isEmpty()) {
            if (isScanning) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        "Đang quét tín hiệu Gỡ lỗi Wi-Fi... Hãy bật Gỡ lỗi không dây trên máy nhận.",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }
            } else {
                Text(
                    "Chưa tìm thấy IP gỡ lỗi không dây nào. Hãy bật Gỡ lỗi không dây trên máy nhận, kết nối điện thoại và máy nhận cùng một mạng Wi-Fi (tắt cách ly AP nếu router có bật), rồi bấm Quét lại. Hoặc nhập IP & cổng thủ công ở trên.",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
            }
        }

        devices.forEach { device ->
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(device.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("${device.ip}:${device.port}", fontSize = 12.sp, color = Color.Gray)
                    }
                    Button(
                        enabled = !isConnecting,
                        onClick = {
                            if (device.isPairingMode) {
                                pairingCode = ""
                                deviceToPair = device
                            } else {
                                onConnectClick(device.ip, device.port)
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (device.isPairingMode) Color(0xFFE65100) else Color(0xFF0066CC)
                        )
                    ) {
                        Text(if (device.isPairingMode) "Ghép nối (6 số)" else "Kết nối")
                    }
                }
            }
        }
    }

    deviceToPair?.let { target ->
        AlertDialog(
            onDismissRequest = { deviceToPair = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text("Ghép nối Wi-Fi (Android 11+)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nhập mã ghép nối 6 chữ số hiển thị trên máy ${target.ip}:${target.port}:")
                    OutlinedTextField(
                        value = pairingCode,
                        onValueChange = { if (it.length <= 6 && it.all { digit -> digit in '0'..'9' }) pairingCode = it },
                        label = { Text("Mã 6 số (VD: 482910)") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onPairSubmit(target.ip, target.port, pairingCode)
                        deviceToPair = null
                    },
                    enabled = pairingCode.length == 6,
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { deviceToPair = null }) { Text("Hủy") }
            }
        )
    }
}

private data class AppListItem(
    val packageName: String,
    val label: String? = null,
    val icon: android.graphics.Bitmap? = null,
    val busyAction: String? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetCommandsSection(
    category: String,
    onExecuteCommand: suspend (command: String, label: String) -> String,
    onLoadAppMetadata: suspend (filter: String, onProgress: (AppMetadata) -> Unit) -> Unit = { _, _ -> },
    onDisableApp: suspend (packageName: String) -> String = { it },
    onUninstallApp: suspend (packageName: String) -> String = { it }
) {
    val items = ShellPresetRepository.presets.filter { it.category == category }
    val isAppCategory = category == "Ứng dụng"
    val scope = rememberCoroutineScope()
    var isRunning by remember(category) { mutableStateOf(false) }
    var resultTitle by remember(category) { mutableStateOf<String?>(null) }
    var resultLines by remember(category) { mutableStateOf<List<String>>(emptyList()) }
    var resultError by remember(category) { mutableStateOf<String?>(null) }
    var showAppList by remember(category) { mutableStateOf(false) }
    val appItems = remember(category) { mutableStateListOf<AppListItem>() }
    var isLoadingMetadata by remember(category) { mutableStateOf(false) }
    var metadataError by remember(category) { mutableStateOf<String?>(null) }
    var actionMessage by remember(category) { mutableStateOf<String?>(null) }
    var actionError by remember(category) { mutableStateOf<String?>(null) }
    var appToDisable by remember(category) { mutableStateOf<AppListItem?>(null) }
    var appToUninstall by remember(category) { mutableStateOf<AppListItem?>(null) }

    fun mergeMetadata(meta: AppMetadata) {
        val idx = appItems.indexOfFirst { it.packageName == meta.packageName }
        if (idx < 0) return
        val old = appItems[idx]
        val decodedIcon = meta.iconBytes?.let { bytes ->
            try {
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (e: Exception) {
                null
            }
        }
        appItems[idx] = old.copy(
            label = meta.label ?: old.label,
            icon = decodedIcon ?: old.icon
        )
    }

    fun runAppAction(item: AppListItem, uninstall: Boolean) {
        if (appItems.any { it.busyAction != null }) return
        val kind = if (uninstall) "uninstall" else "disable"
        scope.launch {
            val idx = appItems.indexOfFirst { it.packageName == item.packageName }
            if (idx < 0) return@launch
            appItems[idx] = appItems[idx].copy(busyAction = kind)
            actionMessage = null
            actionError = null
            try {
                if (uninstall) onUninstallApp(item.packageName) else onDisableApp(item.packageName)
                val displayName = item.label ?: fallbackAppLabel(item.packageName)
                appItems.removeAll { it.packageName == item.packageName }
                actionMessage = if (uninstall) {
                    "Đã gỡ $displayName (${item.packageName})."
                } else {
                    "Đã vô hiệu $displayName (${item.packageName})."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message ?: "Thao tác thất bại."
                val again = appItems.indexOfFirst { it.packageName == item.packageName }
                if (again >= 0) appItems[again] = appItems[again].copy(busyAction = null)
            }
        }
    }

    fun runPreset(title: String, command: String) {
        if (isRunning || isLoadingMetadata) return
        scope.launch {
            isRunning = true
            resultError = null
            resultTitle = title
            actionMessage = null
            actionError = null
            metadataError = null
            try {
                val output = onExecuteCommand(command, title)
                if (isAppCategory) {
                    val parsed = parseAppListOutput(output)
                    if (parsed.isNotEmpty()) {
                        showAppList = true
                        appItems.clear()
                        appItems.addAll(parsed)
                        resultLines = emptyList()
                        isRunning = false
                        isLoadingMetadata = true
                        try {
                            val tokens = command.split(" ")
                            val filter = when {
                                tokens.contains("-3") -> "-3"
                                tokens.contains("-d") -> "-d"
                                else -> "-s"
                            }
                            onLoadAppMetadata(filter) { meta -> mergeMetadata(meta) }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            metadataError = "Không tải được tên/icon ứng dụng: ${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            isLoadingMetadata = false
                        }
                        return@launch
                    }
                }
                showAppList = false
                resultLines = output.lineSequence()
                    .map { it.trim().removePrefix("package:") }
                    .filter { it.isNotEmpty() }
                    .toList()
                    .ifEmpty { listOf("[OK] Lệnh đã chạy, không có output.") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                resultLines = emptyList()
                showAppList = false
                appItems.clear()
                resultError = e.message ?: "Lỗi khi chạy lệnh."
            } finally {
                isRunning = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Lệnh $category:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (items.isEmpty()) {
            Text("Chưa có lệnh nào trong nhóm này.", fontSize = 13.sp, color = Color.Gray)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items.forEach { item ->
                    if (item.isDangerous) {
                        Button(
                            onClick = { runPreset(item.title, item.command) },
                            enabled = !isRunning && !isLoadingMetadata,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(item.title, fontSize = 12.sp)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { runPreset(item.title, item.command) },
                            enabled = !isRunning && !isLoadingMetadata,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(item.title, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (isAppCategory && showAppList) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = resultTitle?.let { "Kết quả: $it" } ?: "Kết quả:",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (!isLoadingMetadata) {
                    Text("${appItems.size} ứng dụng", fontSize = 12.sp, color = Color.Gray)
                }
            }
            if (isLoadingMetadata) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Đang tải tên thật & icon ứng dụng...", fontSize = 13.sp, color = Color.Gray)
                }
            }
            metadataError?.let { Text(it, fontSize = 12.sp, color = Color(0xFFEF6C00)) }
            actionMessage?.let { Text(it, fontSize = 13.sp, color = Color(0xFF2E7D32)) }
            actionError?.let { Text(it, fontSize = 13.sp, color = Color(0xFFD32F2F)) }
            if (appItems.isEmpty() && !isLoadingMetadata) {
                Text("Danh sách trống.", fontSize = 13.sp, color = Color.Gray)
            }
            Box(modifier = Modifier.fillMaxWidth().height(400.dp)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(appItems, key = { _, item -> item.packageName }) { _, item ->
                        AppListRow(
                            item = item,
                            onDisable = { appToDisable = item },
                            onUninstall = { appToUninstall = item }
                        )
                    }
                }
            }
        } else if (isRunning || resultTitle != null) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = resultTitle?.let { "Kết quả: $it" } ?: "Kết quả:",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (!isRunning && resultLines.isNotEmpty()) {
                    Text("${resultLines.size} dòng", fontSize = 12.sp, color = Color.Gray)
                }
            }
            when {
                isRunning -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Đang chạy lệnh trên máy nhận...", fontSize = 13.sp, color = Color.Gray)
                }
                resultError != null -> Text(resultError!!, fontSize = 13.sp, color = Color(0xFFD32F2F))
                else -> Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(resultLines) { _, line ->
                            Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    appToDisable?.let { target ->
        val displayName = target.label ?: fallbackAppLabel(target.packageName)
        AlertDialog(
            onDismissRequest = { appToDisable = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text("Vô hiệu ứng dụng?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Vô hiệu $displayName (${target.packageName}) trên máy nhận? Ứng dụng sẽ bị tắt và không chạy được cho tới khi bật lại.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        appToDisable = null
                        runAppAction(target, uninstall = false)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))
                ) { Text("Vô hiệu") }
            },
            dismissButton = {
                TextButton(onClick = { appToDisable = null }) { Text("Hủy") }
            }
        )
    }

    appToUninstall?.let { target ->
        val displayName = target.label ?: fallbackAppLabel(target.packageName)
        AlertDialog(
            onDismissRequest = { appToUninstall = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text("Gỡ bỏ ứng dụng?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Gỡ bỏ $displayName (${target.packageName}) khỏi máy nhận? Ứng dụng hệ thống có thể không gỡ được trên một số máy.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        appToUninstall = null
                        runAppAction(target, uninstall = true)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) { Text("Gỡ bỏ") }
            },
            dismissButton = {
                TextButton(onClick = { appToUninstall = null }) { Text("Hủy") }
            }
        )
    }
}

private fun parseAppListOutput(output: String): List<AppListItem> {
    val seen = mutableSetOf<String>()
    return output.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("package:") }
        .mapNotNull { line ->
            val pkg = line.substringAfterLast('=').substringAfter("package:")
            if (pkg.isBlank() || !pkg.contains('.') || !seen.add(pkg)) null else AppListItem(pkg)
        }
        .toList()
}

private fun fallbackAppLabel(packageName: String): String =
    packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }

@Composable
private fun AppIconView(item: AppListItem) {
    val bitmap = item.icon
    if (bitmap != null) {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        androidx.compose.foundation.Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = (item.label ?: fallbackAppLabel(item.packageName)).take(1).uppercase(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun AppListRow(
    item: AppListItem,
    onDisable: () -> Unit,
    onUninstall: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(10.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppIconView(item)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.label ?: fallbackAppLabel(item.packageName),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    text = item.packageName,
                    fontSize = 11.sp,
                    color = Color.Gray,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.width(98.dp)
            ) {
                OutlinedButton(
                    onClick = onDisable,
                    enabled = item.busyAction == null,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF6C00))
                ) {
                    if (item.busyAction == "disable") {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = Color(0xFFEF6C00))
                    } else {
                        Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Vô hiệu", fontSize = 11.sp, maxLines = 1)
                }
                Button(
                    onClick = onUninstall,
                    enabled = item.busyAction == null,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) {
                    if (item.busyAction == "uninstall") {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Gỡ bỏ", fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

private fun expandHomeComponentForUi(component: String): String {
    val activity = component.substringAfter("/", "")
    return if (activity.startsWith(".")) {
        val packageName = component.substringBefore("/")
        "$packageName/$packageName$activity"
    } else {
        component
    }
}

/**
 * Tab Set Home: liệt kê launcher (HOME activity) trên máy nhận và đặt một launcher
 * làm mặc định qua ADB shell. [onRefresh] trả (launcher mặc định hiện tại, danh sách launcher).
 */
@Composable
fun SetHomeSection(
    connected: Boolean,
    onRefresh: suspend () -> Pair<String?, List<HomeLauncher>>,
    onSetDefaultHome: suspend (component: String) -> String,
    onDisableLauncher: suspend (packageName: String) -> String
) {
    val scope = rememberCoroutineScope()
    var currentHome by remember { mutableStateOf<String?>(null) }
    var launchers by remember { mutableStateOf<List<HomeLauncher>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var settingComponent by remember { mutableStateOf<String?>(null) }
    var disablingPackage by remember { mutableStateOf<String?>(null) }
    var launcherToDisable by remember { mutableStateOf<HomeLauncher?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val isBusy = isLoading || settingComponent != null || disablingPackage != null

    fun loadLaunchers() {
        if (!connected || isLoading) return
        scope.launch {
            isLoading = true
            errorMessage = null
            try {
                val (current, list) = onRefresh()
                currentHome = current?.let { expandHomeComponentForUi(it) }
                launchers = list
            } catch (e: Exception) {
                errorMessage = e.message ?: "Không tải được danh sách launcher."
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(connected) {
        if (connected) loadLaunchers() else {
            currentHome = null
            launchers = emptyList()
        }
    }

    fun applyDefault(component: String) {
        if (!connected || settingComponent != null) return
        scope.launch {
            settingComponent = component
            statusMessage = null
            errorMessage = null
            try {
                val verified = onSetDefaultHome(component)
                currentHome = expandHomeComponentForUi(verified)
                statusMessage = "Đã đặt $currentHome làm launcher mặc định trên máy nhận."
                loadLaunchers()
            } catch (e: Exception) {
                errorMessage = e.message ?: "Không đặt được launcher mặc định."
            } finally {
                settingComponent = null
            }
        }
    }

    fun applyDisable(packageName: String) {
        if (!connected || disablingPackage != null) return
        scope.launch {
            disablingPackage = packageName
            statusMessage = null
            errorMessage = null
            try {
                val disabled = onDisableLauncher(packageName)
                statusMessage = "Đã vô hiệu launcher $disabled trên máy nhận."
                loadLaunchers()
            } catch (e: Exception) {
                errorMessage = e.message ?: "Không vô hiệu được launcher."
            } finally {
                disablingPackage = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Set Home mặc định (Set launcher mặc định):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(
            "Chọn launcher bên dưới rồi bấm Set Home Mặc định hoặc Vô hiệu Launcher. Thao tác chạy qua ADB tới máy nhận và hiển thị kết quả ngay tại mục này.",
            fontSize = 12.sp,
            color = Color.Gray
        )

        if (!connected) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFEF6C00))
                    Spacer(Modifier.width(10.dp))
                    Text("Chưa kết nối thiết bị đích. Hãy kết nối ở tab Thiết bị trước.", fontSize = 13.sp)
                }
            }
        } else {
            if (isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Đang tải danh sách launcher trên máy nhận...", fontSize = 13.sp, color = Color.Gray)
                }
            } else if (launchers.isEmpty()) {
                Text("Chưa tìm thấy launcher nào trên máy nhận.", fontSize = 13.sp, color = Color.Gray)
            } else {
                launchers.forEach { launcher ->
                    val expanded = expandHomeComponentForUi(launcher.component)
                    val isDefault = currentHome != null && expanded == currentHome
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Column(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    launcher.packageName,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isDefault) {
                                    Surface(color = Color(0xFF2E7D32), shape = RoundedCornerShape(6.dp)) {
                                        Text("Mặc định", color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            Text(expanded, fontSize = 11.sp, color = Color.Gray, fontFamily = FontFamily.Monospace)
                            Button(
                                onClick = { applyDefault(launcher.component) },
                                enabled = !isDefault && !isBusy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (settingComponent == launcher.component) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Đang đặt...", fontSize = 12.sp, maxLines = 1)
                                } else {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isDefault) "Đang dùng" else "Set Home Mặc định", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = { launcherToDisable = launcher },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD32F2F)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (disablingPackage == launcher.packageName) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFFD32F2F))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Đang vô hiệu...", fontSize = 12.sp, maxLines = 1)
                                } else {
                                    Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vô hiệu Launcher", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        statusMessage?.let { Text(it, fontSize = 13.sp, color = Color(0xFF2E7D32)) }
        errorMessage?.let { Text(it, fontSize = 13.sp, color = Color(0xFFD32F2F)) }
    }

    launcherToDisable?.let { target ->
        AlertDialog(
            onDismissRequest = { launcherToDisable = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text("Vô hiệu launcher?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Vô hiệu ${target.packageName} trên máy nhận? Máy nhận sẽ không dùng launcher này nữa. " +
                        "Nếu đây là launcher mặc định, hãy đặt launcher khác làm Set Home Mặc định trước. " +
                        "Muốn bật lại thì chạy lệnh shell pm enable ${target.packageName} qua ADB từ máy tính."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        launcherToDisable = null
                        applyDisable(target.packageName)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) { Text("Vô hiệu") }
            },
            dismissButton = {
                TextButton(onClick = { launcherToDisable = null }) { Text("Hủy") }
            }
        )
    }
}
