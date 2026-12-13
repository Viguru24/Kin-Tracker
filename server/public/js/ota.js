/**
 * Live OTA Releases & Rollback Modal Controller
 */
import { el } from './state.js';
import { formatApkMb, formatOtaDate, showToast, createTextNodeBox } from './utils.js';
import { apiRequest } from './api.js';

let onOtaChanged = null;

export function registerOtaCallback(cb) {
    onOtaChanged = cb;
}

function renderOtaModal(data) {
    const current = data?.current || null;
    const backups = Array.isArray(data?.backups) ? data.backups : [];

    if (el.otaCurrentCard) {
        el.otaCurrentCard.replaceChildren();
        if (!current) {
            el.otaCurrentCard.appendChild(
                createTextNodeBox('text-dim text-sm', 'No live OTA metadata found on server.')
            );
        } else {
            const top = document.createElement('div');
            top.className = 'ota-card-top';

            const titleWrap = document.createElement('div');
            titleWrap.className = 'ota-version-title';
            const livePill = document.createElement('span');
            livePill.className = 'ota-live-pill';
            livePill.textContent = 'LIVE ON RA';
            const titleText = document.createElement('span');
            titleText.textContent = `v${current.versionName || '?'} (code ${current.versionCode || '?'})`;
            titleWrap.append(livePill, titleText);
            top.appendChild(titleWrap);

            if (typeof current.apkUrl === 'string' && /^https?:\/\//i.test(current.apkUrl)) {
                const dl = document.createElement('a');
                const sep = current.apkUrl.includes('?') ? '&' : '?';
                dl.href = `${current.apkUrl}${sep}token=81e5632c_pin_group`;
                dl.target = '_blank';
                dl.rel = 'noopener noreferrer';
                dl.className = 'btn btn-xs btn-outline';
                dl.textContent = '⬇️ Download Active APK';
                top.appendChild(dl);
            }

            const notes = document.createElement('div');
            notes.className = 'ota-backup-notes';
            notes.textContent = current.releaseNotes || 'No release notes.';

            const sub = document.createElement('div');
            sub.className = 'ota-backup-sub mono';
            sub.textContent = `Published: ${formatOtaDate(current.publishedAt)}${current.restoredFromBackupId ? ` · Restored from ${current.restoredFromBackupId}` : ''}`;

            el.otaCurrentCard.append(top, notes, sub);
        }
    }

    if (el.otaBackupCount) {
        el.otaBackupCount.textContent = `${backups.length} archived`;
    }

    if (el.otaBackupsList) {
        el.otaBackupsList.replaceChildren();
        if (backups.length === 0) {
            el.otaBackupsList.appendChild(
                createTextNodeBox(
                    'empty-state',
                    'No archived OTA builds available yet. Future uploads automatically archive the previous version.'
                )
            );
            return;
        }

        backups.forEach((b) => {
            const item = document.createElement('div');
            item.className = 'ota-backup-item';

            const meta = document.createElement('div');
            meta.className = 'ota-backup-meta';

            const verRow = document.createElement('div');
            verRow.className = 'ota-version-title';
            verRow.textContent = `v${b.versionName || '?'} · code ${b.versionCode || '?'}`;

            const notes = document.createElement('div');
            notes.className = 'ota-backup-notes';
            notes.textContent = b.releaseNotes || 'No release notes.';

            const sub = document.createElement('div');
            sub.className = 'ota-backup-sub mono';
            sub.textContent = `${formatApkMb(b.apkSize)} · Archived ${formatOtaDate(b.archivedAt)} · ID: ${b.backupId}`;

            meta.append(verRow, notes, sub);

            const actions = document.createElement('div');
            actions.className = 'ota-backup-actions';

            const isSameActive = current && Number(current.versionCode) === Number(b.versionCode);
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = isSameActive ? 'btn btn-xs btn-outline' : 'btn btn-xs btn-amber';
            btn.textContent = isSameActive ? 'Re-apply Build' : `↩️ Rollback to v${b.versionName}`;
            btn.addEventListener('click', () => triggerOtaRollback(b, btn));

            actions.appendChild(btn);
            item.append(meta, actions);
            el.otaBackupsList.appendChild(item);
        });
    }
}

export async function loadOtaBackups() {
    if (!el.otaCurrentCard || !el.otaBackupsList) return;
    el.otaCurrentCard.replaceChildren(
        createTextNodeBox('text-dim text-sm', 'Loading live OTA version from Ra...')
    );
    try {
        const data = await apiRequest('/api/admin/ota/backups?app=kin-tracker');
        renderOtaModal(data);
    } catch (err) {
        el.otaCurrentCard.replaceChildren(
            createTextNodeBox('alert-box error', `Could not load OTA builds: ${err.message}`)
        );
        el.otaBackupsList.replaceChildren();
    }
}

async function triggerOtaRollback(backup, btn) {
    const label = `v${backup.versionName} (code ${backup.versionCode})`;
    if (!confirm(`Roll back the live OTA server to ${label}?\n\nDevices checking for updates will receive ${label}.`)) {
        return;
    }
    const origText = btn.textContent;
    btn.disabled = true;
    btn.textContent = '⏳ Restoring...';
    try {
        const res = await apiRequest('/api/admin/ota/rollback', {
            method: 'POST',
            body: JSON.stringify({
                appId: 'kin-tracker',
                backupId: backup.backupId,
                versionCode: backup.versionCode
            })
        });
        showToast(res.message || `Rolled back live OTA to ${label}`, 'success');
        await loadOtaBackups();
        if (onOtaChanged) await onOtaChanged();
    } catch (err) {
        showToast(`Rollback failed: ${err.message}`, 'error');
        btn.disabled = false;
        btn.textContent = origText;
    }
}
