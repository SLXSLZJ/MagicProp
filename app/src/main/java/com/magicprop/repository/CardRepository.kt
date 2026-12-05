package com.magicprop.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

data class CardScanResult(
    val totalFiles: Int,
    val standardFiles: List<String>,
    val nonStandardFiles: List<String>,
    val missingCards: Set<String>,
    val duplicateCards: Map<String, Int>
)

data class RenameResult(
    val renamed: List<Pair<String, String>>,
    val failed: List<Pair<String, String>>,
    val skipped: List<String>
)

class CardRepository(
    private val context: Context,
    private val mediaStoreWriter: MediaStoreWriter
) {
    private val _cardsDirectory = MutableStateFlow("")
    val cardsDirectory: StateFlow<String> = _cardsDirectory.asStateFlow()

    private var safTreeUri: Uri? = null

    private val _lastScanResult = MutableStateFlow<CardScanResult?>(null)
    val lastScanResult: StateFlow<CardScanResult?> = _lastScanResult.asStateFlow()

    private val _lastTriggerResult = MutableStateFlow<TriggerResult?>(null)
    val lastTriggerResult: StateFlow<TriggerResult?> = _lastTriggerResult.asStateFlow()

    fun setCardsDirectory(path: String) {
        _cardsDirectory.value = path
        safTreeUri = null
    }

    fun setCardsDirectoryFromSafUri(uri: Uri) {
        safTreeUri = uri
        _cardsDirectory.value = uri.toString()
    }

    fun getDefaultCardsDir(): File {
        return File(context.getExternalFilesDir(null), "cards").also { it.mkdirs() }
    }

    fun extractBundledCardsIfNeeded() {
        val cardsDir = getDefaultCardsDir()
        val marker = File(cardsDir, ".extracted")
        if (marker.exists()) return

        try {
            val assetList = context.assets.list("cards") ?: return
            for (name in assetList) {
                val outFile = File(cardsDir, name)
                if (outFile.exists()) continue
                context.assets.open("cards/$name").use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
            marker.createNewFile()
            Log.d(TAG, "Bundled cards extracted: ${assetList.size} files")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract bundled cards", e)
        }
    }

    private fun isUsingSaf(): Boolean = safTreeUri != null

    private fun resolveDir(): File? {
        val dirPath = _cardsDirectory.value
        if (dirPath.isEmpty()) {
            return getDefaultCardsDir().also {
                _cardsDirectory.value = it.absolutePath
            }
        }
        val dir = File(dirPath)
        return if (dir.exists() && dir.isDirectory) dir else null
    }

    suspend fun scanCardsDirectory(): CardScanResult = withContext(Dispatchers.IO) {
        if (isUsingSaf()) {
            scanWithSaf()
        } else {
            scanWithFile()
        }
    }

    private fun scanWithFile(): CardScanResult {
        val dir = resolveDir()
        if (dir == null) {
            val result = CardScanResult(0, emptyList(), emptyList(), CardMapping.ALL_STANDARD_NAMES, emptyMap())
            _lastScanResult.value = result
            return result
        }

        val imageFiles = dir.listFiles()?.filter { file ->
            file.isFile && file.name.lowercase().matches(IMAGE_REGEX)
        } ?: emptyList()

        return buildScanResultFromNames(imageFiles.map { it.name })
    }

    private fun scanWithSaf(): CardScanResult {
        val uri = safTreeUri ?: run {
            val result = CardScanResult(0, emptyList(), emptyList(), CardMapping.ALL_STANDARD_NAMES, emptyMap())
            _lastScanResult.value = result
            return result
        }

        val docDir = DocumentFile.fromTreeUri(context, uri) ?: run {
            val result = CardScanResult(0, emptyList(), emptyList(), CardMapping.ALL_STANDARD_NAMES, emptyMap())
            _lastScanResult.value = result
            return result
        }

        val fileNames = docDir.listFiles()
            .filter { it.isFile && it.name?.lowercase()?.matches(IMAGE_REGEX) == true }
            .mapNotNull { it.name }

        return buildScanResultFromNames(fileNames)
    }

    private fun buildScanResultFromNames(fileNames: List<String>): CardScanResult {
        val standardFiles = mutableListOf<String>()
        val nonStandardFiles = mutableListOf<String>()
        val foundCards = mutableMapOf<String, Int>()

        for (name in fileNames) {
            val nameWithoutExt = name.substringBeforeLast(".")
            if (CardMapping.ALL_STANDARD_NAMES.any { it.equals(nameWithoutExt, ignoreCase = true) }) {
                standardFiles.add(name)
                foundCards[nameWithoutExt] = (foundCards[nameWithoutExt] ?: 0) + 1
            } else {
                val guessed = CardMapping.guessCardFromFileName(name)
                if (guessed != null) {
                    foundCards[guessed.fileName] = (foundCards[guessed.fileName] ?: 0) + 1
                }
                nonStandardFiles.add(name)
            }
        }

        val missingCards = CardMapping.ALL_STANDARD_NAMES - foundCards.keys
        val duplicateCards = foundCards.filter { it.value > 1 }

        val result = CardScanResult(
            totalFiles = fileNames.size,
            standardFiles = standardFiles,
            nonStandardFiles = nonStandardFiles,
            missingCards = missingCards,
            duplicateCards = duplicateCards
        )
        _lastScanResult.value = result
        return result
    }

    suspend fun renameToStandard(): RenameResult = withContext(Dispatchers.IO) {
        if (isUsingSaf()) {
            renameWithSaf()
        } else {
            renameWithFile()
        }
    }

    private fun renameWithFile(): RenameResult {
        val dir = resolveDir() ?: return RenameResult(emptyList(), emptyList(), emptyList())

        val imageFiles = dir.listFiles()?.filter { file ->
            file.isFile && file.name.lowercase().matches(IMAGE_REGEX)
        } ?: emptyList()

        val renamed = mutableListOf<Pair<String, String>>()
        val failed = mutableListOf<Pair<String, String>>()
        val skipped = mutableListOf<String>()
        val usedNames = mutableSetOf<String>()

        for (file in imageFiles) {
            val nameWithoutExt = file.name.substringBeforeLast(".")
            if (CardMapping.ALL_STANDARD_NAMES.any { it.equals(nameWithoutExt, ignoreCase = true) }) {
                usedNames.add(nameWithoutExt)
                skipped.add(file.name)
                continue
            }

            val cardKey = CardMapping.guessCardFromFileName(file.name)
            if (cardKey == null) {
                failed.add(file.name to "无法识别牌面")
                continue
            }

            val ext = file.name.substringAfterLast(".", "jpg")
            val standardName = CardMapping.standardFileName(cardKey, ext)

            if (standardName.substringBeforeLast(".") in usedNames) {
                failed.add(file.name to "目标名称已存在: $standardName")
                continue
            }

            val newFile = File(dir, standardName)
            val success = file.renameTo(newFile)
            if (success) {
                usedNames.add(standardName.substringBeforeLast("."))
                renamed.add(file.name to standardName)
            } else {
                failed.add(file.name to "重命名失败")
            }
        }

        return RenameResult(renamed, failed, skipped)
    }

    private fun renameWithSaf(): RenameResult {
        val uri = safTreeUri ?: return RenameResult(emptyList(), emptyList(), emptyList())
        val docDir = DocumentFile.fromTreeUri(context, uri)
            ?: return RenameResult(emptyList(), emptyList(), emptyList())

        val docFiles = docDir.listFiles().filter {
            it.isFile && it.name?.lowercase()?.matches(IMAGE_REGEX) == true
        }

        val renamed = mutableListOf<Pair<String, String>>()
        val failed = mutableListOf<Pair<String, String>>()
        val skipped = mutableListOf<String>()
        val usedNames = mutableSetOf<String>()

        for (doc in docFiles) {
            val name = doc.name ?: continue
            val nameWithoutExt = name.substringBeforeLast(".")

            if (CardMapping.ALL_STANDARD_NAMES.any { it.equals(nameWithoutExt, ignoreCase = true) }) {
                usedNames.add(nameWithoutExt)
                skipped.add(name)
                continue
            }

            val cardKey = CardMapping.guessCardFromFileName(name)
            if (cardKey == null) {
                failed.add(name to "无法识别牌面")
                continue
            }

            val ext = name.substringAfterLast(".", "jpg")
            val standardName = CardMapping.standardFileName(cardKey, ext)

            if (standardName.substringBeforeLast(".") in usedNames) {
                failed.add(name to "目标名称已存在: $standardName")
                continue
            }

            val success = doc.renameTo(standardName)
            if (success) {
                usedNames.add(standardName.substringBeforeLast("."))
                renamed.add(name to standardName)
            } else {
                failed.add(name to "重命名失败")
            }
        }

        return RenameResult(renamed, failed, skipped)
    }

    suspend fun triggerPrediction(cardKey: CardMapping.CardKey) = withContext(Dispatchers.IO) {
        val cardFileName = cardKey.fileName

        val sourceFile = if (isUsingSaf()) {
            findCardFileSaf(cardFileName)
        } else {
            findCardFileFs(cardFileName)
        }

        if (sourceFile == null) {
            _lastTriggerResult.value = TriggerResult(
                cardKey = cardKey,
                success = false,
                message = "未找到牌面图片: $cardFileName"
            )
            Log.w(TAG, "Card image not found: $cardFileName")
            return@withContext
        }

        val success = mediaStoreWriter.writeCardImageToGallery(cardKey, sourceFile)
        _lastTriggerResult.value = TriggerResult(
            cardKey = cardKey,
            success = success,
            message = if (success) "已写入相册: ${cardKey.fileName}" else "写入相册失败"
        )
        Log.d(TAG, "Prediction trigger: ${cardKey.fileName}, success=$success")
    }

    private fun findCardFileFs(cardFileName: String): File? {
        val dir = resolveDir() ?: return null
        return dir.listFiles()?.firstOrNull { file ->
            file.isFile && file.name.substringBeforeLast(".").equals(cardFileName, ignoreCase = true)
        }
    }

    private fun findCardFileSaf(cardFileName: String): File? {
        val uri = safTreeUri ?: return null
        val docDir = DocumentFile.fromTreeUri(context, uri) ?: return null
        val docFile = docDir.listFiles().firstOrNull { doc ->
            doc.isFile && doc.name?.substringBeforeLast(".")?.equals(cardFileName, ignoreCase = true) == true
        } ?: return null

        val tempFile = File(context.cacheDir, "predict_${cardFileName}_${System.currentTimeMillis()}")
        try {
            context.contentResolver.openInputStream(docFile.uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            return tempFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy SAF file to temp", e)
            tempFile.delete()
            return null
        }
    }

    fun getMappingEntries(): List<Triple<String, String, String>> {
        if (isUsingSaf()) {
            return getMappingEntriesSaf()
        }
        return getMappingEntriesFs()
    }

    private fun getMappingEntriesFs(): List<Triple<String, String, String>> {
        val dir = resolveDir() ?: return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.lowercase().matches(IMAGE_REGEX) }
            ?.mapNotNull { file ->
                val nameWithoutExt = file.name.substringBeforeLast(".")
                val standardName = if (CardMapping.ALL_STANDARD_NAMES.any { it.equals(nameWithoutExt, ignoreCase = true) }) {
                    CardMapping.ALL_STANDARD_NAMES.first { it.equals(nameWithoutExt, ignoreCase = true) }
                } else {
                    CardMapping.guessCardFromFileName(file.name)?.fileName ?: return@mapNotNull null
                }
                Triple(file.name, standardName, file.absolutePath)
            }
            ?: emptyList()
    }

    private fun getMappingEntriesSaf(): List<Triple<String, String, String>> {
        val uri = safTreeUri ?: return emptyList()
        val docDir = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
        return docDir.listFiles()
            .filter { it.isFile && it.name?.lowercase()?.matches(IMAGE_REGEX) == true }
            .mapNotNull { doc ->
                val name = doc.name ?: return@mapNotNull null
                val nameWithoutExt = name.substringBeforeLast(".")
                val standardName = if (CardMapping.ALL_STANDARD_NAMES.any { it.equals(nameWithoutExt, ignoreCase = true) }) {
                    CardMapping.ALL_STANDARD_NAMES.first { it.equals(nameWithoutExt, ignoreCase = true) }
                } else {
                    CardMapping.guessCardFromFileName(name)?.fileName ?: return@mapNotNull null
                }
                Triple(name, standardName, doc.uri.toString())
            }
    }

    data class TriggerResult(
        val cardKey: CardMapping.CardKey,
        val success: Boolean,
        val message: String
    )

    companion object {
        private const val TAG = "CardRepository"
        private val IMAGE_REGEX = Regex(".*\\.(jpg|jpeg|png|webp|bmp|gif)$", RegexOption.IGNORE_CASE)
    }
}
