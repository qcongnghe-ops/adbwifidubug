package com.example.adbwifiinstaller

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                MainAppScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(viewModel: AdbControllerViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val discoveryManager = remember { AdbDiscoveryManager(context) }
    val discoveredDevices by discoveryManager.devices.collectAsState()

    val isConnected by viewModel.isConnected.collectAsState()
    val connectedTarget by viewModel.connectedTarget.collectAsState()
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val isConnecting by viewModel.isConnecting.collectAsState()
    val timelineSteps by viewModel.timelineSteps.collectAsState()
    val isInstalling by viewModel.isInstalling.collectAsState()
    val terminalLogs by viewModel.terminalLogs.collectAsState()
    val packageList by viewModel.packageList.collectAsState()
    val disabledPackages by viewModel.disabledPackages.collectAsState()
    val isLoadingPackages by viewModel.isLoadingPackages.collectAsState()
    val homeLaunchers by viewModel.homeLaunchers.collectAsState()
    val currentHome by viewModel.currentHome.collectAsState()
    val isLoadingHome by viewModel.isLoadingHome.collectAsState()
    val settingHomeTarget by viewModel.settingHomeTarget.collectAsState()
    val homeStatus by viewModel.homeStatus.collectAsState()
    val homeStatusIsError by viewModel.homeStatusIsError.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("Chưa chọn file APK nào") }
    var commandInput by remember { mutableStateOf("") }
    var pickerError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        viewModel.initManager(context)
        discoveryManager.startDiscovery()
        onDispose {
            discoveryManager.stopDiscovery()
        }
    }

    fun handlePickedApk(uri: Uri?) {
        uri?.let {
            selectedFileUri = it
            pickerError = null
            context.contentResolver.query(it, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) {
                    selectedFileName = cursor.getString(nameIndex)
                }
            }
            viewModel.resetTimeline(selectedFileName)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> handlePickedApk(uri) }

    // Một số TV box không có DocumentsUI xử lý OPEN_DOCUMENT (app crash nếu
    // launch thẳng): thử GET_CONTENT dự phòng trước khi báo lỗi.
    val fallbackPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? -> handlePickedApk(uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ADB Wi-Fi Controller", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            text = if (isConnected) "Đã kết nối: $connectedTarget" else "Chưa kết nối thiết bị",
                            fontSize = 12.sp,
                            color = if (isConnected) Color(0xFF2E7D32) else Color.Gray
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.WifiFind, contentDescription = null) },
                    label = { Text("Thiết bị") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.InstallMobile, contentDescription = null) },
                    label = { Text("Cài APK") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                    label = { Text("Điều khiển & Shell") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            when (selectedTab) {
                0 -> {
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        DeviceScannerSection(
                            devices = discoveredDevices,
                            connectionStatus = connectionStatus,
                            isConnecting = isConnecting,
                            onConnectClick = { ip, port ->
                                scope.launch {
                                    viewModel.connectDevice(ip, port)
                                }
                            },
                            onPairSubmit = { ip, port, code ->
                                scope.launch {
                                    val paired = viewModel.pairDevice(ip, port, code)
                                    if (paired) {
                                        // Cổng ghép nối khác cổng Kết nối (TLS) và
                                        // không được nhập tay lại: tìm đúng thiết bị
                                        // (cùng IP, không phải mode ghép nối) trong
                                        // danh sách mDNS và kết nối ngay bằng cổng đó.
                                        // Ưu tiên _adb-tls-connect; _adb._tcp (5555) chỉ
                                        // dùng nếu không có cổng TLS.
                                        val tlsTarget = discoveredDevices.firstOrNull {
                                            it.ip == ip && !it.isPairingMode && it.port != 5555
                                        }
                                        val target = tlsTarget ?: discoveredDevices.firstOrNull {
                                            it.ip == ip && !it.isPairingMode
                                        }
                                        if (target != null) {
                                            viewModel.connectDevice(target.ip, target.port)
                                        }
                                    }
                                }
                            }
                        )
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Tệp cài đặt:", style = MaterialTheme.typography.labelMedium)
                                    Text(selectedFileName, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Button(
                                    onClick = {
                                        try {
                                            filePickerLauncher.launch(arrayOf("application/vnd.android.package-archive"))
                                        } catch (e: android.content.ActivityNotFoundException) {
                                            try {
                                                fallbackPickerLauncher.launch("application/vnd.android.package-archive")
                                            } catch (_: android.content.ActivityNotFoundException) {
                                                pickerError =
                                                    "Thiết bị này không có ứng dụng chọn tệp (DocumentsUI). " +
                                                        "Hãy dùng ứng dụng này trên điện thoại, hoặc chép APK vào máy đích rồi cài bằng adb/pm install."
                                            }
                                        }
                                    },
                                    enabled = !isInstalling,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Chọn APK")
                                }
                            }
                            pickerError?.let { errorText ->
                                Text(
                                    errorText,
                                    color = Color(0xFFD32F2F),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Button(
                            onClick = {
                                selectedFileUri?.let { uri ->
                                    scope.launch {
                                        viewModel.installApkViaStream(context, uri, selectedFileName)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066CC)),
                            enabled = selectedFileUri != null && !isInstalling
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isInstalling) "Đang cài đặt..." else "Bắt đầu cài đặt qua Wi-Fi")
                        }

                        Text("Timeline & Lệnh thực thi:", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(timelineSteps) { index, step ->
                                TimelineItemView(step = step, isLast = index == timelineSteps.lastIndex)
                            }
                        }
                    }
                }

                2 -> {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Phím điều khiển nhanh:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(4, "Back") } }, shape = RoundedCornerShape(10.dp)) { Text("Back") }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(3, "Home") } }, shape = RoundedCornerShape(10.dp)) { Text("Home") }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(187, "Đa nhiệm") } }, shape = RoundedCornerShape(10.dp)) { Text("Recents") }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(26, "Nguồn") } }, shape = RoundedCornerShape(10.dp)) { Text("Power") }
                        }

                        QuickShellPresetsSection(
                            onExecuteCommand = { cmd, label ->
                                scope.launch { viewModel.runCustomCommand(cmd, label) }
                            },
                            onFillCommandToInput = { cmd ->
                                commandInput = cmd
                            }
                        )

                        HomeLauncherSection(
                            isConnected = isConnected,
                            launchers = homeLaunchers,
                            currentHome = currentHome,
                            isLoading = isLoadingHome,
                            settingHomeTarget = settingHomeTarget,
                            status = homeStatus,
                            statusIsError = homeStatusIsError,
                            onRefresh = {
                                scope.launch { viewModel.refreshHomeLaunchers() }
                            },
                            onSetHome = { launcher ->
                                scope.launch { viewModel.setHomeLauncher(launcher) }
                            }
                        )

                        AppManagerSection(
                            isConnected = isConnected,
                            packages = packageList,
                            disabledPackages = disabledPackages,
                            isLoading = isLoadingPackages,
                            currentHomePackage = currentHome?.packageName,
                            onRefresh = { includeSystem ->
                                scope.launch { viewModel.refreshPackageList(includeSystem) }
                            },
                            onDisable = { pkg ->
                                scope.launch { viewModel.disablePackage(pkg) }
                            },
                            onEnable = { pkg ->
                                scope.launch { viewModel.enablePackage(pkg) }
                            },
                            onUninstall = { pkg ->
                                scope.launch { viewModel.uninstallPackage(pkg) }
                            }
                        )

                        Text("Cửa sổ Terminal:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Surface(
                            color = Color(0xFF121212),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(180.dp)
                        ) {
                            LazyColumn(modifier = Modifier.padding(10.dp)) {
                                items(terminalLogs) { log ->
                                    Text(
                                        text = log,
                                        color = if (log.startsWith("$")) Color(0xFF00E676) else Color.LightGray,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = commandInput,
                                onValueChange = { commandInput = it },
                                placeholder = { Text("Nhập lệnh shell (VD: wm size)...") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp)
                            )
                            Button(
                                onClick = {
                                    if (commandInput.isNotBlank()) {
                                        val cmd = commandInput
                                        commandInput = ""
                                        scope.launch { viewModel.runCustomCommand(cmd) }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0066CC))
                            ) {
                                Icon(Icons.Default.Send, contentDescription = "Gửi")
                            }
                        }
                    }
                }
            }
        }
    }
}
