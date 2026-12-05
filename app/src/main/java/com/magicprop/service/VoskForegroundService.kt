package com.magicprop.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.magicprop.MagicPropApp
import com.magicprop.R
import com.magicprop.repository.CardRepository
import com.magicprop.stt.RecognitionStatus
import com.magicprop.stt.VoskRecognizer
import com.magicprop.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class VoskForegroundService : Service() {

    @Inject lateinit var voskRecognizer: VoskRecognizer
    @Inject lateinit var cardRepository: CardRepository

    private var audioJob: Job? = null
    private var audioRecord: android.media.AudioRecord? = null
    private val serviceScope = CoroutineScope(Dispatchers.Default + Job())

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_STOP -> {
                Log.d(TAG, "Stopping service by user request")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                Log.d(TAG, "Starting foreground service and listening")
                restoreModelPath()
                startForegroundCompat()
                startListening()
            }
        }
        return START_STICKY
    }

    private fun restoreModelPath() {
        if (voskRecognizer.modelPath.value.isEmpty()) {
            val prefs = getSharedPreferences("magicprop_settings", 0)
            val path = prefs.getString("vosk_model_path", "") ?: ""
            if (path.isNotEmpty()) {
                voskRecognizer.setModelPath(path)
                Log.d(TAG, "Restored model path: $path")
            }
        }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification(getString(R.string.notification_text))

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasAudio = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasAudio) {
                    startForeground(
                        MagicPropApp.NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } else {
                    startForeground(
                        MagicPropApp.NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                }
            } else {
                startForeground(MagicPropApp.NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "startForeground with type failed, falling back", e)
            try {
                startForeground(MagicPropApp.NOTIFICATION_ID, notification)
            } catch (e2: Exception) {
                Log.e(TAG, "startForeground fallback also failed", e2)
                stopSelf()
            }
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, VoskForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, MagicPropApp.CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.action_stop),
                stopPending
            )
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun updateNotification(text: String) {
        try {
            val notification = buildNotification(text)
            val manager = getSystemService(android.app.NotificationManager::class.java)
            manager.notify(MagicPropApp.NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update notification", e)
        }
    }

    private fun startListening() {
        audioJob = serviceScope.launch {
            withContext(Dispatchers.Main) { updateNotification("正在加载模型…") }

            val modelLoaded = withContext(Dispatchers.IO) { voskRecognizer.loadModel() }
            if (!modelLoaded) {
                withContext(Dispatchers.Main) {
                    updateNotification("模型加载失败")
                    stopSelf()
                }
                return@launch
            }

            try {
                val bufferSize = android.media.AudioRecord.getMinBufferSize(
                    VoskRecognizer.SAMPLE_RATE,
                    android.media.AudioFormat.CHANNEL_IN_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT
                )

                if (bufferSize == android.media.AudioRecord.ERROR_BAD_VALUE ||
                    bufferSize == android.media.AudioRecord.ERROR
                ) {
                    voskRecognizer.release()
                    withContext(Dispatchers.Main) {
                        updateNotification("音频初始化失败")
                        stopSelf()
                    }
                    return@launch
                }

                val record = android.media.AudioRecord(
                    android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    VoskRecognizer.SAMPLE_RATE,
                    android.media.AudioFormat.CHANNEL_IN_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize * 2
                )

                if (record.state != android.media.AudioRecord.STATE_INITIALIZED) {
                    voskRecognizer.release()
                    withContext(Dispatchers.Main) {
                        updateNotification("AudioRecord初始化失败")
                        stopSelf()
                    }
                    return@launch
                }

                audioRecord = record
                record.startRecording()
                withContext(Dispatchers.Main) { updateNotification(getString(R.string.notification_text)) }

                val audioData = ShortArray(bufferSize)
                var lastTriggeredCard: String? = null

                while (isActive) {
                    val read = record.read(audioData, 0, audioData.size)
                    if (read > 0) {
                        voskRecognizer.processAudioData(audioData, 0, read)
                    }

                    val state = voskRecognizer.recognitionState.value
                    when (state.status) {
                        RecognitionStatus.TRIGGERED -> {
                            val card = state.matchedCard
                            if (card != null && card.fileName != lastTriggeredCard) {
                                lastTriggeredCard = card.fileName
                                Log.d(TAG, "TRIGGERED: ${card.fileName}")
                                withContext(Dispatchers.Main) {
                                    updateNotification(
                                        "${getString(R.string.notification_triggered)} ${card.fileName}"
                                    )
                                }
                                cardRepository.triggerPrediction(card)
                                delay(3000L)
                                voskRecognizer.resetTrigger()
                                lastTriggeredCard = null
                            }
                        }
                        RecognitionStatus.ERROR -> {
                            withContext(Dispatchers.Main) {
                                updateNotification(state.errorMessage ?: "识别错误")
                            }
                            break
                        }
                        else -> { /* continue listening */ }
                    }
                }
            } catch (e: SecurityException) {
                Log.e(TAG, "Microphone permission revoked", e)
                voskRecognizer.release()
                withContext(Dispatchers.Main) { updateNotification("麦克风权限被撤销") }
            } catch (e: Exception) {
                Log.e(TAG, "Audio loop error", e)
                voskRecognizer.release()
                withContext(Dispatchers.Main) { updateNotification("监听异常: ${e.message}") }
            } finally {
                stopAudioRecord()
            }
        }
    }

    private fun stopAudioRecord() {
        try {
            audioRecord?.apply {
                if (state == android.media.AudioRecord.STATE_INITIALIZED) {
                    stop()
                }
                release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }
        audioRecord = null
    }

    override fun onDestroy() {
        try {
            audioJob?.cancel()
            stopAudioRecord()
        } catch (e: Exception) {
            Log.e(TAG, "Error during service cleanup", e)
        } finally {
            voskRecognizer.release()
        }
        super.onDestroy()
        Log.d(TAG, "Service onDestroy, modelState=${voskRecognizer.modelState.value}")
    }

    override fun onBind(intent: Intent?) = null

    private fun triggerVibration() {
        val prefs = getSharedPreferences("magicprop_settings", 0)
        val enabled = prefs.getBoolean("vibration_enabled", false)
        Log.d(TAG, "triggerVibration: enabled=$enabled")
        if (!enabled) return

        val durationSec = prefs.getString("vibration_duration_sec", "0.5")?.toFloatOrNull() ?: 0.5f
        val intensityPct = prefs.getString("vibration_intensity", "80")?.toIntOrNull() ?: 80
        val durationMs = (durationSec * 1000).toLong().coerceIn(50, 5000)

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(VIBRATOR_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as? Vibrator
        }

        if (vibrator == null) {
            Log.e(TAG, "triggerVibration: Vibrator service is null")
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitude = if (vibrator.hasAmplitudeControl()) {
                    (intensityPct * 255 / 100).coerceIn(1, 255)
                } else VibrationEffect.DEFAULT_AMPLITUDE
                Log.d(TAG, "triggerVibration: durationMs=$durationMs, amplitude=$amplitude, hasAmplitudeControl=${vibrator.hasAmplitudeControl()}")
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "triggerVibration failed", e)
        }
    }

    companion object {
        private const val TAG = "VoskForegroundService"
        const val ACTION_START = "com.magicprop.action.START"
        const val ACTION_STOP = "com.magicprop.action.STOP"
    }
}
