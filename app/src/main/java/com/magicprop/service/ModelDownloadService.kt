package com.magicprop.service

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.magicprop.MagicPropApp
import com.magicprop.stt.DownloadProgress
import com.magicprop.stt.DownloadState
import com.magicprop.stt.ModelDownloader
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ModelDownloadService : Service() {

    @Inject lateinit var modelDownloader: ModelDownloader

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Default + serviceJob)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                val url = intent.getStringExtra(KEY_URL) ?: return START_NOT_STICKY
                val modelName = intent.getStringExtra(KEY_MODEL_NAME) ?: return START_NOT_STICKY
                val expectedHash = intent.getStringExtra(KEY_EXPECTED_HASH)
                startForegroundCompat()
                startDownload(url, modelName, expectedHash)
            }
            ACTION_CANCEL -> {
                modelDownloader.cancelDownload()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val notification = buildNotification("准备下载模型...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startDownload(url: String, modelName: String, expectedHash: String?) {
        serviceScope.launch {
            val progressJob = launch {
                modelDownloader.progress.collect { progress ->
                    updateNotification(progress)
                    if (progress.state == DownloadState.COMPLETED ||
                        progress.state == DownloadState.FAILED ||
                        progress.state == DownloadState.CANCELLED
                    ) {
                        delay(3000)
                        stopSelf()
                    }
                }
            }
            modelDownloader.downloadWithResume(url, modelName, expectedHash)
            progressJob.cancel()
        }
    }

    private fun buildNotification(text: String): Notification {
        return androidx.core.app.NotificationCompat.Builder(this, MagicPropApp.CHANNEL_ID)
            .setContentTitle("语镜 - 模型下载")
            .setContentText(text)
            .setSmallIcon(com.magicprop.R.drawable.ic_notification)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun updateNotification(progress: DownloadProgress) {
        val text = when (progress.state) {
            DownloadState.CONNECTING -> "连接中..."
            DownloadState.DOWNLOADING -> "下载中 ${progress.percent}% ${formatSpeed(progress.speedBytesPerSec)}"
            DownloadState.VERIFYING -> "校验完整性..."
            DownloadState.EXTRACTING -> "解压中 ${progress.percent}%"
            DownloadState.COMPLETED -> "下载完成"
            DownloadState.FAILED -> "下载失败: ${progress.errorMessage}"
            DownloadState.CANCELLED -> "下载已取消"
            else -> ""
        }
        val notification = buildNotification(text)
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun formatSpeed(bytesPerSec: Long): String = when {
        bytesPerSec <= 0 -> ""
        bytesPerSec < 1024 * 1024 -> "${bytesPerSec / 1024}KB/s"
        else -> "${"%.1f".format(bytesPerSec.toDouble() / 1024 / 1024)}MB/s"
    }

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_DOWNLOAD = "com.magicprop.action.START_DOWNLOAD"
        const val ACTION_CANCEL = "com.magicprop.action.CANCEL_DOWNLOAD"
        const val KEY_URL = "download_url"
        const val KEY_MODEL_NAME = "model_name"
        const val KEY_EXPECTED_HASH = "expected_hash"
        private const val NOTIFICATION_ID = 1002
    }
}
