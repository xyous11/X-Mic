package com.xmic.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

enum class VoiceProfile {
    STUDIO_CLEAN,
    NOISY_ROOM,
    RAW
}

/**
 * Real-time studio voice processor for X Mic.
 *
 * Pipeline (48 kHz mono):
 * 1. DC-offset & 85 Hz High-Pass Filter (removes rumble, AC hum, breath pops)
 * 2. Gentle voice presence boost (~3.5 kHz) for crisp speech clarity
 * 3. Hysteresis Noise Gate (Voice Sensitivity) with smooth attack/release & hold
 * 4. Gain + Soft-Knee Limiter (prevents harsh digital clipping)
 */
class AudioProcessor(
    @Volatile var sensitivityThresholdDb: Float = -52f,
    @Volatile var gain: Float = 1.0f,
    @Volatile var isMuted: Boolean = false,
    @Volatile var profile: VoiceProfile = VoiceProfile.STUDIO_CLEAN,
    sampleRateHz: Int = 48000
) {
    private var gateEnvelope = 0f
    private var holdFramesRemaining = 0
    private var gateIsOpen = false

    // 2nd-order Butterworth High-Pass Filter state (85 Hz / 120 Hz)
    private var hpfX1 = 0.0
    private var hpfX2 = 0.0
    private var hpfY1 = 0.0
    private var hpfY2 = 0.0

    // Presence peaking EQ state (~3.5 kHz, +2.5 dB)
    private var eqX1 = 0.0
    private var eqX2 = 0.0
    private var eqY1 = 0.0
    private var eqY2 = 0.0

    private val sr = sampleRateHz.toDouble()

    data class ProcessResult(
        val levelDb: Float,
        val gateOpen: Boolean
    )

    fun process(samples: ShortArray, count: Int = samples.size): ProcessResult {
        if (count <= 0) {
            return ProcessResult(levelDb = MIN_DB, gateOpen = false)
        }

        val currentProfile = profile

        // 1. Pre-filter (HPF + Presence EQ) before measuring voice level so low rumble doesn't false-trigger the gate
        if (currentProfile != VoiceProfile.RAW) {
            val hpfCutoff = if (currentProfile == VoiceProfile.NOISY_ROOM) 120.0 else 85.0
            applyHighPass(samples, count, hpfCutoff)
            if (currentProfile == VoiceProfile.STUDIO_CLEAN) {
                applyPresenceBoost(samples, count)
            }
        }

        val inputDb = computeRmsDb(samples, count)

        if (isMuted) {
            gateEnvelope = 0f
            holdFramesRemaining = 0
            gateIsOpen = false
            for (i in 0 until count) {
                samples[i] = 0
            }
            return ProcessResult(levelDb = inputDb, gateOpen = false)
        }

        // 2. Hysteresis Noise Gate: open at threshold, close at threshold - 6 dB
        val openThresh = sensitivityThresholdDb
        val closeThresh = (sensitivityThresholdDb - 6f).coerceAtLeast(MIN_DB)

        if (inputDb >= openThresh) {
            gateIsOpen = true
            holdFramesRemaining = if (currentProfile == VoiceProfile.NOISY_ROOM) 8 else 14
        } else if (gateIsOpen && inputDb >= closeThresh) {
            holdFramesRemaining = 8
        } else if (holdFramesRemaining > 0) {
            holdFramesRemaining--
        } else {
            gateIsOpen = false
        }

        val targetEnvelope = if (gateIsOpen) 1.0f else 0.0f
        val coeff = if (gateIsOpen) ATTACK_COEFF else RELEASE_COEFF
        val currentGain = gain.coerceIn(0.2f, 4.0f)

        // 3. Apply smooth gate envelope, gain, and soft-knee limiter
        for (i in 0 until count) {
            gateEnvelope += coeff * (targetEnvelope - gateEnvelope)
            val norm = (samples[i] / 32768.0) * currentGain * gateEnvelope
            val limited = softLimit(norm)
            samples[i] = (limited * 32767.0).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

        return ProcessResult(levelDb = inputDb, gateOpen = gateIsOpen)
    }

    private fun applyHighPass(samples: ShortArray, count: Int, cutoffHz: Double) {
        val omega = 2.0 * PI * cutoffHz / sr
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * 0.7071)

        val b0 = (1.0 + cs) / 2.0
        val b1 = -(1.0 + cs)
        val b2 = (1.0 + cs) / 2.0
        val a0 = 1.0 + alpha
        val a1 = -2.0 * cs
        val a2 = 1.0 - alpha

        val nb0 = b0 / a0
        val nb1 = b1 / a0
        val nb2 = b2 / a0
        val na1 = a1 / a0
        val na2 = a2 / a0

        for (i in 0 until count) {
            val x = samples[i].toDouble()
            val y = nb0 * x + nb1 * hpfX1 + nb2 * hpfX2 - na1 * hpfY1 - na2 * hpfY2
            hpfX2 = hpfX1
            hpfX1 = x
            hpfY2 = hpfY1
            hpfY1 = y
            samples[i] = y.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun applyPresenceBoost(samples: ShortArray, count: Int) {
        // Gentle +2.5 dB peaking EQ at 3500 Hz, Q = 1.0
        val omega = 2.0 * PI * 3500.0 / sr
        val sn = sin(omega)
        val cs = cos(omega)
        val a = 1.155 // 10^(2.5/40)
        val alpha = sn / (2.0 * 1.0)

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cs
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cs
        val a2 = 1.0 - alpha / a

        val nb0 = b0 / a0
        val nb1 = b1 / a0
        val nb2 = b2 / a0
        val na1 = a1 / a0
        val na2 = a2 / a0

        for (i in 0 until count) {
            val x = samples[i].toDouble()
            val y = nb0 * x + nb1 * eqX1 + nb2 * eqX2 - na1 * eqY1 - na2 * eqY2
            eqX2 = eqX1
            eqX1 = x
            eqY2 = eqY1
            eqY1 = y
            samples[i] = y.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    companion object {
        const val MIN_DB = -96f
        private const val ATTACK_COEFF = 0.05f
        private const val RELEASE_COEFF = 0.0015f

        fun softLimit(sampleNorm: Double): Double {
            val absVal = kotlin.math.abs(sampleNorm)
            if (absVal <= 0.85) return sampleNorm
            // Smooth tanh compression above 0.85 so loud peaks never harsh-clip
            val excess = absVal - 0.85
            val compressed = 0.85 + 0.15 * tanh(excess / 0.15)
            return if (sampleNorm < 0) -compressed else compressed
        }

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
