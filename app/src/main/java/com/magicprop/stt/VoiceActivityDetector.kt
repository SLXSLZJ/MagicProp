package com.magicprop.stt

import kotlin.math.sqrt

object VoiceActivityDetector {

    private const val DEFAULT_RMS_THRESHOLD = 300.0
    private const val SPEECH_ON_FRAMES = 3
    private const val SPEECH_OFF_FRAMES = 15

    data class VadState(
        val isActive: Boolean = false,
        val consecutiveSpeechFrames: Int = 0,
        val consecutiveSilenceFrames: Int = 0,
        val lastRms: Double = 0.0
    )

    fun calculateRms(audioData: ShortArray, offset: Int, length: Int): Double {
        var sumSquares = 0.0
        for (i in offset until (offset + length)) {
            val sample = audioData[i].toDouble()
            sumSquares += sample * sample
        }
        return if (length > 0) sqrt(sumSquares / length) else 0.0
    }

    fun processFrame(
        state: VadState,
        audioData: ShortArray,
        offset: Int,
        length: Int,
        rmsThreshold: Double = DEFAULT_RMS_THRESHOLD
    ): VadState {
        val rms = calculateRms(audioData, offset, length)
        val isSpeechFrame = rms > rmsThreshold

        val speechFrames = if (isSpeechFrame) state.consecutiveSpeechFrames + 1 else 0
        val silenceFrames = if (!isSpeechFrame) state.consecutiveSilenceFrames + 1 else 0

        val isActive = when {
            state.isActive && silenceFrames >= SPEECH_OFF_FRAMES -> false
            !state.isActive && speechFrames >= SPEECH_ON_FRAMES -> true
            else -> state.isActive
        }

        return VadState(
            isActive = isActive,
            consecutiveSpeechFrames = speechFrames,
            consecutiveSilenceFrames = silenceFrames,
            lastRms = rms
        )
    }
}
