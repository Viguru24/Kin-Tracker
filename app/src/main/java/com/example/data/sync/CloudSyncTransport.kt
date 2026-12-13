package com.example.data.sync

import com.example.data.CloudGroupPayload
import com.example.data.CloudSyncService
import com.example.data.CreateCircleRequest
import com.example.data.JoinCircleRequest
import com.example.data.KinTrackerApiService
import com.example.data.PinMappingResponse
import com.example.data.TelemetryWebSocketManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

internal data class PayloadFetchResult(
    val payload: CloudGroupPayload?,
    val fetchSuccess: Boolean,
    val liveServerFetchSuccess: Boolean
)

/**
 * Handles HTTP/JSON serialization, mock offline cache fallback, and REST circle calls
 * for [CloudSyncManager].
 */
internal class CloudSyncTransport {
    val cloudService: CloudSyncService = CloudSyncService.create()
    val apiService: KinTrackerApiService = KinTrackerApiService.create()
    private val moshi: Moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val payloadAdapter = moshi.adapter(CloudGroupPayload::class.java)
    private val pinMappingAdapter = moshi.adapter(PinMappingResponse::class.java)
    private val localMockCloudData = ConcurrentHashMap<String, String>()

    fun toJson(payload: CloudGroupPayload): String = payloadAdapter.toJson(payload)

    fun cacheMockPayload(token: String, payloadJson: String) {
        localMockCloudData[token] = payloadJson
    }

    suspend fun fetchGroupPayload(token: String): PayloadFetchResult {
        var payload: CloudGroupPayload? = null
        var fetchSuccess = false
        var liveServerFetchSuccess = false

        try {
            val response = cloudService.getGroupData(token)
            if (response.isSuccessful) {
                val jsonString = response.body()?.string() ?: ""
                if (jsonString.isNotBlank() && jsonString != "null" && jsonString != "{}") {
                    try {
                        payload = payloadAdapter.fromJson(jsonString)
                    } catch (_: Exception) {}
                }
                fetchSuccess = true
                liveServerFetchSuccess = (payload != null)
            } else if (response.code() == 404) {
                payload = null
                fetchSuccess = true
            }
        } catch (_: Exception) {
            val mockJson = localMockCloudData[token]
            if (!mockJson.isNullOrBlank()) {
                try {
                    payload = payloadAdapter.fromJson(mockJson)
                    fetchSuccess = true
                } catch (_: Exception) {}
            }
        }

        return PayloadFetchResult(payload, fetchSuccess, liveServerFetchSuccess)
    }

    suspend fun putGroupPayloadJson(token: String, payloadJson: String): Boolean {
        return try {
            val requestBody = payloadJson.toRequestBody("application/json".toMediaTypeOrNull())
            cloudService.updateGroupData(token, requestBody).isSuccessful
        } catch (_: Exception) {
            false
        }
    }

    suspend fun updateGroupData(token: String, payload: CloudGroupPayload): Boolean {
        val payloadJson = payloadAdapter.toJson(payload)
        localMockCloudData[token] = payloadJson
        return putGroupPayloadJson(token, payloadJson)
    }

    suspend fun getGroupData(token: String): CloudGroupPayload? {
        return try {
            val response = cloudService.getGroupData(token)
            if (response.isSuccessful) {
                val jsonString = response.body()?.string() ?: ""
                payloadAdapter.fromJson(jsonString)
            } else null
        } catch (_: Exception) {
            val mockJson = localMockCloudData[token]
            if (!mockJson.isNullOrBlank()) {
                try {
                    payloadAdapter.fromJson(mockJson)
                } catch (_: Exception) { null }
            } else null
        }
    }

    suspend fun fetchCompletedTripsNow(token: String) {
        try {
            val response = cloudService.getGroupData(token, includeTrips = true)
            if (response.isSuccessful) {
                val jsonString = response.body()?.string() ?: ""
                if (jsonString.isNotBlank() && jsonString != "null" && jsonString != "{}") {
                    val p = payloadAdapter.fromJson(jsonString)
                    p?.completedTrips?.let { trips ->
                        if (trips.isNotEmpty()) {
                            TelemetryWebSocketManager.updateCompletedTrips(trips)
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    suspend fun putRawJson(token: String, json: String): Boolean {
        return try {
            val requestBody = json.toRequestBody("application/json".toMediaTypeOrNull())
            cloudService.updateGroupData(token, requestBody).isSuccessful
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getRawGroupJson(token: String): String? {
        val response = cloudService.getGroupData(token)
        if (!response.isSuccessful) return null
        val bodyString = response.body()?.string() ?: ""
        return bodyString.takeIf { it.isNotBlank() && it != "null" && it != "{}" }
    }

    fun parsePinMapping(bodyString: String): Pair<String?, String> {
        var resolvedToken: String? = null
        var creatorId = ""

        try {
            val pinResp = pinMappingAdapter.fromJson(bodyString)
            resolvedToken = pinResp?.groupSyncToken
            creatorId = pinResp?.creatorId ?: ""
        } catch (_: Exception) {}

        if (resolvedToken.isNullOrBlank()) {
            try {
                val jsonObj = org.json.JSONObject(bodyString)
                resolvedToken = jsonObj.optString("groupSyncToken", "")
                creatorId = jsonObj.optString("creatorId", "")
            } catch (_: Exception) {}
        }

        return resolvedToken to creatorId
    }

    suspend fun createCircle(request: CreateCircleRequest) = apiService.createCircle(request)

    suspend fun joinCircle(request: JoinCircleRequest) = apiService.joinCircle(request)

    suspend fun renameMemberRest(
        token: String,
        oldKey: String,
        newName: String,
        avatarColorHex: String,
        avatarEmoji: String
    ) {
        try {
            val bodyJson =
                "{\"memberId\":\"$oldKey\",\"newName\":\"$newName\",\"avatarColorHex\":\"$avatarColorHex\",\"avatarEmoji\":\"$avatarEmoji\"}"
            val requestBody = bodyJson.toRequestBody("application/json".toMediaTypeOrNull())
            apiService.renameMember(token, requestBody)
        } catch (_: Exception) {}
    }
}
