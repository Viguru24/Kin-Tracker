package com.example.data.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Connects to a remote Room Transmitter over Direct LAN Wi-Fi or VPS Cloud Relay
 * and plays the 16 kHz PCM stream through [AudioTrack], plus diagnostic tone testing.
 */
internal class RoomAudioListenerEngine(
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient,
    private val sampleRate: Int,
    private val channelOut: Int,
    private val audioFormat: Int,
    private val getCircleContext: () -> Triple<String, String, String>,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onActiveMemberChanged: (String?) -> Unit,
    private val onTransportChanged: (String) -> Unit,
    private val onStatusChanged: (String) -> Unit,
    private val onBytesReceived: (Long) -> Unit,
    private val onDecibelsChanged: (Float) -> Unit,
    private val onError: (String) -> Unit,
    private val onLog: (String) -> Unit,
    private val onToneTestChanged: (Boolean) -> Unit
) {
    private var listenerJob: Job? = null
    private var listenerSocket: Socket? = null
    private var listenerWebSocket: WebSocket? = null

    fun startListening(
        context: Context?,
        memberId: String?,
        hostIp: String,
        port: Int,
        memberName: String,
        isAlreadyListening: Boolean
    ) {
        if (isAlreadyListening) return
        if (memberId != null) onActiveMemberChanged(memberId)

        listenerJob = scope.launch(Dispatchers.IO) {
            connectAndStream(context, hostIp, port, memberName)
        }
    }

    fun startListeningWithDiscovery(
        context: Context?,
        memberId: String,
        memberName: String,
        port: Int,
        isAlreadyListening: Boolean,
        resolveIp: suspend () -> String
    ) {
        if (isAlreadyListening) return
        onActiveMemberChanged(memberId)

        listenerJob = scope.launch(Dispatchers.IO) {
            val finalIp = resolveIp()
            connectAndStream(context, finalIp, port, memberName)
        }
    }

    fun stopListening() {
        scope.launch(Dispatchers.IO) {
            try { listenerSocket?.close() } catch (_: Exception) {}
            try { listenerWebSocket?.close(1000, "Stopped listening") } catch (_: Exception) {}
            listenerSocket = null
            listenerWebSocket = null
            listenerJob?.cancel()
            listenerJob = null
            onListeningChanged(false)
            onActiveMemberChanged(null)
            onDecibelsChanged(0f)
            onTransportChanged("Idle")
            onStatusChanged("Stopped Listening")
        }
    }

    fun playTestTone(context: Context, isAlreadyActive: Boolean) {
        if (isAlreadyActive) return
        onToneTestChanged(true)
        onLog("TEST TONE started — 440 Hz for 2s")
        scope.launch(Dispatchers.IO) {
            var audioTrack: AudioTrack? = null
            var audioManager: AudioManager? = null
            var audioFocusRequest: AudioFocusRequest? = null
            try {
                val numSamples = sampleRate * 2
                val buffer = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    buffer[i] = (Short.MAX_VALUE * kotlin.math.sin(2 * Math.PI * i * 440.0 / sampleRate)).toInt().toShort()
                }
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManager = am
                am?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(attrs)
                            .setOnAudioFocusChangeListener {}
                            .build()
                        audioFocusRequest = req
                        it.requestAudioFocus(req)
                    } else {
                        @Suppress("DEPRECATION")
                        it.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    }
                    val maxVol = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val curVol = it.getStreamVolume(AudioManager.STREAM_MUSIC)
                    onLog("STREAM_MUSIC vol: $curVol / $maxVol | mode=${it.mode} | speaker=${it.isSpeakerphoneOn}")
                    if (curVol == 0) {
                        it.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.8f).toInt(), 0)
                        onLog("Volume was 0 — raised to ${(maxVol * 0.8f).toInt()}")
                    }
                }

                onLog("AudioTrack state=${audioTrack.state} (1=INIT OK)")
                audioTrack.play()
                onLog("AudioTrack playing — writing ${buffer.size} samples")

                val chunkSize = minBuf / 2
                var offset = 0
                while (offset < buffer.size) {
                    val end = minOf(offset + chunkSize, buffer.size)
                    audioTrack.write(buffer, offset, end - offset)
                    offset = end
                }
                audioTrack.stop()
                onLog("TEST TONE complete — did you hear it?")
            } catch (e: Exception) {
                onLog("TEST TONE error: ${e.message}")
                onError("Tone test error: ${e.message}")
            } finally {
                try { audioTrack?.release() } catch (_: Exception) {}
                abandonAudioFocus(audioManager, audioFocusRequest)
                onToneTestChanged(false)
            }
        }
    }

    private suspend fun connectAndStream(context: Context?, hostIp: String, port: Int, memberName: String) =
        withContext(Dispatchers.IO) {
            var audioTrack: AudioTrack? = null
            var audioManager: AudioManager? = null
            var audioFocusRequest: AudioFocusRequest? = null
            var previousSpeaker = false
            var previousMode = AudioManager.MODE_NORMAL
            var totalBytes = 0L
            onBytesReceived(0L)

            try {
                onListeningChanged(true)
                val minBufSize = AudioTrack.getMinBufferSize(sampleRate, channelOut, audioFormat)
                val bufferSize = (minBufSize * 2).coerceAtLeast(2048)
                val buffer = ByteArray(bufferSize)

                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(audioFormat)
                    .setChannelMask(channelOut)
                    .build()
                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                if (context != null) {
                    audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    audioManager?.let { am ->
                        previousMode = am.mode
                        previousSpeaker = am.isSpeakerphoneOn
                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                                .setAudioAttributes(audioAttributes)
                                .setAcceptsDelayedFocusGain(false)
                                .setOnAudioFocusChangeListener {}
                                .build()
                            audioFocusRequest = focusReq
                            am.requestAudioFocus(focusReq)
                        } else {
                            @Suppress("DEPRECATION")
                            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                        }
                        am.mode = AudioManager.MODE_NORMAL
                        am.isSpeakerphoneOn = true
                        if (curVol == 0) {
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.8f).toInt(), 0)
                        }
                    }
                }

                var connectedViaLan = false
                val isLanCandidate = hostIp.isNotBlank() && hostIp != "127.0.0.1" && hostIp != "cloud" &&
                    (hostIp.startsWith("192.168.") || hostIp.startsWith("10.") || hostIp.startsWith("172."))

                if (isLanCandidate) {
                    val lanResult = streamOverLan(audioTrack, buffer, hostIp, port, memberName, totalBytes)
                    connectedViaLan = lanResult.first
                    totalBytes = lanResult.second
                }

                if (!connectedViaLan && isActive) {
                    streamOverCloudRelay(audioTrack, memberName, totalBytes)
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Unknown error"
                onLog("ERROR: $msg")
                onError(msg)
                onStatusChanged("Connection ended: $msg")
            } finally {
                onLog("Cleaning up listener. Total bytes received: $totalBytes")
                try {
                    audioManager?.let { am ->
                        am.isSpeakerphoneOn = previousSpeaker
                        am.mode = previousMode
                        abandonAudioFocus(am, audioFocusRequest)
                    }
                } catch (_: Exception) {}
                try { audioTrack?.stop(); audioTrack?.release() } catch (_: Exception) {}
                try { listenerSocket?.close() } catch (_: Exception) {}
                try { listenerWebSocket?.close(1000, "Listener stopped") } catch (_: Exception) {}
                listenerSocket = null
                listenerWebSocket = null
                onListeningChanged(false)
                onActiveMemberChanged(null)
                onDecibelsChanged(0f)
                onTransportChanged("Idle")
            }
        }

    private suspend fun streamOverLan(
        audioTrack: AudioTrack,
        buffer: ByteArray,
        hostIp: String,
        port: Int,
        memberName: String,
        initialBytes: Long
    ): Pair<Boolean, Long> {
        var totalBytes = initialBytes
        return try {
            onLog("Trying Direct Wi-Fi connection ($hostIp:$port)...")
            onStatusChanged("Connecting to ${memberName.substringBefore(" ")} via Wi-Fi...")
            val socket = Socket()
            listenerSocket = socket
            socket.connect(InetSocketAddress(hostIp, port), 1800)
            onTransportChanged("Direct Wi-Fi")
            onLog("Connected via Direct Wi-Fi ✓")
            onStatusChanged("Listening Live to ${memberName.substringBefore(" ")} (Wi-Fi)")

            audioTrack.play()
            val inputStream = socket.getInputStream()
            var firstChunkLogged = false

            while (kotlinx.coroutines.currentCoroutineContext().isActive && !socket.isClosed && socket.isConnected) {
                val bytesRead = inputStream.read(buffer, 0, buffer.size)
                if (bytesRead > 0) {
                    audioTrack.write(buffer, 0, bytesRead)
                    totalBytes += bytesRead
                    onBytesReceived(totalBytes)
                    onDecibelsChanged(RoomAudioNetworkHelper.calculateDecibels(buffer, bytesRead))
                    if (!firstChunkLogged) {
                        onLog("First chunk received via Direct Wi-Fi: $bytesRead bytes ✓")
                        firstChunkLogged = true
                    }
                } else if (bytesRead < 0) {
                    onLog("Direct Wi-Fi stream ended")
                    break
                }
            }
            true to totalBytes
        } catch (e: Exception) {
            onLog("Direct Wi-Fi unreachable (${e.message}) — switching to VPS Cloud Relay...")
            try { listenerSocket?.close() } catch (_: Exception) {}
            listenerSocket = null
            false to totalBytes
        }
    }

    private suspend fun streamOverCloudRelay(
        audioTrack: AudioTrack,
        memberName: String,
        initialBytes: Long
    ) {
        var totalBytes = initialBytes
        onTransportChanged("VPS Cloud Relay")
        onStatusChanged("Connecting to VPS Cloud Relay...")
        val (circleId, deviceName, deviceId) = getCircleContext()
        val cleanCircle = circleId.replace(Regex("[^a-zA-Z0-9_]"), "").ifBlank { "default_circle" }
        onLog("Connecting to VPS Cloud Relay (circle: $cleanCircle)...")

        val wsUrl = RoomAudioNetworkHelper.buildRelayWsUrl("listen", circleId, deviceId, deviceName)
        val req = Request.Builder().url(wsUrl).build()

        audioTrack.play()
        val streamFinished = CompletableDeferred<Unit>()

        listenerWebSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            var firstChunk = false

            override fun onOpen(webSocket: WebSocket, response: Response) {
                onLog("VPS Cloud Relay connected ✓ (Cellular Stream Live)")
                onStatusChanged("Listening Live to ${memberName.substringBefore(" ")} (Cloud Relay)")
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val arr = bytes.toByteArray()
                if (arr.isNotEmpty()) {
                    audioTrack.write(arr, 0, arr.size)
                    totalBytes += arr.size
                    onBytesReceived(totalBytes)
                    onDecibelsChanged(RoomAudioNetworkHelper.calculateDecibels(arr, arr.size))
                    if (!firstChunk) {
                        onLog("First chunk received via Cloud Relay: ${arr.size} bytes ✓")
                        firstChunk = true
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onLog("VPS Cloud Relay notice: ${t.message}")
                onError("Cloud Relay: ${t.message}")
                if (!streamFinished.isCompleted) streamFinished.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onLog("VPS Cloud Relay ended ($code: $reason)")
                if (!streamFinished.isCompleted) streamFinished.complete(Unit)
            }
        })

        try {
            streamFinished.await()
        } catch (_: CancellationException) {}
    }

    private fun abandonAudioFocus(audioManager: AudioManager?, audioFocusRequest: AudioFocusRequest?) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager?.abandonAudioFocus(null)
            }
        } catch (_: Exception) {}
    }
}
