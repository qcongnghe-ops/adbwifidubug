package com.example.adbwifiinstaller

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("5555") }
    val manualIpValid = isValidIpv4OrLocalhost(manualIp)
    val manualPortValid = manualPort.toIntOrNull()?.let { it in 1..65535 } == true
    var deviceToPair by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var pairingCode by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Kết nối thủ công (IP & Port):", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Android 11+ (Gỡ lỗi Wi-Fi): bấm Ghép nối 6 số với CỔNG GHÉP NỐI trên TV, " +
                        "ghép nối xong ứng dụng tự kết nối bằng cổng Kết nối quét được (hoặc tự sửa cổng ở màn hình chính Gỡ lỗi Wi-Fi rồi bấm Kết nối ngay). " +
                        "TV cũ/USB: nối cáp USB vào máy tính chạy \"adb tcpip 5555\" một lần, rồi Kết nối ngay tới IP:5555 và bấm Cho phép trên TV.",
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("IP Máy nhận") },
                        placeholder = { Text("VD: 192.168.1.105") },
                        isError = manualIp.isNotEmpty() && !manualIpValid,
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
                        enabled = !isConnecting && manualIpValid && manualPortValid,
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
                        enabled = !isConnecting && manualIpValid && manualPortValid,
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
                "Đang quét tín hiệu Gỡ lỗi Wi-Fi... Hãy bật Wireless Debugging trên máy nhận " +
                    "(hoặc chạy \"adb tcpip 5555\" qua USB cho TV cũ), " +
                    "để hai thiết bị cùng một mạng Wi-Fi và tắt cách ly thiết bị/AP isolation trên router nếu có.",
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

@Composable
fun AppManagerSection(
    isConnected: Boolean,
    packages: List<String>,
    disabledPackages: Set<String>,
    isLoading: Boolean,
    currentHomePackage: String? = null,
    onRefresh: (includeSystem: Boolean) -> Unit,
    onDisable: (packageName: String) -> Unit,
    onEnable: (packageName: String) -> Unit,
    onUninstall: (packageName: String) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    var includeSystem by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<Pair<String, String>?>(null) }

    val filtered = remember(packages, filter) {
        if (filter.isBlank()) packages
        else packages.filter { it.contains(filter.trim(), ignoreCase = true) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Quản lý ứng dụng trên TV:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(
            "Vô hiệu hoá (tắt, bật lại được ngay) an toàn hơn gỡ cài đặt. " +
                "Gỡ app hệ thống bằng pm uninstall --user 0 chỉ gỡ khỏi người dùng hiện tại, " +
                "cài lại được bằng \"pm install-existing <tên gói>\" trong ô lệnh Shell bên dưới.",
            fontSize = 12.sp,
            color = Color.Gray
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = { onRefresh(includeSystem) },
                enabled = isConnected && !isLoading,
                shape = RoundedCornerShape(10.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (isLoading) "Đang tải..." else "Tải danh sách ứng dụng")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Cả app hệ thống", fontSize = 12.sp)
                Switch(checked = includeSystem, onCheckedChange = { includeSystem = it })
            }
        }
        when {
            !isConnected -> Text("Hãy kết nối thiết bị ở tab Thiết bị trước.", fontSize = 12.sp, color = Color.Gray)
            packages.isEmpty() && !isLoading -> Text(
                "Chưa tải danh sách. Bấm \"Tải danh sách ứng dụng\".",
                fontSize = 12.sp,
                color = Color.Gray
            )
            else -> Text(
                "Đang hiện ${filtered.size}/${packages.size} ứng dụng" +
                    if (disabledPackages.isNotEmpty()) " • ${disabledPackages.size} đang tắt" else "",
                fontSize = 12.sp,
                color = Color.Gray
            )
        }
        if (packages.isNotEmpty()) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                label = { Text("Lọc theo tên gói (VD: youtube)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(320.dp)
            ) {
                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                        Text("Không có ứng dụng nào khớp bộ lọc.", fontSize = 12.sp, color = Color.Gray)
                    }
                } else {
                    LazyColumn(modifier = Modifier.padding(8.dp)) {
                        items(filtered) { pkg ->
                            val isDisabled = pkg in disabledPackages
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pkg.substringAfterLast('.'), fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                    val isHome = pkg == currentHomePackage
                                    Text(
                                        pkg +
                                            if (isHome) "  • HOME ĐANG ĐẶT" else if (isDisabled) "  • ĐÃ TẮT" else "",
                                        fontSize = 11.sp,
                                        color = when {
                                            isHome -> Color(0xFF2E7D32)
                                            isDisabled -> Color(0xFFE65100)
                                            else -> Color.Gray
                                        }
                                    )
                                }
                                if (isDisabled) {
                                    OutlinedButton(
                                        onClick = { onEnable(pkg) },
                                        enabled = isConnected && !isLoading,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) { Text("Bật lại", fontSize = 11.sp) }
                                } else {
                                    OutlinedButton(
                                        onClick = { pendingAction = pkg to "disable" },
                                        enabled = isConnected && !isLoading,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) { Text("Vô hiệu hoá", fontSize = 11.sp) }
                                }
                                Spacer(Modifier.width(6.dp))
                                Button(
                                    onClick = { pendingAction = pkg to "uninstall" },
                                    enabled = isConnected && !isLoading,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) { Text("Gỡ cài đặt", fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingAction?.let { (pkg, action) ->
        val isUninstall = action == "uninstall"
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    if (isUninstall) "Gỡ cài đặt ứng dụng?" else "Vô hiệu hoá ứng dụng?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (isUninstall) {
                        "Gỡ $pkg khỏi TV?\n\n" +
                            "App bên thứ 3 sẽ mất dữ liệu. App hệ thống chỉ gỡ khỏi người dùng hiện tại " +
                            "(--user 0) và cài lại được bằng pm install-existing."
                    } else {
                        "Tắt $pkg trên TV?\n\n" +
                            "Ứng dụng bị tắt ngay nhưng không mất dữ liệu, bật lại được bằng nút Bật lại. " +
                            "Đừng tắt app launcher/hệ thống của TV nếu không chắc chắn."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isUninstall) onUninstall(pkg) else onDisable(pkg)
                        pendingAction = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isUninstall) Color(0xFFD32F2F) else Color(0xFF0066CC)
                    )
                ) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text("Hủy") }
            }
        )
    }
}

