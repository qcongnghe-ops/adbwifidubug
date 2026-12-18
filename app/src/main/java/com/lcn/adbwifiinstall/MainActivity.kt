package com.lcn.adbwifiinstall

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import kotlinx.coroutines.launch

// Đơn vị quảng cáo AdMob: biểu ngữ cuối màn hình và quảng cáo khi mở ứng dụng.
private const val ADMOB_BANNER_UNIT_ID = "ca-app-pub-9011954344364391/1151347718"
private const val ADMOB_APP_OPEN_UNIT_ID = "ca-app-pub-9011954344364391/5432364340"

class MainActivity : ComponentActivity() {
    private var appOpenAd: InterstitialAd? = null
    private var appOpenRetry = 0
    private var isLoadingAppOpenAd = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                MainAppScreen()
            }
        }
        MobileAds.initialize(this) {}
        loadAppOpenAd()
    }

    override fun onStart() {
        super.onStart()
        showAppOpenAdIfResumed()
        if (appOpenAd == null) loadAppOpenAd()
    }

    /** Tải quảng cáo toàn màn hình khi mở ứng dụng; tự thử lại vài lần nếu chưa có fill. */
    private fun loadAppOpenAd() {
        if (isLoadingAppOpenAd || appOpenAd != null || isFinishing || isDestroyed) return
        isLoadingAppOpenAd = true
        InterstitialAd.load(
            this,
            ADMOB_APP_OPEN_UNIT_ID,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    isLoadingAppOpenAd = false
                    appOpenAd = ad
                    appOpenRetry = 0
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            appOpenAd = null
                            // Tải sẵn quảng cáo cho lần quay lại ứng dụng sau.
                            loadAppOpenAd()
                        }

                        override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                            appOpenAd = null
                        }
                    }
                    showAppOpenAdIfResumed()
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    isLoadingAppOpenAd = false
                    appOpenAd = null
                    // Đơn vị quảng cáo mới thường chưa có fill ngay (mã lỗi 3 = NO_FILL):
                    // thử lại với khoảng chờ tăng dần.
                    if (appOpenRetry < 3 && !isFinishing && !isDestroyed) {
                        appOpenRetry++
                        Handler(Looper.getMainLooper()).postDelayed(
                            { loadAppOpenAd() },
                            5_000L * appOpenRetry
                        )
                    }
                }
            }
        )
    }

    /** Chỉ hiện quảng cáo khi activity đang ở foreground để tránh lỗi hiển thị. */
    private fun showAppOpenAdIfResumed() {
        val ad = appOpenAd ?: return
        if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            ad.show(this)
        }
    }
}

