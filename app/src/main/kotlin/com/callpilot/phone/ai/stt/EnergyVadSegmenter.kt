package com.callpilot.phone.ai.stt

import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Stateful 16 kHz mono PCM-16 turn segmenter matching `audio_pipeline.py` timings:
 * 32 ms frames (512 samples = 1024 bytes), 384 ms pre-speech ring, 700 ms hangover,
 * 200 ms end-of-speech trigger, and adaptive ambient noise floor tracking.
 */
class EnergyVadSegmenter(
    private val onSpeechStart: () -> Unit = {},
    private val onSpeechStartPcm: ((ByteArray) -> Unit)? = null,
    private val onTurnComplete: (pcmBytes: ByteArray, durationSec: Double) -> Unit,
) {
    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 512 // 32 ms
        const val FRAME_BYTES = FRAME_SAMPLES * 2 // 1024 B
        private const val PRE_FRAMES = 9 // 288 ms
        private const val HANGOVER_FRAMES = 8 // 256 ms
        private const val END_SILENCE_FRAMES = 3 // 96 ms (352 ms total EOS)
        private const val MIN_SPEECH_FRAMES = 3 // 96 ms — catches quick telephony words ("Hello?", "Haan?")
        private const val MAX_TURN_FRAMES = 562 // ~18 s safety split
    }

    private val carry = ByteArray(FRAME_BYTES)
    private var carryLen = 0

    private val preRing = ArrayDeque<ByteArray>(PRE_FRAMES + 1)
    private var turnBuffer = ByteArrayOutputStream()

    @Volatile
    private var gated = false

    private var noiseFloorRms = 140.0
    private var inSpeech = false
    private var consecutiveSpeech = 0
    private var silenceFrames = 0
    private var totalTurnFrames = 0

    @Synchronized
    fun setGated(isGated: Boolean) {
        if (gated != isGated || isGated) {
            gated = isGated
            resetState()
        } else {
            gated = false
        }
    }

    fun isGated(): Boolean = gated

    @Synchronized
    fun feedPcm(pcmChunk: ByteArray) {
        if (gated) return
        var offset = 0
        while (offset < pcmChunk.size) {
            val need = FRAME_BYTES - carryLen
            val copy = minOf(need, pcmChunk.size - offset)
            System.arraycopy(pcmChunk, offset, carry, carryLen, copy)
            carryLen += copy
            offset += copy
            if (carryLen == FRAME_BYTES) {
                val frame = carry.copyOf()
                carryLen = 0
                processFrame(frame)
            }
        }
    }

    @Synchronized
    fun flush() {
        if (inSpeech && totalTurnFrames >= MIN_SPEECH_FRAMES) {
            emitCurrentTurn()
        }
        resetState()
    }

    @Synchronized
    fun resetState() {
        carryLen = 0
        preRing.clear()
        turnBuffer.reset()
        inSpeech = false
        consecutiveSpeech = 0
        silenceFrames = 0
        totalTurnFrames = 0
    }

    private fun processFrame(frame: ByteArray) {
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSample = 0
        for (i in 0 until FRAME_SAMPLES) {
            val lo = frame[i * 2].toInt() and 0xFF
            val hi = frame[i * 2 + 1].toInt() shl 8
            val s = (lo or hi).toShort().toInt()
            sumSq += s.toDouble() * s.toDouble()
            if (i > 0 && ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0))) {
                zeroCrossings++
            }
            prevSample = s
        }
        val rms = sqrt(sumSq / FRAME_SAMPLES)
        val zcr = zeroCrossings.toDouble() / FRAME_SAMPLES

        if (!inSpeech) {
            // Track slowly varying background floor only on quiescent frames
            val gate = max(185.0, noiseFloorRms * 2.5)
            val isVoiceLike = rms > gate && zcr < 0.48
            if (!isVoiceLike) {
                noiseFloorRms = if (rms < noiseFloorRms) {
                    (noiseFloorRms * 0.90 + rms * 0.10).coerceIn(50.0, 900.0)
                } else {
                    (noiseFloorRms * 0.985 + rms * 0.015).coerceIn(50.0, 900.0)
                }
                consecutiveSpeech = 0
                if (preRing.size >= PRE_FRAMES) preRing.removeFirst()
                preRing.addLast(frame)
            } else {
                consecutiveSpeech++
                if (preRing.size >= PRE_FRAMES) preRing.removeFirst()
                preRing.addLast(frame)
                if (consecutiveSpeech >= MIN_SPEECH_FRAMES) {
                    inSpeech = true
                    silenceFrames = 0
                    totalTurnFrames = preRing.size
                    turnBuffer.reset()
                    for (pf in preRing) turnBuffer.write(pf)
                    preRing.clear()
                    val prePcm = turnBuffer.toByteArray()
                    onSpeechStart()
                    onSpeechStartPcm?.invoke(prePcm)
                }
            }
        } else {
            val releaseGate = max(130.0, noiseFloorRms * 1.7)
            val isVoiceLike = rms > releaseGate && zcr < 0.50
            turnBuffer.write(frame)
            totalTurnFrames++
            if (isVoiceLike) {
                silenceFrames = 0
            } else {
                silenceFrames++
            }
            val hitEndOfSpeech = silenceFrames >= (HANGOVER_FRAMES + END_SILENCE_FRAMES)
            val hitMaxLength = totalTurnFrames >= MAX_TURN_FRAMES
            if (hitEndOfSpeech || hitMaxLength) {
                emitCurrentTurn()
            }
        }
    }

    private fun emitCurrentTurn() {
        val bytes = turnBuffer.toByteArray()
        val durSec = bytes.size / (SAMPLE_RATE * 2.0)
        turnBuffer.reset()
        inSpeech = false
        consecutiveSpeech = 0
        silenceFrames = 0
        totalTurnFrames = 0
        if (bytes.size >= FRAME_BYTES * MIN_SPEECH_FRAMES) {
            onTurnComplete(bytes, durSec)
        }
    }
}
