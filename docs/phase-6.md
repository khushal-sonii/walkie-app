# Phase 6 Documentation — Automatic Local Server Discovery

## 1. What We Built
In **Phase 6 of Walkie Link**, we eliminated manual IP/port entry so **Walkie Link** phones automatically discover the laptop relay server on any local Wi-Fi network or mobile hotspot without internet access:
- **Node.js mDNS + UDP Broadcast Responders ([localDiscovery.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/discovery/localDiscovery.js)):** Pure built-in `node:dgram` implementation advertising `_walkielink._tcp` over mDNS (`224.0.0.251:5353`) and replying to UDP discovery probes (`0.0.0.0:41234`), matching the caller's IPv4 subnet on multi-NIC laptops.
- **Android NSD + UDP Fallback Discovery ([ServerDiscoveryManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/network/ServerDiscoveryManager.kt)):** Acquires `WifiManager.MulticastLock` strictly during scans, discovers `_walkielink._tcp.` via `NsdManager`, falls back to subnet/broadcast UDP probes (`WALKIE_DISCOVER_V1`), validates every candidate via `GET /api/health`, auto-connects when 1 server is found, and shows `ServerSelectionDialog` when multiple servers are present.
- **Resilient Lifecycle & Anti-Loop Guards ([ChatRepository.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/repository/ChatRepository.kt)):** Auto-scans on app launch and Wi-Fi changes with a 5s cooldown, triggers fallback rediscovery if Socket.IO reconnect fails repeatedly (`attempt >= 3`), prevents duplicate Socket.IO connections (`isConnectedTo`), and preserves manual `IP:PORT` entry as fallback.

---

## 2. Technologies and Tools Used
- **Primary Discovery:** Android `NsdManager` + RFC 6762/6763 DNS-SD responder (`_walkielink._tcp.local.`) over `node:dgram` (`224.0.0.251:5353`).
- **Fallback Discovery:** IPv4 UDP broadcast (`255.255.255.255` + per-interface subnet broadcast on port `41234`) with JSON handshake (`WALKIE_DISCOVER_V1` ↔ `WALKIE_SERVER_OFFER_V1`).
- **Server Verification:** HTTP `GET /api/health` (`service: "walkie-server"`, `serverId`, `serverName`, `version: "6.0.0"`).
- **Android Permissions:** Normal install-time `ACCESS_WIFI_STATE` and `CHANGE_WIFI_MULTICAST_STATE`.

---

## 3. Why Each Technology Was Selected
- **Dual mDNS + UDP Broadcast:** Some college/enterprise Wi-Fi routers or phone hotspots filter mDNS multicast packets (`224.0.0.251`), while others block `255.255.255.255` broadcasts. Running NSD mDNS alongside directed subnet UDP broadcast ensures maximum zero-internet compatibility across routers and Windows hotspots.
- **Zero-Dependency Node.js `dgram`:** Avoids native C++ build toolchains or third-party mDNS npm packages that could fail offline or conflict across multi-interface Windows adapters.
- **Mandatory `/api/health` Validation Before Connect:** Prevents stale router mDNS caches from causing hung Socket.IO connections to an offline IP.

---

## 4. Complete Architecture and Workflow
```text
Android Opens App / Wi-Fi Connects
        │
        ▼ (acquires temporary WifiManager.MulticastLock -> SEARCHING)
  ┌─────┴─────────────────────────────┐
  │ 1. Android NsdManager             │ 2. UDP Broadcast Fallback
  │    `_walkielink._tcp.` (5353)     │    `WALKIE_DISCOVER_V1` (41234)
  └─────┬─────────────────────────────┘
        ▼
  Subnet-Matched Candidate(s) -> `GET http://<host>:<port>/api/health`
        ├── 0 servers -> check saved IP health, else NO_SERVER_FOUND (+ Scan / Manual IP)
        ├── 1 server  -> SERVER_FOUND -> Socket.IO auto-connect
        └── 2+ servers -> ServerSelectionDialog (user selects relay)
