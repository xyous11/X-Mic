package com.xmic.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.xmic.app.audio.AudioProcessor
import com.xmic.app.audio.VoiceProfile
import com.xmic.app.net.XMicProtocol
import com.xmic.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

enum class TransportMode {
    WIFI_UDP,
    WIFI_TCP,
    USB_ADB
}

data class MicState(
    val isStreaming: Boolean = false,
    val isMuted: Boolean = false,
    val levelDb: Float = AudioProcessor.MIN_DB,
    val gateOpen: Boolean = false,
    val sensitivityDb: Float = -42f,
    val gain: Float = 1.0f,
    val profile: VoiceProfile = VoiceProfile.STUDIO_CLEAN,
    val statusText: String = "Ready",
    val targetIp: String = "",
    val targetPort: Int = XMicProtocol.DEFAULT_STREAM_PORT,
    val transportMode: TransportMode = TransportMode.WIFI_UDP
)

class MicStreamService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var streamJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val ip = intent.getStringExtra(EXTRA_IP).orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, XMicProtocol.DEFAULT_STREAM_PORT)
                val modeName = intent.getStringExtra(EXTRA_MODE) ?: TransportMode.WIFI_UDP.name
                val mode = runCatching { TransportMode.valueOf(modeName) }.getOrDefault(TransportMode.WIFI_UDP)
                startStreaming(ip, port, mode)
            }
            ACTION_TOGGLE_MUTE -> {
                val nextMuted = !processor.isMuted
                processor.isMuted = nextMuted
                _state.value = _state.value.copy(isMuted = nextMuted)
                updateNotification()
            }
            ACTION_STOP -> {
                stopStreaming()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startStreaming(ip: String, port: Int, mode: TransportMode) {
        if (streamJob?.isActive == true) {
            streamJob?.cancel()
        }

        _state.value = _state.value.copy(
            isStreaming = true,
            targetIp = ip,
            targetPort = port,
            transportMode = mode,
            statusText = when (mode) {
                TransportMode.USB_ADB -> "Waiting for USB (adb forward tcp:$port tcp:$port)..."
                TransportMode.WIFI_TCP -> "Connecting TCP to $ip:$port..."
                TransportMode.WIFI_UDP -> "Streaming UDP to $ip:$port"
            }
        )

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        streamJob = serviceScope.launch {
            val sampleRate = SAMPLE_RATE
            val frameSamples = sampleRate / 50 // 20 ms = 960 samples
            val minBufBytes = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(frameSamples * 2 * 4)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                _state.value = _state.value.copy(isStreaming = false, statusText = "Mic init failed")
                recorder.release()
                stopSelf()
                return@launch
            }

            val noiseSuppressor = if (NoiseSuppressor.isAvailable()) {
                runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
            } else null
            val echoCanceler = if (AcousticEchoCanceler.isAvailable()) {
                runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
            } else null

            val sampleBuf = ShortArray(frameSamples)
            val packetBuf = ByteArray(XMicProtocol.HEADER_SIZE + frameSamples * 2)
            var sequence = 0

            var udpSocket: DatagramSocket? = null
            var udpAddr: InetAddress? = null
            var tcpSocket: Socket? = null
            var tcpServer: ServerSocket? = null
            var tcpOut: OutputStream? = null

            try {
                when (mode) {
                    TransportMode.WIFI_UDP -> {
                        udpSocket = DatagramSocket()
                        udpAddr = InetAddress.getByName(ip)
                    }
                    TransportMode.WIFI_TCP -> {
                        tcpSocket = Socket(ip, port).apply { tcpNoDelay = true }
                        tcpOut = tcpSocket.getOutputStream()
                        _state.value = _state.value.copy(statusText = "Connected TCP to $ip:$port")
                    }
                    TransportMode.USB_ADB -> {
                        tcpServer = ServerSocket(port)
                        val client = tcpServer.accept().apply { tcpNoDelay = true }
                        tcpSocket = client
                        tcpOut = client.getOutputStream()
                        _state.value = _state.value.copy(statusText = "USB Connected")
                    }
                }

                recorder.startRecording()
                while (isActive) {
                    val read = recorder.read(sampleBuf, 0, frameSamples)
                    if (read <= 0) continue

                    val res = processor.process(sampleBuf, read)
                    val frame = XMicProtocol.encodeAudioFrame(
                        samples = sampleBuf,
                        sampleCount = read,
                        sampleRateHz = sampleRate,
                        sequence = sequence++,
                        levelDb = res.levelDb,
                        isMuted = processor.isMuted,
                        gateOpen = res.gateOpen,
                        outBuffer = packetBuf
                    )
                    val totalBytes = XMicProtocol.HEADER_SIZE + read * 2

                    if (mode == TransportMode.WIFI_UDP && udpSocket != null && udpAddr != null) {
                        udpSocket.send(DatagramPacket(frame, totalBytes, udpAddr, port))
                    } else if (tcpOut != null) {
                        tcpOut.write(frame, 0, totalBytes)
                    }

                    _state.value = _state.value.copy(
                        levelDb = res.levelDb,
                        gateOpen = res.gateOpen,
                        isMuted = processor.isMuted
                    )
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    statusText = "Disconnected: ${e.message ?: "Stream error"}"
                )
            } finally {
                runCatching { recorder.stop() }
                runCatching { noiseSuppressor?.release() }
                runCatching { echoCanceler?.release() }
                recorder.release()
                runCatching { udpSocket?.close() }
                runCatching { tcpOut?.close() }
                runCatching { tcpSocket?.close() }
                runCatching { tcpServer?.close() }
                _state.value = _state.value.copy(
                    isStreaming = false,
                    levelDb = AudioProcessor.MIN_DB,
                    gateOpen = false
                )
            }
        }
    }

    private fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
        _state.value = _state.value.copy(
            isStreaming = false,
            levelDb = AudioProcessor.MIN_DB,
            gateOpen = false,
            statusText = "Ready"
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun updateNotification() {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muteIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MicStreamService::class.java).apply { action = ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, MicStreamService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muted = processor.isMuted
        val muteLabel = if (muted) "Unmute" else "Mute"
        val status = if (muted) "Microphone Muted" else _state.value.statusText

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("X Mic Active")
            .setContentText(status)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, muteLabel, muteIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "X Mic Streaming",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows X Mic connection status and quick mute controls"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopStreaming()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val SAMPLE_RATE = 48000
        private const val CHANNEL_ID = "xmic_stream_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.xmic.app.ACTION_START"
        const val ACTION_STOP = "com.xmic.app.ACTION_STOP"
        const val ACTION_TOGGLE_MUTE = "com.xmic.app.ACTION_TOGGLE_MUTE"

        const val EXTRA_IP = "extra_ip"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_MODE = "extra_mode"

        val processor = AudioProcessor()
        private val _state = MutableStateFlow(MicState())
        val state: StateFlow<MicState> = _state

        fun setSensitivityDb(db: Float) {
            processor.sensitivityThresholdDb = db
            _state.value = _state.value.copy(sensitivityDb = db)
        }

        fun setGain(gain: Float) {
            processor.gain = gain
            _state.value = _state.value.copy(gain = gain)
        }

        fun setMuted(muted: Boolean) {
            processor.isMuted = muted
            _state.value = _state.value.copy(isMuted = muted)
        }

        fun setProfile(profile: VoiceProfile) {
            processor.profile = profile
            _state.value = _state.value.copy(profile = profile)
        }
    }
}
