# Phase 1 Documentation — Offline Relay & Android Foundation

## 1. What We Built
In Phase 1 of **Walkie Link**, we built the complete offline local communication foundation:
- **Local Relay Server (`server/`):** A Node.js + Express + Socket.IO (`v4.8.4`) server bound to `0.0.0.0:3000` that discovers and prints the laptop's local Wi-Fi IPv4 addresses, exposes `/api/health`, validates incoming messages, prevents duplicate retries, and broadcasts real-time text messages across connected phones.
- **Primary Android App (`android/`, package `com.walkielink.app`):** A complete Kotlin + Jetpack Compose Android Studio project (`minSdk 26`, `compileSdk 35`, `targetSdk 35`) with app-scoped Socket.IO networking, Wi-Fi connectivity monitoring, persistent local device ID and server IP storage, industrial dark-mode UI, and verified debug APK output (`app-debug.apk`).

---

## 2. Technologies and Tools Used
- **Backend:** Node.js (`v22.18.0`), Express (`^4.21.2`), Socket.IO (`^4.8.4`)
- **Android Build & Language:** Gradle (`8.11.1`), Android Gradle Plugin (`8.9.1`), Kotlin (`2.1.20`), Jetpack Compose BOM (`2025.05.00`), Material 3
- **Android Networking & Lifecycle:** `io.socket:socket.io-client:2.1.2` (Engine.IO v4 compatible), Android `ConnectivityManager.NetworkCallback`, `StateFlow` + `AndroidViewModel`
- **Local Persistence:** Android `SharedPreferences` (`ServerPrefs.kt`)

---

## 3. Why Each Technology Was Selected
- **Node.js + Express:** Lightweight JavaScript runtime for the laptop relay; Express exposes `/api/health` for quick browser/firewall checks and will later serve the Web Supervisor Dashboard and photo uploads.
- **Socket.IO (`4.8.x` server ↔ `2.1.2` Android client):** Keeps a persistent two-way WebSocket connection open, handles automatic reconnection in noisy industrial Wi-Fi environments, provides delivery acknowledgments (`Ack`), and natively supports rooms for future group channels.
- **Kotlin + Jetpack Compose:** Official modern Android UI toolkit (required by `PROJECT_RULES.md`), enabling reactive `StateFlow` updates and large touch-friendly industrial dark controls without XML layout boilerplate.
- **System Fonts + Local Assets:** Ensures zero CDN or online font dependencies so the app works 100% offline.

---

## 4. Complete Architecture and Workflow
```text
Android Phone 1 (API 26+, e.g. Android 12)
        ↕  Socket.IO (Engine.IO v4 / WebSocket)
Local Wi-Fi Router / Hotspot (No Internet Needed)
        ↕  http://<LAPTOP-IP>:3000 (0.0.0.0:3000)
Windows Laptop Relay Server (Node.js + Express + Socket.IO)
        ↕
Local Wi-Fi Router / Hotspot (No Internet Needed)
        ↕  Socket.IO (Engine.IO v4 / WebSocket)
Android Phone 2 (API 26+)
```

---

## 5. How Data Travels Between Devices
1. The laptop starts `server/src/index.js` on `0.0.0.0:3000` and prints its local Wi-Fi IPv4 address (e.g. `192.168.1.42:3000`).
2. Both Android phones connect to the same Wi-Fi/hotspot and enter `192.168.1.42:3000` in the app.
3. `SocketManager` performs a Socket.IO handshake over HTTP and upgrades to a WebSocket on port `3000`.
4. When Phone 1 sends `"Tunnel A clear"`, `ChatRepository` generates a unique `clientMessageId` and emits `chat:send`.
5. `server/src/socket/chatHandler.js` validates the payload (1–1000 chars, valid `deviceId`), checks the 500-item deduplication cache, emits `chat:message` to every connected client (`io.emit`), and sends an `Ack` back to Phone 1.
6. Phone 2 receives `chat:message` on a background socket thread, updates `MutableStateFlow` in `ChatRepository`, and Jetpack Compose renders the new message bubble immediately.

---

## 6. Explanation of Important Files
- [index.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/index.js) — Sets up Express, `/api/health`, Socket.IO heartbeat (`10s` ping / `5s` timeout), and prints LAN IPv4 addresses.
- [chatHandler.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/chatHandler.js) — Handles `connection`, `disconnect`, `chat:send`, `system:status`, and the 500-ID bounded deduplication cache.
- [validation.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/utils/validation.js) — Trims and validates incoming message payloads safely.
- [WalkieApplication.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/WalkieApplication.kt) — Owns `SocketManager` and `ChatRepository` at the application level so screen rotation never drops the socket.
- [SocketManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/network/SocketManager.kt) — Wraps `io.socket:socket.io-client:2.1.2` with auto-reconnect and `Ack` support.
- [ChatRepository.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/repository/ChatRepository.kt) — Exposes `StateFlow` UI state, deduplicates messages, and watches Wi-Fi changes via `ConnectivityManager.NetworkCallback`.
- [network_security_config.xml](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/res/xml/network_security_config.xml) — Permits cleartext HTTP/WebSocket on local offline LAN IPs (since Android 9+ blocks plain HTTP by default).

