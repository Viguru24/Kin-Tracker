package com.example.ui.map

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import com.example.data.FamilyMember
import com.example.data.GeoUtils
import com.example.data.SafeZone
import com.example.ui.MARKER_HOLD_MENU_DELAY_MS
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.hypot

internal fun createConfiguredRadarMapView(
    context: Context,
    density: Float,
    homeLat: Double,
    homeLng: Double,
    mapTypeMode: String,
    markerHoldHandler: Handler,
    cancelPendingMarkerHold: () -> Unit,
    visualCoordinates: ConcurrentHashMap<String, LatLng>,
    getMapLibreRef: () -> MapLibreMap?,
    setMapLibreRef: (MapLibreMap) -> Unit,
    setActiveStyleMode: (String) -> Unit,
    getMapZoomLevel: () -> Double,
    setMapZoomLevel: (Double) -> Unit,
    getMembers: () -> List<FamilyMember>,
    getSafeZones: () -> List<SafeZone>,
    onSelectMember: (String) -> Unit,
    setFollowingSelectedMember: (Boolean) -> Unit,
    setCameraFollowingMe: (Boolean) -> Unit,
    setUserInteractingWithMap: (Boolean) -> Unit,
    onShowMemberContextMenu: (FamilyMember) -> Unit,
    onShowZoneToDelete: (SafeZone) -> Unit
): MapView {
    return MapView(context).apply {
        clipToOutline = true
        onCreate(null)
        onStart()
        onResume()

        fun focusMemberOnMap(map: MapLibreMap, member: FamilyMember) {
            onSelectMember(member.id)
            setFollowingSelectedMember(true)
            val targetGeo = visualCoordinates[member.id] ?: LatLng(member.y, member.x)
            val targetZoom = maxOf(map.cameraPosition.zoom, 16.0)
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(targetGeo, targetZoom), 400)
        }

        var downX = 0f
        var downY = 0f
        var suppressNextMapClick = false
        val holdSlopPx = 18f * density

        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelPendingMarkerHold()
                    suppressNextMapClick = false
                    if (event.pointerCount == 1) {
                        downX = event.x
                        downY = event.y
                        val holdX = downX
                        val holdY = downY
                        markerHoldHandler.postDelayed({
                            val map = getMapLibreRef() ?: return@postDelayed
                            if (!v.isAttachedToWindow) return@postDelayed
                            val hitFeature = RadarMapOverlayRenderer.findHitMarkerFeature(map, PointF(holdX, holdY), 24f * density) ?: return@postDelayed
                            val kind = hitFeature.getStringProperty("kind")
                            val hitId = hitFeature.getStringProperty("id")
                            if (kind == "member" && hitId != null) {
                                getMembers().firstOrNull { it.id == hitId }?.let { tappedMember ->
                                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    suppressNextMapClick = true
                                    focusMemberOnMap(map, tappedMember)
                                    onShowMemberContextMenu(tappedMember)
                                }
                            } else if (kind == "zone" && hitId != null) {
                                GeoUtils.withDefaultSafeZones(getSafeZones()).firstOrNull { it.id == hitId }?.let { tappedZone ->
                                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    suppressNextMapClick = true
                                    onShowZoneToDelete(tappedZone)
                                }
                            }
                        }, MARKER_HOLD_MENU_DELAY_MS)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1 || hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > holdSlopPx) {
                        cancelPendingMarkerHold()
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancelPendingMarkerHold()
            }
            false
        }

        getMapAsync { map ->
            setMapLibreRef(map)
            map.uiSettings.isCompassEnabled = false
            map.uiSettings.isLogoEnabled = false
            map.uiSettings.isAttributionEnabled = true
            map.cameraPosition = CameraPosition.Builder().target(LatLng(homeLat, homeLng)).zoom(15.5).build()

            setActiveStyleMode(mapTypeMode)
            map.setStyle(MapLibreOverlayManager.styleUrlForMode(mapTypeMode)) { style ->
                MapLibreOverlayManager.ensureLayers(style)
            }

            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    setUserInteractingWithMap(true)
                    setFollowingSelectedMember(false)
                    setCameraFollowingMe(false)
                }
            }
            map.addOnCameraMoveListener {
                val z = map.cameraPosition.zoom
                if (abs(z - getMapZoomLevel()) > 0.15) setMapZoomLevel(z)
            }
            map.addOnCameraIdleListener {
                setUserInteractingWithMap(false)
                val z = map.cameraPosition.zoom
                if (abs(z - getMapZoomLevel()) > 0.05) setMapZoomLevel(z)
            }
            map.addOnMapClickListener { latLng ->
                if (suppressNextMapClick) {
                    suppressNextMapClick = false
                    return@addOnMapClickListener true
                }
                val firstHit = RadarMapOverlayRenderer.findHitMarkerFeature(map, map.projection.toScreenLocation(latLng), 20f * density)
                if (firstHit != null) {
                    val kind = firstHit.getStringProperty("kind")
                    val hitId = firstHit.getStringProperty("id")
                    if (kind == "member" && hitId != null) {
                        getMembers().firstOrNull { it.id == hitId }?.let { tappedMember ->
                            focusMemberOnMap(map, tappedMember)
                            return@addOnMapClickListener true
                        }
                    } else if (kind == "zone" && hitId != null) {
                        GeoUtils.withDefaultSafeZones(getSafeZones()).firstOrNull { it.id == hitId }?.let { tappedZone ->
                            map.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(tappedZone.latitude, tappedZone.longitude), maxOf(map.cameraPosition.zoom, 16.0)),
                                400
                            )
                            return@addOnMapClickListener true
                        }
                    }
                }
                false
            }
        }
    }
}
