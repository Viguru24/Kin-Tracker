/**
 * Server Telemetry, Stats Bar & Real-Time Event Stream
 */
import { state, el } from './state.js';
import { escapeHtml, createTextNodeBox } from './utils.js';
import { apiRequest } from './api.js';
import { updateAudioRelayUI } from './audio.js';

export async function loadStats(_ignored = false, signal = undefined) {
    try {
        const data = await apiRequest('/api/admin/stats', signal ? { signal } : {});
        state.stats = data.system || {};
        state.audioStats = data.audio || {};

        if (state.stats.uptimeSeconds) {
            const hours = Math.floor(state.stats.uptimeSeconds / 3600);
            const mins = Math.floor((state.stats.uptimeSeconds % 3600) / 60);
            el.serverUptime.innerText = `${hours}h ${mins}m`;
        }
        if (state.stats.processRssMB) {
            el.serverRam.innerText = `${state.stats.processRssMB} MB`;
        }

        if (data.activeAlarms && data.activeAlarms.length > 0) {
            el.globalSosBanner.classList.remove('hidden');
            const alarmNames = data.activeAlarms.map((a) => a.member.name).join(', ');
            el.sosBannerText.innerText = `🚨 ACTIVE SOS DISTRESS: ${alarmNames.toUpperCase()}`;
        } else {
            el.globalSosBanner.classList.add('hidden');
        }

        updateAudioRelayUI();
    } catch (err) {
        console.error('Failed to load stats:', err);
    }
}

export function updateStatsView(circle) {
    const members = circle.members || [];
    const activeCount = members.filter((m) => (Date.now() - Number(m.lastActive || 0)) < 15 * 60 * 1000).length;
    el.statActiveCount.innerText = activeCount;
    el.statTotalCount.innerText = `/ ${members.length} registered`;

    if (members.length > 0) {
        const totalBat = members.reduce((sum, m) => sum + (Number(m.batteryPercentage) || 0), 0);
        const avgBat = Math.round(totalBat / members.length);
        const chargingCount = members.filter((m) => m.isCharging).length;
        el.statAvgBattery.innerText = `${avgBat}%`;
        el.statChargingCount.innerText = `⚡ ${chargingCount} charging`;
    } else {
        el.statAvgBattery.innerText = '--%';
        el.statChargingCount.innerText = '0 charging';
    }

    el.statHomeStatus.innerText = `Home ${circle.homeRadiusMeters || 140}m`;
    el.statHomeStatus.className = `stat-tag ${circle.isHomeCalibrated ? 'success' : 'info'}`;
    el.statWorkStatus.innerText = `Work ${circle.workRadiusMeters || 75}m`;
    el.statWorkStatus.className = `stat-tag ${circle.isWorkCalibrated ? 'success' : 'info'}`;
}

export async function loadEvents(_ignored = false, signal = undefined) {
    try {
        const data = await apiRequest('/api/admin/events?limit=40', signal ? { signal } : {});
        state.events = data.events || [];
        renderEventStream();
    } catch (_) {}
}

export function renderEventStream() {
    el.eventStreamContainer.replaceChildren();
    if (state.events.length === 0) {
        el.eventStreamContainer.replaceChildren(
            createTextNodeBox('text-dim', 'No events recorded yet.')
        );
        return;
    }

    state.events.forEach((evt) => {
        const row = document.createElement('div');
        row.className = 'event-row';
        const timeStr = new Date(evt.timestamp).toLocaleTimeString();
        const safeType = escapeHtml(evt.type);
        row.innerHTML = `
            <span class="event-time">${escapeHtml(timeStr)}</span>
            <span class="event-tag ${safeType}">${safeType}</span>
            <span class="event-msg">${escapeHtml(evt.message)}</span>
        `;
        el.eventStreamContainer.appendChild(row);
    });
}

export function clearEventStream() {
    el.eventStreamContainer.replaceChildren(
        createTextNodeBox('text-dim', 'Logs view cleared.')
    );
}
