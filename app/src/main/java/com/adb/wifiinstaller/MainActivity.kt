package com.adb.wifiinstaller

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
import com.adb.wifiinstaller.adb.AdbDiscoveryManager
import com.adb.wifiinstaller.ui.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF0066CC),
                    secondary = Color(0xFF00796B)
                )
            ) {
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

    LaunchedEffect(Unit) {
        viewModel.initManager(context)
    }

    val discoveryManager = remember { AdbDiscoveryManager(context) }
    DisposableEffect(Unit) {
        discoveryManager.startDiscovery()
        onDispose { discoveryManager.stopDiscovery() }
    }

    val discoveredDevices by discoveryManager.devices.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val connectedTarget by viewModel.connectedTarget.collectAsState()
    val timelineSteps by viewModel.timelineSteps.collectAsState()
    val isInstalling by viewModel.isInstalling.collectAsState()
    val terminalLogs by viewModel.terminalLogs.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("Chưa chọn tệp APK") }
    var commandInput by remember { mutableStateOf("") }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            selectedFileUri = it
            context.contentResolver.query(it, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) {
                    selectedFileName = cursor.getString(nameIndex)
                }
            }
            viewModel.resetTimeline(selectedFileName)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ADB Wi-Fi Installer", fontWeight = FontWeight.Bold, fontSize = 18.sp)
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
                    icon = { Icon(Icons.Default.WifiFind, null) },
                    label = { Text("Thiết bị") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.SystemUpdate, null) },
                    label = { Text("Cài APK") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Terminal, null) },
                    label = { Text("Điều khiển & Shell") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            when (selectedTab) {
                // TAB 1: QUÉT THIẾT BỊ & GHÉP NỐI 6 SỐ
                0 -> {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        DeviceScannerSection(
                            devices = discoveredDevices,
                            onManualConnect = { ip, port ->
                                scope.launch {
                                    viewModel.connectDevice(ip, port)
                                    if (viewModel.isConnected.value) selectedTab = 1
                                }
                            },
                            onConnectClick = { dev ->
                                scope.launch {
                                    viewModel.connectDevice(dev.ip, dev.port)
                                    if (viewModel.isConnected.value) selectedTab = 1
                                }
                            },
                            onPairSubmit = { dev, code ->
                                scope.launch {
                                    viewModel.pairDevice(dev.ip, dev.port, code)
                                }
                            }
                        )
                    }
                }

                // TAB 2: CHỌN FILE & TIMELINE CÀI ĐẶT
                1 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Tệp cài đặt APK:", fontSize = 12.sp, color = Color.Gray)
                                    Text(selectedFileName, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Button(
                                    onClick = { filePickerLauncher.launch(arrayOf("application/vnd.android.package-archive")) },
                                    enabled = !isInstalling,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Chọn APK")
                                }
                            }
                        }

                        Button(
                            onClick = {
                                selectedFileUri?.let { uri ->
                                    scope.launch { viewModel.installApk(context, uri, selectedFileName) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            enabled = selectedFileUri != null && !isInstalling,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Send, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isInstalling) "Đang cài đặt..." else "Cài đặt sang máy nhận")
                        }

                        HorizontalDivider()
                        Text("Timeline tiến trình & lệnh thực thi:", fontWeight = FontWeight.Bold)

                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(timelineSteps) { index, step ->
                                TimelineItemView(step = step, isLast = index == timelineSteps.lastIndex)
                            }
                        }
                    }
                }

                // TAB 3: ĐIỀU KHIỂN & SHELL TERMINAL
                2 -> {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Phím điều khiển nhanh:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(4, "Back") } }, modifier = Modifier.weight(1f)) { Text("Back", fontSize = 12.sp) }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(3, "Home") } }, modifier = Modifier.weight(1f)) { Text("Home", fontSize = 12.sp) }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(187, "Recents") } }, modifier = Modifier.weight(1f)) { Text("Đa nhiệm", fontSize = 11.sp) }
                            FilledTonalButton(onClick = { scope.launch { viewModel.sendKeyEvent(26, "Power") } }, modifier = Modifier.weight(1f)) { Text("Nguồn", fontSize = 12.sp) }
                        }

                        QuickShellPresetsSection(
                            currentInputText = commandInput,
                            onExecuteCommand = { cmd, label ->
                                scope.launch { viewModel.runCustomCommand(cmd, label) }
                            },
                            onFillCommandToInput = { cmd ->
                                commandInput = cmd
                            }
                        )

                        Text("Cửa sổ Terminal:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Surface(
                            color = Color(0xFF121212),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(170.dp)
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
                                placeholder = { Text("Nhập lệnh shell...") },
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
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Send, null)
                            }
                        }
                    }
                }
            }
        }
    }
}