@Composable
fun HomeLauncherSection(
    isConnected: Boolean,
    launchers: List<HomeLauncher>,
    currentHome: HomeLauncher?,
    isLoading: Boolean,
    settingHomeTarget: String?,
    status: String,
    statusIsError: Boolean,
    onRefresh: () -> Unit,
    onSetHome: (HomeLauncher) -> Unit
) {
    var manualInput by remember { mutableStateOf("") }
    var pendingHome by remember { mutableStateOf<HomeLauncher?>(null) }
    val manualLauncher = remember(manualInput) { parseHomeComponentInput(manualInput) }
    val isSetting = settingHomeTarget != null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Home mặc định (Launcher):", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(
            "Chọn launcher trên TV rồi bấm \"Đặt làm Home\" để đặt làm màn hình Home mặc định. " +
                "Một số TV bản user không cho ADB shell đổi Home, khi đó lệnh sẽ báo lỗi ở Terminal bên dưới.",
            fontSize = 12.sp,
            color = Color.Gray
        )
        if (!isConnected) {
            Text("Hãy kết nối thiết bị ở tab Thiết bị trước.", fontSize = 12.sp, color = Color.Gray)
        } else if (currentHome != null) {
            Text(
                "Đang đặt mặc định: ${currentHome.component}",
                fontSize = 12.sp,
                color = Color(0xFF2E7D32)
            )
        } else {
            Text("Chưa xác định được Home hiện tại.", fontSize = 12.sp, color = Color.Gray)
        }

        Button(
            onClick = onRefresh,
            enabled = isConnected && !isLoading && !isSetting,
            shape = RoundedCornerShape(10.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(if (isLoading) "Đang tải..." else "Tải danh sách launcher")
        }

        if (launchers.isEmpty()) {
            if (isConnected) {
                Text(
                    "Chưa tải danh sách. Bấm \"Tải danh sách launcher\" hoặc nhập tay package ở ô bên dưới.",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
            }
        } else {
            launchers.forEach { launcher ->
                val isCurrent = launcher.packageName == currentHome?.packageName
                val isThisSetting = settingHomeTarget == launcher.component ||
                    settingHomeTarget == launcher.packageName
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                launcher.simpleActivityName,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                            Text(
                                launcher.component +
                                    if (isCurrent) "  • ĐANG MẶC ĐỊNH" else "",
                                fontSize = 11.sp,
                                color = if (isCurrent) Color(0xFF2E7D32) else Color.Gray
                            )
                        }
                        Button(
                            onClick = { pendingHome = launcher },
                            enabled = isConnected && !isLoading && !isSetting && !isCurrent,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (isThisSetting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (isThisSetting) "Đang đặt..." else "Đặt làm Home", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = manualInput,
            onValueChange = { manualInput = it },
            label = { Text("Nhập tay package launcher (hoặc pkg/activity)") },
            placeholder = { Text("VD: com.example.launcher/.MainActivity") },
            isError = manualInput.isNotBlank() && manualLauncher == null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp)
        )
        if (manualInput.isNotBlank() && manualLauncher == null) {
            Text(
                "Định dạng không hợp lệ. Dùng tên package thật hoặc dạng pkg/activity, " +
                    "không chứa khoảng trắng hay ký tự lệnh.",
                fontSize = 11.sp,
                color = Color(0xFFD32F2F)
            )
        }
        Button(
            onClick = { manualLauncher?.let { pendingHome = it } },
            enabled = isConnected && !isLoading && !isSetting && manualLauncher != null,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066CC))
        ) {
            val settingThisManual = manualLauncher != null &&
                (settingHomeTarget == manualLauncher.component ||
                    settingHomeTarget == manualLauncher.packageName)
            if (settingThisManual) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(if (settingThisManual) "Đang đặt..." else "Set Home mặc định")
        }

        if (status.isNotBlank()) {
            Text(
                status,
                fontSize = 12.sp,
                color = if (statusIsError) Color(0xFFD32F2F) else Color(0xFF2E7D32)
            )
        }
    }

    pendingHome?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingHome = null },
            shape = RoundedCornerShape(16.dp),
            title = {
                Text("Đặt làm Home mặc định?", fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Đặt ${target.component} làm màn hình Home mặc định của TV?\n\n" +
                        "Phím Home sẽ mở launcher này thay cho launcher hiện tại " +
                        "(${currentHome?.component ?: "chưa xác định"}). " +
                        "Đổi lại được bất cứ lúc nào bằng nút \"Đặt làm Home\" của launcher cũ."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetHome(target)
                        pendingHome = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066CC))
                ) { Text("Đặt làm Home") }
            },
            dismissButton = {
                TextButton(onClick = { pendingHome = null }) { Text("Hủy") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickShellPresetsSection(
    onExecuteCommand: (command: String, label: String) -> Unit,
    onFillCommandToInput: (command: String) -> Unit
) {
    // Trong Điều khiển chỉ giữ lại 2 tab: Ứng dụng và Nguồn.
    val categories = listOf("Ứng dụng", "Nguồn")
    var selectedCategory by remember { mutableStateOf("Ứng dụng") }
    var runImmediately by remember { mutableStateOf(true) }

    val displayItems = remember(selectedCategory) {
        ShellPresetRepository.presets.filter { it.category == selectedCategory }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Lệnh Shell:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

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
            displayItems.forEach { item ->
                val bgColor = if (item.isDangerous) Color(0xFFD32F2F) else Color(0xFF0066CC)

                Surface(
                    color = bgColor,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                    onClick = {
                        if (runImmediately) onExecuteCommand(item.command, item.title)
                        else onFillCommandToInput(item.command)
                    }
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
}
