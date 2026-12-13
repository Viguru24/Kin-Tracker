/**
 * Interactive Leaflet GPS Radar Map, Geofences & Cluster Deconfliction
 */
import { state, el, getCurrentCircle } from './state.js';
import { distanceMeters, metersPerPixelAtZoom, getSafeEmoji, showToast } from './utils.js';
import { openDialog } from './dialogs.js';

let mapCallbacks = {
    onSaveGeofence: null,
    onOpenCircleConfig: null,
    onOpenCustomPlace: null
};

export function registerMapCallbacks(callbacks) {
    mapCallbacks = { ...mapCallbacks, ...callbacks };
}

export function initMap() {
    if (state.map) return;

    state.map = L.map('radarMap', {
        zoomControl: true,
        attributionControl: false,
        maxZoom: 21,
        minZoom: 2
    }).setView([51.329480, -0.119095], 14);

    const mapParam = new URLSearchParams(location.search).get('map');
    if (mapParam === 'classic' || mapParam === 'carto') localStorage.setItem('kinMapStyle', mapParam);
    const mapStyle = localStorage.getItem('kinMapStyle') || 'carto';

    if (mapStyle === 'classic') {
        L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}', {
            maxNativeZoom: 16,
            maxZoom: 21,
            attribution: 'Tiles &copy; Esri &mdash; Esri, DeLorme, NAVTEQ'
        }).addTo(state.map);

        L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/{z}/{y}/{x}', {
            maxNativeZoom: 16,
            maxZoom: 21,
            opacity: 0.9
        }).addTo(state.map);
    } else {
        L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}', {
            maxNativeZoom: 19,
            maxZoom: 21,
            attribution: 'Tiles &copy; Esri'
        }).addTo(state.map);
    }

    state.map.on('click', (e) => {
        if (!state.mapClickMode) return;
        const { lat, lng } = e.latlng;
        const currentCircle = getCurrentCircle();
        if (!currentCircle) return;

        if (state.mapClickMode === 'home' && mapCallbacks.onSaveGeofence) {
            mapCallbacks.onSaveGeofence(currentCircle.id, { homeLat: lat, homeLng: lng, isHomeCalibrated: true });
            showToast(`🏠 Home calibrated to ${lat.toFixed(6)}, ${lng.toFixed(6)}`, 'success');
        } else if (state.mapClickMode === 'work' && mapCallbacks.onSaveGeofence) {
            mapCallbacks.onSaveGeofence(currentCircle.id, { workLat: lat, workLng: lng, isWorkCalibrated: true });
            showToast(`🏢 Work calibrated to ${lat.toFixed(6)}, ${lng.toFixed(6)}`, 'success');
        } else if (state.mapClickMode === 'place') {
            el.placeLatInput.value = lat.toFixed(6);
            el.placeLngInput.value = lng.toFixed(6);
            openDialog(el.customPlaceModal);
            showToast(`📍 Place coordinates set to ${lat.toFixed(6)}, ${lng.toFixed(6)}`, 'info');
        }
        exitMapCalibrateMode();
    });

    state.map.on('zoomend', () => updateMapMarkers(state.members));
}

export function exitMapCalibrateMode() {
    state.mapClickMode = null;
    el.mapCalibrateBanner.classList.add('hidden');
    el.radarMap.style.cursor = '';
}

export function enterMapCalibrateMode(mode) {
    state.mapClickMode = mode;
    el.mapCalibrateBanner.classList.remove('hidden');
    const label = mode === 'home' ? '🏠 Home' : mode === 'work' ? '🏢 Work' : '📍 Custom Place';
    el.mapCalibrateText.innerText = `Click on the map to set ${label} coordinates`;
    el.radarMap.style.cursor = 'crosshair';
}

