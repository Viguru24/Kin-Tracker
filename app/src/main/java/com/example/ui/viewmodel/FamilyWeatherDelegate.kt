package com.example.ui.viewmodel

import com.example.data.FamilyMember
import com.example.ui.FamilyViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import kotlin.math.hypot

internal class FamilyWeatherDelegate(
    private val scope: CoroutineScope,
    private val familyMembers: StateFlow<List<FamilyMember>>
) {
    val memberWeatherDetailed = MutableStateFlow<Map<String, FamilyViewModel.WeatherInfo>>(emptyMap())
    private val memberDetailedWeatherCache = ConcurrentHashMap<String, FamilyViewModel.WeatherInfo>()

    val memberWeather = MutableStateFlow<Map<String, String>>(emptyMap())
    private val memberWeatherCache = ConcurrentHashMap<String, String>()
    private val lastWeatherCheckCoords = ConcurrentHashMap<String, Pair<Double, Double>>()
    private val lastWeatherCheckTime = ConcurrentHashMap<String, Long>()

    fun setupWeatherTracking() {
        scope.launch {
            familyMembers.collect { membersList ->
                if (membersList.isEmpty()) return@collect
                val now = System.currentTimeMillis()
                membersList.forEach { m ->
                    if (m.x == 0.0 && m.y == 0.0) return@forEach
                    val last = lastWeatherCheckCoords[m.id]
                    val lastTime = lastWeatherCheckTime[m.id] ?: 0L
                    val distDeg = if (last != null) hypot(m.x - last.second, m.y - last.first) else 999.0
                    val shouldFetch = last == null ||
                        (now - lastTime >= 60 * 60 * 1000L) ||
                        (distDeg > 0.045 && now - lastTime >= 15 * 60 * 1000L)
                    if (shouldFetch) {
                        lastWeatherCheckCoords[m.id] = Pair(m.y, m.x)
                        lastWeatherCheckTime[m.id] = now
                        fetchWeatherForCoordinates(m.id, m.y, m.x)
                    }
                }
            }
        }
    }

    fun fetchWeatherForCoordinates(memberId: String, lat: Double, lng: Double) {
        scope.launch(Dispatchers.IO) {
            try {
                val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lng&current_weather=true&daily=temperature_2m_max,temperature_2m_min&timezone=auto")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 3000
                conn.readTimeout = 3000
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val weatherInfo = parseWeatherResponse(text)
                    memberWeatherCache[memberId] = weatherInfo.emoji
                    memberWeather.value = memberWeatherCache.toMap()
                    memberDetailedWeatherCache[memberId] = weatherInfo
                    memberWeatherDetailed.value = memberDetailedWeatherCache.toMap()
                }
            } catch (_: Exception) {
                // Ignore background weather network errors
            }
        }
    }

    private fun parseWeatherResponse(text: String): FamilyViewModel.WeatherInfo {
        val tempMatcher = Pattern.compile("\"temperature\"\\s*:\\s*(-?\\d+\\.?\\d*)").matcher(text)
        val windMatcher = Pattern.compile("\"windspeed\"\\s*:\\s*(-?\\d+\\.?\\d*)").matcher(text)
        val codeMatcher = Pattern.compile("\"weathercode\"\\s*:\\s*(\\d+)").matcher(text)
        val minTempMatcher = Pattern.compile("\"temperature_2m_min\"\\s*:\\s*\\[\\s*(-?\\d+\\.?\\d*)").matcher(text)
        val maxTempMatcher = Pattern.compile("\"temperature_2m_max\"\\s*:\\s*\\[\\s*(-?\\d+\\.?\\d*)").matcher(text)

        var temp = 15.0
        var wind = 5.0
        var code = 0
        var minTempNight = 0.0
        var maxTempDay = 0.0

        if (tempMatcher.find()) temp = tempMatcher.group(1)!!.toDouble()
        if (windMatcher.find()) wind = windMatcher.group(1)!!.toDouble()
        if (codeMatcher.find()) code = codeMatcher.group(1)!!.toInt()
        if (minTempMatcher.find()) minTempNight = minTempMatcher.group(1)!!.toDouble()
        if (maxTempMatcher.find()) maxTempDay = maxTempMatcher.group(1)!!.toDouble()

        val (emoji, desc) = when (code) {
            0 -> Pair("☀️", "Clear Sky")
            1, 2, 3 -> Pair("🌤️", "Partly Cloudy")
            45, 48 -> Pair("🌫️", "Foggy")
            51, 53, 55, 56, 57 -> Pair("🌦️", "Drizzle")
            61, 63, 65, 66, 67 -> Pair("🌧️", "Rainy")
            71, 73, 75, 77 -> Pair("🌨️", "Snowy")
            80, 81, 82 -> Pair("🌧️", "Showers")
            95, 96, 99 -> Pair("⛈️", "Thunderstorm")
            else -> Pair("🌤️", "Partly Cloudy")
        }

        return FamilyViewModel.WeatherInfo(emoji, temp, wind, desc, minTempNight, maxTempDay)
    }
}
