/**
 * KIN-TRACKER SOVEREIGN VPS RADAR & COMMAND CENTER
 * Main Application Bootstrap & Event Orchestrator (ES Module)
 */
import { state, el, initDomRefs, getCurrentCircle } from './state.js';
import { showToast, createTextNodeBox } from './utils.js';
import { apiRequest, registerUnauthorizedHandler } from './api.js';
import { openDialog, closeDialog, setupDialogControls } from './dialogs.js';
import { initModals } from './modals.js';
import { startListeningAudio, stopListeningAudio } from './audio.js';
import {
    initMap,
    enterMapCalibrateMode,
    exitMapCalibrateMode,
    updateMapGeofences,
    updateMapMarkers,
    fitMapToAll,
    registerMapCallbacks
} from './map.js';
import {
    renderMembersList,
    openMemberControlModal,
    toggleRingPhone,
    registerRosterCallbacks
} from './roster.js';
import {
    openCircleConfigModal,
    renderCustomPlacesList,
    openCustomPlaceModal,
    saveGeofenceLocation,
    registerPlacesCallback
} from './places.js';
import { loadOtaBackups, registerOtaCallback } from './ota.js';
import {
    loadStats,
    updateStatsView,
    loadEvents,
    clearEventStream
} from './telemetry.js';

// 1. AUTHENTICATION
async function checkAuth() {
    if (!state.adminKey) {
        showLogin();
        return;
    }
    try {
        await apiRequest('/api/admin/auth/check');
        showDashboard();
    } catch (_) {
        showLogin();
    }
}

function showLogin() {
    el.dashboardApp.classList.add('hidden');
    if (state.pollTimer) clearInterval(state.pollTimer);
    if (state.pollAbortController) state.pollAbortController.abort();
    openDialog(el.authModal);
}

function showDashboard() {
    closeDialog(el.authModal);
    el.dashboardApp.classList.remove('hidden');
    initMap();
    fetchInitialData();
    startPolling();
}

function handleLogout() {
    state.adminKey = '';
    localStorage.removeItem('kt_admin_key');
    if (state.pollTimer) clearInterval(state.pollTimer);
    if (state.pollAbortController) state.pollAbortController.abort();
    if (state.audioWs) state.audioWs.close();
    showLogin();
}

// 2. DATA FETCHING & POLLING
async function fetchInitialData() {
    await Promise.all([
        loadCircles(),
        loadStats(),
        loadEvents()
    ]);
}

function startPolling() {
    if (state.pollTimer) clearInterval(state.pollTimer);
    state.pollTimer = setInterval(async () => {
        if (document.hidden || !state.adminKey) return;
        if (state.pollAbortController) state.pollAbortController.abort();
        state.pollAbortController = new AbortController();
        const { signal } = state.pollAbortController;
        await Promise.allSettled([
            loadCircles(false, signal),
            loadStats(false, signal),
            loadEvents(false, signal)
        ]);
    }, 3000);
}

async function loadCircles(updatePicker = true, signal = undefined) {
    try {
        const data = await apiRequest('/api/admin/circles', signal ? { signal } : {});
        state.circles = data.circles || [];

        if (state.circles.length === 0) {
            el.membersList.replaceChildren(
                createTextNodeBox('empty-state', 'No family circles found.')
            );
            return;
        }

        if (!state.currentCircleId || !state.circles.find((c) => c.id === state.currentCircleId)) {
            state.currentCircleId = state.circles[0].id;
        }

        if (updatePicker) renderCirclePicker();
        renderCurrentCircle();
    } catch (err) {
        console.error('Failed to load circles:', err);
    }
}

function renderCirclePicker() {
    el.circleSelect.replaceChildren();
    state.circles.forEach((circle) => {
        const opt = document.createElement('option');
        opt.value = circle.id;
        opt.innerText = `${circle.name} (${circle.inviteCode || circle.legacyPin || 'NO PIN'})`;
        if (circle.id === state.currentCircleId) opt.selected = true;
        el.circleSelect.appendChild(opt);
    });
}

