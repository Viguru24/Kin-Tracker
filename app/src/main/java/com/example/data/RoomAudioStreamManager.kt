package com.example.data

import android.content.Context
import android.media.AudioFormat
import android.os.Build
import com.example.data.audio.RoomAudioListenerEngine
import com.example.data.audio.RoomAudioNetworkHelper
import com.example.data.audio.RoomAudioTransmitterEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * RoomAudioStreamManager
 *
 * Provides a private, one-way audio feed between a Room Transmitter device (baby monitor)
 * and a Parent Listener device over Direct LAN Wi-Fi or VPS Cloud Relay.
 */
object RoomAudioStreamManager {

    private const val SAMPLE_RATE = 16000
    private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
    private const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
    private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    const val DEFAULT_PORT = 18884

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _isTransmitterActive = MutableStateFlow(false)
    val isTransmitterActive = _isTransmitterActive.asStateFlow()

    private val _transmitterLocalIp = MutableStateFlow("")
    val transmitterLocalIp = _transmitterLocalIp.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening = _isListening.asStateFlow()

    private val _currentDecibels = MutableStateFlow(0f)
    val currentDecibels = _currentDecibels.asStateFlow()

    private val _statusMessage = MutableStateFlow("Idle")
    val statusMessage = _statusMessage.asStateFlow()

    private val _activeConnectionsCount = MutableStateFlow(0)
    val activeConnectionsCount = _activeConnectionsCount.asStateFlow()

    private val _activeListeningMemberId = MutableStateFlow<String?>(null)
    val activeListeningMemberId = _activeListeningMemberId.asStateFlow()

    private val _latestDiscoveredIp = MutableStateFlow("")
    val latestDiscoveredIp = _latestDiscoveredIp.asStateFlow()

    private val _activeTransmittingMembers = MutableStateFlow<Set<String>>(emptySet())
    val activeTransmittingMembers = _activeTransmittingMembers.asStateFlow()

    private val _activeTransport = MutableStateFlow("Idle")
    val activeTransport = _activeTransport.asStateFlow()

    private val _bytesReceived = MutableStateFlow(0L)
    val bytesReceived = _bytesReceived.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError = _lastError.asStateFlow()

    private val _diagnosticLog = MutableStateFlow<List<String>>(emptyList())
    val diagnosticLog = _diagnosticLog.asStateFlow()

    private val _isToneTestActive = MutableStateFlow(false)
    val isToneTestActive = _isToneTestActive.asStateFlow()

    private var activeCircleId: String = AppConfig.DEFAULT_GROUP_SYNC_TOKEN
    private var myDeviceName: String = "KinDevice"
    private var myDeviceId: String = "device_${Build.MODEL.replace(" ", "_")}"

    var onTransmitterToggled: ((Boolean) -> Unit)? = null

    private val memberIpRegistry = ConcurrentHashMap<String, String>()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    private val transmitterEngine by lazy {
        RoomAudioTransmitterEngine(
            scope = scope,
            httpClient = httpClient,
            sampleRate = SAMPLE_RATE,
            channelIn = CHANNEL_IN,
            audioFormat = AUDIO_FORMAT,
            getCircleContext = { Triple(activeCircleId, myDeviceName, myDeviceId) },
            onActiveChanged = { _isTransmitterActive.value = it },
            onLocalIpChanged = { _transmitterLocalIp.value = it },
            onConnectionsCountChanged = { _activeConnectionsCount.value = it },
            onDecibelsChanged = { _currentDecibels.value = it },
            onStatusChanged = { _statusMessage.value = it },
            onError = { _lastError.value = it },
            onLog = { appendLog(it) },
            onToggled = { onTransmitterToggled?.invoke(it) }
        )
    }

    private val listenerEngine by lazy {
        RoomAudioListenerEngine(
            scope = scope,
            httpClient = httpClient,
            sampleRate = SAMPLE_RATE,
            channelOut = CHANNEL_OUT,
            audioFormat = AUDIO_FORMAT,
            getCircleContext = { Triple(activeCircleId, myDeviceName, myDeviceId) },
            onListeningChanged = { _isListening.value = it },
            onActiveMemberChanged = { _activeListeningMemberId.value = it },
            onTransportChanged = { _activeTransport.value = it },
            onStatusChanged = { _statusMessage.value = it },
            onBytesReceived = { _bytesReceived.value = it },
            onDecibelsChanged = { _currentDecibels.value = it },
            onError = { _lastError.value = it },
            onLog = { appendLog(it) },
            onToneTestChanged = { _isToneTestActive.value = it }
        )
    }

    fun setCircleContext(circleId: String, deviceName: String = "", deviceId: String = "") {
        if (circleId.isNotBlank()) activeCircleId = circleId
        if (deviceName.isNotBlank()) myDeviceName = deviceName
        if (deviceId.isNotBlank()) myDeviceId = deviceId
    }

