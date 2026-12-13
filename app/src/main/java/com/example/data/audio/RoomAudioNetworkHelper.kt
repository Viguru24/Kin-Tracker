package com.example.data.audio

import android.content.Context
import android.net.wifi.WifiManager
import android.text.format.Formatter
import com.example.data.AppConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URLEncoder
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Pure and network-discovery helpers for [com.example.data.RoomAudioStreamManager]:
 * PCM decibel metering, LAN IP resolution, subnet beacon scanning, and relay URL formatting.
 */
internal object RoomAudioNetworkHelper {

    fun buildRelayWsUrl(
        role: String,
        circleId: String,
        deviceId: String,
        deviceName: String
    ): String {
        val cleanCircle = circleId.replace(Regex("[^a-zA-Z0-9_]"), "").ifBlank { "default_circle" }
        val effectiveMemberId = deviceId.ifBlank { "device_member" }
        return "${AppConfig.AUDIO_RELAY_WS_URL}?role=$role&circleId=$cleanCircle" +
            "&memberId=${URLEncoder.encode(effectiveMemberId, "UTF-8")}" +
            "&memberName=${URLEncoder.encode(deviceName, "UTF-8")}"
    }

    fun calculateDecibels(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        val sampleCount = length / 2
        if (sampleCount == 0) return 0f

        for (i in 0 until length - 1 step 2) {
            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            val signedSample = if (sample >= 32768) sample - 65536 else sample
            sum += (signedSample * signedSample).toDouble()
        }

        val rms = sqrt(sum / sampleCount)
        if (rms <= 0) return 0f

        val db = (20 * log10(rms / 32767.0) + 90.0).toFloat()
        return db.coerceIn(0f, 100f)
    }

    fun getLocalIpAddress(context: Context): String {
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiInfo = wifiManager?.connectionInfo
            if (wifiInfo != null && wifiInfo.ipAddress != 0) {
                @Suppress("DEPRECATION")
                val ip = Formatter.formatIpAddress(wifiInfo.ipAddress)
                if (ip != "0.0.0.0" && ip.isNotBlank() && ip != "127.0.0.1") return ip
            }
        } catch (_: Exception) {}

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            val candidateIps = mutableListOf<String>()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val ifaceLower = iface.name.lowercase()
                if (isCellularInterface(ifaceLower)) continue

                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val hostAddress = addr.hostAddress ?: ""
                        if (hostAddress.isNotBlank() && hostAddress != "127.0.0.1" && hostAddress != "0.0.0.0") {
                            val isLanInterface = ifaceLower.contains("wlan") ||
                                ifaceLower.contains("ap") ||
                                ifaceLower.contains("eth")
                            if (isLanInterface || hostAddress.startsWith("192.168.") || hostAddress.startsWith("172.")) {
                                return hostAddress
                            }
                            candidateIps.add(hostAddress)
                        }
                    }
                }
            }
            if (candidateIps.isNotEmpty()) {
                return candidateIps.first()
            }
        } catch (_: Exception) {}

        return "127.0.0.1"
    }

    suspend fun discoverActiveBeaconIp(
        context: Context?,
        port: Int,
        onStatus: (String) -> Unit,
        onDiscovered: (String) -> Unit
    ): String? = withContext(Dispatchers.IO) {
        val subnets = collectCandidateSubnets(context)
        if (subnets.isEmpty()) return@withContext null

        onStatus("Scanning ${subnets.size} subnet(s) for audio beacon...")
        val discoveredIp = CompletableDeferred<String?>()
        val jobs = mutableListOf<Job>()

        for (prefix in subnets) {
            for (i in 1..254) {
                val ip = "$prefix$i"
                val job = launch {
                    try {
                        Socket().use { s ->
                            s.connect(InetSocketAddress(ip, port), 400)
                            if (!discoveredIp.isCompleted) {
                                discoveredIp.complete(ip)
                            }
                        }
                    } catch (_: Exception) {}
                }
                jobs.add(job)
            }
        }

        val result = withTimeoutOrNull(5000) { discoveredIp.await() }
        jobs.forEach { it.cancel() }
        if (!result.isNullOrBlank()) {
            onDiscovered(result)
        }
        result
    }

    private fun collectCandidateSubnets(context: Context?): Set<String> {
        val subnets = mutableSetOf<String>()
        if (context != null) {
            try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val wifiInfo = wm?.connectionInfo
                if (wifiInfo != null && wifiInfo.ipAddress != 0) {
                    @Suppress("DEPRECATION")
                    val ip = Formatter.formatIpAddress(wifiInfo.ipAddress)
                    if (ip.isNotBlank() && ip != "0.0.0.0" && ip != "127.0.0.1" && ip.contains(".")) {
                        subnets.add(ip.substringBeforeLast(".") + ".")
                    }
                }
            } catch (_: Exception) {}
        }

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces?.hasMoreElements() == true) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val ifaceLower = iface.name.lowercase()
                if (isCellularInterface(ifaceLower)) continue

                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val h = addr.hostAddress ?: continue
                        if (h != "127.0.0.1" && h != "0.0.0.0" && h.contains(".")) {
                            if (h.startsWith("10.") && !ifaceLower.contains("wlan") && !ifaceLower.contains("eth") && !ifaceLower.contains("ap")) {
                                continue
                            }
                            subnets.add(h.substringBeforeLast(".") + ".")
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        return subnets
    }

    private fun isCellularInterface(ifaceLower: String): Boolean {
        return ifaceLower.contains("rmnet") || ifaceLower.contains("ccmni") ||
            ifaceLower.contains("pdp") || ifaceLower.contains("dummy") || ifaceLower.contains("tun")
    }
}
