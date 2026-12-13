/**
 * Family Roster Cards, Remote Phone Ringing & Member Control Modal
 */
import { state, el } from './state.js';
import {
    escapeHtml,
    formatDwellTime,
    getRelativeTime,
    getSafeEmoji,
    resolvePhoneNumber,
    showToast,
    createTextNodeBox
} from './utils.js';
import { apiRequest } from './api.js';
import { openDialog } from './dialogs.js';
import { playDashboardRingChime } from './audio.js';

let rosterCallbacks = {
    onReloadCircles: null,
    onReRenderCircle: null
};

export function registerRosterCallbacks(callbacks) {
    rosterCallbacks = { ...rosterCallbacks, ...callbacks };
}

export function openGoogleMapsForMember(m) {
    if (!m || (!m.y && !m.x) || (m.y === 0 && m.x === 0)) {
        alert(`No GPS coordinates available for ${m ? m.name : 'this device'}.`);
        return;
    }
    const lat = encodeURIComponent(m.y);
    const lng = encodeURIComponent(m.x);
    window.open(`https://www.google.com/maps/search/?api=1&query=${lat},${lng}`, '_blank', 'noopener,noreferrer');
}

export async function toggleRingPhone(memberId) {
    const member = state.members.find((m) => m.id === memberId)
        || state.members.find((m) => m.name.toLowerCase() === memberId.toLowerCase());
    const isAlarm = member && member.statusText === '🚨 ALARM';
    const targetName = member ? member.name : memberId;

    try {
        if (isAlarm) {
            await apiRequest(`/api/admin/members/${encodeURIComponent(memberId)}/stop-ring`, { method: 'POST' });
            showToast(`🔕 Stopped ringing ${targetName}'s phone`, 'info');
            if (state.ringingTimers[memberId]) {
                clearInterval(state.ringingTimers[memberId]);
                delete state.ringingTimers[memberId];
            }
        } else {
            const confirmed = window.confirm(
                `Sound loud alarm on ${targetName}'s phone?\n\nThis will sound a sovereign siren at maximum volume even if their device is set to silent.`
            );
            if (!confirmed) return;
            playDashboardRingChime();
            const res = await apiRequest(`/api/admin/members/${encodeURIComponent(memberId)}/ring`, {
                method: 'POST',
                body: JSON.stringify({ durationMs: 60000 })
            });
            if (res && res.pushed === false) {
                showToast(`⚠️ Local alarm set for ${targetName}, but cloud VPS push failed — phone may not ring`, 'error');
            } else {
                showToast(`🚨 Ringing ${targetName}'s phone at MAX volume!`, 'error');
            }
            startRingCountdown(memberId, 60);
        }
        if (rosterCallbacks.onReloadCircles) await rosterCallbacks.onReloadCircles();
        if (member && el.memberControlModal.open && el.ctrlMemberId.value === member.id) {
            const refreshed = state.members.find((m) => m.id === member.id);
            if (refreshed) openMemberControlModal(refreshed);
        }
    } catch (err) {
        showToast(`Failed to ring phone: ${err.message}`, 'error');
    }
}

export function startRingCountdown(memberId, seconds) {
    if (state.ringingTimers[memberId]) {
        clearInterval(state.ringingTimers[memberId]);
    }
    let remaining = seconds;
    state.ringingTimers[memberId] = setInterval(() => {
        remaining--;
        if (remaining <= 0) {
            clearInterval(state.ringingTimers[memberId]);
            delete state.ringingTimers[memberId];
            if (rosterCallbacks.onReloadCircles) rosterCallbacks.onReloadCircles();
        } else if (rosterCallbacks.onReRenderCircle) {
            rosterCallbacks.onReRenderCircle();
        }
    }, 1000);
}