function isWorkDuplicateOfSchool(circle) {
    if (!circle || !circle.workLat || !circle.workLng) return false;
    const schools = [
        { latitude: 51.3301600, longitude: -0.1422829, radiusMeters: 220 },
        ...((circle.safeZones || []).filter((z) => String(z.iconName || '').toLowerCase() === 'school'))
    ];
    return schools.some((z) => (
        distanceMeters(Number(circle.workLat), Number(circle.workLng), Number(z.latitude), Number(z.longitude))
        <= Math.max(Number(z.radiusMeters || 150), 160) + 100
    ));
}

export function updateMapGeofences(circle) {
    if (!state.map) return;

    const homeName = circle.homeName || 'HOME';
    const homeEmoji = circle.homeEmoji || '🏠';
    const workName = circle.workName || 'WORK';
    const workEmoji = circle.workEmoji || '🏢';

    if (circle.homeLat && circle.homeLng) {
        const homeLatLng = [circle.homeLat, circle.homeLng];
        if (!state.homeCircleLayer) {
            state.homeCircleLayer = L.circle(homeLatLng, {
                radius: circle.homeRadiusMeters || 140,
                color: '#00ff88',
                fillColor: '#00ff88',
                fillOpacity: 0.15,
                weight: 2,
                dashArray: '4, 8'
            }).addTo(state.map);
        } else {
            state.homeCircleLayer.setLatLng(homeLatLng);
            state.homeCircleLayer.setRadius(circle.homeRadiusMeters || 140);
        }

        const homeIcon = L.divIcon({
            className: 'custom-radar-pin',
            html: `<div class="radar-pin-container"><div class="radar-pin-avatar" style="border-color:#00ff88">${homeEmoji}</div><div class="radar-pin-label">${homeName.toUpperCase()}</div></div>`,
            iconSize: [40, 50],
            iconAnchor: [20, 45]
        });

        if (!state.homeCenterMarker) {
            state.homeCenterMarker = L.marker(homeLatLng, { icon: homeIcon }).addTo(state.map);
            if (mapCallbacks.onOpenCircleConfig) state.homeCenterMarker.on('click', mapCallbacks.onOpenCircleConfig);
        } else {
            state.homeCenterMarker.setLatLng(homeLatLng);
            state.homeCenterMarker.setIcon(homeIcon);
        }
    }

    if (circle.workLat && circle.workLng && (circle.workLat !== 0 || circle.workLng !== 0) && !isWorkDuplicateOfSchool(circle)) {
        const workLatLng = [circle.workLat, circle.workLng];
        if (!state.workCircleLayer) {
            state.workCircleLayer = L.circle(workLatLng, {
                radius: circle.workRadiusMeters || 75,
                color: '#00f0ff',
                fillColor: '#00f0ff',
                fillOpacity: 0.15,
                weight: 2,
                dashArray: '4, 8'
            }).addTo(state.map);
        } else {
            state.workCircleLayer.setLatLng(workLatLng);
            state.workCircleLayer.setRadius(circle.workRadiusMeters || 75);
        }

        const workIcon = L.divIcon({
            className: 'custom-radar-pin',
            html: `<div class="radar-pin-container"><div class="radar-pin-avatar" style="border-color:#00f0ff">${workEmoji}</div><div class="radar-pin-label">${workName.toUpperCase()}</div></div>`,
            iconSize: [40, 50],
            iconAnchor: [20, 45]
        });

        if (!state.workCenterMarker) {
            state.workCenterMarker = L.marker(workLatLng, { icon: workIcon }).addTo(state.map);
            if (mapCallbacks.onOpenCircleConfig) state.workCenterMarker.on('click', mapCallbacks.onOpenCircleConfig);
        } else {
            state.workCenterMarker.setLatLng(workLatLng);
            state.workCenterMarker.setIcon(workIcon);
        }
    }

    const safeZones = circle.safeZones || [];
    const currentZoneIds = new Set(safeZones.map((z) => z.id));

    Object.keys(state.placeLayers).forEach((id) => {
        if (!currentZoneIds.has(id)) {
            state.map.removeLayer(state.placeLayers[id]);
            delete state.placeLayers[id];
        }
    });
    Object.keys(state.placeMarkers).forEach((id) => {
        if (!currentZoneIds.has(id)) {
            state.map.removeLayer(state.placeMarkers[id]);
            delete state.placeMarkers[id];
        }
    });

    safeZones.forEach((zone) => {
        const lat = Number(zone.latitude);
        const lng = Number(zone.longitude);
        if (!lat || !lng) return;

        const color = zone.colorHex || '#10B981';
        const emoji = zone.iconName || '🏫';
        const radius = Number(zone.radiusMeters) || 100;
        const zoneLatLng = [lat, lng];

        if (state.placeLayers[zone.id]) {
            state.placeLayers[zone.id].setLatLng(zoneLatLng);
            state.placeLayers[zone.id].setRadius(radius);
            state.placeLayers[zone.id].setStyle({ color, fillColor: color });
        } else {
            state.placeLayers[zone.id] = L.circle(zoneLatLng, {
                radius,
                color,
                fillColor: color,
                fillOpacity: 0.15,
                weight: 2,
                dashArray: '3, 6'
            }).addTo(state.map);
        }

        const placeIcon = L.divIcon({
            className: 'custom-radar-pin',
            html: `<div class="radar-pin-container"><div class="radar-pin-avatar" style="border-color:${color}; box-shadow: 0 0 14px ${color}88;">${emoji}</div><div class="radar-pin-label">${zone.name.toUpperCase()}</div></div>`,
            iconSize: [40, 50],
            iconAnchor: [20, 45]
        });

        if (state.placeMarkers[zone.id]) {
            state.placeMarkers[zone.id].setLatLng(zoneLatLng);
            state.placeMarkers[zone.id].setIcon(placeIcon);
        } else {
            const marker = L.marker(zoneLatLng, { icon: placeIcon }).addTo(state.map);
            if (mapCallbacks.onOpenCustomPlace) marker.on('click', () => mapCallbacks.onOpenCustomPlace(zone));
            state.placeMarkers[zone.id] = marker;
        }
    });
}