/** Biểu ngữ AdMob ở chân trang, nằm dưới thanh tab Thiết bị / Cài APK / Điều khiển. */
@Composable
private fun BannerAdView(modifier: Modifier = Modifier) {
    // Chỉ giữ chỗ khi quảng cáo đã load được; lỗi thì co về 0 để nhường chỗ cho ứng dụng.
    var adLoaded by remember { mutableStateOf(false) }
    AndroidView(
        modifier = modifier.fillMaxWidth().height(if (adLoaded) 50.dp else 0.dp),
        factory = { ctx ->
            AdView(ctx).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                )
                setAdSize(AdSize.BANNER)
                adUnitId = ADMOB_BANNER_UNIT_ID
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        adLoaded = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        adLoaded = false
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        },
        onRelease = { adView -> adView.destroy() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(viewModel: AdbControllerViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val discoveryManager = remember { AdbDiscoveryManager(context) }
    val discoveredDevices by discoveryManager.devices.collectAsState()
    val isScanning by discoveryManager.isScanning.collectAsState()
    val scanMessage by discoveryManager.scanMessage.collectAsState()

    val isConnected by viewModel.isConnected.collectAsState()
    val connectedTarget by viewModel.connectedTarget.collectAsState()
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val isConnecting by viewModel.isConnecting.collectAsState()
    val timelineSteps by viewModel.timelineSteps.collectAsState()
    val isInstalling by viewModel.isInstalling.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var controlTab by remember { mutableIntStateOf(0) }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("Chưa chọn file APK nào") }
    var openAppAfterInstall by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        viewModel.initManager(context)
        discoveryManager.startDiscovery()
        onDispose {
            discoveryManager.stopDiscovery()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            selectedFileUri = it
            selectedFileName = resolveSelectedFileName(context, it)
            viewModel.resetTimeline(selectedFileName)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ADB Wifi Control", fontWeight = FontWeight.Bold, fontSize = 18.sp)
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
            // Cả cụm tab + quảng cáo được đẩy lên trên vùng NAV của điện thoại,
            // nhờ vậy quảng cáo chân trang không bị NAV che.
            Column(modifier = Modifier.navigationBarsPadding()) {
                NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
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
                // Quảng cáo chân trang: nằm dưới các tab Thiết bị / Cài APK / Điều khiển.
                BannerAdView()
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
                            isScanning = isScanning,
                            scanMessage = scanMessage,
                            onRescanClick = { discoveryManager.restartDiscovery() },
                            onConnectClick = { ip, port ->
                                scope.launch {
                                    viewModel.connectDevice(ip, port)
                                }
                            },
                            onPairSubmit = { ip, port, code ->
                                scope.launch {
                                    viewModel.pairDevice(ip, port, code)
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
                                    onClick = { filePickerLauncher.launch(arrayOf()) },
                                    enabled = !isInstalling,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Chọn APK")
                                }
                            }
                        }

                        Button(
                            onClick = {
                                selectedFileUri?.let { uri ->
                                    scope.launch {
                                        viewModel.installApkViaStream(context, uri, selectedFileName, openAppAfterInstall)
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = openAppAfterInstall,
                                onCheckedChange = { openAppAfterInstall = it },
                                enabled = !isInstalling
                            )
                            Text(
                                "Mở app sau khi cài xong (Open App)",
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QuickKeyButton(
                                icon = Icons.Default.ArrowBack,
                                label = "Back",
                                onClick = { scope.launch { viewModel.sendKeyEvent(4, "Back") } },
                                modifier = Modifier.weight(1f)
                            )
                            QuickKeyButton(
                                icon = Icons.Default.Home,
                                label = "Home",
                                onClick = { scope.launch { viewModel.sendKeyEvent(3, "Home") } },
                                modifier = Modifier.weight(1f)
                            )
                            QuickKeyButton(
                                icon = Icons.Default.Layers,
                                label = "Đa nhiệm",
                                onClick = { scope.launch { viewModel.sendKeyEvent(187, "Đa nhiệm") } },
                                modifier = Modifier.weight(1f)
                            )
                            QuickKeyButton(
                                icon = Icons.Default.PowerSettingsNew,
                                label = "Nguồn",
                                onClick = { scope.launch { viewModel.sendKeyEvent(26, "Nguồn") } },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text("Chức năng điều khiển:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ControlTabButton(
                                icon = Icons.Default.Apps,
                                label = "Ứng dụng",
                                selected = controlTab == 0,
                                onClick = { controlTab = 0 },
                                modifier = Modifier.weight(1f)
                            )
                            ControlTabButton(
                                icon = Icons.Default.Home,
                                label = "Set Home",
                                selected = controlTab == 1,
                                onClick = { controlTab = 1 },
                                modifier = Modifier.weight(1f)
                            )
                            ControlTabButton(
                                icon = Icons.Default.PowerSettingsNew,
                                label = "Nguồn",
                                selected = controlTab == 2,
                                onClick = { controlTab = 2 },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Giữ cả 3 sub-tab trong composition, sub-tab không chọn thu về 0 kích
                        // thước, nhờ vậy danh sách ứng dụng đã load vẫn còn khi quay lại.
                        Box(if (controlTab == 0) Modifier.fillMaxWidth() else Modifier.size(0.dp)) {
                            PresetCommandsSection(
                                category = "Ứng dụng",
                                onExecuteCommand = { cmd, label ->
                                    viewModel.runShellCommand(cmd, label)
                                },
                                onLoadAppMetadata = { filter, forceReload, onProgress ->
                                    viewModel.loadAppsMetadata(filter, onProgress, forceReload)
                                },
                                onUninstallApp = { pkg -> viewModel.uninstallPackage(pkg) }
                            )
                        }
                        Box(if (controlTab == 1) Modifier.fillMaxWidth() else Modifier.size(0.dp)) {
                            SetHomeSection(
                                connected = isConnected,
                                onRefresh = {
                                    val current = viewModel.getCurrentHomeComponent()
                                    current to viewModel.getHomeLaunchers()
                                },
                                onSetDefaultHome = { component -> viewModel.setDefaultHome(component) },
                                onDisableLauncher = { packageName -> viewModel.disablePackage(packageName) },
                                onLoadPackageMetadata = { packages, onProgress ->
                                    viewModel.loadAppsMetadataForPackages(packages, onProgress)
                                }
                            )
                        }
                        Box(if (controlTab == 2) Modifier.fillMaxWidth() else Modifier.size(0.dp)) {
                            PresetCommandsSection(
                                category = "Nguồn",
                                onExecuteCommand = { cmd, label ->
                                    viewModel.runShellCommand(cmd, label)
                                },
                                onLoadAppMetadata = { filter, forceReload, onProgress ->
                                    viewModel.loadAppsMetadata(filter, onProgress, forceReload)
                                },
                                onUninstallApp = { pkg -> viewModel.uninstallPackage(pkg) }
                            )
                        }

                    }
                }
            }
        }
    }
}


/** Lấy tên hiển thị của file đã chọn qua URI; nếu provider không trả DISPLAY_NAME thì lấy từ path. */
private fun resolveSelectedFileName(context: android.content.Context, uri: Uri): String {
    val queried = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else null
        }
    } catch (e: Exception) {
        null
    }
    return queried?.takeIf { !it.isNullOrBlank() } ?: buildFileDisplayName(uri)
}

private fun buildFileDisplayName(uri: Uri): String {
    val last = uri.lastPathSegment
    return if (last.isNullOrBlank()) "" else last
}

@Composable
private fun ControlTabButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (selected) {
        FilledTonalButton(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            modifier = modifier
        ) { content() }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            modifier = modifier
        ) { content() }
    }
}

/** Nút phím điều khiển nhanh: icon trên, nhãn một dòng bên dưới, chia đều chiều rộng khung. */
@Composable
private fun QuickKeyButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
