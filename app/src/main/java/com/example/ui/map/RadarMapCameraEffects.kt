package com.example.ui.map

import androidx.compose.runtime.*
import com.example.data.CloudCompletedTrip
import com.example.data.FamilyMember
import com.example.data.GeoUtils
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import java.util.concurrent.ConcurrentHashMap

@Composable
internal fun RadarMapCameraEffects(
    mapLibreRef: MapLibreMap?,
    members: List<FamilyMember>,
    selectedMember: FamilyMember?,
    selectedMemberId: String?,
    focusMemberNonce: Int,
    homeLat: Double,
    homeLng: Double,
    selectedTrip: CloudCompletedTrip?,
    snappedTripRoutes: Map<String, List<Pair<Double, Double>>>,
    locationTrails: Map<String, List<Pair<Double, Double>>>,
    isRouteTrailEnabled: Boolean,
    isCameraFollowingMe: Boolean,
    isFollowingSelectedMember: Boolean,
    isUserInteractingWithMap: Boolean,
    visualCoordinates: ConcurrentHashMap<String, LatLng>,
    onRequestTripRouteSnap: (CloudCompletedTrip) -> Unit,
    onRequestMemberTrailSnap: (String) -> Unit,
    onSetFollowingSelectedMember: (Boolean) -> Unit,
    onSetCameraFollowingMe: (Boolean) -> Unit,
    onSetRouteTrailEnabled: (Boolean) -> Unit
) {
    LaunchedEffect(selectedTrip, snappedTripRoutes) {
        selectedTrip?.let { trip ->
            onRequestTripRouteSnap(trip)
            val snapped = snappedTripRoutes[trip.id]
            val points = when {
                !snapped.isNullOrEmpty() -> snapped.map { LatLng(it.first, it.second) }
                trip.breadcrumbs.isNotEmpty() -> trip.breadcrumbs.map { LatLng(it.lat, it.lng) }
                trip.startLat != 0.0 && trip.endLat != 0.0 -> listOf(LatLng(trip.startLat, trip.startLng), LatLng(trip.endLat, trip.endLng))
                else -> emptyList()
            }
            if (points.isNotEmpty()) {
                val minLat = points.minOf { it.latitude }
                val maxLat = points.maxOf { it.latitude }
                val minLng = points.minOf { it.longitude }
                val maxLng = points.maxOf { it.longitude }
                val latSpan = (maxLat - minLat).coerceAtLeast(0.008)
                val lngSpan = (maxLng - minLng).coerceAtLeast(0.008)
                val bounds = LatLngBounds.Builder()
                    .include(LatLng(maxLat + latSpan * 0.35, maxLng + lngSpan * 0.35))
                    .include(LatLng(minLat - latSpan * 0.35, minLng - lngSpan * 0.35))
                    .build()
                mapLibreRef?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80), 400)
            }
        }
    }

    LaunchedEffect(selectedMemberId, focusMemberNonce) {
        if (selectedMemberId != null) {
            onSetFollowingSelectedMember(true)
            if (selectedMemberId != "me") onSetCameraFollowingMe(false)
            onSetRouteTrailEnabled(false)
            val m = members.firstOrNull {
                it.id == selectedMemberId ||
                    it.id.contains(selectedMemberId, ignoreCase = true) ||
                    selectedMemberId.contains(it.id, ignoreCase = true) ||
                    it.name.equals(selectedMemberId, ignoreCase = true)
            }
            if (m != null && m.x != 0.0 && m.y != 0.0) {
                mapLibreRef?.let { map ->
                    val targetGeo = visualCoordinates[m.id] ?: LatLng(m.y, m.x)
                    val targetZoom = maxOf(map.cameraPosition.zoom, 16.0)
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(targetGeo, targetZoom), 400)
                }
            }
        } else {
            val validMembers = members.filter { it.x != 0.0 && it.y != 0.0 }
            if (validMembers.isNotEmpty()) {
                mapLibreRef?.let { map ->
                    val minLat = validMembers.minOf { it.y }
                    val maxLat = validMembers.maxOf { it.y }
                    val minLng = validMembers.minOf { it.x }
                    val maxLng = validMembers.maxOf { it.x }
                    val maxDiff = maxOf(maxLat - minLat, maxLng - minLng)
                    val zoomLevel = when {
                        maxDiff > 0.5 -> 10.0
                        maxDiff > 0.2 -> 11.5
                        maxDiff > 0.05 -> 13.0
                        else -> 14.2
                    }
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(LatLng((minLat + maxLat) / 2.0, (minLng + maxLng) / 2.0), zoomLevel),
                        400
                    )
                }
            }
        }
    }

    var lastAutoFittedTrailKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isRouteTrailEnabled, selectedMemberId, members) {
        if (!isRouteTrailEnabled) {
            lastAutoFittedTrailKey = null
            return@LaunchedEffect
        }
        if (selectedMember != null) {
            onRequestMemberTrailSnap(selectedMember.id)
        } else {
            members.filter {
                homeLat != 0.0 && homeLng != 0.0 && GeoUtils.distanceMeters(homeLat, homeLng, it.y, it.x) > 60.0
            }.forEach { onRequestMemberTrailSnap(it.id) }
        }
    }
    LaunchedEffect(isRouteTrailEnabled, selectedMemberId, locationTrails) {
        if (!isRouteTrailEnabled) return@LaunchedEffect
        val fitKey = "${isRouteTrailEnabled}_${selectedMemberId ?: "auto"}"
        if (lastAutoFittedTrailKey == fitKey) return@LaunchedEffect
        val targetMember = selectedMember ?: members.firstOrNull {
            it.id != "me" && homeLat != 0.0 && homeLng != 0.0 && GeoUtils.distanceMeters(homeLat, homeLng, it.y, it.x) > 60.0
        } ?: members.firstOrNull {
            homeLat != 0.0 && homeLng != 0.0 && GeoUtils.distanceMeters(homeLat, homeLng, it.y, it.x) > 60.0
        }
        if (targetMember != null) {
            val points = TrailRouteEngine.findTrailForMember(locationTrails, targetMember) ?: emptyList()
            if (points.size >= 2) {
                lastAutoFittedTrailKey = fitKey
                mapLibreRef?.let { map ->
                    val minLat = points.minOf { it.first }
                    val maxLat = points.maxOf { it.first }
                    val minLng = points.minOf { it.second }
                    val maxLng = points.maxOf { it.second }
                    val latMargin = maxOf((maxLat - minLat) * 0.35, 0.008)
                    val lngMargin = maxOf((maxLng - minLng) * 0.35, 0.008)
                    try {
                        val bounds = LatLngBounds.Builder()
                            .include(LatLng(maxLat + latMargin, maxLng + lngMargin))
                            .include(LatLng(minLat - latMargin, minLng - lngMargin))
                            .build()
                        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80), 400)
                    } catch (_: Exception) {
                        map.animateCamera(CameraUpdateFactory.newLatLng(LatLng((minLat + maxLat) / 2.0, (minLng + maxLng) / 2.0)), 400)
                    }
                }
            }
        }
    }

    val me = members.firstOrNull { it.id == "me" }
    LaunchedEffect(me?.y, me?.x, isCameraFollowingMe) {
        if (isCameraFollowingMe && me != null && me.y != 0.0 && me.x != 0.0 && !isUserInteractingWithMap) {
            mapLibreRef?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(me.y, me.x)), 300)
        }
    }

    var lastCameraFollowCoordsKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedMember?.y, selectedMember?.x, selectedMemberId, focusMemberNonce, isFollowingSelectedMember) {
        if (isFollowingSelectedMember && selectedMember != null && selectedMember.x != 0.0 && selectedMember.y != 0.0 && !isRouteTrailEnabled) {
            val selectionKey = "${selectedMemberId}_${focusMemberNonce}"
            if (lastCameraFollowCoordsKey != selectionKey) {
                lastCameraFollowCoordsKey = selectionKey
                return@LaunchedEffect
            }
            if (!isUserInteractingWithMap) {
                mapLibreRef?.let { map ->
                    val targetGeo = visualCoordinates[selectedMember.id] ?: LatLng(selectedMember.y, selectedMember.x)
                    map.moveCamera(CameraUpdateFactory.newLatLng(targetGeo))
                }
            }
        } else {
            lastCameraFollowCoordsKey = null
        }
    }
}
