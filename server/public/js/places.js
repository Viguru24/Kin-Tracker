/**
 * Geofence Configuration & Custom Places Manager
 */
import { state, el, getCurrentCircle } from './state.js';
import { escapeHtml, showToast, createTextNodeBox } from './utils.js';
import { apiRequest } from './api.js';
import { openDialog, closeDialog } from './dialogs.js';

let onCirclesChanged = null;

export function registerPlacesCallback(cb) {
    onCirclesChanged = cb;
}

export function openCircleConfigModal() {
    const circle = getCurrentCircle();
    if (!circle) return;

    el.cfgCircleName.value = circle.name || 'Family Circle';
    if (el.cfgCircleEmoji) el.cfgCircleEmoji.value = circle.iconEmoji || '👑';
    el.cfgInviteCode.value = circle.inviteCode || circle.legacyPin || '';

    if (el.cfgHomeName) el.cfgHomeName.value = circle.homeName || 'Home';
    if (el.cfgHomeEmoji) el.cfgHomeEmoji.value = circle.homeEmoji || '🏠';
    el.cfgHomeLat.value = circle.homeLat || '';
    el.cfgHomeLng.value = circle.homeLng || '';
    el.cfgHomeRadius.value = circle.homeRadiusMeters || 140;
    el.cfgHomeCalibrated.checked = Boolean(circle.isHomeCalibrated);

    if (el.cfgWorkName) el.cfgWorkName.value = circle.workName || 'Work';
    if (el.cfgWorkEmoji) el.cfgWorkEmoji.value = circle.workEmoji || '🏢';
    el.cfgWorkLat.value = circle.workLat || '';
    el.cfgWorkLng.value = circle.workLng || '';
    el.cfgWorkRadius.value = circle.workRadiusMeters || 75;
    el.cfgWorkCalibrated.checked = Boolean(circle.isWorkCalibrated);

    renderCustomPlacesList(circle.safeZones || [], circle.id);
    openDialog(el.circleConfigModal);
}

export function renderCustomPlacesList(safeZones, circleId) {
    if (!el.customSafeZonesList) return;
    el.customSafeZonesList.replaceChildren();

    if (!safeZones || safeZones.length === 0) {
        el.customSafeZonesList.replaceChildren(
            createTextNodeBox(
                'text-dim text-xs',
                'No additional places configured. Click "+ Add Place" above to add schools, workplaces, or family spots.'
            )
        );
        return;
    }

    safeZones.forEach((zone) => {
        const card = document.createElement('div');
        card.className = 'place-item-card';
        const safeName = escapeHtml(zone.name);
        const safeColor = escapeHtml(zone.colorHex || '#10B981');
        const safeIcon = escapeHtml(zone.iconName || '🏫');

        card.innerHTML = `
            <div class="place-item-left">
                <div class="place-icon-badge" style="border-color: ${safeColor}">${safeIcon}</div>
                <div>
                    <div class="place-name">${safeName}</div>
                    <div class="place-meta">${Number(zone.latitude).toFixed(5)}, ${Number(zone.longitude).toFixed(5)} &bull; ${Number(zone.radiusMeters || 100)}m radius</div>
                </div>
            </div>
            <div class="place-actions">
                <button type="button" class="btn btn-xs btn-outline btn-locate-place" title="Locate on map" aria-label="Locate ${safeName} on map">🗺️</button>
                <button type="button" class="btn btn-xs btn-secondary btn-edit-place" aria-label="Edit ${safeName}">✏️ Edit</button>
                <button type="button" class="btn btn-xs btn-outline-danger btn-delete-place" aria-label="Delete ${safeName}">🗑️</button>
            </div>
        `;

        card.querySelector('.btn-locate-place').addEventListener('click', (e) => {
            e.stopPropagation();
            closeDialog(el.circleConfigModal);
            if (state.map) {
                state.map.flyTo([Number(zone.latitude), Number(zone.longitude)], 16);
            }
        });

        card.querySelector('.btn-edit-place').addEventListener('click', (e) => {
            e.stopPropagation();
            openCustomPlaceModal(zone);
        });

        card.querySelector('.btn-delete-place').addEventListener('click', async (e) => {
            e.stopPropagation();
            if (!confirm(`Delete place "${zone.name}"?`)) return;
            try {
                await apiRequest(`/api/admin/circles/${circleId}/safe-zones/${zone.id}`, { method: 'DELETE' });
                showToast(`Deleted place "${zone.name}"`, 'success');
                if (onCirclesChanged) await onCirclesChanged();
                const updated = getCurrentCircle();
                if (updated) renderCustomPlacesList(updated.safeZones || [], circleId);
            } catch (err) {
                showToast(`Failed to delete place: ${err.message}`, 'error');
            }
        });

        el.customSafeZonesList.appendChild(card);
    });
}

export function openCustomPlaceModal(place = null) {
    if (!el.customPlaceModal) return;
    if (place) {
        el.customPlaceModalTitle.innerText = `✏️ Edit Place: ${place.name}`;
        el.placeId.value = place.id;
        el.placeNameInput.value = place.name;
        el.placeEmojiInput.value = place.iconName || '🏫';
        el.placeLatInput.value = place.latitude;
        el.placeLngInput.value = place.longitude;
        el.placeRadiusInput.value = place.radiusMeters || 100;
        el.placeColorInput.value = place.colorHex || '#10B981';
    } else {
        el.customPlaceModalTitle.innerText = '📍 Add Family Place / School / Work';
        el.placeId.value = '';
        el.placeNameInput.value = '';
        el.placeEmojiInput.value = '🏫';
        const currentCircle = getCurrentCircle();
        el.placeLatInput.value = currentCircle?.homeLat || '';
        el.placeLngInput.value = currentCircle?.homeLng || '';
        el.placeRadiusInput.value = 100;
        el.placeColorInput.value = '#10B981';
    }
    openDialog(el.customPlaceModal);
}

export async function saveGeofenceLocation(circleId, updates) {
    try {
        await apiRequest(`/api/admin/circles/${circleId}`, {
            method: 'PUT',
            body: JSON.stringify(updates)
        });
        if (onCirclesChanged) await onCirclesChanged();
    } catch (err) {
        showToast(`Failed to update geofence: ${err.message}`, 'error');
    }
}