function isMemberMoving(m, lockedByStatus) {
    if (m.isComingHome) return true;
    if (lockedByStatus && Number(m.speedMph || 0) < 4.0) return false;
    if (m.speedMph && Number(m.speedMph) >= 3.5) return true;
    const s = (m.statusText || '').toLowerCase();
    return s.includes('walk') || s.includes('moving') || s.includes('driving')
        || s.includes('bike') || s.includes('transit') || s.includes('commute');
}

function layoutCluster(clusterList, anchorLat, anchorLng, adjustedCoordinates, isBarrierZone = false) {
    if (clusterList.length === 0) return;
    const currentZoom = state.map ? state.map.getZoom() : 15;
    const mPerPx = metersPerPixelAtZoom(anchorLat, currentZoom);

    if (clusterList.length === 1) {
        if (isBarrierZone) {
            const spreadRadiusMeters = 38.0 * mPerPx;
            const angle = -Math.PI / 2.0;
            const cosLat = Math.cos(anchorLat * Math.PI / 180.0);
            const deltaLat = (spreadRadiusMeters * Math.sin(angle)) / 111139.0;
            const deltaLng = (spreadRadiusMeters * Math.cos(angle)) / (111139.0 * cosLat);
            adjustedCoordinates[clusterList[0].id] = [anchorLat + deltaLat, anchorLng + deltaLng];
        } else {
            adjustedCoordinates[clusterList[0].id] = [Number(clusterList[0].y), Number(clusterList[0].x)];
        }
        return;
    }

    const count = clusterList.length;
    const radiusPx = count === 2 ? 40.0 : count === 3 ? 44.0 : count === 4 ? 48.0 : Math.max(48.0, 30.0 / Math.sin(Math.PI / count));
    const spreadRadiusMeters = radiusPx * mPerPx;
    const cosLat = Math.cos(anchorLat * Math.PI / 180.0);

    clusterList.sort((a, b) => String(a.id).localeCompare(String(b.id)));

    for (let idx = 0; idx < count; idx++) {
        const m = clusterList[idx];
        const angle = count === 2
            ? (idx === 0 ? (3.0 * Math.PI / 4.0) : (Math.PI / 4.0))
            : ((Math.PI / 2.0) + (idx * 2.0 * Math.PI / count));
        const deltaLat = (spreadRadiusMeters * Math.sin(angle)) / 111139.0;
        const deltaLng = (spreadRadiusMeters * Math.cos(angle)) / (111139.0 * cosLat);
        adjustedCoordinates[m.id] = [anchorLat + deltaLat, anchorLng + deltaLng];
    }
}

