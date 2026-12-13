package com.example.ui.map

import android.os.SystemClock
import com.example.data.FamilyMember
import com.example.data.GeoUtils
import com.example.data.TransitMode
import com.example.data.classifyTransitMode
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Feature
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.atan2
import kotlin.math.cos

internal object RadarMapMotionEngine {

    fun syncClusterTargets(
        activeMembers: List<FamilyMember>,
        clusterLayout: ClusterLayoutResult,
        memberVisualStates: MutableMap<String, MemberVisualState>,
        visualCoordinates: ConcurrentHashMap<String, LatLng>
    ) {
        val now = SystemClock.uptimeMillis()
        val adjustedCoordinates = clusterLayout.adjustedCoordinates

        activeMembers.forEach { m ->
            if (m.x != 0.0 && m.y != 0.0) {
                val state = memberVisualStates[m.id]
                val transit = classifyTransitMode(m.speedMph, m.statusText, m.id)

                val isActivelyTraveling = transit != TransitMode.STATIONARY ||
                    m.speedMph >= 0.6 ||
                    m.isComingHome ||
                    m.statusText.contains("walk", ignoreCase = true) ||
                    m.statusText.contains("moving", ignoreCase = true) ||
                    m.statusText.contains("driving", ignoreCase = true) ||
                    m.statusText.contains("bike", ignoreCase = true) ||
                    m.statusText.contains("transit", ignoreCase = true) ||
                    m.statusText.contains("commute", ignoreCase = true)

                val barrierKey = clusterLayout.barrierMembership[m.id]
                val isInsidePlaceBarrier = barrierKey != null && !barrierKey.startsWith("adhoc:")
                val isInAdhocCluster = barrierKey != null && barrierKey.startsWith("adhoc:")
                val isLocked = isInsidePlaceBarrier || (isInAdhocCluster && !isActivelyTraveling)

                val isReportedMoving = when {
                    isLocked -> false
                    isActivelyTraveling -> true
                    else -> m.speedMph >= 1.5
                }

                val assignedClusterPos = adjustedCoordinates[m.id] ?: LatLng(m.y, m.x)

                if (state == null) {
                    memberVisualStates[m.id] = MemberVisualState(
                        currentGeo = assignedClusterPos,
                        targetGeo = assignedClusterPos,
                        speedMph = if (isReportedMoving) m.speedMph else 0.0,
                        bearingDeg = 0.0,
                        lastTargetUpdateTime = now,
                        isMoving = isReportedMoving
                    )
                    visualCoordinates[m.id] = assignedClusterPos
                } else if (isLocked) {
                    state.isMoving = false
                    state.speedMph = 0.0
                    state.targetGeo = assignedClusterPos
                    state.currentGeo = assignedClusterPos
                    visualCoordinates[m.id] = assignedClusterPos
                } else {
                    val distMovedM = GeoUtils.distanceMeters(
                        state.targetGeo.latitude, state.targetGeo.longitude,
                        assignedClusterPos.latitude, assignedClusterPos.longitude
                    )
                    val minMovementMeters = if (isReportedMoving) 0.3 else 3.0
                    if (distMovedM >= minMovementMeters) {
                        val dLat = assignedClusterPos.latitude - state.currentGeo.latitude
                        val dLng = assignedClusterPos.longitude - state.currentGeo.longitude
                        val cosLat = cos(Math.toRadians(assignedClusterPos.latitude))
                        val rawBearing = Math.toDegrees(atan2(dLng * cosLat, dLat))
                        state.bearingDeg = (rawBearing + 360.0) % 360.0
                        state.targetGeo = assignedClusterPos
                        val elapsedSec = ((now - state.lastTargetUpdateTime) / 1000.0).coerceAtLeast(0.5)
                        state.lastTargetUpdateTime = now
                        state.speedMph = if (m.speedMph >= 0.5) m.speedMph else (distMovedM / elapsedSec) * 2.23694
                        state.isMoving = true
                    } else {
                        state.isMoving = isReportedMoving
                        state.targetGeo = assignedClusterPos
                        if (!isReportedMoving) {
                            state.speedMph = 0.0
                            state.currentGeo = assignedClusterPos
                            visualCoordinates[m.id] = assignedClusterPos
                        }
                    }
                }
            }
        }
    }

