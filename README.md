<div align="center">

# Walkie Link

**Offline Industrial Walkie-Talkie & Emergency Communication System**

[![Android API 26+](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin & Jetpack Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![WebRTC Live Audio](https://img.shields.io/badge/WebRTC-Live%20PTT%20Audio-FF6B00?style=for-the-badge&logo=webrtc&logoColor=white)](https://webrtc.org)
[![Node.js + Socket.IO](https://img.shields.io/badge/Node.js-Express%20%2B%20Socket.IO-339933?style=for-the-badge&logo=nodedotjs&logoColor=white)](https://nodejs.org)
[![SQLite Local DB](https://img.shields.io/badge/SQLite-Local%20Storage-003B57?style=for-the-badge&logo=sqlite&logoColor=white)](https://www.sqlite.org)
[![Zero Internet LAN](https://img.shields.io/badge/Network-Zero%20Internet%20LAN-F59E0B?style=for-the-badge)](https://github.com/khushal-sonii/walkie-app)

<br />

[![Download APK](https://img.shields.io/badge/Download_APK-Walkie_Link_v1.0.0_(Android_8%2B)-F59E0B?style=for-the-badge&logo=android&logoColor=111827)](https://github.com/khushal-sonii/walkie-app/releases/latest)
[![Releases](https://img.shields.io/badge/GitHub-Releases-1F2937?style=for-the-badge&logo=github&logoColor=white)](https://github.com/khushal-sonii/walkie-app/releases)
[![Docs](https://img.shields.io/badge/Architecture-Overview-2563EB?style=for-the-badge&logo=readthedocs&logoColor=white)](#system-architecture)
[![Report Issue](https://img.shields.io/badge/Issues-Feedback-DC2626?style=for-the-badge&logo=github&logoColor=white)](https://github.com/khushal-sonii/walkie-app/issues)

[Features](#key-features) • [Architecture](#system-architecture) • [Quick Start](#quick-start) • [Network & Ports](#network--ports) • [Tech Stack](#tech-stack) • [Project Structure](#project-structure)

</div>

---

## Overview

**Walkie Link** is an Android-first industrial communication system built for **local Wi-Fi and mobile hotspot networks with zero internet dependency**. It combines half-duplex live radio Push-to-Talk (PTT), private 1-to-1 voice calls, plant-wide All-Call broadcasts, department chat channels, voice clips, photo sharing, and SOS emergency alerting over a self-hosted Node.js LAN relay server.

Designed for factories, warehouses, basements, construction sites, and emergency-response zones where cellular coverage or cloud access is unreliable or unavailable.

---

## Key Features

### Radio & Live Push-to-Talk (`com.walkielink.app`)
- **Physical Industrial Radio UI:** High-contrast dark hardware chassis with OLED telemetry display, reactive speaker grille, custom radio body colors, chat themes, and responsive single-line compact sizing for small phones.
- **Smart Channel Selector (`< CH-` / `CH+ >`):** Cycle seamlessly through joined **Department Channels** (`General`, `Production`, `Maintenance`, `Safety`, `Security`, `Emergency`) and **online Individual Members** right from the Radio screen.
- **1-to-1 Private PTT:** Hold PTT on a selected colleague to establish an isolated peer-to-peer WebRTC audio stream (`CONNECTING`, `READY`, `TRANSMITTING`, `RECEIVING`, `BUSY`, `OFFLINE`) with caller identity displayed on both devices.
- **Plant-Wide All-Call Broadcast:** Authorized **Super Admins** and **Emergency Admins** can acquire global floor control with priority preemption across all connected departments.
- **Background Foreground Service:** Keeps LAN discovery, Socket.IO messaging, SOS notifications, and active radio sessions alive while the screen is locked or the app runs in the background.

### Messaging, Voice Notes & Photo Sharing
- **Real-Time Channels & `#General` Chat:** Persistent SQLite-backed history synced automatically on connect/reconnect, displaying each sender's logged-in **Employee Name & Employee ID**.
- **Recorded Voice Clips:** Press-and-hold clip recording streamed via multipart HTTP upload/download (`5 MB` limit, 24-hour retention cleanup) with inline playback controls.
- **Offline Photo Sharing:** Camera capture & Android Photo Picker support with thumbnail compression, EXIF orientation fix, upload/download progress, retry support, and full-screen gallery viewer (`10 MB` limit).

### Industrial SOS Emergency System
- **Verified Alert Lifecycle:** Explicit `ACTIVE → ACKNOWLEDGED → RESOLVED` workflow with confirmation dialogs, categories (`Accident`, `Fire`, `Medical Emergency`, `Machine Failure`, `Security Emergency`, `Other`), optional zone/location text, and SOS photo attachments.
- **Multi-Sensory Alerting:** Triggers emergency alarm chime, vibration pattern, high-priority lock-screen notification, and **rear camera flashlight SOS strobe blinking** until acknowledged or resolved.
- **Synced Auto-Cleanup:** Resolving an alert clears active banners and notifications across every connected device while preserving server-side audit history.

### Zero-Config Discovery & Account Management
- **Automatic LAN Server Discovery:** Advertises `_walkielink._tcp` via mDNS with UDP broadcast fallback on port `41234`, plus manual `IP:PORT` entry when needed.
- **Instant Employee Onboarding & RBAC:** Workers can create an employee ID/password and sign in directly without waiting for admin approval, while Super Admin provisioning (`WALKIE_SETUP_SECRET`), Department Admin delegation, channel membership controls, user revocation, and security audit logging remain server-enforced.

---

## System Architecture

```mermaid
flowchart LR
    subgraph LAN["Local Wi-Fi / Hotspot Network (Zero Internet)"]
        P1["Android Phone 1<br/>Kotlin + Jetpack Compose + WebRTC"]
        P2["Android Phone 2<br/>Kotlin + Jetpack Compose + WebRTC"]
        S["Node.js Local Relay Server<br/>Express + Socket.IO + SQLite<br/>(Port 3000 TCP · 41234 UDP · mDNS)"]
    end

    P1 <-->|"Socket.IO Events (Chat / PTT Floor / SOS / Signaling)<br/>HTTP Multipart (Voice Clips & Photos)<br/>mDNS & UDP Discovery"| S
    P2 <-->|"Socket.IO Events (Chat / PTT Floor / SOS / Signaling)<br/>HTTP Multipart (Voice Clips & Photos)<br/>mDNS & UDP Discovery"| S
    P1 <==>|"WebRTC Live Audio (Opus / Host ICE Candidates)"| P2
```

---

## Quick Start

### 1. Start the Local Relay Server (Host Laptop / PC)

> **Prerequisites:** Node.js `v22+` recommended (for built-in `node:sqlite`), local Wi-Fi network or mobile hotspot.

```bash
cd server
npm install
npm start
```

The server binds to `0.0.0.0:3000`, prints your LAN IPv4 addresses (e.g. `http://192.168.x.x:3000`), starts mDNS (`_walkielink._tcp`) + UDP (`41234`) auto-discovery, and initializes `server/data/walkie.db`.

- Optional environment variable for first-run Super Admin provisioning:
  ```bash
  WALKIE_SETUP_SECRET=YOUR-SECRET npm start
  ```

### 2. Install or Build the Android App

- **Option A — Prebuilt APK:** Download the latest release from the [**Download APK**](https://github.com/khushal-sonii/walkie-app/releases/latest) button above and install it on Android `8.0+` (`API 26+`) devices.
- **Option B — Build from Source (Android Studio / Gradle):**
  ```powershell
  cd android
  .\gradlew.bat assembleDebug
  ```
  APK output: `android/app/build/outputs/apk/debug/app-debug.apk`

### 3. Connect Phones Offline
1. Connect the host laptop and Android phones to the **same local Wi-Fi router or hotspot** (internet/mobile data not required after setup).
2. Open **Walkie Link** — the app discovers the server automatically over LAN (or tap **LAN** to enter `IP:3000` manually).
3. Grant **Microphone** and **Notification** permissions when prompted, register/sign in with your Employee ID, and start communicating across **Radio**, **Messages**, **Groups**, and **Settings**.

---

## Network & Ports

| Port / Protocol | Service | Purpose |
| :--- | :--- | :--- |
| **`3000 / TCP`** | Express + Socket.IO | Health check (`/api/health`), auth/RBAC, voice & photo upload/download, chat/PTT/SOS/WebRTC signaling |
| **`5353 / UDP`** | mDNS (`_walkielink._tcp`) | Zero-config local server discovery |
| **`41234 / UDP`** | UDP Broadcast Fallback | LAN server discovery when mDNS multicast is restricted |
| **Dynamic UDP** | WebRTC Host ICE | Direct local-subnet P2P Opus audio streaming between phones |

> **Note for Windows Hosts:** Allow Node.js / TCP port `3000` and UDP port `41234` on your **Private** Wi-Fi network in Windows Defender Firewall so phones can reach the server over LAN. Ensure router **AP/Client Isolation** is disabled for direct WebRTC live audio between phones.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Mobile App** | Kotlin, Jetpack Compose, Material 3, Android Foreground Service, Camera2 Torch API |
| **Real-Time Voice** | Native Android WebRTC SDK (Opus audio, LAN host ICE candidates) |
| **Messaging & Signaling** | Socket.IO (`io.socket:socket.io-client` ↔ `socket.io` v4) |
| **Backend Server** | Node.js, Express.js (`4.21+`), Multer (`2.0+`), SQLite (`node:sqlite`) |
| **Build System** | Gradle (`compileSdk 35`, `minSdk 26`, `targetSdk 35`, JVM 17) |

---

## Project Structure

```text
walkie-app/
├── android/                          # Kotlin + Jetpack Compose Android Studio project
│   └── app/src/main/java/com/walkielink/app/
│       ├── data/                     # Repositories, SocketManager, WebRTC, Discovery, SOS Torch/Notifier
│       ├── service/                  # Persistent WalkieForegroundService
│       └── ui/                       # Radio, Messages, Groups, Settings, SOS, Identity & Theme UI
├── server/                           # Offline Node.js + Express + Socket.IO + SQLite server
│   ├── src/
│   │   ├── db/                       # SQLite stores (users, channels, messages, photos, SOS, audit logs)
│   │   ├── routes/                   # REST endpoints (identity, RBAC, voice, photo uploads/downloads)
│   │   ├── socket/                   # Socket.IO chat, channel access, PTT floor, WebRTC & SOS handlers
│   │   └── utils/                    # Auth tokens, middleware, validation, LAN mDNS/UDP discovery
│   └── package.json
├── docs/                             # Phase documentation
└── README.md
```
