package com.magicprop.stt

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

object ModelVerifier {

    private const val TAG = "ModelVerifier"

    val EXPECTED_HASHES: Map<String, String> = mapOf(
        "vosk-model-small-cn-0.22" to "FILL_FROM_ACTUAL_SHA256",
        "vosk-model-cn-0.22" to "FILL_FROM_ACTUAL_SHA256"
    )

    private const val BUFFER_SIZE = 8192

    fun computeSha256(file: File): String? {
        if (!file.exists()) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(BUFFER_SIZE)
                var bytesRead: Int
                while (fis.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to compute SHA-256 for ${file.absolutePath}", e)
            null
        }
    }

    fun verifySha256(file: File, expectedHash: String): Boolean {
        val actual = computeSha256(file) ?: return false
        val match = actual.equals(expectedHash, ignoreCase = true)
        if (!match) {
            Log.e(TAG, "SHA-256 mismatch for ${file.name}: expected=$expectedHash actual=$actual")
        }
        return match
    }

    fun verifyModelStructure(modelDir: File): Boolean {
        val requiredSubdirs = listOf("am", "conf", "graph")
        for (sub in requiredSubdirs) {
            if (!File(modelDir, sub).isDirectory) {
                Log.e(TAG, "Model structure check failed: missing $sub/ in ${modelDir.absolutePath}")
                return false
            }
        }
        return true
    }
}