---

## 7. Important Code Explained in Easy Hinglish
- **Socket app-level par kyun rakha (`WalkieApplication.kt`)?**
  Agar socket `MainActivity` ke andar hota, toh phone rotate karte hi connection toot jaata. `WalkieApplication` poora app chalne tak zinda rehta hai, isliye chat bina ruke chalta hai aur baad mein voice service bhi isse jud sakegi.
- **Dedup Cache (`BoundedDedupCache` in `chatHandler.js` aur `seenMessageKeys` in `ChatRepository.kt`) kya karta hai?**
  Agar Wi-Fi halka sa hil jaaye aur phone galti se wahi message dobara bhej de, toh `clientMessageId` check karke duplicate message ko block kar deta hai — chat mein ek message do baar nahi dikhega.
- **Cleartext LAN config (`network_security_config.xml`) kyun lagaya?**
  Android 9 ke baad bina HTTPS (`http://`) wale server block ho jaate hain. Hamara server internet par nahi balki local Wi-Fi IP (`192.168.x.x`) par chal raha hai jahan public SSL certificate nahi hota, isliye local traffic allow kiya gaya hai — aur Wi-Fi password (WPA2/WPA3) lagana zaroori hai.
- **`ConnectivityManager.NetworkCallback` (`ChatRepository.kt`) kaise help karta hai?**
  Jaise hi phone dobara Wi-Fi range mein aata hai, Android turant app ko batata hai aur `socketManager.reconnectIfNeeded()` bina wait kiye connection wapas jod deta hai.

---

## 8. Common Errors and Solutions
1. **Phone shows "Cannot reach server" / timeout on `/api/health`:**
   - *Cause:* Windows Defender Firewall is blocking TCP port `3000` (especially if Windows marked the no-internet Wi-Fi as a "Public" network).
   - *Fix:* Allow Node.js on both Private and Public networks in Windows Firewall, or add an Inbound Rule for TCP port `3000`.
2. **Phones are on the same Wi-Fi but still cannot connect:**
   - *Cause:* College/office Wi-Fi has **AP/Client Isolation** enabled, blocking device-to-device traffic.
   - *Fix:* Use a personal Wi-Fi router or your laptop's Mobile Hotspot.
3. **Gradle Sync fails if `JAVA_HOME` points to JDK 25:**
   - *Cause:* Gradle `8.11.1` supports up to JDK 23, while Android Studio uses its bundled JBR (JDK 21).
   - *Fix:* In Android Studio, keep Gradle JDK set to **jbr-21 (JetBrains Runtime)** under **Settings → Build, Execution, Deployment → Build Tools → Gradle**.
4. **Second phone fails to install APK:**
   - *Cause:* Phone OS is older than Android 8.0 (`minSdk 26`).
   - *Fix:* Use a device running Android 8.0 (API 26) or newer.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: How does your app work with zero internet?**
   *A:* Wi-Fi provides local LAN IP routing between the phones and laptop without needing any WAN/ISP link. Our Node.js relay runs locally on the laptop, and the Android APK has zero cloud SDKs, CDNs, or online fonts.
2. **Q: Why did you choose Socket.IO over plain REST polling?**
   *A:* Industrial communication requires instant delivery and immediate disconnect awareness. Socket.IO upgrades to persistent WebSockets, sends heartbeats every 10 seconds, and auto-reconnects when workers move out of Wi-Fi dead zones.
3. **Q: What happens if a packet retries during weak Wi-Fi?**
   *A:* Every message carries a UUID `clientMessageId`. Both the Node.js server (500-entry FIFO cache) and the Android `ChatRepository` deduplicate by `deviceId:clientMessageId`, preventing duplicate messages.
4. **Q: Is the local HTTP/WebSocket traffic encrypted?**
   *A:* No—at the app layer Phase 1 uses cleartext HTTP/WebSocket because offline LAN IPs don't have public CA certificates, so radio encryption relies on WPA2/WPA3 Wi-Fi security. In the security phase, we will add device authentication tokens and optional local TLS.
5. **Q: How will this scale to voice Push-to-Talk and SOS later?**
   *A:* Our JSON contract already includes `channelId` and `type`, Socket.IO natively supports room channels, and `SocketManager` lives in `WalkieApplication` so an Android Foreground Service can reuse it directly for background PTT audio and SOS alerts.

---

## 10. Manual Testing Checklist
- [ ] Start server (`npm start` in `server/`) and verify `http://<LAPTOP-IP>:3000/api/health` loads on both phones' browsers.
- [ ] Install APK on Phone 1 (Android 12 / API 31) and Phone 2 (API 26+).
- [ ] Connect both phones to `<LAPTOP-IP>:3000` and confirm `Online` + `2 devices`.
- [ ] Exchange messages both directions and test blank-message blocking.
- [ ] Rotate screen, toggle Wi-Fi OFF/ON, and restart server to verify automatic reconnection.
- [ ] Turn Mobile Data OFF on both phones and unplug router internet cable; verify messaging continues offline.
