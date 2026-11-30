# Sovereign Multi-App Over-The-Air (OTA) Update Hub

The sync server in this repository (`server/src/routes/updates.js`) powers the sovereign Over-The-Air (OTA) update hub for all sovereign Android applications hosted on `https://api.cosmowhisper.com/updates`.

> **Dynamic Channels:** Any new kebab-case `:appId` slug is created automatically on first upload — no VPS server edits are required to onboard a new Android app.

## Active Applications (Live on VPS)
| App Name | Canonical Slug | Package ID / Channel |
| :--- | :--- | :--- |
| **Kin-Tracker** | `kin-tracker` | `com.aistudio.familytracker.lnvwe` |
| **COSMO Companion** | `cosmo-companion` | `com.cosmo.symphony.companion` |
| **Jinshin Jyutsu** | `jinshin-jyutsu` | `com.aistudio.jinshinflow.kyztmp` |
| **Cosmo Flow** | `cosmo-flow` | `com.aistudio.cosmoflow.vxbk` |
| **Cosmo Compendium** | `cosmo-compendium` | `com.aistudio.heirloomrecipes.xkvp` |
| **CosmoShare** | `cosmo-share` | `CosmoShare` |
| **Secure Delete** | `secure-delete` | `ZeroTrace / Secure Delete` |
| **YouTube (Android)** | `youtube` | `Youtube` (beta/latest channel) |
| **YouTube Stable** | `youtube-stable` | `Youtube` (pinned stable channel) |

## Server Endpoints
- **Status & Diagnostics:** `GET /updates/status` or `GET /updates/list` (Overview of all registered apps, versions, and APK sizes)
- **Version Check:** `GET /updates/:appId/version.json` or `GET /updates/version.json?app=:appId` (Requires `x-group-token` / `?token=` or `x-admin-key`)
- **APK Download:** `GET /updates/:appId/app-latest.apk` or `GET /updates/app-latest.apk?app=:appId`
- **Publish Upload:** `POST /updates/:appId/upload` (Requires `x-admin-key` from `.env` / `$env:KIN_TRACKER_ADMIN_KEY`; auto-archives the prior working build before overwriting; 150 MB max)
- **List Backups:** `GET /updates/:appId/backups` (Lists archived previous builds, newest first)
- **Instant Rollback:** `POST /updates/:appId/rollback` (Requires `x-admin-key`; accepts `{}` for previous build, or `{"versionCode": N}` / `{"backupId": "..."}`)

## Backward Compatibility
Legacy requests omitting `:appId` or `?app=` automatically default to `kin-tracker`, ensuring zero downtime or interruption to existing family tracking devices.

## Publishing & Rolling Back Kin-Tracker Releases
- **Desktop Shortcut:** Double-click `Publish_Kin_Tracker.bat` in `C:\Users\louis\Desktop\OTA Update Publishers`.
- **Publish (PowerShell):**
  ```powershell
  cd E:\Documents\GitHub\kin-tracker
  .\publish-update.ps1 -Notes "Geofence accuracy, ring reliability, and stability improvements"
  ```
- **List Backups / Rollback (PowerShell):**
  ```powershell
  cd E:\Documents\GitHub\kin-tracker
  .\rollback-update.ps1 -AppId "kin-tracker" -ListOnly
  .\rollback-update.ps1 -AppId "kin-tracker"
  ```
