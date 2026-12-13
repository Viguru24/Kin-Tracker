/**
 * Shared Application State & DOM Element References
 */

export const state = {
    adminKey: localStorage.getItem('kt_admin_key') || '',
    circles: [],
    currentCircleId: null,
    members: [],
    stats: {},
    audioStats: {},
    events: [],
    map: null,
    markers: {},
    homeCircleLayer: null,
    workCircleLayer: null,
    homeCenterMarker: null,
    workCenterMarker: null,
    placeLayers: {},
    placeMarkers: {},
    mapClickMode: null, // 'home', 'work', or 'place'
    pollTimer: null,
    pollAbortController: null,
    audioWs: null,
    audioCtx: null,
    isPlayingAudio: false,
    ringingTimers: {} // memberId -> intervalId
};

export const el = {};

const DOM_IDS = [
    'authModal', 'loginForm', 'adminKeyInput', 'loginBtn', 'loginError',
    'dashboardApp', 'circleSelect', 'globalSosBanner', 'sosBannerText',
    'resolveAllSosBtn', 'serverUptime', 'serverRam', 'refreshBtn', 'logoutBtn',
    'broadcastBtn', 'backupModalBtn', 'statActiveCount', 'statTotalCount',
    'statAvgBattery', 'statChargingCount', 'statHomeStatus', 'statWorkStatus',
    'statAudioStatus', 'statListenersCount', 'mapCircleName', 'radarMap',
    'mapCalibrateBanner', 'mapCalibrateText', 'cancelMapCalibrateBtn',
    'fitMapBtn', 'focusHomeBtn', 'focusWorkBtn',
    'mapClickCalibrateHomeBtn', 'mapClickCalibrateWorkBtn',
    'inviteCodeDisplay', 'copyInviteBtn', 'regenInviteBtn', 'membersList',
    'openCircleConfigBtn', 'circleConfigModal', 'circleConfigForm',
    'cfgCircleName', 'cfgCircleEmoji', 'cfgInviteCode',
    'cfgHomeName', 'cfgHomeEmoji', 'cfgHomeLat', 'cfgHomeLng',
    'cfgHomeRadius', 'cfgHomeCalibrated',
    'cfgWorkName', 'cfgWorkEmoji', 'cfgWorkLat', 'cfgWorkLng',
    'cfgWorkRadius', 'cfgWorkCalibrated',
    'cfgSetHomeCurrentGPS', 'cfgSetWorkCurrentGPS',
    'cfgPickHomeOnMapBtn', 'cfgPickWorkOnMapBtn',
    'customSafeZonesList', 'addNewPlaceBtn',
    'customPlaceModal', 'customPlaceForm', 'customPlaceModalTitle',
    'placeId', 'placeNameInput', 'placeEmojiInput', 'placeLatInput',
    'placeLngInput', 'placeRadiusInput', 'placeColorInput',
    'placeSetCurrentGPS', 'placePickOnMapBtn',
    'memberControlModal', 'memberControlForm', 'ctrlHeaderAvatar',
    'memberModalTitle', 'memberModalSubtitle', 'ringPulseIcon',
    'ringActionTitle', 'ringActionSubtitle', 'ctrlPrimaryRingBtn',
    'ringBtnIcon', 'ringBtnText', 'ctrlLocateOnMapBtn',
    'ctrlGoogleMapsLink', 'ctrlCallPhoneLink',
    'ctrlMemberId', 'ctrlMemberName', 'ctrlMemberEmoji', 'ctrlMemberColor',
    'ctrlMemberLat', 'ctrlMemberLng', 'ctrlMemberBattery', 'ctrlMemberSpeed',
    'ctrlMemberStatus', 'ctrlMemberCharging', 'ctrlMemberPaused',
    'ctrlTriggerAlarmBtn', 'ctrlKickMemberBtn',
    'broadcastModal', 'broadcastForm', 'broadcastMessageInput',
    'backupModal', 'otaModalBtn', 'otaModal', 'refreshOtaBtn',
    'otaCurrentCard', 'otaBackupCount', 'otaBackupsList',
    'downloadBackupBtn', 'restoreFileInput', 'executeRestoreBtn',
    'toastContainer', 'audioWave', 'audioBroadcasterName',
    'audioBroadcastStatus', 'startListenAudioBtn', 'stopListenAudioBtn',
    'browserAudioStatus', 'eventStreamContainer', 'clearLogsBtn'
];

export function initDomRefs() {
    for (const id of DOM_IDS) {
        el[id] = document.getElementById(id);
    }
}

export function getCurrentCircle() {
    return state.circles.find(c => c.id === state.currentCircleId) || null;
}
