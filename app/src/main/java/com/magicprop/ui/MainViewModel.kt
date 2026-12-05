package com.magicprop.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import java.io.File
import androidx.lifecycle.viewModelScope
import com.magicprop.repository.CardMapping
import com.magicprop.repository.CardRepository
import com.magicprop.repository.CsvExporter
import com.magicprop.service.VoskForegroundService
import com.magicprop.stt.DownloadState
import com.magicprop.stt.MemoryGuard
import com.magicprop.stt.ModelDownloader
import com.magicprop.stt.ModelState
import com.magicprop.stt.RecognitionMode
import com.magicprop.ui.theme.ThemeMode
import com.magicprop.stt.RecognitionStatus
import com.magicprop.stt.VoskRecognizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val KEY_MODEL_PATH = "vosk_model_path"
private const val KEY_CARDS_PATH = "cards_dir_path"
private const val KEY_INTERVAL_SEC = "match_interval_sec"
private const val KEY_SINGLE_MODE = "single_mode"
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_FAKE_TIME_OFFSET_MIN = "fake_time_offset_min"
private const val KEY_FAKE_TIME_OFFSET_DAY = "fake_time_offset_day"
private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
private const val KEY_VIBRATION_DURATION_SEC = "vibration_duration_sec"
private const val KEY_VIBRATION_INTENSITY = "vibration_intensity"

data class UiState(
    val isServiceRunning: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val voskModelPath: String = "",
    val cardsDirPath: String = "",
    val recognitionText: String = "",
    val recognitionStatus: RecognitionStatus = RecognitionStatus.IDLE,
    val matchedCard: CardMapping.CardKey? = null,
    val lastTriggerMessage: String = "",
    val scanSummary: String = "",
    val renameSummary: String = "",
    val exportMessage: String = "",
    val isLoading: Boolean = false,
    val matchIntervalSec: String = "10",
    val isSingleMode: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val fakeTimeOffsetMin: String = "30",
    val fakeTimeOffsetDay: String = "0",
    val modelState: ModelState = ModelState.IDLE,
    val downloadState: DownloadState = DownloadState.IDLE,
    val downloadPercent: Int = 0,
    val downloadSpeedText: String = "",
    val downloadMessage: String = "",
    val memoryWarning: String? = null,
    val cardsReady: Boolean = false,
    val vibrationEnabled: Boolean = false,
    val vibrationDurationSec: String = "0.5",
    val vibrationIntensity: String = "80"
)

