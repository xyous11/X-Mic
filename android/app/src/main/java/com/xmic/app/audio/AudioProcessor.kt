package com.xmic.app.audio

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Real-time audio processor for X Mic.
 *
 * Handles:
 * - RMS dBFS level measurement (-96 dB to 0 dB)
 * - Voice sensitivity (noise gate) with smooth attack/release envelope
 * - Software mic gain boost with soft-clipping protection
 * - Instant mute
 */
class AudioProcessor(
    @Volatile var sensitivityThresholdDb: Float = -42f,
    @Volatile var gain: Float = 1.0f,
    @Volatile var isMuted: Boolean = false
) {
    private var gateEnvelope = 0f
    private var holdFramesRemaining = 0

    data class ProcessResult(
        val levelDb: Float,
        val gateOpen: Boolean
    )

    /**
     * Processes [samples] in-place (16-bit signed mono PCM).
     * Returns the measured input level in dBFS and whether the voice gate is open.
     */
    fun process(samples: ShortArray, count: Int = samples.size): ProcessResult {
        if (count <= 0) {
            return ProcessResult(levelDb = MIN_DB, gateOpen = false)
        }

        val inputDb = computeRmsDb(samples, count)

        if (isMuted) {
            gateEnvelope = 0f
            holdFramesRemaining = 0
            for (i in 0 until count) {
                samples[i] = 0
            }
            return ProcessResult(levelDb = inputDb, gateOpen = false)
        }

        val aboveThreshold = inputDb >= sensitivityThresholdDb
        if (aboveThreshold) {
            holdFramesRemaining = GATE_HOLD_FRAMES
        } else if (holdFramesRemaining > 0) {
            holdFramesRemaining--
        }

        val gateShouldBeOpen = aboveThreshold || holdFramesRemaining > 0
        val targetEnvelope = if (gateShouldBeOpen) 1.0f else 0.0f
        val coeff = if (gateShouldBeOpen) ATTACK_COEFF else RELEASE_COEFF
        val currentGain = gain.coerceIn(0.2f, 4.0f)

        for (i in 0 until count) {
            gateEnvelope += coeff * (targetEnvelope - gateEnvelope)
            val scaled = samples[i] * currentGain * gateEnvelope
            samples[i] = scaled.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        return ProcessResult(levelDb = inputDb, gateOpen = gateShouldBeOpen)
    }

    companion object {
        const val MIN_DB = -96f
        private const val ATTACK_COEFF = 0.25f
        private const val RELEASE_COEFF = 0.03f
        private const val GATE_HOLD_FRAMES = 8 // ~160 ms at 20 ms frames

        fun computeRmsDb(samples: ShortArray, count: Int = samples.size): Float {
            if (count <= 0) return MIN_DB
            var sumSquares = 0.0
            for (i in 0 until count) {
                val norm = samples[i] / 32768.0
                sumSquares += norm * norm
            }
            val rms = sqrt(sumSquares / count)
            if (rms <= 1e-5) return MIN_DB
            return (20.0 * log10(rms)).toFloat().coerceIn(MIN_DB, 0f)
        }
    }
}
