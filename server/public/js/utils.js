/**
 * Pure Utility Helpers (HTML escaping, geo math, formatting, toasts)
 */

export function escapeHtml(value) {
    return String(value ?? '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}

export function showToast(message, type = 'info') {
    const container = document.getElementById('toastContainer');
    if (!container) return;

    const toast = document.createElement('div');
    toast.className = `toast ${type}`;
    const icons = { success: '✅', error: '❌', info: 'ℹ️' };

    const iconSpan = document.createElement('span');
    iconSpan.setAttribute('aria-hidden', 'true');
    iconSpan.textContent = icons[type] || 'ℹ️';

    const msgSpan = document.createElement('span');
    msgSpan.textContent = String(message ?? '');

    toast.append(iconSpan, msgSpan);
    container.appendChild(toast);

    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateX(100%)';
        setTimeout(() => toast.remove(), 300);
    }, 4000);
}

export function distanceMeters(lat1, lon1, lat2, lon2) {
    const R = 6371000;
    const dLat = (lat2 - lat1) * Math.PI / 180;
    const dLon = (lon2 - lon1) * Math.PI / 180;
    const a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
              Math.cos(lat1 * Math.PI / 180) * Math.cos(lat2 * Math.PI / 180) *
              Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

export function metersPerPixelAtZoom(lat, zoom) {
    const cosLat = Math.max(0.01, Math.cos(lat * Math.PI / 180.0));
    return (156543.03392 * cosLat) / Math.pow(2.0, Math.min(21.0, Math.max(2.0, zoom)));
}

export function getSafeEmoji(m) {
    if (!m) return '📱';
    const raw = (m.avatarEmoji || '').trim();
    if (raw && !raw.includes('ð') && !raw.includes('Ÿ') && !raw.includes('\ufffd') && !/^[ðŸ‘¨‘§¨\s\?]+$/.test(raw)) {
        return raw;
    }
    const clean = `${m.name || ''} ${m.id || ''}`.toLowerCase();
    if (clean.includes('eloise') || clean.includes('eloisa')) return '👧';
    if (clean.includes('annette') || clean.includes('mama') || clean.includes('wife')) return '👩';
    if (clean.includes('isabel')) return '🐼';
    if (clean.includes('louis') || clean.includes('dad') || clean.includes('father')) return '📱';
    return '📱';
}

const KNOWN_PHONES = {
    dad: '+447802436159',
    louis: '+447802436159',
    annette: '+447803171262',
    mama: '+447803171262',
    isabel: '+447760477416',
    eloise: ''
};

export function resolvePhoneNumber(member) {
    if (!member) return '';
    if (member.phone && member.phone.trim()) return member.phone.trim();
    const clean = `${member.name || ''} ${member.id || ''}`.toLowerCase();
    for (const [k, p] of Object.entries(KNOWN_PHONES)) {
        if (clean.includes(k) && p) return p;
    }
    return '';
}

export function formatDwellTime(sinceMs) {
    if (!sinceMs || sinceMs <= 0) return '';
    const diffMs = Date.now() - Number(sinceMs);
    if (diffMs < 60000) return '< 1m';
    const mins = Math.floor(diffMs / 60000);
    const hours = Math.floor(mins / 60);
    const days = Math.floor(hours / 24);
    if (days > 0) return `${days}d ${hours % 24}h`;
    if (hours > 0) return `${hours}h ${mins % 60}m`;
    return `${mins}m`;
}

export function getRelativeTime(timestamp) {
    if (!timestamp) return 'Never';
    const diffSec = Math.floor((Date.now() - Number(timestamp)) / 1000);
    if (diffSec < 10) return 'Just now';
    if (diffSec < 60) return `${diffSec}s ago`;
    if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m ago`;
    if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h ago`;
    return `${Math.floor(diffSec / 86400)}d ago`;
}

export function formatApkMb(bytes) {
    const num = Number(bytes) || 0;
    return num > 0 ? `${(num / (1024 * 1024)).toFixed(2)} MB` : 'unknown size';
}

export function formatOtaDate(ts) {
    const ms = Number(ts) || 0;
    return ms > 0 ? new Date(ms).toLocaleString() : 'Unknown time';
}

export function createTextNodeBox(className, text) {
    const div = document.createElement('div');
    div.className = className;
    div.textContent = text;
    return div;
}
