package com.magicprop.repository

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.OutputStreamWriter

class CsvExporter(
    private val context: Context,
    private val contentResolver: ContentResolver
) {
    fun exportMappingCsv(entries: List<Triple<String, String, String>>): ExportResult {
        if (entries.isEmpty()) {
            return ExportResult(false, "无映射数据可导出", null)
        }

        return try {
            val fileName = "card_mapping_${System.currentTimeMillis()}.csv"
            val contentValues = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
            }

            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                ?: return ExportResult(false, "创建文件失败", null)

            writeCsvToUri(uri, entries)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, contentValues, null, null)
            }

            Log.d(TAG, "CSV exported successfully: $uri")
            ExportResult(true, "已导出到 Downloads/$fileName", uri)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export CSV", e)
            ExportResult(false, "导出失败: ${e.message}", null)
        }
    }

    private fun writeCsvToUri(uri: Uri, entries: List<Triple<String, String, String>>) {
        contentResolver.openOutputStream(uri)?.use { outputStream ->
            OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
                writer.write(CSV_HEADER)
                writer.write("\n")
                for ((originalName, standardName, physicalPath) in entries) {
                    writer.write("\"${escapeCsvField(originalName)}\",")
                    writer.write("\"${escapeCsvField(standardName)}\",")
                    writer.write("\"${escapeCsvField(physicalPath)}\"")
                    writer.write("\n")
                }
                writer.flush()
            }
        }
    }

    private fun escapeCsvField(field: String): String {
        return field.replace("\"", "\"\"")
    }

    data class ExportResult(
        val success: Boolean,
        val message: String,
        val uri: Uri?
    )

    companion object {
        private const val TAG = "CsvExporter"
        private const val CSV_HEADER = "原文件名,标准名,物理路径"
    }
}