export function renderMembersList(members) {
    if (!members || members.length === 0) {
        el.membersList.replaceChildren(
            createTextNodeBox('empty-state', 'No devices registered in this circle.')
        );
        return;
    }

    el.membersList.replaceChildren();
    members.forEach((m) => {
        const card = document.createElement('div');
        const isAlarm = m.statusText === '🚨 ALARM';
        card.className = `member-card ${isAlarm ? 'alarm-active' : ''}`;
        card.setAttribute('tabindex', '0');
        card.setAttribute('role', 'button');
        card.setAttribute('aria-label', `Open controls for ${m.name}`);

        const badgeClass = isAlarm ? 'alarm'
            : m.isLocationPaused ? 'paused'
            : (m.speedMph > 5 ? 'moving' : 'home');

        const relativeTime = getRelativeTime(m.lastActive);
        const dwellStr = (m.locationSince && Number(m.locationSince) > 0 && Number(m.speedMph || 0) < 1.0 && !m.isLocationPaused)
            ? formatDwellTime(m.locationSince)
            : '';

        const safeName = escapeHtml(m.name);
        const safeStatus = escapeHtml(m.statusText || 'Active');
        const safeColor = escapeHtml(isAlarm ? '#ff3366' : (m.avatarColorHex || '#00ff88'));

        card.innerHTML = `
            <div class="member-card-content">
                <div class="member-main">
                    <div class="member-avatar" style="border-color: ${safeColor}" title="Click to open ${safeName}'s location in Google Maps">
                        ${getSafeEmoji(m)}
                    </div>
                    <div class="member-name-group">
                        <div class="member-name">${safeName}</div>
                        <div class="member-status-line">
                            <span class="member-badge ${badgeClass}">${safeStatus}</span>
                            ${m.speedMph > 2 ? `<span>${Number(m.speedMph)} mph</span>` : ''}
                            ${dwellStr ? `<span class="member-dwell-badge">📍 here ${escapeHtml(dwellStr)}</span>` : ''}
                        </div>
                    </div>
                </div>
                <div class="member-actions-col">
                    <button type="button" class="btn-gmaps" title="Open ${safeName}'s exact location in Google Maps" aria-label="Open ${safeName}'s location in Google Maps">
                        <span aria-hidden="true">🗺️</span>
                        <span>Maps</span>
                    </button>
                    <button type="button" class="btn-ring-phone ${isAlarm ? 'ringing' : ''}" title="Ring ${safeName}'s phone loudly">
                        <span aria-hidden="true">${isAlarm ? '🚨' : '🔔'}</span>
                        <span>${isAlarm ? 'Ringing...' : 'Ring Phone'}</span>
                    </button>
                    <div class="member-telemetry-col">
                        <div class="battery-pill ${m.isCharging ? 'charging' : (m.batteryPercentage < 20 ? 'low' : '')}">
                            ${m.isCharging ? '⚡' : '🔋'} ${Number(m.batteryPercentage)}%
                        </div>
                        <div class="member-last-active">${escapeHtml(relativeTime)}</div>
                    </div>
                </div>
            </div>
        `;

        const gmapsBtn = card.querySelector('.btn-gmaps');
        if (gmapsBtn) {
            gmapsBtn.addEventListener('click', (e) => {
                e.stopPropagation();
                openGoogleMapsForMember(m);
            });
        }

        const avatarEl = card.querySelector('.member-avatar');
        if (avatarEl) {
            avatarEl.style.cursor = 'pointer';
            avatarEl.addEventListener('click', (e) => {
                e.stopPropagation();
                openGoogleMapsForMember(m);
            });
        }

        const ringBtn = card.querySelector('.btn-ring-phone');
        if (ringBtn) {
            ringBtn.addEventListener('click', (e) => {
                e.stopPropagation();
                toggleRingPhone(m.id);
            });
        }

        card.addEventListener('click', () => openMemberControlModal(m));
        card.addEventListener('keydown', (e) => {
            if (e.target === card && e.key === 'Enter') openMemberControlModal(m);
        });
        card.addEventListener('keyup', (e) => {
            if (e.target === card && e.key === ' ') {
                e.preventDefault();
                openMemberControlModal(m);
            }
        });
        el.membersList.appendChild(card);
    });
}

