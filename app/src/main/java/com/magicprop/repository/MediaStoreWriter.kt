package com.magicprop.repository

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class MediaStoreWriter(
    private val context: Context,
    private val contentResolver: ContentResolver
) {
    private fun getFakeTimeOffsetMs(): Long {
        val prefs = context.getSharedPreferences("magicprop_settings", 0)
        val days = prefs.getString("fake_time_offset_day", "0")?.toLongOrNull() ?: 0L
        val min = prefs.getString("fake_time_offset_min", "30")?.toLongOrNull() ?: 30L
        return (days * 24 * 60 + min) * 60 * 1000
    }

    fun writeCardImageToGallery(cardKey: CardMapping.CardKey, sourceFile: File): Boolean {
        if (!sourceFile.exists()) {
            Log.e(TAG, "Source file not found: ${sourceFile.absolutePath}")
            return false
        }

        return try {
            val now = System.currentTimeMillis()
            val fakeTime = now - getFakeTimeOffsetMs()
            val ext = sourceFile.extension.ifEmpty { "jpg" }
            val displayName = "magic_${cardKey.fileName}_${fakeTime}.$ext"
            val mimeType = getMimeType(sourceFile.name)

            // Write directly to filesystem (we have MANAGE_EXTERNAL_STORAGE)
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "MagicProp")
            dir.mkdirs()
            val targetFile = File(dir, displayName)

            sourceFile.inputStream().use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            // Set file timestamps before MediaStore scan
            targetFile.setLastModified(fakeTime)

            // Trigger MediaStore scan so the image appears in gallery
            MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), arrayOf(mimeType)) { _, uri ->
                // After scan, update DATE_TAKEN and DATE_ADDED in MediaStore
                if (uri != null) {
                    updateMediaStoreTimestamps(uri, fakeTime)
                }
                Log.d(TAG, "Scanned ${cardKey.fileName} -> $uri, fakeTime=$fakeTime")
            }

            Log.d(TAG, "Successfully wrote ${cardKey.fileName} to gallery: ${targetFile.absolutePath}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write card image to gallery", e)
            false
        }
    }

    private fun updateMediaStoreTimestamps(uri: Uri, fakeTimeMs: Long) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DATE_TAKEN, fakeTimeMs)
                put(MediaStore.Images.Media.DATE_ADDED, fakeTimeMs / 1000L)
            }
            contentResolver.update(uri, values, null, null)
            Log.d(TAG, "Updated MediaStore timestamps for $uri")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update MediaStore timestamps", e)
        }
    }

    private fun getMimeType(fileName: String): String {
        return when (fileName.substringAfterLast(".", "").lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            else -> "image/jpeg"
        }
    }

    companion object {
        private const val TAG = "MediaStoreWriter"
    }
}
