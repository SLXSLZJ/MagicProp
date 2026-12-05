package com.magicprop.stt

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

object ModelExtractor {

    private const val TAG = "ModelExtractor"
    private const val BUFFER_SIZE = 8192

    data class ExtractionProgress(
        val totalBytes: Long,
        val extractedBytes: Long,
        val percent: Int,
        val currentEntry: String
    )

    suspend fun extractZip(
        zipFile: File,
        destDir: File,
        onProgress: (ExtractionProgress) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        if (!zipFile.exists()) {
            Log.e(TAG, "ZIP file not found: ${zipFile.absolutePath}")
            return@withContext null
        }

        val zipSize = zipFile.length()
        var extractedBytes = 0L
        var topDirName: String? = null

        try {
            destDir.mkdirs()

            // First pass: find the top-level directory name
            FileInputStream(zipFile).use { fis ->
                ZipInputStream(fis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (name.contains("/")) {
                            topDirName = name.substringBefore("/")
                            break
                        }
                        entry = zis.nextEntry
                    }
                }
            }

            // Second pass: extract, stripping top-level directory
            FileInputStream(zipFile).use { fis ->
                ZipInputStream(fis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val entryPath = entry.name
                        val strippedPath = if (topDirName != null && entryPath.startsWith("$topDirName/")) {
                            entryPath.removePrefix("$topDirName/")
                        } else if (entryPath.contains("/")) {
                            entryPath.substringAfter("/")
                        } else {
                            // Top-level entry without directory - skip or handle
                            entry = zis.nextEntry
                            continue
                        }

                        if (strippedPath.isEmpty()) {
                            entry = zis.nextEntry
                            continue
                        }

                        val outFile = File(destDir, strippedPath)

                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { output ->
                                val buffer = ByteArray(BUFFER_SIZE)
                                var bytesRead: Int
                                while (zis.read(buffer).also { bytesRead = it } != -1) {
                                    output.write(buffer, 0, bytesRead)
                                    extractedBytes += bytesRead
                                }
                            }

                            val percent = if (zipSize > 0) {
                                ((extractedBytes * 100) / zipSize).toInt().coerceIn(0, 100)
                            } else 0
                            onProgress(ExtractionProgress(
                                totalBytes = zipSize,
                                extractedBytes = extractedBytes,
                                percent = percent,
                                currentEntry = strippedPath
                            ))
                        }

                        entry = zis.nextEntry
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Extraction failed", e)
            return@withContext null
        }

        try {
            zipFile.delete()
            Log.d(TAG, "Deleted ZIP archive after extraction")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete ZIP archive", e)
        }

        if (!ModelVerifier.verifyModelStructure(destDir)) {
            Log.e(TAG, "Extracted model structure is invalid at ${destDir.absolutePath}")
            return@withContext null
        }

        Log.d(TAG, "Extraction complete: ${destDir.absolutePath}")
        destDir
    }
}
