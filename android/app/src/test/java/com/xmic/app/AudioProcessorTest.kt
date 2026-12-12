package com.xmic.app

import com.xmic.app.audio.AudioProcessor
import com.xmic.app.audio.VoiceProfile
import com.xmic.app.net.XMicProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioProcessorTest {

    @Test
    fun noiseGateSilencesQuietSignal() {
        val processor = AudioProcessor(sensitivityThresholdDb = -30f, gain = 1.0f, isMuted = false)
        // Very quiet signal (~ -60 dB)
        val samples = ShortArray(960) { 30 }
        val result = processor.process(samples)

        assertFalse(result.gateOpen)
        assertTrue(result.levelDb < -30f)
        assertEquals(0, samples[0].toInt())
    }

    @Test
    fun noiseGateOpensOnLoudSignalAndAppliesGain() {
        val processor = AudioProcessor(
            sensitivityThresholdDb = -40f,
            gain = 2.0f,
            isMuted = false,
            profile = VoiceProfile.RAW
        )
        // Loud signal (~ -6 dB)
        val samples = ShortArray(960) { 10000 }
        // Run a couple of frames so attack envelope settles near 1.0
        var result = processor.process(samples.copyOf())
        repeat(15) {
            result = processor.process(samples.copyOf())
        }
        val finalBuf = ShortArray(960) { 10000 }
        result = processor.process(finalBuf)

        assertTrue(result.gateOpen)
        assertTrue(finalBuf[959] > 18000)
    }

    @Test
    fun softLimiterCompressesPeaksWithoutExceedingOne() {
        val limited = AudioProcessor.softLimit(1.8)
        assertTrue(limited in 0.85..1.0)
        val negLimited = AudioProcessor.softLimit(-2.5)
        assertTrue(negLimited in -1.0..-0.85)
    }

    @Test
    fun muteZerosAllSamples() {
        val processor = AudioProcessor(sensitivityThresholdDb = -60f, gain = 2.0f, isMuted = true)
        val samples = ShortArray(960) { 12000 }
        val result = processor.process(samples)

        assertFalse(result.gateOpen)
        assertTrue(samples.all { it == 0.toShort() })
    }

    @Test
    fun protocolEncodesValidHeaderAndPayload() {
        val samples = shortArrayOf(1000, -1000, 500)
        val bytes = XMicProtocol.encodeAudioFrame(
            samples = samples,
            sampleCount = 3,
            sampleRateHz = 48000,
            sequence = 42,
            levelDb = -12.5f,
            isMuted = false,
            gateOpen = true
        )

        assertEquals(XMicProtocol.HEADER_SIZE + 6, bytes.size)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals('X'.code.toByte(), bb.get())
        assertEquals('M'.code.toByte(), bb.get())
        assertEquals('I'.code.toByte(), bb.get())
        assertEquals('C'.code.toByte(), bb.get())
        assertEquals(1.toByte(), bb.get()) // version
        assertEquals(XMicProtocol.FLAG_GATE_OPEN.toByte(), bb.get()) // flags
        assertEquals(4800.toShort(), bb.getShort()) // 48000 / 10
        assertEquals(42, bb.getInt()) // sequence
        assertEquals((-1250).toShort(), bb.getShort()) // levelDb * 100
        assertEquals(6.toShort(), bb.getShort()) // payload length
        assertEquals(1000.toShort(), bb.getShort())
        assertEquals((-1000).toShort(), bb.getShort())
        assertEquals(500.toShort(), bb.getShort())
    }
}