function computeClusterLayout(members, circle) {
    const homeLat = circle ? Number(circle.homeLat || 0) : 0;
    const homeLng = circle ? Number(circle.homeLng || 0) : 0;
    const homeRadius = Math.max(circle ? Number(circle.homeRadiusMeters || 140) : 140, 150);
    const workLat = circle ? Number(circle.workLat || 0) : 0;
    const workLng = circle ? Number(circle.workLng || 0) : 0;
    const workRadius = circle ? Number(circle.workRadiusMeters || 75) : 75;
    const isWorkCalibrated = Boolean(circle && circle.isWorkCalibrated) && !isWorkDuplicateOfSchool(circle);

    const safeZones = [
        ...((circle && circle.safeZones) || []).filter((z) => {
            const n = (z.name || '').toLowerCase();
            const zid = (z.id || '').toLowerCase();
            return zid !== 'zone_oasis_academy_byron' && zid !== 'zone_woodcote_school'
                && !n.includes('byron') && !(n.includes('woodcote') && n.includes('primary'));
        })
    ];
    const defaultSchool = { id: 'zone_woodcote_high_school', name: 'Woodcote High School', latitude: 51.3301600, longitude: -0.1422829, radiusMeters: 220 };
    if (!safeZones.some((z) => z.id === defaultSchool.id || String(z.name || '').toLowerCase() === defaultSchool.name.toLowerCase())) {
        safeZones.push(defaultSchool);
    }

    const adjustedCoordinates = {};
    const activeMembers = (members || []).filter((m) => Number(m.x) !== 0 && Number(m.y) !== 0);
    const homeCluster = [];
    const safeZoneClusters = {};
    const workCluster = [];
    const unassigned = [];

    activeMembers.forEach((m) => {
        const lat = Number(m.y);
        const lng = Number(m.x);
        const statusLower = (m.statusText || '').toLowerCase();
        const atHomeStatus = statusLower.includes('at home');
        const atWorkStatus = statusLower.includes('at work');
        const isHome = (homeLat && homeLng) && (distanceMeters(lat, lng, homeLat, homeLng) <= homeRadius || atHomeStatus);

        const matchedZone = !isHome ? safeZones.find((z) => {
            const effRadius = Math.max(Number(z.radiusMeters || 150), 140) + 25;
            const atZoneStatus = statusLower.includes(`at ${String(z.name || '').toLowerCase()}`);
            return distanceMeters(lat, lng, Number(z.latitude), Number(z.longitude)) <= effRadius || atZoneStatus;
        }) : null;
        const atZoneStatus = Boolean(matchedZone && statusLower.includes(`at ${String(matchedZone.name || '').toLowerCase()}`));
        const isWork = (isWorkCalibrated && workLat && workLng) && (distanceMeters(lat, lng, workLat, workLng) <= workRadius || atWorkStatus);

        if (isMemberMoving(m, atHomeStatus || atZoneStatus || atWorkStatus)) {
            adjustedCoordinates[m.id] = [lat, lng];
            return;
        }
        if (isHome) homeCluster.push(m);
        else if (matchedZone) {
            if (!safeZoneClusters[matchedZone.id]) safeZoneClusters[matchedZone.id] = [];
            safeZoneClusters[matchedZone.id].push(m);
        } else if (isWork) workCluster.push(m);
        else unassigned.push(m);
    });

    if (homeLat && homeLng && homeCluster.length > 0) layoutCluster(homeCluster, homeLat, homeLng, adjustedCoordinates, true);
    else homeCluster.forEach((m) => { adjustedCoordinates[m.id] = [Number(m.y), Number(m.x)]; });

    safeZones.forEach((z) => {
        const list = safeZoneClusters[z.id] || [];
        if (list.length > 0) layoutCluster(list, Number(z.latitude), Number(z.longitude), adjustedCoordinates, true);
    });

    if (isWorkCalibrated && workLat && workLng && workCluster.length > 0) layoutCluster(workCluster, workLat, workLng, adjustedCoordinates, true);
    else workCluster.forEach((m) => { adjustedCoordinates[m.id] = [Number(m.y), Number(m.x)]; });

    const currentZoom = state.map ? state.map.getZoom() : 15;
    const avgLat = activeMembers.length > 0 ? Number(activeMembers[0].y) : 51.33;
    const clusterThresholdMeters = Math.max(40.0, 60.0 * metersPerPixelAtZoom(avgLat, currentZoom));

    const visited = new Set();
    for (let i = 0; i < unassigned.length; i++) {
        const m1 = unassigned[i];
        if (visited.has(m1.id)) continue;
        const cluster = [m1];
        visited.add(m1.id);
        for (let j = i + 1; j < unassigned.length; j++) {
            const m2 = unassigned[j];
            if (!visited.has(m2.id) && distanceMeters(Number(m1.y), Number(m1.x), Number(m2.y), Number(m2.x)) < clusterThresholdMeters) {
                cluster.push(m2);
                visited.add(m2.id);
            }
        }
        if (cluster.length > 1) {
            const sumLat = cluster.reduce((s, m) => s + Number(m.y), 0);
            const sumLng = cluster.reduce((s, m) => s + Number(m.x), 0);
            layoutCluster(cluster, sumLat / cluster.length, sumLng / cluster.length, adjustedCoordinates, false);
        } else {
            adjustedCoordinates[m1.id] = [Number(m1.y), Number(m1.x)];
        }
    }

    const minMarkerSeparationPx = 54.0;
    const activeIds = activeMembers.map((m) => m.id);
    for (let iter = 0; iter < 2; iter++) {
        for (let i = 0; i < activeIds.length; i++) {
            const idA = activeIds[i];
            const posA = adjustedCoordinates[idA];
            if (!posA) continue;
            for (let j = i + 1; j < activeIds.length; j++) {
                const idB = activeIds[j];
                const posB = adjustedCoordinates[idB];
                if (!posB) continue;
                const midLat = (posA[0] + posB[0]) / 2.0;
                const minSep = minMarkerSeparationPx * metersPerPixelAtZoom(midLat, currentZoom);
                const distM = distanceMeters(posA[0], posA[1], posB[0], posB[1]);
                if (distM < minSep) {
                    const shiftM = (minSep - distM) / 2.0 + 1.0;
                    const cosLat = Math.max(0.01, Math.cos(midLat * Math.PI / 180.0));
                    if (distM < 0.1) {
                        const shiftLng = shiftM / (111139.0 * cosLat);
                        adjustedCoordinates[idA] = [posA[0], posA[1] - shiftLng];
                        adjustedCoordinates[idB] = [posB[0], posB[1] + shiftLng];
                    } else {
                        const angle = Math.atan2(posB[0] - posA[0], (posB[1] - posA[1]) * cosLat);
                        const shiftLat = (shiftM * Math.sin(angle)) / 111139.0;
                        const shiftLng = (shiftM * Math.cos(angle)) / (111139.0 * cosLat);
                        adjustedCoordinates[idA] = [posA[0] - shiftLat, posA[1] - shiftLng];
                        adjustedCoordinates[idB] = [posB[0] + shiftLat, posB[1] + shiftLng];
                    }
                }
            }
        }
    }

    return adjustedCoordinates;
}

