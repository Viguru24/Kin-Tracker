/**
 * Secondary Form Modals Template Renderer
 * Keeps index.html concise while preserving all native <dialog> IDs and semantics.
 */

const SECONDARY_MODALS_HTML = `
    <!-- MODAL: GEOFENCE & CIRCLE CONFIG -->
    <dialog id="circleConfigModal" class="modal-dialog" closedby="any" aria-labelledby="circleConfigModalTitle">
        <div class="glass-card config-modal modal-lg animate-fade-in">
            <div class="modal-header">
                <h2 id="circleConfigModalTitle">⚙️ Places &amp; Safe Zones Manager</h2>
                <button type="button" class="modal-close" data-close="circleConfigModal" aria-label="Close">✕</button>
            </div>
            <form id="circleConfigForm" aria-labelledby="circleConfigModalTitle">
                <div class="form-row">
                    <div class="form-group flex-2">
                        <label for="cfgCircleName">Circle Name</label>
                        <input type="text" id="cfgCircleName" name="circleName" class="form-control" placeholder="e.g. Family Circle" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="cfgCircleEmoji">Circle Icon</label>
                        <input type="text" id="cfgCircleEmoji" name="circleEmoji" class="form-control text-center" placeholder="👑" maxlength="4">
                    </div>
                    <div class="form-group flex-1">
                        <label for="cfgInviteCode">Invite Code</label>
                        <input type="text" id="cfgInviteCode" name="inviteCode" class="form-control mono" readonly>
                    </div>
                </div>

                <div class="config-section">
                    <div class="section-title section-title-row text-emerald">
                        <span>🏠 Home Place</span>
                        <span class="badge-pill secure-badge">Primary Safe Zone</span>
                    </div>
                    <div class="form-row">
                        <div class="form-group flex-2">
                            <label for="cfgHomeName">Place Name</label>
                            <input type="text" id="cfgHomeName" name="homeName" class="form-control" placeholder="e.g. Home, Family House" value="Home">
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgHomeEmoji">Icon / Emoji</label>
                            <input type="text" id="cfgHomeEmoji" name="homeEmoji" class="form-control text-center" placeholder="🏠" value="🏠" maxlength="4">
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgHomeRadius">Radius (m)</label>
                            <input type="number" id="cfgHomeRadius" name="homeRadius" class="form-control mono" min="20" max="2000" value="140" required>
                        </div>
                    </div>
                    <div class="form-row">
                        <div class="form-group flex-1">
                            <label for="cfgHomeLat">Latitude</label>
                            <input type="number" step="any" id="cfgHomeLat" name="homeLat" class="form-control mono" required>
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgHomeLng">Longitude</label>
                            <input type="number" step="any" id="cfgHomeLng" name="homeLng" class="form-control mono" required>
                        </div>
                    </div>
                    <div class="form-row-actions">
                        <label class="checkbox-label" for="cfgHomeCalibrated">
                            <input type="checkbox" id="cfgHomeCalibrated" name="homeCalibrated"> Active &amp; Calibrated
                        </label>
                        <div class="btn-group">
                            <button type="button" id="cfgSetHomeCurrentGPS" class="btn btn-xs btn-outline">📍 Browser GPS</button>
                            <button type="button" id="cfgPickHomeOnMapBtn" class="btn btn-xs btn-emerald">🗺️ Pick on Map</button>
                        </div>
                    </div>
                </div>

                <div class="config-section">
                    <div class="section-title section-title-row text-cyan">
                        <span>🏢 Work Place</span>
                        <span class="badge-pill">Secondary Safe Zone</span>
                    </div>
                    <div class="form-row">
                        <div class="form-group flex-2">
                            <label for="cfgWorkName">Place Name</label>
                            <input type="text" id="cfgWorkName" name="workName" class="form-control" placeholder="e.g. Annette's Work, Office" value="Work">
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgWorkEmoji">Icon / Emoji</label>
                            <input type="text" id="cfgWorkEmoji" name="workEmoji" class="form-control text-center" placeholder="🏢" value="🏢" maxlength="4">
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgWorkRadius">Radius (m)</label>
                            <input type="number" id="cfgWorkRadius" name="workRadius" class="form-control mono" min="20" max="2000" value="75">
                        </div>
                    </div>
                    <div class="form-row">
                        <div class="form-group flex-1">
                            <label for="cfgWorkLat">Latitude</label>
                            <input type="number" step="any" id="cfgWorkLat" name="workLat" class="form-control mono">
                        </div>
                        <div class="form-group flex-1">
                            <label for="cfgWorkLng">Longitude</label>
                            <input type="number" step="any" id="cfgWorkLng" name="workLng" class="form-control mono">
                        </div>
                    </div>
                    <div class="form-row-actions">
                        <label class="checkbox-label" for="cfgWorkCalibrated">
                            <input type="checkbox" id="cfgWorkCalibrated" name="workCalibrated"> Active &amp; Calibrated
                        </label>
                        <div class="btn-group">
                            <button type="button" id="cfgSetWorkCurrentGPS" class="btn btn-xs btn-outline">📍 Browser GPS</button>
                            <button type="button" id="cfgPickWorkOnMapBtn" class="btn btn-xs btn-cyan">🗺️ Pick on Map</button>
                        </div>
                    </div>
                </div>

                <div class="config-section">
                    <div class="section-title section-title-row text-teal">
                        <span>📍 Additional Family Places &amp; Schools</span>
                        <button type="button" id="addNewPlaceBtn" class="btn btn-xs btn-teal">+ Add Place</button>
                    </div>
                    <div id="customSafeZonesList" class="custom-places-list"></div>
                </div>

                <div class="modal-footer">
                    <button type="button" class="btn btn-secondary" data-close="circleConfigModal">Cancel</button>
                    <button type="submit" class="btn btn-primary btn-glow">Save Places &amp; Calibration</button>
                </div>
            </form>
        </div>
    </dialog>

    <!-- MODAL: ADD / EDIT CUSTOM PLACE -->
    <dialog id="customPlaceModal" class="modal-dialog" closedby="any" aria-labelledby="customPlaceModalTitle">
        <div class="glass-card config-modal modal-sm animate-fade-in">
            <div class="modal-header">
                <h2 id="customPlaceModalTitle">📍 Add Family Place</h2>
                <button type="button" class="modal-close" data-close="customPlaceModal" aria-label="Close">✕</button>
            </div>
            <form id="customPlaceForm" aria-labelledby="customPlaceModalTitle">
                <input type="hidden" id="placeId" name="placeId">
                <div class="form-row">
                    <div class="form-group flex-2">
                        <label for="placeNameInput">Place Name</label>
                        <input type="text" id="placeNameInput" name="placeName" class="form-control" placeholder="e.g. Eloisa's School, Isabel's Work" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="placeEmojiInput">Icon / Emoji</label>
                        <input type="text" id="placeEmojiInput" name="placeEmoji" class="form-control text-center" placeholder="🏫" value="🏫" maxlength="4" required>
                    </div>
                </div>
                <div class="form-row">
                    <div class="form-group flex-1">
                        <label for="placeLatInput">Latitude</label>
                        <input type="number" step="any" id="placeLatInput" name="placeLat" class="form-control mono" placeholder="51.3294" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="placeLngInput">Longitude</label>
                        <input type="number" step="any" id="placeLngInput" name="placeLng" class="form-control mono" placeholder="-0.1190" required>
                    </div>
                </div>
                <div class="form-row">
                    <div class="form-group flex-1">
                        <label for="placeRadiusInput">Geofence Radius (meters)</label>
                        <input type="number" id="placeRadiusInput" name="placeRadius" class="form-control mono" min="20" max="2000" value="100" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="placeColorInput">Map Color</label>
                        <input type="color" id="placeColorInput" name="placeColor" class="form-control color-picker" value="#10B981">
                    </div>
                </div>
                <div class="form-row-actions">
                    <button type="button" id="placeSetCurrentGPS" class="btn btn-xs btn-outline">📍 Use Browser GPS</button>
                    <button type="button" id="placePickOnMapBtn" class="btn btn-xs btn-teal">🗺️ Click on Map to Set</button>
                </div>
                <div class="modal-footer">
                    <button type="button" class="btn btn-secondary" data-close="customPlaceModal">Cancel</button>
                    <button type="submit" class="btn btn-primary btn-glow">Save Place</button>
                </div>
            </form>
        </div>
    </dialog>

    <!-- MODAL: MEMBER CONTROL & REMOTE PHONE RINGING -->
    <dialog id="memberControlModal" class="modal-dialog" closedby="any" aria-labelledby="memberModalTitle">
        <div class="glass-card config-modal animate-fade-in">
            <div class="modal-header">
                <div class="modal-title-group">
                    <div id="ctrlHeaderAvatar" class="modal-avatar" aria-hidden="true">📱</div>
                    <div>
                        <h2 id="memberModalTitle">Family Member Controls</h2>
                        <p id="memberModalSubtitle" class="text-dim text-xs">Sovereign Over-the-Air Device Command</p>
                    </div>
                </div>
                <button type="button" class="modal-close" data-close="memberControlModal" aria-label="Close">✕</button>
            </div>

            <div class="ring-action-banner">
                <div class="ring-banner-left">
                    <div class="ring-pulse-icon" id="ringPulseIcon" aria-hidden="true">🔔</div>
                    <div>
                        <div class="ring-title" id="ringActionTitle">Ring Phone Loudly</div>
                        <div class="ring-subtitle" id="ringActionSubtitle">Sounds a high-decibel siren on their phone (even if on silent)</div>
                    </div>
                </div>
                <div class="ring-banner-actions">
                    <button type="button" id="ctrlPrimaryRingBtn" class="btn btn-primary btn-glow btn-ring-main">
                        <span id="ringBtnIcon" aria-hidden="true">🔔</span>
                        <span id="ringBtnText">Ring Phone Now</span>
                    </button>
                </div>
            </div>

            <div class="member-quick-links">
                <button type="button" id="ctrlLocateOnMapBtn" class="btn btn-xs btn-outline">📍 Focus on Radar Map</button>
                <a id="ctrlGoogleMapsLink" href="#" class="btn btn-xs btn-primary hidden" target="_blank" rel="noopener noreferrer">🗺️ Open in Google Maps</a>
                <a id="ctrlCallPhoneLink" href="#" class="btn btn-xs btn-outline hidden" target="_blank" rel="noopener noreferrer">📞 Call Mobile</a>
            </div>

            <form id="memberControlForm" aria-labelledby="memberModalTitle">
                <input type="hidden" id="ctrlMemberId" name="memberId">
                <div class="form-row">
                    <div class="form-group flex-2">
                        <label for="ctrlMemberName">Display Name</label>
                        <input type="text" id="ctrlMemberName" name="memberName" class="form-control" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="ctrlMemberEmoji">Avatar Emoji</label>
                        <input type="text" id="ctrlMemberEmoji" name="memberEmoji" class="form-control text-center" maxlength="4">
                    </div>
                    <div class="form-group flex-1">
                        <label for="ctrlMemberColor">Avatar Color</label>
                        <input type="color" id="ctrlMemberColor" name="memberColor" class="form-control color-picker">
                    </div>
                </div>

                <div class="form-row">
                    <div class="form-group flex-1">
                        <label for="ctrlMemberLat">Latitude</label>
                        <input type="number" step="any" id="ctrlMemberLat" name="memberLat" class="form-control mono" required>
                    </div>
                    <div class="form-group flex-1">
                        <label for="ctrlMemberLng">Longitude</label>
                        <input type="number" step="any" id="ctrlMemberLng" name="memberLng" class="form-control mono" required>
                    </div>
                </div>

                <div class="form-row">
                    <div class="form-group flex-1">
                        <label for="ctrlMemberBattery">Battery Level (%)</label>
                        <input type="number" id="ctrlMemberBattery" name="memberBattery" class="form-control mono" min="0" max="100">
                    </div>
                    <div class="form-group flex-1">
                        <label for="ctrlMemberSpeed">Speed (mph)</label>
                        <input type="number" step="0.1" id="ctrlMemberSpeed" name="memberSpeed" class="form-control mono" min="0">
                    </div>
                    <div class="form-group flex-2">
                        <label for="ctrlMemberStatus">Status Text</label>
                        <input type="text" id="ctrlMemberStatus" name="memberStatus" class="form-control" placeholder="e.g. Active, At Home">
                    </div>
                </div>

                <div class="form-row-actions">
                    <label class="checkbox-label" for="ctrlMemberCharging">
                        <input type="checkbox" id="ctrlMemberCharging" name="memberCharging"> ⚡ Is Charging
                    </label>
                    <label class="checkbox-label" for="ctrlMemberPaused">
                        <input type="checkbox" id="ctrlMemberPaused" name="memberPaused"> ⏸️ Pause GPS Tracking
                    </label>
                </div>

                <div class="quick-actions-bar">
                    <button type="button" id="ctrlTriggerAlarmBtn" class="btn btn-sm btn-danger">🚨 Toggle SOS Alarm</button>
                    <button type="button" id="ctrlKickMemberBtn" class="btn btn-sm btn-outline-danger">🗑️ Remove from Circle</button>
                </div>

                <div class="modal-footer">
                    <button type="button" class="btn btn-secondary" data-close="memberControlModal">Cancel</button>
                    <button type="submit" class="btn btn-primary btn-glow">Save Changes</button>
                </div>
            </form>
        </div>
    </dialog>
`;

export function initModals() {
    const root = document.getElementById('modalsRoot');
    if (root && !root.hasChildNodes()) {
        root.innerHTML = SECONDARY_MODALS_HTML;
    }
}
