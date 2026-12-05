package com.magicprop.stt

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class MemoryCheckResult(
    val availableMb: Long,
    val totalMb: Long,
    val isSufficient: Boolean,
    val warning: String?
)

@Singleton
class MemoryGuard @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "MemoryGuard"
        const val LARGE_MODEL_MIN_RAM_MB = 2048L
        const val SMALL_MODEL_MIN_RAM_MB = 512L
    }

    fun checkAvailableMemory(minRamMb: Long = LARGE_MODEL_MIN_RAM_MB): MemoryCheckResult {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val availableMb = memInfo.availMem / (1024 * 1024)
        val totalMb = memInfo.totalMem / (1024 * 1024)

        val isSufficient = availableMb >= minRamMb
        val warning = when {
            availableMb < SMALL_MODEL_MIN_RAM_MB ->
                "可用内存仅 ${availableMb}MB，建议使用小模型"
            availableMb < minRamMb ->
                "可用内存 ${availableMb}MB，低于推荐值 ${minRamMb}MB"
            else -> null
        }

        return MemoryCheckResult(availableMb, totalMb, isSufficient, warning)
    }

    fun cleanCacheDir(): Long {
        val cacheDir = context.cacheDir
        var freedBytes = 0L
        cacheDir.walkBottomUp().filter { it.isFile }.forEach { file ->
            val age = System.currentTimeMillis() - file.lastModified()
            if (age > 60_000L) {
                val len = file.length()
                if (file.delete()) {
                    freedBytes += len
                }
            }
        }
        if (freedBytes > 0) {
            Log.d(TAG, "Cleaned ${freedBytes / 1024}KB from cacheDir")
        }
        return freedBytes
    }

    fun suggestGc() {
        System.gc()
        try { Thread.sleep(100) } catch (_: InterruptedException) {}
        System.runFinalization()
    }
}
