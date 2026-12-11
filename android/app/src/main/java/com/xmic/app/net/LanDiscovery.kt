package com.xmic.app.net

import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Zero-config LAN discovery over UDP broadcast (port 5156).
 * Discovers PC receivers on the same Wi-Fi network and announces this phone.
 */
class LanDiscovery {
    private val _receivers = MutableStateFlow<List<XMicProtocol.DiscoveredPeer>>(emptyList())
    val receivers: StateFlow<List<XMicProtocol.DiscoveredPeer>> = _receivers

    private var job: Job? = null

    fun start(scope: CoroutineScope, streamPort: Int = XMicProtocol.DEFAULT_STREAM_PORT) {
        if (job?.isActive == true) return
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        job = scope.launch(Dispatchers.IO) {
            val known = LinkedHashMap<String, XMicProtocol.DiscoveredPeer>()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(XMicProtocol.DISCOVERY_PORT).apply {
                    broadcast = true
                    soTimeout = 1000
                }
            } catch (_: Exception) {
                // Fallback to ephemeral port if 5156 is already bound
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 1000
                }
            }

            val receiveJob = launch {
                val buf = ByteArray(1024)
                val packet = DatagramPacket(buf, buf.size)
                while (isActive) {
                    try {
                        socket.receive(packet)
                        val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val ip = packet.address?.hostAddress ?: continue
                        val peer = XMicProtocol.parseDiscoveryBeacon(msg, ip)
                        if (peer != null && peer.role == "receiver") {
                            known[ip] = peer
                            pruneAndPublish(known)
                        }
                    } catch (_: Exception) {
                        pruneAndPublish(known)
                    }
                }
            }

            val announceBytes = XMicProtocol.buildDiscoveryBeacon(
                role = "sender",
                deviceName = deviceName,
                port = streamPort
            ).toByteArray(Charsets.UTF_8)

            try {
                while (isActive) {
                    try {
                        val packet = DatagramPacket(
                            announceBytes,
                            announceBytes.size,
                            InetAddress.getByName("255.255.255.255"),
                            XMicProtocol.DISCOVERY_PORT
                        )
                        socket.send(packet)
                    } catch (_: Exception) {
                        // Network may be unavailable temporarily
                    }
                    delay(1500)
                }
            } finally {
                receiveJob.cancel()
                socket.close()
            }
        }
    }

    private fun pruneAndPublish(known: LinkedHashMap<String, XMicProtocol.DiscoveredPeer>) {
        val cutoff = System.currentTimeMillis() - 6000
        val iter = known.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.lastSeenMs < cutoff) {
                iter.remove()
            }
        }
        _receivers.value = known.values.toList()
    }

    fun stop() {
        job?.cancel()
        job = null
        _receivers.value = emptyList()
    }
}
