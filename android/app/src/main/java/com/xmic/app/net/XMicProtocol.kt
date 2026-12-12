package com.xmic.app.net

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Binary framing and LAN discovery protocol for X Mic (XMIC v1).
 */
object XMicProtocol {
    const val DEFAULT_STREAM_PORT = 5155
    const val DISCOVERY_PORT = 5156
    const val CONTROL_PORT = 5157
    const val HEADER_SIZE = 16
    const val PROTOCOL_VERSION: Byte = 1

    private val MAGIC = byteArrayOf('X'.code.toByte(), 'M'.code.toByte(), 'I'.code.toByte(), 'C'.code.toByte())

    const val FLAG_MUTED = 1 shl 0
    const val FLAG_GATE_OPEN = 1 shl 1

    /**
     * Encodes a 16-byte little-endian header followed by [sampleCount] 16-bit PCM samples.
     */
    fun encodeAudioFrame(
        samples: ShortArray,
        sampleCount: Int,
        sampleRateHz: Int,
        sequence: Int,
        levelDb: Float,
        isMuted: Boolean,
        gateOpen: Boolean,
        outBuffer: ByteArray? = null
    ): ByteArray {
        val payloadBytes = sampleCount * 2
        val totalBytes = HEADER_SIZE + payloadBytes
        val bufBytes = if (outBuffer != null && outBuffer.size >= totalBytes) outBuffer else ByteArray(totalBytes)

        val bb = ByteBuffer.wrap(bufBytes, 0, totalBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(MAGIC)
        bb.put(PROTOCOL_VERSION)

        var flags = 0
        if (isMuted) flags = flags or FLAG_MUTED
        if (gateOpen) flags = flags or FLAG_GATE_OPEN
        bb.put(flags.toByte())

        bb.putShort((sampleRateHz / 10).toShort())
        bb.putInt(sequence)
        bb.putShort((levelDb * 100f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        bb.putShort(payloadBytes.toShort())

        for (i in 0 until sampleCount) {
            bb.putShort(samples[i])
        }

        return bufBytes
    }

    fun buildDiscoveryBeacon(
        role: String,
        deviceName: String,
        port: Int = DEFAULT_STREAM_PORT,
        sampleRate: Int = 48000
    ): String {
        return JSONObject().apply {
            put("app", "xmic")
            put("version", 1)
            put("role", role)
            put("deviceName", deviceName)
            put("port", port)
            put("sampleRate", sampleRate)
            put("channels", 1)
        }.toString()
    }

    data class DiscoveredPeer(
        val ip: String,
        val deviceName: String,
        val port: Int,
        val role: String,
        val lastSeenMs: Long
    )

    fun parseDiscoveryBeacon(json: String, senderIp: String, nowMs: Long = System.currentTimeMillis()): DiscoveredPeer? {
        return try {
            val obj = JSONObject(json)
            if (obj.optString("app") != "xmic") return null
            DiscoveredPeer(
                ip = senderIp,
                deviceName = obj.optString("deviceName", senderIp),
                port = obj.optInt("port", DEFAULT_STREAM_PORT),
                role = obj.optString("role", ""),
                lastSeenMs = nowMs
            )
        } catch (_: Exception) {
            null
        }
    }
}
