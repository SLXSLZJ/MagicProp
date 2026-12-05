package com.magicprop.stt

import android.content.Context
import android.util.Log
import com.magicprop.repository.CardMapping
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import javax.inject.Inject
import javax.inject.Singleton

data class RecognitionState(
    val status: RecognitionStatus = RecognitionStatus.IDLE,
    val lastRecognizedText: String = "",
    val matchedCard: CardMapping.CardKey? = null,
    val errorMessage: String? = null
)

enum class RecognitionStatus {
    IDLE,
    LOADING_MODEL,
    LISTENING,
    PARTIAL_MATCH,
    TRIGGERED,
    ERROR
}

enum class RecognitionMode {
    DOUBLE,
    SINGLE
}

enum class ModelState {
    IDLE, DOWNLOADING, VERIFYING, EXTRACTING, READY, FAILED
}

data class VoiceStateMachine(
    val lastCard: String? = null,
    val lastTimestamp: Long = 0L,
    val intervalMs: Long = 10000L,
    val mode: RecognitionMode = RecognitionMode.DOUBLE
) {
    fun process(cardKey: CardMapping.CardKey): Pair<VoiceStateMachine, Boolean> {
        val now = System.currentTimeMillis()
        val cardName = cardKey.fileName
        if (mode == RecognitionMode.SINGLE) {
            return Pair(VoiceStateMachine(null, 0L, intervalMs, mode), true)
        }
        if (cardName == lastCard && (now - lastTimestamp) <= intervalMs) {
            return Pair(VoiceStateMachine(null, 0L, intervalMs, mode), true)
        }
        return Pair(VoiceStateMachine(cardName, now, intervalMs, mode), false)
    }
}