    fun stepAnimationFrame(
        dt: Double,
        memberVisualStates: MutableMap<String, MemberVisualState>,
        visualCoordinates: ConcurrentHashMap<String, LatLng>,
        selectedMemberId: String?,
        isFollowingSelectedMember: Boolean,
        isRouteTrailEnabled: Boolean,
        isUserInteractingWithMap: Boolean,
        mapLibreRef: MapLibreMap?,
        latestMemberIconMeta: ConcurrentHashMap<String, Pair<String, Boolean>>,
        latestStaticCenterFeatures: CopyOnWriteArrayList<Feature>
    ) {
        var anyMoved = false
        memberVisualStates.forEach { (mId, state) ->
            val curLat = state.currentGeo.latitude
            val curLng = state.currentGeo.longitude
            val tgtLat = state.targetGeo.latitude
            val tgtLng = state.targetGeo.longitude
            val distToTargetM = GeoUtils.distanceMeters(curLat, curLng, tgtLat, tgtLng)

            if (state.isMoving) {
                val speedMps = (state.speedMph * 0.44704).coerceAtLeast(0.6)
                val catchupSpeedMps = maxOf(speedMps * 0.95, distToTargetM / 3.5)
                val stepM = catchupSpeedMps * dt

                if (distToTargetM > stepM && distToTargetM > 0.2) {
                    val frac = (stepM / distToTargetM).coerceIn(0.0, 1.0)
                    state.currentGeo = LatLng(curLat + (tgtLat - curLat) * frac, curLng + (tgtLng - curLng) * frac)
                    visualCoordinates[mId] = state.currentGeo
                    anyMoved = true
                } else if (distToTargetM > 0.05) {
                    state.currentGeo = state.targetGeo
                    visualCoordinates[mId] = state.currentGeo
                    anyMoved = true
                }
            } else if (distToTargetM > 0.1) {
                val factor = (6.0 * dt).coerceIn(0.0, 1.0)
                val nextLat = if (distToTargetM < 0.25) tgtLat else curLat + (tgtLat - curLat) * factor
                val nextLng = if (distToTargetM < 0.25) tgtLng else curLng + (tgtLng - curLng) * factor
                state.currentGeo = LatLng(nextLat, nextLng)
                visualCoordinates[mId] = state.currentGeo
                anyMoved = true
            }

            val isThisMemberSelected = selectedMemberId != null && (
                mId == selectedMemberId ||
                    mId.contains(selectedMemberId, ignoreCase = true) ||
                    selectedMemberId.contains(mId, ignoreCase = true)
                )
            if (anyMoved && isThisMemberSelected && isFollowingSelectedMember && !isRouteTrailEnabled && !isUserInteractingWithMap) {
                mapLibreRef?.moveCamera(CameraUpdateFactory.newLatLng(state.currentGeo))
            }
        }

        if (anyMoved) {
            val style = mapLibreRef?.style
            if (style != null && style.isFullyLoaded) {
                val centerList = ArrayList<Feature>(latestStaticCenterFeatures)
                val stemList = ArrayList<Feature>()
                latestMemberIconMeta.forEach { (mId, meta) ->
                    val pos = visualCoordinates[mId] ?: memberVisualStates[mId]?.currentGeo ?: return@forEach
                    val feature = MapLibreOverlayManager.markerFeature(
                        pos.latitude, pos.longitude, meta.first, "member", mId
                    )
                    if (meta.second) stemList.add(feature) else centerList.add(feature)
                }
                MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_MARKERS_CENTER, centerList)
                MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_MARKERS_STEM, stemList)
            }
        }
    }
}