```

---

## 5. How Data Travels Between Devices
1. Server binds HTTP/Socket.IO (`0.0.0.0:3000`), joins mDNS multicast `224.0.0.251:5353`, and listens on UDP `41234`.
2. Phone launches app → `WalkieApplication` calls `chatRepository.startNetworkMonitoring()` → triggers `discoverAndAutoConnect()`.
3. `ServerDiscoveryManager` acquires `MulticastLock`, runs NSD `_walkielink._tcp.` and UDP broadcast concurrently, picks the subnet-matched LAN IP, verifies `/api/health`, releases `MulticastLock`, and returns `List<DiscoveredServer>`.
4. `ChatRepository` checks `socketManager.isConnectedTo(url)` to avoid duplicate sockets and connects automatically (or displays `ServerSelectionDialog` if `> 1` server).

---

## 6. Explanation of Important Files
- [localDiscovery.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/discovery/localDiscovery.js) — Built-in DNS-SD packet responder (`_walkielink._tcp.local.`) and UDP fallback responder (`41234`) with shutdown goodbye packets.
- [network.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/utils/network.js) — Subnet-aware `pickMatchingLanAddress(remoteIp)` selecting the exact reachable Windows Wi-Fi/hotspot IP.
- [ServerDiscoveryManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/network/ServerDiscoveryManager.kt) — `MulticastLock`-managed NSD + UDP discovery and `/api/health` validator.
- [ServerConfigBar.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/chat/components/ServerConfigBar.kt) — Discovery status bar (`Searching`, `Found`, `Connected`, `No server found`), **Scan**, **Manual IP** toggle, and `ServerSelectionDialog`.

---

## 7. Important Code Explained in Easy Hinglish
- **Phone ko ab IP address type kyun nahi karna padta?**
  Jab laptop server start hota hai toh woh local Wi-Fi par mDNS (`_walkielink._tcp`) aur UDP broadcast (`41234`) se "main yahan hoon" announce karta hai. Android app khulte hi Wi-Fi par scan karti hai, server ke `/api/health` se verify karti hai, aur apne aap Socket.IO se connect ho jaati hai.
- **Laptop par Wi-Fi aur Hotspot dono on hon toh sahi IP kaise milta hai (`pickMatchingLanAddress`)?**
  Server phone ke query IP ka subnet mask match karke wahi LAN IP wapas bhejta hai jo us phone ke network mein reachable ho (`10.181.120.6` Wi-Fi par ya `192.168.137.1` Hotspot par).
- **Battery kharab hone aur duplicate socket se kaise bacha?**
  `WifiManager.MulticastLock` sirf ~3 second ke scan window ke liye acquire hota hai aur `finally` mein turant release hota hai; 5 second ka cooldown lagaya gaya hai aur manual `Disconnect` ke baad background auto-scan ruk jaata hai.

---

## 8. Common Errors and Solutions
1. **Phone shows "No server found" on Windows Wi-Fi / Hotspot:**
   - *Cause:* Windows Firewall is blocking inbound UDP `5353`/`41234` or TCP `3000` for `node.exe` on Public/Private profile.
   - *Fix:* Allow Node.js (`node.exe`) on Private/Public Wi-Fi in Windows Defender Firewall, or tap **Manual** fallback and enter `10.181.120.6:3000`.
2. **Router blocks multicast/broadcast (Enterprise Wi-Fi client isolation):**
   - *Fix:* Switch laptop and both phones to a local mobile hotspot or standard LAN router without AP client isolation, or use the saved/manual IP fallback.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: Why implement both mDNS (`NsdManager`) AND UDP broadcast fallback?**
   *A:* Some routers drop multicast `224.0.0.251`, while some Android drivers/hotspots handle directed subnet UDP better; combining both with `/api/health` verification gives maximum zero-internet reliability.
2. **Q: What happens if two team laptops run Walkie Link servers on the same Wi-Fi?**
   *A:* Because each server generates a unique `serverId` and `serverName` and Android checks `found.size > 1`, the app opens `ServerSelectionDialog` instead of connecting randomly.
3. **Q: Does continuous scanning drain the Android phone battery?**
   *A:* No — discovery runs on launch, Wi-Fi network switch, or manual Scan with a 5-second cooldown and acquires `MulticastLock` only inside the short ~3-second scan window.
4. **Q: What happens if the laptop switches routers or gets a new DHCP IP mid-shift?**
   *A:* After repeated Socket.IO reconnect attempts (`attempt >= 3`) or Wi-Fi changes, `ChatRepository` runs an automatic rediscovery scan and reconnects to the updated LAN IP.
5. **Q: Is any internet or cloud directory used for discovery?**
   *A:* Zero — mDNS (`224.0.0.251:5353`), UDP broadcast (`41234`), `/api/health`, and Socket.IO all operate strictly inside the local LAN subnet.

---

## 10. Manual Testing Checklist (Zero-Internet Physical Verification)
- [ ] Start `node src/index.js` on laptop (`v6.0.0`) with internet disconnected / mobile data off on both phones.
- [ ] Open fresh Walkie Link APK on Phone A & Phone B (without typing any IP) → both show **Searching for server...** then auto-connect (`<laptop hostname> · Auto LAN`).
- [ ] Toggle Wi-Fi OFF/ON on Phone A → auto-rediscovers and reconnects cleanly without duplicate sockets.
- [ ] Disable Wi-Fi or stop server → Phone shows **No server found** / reconnect; tap **Manual** fallback and confirm manual `IP:PORT` still connects.
- [ ] Verify Text, Photo, Recorded `CLIP`, Live 1-to-1 & Group PTT, Channels, and SOS Alerts end-to-end with zero internet.