@Singleton
class VoskRecognizer @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val memoryGuard: MemoryGuard
) {
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var stateMachine = VoiceStateMachine()
    private var vadState = VoiceActivityDetector.VadState()
    private var grammarApplied = false

    private val _matchIntervalMs = MutableStateFlow(10000L)
    val matchIntervalMs: StateFlow<Long> = _matchIntervalMs.asStateFlow()

    private val _recognitionMode = MutableStateFlow(RecognitionMode.DOUBLE)
    val recognitionMode: StateFlow<RecognitionMode> = _recognitionMode.asStateFlow()

    private val _modelState = MutableStateFlow(ModelState.IDLE)
    val modelState: StateFlow<ModelState> = _modelState.asStateFlow()

    fun setMatchIntervalMs(ms: Long) {
        _matchIntervalMs.value = ms.coerceIn(500L, 30000L)
        stateMachine = stateMachine.copy(intervalMs = _matchIntervalMs.value)
    }

    fun setRecognitionMode(mode: RecognitionMode) {
        _recognitionMode.value = mode
        stateMachine = stateMachine.copy(mode = mode)
    }

    private val _recognitionState = MutableStateFlow(RecognitionState())
    val recognitionState: StateFlow<RecognitionState> = _recognitionState.asStateFlow()

    private val _modelPath = MutableStateFlow("")
    val modelPath: StateFlow<String> = _modelPath.asStateFlow()

    fun setModelPath(path: String) {
        _modelPath.value = path
    }

    fun extractBundledSmallModel(): String? {
        val externalDir = context.getExternalFilesDir(null)
        if (externalDir == null) {
            Log.e(TAG, "getExternalFilesDir returned null, trying internal")
            val internalDir = File(context.filesDir, "vosk-model-small")
            val marker = File(internalDir, ".extracted")
            if (marker.exists() && ModelVerifier.verifyModelStructure(internalDir)) {
                return internalDir.absolutePath
            }
            return try {
                internalDir.mkdirs()
                extractAssetDir("vosk-model-small", internalDir)
                if (!ModelVerifier.verifyModelStructure(internalDir)) {
                    Log.e(TAG, "Extracted small model structure invalid (internal)")
                    internalDir.deleteRecursively()
                    return null
                }
                marker.createNewFile()
                Log.d(TAG, "Bundled small model extracted (internal): ${internalDir.absolutePath}")
                internalDir.absolutePath
            } catch (e: Exception) {
                Log.e(TAG, "Failed to extract bundled small model (internal)", e)
                internalDir.deleteRecursively()
                null
            }
        }

        val targetDir = File(externalDir, "vosk-model-small")
        val marker = File(targetDir, ".extracted")
        if (marker.exists() && ModelVerifier.verifyModelStructure(targetDir)) {
            Log.d(TAG, "Bundled small model already extracted at ${targetDir.absolutePath}")
            return targetDir.absolutePath
        }

        return try {
            targetDir.mkdirs()
            extractAssetDir("vosk-model-small", targetDir)
            if (!ModelVerifier.verifyModelStructure(targetDir)) {
                Log.e(TAG, "Extracted small model structure invalid")
                targetDir.deleteRecursively()
                return null
            }
            marker.createNewFile()
            Log.d(TAG, "Bundled small model extracted: ${targetDir.absolutePath}")
            targetDir.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract bundled small model", e)
            targetDir.deleteRecursively()
            null
        }
    }

    private fun extractAssetDir(assetPath: String, targetDir: File) {
        val list = context.assets.list(assetPath) ?: return
        for (name in list) {
            val subAssetPath = "$assetPath/$name"
            val subFiles = context.assets.list(subAssetPath)
            if (subFiles != null && subFiles.isNotEmpty()) {
                val subDir = File(targetDir, name)
                subDir.mkdirs()
                extractAssetDir(subAssetPath, subDir)
            } else {
                val outFile = File(targetDir, name)
                context.assets.open(subAssetPath).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }

    fun loadModel(): Boolean {
        val path = _modelPath.value
        if (path.isEmpty()) {
            Log.e(TAG, "Model path is empty")
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "未设置Vosk模型路径，请在配置中填写"
            )
            _modelState.value = ModelState.FAILED
            return false
        }

        val modelDir = File(path)
        if (!modelDir.exists() || !modelDir.isDirectory) {
            Log.e(TAG, "Model directory not found: $path")
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "模型目录不存在: $path"
            )
            _modelState.value = ModelState.FAILED
            return false
        }

        if (!ModelVerifier.verifyModelStructure(modelDir)) {
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "模型文件不完整"
            )
            _modelState.value = ModelState.FAILED
            return false
        }

        // Estimate model size to choose appropriate memory threshold
        val modelSizeMb = estimateModelSizeMb(modelDir)
        val minRamMb = if (modelSizeMb < 200) MemoryGuard.SMALL_MODEL_MIN_RAM_MB else MemoryGuard.LARGE_MODEL_MIN_RAM_MB
        val memCheck = memoryGuard.checkAvailableMemory(minRamMb)
        if (!memCheck.isSufficient) {
            Log.w(TAG, "Low memory: ${memCheck.availableMb}MB. ${memCheck.warning}")
            memoryGuard.cleanCacheDir()
            memoryGuard.suggestGc()
            val recheck = memoryGuard.checkAvailableMemory()
            if (!recheck.isSufficient) {
                _recognitionState.value = RecognitionState(
                    status = RecognitionStatus.ERROR,
                    errorMessage = recheck.warning ?: "设备内存不足，无法加载模型"
                )
                _modelState.value = ModelState.FAILED
                return false
            }
        }

        return try {
            // Release any previously loaded model to prevent native memory leak
            if (model != null || recognizer != null) {
                Log.d(TAG, "Releasing previous model before loading new one")
                try { recognizer?.close() } catch (_: Exception) {}
                try { model?.close() } catch (_: Exception) {}
                recognizer = null
                model = null
                memoryGuard.suggestGc()
            }

            _recognitionState.value = RecognitionState(status = RecognitionStatus.LOADING_MODEL)
            Log.d(TAG, "Loading Vosk model from: $path")
            model = Model(path)
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

            try {
                val grammar = CardGrammarGenerator.generateVoskGrammar()
                recognizer?.setGrammar(grammar)
                grammarApplied = true
                Log.d(TAG, "Applied card-name grammar constraint (${grammar.length} chars)")
            } catch (e: Exception) {
                grammarApplied = false
                Log.w(TAG, "Grammar constraint not supported, using free-form recognition", e)
            }

            stateMachine = VoiceStateMachine(intervalMs = _matchIntervalMs.value, mode = _recognitionMode.value)
            vadState = VoiceActivityDetector.VadState()
            _recognitionState.value = RecognitionState(status = RecognitionStatus.LISTENING)
            _modelState.value = ModelState.READY
            Log.d(TAG, "Vosk model loaded successfully (grammar=$grammarApplied)")
            true
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "OOM while loading model", e)
            memoryGuard.cleanCacheDir()
            try { recognizer?.close() } catch (_: Exception) {}
            try { model?.close() } catch (_: Exception) {}
            recognizer = null
            model = null
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "内存不足，模型加载失败。请关闭其他应用后重试"
            )
            _modelState.value = ModelState.FAILED
            false
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Vosk native library load failed", e)
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "Vosk原生库加载失败: ${e.message}"
            )
            _modelState.value = ModelState.FAILED
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load Vosk model", e)
            _recognitionState.value = RecognitionState(
                status = RecognitionStatus.ERROR,
                errorMessage = "模型加载失败: ${e.message}"
            )
            _modelState.value = ModelState.FAILED
            false
        }
    }

    fun processAudioData(audioData: ShortArray, offset: Int, length: Int) {
        val rec = recognizer ?: return

        vadState = VoiceActivityDetector.processFrame(vadState, audioData, offset, length)

        if (!vadState.isActive) {
            rec.acceptWaveForm(audioData, length)
            return
        }

        try {
            val accepted = rec.acceptWaveForm(audioData, length)

            if (accepted) {
                val resultJson = rec.result
                Log.d(TAG, "Raw result JSON: $resultJson")
                val text = JSONObject(resultJson).optString("text", "").trim()
                if (text.isNotEmpty()) {
                    processRecognizedText(text)
                }
                if (grammarApplied) {
                    rec.reset()
                }
            } else {
                val partialJson = rec.partialResult
                val partialText = JSONObject(partialJson).optString("partial", "").trim()
                if (partialText.isNotEmpty()) {
                    _recognitionState.value = _recognitionState.value.copy(
                        lastRecognizedText = partialText,
                        status = RecognitionStatus.LISTENING
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing audio data", e)
        }
    }

    private var pendingSuitText: String? = null
    private var pendingSuitTimestamp: Long = 0L

    private fun processRecognizedText(text: String) {
        Log.d(TAG, "Recognized text: \"$text\"")

        var combinedText = text

        val now = System.currentTimeMillis()
        val pending = pendingSuitText
        if (pending != null && (now - pendingSuitTimestamp) <= 15000L) {
            val tryCombine = "$pending$text"
            val combineParsed = CardMapping.parseCardFromText(tryCombine)
            if (combineParsed != null) {
                Log.d(TAG, "Combined pending \"$pending\" + \"$text\" -> ${combineParsed.fileName}")
                combinedText = tryCombine
                pendingSuitText = null
            }
        }

        val cardKey = CardMapping.parseCardFromText(combinedText)
        Log.d(TAG, "Parsed cardKey: ${cardKey?.fileName ?: "null"}")

        if (cardKey == null) {
            val isSuitOnly = CardMapping.SUIT_MAP.keys.any { combinedText.startsWith(it) } &&
                CardMapping.RANK_MAP[combinedText.replace("\\s+".toRegex(), "").removePrefix(
                    CardMapping.SUIT_MAP.keys.first { combinedText.startsWith(it) }
                )] == null

            if (isSuitOnly) {
                pendingSuitText = combinedText
                pendingSuitTimestamp = now
                Log.d(TAG, "Saved partial suit: \"$combinedText\", waiting for rank")
            }

            _recognitionState.value = _recognitionState.value.copy(
                lastRecognizedText = combinedText,
                matchedCard = null,
                status = RecognitionStatus.LISTENING
            )
            return
        }

        pendingSuitText = null

        val (newState, triggered) = stateMachine.process(cardKey)
        stateMachine = newState

        if (triggered) {
            _recognitionState.value = _recognitionState.value.copy(
                lastRecognizedText = text,
                matchedCard = cardKey,
                status = RecognitionStatus.TRIGGERED
            )
            Log.d(TAG, "TRIGGERED! Card: ${cardKey.fileName}")
        } else {
            _recognitionState.value = _recognitionState.value.copy(
                lastRecognizedText = text,
                matchedCard = cardKey,
                status = RecognitionStatus.PARTIAL_MATCH
            )
            Log.d(TAG, "First match: ${cardKey.fileName}, waiting for repeat")
        }
    }

    fun resetTrigger() {
        if (_recognitionState.value.status == RecognitionStatus.TRIGGERED) {
            _recognitionState.value = _recognitionState.value.copy(
                status = RecognitionStatus.LISTENING,
                matchedCard = null
            )
        }
    }

    fun release() {
        try {
            recognizer?.close()
            model?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing Vosk resources", e)
        }
        pendingSuitText = null
        recognizer = null
        model = null
        stateMachine = VoiceStateMachine()
        vadState = VoiceActivityDetector.VadState()
        grammarApplied = false
        _recognitionState.value = RecognitionState(status = RecognitionStatus.IDLE)
        _modelState.value = ModelState.IDLE
    }

    companion object {
        private const val TAG = "VoskRecognizer"
        const val SAMPLE_RATE = 16000
    }

    private fun estimateModelSizeMb(modelDir: File): Long {
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(modelDir)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            dir.listFiles()?.forEach { f ->
                if (f.isFile) total += f.length()
                else if (f.isDirectory) stack.add(f)
            }
        }
        return total / (1024 * 1024)
    }
}
