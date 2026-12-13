package com.example.ui.viewmodel

import com.example.data.CloudCompletedTrip
import com.example.data.FamilyMember
import com.example.data.FamilyRepository
import com.example.data.GeoUtils
import com.example.data.RailwayTransitDetector
import com.example.ui.map.TrailRouteEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal class FamilyTrailDelegate(
    private val repository: FamilyRepository,
    private val scope: CoroutineScope,
    private val familyMembers: StateFlow<List<FamilyMember>>,
    private val routeTimeFilter: MutableStateFlow<String>,
    private val getHomeLat: () -> Double,
    private val getHomeLng: () -> Double
) {
    private val _locationTrails = MutableStateFlow<Map<String, List<Pair<Double, Double>>>>(emptyMap())
    val locationTrails: StateFlow<Map<String, List<Pair<Double, Double>>>> = _locationTrails

    private val _snappedTripRoutes = MutableStateFlow<Map<String, List<Pair<Double, Double>>>>(emptyMap())
    val snappedTripRoutes: StateFlow<Map<String, List<Pair<Double, Double>>>> = _snappedTripRoutes

    private val roadRouteCache = ConcurrentHashMap<String, List<Pair<Double, Double>>>()
    private val snappingInFlight = ConcurrentHashMap.newKeySet<String>()

    fun setRouteTimeFilter(filter: String) {
        routeTimeFilter.value = filter
        scope.launch {
            refreshLocationTrails()
        }
    }

    fun getCutoffTimestamp(filter: String): Long {
        val now = System.currentTimeMillis()
        return when (filter) {
            "today" -> {
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
            "7days" -> now - (7L * 24 * 60 * 60 * 1000)
            "30days" -> now - (30L * 24 * 60 * 60 * 1000)
            else -> now - (24L * 60 * 60 * 1000)
        }
    }

    fun ensureMemberTrailSnapped(memberId: String) {
        val member = familyMembers.value.firstOrNull { it.id == memberId } ?: return
        val existing = TrailRouteEngine.findTrailForMember(_locationTrails.value, member)
        val hasCoords = member.x != 0.0 && member.y != 0.0
        val homeLat = getHomeLat()
        val homeLng = getHomeLng()
        val isAway = hasCoords && homeLat != 0.0 && homeLng != 0.0 &&
            GeoUtils.distanceMeters(homeLat, homeLng, member.y, member.x) > 60.0
        val needsSnap = existing == null ||
            (existing.size < 2 && isAway) ||
            TrailRouteEngine.hasSparseGaps(existing)
        if (!needsSnap) return

        val key = "member:$memberId"
        if (!snappingInFlight.add(key)) return
        scope.launch {
            try {
                val resolved = resolveTrailForMember(member, getCutoffTimestamp(routeTimeFilter.value))
                if (resolved.size >= 2) {
                    _locationTrails.value = _locationTrails.value + (member.id to resolved)
                }
            } finally {
                snappingInFlight.remove(key)
            }
        }
    }

    fun ensureTripRouteSnapped(trip: CloudCompletedTrip) {
        if (_snappedTripRoutes.value.containsKey(trip.id)) return
        val key = "trip:${trip.id}"
        if (!snappingInFlight.add(key)) return

        scope.launch {
            try {
                val rawPoints = if (trip.breadcrumbs.isNotEmpty()) {
                    trip.breadcrumbs.map { Pair(it.lat, it.lng) }
                } else if (trip.startLat != 0.0 && trip.endLat != 0.0) {
                    listOf(Pair(trip.startLat, trip.startLng), Pair(trip.endLat, trip.endLng))
                } else {
                    emptyList()
                }
                if (rawPoints.size < 2) return@launch

                val profiles = TrailRouteEngine.selectOsrmProfiles(
                    trip.topSpeedMph,
                    trip.transitMode,
                    trip.memberId
                )
                val result = withContext(Dispatchers.IO) {
                    TrailRouteEngine.resolveRoadSnappedTrail(
                        rawPoints = rawPoints,
                        speedMph = trip.topSpeedMph,
                        statusText = trip.transitMode,
                        memberId = trip.memberId,
                        routeCache = roadRouteCache
                    )
                }
                val accept = result.points.size >= 2 && (
                    result.allGapsSnapped ||
                        result.usedRoadNetwork ||
                        profiles.isEmpty() ||
                        (rawPoints.size >= 3 && !TrailRouteEngine.hasSparseGaps(result.points))
                    )
                if (accept) {
                    _snappedTripRoutes.value = _snappedTripRoutes.value + (trip.id to result.points.takeLast(2000))
                }
            } finally {
                snappingInFlight.remove(key)
            }
        }
    }

    suspend fun resolveTrailForMember(
        member: FamilyMember,
        cutoff: Long
    ): List<Pair<Double, Double>> {
        val cleanName = member.name.lowercase(Locale.US)
            .replace(Regex("""\s*\((You|Wife|Dad|Mama|Daughter|Older Daughter|Younger Daughter)\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        val extraLegacyBreadcrumbs = if (cleanName.isNotBlank() && cleanName != member.id && !cleanName.contains("tab")) {
            repository.getBreadcrumbsForMemberSinceOnce(cleanName, cutoff)
        } else {
            emptyList()
        }
        val dbBreadcrumbs = (repository.getBreadcrumbsForMemberSinceOnce(member.id, cutoff) + extraLegacyBreadcrumbs)
            .distinctBy { "${it.latitude}_${it.longitude}" }
            .sortedBy { it.timestamp }

        val hasCurrent = member.x != 0.0 && member.y != 0.0
        val currentPoint = Pair(member.y, member.x)
        val rawPoints = dbBreadcrumbs.map { Pair(it.latitude, it.longitude) }.toMutableList()
        if (hasCurrent) {
            val last = rawPoints.lastOrNull()
            if (last == null || GeoUtils.distanceMeters(last.first, last.second, currentPoint.first, currentPoint.second) >= 5.0) {
                rawPoints.add(currentPoint)
            }
        }

        val homeLat = getHomeLat()
        val homeLng = getHomeLng()
        val isAwayFromHome = hasCurrent && homeLat != 0.0 && homeLng != 0.0 &&
            GeoUtils.distanceMeters(homeLat, homeLng, member.y, member.x) > 60.0
        val syntheticFromHome = rawPoints.size < 2 && isAwayFromHome && hasCurrent
        val candidatePoints = if (syntheticFromHome) {
            listOf(Pair(homeLat, homeLng), currentPoint)
        } else {
            rawPoints
        }
        if (candidatePoints.size < 2) return candidatePoints

        val profiles = TrailRouteEngine.selectOsrmProfiles(
            member.speedMph,
            member.statusText,
            member.id
        )
        val resolved = withContext(Dispatchers.IO) {
            TrailRouteEngine.resolveRoadSnappedTrail(
                rawPoints = candidatePoints,
                speedMph = member.speedMph,
                statusText = member.statusText,
                memberId = member.id,
                routeCache = roadRouteCache
            )
        }
        if (profiles.isNotEmpty() && !resolved.usedRoadNetwork && TrailRouteEngine.hasSparseGaps(candidatePoints)) {
            return if (rawPoints.size <= 2) emptyList() else resolved.points.takeLast(2000)
        }
        return resolved.points.takeLast(2000)
    }

    suspend fun refreshLocationTrails() {
        val membersList = familyMembers.value
        if (membersList.isEmpty()) return
        val cutoff = getCutoffTimestamp(routeTimeFilter.value)
        val loadedTrails = mutableMapOf<String, List<Pair<Double, Double>>>()

        membersList.forEach { m ->
            val points = resolveTrailForMember(m, cutoff)
            if (points.isNotEmpty()) {
                loadedTrails[m.id] = points
            }
        }
        _locationTrails.value = loadedTrails
    }

    fun setupLocationTrails() {
        scope.launch {
            repository.pruneOldBreadcrumbs(30)
            refreshLocationTrails()
        }

        scope.launch {
            combine(familyMembers, routeTimeFilter) { membersList, _ ->
                membersList
            }.collect { membersList ->
                if (membersList.isEmpty()) return@collect
                val activeTrails = _locationTrails.value.toMutableMap()
                var hasUpdates = false
                val homeLat = getHomeLat()
                val homeLng = getHomeLng()

                membersList.forEach { m ->
                    if (m.x == 0.0 && m.y == 0.0) return@forEach
                    repository.recordBreadcrumbThrottled(m.id, m.y, m.x, m.speedMph)
                    RailwayTransitDetector.checkRailwayCorridorAsync(m.id, m.y, m.x, m.speedMph)

                    val existingCoords = activeTrails[m.id] ?: emptyList()
                    val newPoint = Pair(m.y, m.x)
                    val isAwayFromHome = homeLat != 0.0 && homeLng != 0.0 &&
                        GeoUtils.distanceMeters(homeLat, homeLng, m.y, m.x) > 60.0

                    if (existingCoords.size < 2) {
                        if (isAwayFromHome) {
                            ensureMemberTrailSnapped(m.id)
                        } else if (existingCoords.isEmpty()) {
                            activeTrails[m.id] = listOf(newPoint)
                            hasUpdates = true
                        }
                    } else {
                        val lastPoint = existingCoords.last()
                        val stepMeters = GeoUtils.distanceMeters(
                            lastPoint.first,
                            lastPoint.second,
                            newPoint.first,
                            newPoint.second
                        )
                        if (stepMeters >= 3.0) {
                            if (stepMeters <= TrailRouteEngine.MAX_DIRECT_SEGMENT_METERS) {
                                activeTrails[m.id] = (existingCoords + newPoint).takeLast(2000)
                                hasUpdates = true
                            } else {
                                val profiles = TrailRouteEngine.selectOsrmProfiles(
                                    m.speedMph,
                                    m.statusText,
                                    m.id
                                )
                                if (profiles.isEmpty()) {
                                    activeTrails[m.id] = (existingCoords + newPoint).takeLast(2000)
                                    hasUpdates = true
                                } else {
                                    val segment = withContext(Dispatchers.IO) {
                                        TrailRouteEngine.fetchOsrmSegmentRoute(
                                            lastPoint,
                                            newPoint,
                                            profiles,
                                            roadRouteCache
                                        )
                                    }
                                    if (segment != null && segment.size >= 2) {
                                        val stitched = (existingCoords + segment.drop(1) + if (segment.last() != newPoint) listOf(newPoint) else emptyList()).takeLast(2000)
                                        activeTrails[m.id] = stitched
                                        hasUpdates = true
                                    } else {
                                        ensureMemberTrailSnapped(m.id)
                                    }
                                }
                            }
                        }
                    }
                }
                if (hasUpdates) {
                    _locationTrails.value = activeTrails
                }
            }
        }
    }
}