export function openMemberControlModal(member) {
    el.ctrlMemberId.value = member.id;
    el.ctrlMemberName.value = member.name || '';
    el.ctrlMemberEmoji.value = getSafeEmoji(member);
    el.ctrlMemberColor.value = member.avatarColorHex || '#00ff88';
    el.ctrlMemberLat.value = member.y || '';
    el.ctrlMemberLng.value = member.x || '';
    el.ctrlMemberBattery.value = member.batteryPercentage || 100;
    el.ctrlMemberSpeed.value = member.speedMph || 0;
    el.ctrlMemberStatus.value = member.statusText || 'Active';
    el.ctrlMemberCharging.checked = Boolean(member.isCharging);
    el.ctrlMemberPaused.checked = Boolean(member.isLocationPaused);

    if (el.ctrlHeaderAvatar) {
        el.ctrlHeaderAvatar.innerText = getSafeEmoji(member);
        el.ctrlHeaderAvatar.style.borderColor = member.avatarColorHex || '#00ff88';
    }
    if (el.memberModalTitle) {
        el.memberModalTitle.innerText = `${member.name}'s Device`;
    }
    if (el.memberModalSubtitle) {
        const rel = getRelativeTime(member.lastActive);
        el.memberModalSubtitle.innerText = `Battery: ${member.batteryPercentage}% ${member.isCharging ? '⚡' : ''} • Last active: ${rel}`;
    }

    if (el.ctrlGoogleMapsLink) {
        if (member.y && member.x && (member.y !== 0 || member.x !== 0)) {
            el.ctrlGoogleMapsLink.href = `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(member.y)},${encodeURIComponent(member.x)}`;
            el.ctrlGoogleMapsLink.classList.remove('hidden');
        } else {
            el.ctrlGoogleMapsLink.classList.add('hidden');
        }
    }

    const phone = resolvePhoneNumber(member);
    if (el.ctrlCallPhoneLink) {
        if (phone) {
            el.ctrlCallPhoneLink.href = `tel:${phone}`;
            el.ctrlCallPhoneLink.innerText = `📞 Call ${phone}`;
            el.ctrlCallPhoneLink.classList.remove('hidden');
        } else {
            el.ctrlCallPhoneLink.classList.add('hidden');
        }
    }

    const isAlarm = member.statusText === '🚨 ALARM';
    const ringBanner = document.querySelector('.ring-action-banner');
    if (ringBanner) {
        ringBanner.classList.toggle('ringing-active', isAlarm);
    }

    if (el.ringPulseIcon) el.ringPulseIcon.innerText = isAlarm ? '🚨' : '🔔';
    if (el.ringActionTitle) el.ringActionTitle.innerText = isAlarm ? `🚨 Ringing ${member.name}'s Phone...` : `Ring ${member.name}'s Phone Loudly`;
    if (el.ringActionSubtitle) el.ringActionSubtitle.innerText = isAlarm ? 'Phone is sounding maximum volume sovereign siren' : 'Sounds a high-decibel siren on their phone (even if on silent)';
    if (el.ringBtnIcon) el.ringBtnIcon.innerText = isAlarm ? '🔕' : '🔔';
    if (el.ringBtnText) el.ringBtnText.innerText = isAlarm ? 'Silence Siren' : 'Ring Phone Now';
    if (el.ctrlPrimaryRingBtn) {
        el.ctrlPrimaryRingBtn.className = isAlarm ? 'btn btn-danger btn-glow btn-ring-main' : 'btn btn-primary btn-glow btn-ring-main';
    }

    el.ctrlTriggerAlarmBtn.innerText = isAlarm ? '✅ Silence SOS Alarm' : '🚨 Trigger SOS Alarm';
    el.ctrlTriggerAlarmBtn.className = isAlarm ? 'btn btn-sm btn-emerald' : 'btn btn-sm btn-danger';

    openDialog(el.memberControlModal);
}
