package com.example.data.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

/**
 * Captures 16 kHz PCM audio from the device microphone and fans it out
 * to connected LAN TCP listeners and the VPS Cloud Relay WebSocket.
 */
internal class RoomAudioTransmitterEngine(
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient,
    private val sampleRate: Int,
    private val channelIn: Int,
    private val audioFormat: Int,
    private val getCircleContext: () -> Triple<String, String, String>,
    private val onActiveChanged: (Boolean) -> Unit,
    private val onLocalIpChanged: (String) -> Unit,
    private val onConnectionsCountChanged: (Int) -> Unit,
    private val onDecibelsChanged: (Float) -> Unit,
    private val onStatusChanged: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onLog: (String) -> Unit,
    private val onToggled: (Boolean) -> Unit
) {
    private val lanClients = Collections.synchronizedSet(mutableSetOf<Socket>())
    private var relayWebSocket: WebSocket? = null
    private var serverSocket: ServerSocket? = null
    private var transmitterJob: Job? = null

    @SuppressLint("MissingPermission")
    fun start(context: Context?, port: Int, isAlreadyActive: Boolean) {
        if (isAlreadyActive) return

        transmitterJob = scope.launch(Dispatchers.IO) {
            var audioRecord: AudioRecord? = null
            try {
                serverSocket = ServerSocket(port).apply { reuseAddress = true }
                onActiveChanged(true)

                val myIp = if (context != null) RoomAudioNetworkHelper.getLocalIpAddress(context) else "unknown"
                onLocalIpChanged(myIp)
                onStatusChanged("Transmitter active ($myIp & Cloud Relay)")
                onLog("TRANSMITTER started | IP=$myIp | Port=$port")
                onToggled(true)

                launch(Dispatchers.IO) { acceptLanClientsLoop() }
                launch(Dispatchers.IO) { connectCloudRelayWebSocket() }

                val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelIn, audioFormat)
                val bufferSize = (minBufSize * 2).coerceAtLeast(2048)
                val buffer = ByteArray(bufferSize)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelIn,
                    audioFormat,
                    bufferSize
                )

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    onLog("AudioRecord FAILED to init — mic permission missing?")
                    onError("AudioRecord failed to initialise (mic permission?)")
                    return@launch
                }

                audioRecord.startRecording()
                onLog("Microphone active — streaming to LAN & Cloud...")
                streamMicLoop(audioRecord, buffer)
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Unknown"
                onLog("TRANSMITTER error: $msg")
                onStatusChanged("Transmitter error: $msg")
                onError(msg)
            } finally {
                try {
                    audioRecord?.stop()
                    audioRecord?.release()
                } catch (_: Exception) {}
                stopInternal()
            }
        }
    }

    fun stop() {
        scope.launch(Dispatchers.IO) { stopInternal() }
    }

    private suspend fun acceptLanClientsLoop() {
        while (kotlinx.coroutines.currentCoroutineContext().isActive && serverSocket?.isClosed == false) {
            val clientSocket = try {
                serverSocket?.accept()
            } catch (_: Exception) {
                null
            }
            if (clientSocket != null) {
                val clientIp = clientSocket.inetAddress?.hostAddress ?: "?"
                lanClients.add(clientSocket)
                val count = lanClients.size + (if (relayWebSocket != null) 1 else 0)
                onConnectionsCountChanged(count)
                onLog("LAN client connected from $clientIp ✓")
            }
        }
    }

    private fun connectCloudRelayWebSocket() {
        try {
            val (circleId, deviceName, deviceId) = getCircleContext()
            val wsUrl = RoomAudioNetworkHelper.buildRelayWsUrl("broadcast", circleId, deviceId, deviceName)
            onLog("Connecting to VPS Cloud Relay...")
            val req = Request.Builder().url(wsUrl).build()
            relayWebSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onLog("VPS Cloud Bridge connected (Cellular Relay Ready) ✓")
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onLog("VPS Cloud Bridge notice: ${t.message ?: "reconnecting"}")
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onLog("VPS Cloud Bridge disconnected")
                }
            })
        } catch (e: Exception) {
            onLog("VPS Cloud Bridge notice: ${e.message}")
        }
    }

    private suspend fun streamMicLoop(audioRecord: AudioRecord, buffer: ByteArray) {
        var totalBytesSent = 0L
        var firstChunkLogged = false

        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val bytesRead = audioRecord.read(buffer, 0, buffer.size)
            if (bytesRead > 0) {
                totalBytesSent += bytesRead

                synchronized(lanClients) {
                    val it = lanClients.iterator()
                    while (it.hasNext()) {
                        val client = it.next()
                        try {
                            val out = client.getOutputStream()
                            out.write(buffer, 0, bytesRead)
                            out.flush()
                        } catch (_: Exception) {
                            it.remove()
                            try { client.close() } catch (_: Exception) {}
                        }
                    }
                }

                try {
                    relayWebSocket?.send(buffer.toByteString(0, bytesRead))
                } catch (_: Exception) {}

                onDecibelsChanged(RoomAudioNetworkHelper.calculateDecibels(buffer, bytesRead))
                onConnectionsCountChanged(lanClients.size)

                if (!firstChunkLogged) {
                    onLog("First audio chunk dispatched ($bytesRead bytes) ✓")
                    firstChunkLogged = true
                }
            } else if (bytesRead < 0) {
                onLog("AudioRecord read returned $bytesRead — stopping")
                break
            }
        }
        onLog("Transmitter stopped. Total streamed: ${totalBytesSent / 1024} KB")
    }

    private fun stopInternal() {
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null

        synchronized(lanClients) {
            lanClients.forEach { try { it.close() } catch (_: Exception) {} }
            lanClients.clear()
        }

        try {
            relayWebSocket?.close(1000, "Transmitter stopped")
        } catch (_: Exception) {}
        relayWebSocket = null

        transmitterJob?.cancel()
        transmitterJob = null
        onActiveChanged(false)
        onLocalIpChanged("")
        onConnectionsCountChanged(0)
        onDecibelsChanged(0f)
        onStatusChanged("Transmitter Stopped")
        onToggled(false)
    }
}