function renderCurrentCircle() {
    const circle = getCurrentCircle();
    if (!circle) return;

    el.mapCircleName.innerText = circle.name;
    el.inviteCodeDisplay.innerText = circle.inviteCode || circle.legacyPin || 'KT-4666';
    state.members = circle.members || [];

    updateStatsView(circle);
    updateMapGeofences(circle);
    updateMapMarkers(state.members, circle);
    renderMembersList(state.members);
}

// 3. EVENT LISTENERS SETUP
function bindGpsHelper(btn, onPosition) {
    if (!btn) return;
    btn.addEventListener('click', () => {
        if (!navigator.geolocation) return showToast('Geolocation not supported in browser', 'error');
        navigator.geolocation.getCurrentPosition(onPosition, (err) => showToast(err.message, 'error'));
    });
}

function setupEventListeners() {
    el.loginForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const key = el.adminKeyInput.value.trim();
        try {
            const data = await apiRequest('/api/admin/login', {
                method: 'POST',
                body: JSON.stringify({ key })
            });
            state.adminKey = data.token;
            localStorage.setItem('kt_admin_key', state.adminKey);
            showDashboard();
            showToast('Welcome to Kin-Tracker Console', 'success');
        } catch (err) {
            el.loginError.innerText = err.message || 'Invalid passcode';
            el.loginError.classList.remove('hidden');
        }
    });

    el.logoutBtn.addEventListener('click', handleLogout);

    el.refreshBtn.addEventListener('click', async () => {
        await fetchInitialData();
        showToast('Telemetry refreshed', 'info');
    });

    el.circleSelect.addEventListener('change', (e) => {
        state.currentCircleId = e.target.value;
        renderCurrentCircle();
        fitMapToAll();
    });

    el.copyInviteBtn.addEventListener('click', () => {
        const code = el.inviteCodeDisplay.innerText;
        navigator.clipboard.writeText(code);
        showToast(`Copied code "${code}" to clipboard`, 'success');
    });

    el.regenInviteBtn.addEventListener('click', async () => {
        const circle = getCurrentCircle();
        if (!circle || !confirm(`Regenerate invite code for "${circle.name}"?`)) return;
        try {
            const res = await apiRequest(`/api/admin/circles/${circle.id}/regenerate-code`, { method: 'POST' });
            showToast(`New Invite Code generated: ${res.inviteCode}`, 'success');
            await loadCircles(false);
        } catch (err) {
            showToast(`Failed to regenerate code: ${err.message}`, 'error');
        }
    });

    el.fitMapBtn.addEventListener('click', fitMapToAll);
    el.focusHomeBtn.addEventListener('click', () => {
        const circle = getCurrentCircle();
        if (circle && circle.homeLat && circle.homeLng && state.map) {
            state.map.flyTo([circle.homeLat, circle.homeLng], 18);
        }
    });
    el.focusWorkBtn.addEventListener('click', () => {
        const circle = getCurrentCircle();
        if (circle && circle.workLat && circle.workLng && state.map) {
            state.map.flyTo([circle.workLat, circle.workLng], 18);
        }
    });

    el.mapClickCalibrateHomeBtn.addEventListener('click', () => enterMapCalibrateMode('home'));
    el.mapClickCalibrateWorkBtn.addEventListener('click', () => enterMapCalibrateMode('work'));
    el.cancelMapCalibrateBtn.addEventListener('click', exitMapCalibrateMode);

    el.openCircleConfigBtn.addEventListener('click', openCircleConfigModal);
    el.circleConfigForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const circle = getCurrentCircle();
        if (!circle) return;
        const updates = {
            name: el.cfgCircleName.value.trim(),
            iconEmoji: el.cfgCircleEmoji ? el.cfgCircleEmoji.value.trim() : '👑',
            homeName: el.cfgHomeName ? el.cfgHomeName.value.trim() : 'Home',
            homeEmoji: el.cfgHomeEmoji ? el.cfgHomeEmoji.value.trim() : '🏠',
            homeLat: Number(el.cfgHomeLat.value),
            homeLng: Number(el.cfgHomeLng.value),
            homeRadiusMeters: Number(el.cfgHomeRadius.value),
            isHomeCalibrated: el.cfgHomeCalibrated.checked,
            workName: el.cfgWorkName ? el.cfgWorkName.value.trim() : 'Work',
            workEmoji: el.cfgWorkEmoji ? el.cfgWorkEmoji.value.trim() : '🏢',
            workLat: Number(el.cfgWorkLat.value),
            workLng: Number(el.cfgWorkLng.value),
            workRadiusMeters: Number(el.cfgWorkRadius.value),
            isWorkCalibrated: el.cfgWorkCalibrated.checked
        };
        await saveGeofenceLocation(circle.id, updates);
        closeDialog(el.circleConfigModal);
        showToast('Places & calibration settings updated successfully', 'success');
    });

    if (el.cfgPickHomeOnMapBtn) {
        el.cfgPickHomeOnMapBtn.addEventListener('click', () => {
            closeDialog(el.circleConfigModal);
            enterMapCalibrateMode('home');
        });
    }
    if (el.cfgPickWorkOnMapBtn) {
        el.cfgPickWorkOnMapBtn.addEventListener('click', () => {
            closeDialog(el.circleConfigModal);
            enterMapCalibrateMode('work');
        });
    }

    bindGpsHelper(el.cfgSetHomeCurrentGPS, (pos) => {
        el.cfgHomeLat.value = pos.coords.latitude.toFixed(6);
        el.cfgHomeLng.value = pos.coords.longitude.toFixed(6);
        el.cfgHomeCalibrated.checked = true;
        showToast('Home set to current browser GPS position', 'info');
    });
    bindGpsHelper(el.cfgSetWorkCurrentGPS, (pos) => {
        el.cfgWorkLat.value = pos.coords.latitude.toFixed(6);
        el.cfgWorkLng.value = pos.coords.longitude.toFixed(6);
        el.cfgWorkCalibrated.checked = true;
        showToast('Work set to current browser GPS position', 'info');
    });

    if (el.addNewPlaceBtn) {
        el.addNewPlaceBtn.addEventListener('click', () => openCustomPlaceModal(null));
    }
    bindGpsHelper(el.placeSetCurrentGPS, (pos) => {
        el.placeLatInput.value = pos.coords.latitude.toFixed(6);
        el.placeLngInput.value = pos.coords.longitude.toFixed(6);
        showToast('Place set to browser GPS', 'info');
    });
    if (el.placePickOnMapBtn) {
        el.placePickOnMapBtn.addEventListener('click', () => {
            closeDialog(el.customPlaceModal);
            enterMapCalibrateMode('place');
        });
    }

    if (el.customPlaceForm) {
        el.customPlaceForm.addEventListener('submit', async (e) => {
            e.preventDefault();
            const circle = getCurrentCircle();
            if (!circle) return;
            const placeData = {
                id: el.placeId.value.trim() || undefined,
                name: el.placeNameInput.value.trim(),
                iconName: el.placeEmojiInput.value.trim() || '🏫',
                latitude: Number(el.placeLatInput.value),
                longitude: Number(el.placeLngInput.value),
                radiusMeters: Number(el.placeRadiusInput.value) || 100,
                colorHex: el.placeColorInput.value || '#10B981'
            };
            try {
                await apiRequest(`/api/admin/circles/${circle.id}/safe-zones`, {
                    method: 'POST',
                    body: JSON.stringify(placeData)
                });
                closeDialog(el.customPlaceModal);
                showToast(`Saved place "${placeData.name}"`, 'success');
                await loadCircles(false);
                const updated = getCurrentCircle();
                if (updated && el.circleConfigModal.open) {
                    renderCustomPlacesList(updated.safeZones || [], updated.id);
                }
            } catch (err) {
                showToast(`Failed to save place: ${err.message}`, 'error');
            }
        });
    }

    el.memberControlForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const memberId = el.ctrlMemberId.value;
        const updates = {
            name: el.ctrlMemberName.value.trim(),
            avatarEmoji: el.ctrlMemberEmoji.value.trim(),
            avatarColorHex: el.ctrlMemberColor.value,
            lat: Number(el.ctrlMemberLat.value),
            lng: Number(el.ctrlMemberLng.value),
            batteryPercentage: Number(el.ctrlMemberBattery.value),
            speedMph: Number(el.ctrlMemberSpeed.value),
            statusText: el.ctrlMemberStatus.value.trim(),
            isCharging: el.ctrlMemberCharging.checked,
            isLocationPaused: el.ctrlMemberPaused.checked
        };
        try {
            await apiRequest(`/api/admin/members/${memberId}/update`, {
                method: 'POST',
                body: JSON.stringify(updates)
            });
            closeDialog(el.memberControlModal);
            showToast(`Device ${updates.name} updated`, 'success');
            await loadCircles(false);
        } catch (err) {
            showToast(`Failed to update device: ${err.message}`, 'error');
        }
    });

    if (el.ctrlPrimaryRingBtn) {
        el.ctrlPrimaryRingBtn.addEventListener('click', async () => {
            const memberId = el.ctrlMemberId.value;
            if (memberId) await toggleRingPhone(memberId);
        });
    }
    if (el.ctrlLocateOnMapBtn) {
        el.ctrlLocateOnMapBtn.addEventListener('click', () => {
            const lat = Number(el.ctrlMemberLat.value);
            const lng = Number(el.ctrlMemberLng.value);
            if (lat && lng && state.map) {
                closeDialog(el.memberControlModal);
                state.map.flyTo([lat, lng], 19, { animate: true, duration: 1.2 });
                const memberId = el.ctrlMemberId.value;
                if (state.markers[memberId]) state.markers[memberId].openPopup();
            }
        });
    }

    el.ctrlTriggerAlarmBtn.addEventListener('click', async () => {
        const memberId = el.ctrlMemberId.value;
        const member = state.members.find((m) => m.id === memberId);
        const isAlarm = member && member.statusText === '🚨 ALARM';
        if (!isAlarm && !window.confirm(`Trigger emergency SOS distress alarm for ${member ? member.name : memberId}?`)) {
            return;
        }
        try {
            const res = await apiRequest(`/api/admin/members/${encodeURIComponent(memberId)}/toggle-alarm`, { method: 'POST' });
            closeDialog(el.memberControlModal);
            showToast(res.isAlarm ? '🚨 SOS Distress Alarm Triggered' : '✅ SOS Alarm Resolved', res.isAlarm ? 'error' : 'success');
            await loadCircles(false);
        } catch (err) {
            showToast(`Alarm toggle failed: ${err.message}`, 'error');
        }
    });

    el.resolveAllSosBtn.addEventListener('click', async () => {
        const circle = getCurrentCircle();
        if (!circle) return;
        try {
            for (const m of (circle.members || [])) {
                if (m.statusText === '🚨 ALARM') {
                    await apiRequest(`/api/admin/members/${m.id}/toggle-alarm`, { method: 'POST' });
                }
            }
            showToast('All active SOS distress alarms resolved', 'success');
            await loadCircles(false);
            await loadStats();
        } catch (err) {
            showToast(`Failed to resolve alarms: ${err.message}`, 'error');
        }
    });

    el.ctrlKickMemberBtn.addEventListener('click', async () => {
        const memberId = el.ctrlMemberId.value;
        const circle = getCurrentCircle();
        if (!circle || !confirm('Are you sure you want to remove this device from the circle?')) return;
        try {
            await apiRequest(`/api/admin/circles/${circle.id}/members/${memberId}`, { method: 'DELETE' });
            closeDialog(el.memberControlModal);
            showToast('Device removed from circle', 'success');
            await loadCircles(false);
        } catch (err) {
            showToast(`Failed to remove device: ${err.message}`, 'error');
        }
    });

    el.broadcastBtn.addEventListener('click', () => {
        el.broadcastMessageInput.value = '';
        openDialog(el.broadcastModal);
    });
    el.broadcastForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const msg = el.broadcastMessageInput.value.trim();
        const circle = getCurrentCircle();
        try {
            await apiRequest('/api/admin/broadcast', {
                method: 'POST',
                body: JSON.stringify({ circleId: circle?.id, message: msg, statusText: msg })
            });
            closeDialog(el.broadcastModal);
            showToast('Broadcast sent to all circle devices', 'success');
            await loadCircles(false);
        } catch (err) {
            showToast(`Broadcast failed: ${err.message}`, 'error');
        }
    });

    el.backupModalBtn.addEventListener('click', () => openDialog(el.backupModal));
    if (el.otaModalBtn && el.otaModal) {
        el.otaModalBtn.addEventListener('click', () => {
            openDialog(el.otaModal);
            loadOtaBackups();
        });
    }
    if (el.refreshOtaBtn) el.refreshOtaBtn.addEventListener('click', loadOtaBackups);

    el.downloadBackupBtn.addEventListener('click', async () => {
        try {
            const res = await fetch('/api/admin/backup/export', { headers: { 'x-admin-key': state.adminKey } });
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const blob = await res.blob();
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = `kin-tracker-backup-${new Date().toISOString().slice(0, 10)}.json`;
            document.body.appendChild(a);
            a.click();
            a.remove();
            URL.revokeObjectURL(url);
            showToast('Database backup downloaded', 'success');
        } catch (err) {
            showToast(`Backup download failed: ${err.message}`, 'error');
        }
    });

    el.restoreFileInput.addEventListener('change', (e) => {
        el.executeRestoreBtn.disabled = !e.target.files.length;
    });
    el.executeRestoreBtn.addEventListener('click', async () => {
        const file = el.restoreFileInput.files[0];
        if (!file || !confirm('WARNING: Restoring will overwrite the current database. Proceed?')) return;
        try {
            const json = JSON.parse(await file.text());
            await apiRequest('/api/admin/backup/import', {
                method: 'POST',
                body: JSON.stringify(json)
            });
            closeDialog(el.backupModal);
            showToast('Database snapshot restored successfully!', 'success');
            await loadCircles();
        } catch (err) {
            showToast(`Restore failed: ${err.message}`, 'error');
        }
    });

    el.startListenAudioBtn.addEventListener('click', startListeningAudio);
    el.stopListenAudioBtn.addEventListener('click', stopListeningAudio);
    el.clearLogsBtn.addEventListener('click', clearEventStream);

    setupDialogControls(el.authModal);

    document.addEventListener('visibilitychange', () => {
        if (document.hidden) {
            if (state.pollAbortController) state.pollAbortController.abort();
        } else if (state.adminKey && !el.dashboardApp.classList.contains('hidden')) {
            fetchInitialData();
        }
    });
}

// 4. BOOTSTRAP
window.__kinTrackerRing = (memberId) => toggleRingPhone(memberId);
window.__kinTrackerOpenMember = (memberId) => {
    const m = state.members.find((item) => item.id === memberId);
    if (m) openMemberControlModal(m);
};

document.addEventListener('DOMContentLoaded', () => {
    initModals();
    initDomRefs();
    registerUnauthorizedHandler(handleLogout);
    registerPlacesCallback(() => loadCircles(false));
    registerOtaCallback(() => loadEvents());
    registerRosterCallbacks({
        onReloadCircles: () => loadCircles(false),
        onReRenderCircle: renderCurrentCircle
    });
    registerMapCallbacks({
        onSaveGeofence: saveGeofenceLocation,
        onOpenCircleConfig: openCircleConfigModal,
        onOpenCustomPlace: openCustomPlaceModal
    });
    setupEventListeners();
    checkAuth();
});
