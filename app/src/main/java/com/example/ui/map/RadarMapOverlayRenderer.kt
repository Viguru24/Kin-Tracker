package com.example.ui.map

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import com.example.data.CloudCompletedTrip
import com.example.data.FamilyMember
import com.example.data.GeoUtils
import com.example.data.SafeZone
import com.example.data.formatTimeAgo
import com.example.data.formatTransitBadge
import com.example.ui.MapMarkerRenderer
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.hypot

internal object RadarMapOverlayRenderer {

    fun findHitMarkerFeature(
        map: MapLibreMap,
        screenPoint: PointF,
        hitSlopPx: Float
    ): Feature? {
        val hitBox = RectF(
            screenPoint.x - hitSlopPx,
            screenPoint.y - hitSlopPx,
            screenPoint.x + hitSlopPx,
            screenPoint.y + hitSlopPx
        )
        val hitFeatures = map.queryRenderedFeatures(
            hitBox,
            MapLibreOverlayManager.LAYER_MARKERS_STEM,
            MapLibreOverlayManager.LAYER_MARKERS_CENTER
        )
        return hitFeatures
            .filter {
                val k = it.getStringProperty("kind")
                k == "member" || k == "zone"
            }
            .minByOrNull { feature ->
                val pt = feature.geometry() as? Point
                if (pt != null) {
                    val fp = map.projection.toScreenLocation(LatLng(pt.latitude(), pt.longitude()))
                    val dx = fp.x - screenPoint.x
                    val dy = fp.y - screenPoint.y
                    dx * dx + dy * dy
                } else {
                    Float.MAX_VALUE
                }
            }
    }

