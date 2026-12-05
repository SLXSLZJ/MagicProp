package com.magicprop.ui

import android.Manifest
import android.content.Intent
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import com.magicprop.repository.CardMapping
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.magicprop.stt.DownloadState
import com.magicprop.stt.ModelState
import com.magicprop.stt.RecognitionStatus
import com.magicprop.ui.theme.MagicPropTheme
import com.magicprop.ui.theme.ThemeMode
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsState()
            MagicPropTheme(themeMode = uiState.themeMode) {
                MainScreen(viewModel = viewModel, uiState = uiState)
            }
        }
    }
}

@Composable
fun MainScreen(viewModel: MainViewModel = hiltViewModel(), uiState: UiState = viewModel.uiState.collectAsState().value) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val imeInsets = WindowInsets.ime
    val imeVisible = imeInsets.getBottom(LocalDensity.current) > 0
    LaunchedEffect(imeVisible) {
        if (!imeVisible) focusManager.clearFocus()
    }
    LaunchedEffect(imeVisible) {
        if (!imeVisible) focusManager.clearFocus()
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateAudioPermission(granted)
        if (!granted) {
            Toast.makeText(context, "需要麦克风权限才能进行语音识别", Toast.LENGTH_LONG).show()
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(
                it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            viewModel.setCardsDirFromSafUri(it)
        }
    }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(
                it, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            viewModel.importModelFromZip(it)
        }
    }

    LaunchedEffect(Unit) {
        val hasAudio = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.updateAudioPermission(hasAudio)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:com.magicprop")
                    )
                    context.startActivity(intent)
                } catch (_: Exception) {
                    val intent = Intent(
                        android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                    )
                    context.startActivity(intent)
                }
            }
        }
    }

    val allPermissionsGranted = uiState.hasAudioPermission
    val isSmallModel = uiState.voskModelPath.contains("vosk-model-small")
    val modelReady = uiState.voskModelPath.isNotEmpty() && !isSmallModel &&
        (uiState.modelState == ModelState.IDLE || uiState.modelState == ModelState.READY)
    val allGood = allPermissionsGranted && modelReady
    val allConfigDone = allGood && uiState.cardsReady

    // First-launch onboarding
    val prefs = context.getSharedPreferences("magicprop_settings", 0)
    var showOnboarding by remember { mutableStateOf(!prefs.getBoolean("onboarding_done", false)) }

    // Default to status tab, auto-switch to settings when fully configured
    var selectedTab by remember { mutableIntStateOf(0) }
    LaunchedEffect(allGood) {
        if (allGood && selectedTab == 0) {
            selectedTab = 0 // Stay on status tab when just configured
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    val harmonyosSans = FontFamily(
        Font(com.magicprop.R.font.harmonyos_sans_sc_medium)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Title + Tabs
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = "语镜",
                style = TextStyle(
                    fontFamily = harmonyosSans,
                    fontSize = 28.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.weight(1f))
            listOf("状态", "设置").forEachIndexed { index, label ->
                Surface(
                    onClick = { selectedTab = index },
                    modifier = Modifier.padding(start = 8.dp),
                    shape = MaterialTheme.shapes.small,
                    color = if (selectedTab == index) MaterialTheme.colorScheme.primaryContainer
                    else Color.Transparent
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selectedTab == index) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Divider()

        // Tab content
        when (selectedTab) {
            0 -> StatusTab(
                uiState = uiState,
                allGood = allGood,
                cardsReady = uiState.cardsReady,
                allConfigDone = allConfigDone,
                onStart = { viewModel.startService() },
                onStop = { viewModel.stopService() },
                onModeChange = { viewModel.setSingleMode(it) },
                onRequestAudio = {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onStartDownload = { viewModel.startModelDownload() },
                onCancelDownload = { viewModel.cancelModelDownload() },
                onCleanAndRetry = { viewModel.cleanModelAndRetry() },
                onImportZip = { zipPickerLauncher.launch(arrayOf("*/*")) },
                onImportZipUri = { viewModel.importModelFromZip(it) },
                onSetModelPath = { viewModel.setVoskModelPath(it) },
                onVibrationToggle = { viewModel.setVibrationEnabled(it) },
                onVibrationDurationChange = { viewModel.setVibrationDurationSec(it) },
                onVibrationIntensityChange = { viewModel.setVibrationIntensity(it) },
                onTestVibration = { viewModel.testVibration() },
                onPreviewVibration = { viewModel.previewVibration(it) }
            )
            1 -> SettingsTab(
                uiState = uiState,
                allGood = allGood,
                cardsReady = uiState.cardsReady,
                allConfigDone = allConfigDone,
                onModelPathChange = { viewModel.setVoskModelPath(it) },
                onUseDefaultModelPath = { viewModel.useDefaultModelPath() },
                onUseDefaultCardsDirPath = { viewModel.useDefaultCardsDirPath() },
                onIntervalChange = { viewModel.setMatchIntervalSec(it) },
                onFakeTimeOffsetMinChange = { viewModel.setFakeTimeOffsetMin(it) },
                onFakeTimeOffsetDayChange = { viewModel.setFakeTimeOffsetDay(it) },
                onCardsDirChange = { viewModel.setCardsDirPath(it) },
                onScan = { viewModel.scanCards() },
                onRename = { viewModel.renameAll() },
                onExport = { viewModel.exportMapping() },
                onThemeChange = { viewModel.setThemeMode(it) },
                onStartDownload = { viewModel.startModelDownload() },
                onCancelDownload = { viewModel.cancelModelDownload() },
                onCleanAndRetry = { viewModel.cleanModelAndRetry() },
                onImportZip = { zipPickerLauncher.launch(arrayOf("*/*")) },
                onImportZipUri = { viewModel.importModelFromZip(it) },
                onSetModelPath = { viewModel.setVoskModelPath(it) },
                onRequestAudio = {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onShowGuide = {
                    showOnboarding = true
                }
            )
        }
    }

    if (uiState.isLoading) {
        CircularProgressIndicator(
            modifier = Modifier.size(32.dp)
        )
    }

    if (showOnboarding) {
        OnboardingOverlay(
            onDismiss = {
                showOnboarding = false
                prefs.edit().putBoolean("onboarding_done", true).apply()
            }
        )
    }
    }
}

@Composable
fun StatusTab(
    uiState: UiState,
    allGood: Boolean,
    cardsReady: Boolean,
    allConfigDone: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onModeChange: (Boolean) -> Unit,
    onRequestAudio: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onCleanAndRetry: () -> Unit,
    onImportZip: () -> Unit,
    onImportZipUri: (Uri) -> Unit,
    onSetModelPath: (String) -> Unit,
    onVibrationToggle: (Boolean) -> Unit,
    onVibrationDurationChange: (String) -> Unit,
    onVibrationIntensityChange: (String) -> Unit,
    onTestVibration: () -> Unit,
    onPreviewVibration: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Permission & model section — only show when NOT fully configured
        if (!allGood) {
            PermissionAndModelSection(
                hasAudioPermission = uiState.hasAudioPermission,
                modelState = uiState.modelState,
                downloadState = uiState.downloadState,
                downloadPercent = uiState.downloadPercent,
                downloadSpeedText = uiState.downloadSpeedText,
                downloadMessage = uiState.downloadMessage,
                memoryWarning = uiState.memoryWarning,
                currentModelPath = uiState.voskModelPath,
                cardsReady = cardsReady,
                allConfigDone = allConfigDone,
                onRequestAudio = onRequestAudio,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onCleanAndRetry = onCleanAndRetry,
                onImportZip = onImportZip,
                onImportZipUri = onImportZipUri,
                onSetModelPath = onSetModelPath
            )
            Divider()
        }

        // Service control + Recognition mode — shared card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "前台服务",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = uiState.isServiceRunning,
                        onCheckedChange = { if (it) onStart() else onStop() },
                        enabled = uiState.hasAudioPermission
                    )
                }
                Text(
                    text = if (uiState.isServiceRunning) "正在运行" else "已停止",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.isServiceRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "触发震动",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = uiState.vibrationEnabled,
                        onCheckedChange = { onVibrationToggle(it) }
                    )
                }

                if (uiState.vibrationEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("时长", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            onClick = {
                                val current = (uiState.vibrationDurationSec.toFloatOrNull() ?: 0.5f) - 0.1f
                                onVibrationDurationChange(maxOf(0.1f, current).let { "%.1f".format(it) })
                            },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Text("−", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Text(
                            "${uiState.vibrationDurationSec}s",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        Surface(
                            onClick = {
                                val current = (uiState.vibrationDurationSec.toFloatOrNull() ?: 0.5f) + 0.1f
                                onVibrationDurationChange(minOf(3.0f, current).let { "%.1f".format(it) })
                            },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Text("+", style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))
                        Text("强度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.width(4.dp))
                        val intensityValue = (uiState.vibrationIntensity.toIntOrNull() ?: 80).toFloat()
                        Slider(
                            value = intensityValue,
                            onValueChange = { new ->
                                val rounded = (new / 10f).toInt() * 10
                                val prev = (intensityValue / 10f).toInt() * 10
                                onVibrationIntensityChange(new.toInt().toString())
                                if (rounded != prev && rounded in 10..100) {
                                    onVibrationIntensityChange(rounded.toString())
                                    onPreviewVibration(rounded)
                                }
                            },
                            valueRange = 1f..100f,
                            steps = 9,
                            modifier = Modifier.weight(1f)
                        )
                        var editingIntensity by remember { mutableStateOf(false) }
                        var intensityInput by remember { mutableStateOf(uiState.vibrationIntensity) }
                        val focusRequester = remember { FocusRequester() }
                        var hasFocused by remember { mutableStateOf(false) }
                        if (editingIntensity) {
                            OutlinedTextField(
                                value = intensityInput,
                                onValueChange = {
                                    intensityInput = it.filter { c -> c.isDigit() }.take(3)
                                    val v = intensityInput.toIntOrNull()
                                    if (v != null && v in 1..100) {
                                        onVibrationIntensityChange(v.toString())
                                    }
                                },
                                modifier = Modifier
                                    .width(56.dp)
                                    .focusRequester(focusRequester)
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused) {
                                            hasFocused = true
                                        } else if (hasFocused) {
                                            editingIntensity = false
                                            hasFocused = false
                                        }
                                    },
                                textStyle = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = {
                                    editingIntensity = false
                                    hasFocused = false
                                })
                            )
                            LaunchedEffect(Unit) {
                                focusRequester.requestFocus()
                            }
                        } else {
                            Text(
                                "${uiState.vibrationIntensity}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .width(36.dp)
                                    .clickable {
                                        intensityInput = uiState.vibrationIntensity
                                        editingIntensity = true
                                    }
                            )
                        }
                    }
                }

                if (uiState.vibrationEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onTestVibration() },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("测试震动", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "识别模式",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    listOf(
                        false to ("双次模式" to "连续识别到同一牌面两次后触发"),
                        true to ("单次模式" to "识别到牌面即触发预言")
                    ).forEach { (mode, info) ->
                        val selected = uiState.isSingleMode == mode
                        Surface(
                            onClick = { onModeChange(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = MaterialTheme.shapes.small,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shadowElevation = 2.dp,
                            tonalElevation = 1.dp
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = info.first,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = info.second,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recognition status — separate card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    "识别状态",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                val (statusText, statusColor) = when (uiState.recognitionStatus) {
                    RecognitionStatus.IDLE -> "空闲" to MaterialTheme.colorScheme.outline
                    RecognitionStatus.LOADING_MODEL -> "加载模型中…" to MaterialTheme.colorScheme.secondary
                    RecognitionStatus.LISTENING -> "监听中" to MaterialTheme.colorScheme.secondary
                    RecognitionStatus.PARTIAL_MATCH -> "部分匹配" to MaterialTheme.colorScheme.secondary
                    RecognitionStatus.TRIGGERED -> "已触发预言!" to MaterialTheme.colorScheme.tertiary
                    RecognitionStatus.ERROR -> "错误" to MaterialTheme.colorScheme.error
                }
                Text(text = statusText, color = statusColor, style = MaterialTheme.typography.titleMedium)

                if (uiState.recognitionText.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "识别文本: ${uiState.recognitionText}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (uiState.matchedCard != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "匹配牌面: ${uiState.matchedCard.fileName}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        // Trigger message
        if (uiState.lastTriggerMessage.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Text(
                    text = uiState.lastTriggerMessage,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }
    }
}

@Composable
fun SettingsTab(
    uiState: UiState,
    allGood: Boolean,
    cardsReady: Boolean,
    allConfigDone: Boolean,
    onModelPathChange: (String) -> Unit,
    onUseDefaultModelPath: () -> Unit,
    onUseDefaultCardsDirPath: () -> Unit,
    onIntervalChange: (String) -> Unit,
    onFakeTimeOffsetMinChange: (String) -> Unit,
    onFakeTimeOffsetDayChange: (String) -> Unit,
    onCardsDirChange: (String) -> Unit,
    onScan: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onCleanAndRetry: () -> Unit,
    onImportZip: () -> Unit,
    onImportZipUri: (Uri) -> Unit,
    onSetModelPath: (String) -> Unit,
    onRequestAudio: () -> Unit,
    onShowGuide: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Compact permission & model summary when all configured
        if (allGood) {
            PermissionAndModelSection(
                hasAudioPermission = uiState.hasAudioPermission,
                modelState = uiState.modelState,
                downloadState = uiState.downloadState,
                downloadPercent = uiState.downloadPercent,
                downloadSpeedText = uiState.downloadSpeedText,
                downloadMessage = uiState.downloadMessage,
                memoryWarning = uiState.memoryWarning,
                currentModelPath = uiState.voskModelPath,
                cardsReady = cardsReady,
                allConfigDone = allConfigDone,
                onRequestAudio = onRequestAudio,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onCleanAndRetry = onCleanAndRetry,
                onImportZip = onImportZip,
                onImportZipUri = onImportZipUri,
                onSetModelPath = onSetModelPath
            )
            Divider()
        }

        ConfigSection(
            modelPath = uiState.voskModelPath,
            cardsDirPath = uiState.cardsDirPath,
            matchIntervalSec = uiState.matchIntervalSec,
            fakeTimeOffsetMin = uiState.fakeTimeOffsetMin,
            fakeTimeOffsetDay = uiState.fakeTimeOffsetDay,
            scanSummary = uiState.scanSummary,
            renameSummary = uiState.renameSummary,
            exportMessage = uiState.exportMessage,
            isLoading = uiState.isLoading,
            onModelPathChange = onModelPathChange,
            onUseDefaultModelPath = onUseDefaultModelPath,
            onUseDefaultCardsDirPath = onUseDefaultCardsDirPath,
            onIntervalChange = onIntervalChange,
            onFakeTimeOffsetMinChange = onFakeTimeOffsetMinChange,
            onFakeTimeOffsetDayChange = onFakeTimeOffsetDayChange,
            onCardsDirChange = onCardsDirChange,
            onScan = onScan,
            onRename = onRename,
            onExport = onExport
        )

        ThemeSection(
            currentTheme = uiState.themeMode,
            onThemeChange = onThemeChange
        )

        Spacer(modifier = Modifier.height(4.dp))
        GuideEntry(onClick = onShowGuide)
        AboutFooter()
    }
}

@Composable
fun PermissionAndModelSection(
    hasAudioPermission: Boolean,
    modelState: ModelState,
    downloadState: DownloadState,
    downloadPercent: Int,
    downloadSpeedText: String,
    downloadMessage: String,
    memoryWarning: String?,
    currentModelPath: String,
    cardsReady: Boolean,
    allConfigDone: Boolean,
    onRequestAudio: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onCleanAndRetry: () -> Unit,
    onImportZip: () -> Unit,
    onImportZipUri: (Uri) -> Unit,
    onSetModelPath: (String) -> Unit
) {
    val allPermissionsGranted = hasAudioPermission
    val isSmallModel = currentModelPath.contains("vosk-model-small")
    val modelReady = currentModelPath.isNotEmpty() && !isSmallModel &&
        (modelState == ModelState.IDLE || modelState == ModelState.READY)
    val allGood = allPermissionsGranted && modelReady

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (allGood) MaterialTheme.colorScheme.surfaceContainer
            else MaterialTheme.colorScheme.errorContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("权限状态", style = MaterialTheme.typography.titleSmall)
                if (allPermissionsGranted) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("✓", color = Color(0xFF4CAF50), style = MaterialTheme.typography.titleSmall)
                }
            }

            if (modelReady) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("大模型已就绪", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("✓", color = Color(0xFF4CAF50), style = MaterialTheme.typography.titleSmall)
                }
            }

            if (cardsReady) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("牌面信息导入", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("✓", color = Color(0xFF4CAF50), style = MaterialTheme.typography.titleSmall)
                }
            }

            if (allConfigDone) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "所有配置均已完成！",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color(0xFF00AEEC)
                )
            }

            if (!allGood) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "麦克风: ${if (hasAudioPermission) "已授权" else "未授权"}",
                        modifier = Modifier.weight(1f)
                    )
                    if (!hasAudioPermission) {
                        Button(onClick = onRequestAudio) { Text("授权") }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("模型管理", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.width(4.dp))
                    ModelInfoHint()
                    if (modelReady) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("✓", color = Color(0xFF4CAF50), style = MaterialTheme.typography.titleSmall)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val modelTypeText = when {
                    currentModelPath.isEmpty() -> "未配置"
                    isSmallModel -> "内置小模型"
                    else -> "大模型"
                }
                val stateText = when (modelState) {
                    ModelState.IDLE -> if (currentModelPath.isNotEmpty()) "已就绪" else "未配置"
                    ModelState.DOWNLOADING -> "下载中"
                    ModelState.VERIFYING -> "校验中"
                    ModelState.EXTRACTING -> "解压中"
                    ModelState.READY -> "就绪"
                    ModelState.FAILED -> "失败"
                }
                val stateColor = when (modelState) {
                    ModelState.READY -> MaterialTheme.colorScheme.primary
                    ModelState.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.outline
                }
                Text("当前: $modelTypeText · $stateText", color = stateColor, style = MaterialTheme.typography.bodyMedium)

                if (isSmallModel) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("小模型识别精度较低，建议下载大模型", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }

                if (memoryWarning != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(memoryWarning, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (downloadState == DownloadState.DOWNLOADING || downloadState == DownloadState.EXTRACTING) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = downloadPercent / 100f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "$downloadPercent% $downloadSpeedText",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            downloadMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                if (downloadState == DownloadState.VERIFYING) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(downloadMessage, style = MaterialTheme.typography.bodySmall)
                }

                if (downloadMessage.isNotEmpty() && downloadState != DownloadState.DOWNLOADING && downloadState != DownloadState.EXTRACTING && downloadState != DownloadState.VERIFYING) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        downloadMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (downloadState == DownloadState.FAILED) MaterialTheme.colorScheme.error
                        else if (downloadState == DownloadState.COMPLETED) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                when (downloadState) {
                    DownloadState.IDLE, DownloadState.FAILED, DownloadState.CANCELLED -> {
                        CloudLinksButton()
                        Spacer(modifier = Modifier.height(4.dp))
                        val scanState = rememberScanState()
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onImportZip,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.filledTonalButtonColors()
                            ) {
                                Text("从ZIP导入")
                            }
                            Button(
                                onClick = { scanState.toggle() },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.filledTonalButtonColors()
                            ) {
                                Text(
                                    when {
                                        scanState.scanning -> "扫描中…"
                                        scanState.scanned && scanState.results.isEmpty() -> "未找到，重试"
                                        scanState.scanned -> "找到 ${scanState.results.size} 个"
                                        else -> "扫描目录"
                                    }
                                )
                            }
                        }
                        TextButton(
                            onClick = onStartDownload,
                            modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (downloadState == DownloadState.FAILED) "重试下载" else "在线下载")
                            }
                        LocateDownloadButton(
                            scanResults = scanState.results,
                            scanning = scanState.scanning,
                            scanned = scanState.scanned,
                            onScan = { scanState.toggle() },
                            onImportFromUri = onImportZipUri,
                            onSetModelPath = onSetModelPath
                        )
                    }
                    DownloadState.DOWNLOADING, DownloadState.CONNECTING -> {
                        Button(
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors()
                        ) {
                            Text("取消")
                        }
                    }
                    DownloadState.COMPLETED -> {
                        Button(
                            onClick = onCleanAndRetry,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors()
                        ) {
                            Text("重新下载")
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
fun ConfigSection(
    modelPath: String,
    cardsDirPath: String,
    matchIntervalSec: String,
    fakeTimeOffsetMin: String,
    fakeTimeOffsetDay: String,
    scanSummary: String,
    renameSummary: String,
    exportMessage: String,
    isLoading: Boolean,
    onModelPathChange: (String) -> Unit,
    onUseDefaultModelPath: () -> Unit,
    onUseDefaultCardsDirPath: () -> Unit,
    onIntervalChange: (String) -> Unit,
    onFakeTimeOffsetMinChange: (String) -> Unit,
    onFakeTimeOffsetDayChange: (String) -> Unit,
    onCardsDirChange: (String) -> Unit,
    onScan: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("配置", style = MaterialTheme.typography.titleMedium)

            Spacer(modifier = Modifier.height(24.dp))
            Text("路径", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = modelPath,
                onValueChange = onModelPathChange,
                label = { Text("Vosk模型路径") },
                placeholder = { Text("/sdcard/Download/vosk-model") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    TextButton(onClick = onUseDefaultModelPath) {
                        Text("默认", style = MaterialTheme.typography.labelSmall)
                    }
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = cardsDirPath,
                onValueChange = onCardsDirChange,
                label = { Text("牌面图片目录") },
                placeholder = { Text("/sdcard/Android/data/com.magicprop/files/cards") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    TextButton(onClick = onUseDefaultCardsDirPath) {
                        Text("默认", style = MaterialTheme.typography.labelSmall)
                    }
                }
            )

            Spacer(modifier = Modifier.height(24.dp))
            Text("识别参数", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = matchIntervalSec,
                onValueChange = onIntervalChange,
                label = { Text("识别间隔（秒）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text("时间提前", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TimeOffsetStepper(
                    value = fakeTimeOffsetDay,
                    onValueChange = onFakeTimeOffsetDayChange,
                    label = "天",
                    step = 1,
                    modifier = Modifier.weight(1f)
                )
                TimeOffsetStepper(
                    value = fakeTimeOffsetMin,
                    onValueChange = onFakeTimeOffsetMinChange,
                    label = "分钟",
                    step = 5,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text("牌面管理", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButtonWithLabel(
                    iconRes = com.magicprop.R.drawable.ic_scan,
                    label = "扫描",
                    onClick = onScan,
                    enabled = !isLoading
                )
                IconButtonWithLabel(
                    iconRes = com.magicprop.R.drawable.ic_rename,
                    label = "重命名",
                    onClick = onRename,
                    enabled = !isLoading
                )
                IconButtonWithLabel(
                    iconRes = com.magicprop.R.drawable.ic_export,
                    label = "导出",
                    onClick = onExport,
                    enabled = !isLoading
                )
            }

            if (scanSummary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(scanSummary, style = MaterialTheme.typography.bodySmall)
            }

            if (renameSummary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(renameSummary, style = MaterialTheme.typography.bodySmall)
            }

            if (exportMessage.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(exportMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun ThemeSection(
    currentTheme: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("外观设置", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { onThemeChange(ThemeMode.LIGHT) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (currentTheme == ThemeMode.LIGHT)
                            MaterialTheme.colorScheme.primaryContainer
                        else
                            MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Text("浅色")
                }
                Button(
                    onClick = { onThemeChange(ThemeMode.DARK) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (currentTheme == ThemeMode.DARK)
                            MaterialTheme.colorScheme.primaryContainer
                        else
                            MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Text("深色")
                }
            }
        }
    }
}

@Composable
fun CloudLinksButton() {
    var showDialog by remember { mutableStateOf(false) }

    Button(
        onClick = { showDialog = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("网盘下载（较快）")
    }

    if (showDialog) {
        val context = LocalContext.current
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("网盘下载大模型") },
            text = {
                Column {
                    Text(
                        "从网盘下载 vosk-model-cn-0.22.zip 后，点击上方「从ZIP导入」选择文件即可。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CloudLinkItem("123云盘（无会员下载最快）", "https://1812256538.share.123pan.cn/123pan/kUd8Vv-etxWd", null, clipboard)
                    CloudLinkItem("夸克网盘", "https://pan.quark.cn/s/5951d5d37b3a", null, clipboard)
                    CloudLinkItem("百度网盘", "https://pan.baidu.com/s/1R8ZBSbgo6FXtj8zbygVg1A", "提取码: 0000", clipboard)
                    CloudLinkItem("天翼云盘", "https://cloud.189.cn/web/share?code=JBZNbybuIJ3a", "访问码: cg6i", clipboard)
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

data class ScanResult(
    val file: java.io.File,
    val location: String,
    val isDirectory: Boolean
)

private val SCAN_DIRS = listOf(
    "/sdcard/123Pan",
    "/sdcard/Quark",
    "/sdcard/BaiduNetdisk",
    "/sdcard/CloudDrive",
    "/sdcard/Download",
    "/sdcard/Android/data/com.magicprop/files",
    "/sdcard/tencent/MicroMsg",
    "/sdcard/Android/media"
)

@Composable
fun rememberScanState(): ScanState {
    val state = remember { ScanState() }
    return state
}

class ScanState {
    var results by mutableStateOf<List<ScanResult>>(emptyList())
    var scanning by mutableStateOf(false)
    var scanned by mutableStateOf(false)

    fun toggle() {
        if (scanned) {
            results = emptyList()
            scanned = false
            return
        }
        scanning = true
        results = emptyList()
        val found = mutableListOf<ScanResult>()
        val seen = mutableSetOf<String>()
        SCAN_DIRS.forEach { dirPath ->
            val dir = java.io.File(dirPath)
            if (dir.exists() && dir.isDirectory) {
                dir.walkTopDown().forEach { file ->
                    val nameLower = file.name.lowercase()
                    if (nameLower.contains("vosk")) {
                        if (file.isFile && file.length() > 1_000_000_000L) {
                            if (seen.add(file.absolutePath)) {
                                found.add(ScanResult(
                                    file = file,
                                    location = file.parent.substringAfter("/sdcard/").replace("/", " > "),
                                    isDirectory = false
                                ))
                            }
                        } else if (file.isDirectory) {
                            val hasModel = java.io.File(file, "am").isDirectory &&
                                java.io.File(file, "conf").isDirectory
                            if (hasModel && seen.add(file.absolutePath)) {
                                found.add(ScanResult(
                                    file = file,
                                    location = file.parent.substringAfter("/sdcard/").replace("/", " > "),
                                    isDirectory = true
                                ))
                            }
                        }
                    }
                }
            }
        }
        results = found
        scanning = false
        scanned = true
    }
}

@Composable
fun LocateDownloadButton(
    scanResults: List<ScanResult>,
    scanning: Boolean,
    scanned: Boolean,
    onScan: () -> Unit,
    onImportFromUri: (Uri) -> Unit,
    onSetModelPath: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (scanResults.isNotEmpty()) {
            scanResults.forEach { result ->
                TextButton(
                    onClick = {
                        if (result.isDirectory) {
                            onSetModelPath(result.file.absolutePath)
                        } else {
                            onImportFromUri(Uri.fromFile(result.file))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            result.file.name + if (result.isDirectory) " (已解压)" else " (ZIP)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            if (result.isDirectory) {
                                val size = result.file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                                "${"%.0f".format(size / 1_000_000.0)} MB · ${result.location}"
                            } else {
                                "${"%.0f".format(result.file.length() / 1_000_000.0)} MB · ${result.location}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        } else if (scanned && scanResults.isEmpty()) {
            Text(
                "未在常见下载目录中找到Vosk模型。请确认已下载完成，或点击「从ZIP导入」手动选择。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun CloudLinkItem(name: String, url: String, code: String?, clipboard: ClipboardManager) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(
                onClick = {
                    val textToCopy = if (code != null) "$url $code" else url
                    clipboard.setPrimaryClip(ClipData.newPlainText(name, textToCopy))
                }
            ) {
                Text("复制链接")
            }
        }
        Text(url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        if (code != null) {
            Text(code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun TimeOffsetStepper(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    step: Int = 1,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Surface(
                onClick = {
                    val current = value.toIntOrNull() ?: 0
                    onValueChange(maxOf(0, current - step).toString())
                },
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text("−", style = MaterialTheme.typography.bodyLarge)
                }
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(textAlign = TextAlign.Center)
            )
            Surface(
                onClick = {
                    val current = value.toIntOrNull() ?: 0
                    onValueChange((current + step).toString())
                },
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text("+", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun IconButtonWithLabel(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.outline,
        shadowElevation = 2.dp,
        tonalElevation = 1.dp
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun OnboardingOverlay(onDismiss: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { 4 })
    val titleColor = Color(0xFF00AEEC)
    val bgColor = MaterialTheme.colorScheme.background

    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val origColor = window?.statusBarColor
        window?.statusBarColor = bgColor.toArgb()
        onDispose {
            if (origColor != null) window?.statusBarColor = origColor
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = bgColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 32.dp)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) { page ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (page) {
                        0 -> {
                            Text(
                                "欢迎来到语镜",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "一款为近景纸牌魔术量身打造的预言辅助工具",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        1 -> {
                            Text(
                                "核心效果",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "语音识别到牌面后，自动将对应的实拍照片存入相册。观众翻看相册时会惊奇地发现，这张牌您似乎早已预见！",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        2 -> {
                            Text(
                                "配置步骤",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Column(modifier = Modifier.fillMaxWidth()) {
                                val steps = listOf(
                                    "步骤一：授予麦克风权限",
                                    "步骤二：下载语音识别模型（1.3G）并导入",
                                    "步骤三：将52张牌面照片导入默认目录",
                                    "步骤四：按需调整识别模式和时间提前等参数"
                                )
                                steps.forEachIndexed { i, step ->
                                    Text(
                                        step,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (i < steps.lastIndex) Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            ModelInfoHint()
                        }
                        3 -> {
                            Text(
                                "准备就绪！",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "随时可在设置界面重新查看本指引",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                repeat(4) { i ->
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                if (pagerState.currentPage == i) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = androidx.compose.foundation.shape.CircleShape
                            )
                    )
                    if (i < 3) Spacer(modifier = Modifier.width(6.dp))
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(if (pagerState.currentPage < 3) "跳过" else "开始使用")
                }
            }
        }
    }
}

@Composable
fun ModelInfoHint() {
    var showInfo by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("语音识别模型", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.width(4.dp))
        Surface(
            onClick = { showInfo = true },
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(20.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Text("?", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (showInfo) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("语音识别模型说明") },
            text = {
                Text(
                    "本应用自带小模型可供初步体验，为保证表演成功率建议下载大模型。若在线下载速度较慢可以使用网盘下载（若无会员123网盘速度最快），接着根据指引选中下载的压缩包即可自动导入。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) { Text("知道了") }
            }
        )
    }
}

@Composable
fun GuideEntry(onClick: () -> Unit) {
    Text(
        text = "用户指引",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp)
    )
}

@Composable
fun AboutFooter() {
    var showDialog by remember { mutableStateOf(false) }

    Text(
        text = "关于语镜",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(vertical = 8.dp)
    )

    if (showDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("关于语镜") },
            text = {
                Column {
                    Text("版本：1.1.0.alpha", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("更新日志", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    val changelog = listOf(
                        "触发震动提醒，支持时长和强度调节",
                        "用户指引，首次启动自动展示",
                        "图标式牌面管理按钮",
                        "模型加载防闪退优化",
                        "界面视觉与交互优化"
                    )
                    changelog.forEach { item ->
                        Text("· $item", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        buildAnnotatedString {
                            append("作者 B站：")
                            withStyle(SpanStyle(color = Color(0xFFFB7299))) {
                                append("树懒先生-季铵碱")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "感谢每一位内测用户的信任与反馈，你们让语镜变得更好。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("确定")
                }
            }
        )
    }
}
