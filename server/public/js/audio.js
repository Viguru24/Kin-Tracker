/**
 * Browser Audio Chime Synthesizer & Cloud Audio Relay WebSocket Playback
 */
import { state, el, getCurrentCircle } from './state.js';
import { showToast } from './utils.js';

export function playDashboardRingChime() {
    try {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) return;
        const ctx = new AudioCtx();
        const now = ctx.currentTime;

        const osc1 = ctx.createOscillator();
        const gain1 = ctx.createGain();
        osc1.type = 'sine';
        osc1.frequency.setValueAtTime(880, now);
        osc1.frequency.exponentialRampToValueAtTime(1760, now + 0.15);
        gain1.gain.setValueAtTime(0.35, now);
        gain1.gain.exponentialRampToValueAtTime(0.01, now + 0.3);
        osc1.connect(gain1);
        gain1.connect(ctx.destination);
        osc1.start(now);
        osc1.stop(now + 0.3);

        const osc2 = ctx.createOscillator();
        const gain2 = ctx.createGain();
        osc2.type = 'triangle';
        osc2.frequency.setValueAtTime(1320, now + 0.18);
        osc2.frequency.exponentialRampToValueAtTime(2640, now + 0.35);
        gain2.gain.setValueAtTime(0.35, now + 0.18);
        gain2.gain.exponentialRampToValueAtTime(0.01, now + 0.5);
        osc2.connect(gain2);
        gain2.connect(ctx.destination);
        osc2.start(now + 0.18);
        osc2.stop(now + 0.5);
    } catch (_) {}
}

export function updateAudioRelayUI() {
    const circle = getCurrentCircle();
    if (!circle) return;

    const room = state.audioStats.rooms ? state.audioStats.rooms[circle.id] : null;
    if (room && room.hasBroadcaster) {
        el.statAudioStatus.innerText = 'LIVE BROADCAST';
        el.statAudioStatus.className = 'stat-tag live-audio';
        el.statListenersCount.innerText = `${room.listenerCount} listener(s)`;
        el.audioBroadcastStatus.innerText = 'STREAMING LIVE';
        el.audioBroadcastStatus.className = 'badge-pill secure-badge';
        el.audioBroadcasterName.innerText = `🎙️ ${room.broadcaster?.memberName || 'Broadcaster'} is live`;
        el.audioWave.classList.add('active');
        el.startListenAudioBtn.disabled = false;
    } else {
        el.statAudioStatus.innerText = 'STANDBY';
        el.statAudioStatus.className = 'stat-tag';
        el.statListenersCount.innerText = '0 listeners';
        el.audioBroadcastStatus.innerText = 'IDLE';
        el.audioBroadcastStatus.className = 'badge-pill';
        el.audioBroadcasterName.innerText = 'No active SOS voice stream';
        el.audioWave.classList.remove('active');
        if (!state.isPlayingAudio) {
            el.startListenAudioBtn.disabled = true;
        }
    }
}

export function startListeningAudio() {
    const circle = getCurrentCircle();
    if (!circle) return;

    try {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        state.audioCtx = new AudioCtx({ sampleRate: 16000 });

        const wsProtocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
        const wsUrl = `${wsProtocol}//${window.location.host}/audio?role=listen&circleId=${circle.id}&memberId=admin_browser_dashboard&memberName=AdminDashboard`;

        state.audioWs = new WebSocket(wsUrl);
        state.audioWs.binaryType = 'arraybuffer';

        state.audioWs.onopen = () => {
            state.isPlayingAudio = true;
            el.startListenAudioBtn.classList.add('hidden');
            el.stopListenAudioBtn.classList.remove('hidden');
            el.browserAudioStatus.innerText = 'Connected & listening...';
            showToast('🎧 Connected to live voice stream', 'success');
        };

        let nextStartTime = 0;
        state.audioWs.onmessage = (event) => {
            if (typeof event.data === 'string') {
                const msg = JSON.parse(event.data);
                if (msg.status === 'idle') {
                    el.browserAudioStatus.innerText = 'Broadcaster stopped.';
                }
                return;
            }

            const int16Array = new Int16Array(event.data);
            const float32Array = new Float32Array(int16Array.length);
            for (let i = 0; i < int16Array.length; i++) {
                float32Array[i] = int16Array[i] / 32768.0;
            }

            const audioBuffer = state.audioCtx.createBuffer(1, float32Array.length, 16000);
            audioBuffer.copyToChannel(float32Array, 0);

            const source = state.audioCtx.createBufferSource();
            source.buffer = audioBuffer;
            source.connect(state.audioCtx.destination);

            const currentTime = state.audioCtx.currentTime;
            if (nextStartTime < currentTime) {
                nextStartTime = currentTime + 0.05;
            }
            source.start(nextStartTime);
            nextStartTime += audioBuffer.duration;
        };

        state.audioWs.onclose = () => stopListeningAudio();
        state.audioWs.onerror = (err) => {
            console.error('[Audio WS Error]', err);
            stopListeningAudio();
        };
    } catch (err) {
        showToast(`Audio Playback Error: ${err.message}`, 'error');
    }
}

export function stopListeningAudio() {
    state.isPlayingAudio = false;
    if (state.audioWs) {
        state.audioWs.close();
        state.audioWs = null;
    }
    if (state.audioCtx) {
        state.audioCtx.close();
        state.audioCtx = null;
    }
    el.startListenAudioBtn.classList.remove('hidden');
    el.stopListenAudioBtn.classList.add('hidden');
    el.browserAudioStatus.innerText = 'Player idle';
}
