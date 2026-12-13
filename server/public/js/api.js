/**
 * Admin API HTTP Client
 */
import { state } from './state.js';

let onUnauthorized = null;

export function registerUnauthorizedHandler(handler) {
    onUnauthorized = handler;
}

export async function apiRequest(endpoint, options = {}) {
    const headers = {
        'Content-Type': 'application/json',
        'x-admin-key': state.adminKey,
        ...(options.headers || {})
    };
    try {
        const res = await fetch(endpoint, { ...options, headers });
        const data = await res.json();
        if (!res.ok) {
            if (res.status === 401 && onUnauthorized) {
                onUnauthorized();
            }
            throw new Error(data.error || `HTTP ${res.status}`);
        }
        return data;
    } catch (err) {
        if (err.name !== 'AbortError') {
            console.error(`[API Error] ${endpoint}:`, err);
        }
        throw err;
    }
}