export function updateMapMarkers(members, circle) {
    if (!state.map) return;

    const currentCircle = circle || getCurrentCircle();
    const coordsMap = computeClusterLayout(members, currentCircle);
    const currentMemberIds = new Set(members.map((m) => m.id));

    Object.keys(state.markers).forEach((id) => {
        if (!currentMemberIds.has(id)) {
            state.map.removeLayer(state.markers[id]);
            delete state.markers[id];
        }
    });

    members.forEach((m) => {
        const pos = coordsMap[m.id];
        if (!pos) return;
        const [lat, lng] = pos;
        const isAlarm = m.statusText === '🚨 ALARM';
        const color = m.avatarColorHex || '#00ff88';
        const emoji = getSafeEmoji(m);

        const icon = L.divIcon({
            className: 'custom-radar-pin',
            html: `<div class="radar-pin-container"><div class="radar-pin-avatar ${isAlarm ? 'alarm' : ''}" style="border-color:${isAlarm ? '#ff3366' : color}">${emoji}</div><div class="radar-pin-label">${m.name} (${m.batteryPercentage}%${m.isCharging ? '⚡' : ''})</div></div>`,
            iconSize: [40, 55],
            iconAnchor: [20, 48]
        });

        const popupContent = `
            <div class="map-popup-card">
                <div class="map-popup-header">
                    <span class="map-popup-avatar">${emoji}</span>
                    <div>
                        <div class="map-popup-name">${m.name}</div>
                        <div class="text-xs text-dim">${m.statusText || 'Active'}</div>
                    </div>
                </div>
                <div class="map-popup-stats">
                    <span>🔋 ${m.batteryPercentage}% ${m.isCharging ? '⚡' : ''}</span>
                    <span>${m.speedMph > 2 ? m.speedMph + ' mph' : 'Stationary'}</span>
                </div>
                <div class="map-popup-actions">
                    <a href="https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(lat)},${encodeURIComponent(lng)}" target="_blank" rel="noopener noreferrer" class="btn btn-xs btn-cyan">🗺️ Maps</a>
                    <button type="button" class="btn btn-xs ${isAlarm ? 'btn-danger' : 'btn-cyan'}" onclick="window.__kinTrackerRing('${m.id}')">${isAlarm ? '🔕 Silence' : '🔔 Ring Phone'}</button>
                    <button type="button" class="btn btn-xs btn-outline" onclick="window.__kinTrackerOpenMember('${m.id}')">⚙️ Details</button>
                </div>
            </div>
        `;

        if (state.markers[m.id]) {
            state.markers[m.id].setLatLng([lat, lng]);
            state.markers[m.id].setIcon(icon);
            if (state.markers[m.id].getPopup()) {
                state.markers[m.id].getPopup().setContent(popupContent);
            }
        } else {
            const marker = L.marker([lat, lng], { icon }).addTo(state.map);
            marker.bindPopup(popupContent, { offset: [0, -35] });
            state.markers[m.id] = marker;
        }
    });
}

export function fitMapToAll() {
    const bounds = [];
    const circle = getCurrentCircle();
    if (circle && circle.homeLat && circle.homeLng) bounds.push([circle.homeLat, circle.homeLng]);
    state.members.forEach((m) => { if (m.y && m.x) bounds.push([m.y, m.x]); });
    if (bounds.length > 0 && state.map) {
        state.map.fitBounds(bounds, { padding: [50, 50], maxZoom: 19 });
    }
}