    private fun appendLog(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.UK).format(Date())
        _diagnosticLog.value = (_diagnosticLog.value + "[$ts] $msg").takeLast(20)
    }

    /** Public entry-point so the UI layer can write events (e.g. permission denied) into the same log. */
    fun appendDiagLog(msg: String) = appendLog(msg)

    fun playTestTone(context: Context) {
        listenerEngine.playTestTone(context, _isToneTestActive.value)
    }

    fun registerMemberIp(memberId: String, ip: String, memberName: String = "", isTransmitting: Boolean = false) {
        if (ip.isNotBlank() && ip != "0.0.0.0" && ip != "127.0.0.1") {
            memberIpRegistry[memberId] = ip
            if (isTransmitting) {
                _latestDiscoveredIp.value = ip
            }
            if (memberName.isNotBlank()) {
                val clean = memberName.lowercase().replace(Regex("\\s*\\(.*?\\)"), "").trim()
                memberIpRegistry[clean] = ip
            }
        }
    }

    fun registerMemberAudioState(memberId: String, ip: String, isTransmitting: Boolean, memberName: String = "") {
        if (ip.isNotBlank() && ip != "0.0.0.0" && ip != "127.0.0.1") {
            registerMemberIp(memberId, ip, memberName, isTransmitting)
        }
        val cleanName = memberName.lowercase().replace(Regex("\\s*\\(.*?\\)"), "").trim()
        val currentSet = _activeTransmittingMembers.value.toMutableSet()
        if (isTransmitting) {
            currentSet.add(memberId)
            if (cleanName.isNotBlank()) currentSet.add(cleanName)
        } else {
            currentSet.remove(memberId)
            if (cleanName.isNotBlank()) currentSet.remove(cleanName)
            if (_latestDiscoveredIp.value == ip) {
                _latestDiscoveredIp.value = ""
            }
        }
        _activeTransmittingMembers.value = currentSet
    }

    fun isMemberTransmitting(memberId: String, memberName: String = ""): Boolean {
        val cleanName = memberName.lowercase().replace(Regex("\\s*\\(.*?\\)"), "").trim()
        val set = _activeTransmittingMembers.value
        return set.contains(memberId) || (cleanName.isNotBlank() && set.contains(cleanName))
    }

    fun getMemberIp(memberId: String, memberName: String = ""): String? {
        val clean = memberName.lowercase().replace(Regex("\\s*\\(.*?\\)"), "").trim()
        return memberIpRegistry[memberId] ?: memberIpRegistry[clean] ?: memberIpRegistry[memberName.lowercase().trim()]
    }

    fun startTransmitter(context: Context? = null, port: Int = DEFAULT_PORT) {
        transmitterEngine.start(context, port, _isTransmitterActive.value)
    }

    fun stopTransmitter() {
        transmitterEngine.stop()
    }

    fun startListeningToMember(context: Context? = null, memberId: String, memberName: String, port: Int = DEFAULT_PORT) {
        listenerEngine.startListeningWithDiscovery(
            context = context,
            memberId = memberId,
            memberName = memberName,
            port = port,
            isAlreadyListening = _isListening.value,
            resolveIp = {
                var targetIp = getMemberIp(memberId, memberName)
                if (targetIp.isNullOrBlank() || targetIp == "127.0.0.1") {
                    _statusMessage.value = "Discovering ${memberName.substringBefore(" ")}'s audio beacon..."
                    val autoDiscovered = discoverActiveBeaconIp(context, port)
                    if (!autoDiscovered.isNullOrBlank()) {
                        targetIp = autoDiscovered
                        registerMemberIp(memberId, autoDiscovered, memberName)
                    }
                }
                if (!targetIp.isNullOrBlank()) targetIp else "127.0.0.1"
            }
        )
    }

    suspend fun discoverActiveBeaconIp(context: Context?, port: Int = DEFAULT_PORT): String? {
        return RoomAudioNetworkHelper.discoverActiveBeaconIp(
            context = context,
            port = port,
            onStatus = { _statusMessage.value = it },
            onDiscovered = { result ->
                _latestDiscoveredIp.value = result
                appendLog("Auto-discovered active audio beacon at $result ✓")
            }
        )
    }

    fun startListening(context: Context? = null, hostIp: String, port: Int = DEFAULT_PORT) {
        listenerEngine.startListening(context, null, hostIp, port, "Room Audio", _isListening.value)
    }

    fun stopListening() {
        listenerEngine.stopListening()
    }

    fun getLocalIpAddress(context: Context): String {
        return RoomAudioNetworkHelper.getLocalIpAddress(context)
    }
}