@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val voskRecognizer: VoskRecognizer,
    private val cardRepository: CardRepository,
    private val csvExporter: CsvExporter,
    private val modelDownloader: ModelDownloader,
    private val memoryGuard: MemoryGuard
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("magicprop_settings", 0)

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)

    init {
        cardRepository.extractBundledCardsIfNeeded()
        extractBundledModelIfNeeded()
        restoreSettings()
        checkMemory()

        viewModelScope.launch {
            val result = cardRepository.scanCardsDirectory()
            _uiState.value = _uiState.value.copy(cardsReady = result.missingCards.isEmpty())
        }

        viewModelScope.launch {
            var lastTriggered = false
            combine(
                voskRecognizer.recognitionState,
                cardRepository.lastTriggerResult,
                cardRepository.cardsDirectory,
                _isServiceRunning
            ) { recognitionState, triggerResult, cardsDir, isRunning ->
                val actualRunning = isRunning && recognitionState.status != RecognitionStatus.IDLE
                val effectiveStatus = if (!isRunning) RecognitionStatus.IDLE else recognitionState.status
                val justTriggered = effectiveStatus == RecognitionStatus.TRIGGERED && !lastTriggered
                if (effectiveStatus != RecognitionStatus.TRIGGERED) lastTriggered = false
                else if (justTriggered) lastTriggered = true
                if (justTriggered && prefs.getBoolean(KEY_VIBRATION_ENABLED, false)) {
                    triggerVibrationFromSettings()
                }
                _uiState.value.copy(
                    recognitionText = if (!isRunning) "" else recognitionState.lastRecognizedText,
                    recognitionStatus = effectiveStatus,
                    matchedCard = if (!isRunning) null else recognitionState.matchedCard,
                    lastTriggerMessage = triggerResult?.message
                        ?: recognitionState.errorMessage
                        ?: "",
                    cardsDirPath = cardsDir,
                    isServiceRunning = actualRunning
                )
            }.collect { _uiState.value = it }
        }

        viewModelScope.launch {
            voskRecognizer.modelState.collect { state ->
                _uiState.value = _uiState.value.copy(modelState = state)
            }
        }

        viewModelScope.launch {
            modelDownloader.progress.collect { progress ->
                val speedText = if (progress.speedBytesPerSec > 0) {
                    "${progress.speedBytesPerSec / 1024} KB/s"
                } else ""
                val message = when (progress.state) {
                    DownloadState.CONNECTING -> "连接中…"
                    DownloadState.DOWNLOADING -> "下载中 ${progress.percent}%"
                    DownloadState.VERIFYING -> "校验完整性…"
                    DownloadState.EXTRACTING -> "解压中 ${progress.percent}%…"
                    DownloadState.COMPLETED -> {
                        val path = modelDownloader.getResolvedModelPath(MODEL_NAME).absolutePath
                        setVoskModelPath(path)
                        "模型就绪"
                    }
                    DownloadState.FAILED -> progress.errorMessage ?: "下载失败"
                    DownloadState.CANCELLED -> "已取消"
                    else -> ""
                }
                _uiState.value = _uiState.value.copy(
                    downloadState = progress.state,
                    downloadPercent = progress.percent,
                    downloadSpeedText = speedText,
                    downloadMessage = message
                )
            }
        }
    }

    private fun checkMemory() {
        val result = memoryGuard.checkAvailableMemory()
        if (!result.isSufficient) {
            _uiState.value = _uiState.value.copy(memoryWarning = result.warning)
        }
    }

    private fun restoreSettings() {
        val modelPath = prefs.getString(KEY_MODEL_PATH, "") ?: ""
        val cardsPath = prefs.getString(KEY_CARDS_PATH, "") ?: ""
        val intervalSec = prefs.getString(KEY_INTERVAL_SEC, "10") ?: "10"
        val singleMode = prefs.getBoolean(KEY_SINGLE_MODE, false)

        if (modelPath.isNotEmpty()) {
            voskRecognizer.setModelPath(modelPath)
            _uiState.value = _uiState.value.copy(voskModelPath = modelPath)
        }
        if (cardsPath.isNotEmpty()) {
            cardRepository.setCardsDirectory(cardsPath)
            _uiState.value = _uiState.value.copy(cardsDirPath = cardsPath)
        } else {
            val defaultDir = cardRepository.getDefaultCardsDir().absolutePath
            cardRepository.setCardsDirectory(defaultDir)
            _uiState.value = _uiState.value.copy(cardsDirPath = defaultDir)
        }
        _uiState.value = _uiState.value.copy(
            matchIntervalSec = intervalSec,
            isSingleMode = singleMode
        )
        val sec = intervalSec.toFloatOrNull()
        if (sec != null) {
            voskRecognizer.setMatchIntervalMs((sec * 1000).toLong())
        }
        voskRecognizer.setRecognitionMode(
            if (singleMode) RecognitionMode.SINGLE else RecognitionMode.DOUBLE
        )

        val themeModeStr = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        val themeMode = try { ThemeMode.valueOf(themeModeStr) } catch (_: Exception) { ThemeMode.SYSTEM }
        _uiState.value = _uiState.value.copy(themeMode = themeMode)

        val fakeOffsetMin = prefs.getString(KEY_FAKE_TIME_OFFSET_MIN, "30") ?: "30"
        val fakeOffsetDay = prefs.getString(KEY_FAKE_TIME_OFFSET_DAY, "0") ?: "0"
        _uiState.value = _uiState.value.copy(fakeTimeOffsetMin = fakeOffsetMin, fakeTimeOffsetDay = fakeOffsetDay)

        val vibEnabled = prefs.getBoolean(KEY_VIBRATION_ENABLED, false)
        val vibDuration = prefs.getString(KEY_VIBRATION_DURATION_SEC, "0.5") ?: "0.5"
        val vibIntensity = prefs.getString(KEY_VIBRATION_INTENSITY, "80") ?: "80"
        _uiState.value = _uiState.value.copy(
            vibrationEnabled = vibEnabled,
            vibrationDurationSec = vibDuration,
            vibrationIntensity = vibIntensity
        )
    }

    private fun saveSetting(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    private fun saveSetting(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun updateAudioPermission(granted: Boolean) {
        _uiState.value = _uiState.value.copy(hasAudioPermission = granted)
    }

    fun setVoskModelPath(path: String) {
        voskRecognizer.setModelPath(path)
        _uiState.value = _uiState.value.copy(voskModelPath = path)
        saveSetting(KEY_MODEL_PATH, path)
    }

    fun setCardsDirPath(path: String) {
        cardRepository.setCardsDirectory(path)
        _uiState.value = _uiState.value.copy(cardsDirPath = path)
        saveSetting(KEY_CARDS_PATH, path)
    }

    fun setCardsDirFromSafUri(uri: Uri) {
        cardRepository.setCardsDirectoryFromSafUri(uri)
        _uiState.value = _uiState.value.copy(cardsDirPath = uri.toString())
        saveSetting(KEY_CARDS_PATH, uri.toString())
    }

    fun useDefaultCardsDir() {
        val dir = cardRepository.getDefaultCardsDir()
        cardRepository.setCardsDirectory(dir.absolutePath)
        _uiState.value = _uiState.value.copy(cardsDirPath = dir.absolutePath)
        saveSetting(KEY_CARDS_PATH, dir.absolutePath)
    }

    fun useDefaultModelPath() {
        val candidates = listOf(
            modelDownloader.getResolvedModelPath(MODEL_NAME).absolutePath,
            "/sdcard/Download/vosk-model",
            "/sdcard/Download/vosk-model-cn-0.22",
            "/sdcard/Download/vosk-model-cn",
            "/sdcard/Download/vosk-model-small-cn-0.22"
        )
        val path = candidates.firstOrNull { File(it).exists() && File(it).isDirectory }
            ?: modelDownloader.getResolvedModelPath(MODEL_NAME).absolutePath
        voskRecognizer.setModelPath(path)
        _uiState.value = _uiState.value.copy(voskModelPath = path)
        saveSetting(KEY_MODEL_PATH, path)
    }

    fun useDefaultCardsDirPath() {
        val path = "/sdcard/Android/data/com.magicprop/files/cards"
        cardRepository.setCardsDirectory(path)
        _uiState.value = _uiState.value.copy(cardsDirPath = path)
        saveSetting(KEY_CARDS_PATH, path)
    }

    fun startService() {
        val modelPath = voskRecognizer.modelPath.value
        if (modelPath.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                lastTriggerMessage = "请先在配置中填写Vosk模型路径"
            )
            return
        }
        val app = getApplication<Application>()
        val intent = Intent(app, VoskForegroundService::class.java).apply {
            action = VoskForegroundService.ACTION_START
        }
        app.startForegroundService(intent)
        _isServiceRunning.value = true
    }

    fun stopService() {
        val app = getApplication<Application>()
        val intent = Intent(app, VoskForegroundService::class.java).apply {
            action = VoskForegroundService.ACTION_STOP
        }
        app.startService(intent)
        _isServiceRunning.value = false
    }

    fun setMatchIntervalSec(secStr: String) {
        _uiState.value = _uiState.value.copy(matchIntervalSec = secStr)
        val sec = secStr.toFloatOrNull()
        if (sec != null) {
            voskRecognizer.setMatchIntervalMs((sec * 1000).toLong())
        }
        saveSetting(KEY_INTERVAL_SEC, secStr)
    }

    fun setSingleMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(isSingleMode = enabled)
        voskRecognizer.setRecognitionMode(
            if (enabled) RecognitionMode.SINGLE else RecognitionMode.DOUBLE
        )
        saveSetting(KEY_SINGLE_MODE, enabled)
    }
    fun scanCards() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val result = cardRepository.scanCardsDirectory()
            val summary = buildString {
                append("共 ${result.totalFiles} 张图片\n")
                append("标准命名: ${result.standardFiles.size}\n")
                append("非标准命名: ${result.nonStandardFiles.size}\n")
                if (result.missingCards.isNotEmpty()) {
                    append("缺失牌面: ${result.missingCards.size} 张\n")
                    result.missingCards.take(5).forEach { append("  - $it\n") }
                    if (result.missingCards.size > 5) append("  ...等${result.missingCards.size}张\n")
                }
                if (result.duplicateCards.isNotEmpty()) {
                    append("重复牌面: ${result.duplicateCards.entries.joinToString { "${it.key}(${it.value}张)" }}\n")
                }
            }
            _uiState.value = _uiState.value.copy(
                scanSummary = summary,
                isLoading = false,
                cardsReady = result.missingCards.isEmpty()
            )
        }
    }

    fun renameAll() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val result = cardRepository.renameToStandard()
            val scanResult = cardRepository.scanCardsDirectory()
            val summary = buildString {
                append("重命名完成\n")
                append("成功: ${result.renamed.size}\n")
                append("失败: ${result.failed.size}\n")
                append("跳过(已标准): ${result.skipped.size}\n")
                if (result.renamed.isNotEmpty()) {
                    append("\n重命名详情:\n")
                    result.renamed.take(10).forEach { (old, new) ->
                        append("  $old → $new\n")
                    }
                    if (result.renamed.size > 10) append("  ...等${result.renamed.size}项\n")
                }
                if (result.failed.isNotEmpty()) {
                    append("\n失败详情:\n")
                    result.failed.take(5).forEach { (name, reason) ->
                        append("  $name: $reason\n")
                    }
                }
            }
            _uiState.value = _uiState.value.copy(
                renameSummary = summary,
                isLoading = false,
                cardsReady = scanResult.missingCards.isEmpty()
            )
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _uiState.value = _uiState.value.copy(themeMode = mode)
        saveSetting(KEY_THEME_MODE, mode.name)
    }

    fun setFakeTimeOffsetMin(minStr: String) {
        _uiState.value = _uiState.value.copy(fakeTimeOffsetMin = minStr)
        saveSetting(KEY_FAKE_TIME_OFFSET_MIN, minStr)
    }

    fun setFakeTimeOffsetDay(dayStr: String) {
        _uiState.value = _uiState.value.copy(fakeTimeOffsetDay = dayStr)
        saveSetting(KEY_FAKE_TIME_OFFSET_DAY, dayStr)
    }

    fun setVibrationEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(vibrationEnabled = enabled)
        prefs.edit().putBoolean(KEY_VIBRATION_ENABLED, enabled).apply()
    }

    fun setVibrationDurationSec(secStr: String) {
        _uiState.value = _uiState.value.copy(vibrationDurationSec = secStr)
        saveSetting(KEY_VIBRATION_DURATION_SEC, secStr)
    }

    fun setVibrationIntensity(intensityStr: String) {
        _uiState.value = _uiState.value.copy(vibrationIntensity = intensityStr)
        saveSetting(KEY_VIBRATION_INTENSITY, intensityStr)
    }

    private fun triggerVibrationFromSettings() {
        val durationSec = _uiState.value.vibrationDurationSec.toFloatOrNull() ?: 0.5f
        val intensityPct = _uiState.value.vibrationIntensity.toIntOrNull() ?: 80
        val durationMs = (durationSec * 1000).toLong().coerceIn(50, 5000)

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getApplication<Application>().getSystemService(android.os.VibratorManager::class.java))?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getApplication<Application>().getSystemService(android.os.Vibrator::class.java)
        } ?: return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitude = if (vibrator.hasAmplitudeControl()) {
                    (intensityPct * 255 / 100).coerceIn(1, 255)
                } else android.os.VibrationEffect.DEFAULT_AMPLITUDE
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {}
    }

    fun testVibration() {
        val durationSec = _uiState.value.vibrationDurationSec.toFloatOrNull() ?: 0.5f
        val intensityPct = _uiState.value.vibrationIntensity.toIntOrNull() ?: 80
        val durationMs = (durationSec * 1000).toLong().coerceIn(50, 5000)

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getApplication<Application>().getSystemService(android.os.VibratorManager::class.java))?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getApplication<Application>().getSystemService(android.os.Vibrator::class.java)
        } ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val amplitude = (intensityPct * 255 / 100).coerceIn(1, 255)
            try {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(durationMs, amplitude))
            } catch (_: IllegalArgumentException) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(durationMs, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(durationMs)
        }
    }

    fun previewVibration(intensityPct: Int) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getApplication<Application>().getSystemService(android.os.VibratorManager::class.java))?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getApplication<Application>().getSystemService(android.os.Vibrator::class.java)
        } ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val amplitude = (intensityPct * 255 / 100).coerceIn(1, 255)
            try {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(100, amplitude))
            } catch (_: IllegalArgumentException) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(100, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(100)
        }
    }

    private companion object {
        const val MODEL_NAME = "vosk-model"
        const val HF_REPO = "ccuao/vosk-model-cn-0.22"
        const val ZIP_URL = "https://alphacephei.com/vosk/models/vosk-model-cn-0.22.zip"
    }

    private fun extractBundledModelIfNeeded() {
        val savedPath = prefs.getString(KEY_MODEL_PATH, "") ?: ""
        if (savedPath.isNotEmpty() && File(savedPath).exists()) return

        viewModelScope.launch {
            val smallModelPath = withContext(Dispatchers.IO) {
                voskRecognizer.extractBundledSmallModel()
            }
            if (smallModelPath != null) {
                voskRecognizer.setModelPath(smallModelPath)
                _uiState.value = _uiState.value.copy(voskModelPath = smallModelPath)
                saveSetting(KEY_MODEL_PATH, smallModelPath)
            }
        }
    }

    fun startModelDownload() {
        val targetDir = modelDownloader.getResolvedModelPath(MODEL_NAME)
        if (targetDir.exists() && com.magicprop.stt.ModelVerifier.verifyModelStructure(targetDir)) {
            setVoskModelPath(targetDir.absolutePath)
            return
        }
        viewModelScope.launch {
            val hfResult = modelDownloader.downloadFromHuggingFace(HF_REPO, MODEL_NAME)
            if (hfResult == null && modelDownloader.progress.replayCache.lastOrNull()?.state != DownloadState.CANCELLED) {
                modelDownloader.downloadWithResume(ZIP_URL, MODEL_NAME)
            }
        }
    }

    fun importModelFromZip(uri: Uri) {
        viewModelScope.launch {
            // Validate file extension since we use */* MIME filter
            val fileName = uri.lastPathSegment?.substringAfterLast("/")
                ?: uri.path?.substringAfterLast("/")
                ?: ""
            if (!fileName.lowercase().endsWith(".zip")) {
                _uiState.value = _uiState.value.copy(
                    downloadMessage = "请选择 .zip 格式的文件"
                )
                return@launch
            }
            val result = modelDownloader.importFromZip(uri, MODEL_NAME)
            if (result != null) {
                setVoskModelPath(result.absolutePath)
            }
        }
    }

    fun cancelModelDownload() {
        modelDownloader.cancelDownload()
    }

    fun cleanModelAndRetry() {
        modelDownloader.deleteModel(MODEL_NAME)
        _uiState.value = _uiState.value.copy(
            downloadState = DownloadState.IDLE,
            downloadPercent = 0,
            downloadMessage = ""
        )
        startModelDownload()
    }

    fun exportMapping() {
        val entries = cardRepository.getMappingEntries()
        val result = csvExporter.exportMappingCsv(entries)
        _uiState.value = _uiState.value.copy(exportMessage = result.message)
    }
}
