package com.magicprop.stt

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadProgress(
    val state: DownloadState,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val percent: Int = 0,
    val speedBytesPerSec: Long = 0,
    val errorMessage: String? = null
)

enum class DownloadState {
    IDLE, CONNECTING, DOWNLOADING, PAUSED, VERIFYING, EXTRACTING, COMPLETED, FAILED, CANCELLED
}

@Singleton
class ModelDownloader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TAG = "ModelDownloader"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val _progress = MutableSharedFlow<DownloadProgress>(replay = 1)
    val progress: SharedFlow<DownloadProgress> = _progress.asSharedFlow()

    @Volatile
    private var cancelled = false

    fun getModelStorageDir(): File {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }

    fun getResolvedModelPath(modelName: String): File {
        return File(getModelStorageDir(), modelName)
    }

    private fun retryDelay(attempt: Int): Long {
        return minOf(3000L * (1L shl (attempt - 1)), 60000L)
    }

    suspend fun downloadWithResume(
        url: String,
        modelName: String,
        expectedSha256: String? = null
    ): File? = withContext(Dispatchers.IO) {
        cancelled = false

        val storageDir = getModelStorageDir()
        val archiveFile = File(storageDir, "$modelName.zip")
        val extractDir = File(storageDir, modelName)

        if (extractDir.exists() && ModelVerifier.verifyModelStructure(extractDir)) {
            _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
            return@withContext extractDir
        }

        val maxRetries = 15
        var attempt = 0

        while (attempt < maxRetries) {
            if (cancelled) {
                _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                return@withContext null
            }

            var existingBytes = if (archiveFile.exists()) archiveFile.length() else 0L

            if (attempt == 0) {
                _progress.tryEmit(DownloadProgress(DownloadState.CONNECTING))
            }

            try {
                val requestBuilder = Request.Builder().url(url)
                if (existingBytes > 0) {
                    requestBuilder.header("Range", "bytes=$existingBytes-")
                    Log.d(TAG, "Resuming from byte $existingBytes (attempt ${attempt + 1})")
                }

                val response = client.newCall(requestBuilder.build()).execute()

                val isPartialContent = response.code == HttpURLConnection.HTTP_PARTIAL
                val isFullContent = response.code == HttpURLConnection.HTTP_OK

                if (!isPartialContent && !isFullContent) {
                    response.close()
                    attempt++
                    if (attempt >= maxRetries || cancelled) {
                        _progress.tryEmit(DownloadProgress(
                            DownloadState.FAILED, errorMessage = "HTTP ${response.code}"
                        ))
                        return@withContext null
                    }
                    val waitSec = retryDelay(attempt) / 1000
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.DOWNLOADING,
                        downloadedBytes = existingBytes,
                        errorMessage = "HTTP ${response.code}，${waitSec}秒后重试 (${attempt}/$maxRetries)"
                    ))
                    delay(retryDelay(attempt))
                    continue
                }

                if (isFullContent) {
                    existingBytes = 0L
                    archiveFile.delete()
                }

                val contentLength = response.body?.contentLength() ?: -1L
                val totalBytes = if (isPartialContent && contentLength > 0) {
                    existingBytes + contentLength
                } else if (isFullContent) {
                    contentLength
                } else -1L

                response.body?.byteStream()?.use { input ->
                    RandomAccessFile(archiveFile, "rw").use { raf ->
                        if (existingBytes > 0) {
                            raf.seek(existingBytes)
                        }
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var lastReportTime = System.currentTimeMillis()
                        var bytesInPeriod = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (!isActive || cancelled) {
                                _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                                return@withContext null
                            }
                            raf.write(buffer, 0, bytesRead)
                            existingBytes += bytesRead
                            bytesInPeriod += bytesRead

                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 500) {
                                val speed = (bytesInPeriod * 1000) / (now - lastReportTime)
                                val percent = if (totalBytes > 0) {
                                    ((existingBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                } else 0
                                _progress.tryEmit(DownloadProgress(
                                    DownloadState.DOWNLOADING,
                                    downloadedBytes = existingBytes,
                                    totalBytes = totalBytes,
                                    percent = percent,
                                    speedBytesPerSec = speed
                                ))
                                lastReportTime = now
                                bytesInPeriod = 0L
                            }
                        }
                    }
                }

                response.close()

                if (expectedSha256 != null) {
                    _progress.tryEmit(DownloadProgress(DownloadState.VERIFYING))
                    if (!ModelVerifier.verifySha256(archiveFile, expectedSha256)) {
                        archiveFile.delete()
                        _progress.tryEmit(DownloadProgress(
                            DownloadState.FAILED, errorMessage = "SHA-256校验失败"
                        ))
                        return@withContext null
                    }
                }

                _progress.tryEmit(DownloadProgress(DownloadState.EXTRACTING))
                val modelDir = ModelExtractor.extractZip(archiveFile, extractDir) { ep ->
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.EXTRACTING,
                        percent = ep.percent,
                        errorMessage = "解压: ${ep.currentEntry}"
                    ))
                }

                if (modelDir == null) {
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.FAILED, errorMessage = "解压失败"
                    ))
                    return@withContext null
                }

                _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
                Log.d(TAG, "Download and extraction complete: ${modelDir.absolutePath}")
                return@withContext modelDir

            } catch (e: CancellationException) {
                _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                return@withContext null
            } catch (e: Exception) {
                attempt++
                if (attempt >= maxRetries || cancelled) {
                    Log.e(TAG, "Download failed after $attempt attempts", e)
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.FAILED, errorMessage = e.message
                    ))
                    return@withContext null
                }
                val currentSize = if (archiveFile.exists()) archiveFile.length() else 0L
                val waitSec = retryDelay(attempt) / 1000
                Log.w(TAG, "Download interrupted (attempt $attempt), retrying in ${waitSec}s: ${e.message}")
                _progress.tryEmit(DownloadProgress(
                    DownloadState.DOWNLOADING,
                    downloadedBytes = currentSize,
                    errorMessage = "网络中断，${waitSec}秒后自动重试 (${attempt}/$maxRetries)"
                ))
                delay(retryDelay(attempt))
            }
        }

        _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = "重试次数已用尽"))
        null
    }

    fun cancelDownload() {
        cancelled = true
    }

    suspend fun importFromZip(zipUri: Uri, modelName: String): File? = withContext(Dispatchers.IO) {
        cancelled = false

        val extractDir = getResolvedModelPath(modelName)
        if (extractDir.exists() && ModelVerifier.verifyModelStructure(extractDir)) {
            _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
            return@withContext extractDir
        }

        // Clean any previous incomplete extraction
        if (extractDir.exists()) extractDir.deleteRecursively()

        _progress.tryEmit(DownloadProgress(DownloadState.CONNECTING, errorMessage = "读取ZIP文件…"))

        try {
            // Copy ZIP to temp location first (content URI may not be seekable)
            val tempZip = File(context.cacheDir, "$modelName-import.zip")
            try {
                context.contentResolver.openInputStream(zipUri)?.use { input ->
                    tempZip.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (cancelled) {
                                _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                                return@withContext null
                            }
                            output.write(buffer, 0, bytesRead)
                        }
                    }
                } ?: run {
                    _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = "无法读取文件"))
                    return@withContext null
                }
            } catch (e: SecurityException) {
                _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = "文件访问被拒绝，请重新选择"))
                return@withContext null
            } catch (e: Exception) {
                _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = "读取文件失败: ${e.message}"))
                return@withContext null
            }

            _progress.tryEmit(DownloadProgress(DownloadState.EXTRACTING))
            val modelDir = ModelExtractor.extractZip(tempZip, extractDir) { ep ->
                _progress.tryEmit(DownloadProgress(
                    DownloadState.EXTRACTING,
                    percent = ep.percent,
                    errorMessage = "解压: ${ep.currentEntry}"
                ))
            }

            // Clean up temp zip
            tempZip.delete()

            if (modelDir == null) {
                _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = "解压失败，请确认ZIP文件完整"))
                return@withContext null
            }

            _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
            Log.d(TAG, "ZIP import complete: ${modelDir.absolutePath}")
            modelDir
        } catch (e: Exception) {
            Log.e(TAG, "ZIP import failed", e)
            _progress.tryEmit(DownloadProgress(DownloadState.FAILED, errorMessage = e.message))
            null
        }
    }

    fun deleteModel(modelName: String) {
        val storageDir = getModelStorageDir()
        File(storageDir, "$modelName.zip").let { if (it.exists()) it.deleteRecursively() }
        File(storageDir, modelName).let { if (it.exists()) it.deleteRecursively() }
    }

    suspend fun downloadFromHuggingFace(
        repoId: String,
        modelName: String,
        mirror: String = "https://hf-mirror.com"
    ): File? = withContext(Dispatchers.IO) {
        cancelled = false

        val extractDir = getResolvedModelPath(modelName)
        if (extractDir.exists() && ModelVerifier.verifyModelStructure(extractDir)) {
            _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
            return@withContext extractDir
        }

        _progress.tryEmit(DownloadProgress(DownloadState.CONNECTING))

        try {
            val files = fetchHfFileListWithRetry(mirror, repoId)
            if (files.isEmpty()) {
                _progress.tryEmit(DownloadProgress(
                    DownloadState.FAILED, errorMessage = "无法获取模型文件列表"
                ))
                return@withContext null
            }

            val totalSize = files.sumOf { it.size }
            var downloadedBytes = 0L
            extractDir.mkdirs()

            for ((index, fileInfo) in files.withIndex()) {
                if (cancelled) {
                    _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                    return@withContext null
                }

                val outFile = File(extractDir, fileInfo.path)
                // Skip already downloaded files
                if (outFile.exists() && fileInfo.size > 0 && outFile.length() == fileInfo.size) {
                    downloadedBytes += fileInfo.size
                    Log.d(TAG, "Skipping already downloaded: ${fileInfo.path}")
                    continue
                }
                outFile.parentFile?.mkdirs()

                val fileSuccess = downloadHfFileWithRetry(
                    mirror = mirror,
                    repoId = repoId,
                    fileInfo = fileInfo,
                    outFile = outFile,
                    fileIndex = index,
                    totalFiles = files.size,
                    totalSize = totalSize,
                    downloadedBytesSoFar = downloadedBytes
                )

                if (!fileSuccess) {
                    if (cancelled) {
                        _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
                    } else {
                        _progress.tryEmit(DownloadProgress(
                            DownloadState.FAILED, errorMessage = "下载 ${fileInfo.path} 失败"
                        ))
                    }
                    return@withContext null
                }

                downloadedBytes += fileInfo.size
            }

            if (!ModelVerifier.verifyModelStructure(extractDir)) {
                _progress.tryEmit(DownloadProgress(
                    DownloadState.FAILED, errorMessage = "下载完成但模型结构不完整"
                ))
                return@withContext null
            }

            _progress.tryEmit(DownloadProgress(DownloadState.COMPLETED, percent = 100))
            Log.d(TAG, "HuggingFace download complete: ${extractDir.absolutePath}")
            extractDir
        } catch (e: CancellationException) {
            _progress.tryEmit(DownloadProgress(DownloadState.CANCELLED))
            null
        } catch (e: Exception) {
            Log.e(TAG, "HuggingFace download failed", e)
            _progress.tryEmit(DownloadProgress(
                DownloadState.FAILED, errorMessage = e.message
            ))
            null
        }
    }

    private suspend fun downloadHfFileWithRetry(
        mirror: String,
        repoId: String,
        fileInfo: HfFileInfo,
        outFile: File,
        fileIndex: Int,
        totalFiles: Int,
        totalSize: Long,
        downloadedBytesSoFar: Long
    ): Boolean = withContext(Dispatchers.IO) {
        val maxRetries = 10
        var attempt = 0

        while (attempt < maxRetries) {
            if (cancelled) return@withContext false

            try {
                val url = "$mirror/$repoId/resolve/main/${fileInfo.path}"
                val request = Request.Builder().url(url).build()
                val response = client.newCall(request).execute()

                if (!response.isSuccessful) {
                    response.close()
                    attempt++
                    if (attempt >= maxRetries || cancelled) return@withContext false
                    val waitSec = retryDelay(attempt) / 1000
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.DOWNLOADING,
                        errorMessage = "${fileInfo.path} HTTP ${response.code}，${waitSec}秒后重试 (${attempt}/$maxRetries)"
                    ))
                    delay(retryDelay(attempt))
                    continue
                }

                var localDownloaded = downloadedBytesSoFar
                response.body?.byteStream()?.use { input ->
                    outFile.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var lastReportTime = System.currentTimeMillis()
                        var bytesInPeriod = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (cancelled) return@withContext false
                            output.write(buffer, 0, bytesRead)
                            localDownloaded += bytesRead
                            bytesInPeriod += bytesRead

                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 500) {
                                val speed = (bytesInPeriod * 1000) / (now - lastReportTime)
                                val percent = when {
                                    totalSize > 0 -> ((localDownloaded * 100) / totalSize).toInt().coerceIn(0, 100)
                                    totalFiles > 1 -> ((fileIndex + 1) * 100 / totalFiles).coerceIn(0, 99)
                                    else -> 0
                                }
                                _progress.tryEmit(DownloadProgress(
                                    DownloadState.DOWNLOADING,
                                    downloadedBytes = localDownloaded,
                                    totalBytes = if (totalSize > 0) totalSize else -1L,
                                    percent = percent,
                                    speedBytesPerSec = speed,
                                    errorMessage = "(${fileIndex + 1}/$totalFiles) ${fileInfo.path}"
                                ))
                                lastReportTime = now
                                bytesInPeriod = 0L
                            }
                        }
                    }
                }
                response.close()
                return@withContext true

            } catch (e: Exception) {
                attempt++
                if (attempt >= maxRetries || cancelled) return@withContext false
                val waitSec = retryDelay(attempt) / 1000
                Log.w(TAG, "HF file ${fileInfo.path} failed (attempt $attempt), retrying in ${waitSec}s: ${e.message}")
                _progress.tryEmit(DownloadProgress(
                    DownloadState.DOWNLOADING,
                    errorMessage = "${fileInfo.path} 网络中断，${waitSec}秒后重试 (${attempt}/$maxRetries)"
                ))
                delay(retryDelay(attempt))
                // Delete partial file before retry to avoid corruption
                outFile.delete()
            }
        }
        false
    }

    private suspend fun fetchHfFileListWithRetry(mirror: String, repoId: String): List<HfFileInfo> {
        val maxRetries = 5
        repeat(maxRetries) { attempt ->
            if (cancelled) return emptyList()
            try {
                return fetchHfFileList(mirror, repoId)
            } catch (e: Exception) {
                if (attempt < maxRetries - 1) {
                    val waitSec = retryDelay(attempt + 1) / 1000
                    Log.w(TAG, "HF file list fetch failed (attempt ${attempt + 1}), retrying in ${waitSec}s: ${e.message}")
                    _progress.tryEmit(DownloadProgress(
                        DownloadState.CONNECTING,
                        errorMessage = "获取文件列表失败，${waitSec}秒后重试 (${attempt + 1}/$maxRetries)"
                    ))
                    delay(retryDelay(attempt + 1))
                }
            }
        }
        return emptyList()
    }

    private data class HfFileInfo(val path: String, val size: Long)

    private fun fetchHfFileList(mirror: String, repoId: String): List<HfFileInfo> {
        val url = "$mirror/api/models/$repoId"
        val request = Request.Builder().url(url).build()
        val response = client.newCall(request).execute()

        if (!response.isSuccessful) {
            Log.e(TAG, "Failed to fetch HF file list: HTTP ${response.code}")
            response.close()
            throw RuntimeException("HTTP ${response.code}")
        }

        val body = response.body?.string() ?: throw RuntimeException("Empty response")
        response.close()

        val json = org.json.JSONObject(body)
        val siblings = json.optJSONArray("siblings") ?: return emptyList()

        val files = mutableListOf<HfFileInfo>()
        for (i in 0 until siblings.length()) {
            val sibling = siblings.getJSONObject(i)
            val rfilename = sibling.optString("rfilename", "")
            if (rfilename.isNotEmpty() && !rfilename.startsWith(".git")) {
                val size = sibling.optLong("size", 0L)
                files.add(HfFileInfo(rfilename, size))
            }
        }

        Log.d(TAG, "Found ${files.size} files in $repoId (${files.sumOf { it.size } / 1024 / 1024}MB)")
        return files
    }
}
