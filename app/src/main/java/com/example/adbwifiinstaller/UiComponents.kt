package com.example.adbwifiinstaller

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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

        Text("Thiết bị tự động quét trong mạng LAN (mDNS):", fontWeight = FontWeight.Bold, fontSize = 14.sp)

        if (devices.isEmpty()) {
            Text(
                "Đang quét tín hiệu Gỡ lỗi Wi-Fi... Hãy bật Wireless Debugging trên máy nhận.",
                fontSize = 12.sp,
                color = Color.Gray
            )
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun QuickShellPresetsSection(
    currentInputText: String,
    onExecuteCommand: (command: String, label: String) -> Unit,
    onFillCommandToInput: (command: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val storage = remember { CustomCommandStorage(context) }

    val customCommands by storage.customCommandsFlow.collectAsState(initial = emptyList())

    val categories = listOf("Tất cả", "Tự tạo", "Hệ thống", "Ứng dụng", "Màn hình", "Nguồn")
    var selectedCategory by remember { mutableStateOf("Tất cả") }
    var runImmediately by remember { mutableStateOf(true) }

    var showAddDialog by remember { mutableStateOf(false) }
    var commandToDelete by remember { mutableStateOf<CustomShellCommand?>(null) }

    val allDisplayItems = remember(selectedCategory, customCommands) {
        val customMapped = customCommands.map {
            DisplayCommandItem(it.id, it.title, it.command, "Tự tạo", it.isDangerous, isCustom = true, rawCustom = it)
        }
        val builtInMapped = ShellPresetRepository.presets.map {
            DisplayCommandItem(it.title, it.title, it.command, it.category, it.isDangerous, isCustom = false)
        }
        val combined = customMapped + builtInMapped
        if (selectedCategory == "Tất cả") combined else combined.filter { it.category == selectedCategory }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lệnh Shell:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FilledTonalButton(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Thêm lệnh", fontSize = 12.sp)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (runImmediately) "Chạm chạy" else "Chạm sửa",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Switch(
                    checked = runImmediately,
                    onCheckedChange = { runImmediately = it },
                    modifier = Modifier.height(20.dp)
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = category },
                    label = { Text(category, fontSize = 12.sp) },
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            allDisplayItems.forEach { item ->
                val bgColor = when {
                    item.isDangerous -> Color(0xFFD32F2F)
                    item.isCustom -> Color(0xFF00796B)
                    else -> Color(0xFF0066CC)
                }

                Surface(
                    color = bgColor,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = {
                                if (runImmediately) onExecuteCommand(item.command, item.title)
                                else onFillCommandToInput(item.command)
                            },
                            onLongClick = {
                                if (item.isCustom && item.rawCustom != null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    commandToDelete = item.rawCustom
                                }
                            }
                        )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (runImmediately) Icons.Default.PlayArrow else Icons.Default.Terminal,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = item.title, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddCommandDialog(
            initialCommand = currentInputText,
            onDismiss = { showAddDialog = false },
            onSave = { newCmd ->
                scope.launch {
                    storage.addCommand(newCmd)
                    selectedCategory = "Tự tạo"
                }
            }
        )
    }

    commandToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { commandToDelete = null },
            shape = RoundedCornerShape(16.dp),
            title = { Text("Xóa nút lệnh?") },
            text = { Text("Bạn có chắc muốn xóa nút \"${target.title}\" (${target.command}) không?") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { storage.deleteCommand(target.id) }
                        commandToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { commandToDelete = null }) { Text("Hủy") }
            }
        )
    }
}

@Composable
fun AddCommandDialog(
    initialCommand: String = "",
    onDismiss: () -> Unit,
    onSave: (CustomShellCommand) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var command by remember { mutableStateOf(initialCommand) }
    var isDangerous by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        title = { Text("Thêm nút lệnh Shell mới", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên hiển thị trên nút") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Câu lệnh Shell") },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Nút cảnh báo (Màu đỏ)", fontSize = 14.sp)
                    Switch(
                        checked = isDangerous,
                        onCheckedChange = { isDangerous = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFFD32F2F))
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanCmd = command.trim().removePrefix("adb shell ").trim()
                    if (title.isNotBlank() && cleanCmd.isNotBlank()) {
                        onSave(CustomShellCommand(title = title.trim(), command = cleanCmd, isDangerous = isDangerous))
                        onDismiss()
                    }
                },
                enabled = title.isNotBlank() && command.isNotBlank(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("Lưu nút lệnh") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

private data class DisplayCommandItem(
    val id: String,
    val title: String,
    val command: String,
    val category: String,
    val isDangerous: Boolean,
    val isCustom: Boolean,
    val rawCustom: CustomShellCommand? = null
)