    fun renderAllOverlays(
        context: Context,
        style: Style,
        members: List<FamilyMember>,
        selectedMember: FamilyMember?,
        selectedMemberId: String?,
        isLocationPaused: Boolean,
        isRouteTrailEnabled: Boolean,
        homeLat: Double,
        homeLng: Double,
        isWorkCalibrated: Boolean,
        workLat: Double,
        workLng: Double,
        workRadiusMeters: Double,
        safeZones: List<SafeZone>,
        sharedClusterLayout: ClusterLayoutResult,
        locationTrails: Map<String, List<Pair<Double, Double>>>,
        selectedTrip: CloudCompletedTrip?,
        snappedTripRoutes: Map<String, List<Pair<Double, Double>>>,
        animTick: Int,
        visualCoordinates: ConcurrentHashMap<String, LatLng>,
        memberVisualStates: MutableMap<String, MemberVisualState>,
        latestMemberIconMeta: ConcurrentHashMap<String, Pair<String, Boolean>>,
        latestStaticCenterFeatures: CopyOnWriteArrayList<Feature>
    ) {
        MapLibreOverlayManager.ensureLayers(style)

        val zoneFillFeatures = mutableListOf<Feature>()
        val zoneLineFeatures = mutableListOf<Feature>()
        val haloLineFeatures = mutableListOf<Feature>()
        val coreLineFeatures = mutableListOf<Feature>()
        val centerMarkerFeatures = mutableListOf<Feature>()
        val stemMarkerFeatures = mutableListOf<Feature>()

        renderSafeZones(context, style, safeZones, zoneFillFeatures, zoneLineFeatures, centerMarkerFeatures)
        renderWorkZone(context, style, isWorkCalibrated, workLat, workLng, workRadiusMeters, zoneFillFeatures, zoneLineFeatures, centerMarkerFeatures)
        renderClusterSpokesAndAnchors(
            context, style, members, safeZones, isWorkCalibrated, workLat, workLng,
            sharedClusterLayout, haloLineFeatures, coreLineFeatures, centerMarkerFeatures
        )
        renderFamilyMembers(
            context, style, members, selectedMember, selectedMemberId, isLocationPaused,
            isRouteTrailEnabled, homeLat, homeLng, sharedClusterLayout, locationTrails, animTick,
            visualCoordinates, memberVisualStates, latestMemberIconMeta,
            zoneLineFeatures, haloLineFeatures, coreLineFeatures, centerMarkerFeatures, stemMarkerFeatures
        )
        renderSelectedTrip(
            context, style, selectedTrip, snappedTripRoutes,
            haloLineFeatures, coreLineFeatures, centerMarkerFeatures
        )

        latestStaticCenterFeatures.clear()
        latestStaticCenterFeatures.addAll(centerMarkerFeatures.filter { it.getStringProperty("kind") != "member" })
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_ZONES_FILL, zoneFillFeatures)
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_ZONES_LINE, zoneLineFeatures)
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_LINES_HALO, haloLineFeatures)
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_LINES_CORE, coreLineFeatures)
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_MARKERS_CENTER, centerMarkerFeatures)
        MapLibreOverlayManager.updateSource(style, MapLibreOverlayManager.SOURCE_MARKERS_STEM, stemMarkerFeatures)
    }

    private fun renderSafeZones(
        context: Context,
        style: Style,
        safeZones: List<SafeZone>,
        zoneFillFeatures: MutableList<Feature>,
        zoneLineFeatures: MutableList<Feature>,
        centerMarkerFeatures: MutableList<Feature>
    ) {
        GeoUtils.withDefaultSafeZones(safeZones)
            .filter { it.iconName.lowercase() != "home" && !it.name.trim().equals("home", ignoreCase = true) }
            .forEach { zone ->
                zoneFillFeatures.add(
                    MapLibreOverlayManager.circlePolygonFeature(
                        zone.latitude, zone.longitude, zone.radiusMeters, "#00E676", 0.08f
                    )
                )
                zoneLineFeatures.add(
                    MapLibreOverlayManager.circleOutlineFeature(
                        zone.latitude, zone.longitude, zone.radiusMeters, "#00C853", 2.0f, 0.43f
                    )
                )
                val zoneIconId = "zone_${zone.id}_${zone.name}_${zone.iconName}"
                if (style.getImage(zoneIconId) == null) {
                    MapLibreOverlayManager.registerDrawable(
                        style,
                        zoneIconId,
                        MapMarkerRenderer.getOrCreateZoneIcon(context, zone.name, zone.iconName)
                    )
                }
                centerMarkerFeatures.add(
                    MapLibreOverlayManager.markerFeature(zone.latitude, zone.longitude, zoneIconId, "zone", zone.id)
                )
            }
    }

    private fun renderWorkZone(
        context: Context,
        style: Style,
        isWorkCalibrated: Boolean,
        workLat: Double,
        workLng: Double,
        workRadiusMeters: Double,
        zoneFillFeatures: MutableList<Feature>,
        zoneLineFeatures: MutableList<Feature>,
        centerMarkerFeatures: MutableList<Feature>
    ) {
        if (!isWorkCalibrated || workLat == 0.0 || workLng == 0.0) return
        zoneFillFeatures.add(
            MapLibreOverlayManager.circlePolygonFeature(workLat, workLng, workRadiusMeters, "#0284C7", 0.10f)
        )
        zoneLineFeatures.add(
            MapLibreOverlayManager.circleOutlineFeature(workLat, workLng, workRadiusMeters, "#0EA5E9", 2.0f, 0.51f)
        )
        val workIconId = "zone_work_Work_work"
        if (style.getImage(workIconId) == null) {
            MapLibreOverlayManager.registerDrawable(
                style,
                workIconId,
                MapMarkerRenderer.getOrCreateZoneIcon(context, "Work", "work")
            )
        }
        centerMarkerFeatures.add(
            MapLibreOverlayManager.markerFeature(workLat, workLng, workIconId, "work", "work")
        )
    }

    private fun renderClusterSpokesAndAnchors(
        context: Context,
        style: Style,
        members: List<FamilyMember>,
        safeZones: List<SafeZone>,
        isWorkCalibrated: Boolean,
        workLat: Double,
        workLng: Double,
        layoutResult: ClusterLayoutResult,
        haloLineFeatures: MutableList<Feature>,
        coreLineFeatures: MutableList<Feature>,
        centerMarkerFeatures: MutableList<Feature>
    ) {
        val zoneIconsDrawn = GeoUtils.withDefaultSafeZones(safeZones)
            .filter { it.iconName.lowercase() != "home" && !it.name.trim().equals("home", ignoreCase = true) }
            .map { LatLng(it.latitude, it.longitude) } +
            if (isWorkCalibrated && workLat != 0.0 && workLng != 0.0) listOf(LatLng(workLat, workLng)) else emptyList()
        val drawnAnchorHubs = mutableListOf<LatLng>()

        for (cluster in layoutResult.clusters) {
            if (cluster.size <= 1) continue
            for (mId in cluster) {
                val anchor = layoutResult.clusterAnchorPoints[mId]
                val target = layoutResult.adjustedCoordinates[mId]
                val member = members.firstOrNull { it.id == mId }
                if (anchor == null || target == null || member == null) continue

                val vibrantColorHex = MapLibreOverlayManager.intColorToHex(
                    getVibrantSpokeColor(member.avatarColorHex)
                )
                haloLineFeatures.add(
                    MapLibreOverlayManager.lineFeature(listOf(anchor, target), "#FFFFFF", 3.0f, 0.78f)
                )
                coreLineFeatures.add(
                    MapLibreOverlayManager.lineFeature(listOf(anchor, target), vibrantColorHex, 1.8f, 0.90f)
                )

                val hasExistingHub = drawnAnchorHubs.any {
                    GeoUtils.distanceMeters(it.latitude, it.longitude, anchor.latitude, anchor.longitude) < 5.0
                } || zoneIconsDrawn.any {
                    GeoUtils.distanceMeters(it.latitude, it.longitude, anchor.latitude, anchor.longitude) < 5.0
                }
                if (!hasExistingHub) {
                    drawnAnchorHubs.add(anchor)
                    val anchorIconId = "cluster_anchor_dot"
                    if (style.getImage(anchorIconId) == null) {
                        MapLibreOverlayManager.registerDrawable(
                            style,
                            anchorIconId,
                            MapMarkerRenderer.getOrCreateClusterAnchorDot(context)
                        )
                    }
                    centerMarkerFeatures.add(
                        MapLibreOverlayManager.markerFeature(
                            anchor.latitude, anchor.longitude, anchorIconId, "anchor", "anchor_${drawnAnchorHubs.size}"
                        )
                    )
                }
            }
        }
    }

    private fun renderFamilyMembers(
        context: Context,
        style: Style,
        members: List<FamilyMember>,
        selectedMember: FamilyMember?,
        selectedMemberId: String?,
        isLocationPaused: Boolean,
        isRouteTrailEnabled: Boolean,
        homeLat: Double,
        homeLng: Double,
        layoutResult: ClusterLayoutResult,
        locationTrails: Map<String, List<Pair<Double, Double>>>,
        animTick: Int,
        visualCoordinates: ConcurrentHashMap<String, LatLng>,
        memberVisualStates: MutableMap<String, MemberVisualState>,
        latestMemberIconMeta: ConcurrentHashMap<String, Pair<String, Boolean>>,
        zoneLineFeatures: MutableList<Feature>,
        haloLineFeatures: MutableList<Feature>,
        coreLineFeatures: MutableList<Feature>,
        centerMarkerFeatures: MutableList<Feature>,
        stemMarkerFeatures: MutableList<Feature>
    ) {
        val activeMembersOnMap = members.filter {
            !(it.isLocationPaused || (it.id == "me" && isLocationPaused) || it.statusText.contains("Paused", ignoreCase = true))
        }
        val sortedMembers = activeMembersOnMap.sortedWith { m1, m2 ->
            when {
                m1.id == "me" && m2.id != "me" -> -1
                m1.id != "me" && m2.id == "me" -> 1
                else -> 0
            }
        }

        sortedMembers.forEach { member ->
            val visualGeo = memberVisualStates[member.id]?.currentGeo
            val isDeconflicted = layoutResult.barrierMembership.containsKey(member.id) ||
                layoutResult.clusters.any { it.contains(member.id) }
            val displayGeo = if (isDeconflicted) {
                layoutResult.adjustedCoordinates[member.id] ?: visualGeo ?: LatLng(member.y, member.x)
            } else {
                visualGeo ?: layoutResult.adjustedCoordinates[member.id] ?: LatLng(member.y, member.x)
            }
            if (isDeconflicted) {
                visualCoordinates[member.id] = displayGeo
                memberVisualStates[member.id]?.let { vs ->
                    vs.currentGeo = displayGeo
                    vs.targetGeo = displayGeo
                }
            }
            val trueGeo = visualGeo ?: LatLng(member.y, member.x)
            val isAway = homeLat != 0.0 && homeLng != 0.0 && (hypot(member.y - homeLat, member.x - homeLng) * 111.0 > 0.06)
            val isSelected = member.id == selectedMemberId ||
                (selectedMemberId != null && (member.id.contains(selectedMemberId) || selectedMemberId.contains(member.id) || member.name.equals(selectedMember?.name, ignoreCase = true)))

            val memberColor = try {
                Color.parseColor(member.avatarColorHex)
            } catch (_: Exception) { Color.BLUE }
            val memberColorHex = MapLibreOverlayManager.intColorToHex(memberColor)

            if (member.id == "me") {
                zoneLineFeatures.add(
                    MapLibreOverlayManager.circleOutlineFeature(
                        trueGeo.latitude, trueGeo.longitude, 60.0, memberColorHex, 1.5f, 0.22f
                    )
                )
            }

            if (isRouteTrailEnabled && (isSelected || (selectedMemberId == null && isAway))) {
                val trailPoints = TrailRouteEngine.findTrailForMember(locationTrails, member) ?: emptyList()
                if (trailPoints.size >= 2) {
                    val latLngs = trailPoints.map { LatLng(it.first, it.second) }
                    haloLineFeatures.add(MapLibreOverlayManager.lineFeature(latLngs, "#FFFFFF", 9.0f, 0.70f))
                    coreLineFeatures.add(MapLibreOverlayManager.lineFeature(latLngs, memberColorHex, 6.0f, 1.0f))
                }
            }

            val isSos = member.statusText.contains("🚨 EMERGENCY SOS ACTIVE") || member.statusText.contains("🚨 SOS")
            val markerLabel = if (isSos) "🚨" else if (member.avatarEmoji.isNotBlank()) member.avatarEmoji else (member.name.firstOrNull()?.toString() ?: "M")
            val markerColorHex = if (isSos) "#FF1744" else member.avatarColorHex
            val isOffline = member.batteryPercentage <= 5

            val rawTimeLabel = if (member.id == "me") "now"
            else if (member.lastActive > 0L) formatTimeAgo(member.lastActive)
            else "now"
            val rawDurationLabel = formatTransitBadge(member.speedMph, member.statusText, member.locationSince, member.id)
            val isMovingTransit = rawDurationLabel.startsWith("👣") ||
                rawDurationLabel.startsWith("🚗") ||
                rawDurationLabel.startsWith("🚲") ||
                rawDurationLabel.startsWith("🚆")

            val timeLabel = if (isSelected || isSos || isOffline || rawTimeLabel != "now") rawTimeLabel else ""
            val locationDurationLabel = if (isSelected || isSos || isMovingTransit) rawDurationLabel else ""
            val showBatteryBadge = member.id != "me" && (isSelected || isSos || member.batteryPercentage <= 25 || member.isCharging)
            val isInCluster = layoutResult.clusters.any { it.contains(member.id) }
            val batteryForBadge = if (showBatteryBadge) member.batteryPercentage else -1
            val showStem = !isInCluster

            val memberIconId = "m_${member.id}_${markerColorHex}_${markerLabel}_${isSelected || isSos}_${member.photoPath}_${isOffline}_${timeLabel}_${locationDurationLabel}_${batteryForBadge}_${member.isCharging}_${animTick}_${showStem}"
            if (style.getImage(memberIconId) == null) {
                MapLibreOverlayManager.registerDrawable(
                    style,
                    memberIconId,
                    MapMarkerRenderer.getOrCreateMarkerDrawable(
                        context = context,
                        colorHex = markerColorHex,
                        emoji = markerLabel,
                        isSelected = isSelected || isSos,
                        photoPath = member.photoPath,
                        weatherEmoji = "",
                        isOffline = isOffline,
                        relativeTime = timeLabel,
                        locationDuration = locationDurationLabel,
                        batteryPercentage = batteryForBadge,
                        isCharging = member.isCharging,
                        animFrame = animTick,
                        showStem = showStem
                    )
                )
            }

            val feature = MapLibreOverlayManager.markerFeature(
                displayGeo.latitude, displayGeo.longitude, memberIconId, "member", member.id
            )
            latestMemberIconMeta[member.id] = Pair(memberIconId, showStem)
            if (showStem) stemMarkerFeatures.add(feature) else centerMarkerFeatures.add(feature)

            memberVisualStates.getOrPut(member.id) {
                MemberVisualState(
                    currentGeo = displayGeo,
                    targetGeo = displayGeo,
                    speedMph = member.speedMph,
                    bearingDeg = 0.0,
                    lastTargetUpdateTime = System.currentTimeMillis(),
                    isMoving = false
                )
            }
        }
    }

    private fun renderSelectedTrip(
        context: Context,
        style: Style,
        selectedTrip: CloudCompletedTrip?,
        snappedTripRoutes: Map<String, List<Pair<Double, Double>>>,
        haloLineFeatures: MutableList<Feature>,
        coreLineFeatures: MutableList<Feature>,
        centerMarkerFeatures: MutableList<Feature>
    ) {
        selectedTrip?.let { trip ->
            val snapped = snappedTripRoutes[trip.id]
            val rawPoints = if (trip.breadcrumbs.isNotEmpty()) {
                trip.breadcrumbs.map { LatLng(it.lat, it.lng) }
            } else if (trip.startLat != 0.0 && trip.endLat != 0.0) {
                listOf(LatLng(trip.startLat, trip.startLng), LatLng(trip.endLat, trip.endLng))
            } else {
                emptyList()
            }
            val tripPoints = if (!snapped.isNullOrEmpty() && snapped.size >= 2) {
                snapped.map { LatLng(it.first, it.second) }
            } else if (trip.transitMode.equals("TRAIN", ignoreCase = true)) {
                rawPoints
            } else if (rawPoints.size >= 3 && !TrailRouteEngine.hasSparseGaps(rawPoints.map { Pair(it.latitude, it.longitude) })) {
                rawPoints
            } else {
                emptyList()
            }

            if (tripPoints.size >= 2) {
                haloLineFeatures.add(MapLibreOverlayManager.lineFeature(tripPoints, "#FFFFFF", 11.0f, 0.82f))
                val isTrain = trip.transitMode.equals("TRAIN", ignoreCase = true)
                val tripColorHex = if (isTrain) "#0D9488" else "#00E5FF"
                coreLineFeatures.add(MapLibreOverlayManager.lineFeature(tripPoints, tripColorHex, 6.5f, 1.0f))

                val startIconId = "trip_start_pin"
                if (style.getImage(startIconId) == null) {
                    MapLibreOverlayManager.registerDrawable(
                        style,
                        startIconId,
                        MapMarkerRenderer.getOrCreateMarkerDrawable(
                            context = context, colorHex = "#00E676", emoji = "🟢", isSelected = false, showStem = false
                        )
                    )
                }
                centerMarkerFeatures.add(
                    MapLibreOverlayManager.markerFeature(tripPoints.first().latitude, tripPoints.first().longitude, startIconId, "pin", "trip_start")
                )

                val endIconId = "trip_end_pin"
                if (style.getImage(endIconId) == null) {
                    MapLibreOverlayManager.registerDrawable(
                        style,
                        endIconId,
                        MapMarkerRenderer.getOrCreateMarkerDrawable(
                            context = context, colorHex = "#FF1744", emoji = "🏁", isSelected = false, showStem = false
                        )
                    )
                }
                centerMarkerFeatures.add(
                    MapLibreOverlayManager.markerFeature(tripPoints.last().latitude, tripPoints.last().longitude, endIconId, "pin", "trip_end")
                )
            }
        }
    }
}
