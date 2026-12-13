package com.example.ui

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.CloudCompletedTrip
import com.example.data.FamilyMember
import com.example.data.GeoUtils
import com.example.data.GroupPinMapping
import com.example.data.RemoteConfig
import com.example.data.SafeZone
import com.example.data.ShoppingItem
import com.example.data.TelemetryWebSocketManager
import com.example.data.TransitMode
import com.example.data.classifyTransitMode
import com.example.ui.map.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.geojson.Feature
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.hypot

const val MARKER_HOLD_MENU_DELAY_MS = 2200L

@Composable
fun RadarMap(
    members: List<FamilyMember>,
    selectedMemberId: String?,
    onSelectMember: (String?) -> Unit,
    focusMemberNonce: Int = 0,
    homeLat: Double,
    homeLng: Double,
    locationTrails: Map<String, List<Pair<Double, Double>>> = emptyMap(),
    snappedTripRoutes: Map<String, List<Pair<Double, Double>>> = emptyMap(),
    onRequestMemberTrailSnap: (String) -> Unit = {},
    onRequestTripRouteSnap: (CloudCompletedTrip) -> Unit = {},
    onTriggerSOS: () -> Unit = {},
    onTriggerCheckIn: () -> Unit = {},
    onSendReaction: (String, String) -> Unit = { _, _ -> },
    onSettingsClick: () -> Unit = {},
    onOpenWhatsApp: (FamilyMember) -> Unit = {},
    onOpenGoogleMaps: (FamilyMember) -> Unit = {},
    onUpdateMember: (FamilyMember) -> Unit = {},
    onDeleteMember: (String) -> Unit = {},
    onTriggerAlarm: (String) -> Unit = {},
    onToggleMemberTracking: (String) -> Unit = {},
    activeRingingMembers: Set<String> = emptySet(),
    activeGroupCreatorId: String = "",
    myDeviceUUID: String = "",
    onKickMember: (String) -> Unit = {},
    homeRadiusMeters: Double = 65.0,
    workLat: Double = 0.0,
    workLng: Double = 0.0,
    isWorkCalibrated: Boolean = false,
    workRadiusMeters: Double = 75.0,
    safeZones: List<SafeZone> = emptyList(),
    onAddSafeZone: (SafeZone) -> Unit = {},
    onDeleteSafeZone: (SafeZone) -> Unit = {},
    memberWeatherDetailed: Map<String, FamilyViewModel.WeatherInfo> = emptyMap(),
    isCircleDigestReset: Boolean = false,
    onResetCircleDigest: () -> Unit = {},
    groupPinMappings: List<GroupPinMapping> = emptyList(),
    activeGroupPinCode: String = "",
    onSwitchCircle: (String) -> Unit = {},
    routeTimeFilter: String = "today",
    onSelectRouteTimeFilter: (String) -> Unit = {},
    shoppingItems: List<ShoppingItem> = emptyList(),
    onOpenShoppingList: () -> Unit = {},
    onJoinGroupWithPin: (String) -> Unit = {},
    onJoinGroupWithPinWithResult: ((String, (Boolean, String) -> Unit) -> Unit)? = null,
    onCreateGroupWithPin: (String) -> Unit = {},
    isLocationPaused: Boolean = false,
    onToggleLocationPaused: (Boolean) -> Unit = {},
    isSettingsOpen: Boolean = false,
    onOpenNotificationHistory: () -> Unit = {},
    recentAlertCount: Int = 0,
    bottomPadding: Dp = 120.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        RemoteConfig.loadCached(context)
        RemoteConfig.refresh(context)
    }

    val effectiveWorkCalibrated = isWorkCalibrated && workLat != 0.0 && workLng != 0.0 &&
        !RemoteConfig.hideWorkZone &&
        !(RemoteConfig.hideWorkNearSchool && (safeZones + listOf(GeoUtils.DEFAULT_WOODCOTE_HIGH_SCHOOL)).any { z ->
            z.iconName.equals("school", ignoreCase = true) &&
                GeoUtils.distanceMeters(workLat, workLng, z.latitude, z.longitude) <= maxOf(z.radiusMeters, 160.0) + 100.0
        })

    val prefs = remember { context.getSharedPreferences("kintracker_prefs", Context.MODE_PRIVATE) }
    var mapTypeMode by remember {
        mutableStateOf(prefs.getString("mapTypeMode", "streets").let { if (it == "satellite" || it.isNullOrBlank()) "streets" else it })
    }
    LaunchedEffect(isSettingsOpen) {
        if (!isSettingsOpen) {
            val updated = prefs.getString("mapTypeMode", "streets").let { if (it == "satellite" || it.isNullOrBlank()) "streets" else it }
            if (updated != mapTypeMode) mapTypeMode = updated
        }
    }

    var memberForContextMenu by remember { mutableStateOf<FamilyMember?>(null) }
    var memberToEdit by remember { mutableStateOf<FamilyMember?>(null) }
    var memberToDelete by remember { mutableStateOf<FamilyMember?>(null) }
    var zoneToDelete by remember { mutableStateOf<SafeZone?>(null) }
    var showBatteryDialogForMember by remember { mutableStateOf<FamilyMember?>(null) }
    var showAddZoneDialog by remember { mutableStateOf(false) }
    var isDigestOpen by remember { mutableStateOf(false) }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleMode by remember { mutableStateOf<String?>(null) }
    val latestMemberIconMeta = remember { ConcurrentHashMap<String, Pair<String, Boolean>>() }
    val latestStaticCenterFeatures = remember { CopyOnWriteArrayList<Feature>() }
    var isCameraFollowingMe by remember { mutableStateOf(false) }
    var isFollowingSelectedMember by remember { mutableStateOf(true) }
    var mapZoomLevel by remember { mutableStateOf(15.5) }
    var isRouteTrailEnabled by remember { mutableStateOf(false) }
    var isUserInteractingWithMap by remember { mutableStateOf(false) }

    val selectedTrip by TelemetryWebSocketManager.selectedTrip.collectAsState()

    var animTick by remember { mutableStateOf(0) }
    val hasMovingMembers = remember(members) {
        members.any { it.speedMph >= 0.6 || classifyTransitMode(it.speedMph, it.statusText, it.id) != TransitMode.STATIONARY }
    }
    LaunchedEffect(hasMovingMembers, isSettingsOpen) {
        if (hasMovingMembers && !isSettingsOpen) {
            while (true) {
                delay(400)
                animTick = (animTick + 1) % 4
            }
        }
    }

    val visualCoordinates = remember { ConcurrentHashMap<String, LatLng>() }
    val memberVisualStates = remember { mutableMapOf<String, MemberVisualState>() }
    val stickyBarrierMembership = remember { mutableMapOf<String, String>() }
    val activeLayoutMembers = remember(members, isLocationPaused) {
        members.filter {
            !(it.isLocationPaused || (it.id == "me" && isLocationPaused) || it.statusText.contains("Paused", ignoreCase = true))
        }
    }
    val density = context.resources.displayMetrics.density
    val sharedClusterLayout = remember(
        activeLayoutMembers, safeZones, homeLat, homeLng, homeRadiusMeters,
        effectiveWorkCalibrated, workLat, workLng, workRadiusMeters,
        mapZoomLevel, density
    ) {
        computeClusterLayout(
            members = activeLayoutMembers,
            safeZones = safeZones,
            homeLat = homeLat,
            homeLng = homeLng,
            homeRadiusMeters = homeRadiusMeters,
            isWorkCalibrated = effectiveWorkCalibrated,
            workLat = workLat,
            workLng = workLng,
            workRadiusMeters = workRadiusMeters,
            previousBarrierMembership = stickyBarrierMembership.toMap(),
            zoomLevel = mapZoomLevel,
            density = density
        ).also {
            stickyBarrierMembership.clear()
            stickyBarrierMembership.putAll(it.barrierMembership)
        }
    }

    LaunchedEffect(sharedClusterLayout, activeLayoutMembers) {
        RadarMapMotionEngine.syncClusterTargets(
            activeMembers = activeLayoutMembers,
            clusterLayout = sharedClusterLayout,
            memberVisualStates = memberVisualStates,
            visualCoordinates = visualCoordinates
        )
    }

    val currentSelectedMemberId by rememberUpdatedState(selectedMemberId)
    val currentIsFollowingSelectedMember by rememberUpdatedState(isFollowingSelectedMember)
    val currentIsRouteTrailEnabled by rememberUpdatedState(isRouteTrailEnabled)
    val currentIsUserInteractingWithMap by rememberUpdatedState(isUserInteractingWithMap)
    val currentMembers by rememberUpdatedState(members)
    val currentSafeZones by rememberUpdatedState(safeZones)
    val currentOnSelectMember by rememberUpdatedState(onSelectMember)

    LaunchedEffect(isSettingsOpen) {
        if (isSettingsOpen) return@LaunchedEffect
        var lastFrameTime = SystemClock.uptimeMillis()
        while (isActive) {
            delay(16)
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameTime) / 1000.0).coerceIn(0.005, 0.08)
            lastFrameTime = now
            RadarMapMotionEngine.stepAnimationFrame(
                dt = dt,
                memberVisualStates = memberVisualStates,
                visualCoordinates = visualCoordinates,
                selectedMemberId = currentSelectedMemberId,
                isFollowingSelectedMember = currentIsFollowingSelectedMember,
                isRouteTrailEnabled = currentIsRouteTrailEnabled,
                isUserInteractingWithMap = currentIsUserInteractingWithMap,
                mapLibreRef = mapLibreRef,
                latestMemberIconMeta = latestMemberIconMeta,
                latestStaticCenterFeatures = latestStaticCenterFeatures
            )
        }
    }

    val selectedMember = members.firstOrNull {
        it.id == selectedMemberId ||
            (selectedMemberId != null && (
                it.id.contains(selectedMemberId, ignoreCase = true) ||
                    selectedMemberId.contains(it.id, ignoreCase = true) ||
                    it.name.equals(selectedMemberId, ignoreCase = true)
                ))
    }

    RadarMapCameraEffects(
        mapLibreRef = mapLibreRef,
        members = members,
        selectedMember = selectedMember,
        selectedMemberId = selectedMemberId,
        focusMemberNonce = focusMemberNonce,
        homeLat = homeLat,
        homeLng = homeLng,
        selectedTrip = selectedTrip,
        snappedTripRoutes = snappedTripRoutes,
        locationTrails = locationTrails,
        isRouteTrailEnabled = isRouteTrailEnabled,
        isCameraFollowingMe = isCameraFollowingMe,
        isFollowingSelectedMember = isFollowingSelectedMember,
        isUserInteractingWithMap = isUserInteractingWithMap,
        visualCoordinates = visualCoordinates,
        onRequestTripRouteSnap = onRequestTripRouteSnap,
        onRequestMemberTrailSnap = onRequestMemberTrailSnap,
        onSetFollowingSelectedMember = { isFollowingSelectedMember = it },
        onSetCameraFollowingMe = { isCameraFollowingMe = it },
        onSetRouteTrailEnabled = { isRouteTrailEnabled = it }
    )

    val markerHoldHandler = remember { Handler(Looper.getMainLooper()) }
    val cancelPendingMarkerHold = remember(markerHoldHandler) { { markerHoldHandler.removeCallbacksAndMessages(null) } }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapViewRef) {
        val mv = mapViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mv?.onStart()
                Lifecycle.Event.ON_RESUME -> mv?.onResume()
                Lifecycle.Event.ON_PAUSE -> { cancelPendingMarkerHold(); mv?.onPause() }
                Lifecycle.Event.ON_STOP -> { cancelPendingMarkerHold(); mv?.onStop() }
                Lifecycle.Event.ON_DESTROY -> { cancelPendingMarkerHold(); mv?.onDestroy() }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            cancelPendingMarkerHold()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(modifier = modifier.background(Color(0xFFE0E2EC)).testTag("radar_map_container")) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                createConfiguredRadarMapView(
                    context = ctx,
                    density = density,
                    homeLat = homeLat,
                    homeLng = homeLng,
                    mapTypeMode = mapTypeMode,
                    markerHoldHandler = markerHoldHandler,
                    cancelPendingMarkerHold = cancelPendingMarkerHold,
                    visualCoordinates = visualCoordinates,
                    getMapLibreRef = { mapLibreRef },
                    setMapLibreRef = { mapLibreRef = it },
                    setActiveStyleMode = { activeStyleMode = it },
                    getMapZoomLevel = { mapZoomLevel },
                    setMapZoomLevel = { mapZoomLevel = it },
                    getMembers = { currentMembers },
                    getSafeZones = { currentSafeZones },
                    onSelectMember = currentOnSelectMember,
                    setFollowingSelectedMember = { isFollowingSelectedMember = it },
                    setCameraFollowingMe = { isCameraFollowingMe = it },
                    setUserInteractingWithMap = { isUserInteractingWithMap = it },
                    onShowMemberContextMenu = { memberForContextMenu = it },
                    onShowZoneToDelete = { zoneToDelete = it }
                ).also { mapViewRef = it }
            },
            update = { _ ->
                @Suppress("UNUSED_VARIABLE") val currentZoom = mapZoomLevel
                val map = mapLibreRef ?: return@AndroidView

                if (activeStyleMode != mapTypeMode) {
                    activeStyleMode = mapTypeMode
                    map.setStyle(MapLibreOverlayManager.styleUrlForMode(mapTypeMode)) { loadedStyle ->
                        MapLibreOverlayManager.ensureLayers(loadedStyle)
                    }
                    return@AndroidView
                }

                val style = map.style ?: return@AndroidView
                if (!style.isFullyLoaded) return@AndroidView

                RadarMapOverlayRenderer.renderAllOverlays(
                    context = context,
                    style = style,
                    members = members,
                    selectedMember = selectedMember,
                    selectedMemberId = selectedMemberId,
                    isLocationPaused = isLocationPaused,
                    isRouteTrailEnabled = isRouteTrailEnabled,
                    homeLat = homeLat,
                    homeLng = homeLng,
                    isWorkCalibrated = effectiveWorkCalibrated,
                    workLat = workLat,
                    workLng = workLng,
                    workRadiusMeters = workRadiusMeters,
                    safeZones = safeZones,
                    sharedClusterLayout = sharedClusterLayout,
                    locationTrails = locationTrails,
                    selectedTrip = selectedTrip,
                    snappedTripRoutes = snappedTripRoutes,
                    animTick = animTick,
                    visualCoordinates = visualCoordinates,
                    memberVisualStates = memberVisualStates,
                    latestMemberIconMeta = latestMemberIconMeta,
                    latestStaticCenterFeatures = latestStaticCenterFeatures
                )
            }
        )

        var showCircleSwitcher by remember { mutableStateOf(false) }
        var showAddDeviceDialog by remember { mutableStateOf(false) }
        var addDeviceInitialTab by remember { mutableStateOf(0) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 10.dp, end = 10.dp)
                .align(Alignment.TopCenter)
                .zIndex(95f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MapTopHudBar(
                recentAlertCount = recentAlertCount,
                onOpenNotificationHistory = onOpenNotificationHistory,
                activeGroupPinCode = activeGroupPinCode,
                groupPinMappings = groupPinMappings,
                memberCount = members.size,
                isCircleSwitcherOpen = showCircleSwitcher,
                onToggleCircleSwitcher = { showCircleSwitcher = !showCircleSwitcher },
                onSettingsClick = { showCircleSwitcher = false; onSettingsClick() }
            )
            TripPlaybackCard(selectedTrip = selectedTrip)
            MemberFollowTrailHud(
                selectedMember = selectedMember,
                isLocationPaused = isLocationPaused,
                isFollowingSelectedMember = isFollowingSelectedMember,
                onFollowMember = {
                    isFollowingSelectedMember = true
                    if (selectedMember != null && selectedMember.x != 0.0 && selectedMember.y != 0.0) {
                        mapLibreRef?.let { map ->
                            val targetGeo = visualCoordinates[selectedMember.id] ?: LatLng(selectedMember.y, selectedMember.x)
                            val targetZoom = if (map.cameraPosition.zoom < 12.0) 16.0 else map.cameraPosition.zoom
                            map.animateCamera(CameraUpdateFactory.newLatLngZoom(targetGeo, targetZoom), 400)
                        }
                    }
                },
                onDismissMemberSelection = { onSelectMember(null) },
                isRouteTrailEnabled = isRouteTrailEnabled,
                onToggleRouteTrail = { isRouteTrailEnabled = !isRouteTrailEnabled },
                onOpenGoogleMaps = { selectedMember?.let { onOpenGoogleMaps(it) } },
                onOpenMemberActions = { selectedMember?.let { memberForContextMenu = it } },
                routeTimeFilter = routeTimeFilter,
                onSelectRouteTimeFilter = onSelectRouteTimeFilter
            )
            WeatherHudOverlay(members = members, selectedMemberId = selectedMemberId, memberWeatherDetailed = memberWeatherDetailed)
            ShoppingListTickerPill(shoppingItems = shoppingItems, onOpenShoppingList = onOpenShoppingList)
        }

        MapControlsOverlay(
            isCameraFollowingMe = isCameraFollowingMe,
            onWhereAmINow = {
                val meLoc = members.firstOrNull { it.id == "me" }
                if (meLoc != null && meLoc.y != 0.0 && meLoc.x != 0.0) {
                    onSelectMember("me")
                    isCameraFollowingMe = !isCameraFollowingMe
                    if (isCameraFollowingMe) isFollowingSelectedMember = true
                    mapLibreRef?.let { map ->
                        val targetZoom = if (map.cameraPosition.zoom < 12.0) 15.5 else map.cameraPosition.zoom
                        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(meLoc.y, meLoc.x), targetZoom), 400)
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd)
        )

        RadarMapDialogsHost(
            members = members,
            homeLat = homeLat,
            homeLng = homeLng,
            myDeviceUUID = myDeviceUUID,
            activeGroupCreatorId = activeGroupCreatorId,
            isRouteTrailEnabled = isRouteTrailEnabled,
            onToggleRouteTrail = { isRouteTrailEnabled = !isRouteTrailEnabled },
            activeRingingMembers = activeRingingMembers,
            memberForContextMenu = memberForContextMenu,
            onDismissContextMenu = { memberForContextMenu = null },
            onOpenWhatsApp = onOpenWhatsApp,
            onOpenGoogleMaps = onOpenGoogleMaps,
            onTriggerSOS = onTriggerSOS,
            onSendReaction = onSendReaction,
            onTriggerAlarm = onTriggerAlarm,
            onToggleMemberTracking = onToggleMemberTracking,
            onKickMember = onKickMember,
            memberToEdit = memberToEdit,
            onEditMember = { memberToEdit = it },
            onDismissEditMember = { memberToEdit = null },
            onUpdateMember = onUpdateMember,
            memberToDelete = memberToDelete,
            onRequestDeleteMember = { memberToDelete = it },
            onDismissDeleteMember = { memberToDelete = null },
            onDeleteMember = onDeleteMember,
            showBatteryDialogForMember = showBatteryDialogForMember,
            onDismissBatteryDialog = { showBatteryDialogForMember = null },
            zoneToDelete = zoneToDelete,
            onDismissDeleteZone = { zoneToDelete = null },
            onDeleteSafeZone = onDeleteSafeZone,
            showAddZoneDialog = showAddZoneDialog,
            onDismissAddZone = { showAddZoneDialog = false },
            onAddSafeZone = onAddSafeZone,
            isDigestOpen = isDigestOpen,
            isCircleDigestReset = isCircleDigestReset,
            onResetCircleDigest = onResetCircleDigest,
            onDismissDigest = { isDigestOpen = false },
            showAddDeviceDialog = showAddDeviceDialog,
            addDeviceInitialTab = addDeviceInitialTab,
            onDismissAddDevice = { showAddDeviceDialog = false },
            groupPinMappings = groupPinMappings,
            activeGroupPinCode = activeGroupPinCode,
            onJoinGroupWithPin = onJoinGroupWithPin,
            onJoinGroupWithPinWithResult = onJoinGroupWithPinWithResult,
            onCreateGroupWithPin = onCreateGroupWithPin,
            showCircleSwitcher = showCircleSwitcher,
            onDismissCircleSwitcher = { showCircleSwitcher = false },
            onSwitchCircle = onSwitchCircle,
            onOpenAddDeviceTab = { tab ->
                addDeviceInitialTab = tab
                showAddDeviceDialog = true
            }
        )
    }
}
