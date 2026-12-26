# Phase 5 Documentation — Group Channels & Department Communication

## 1. What We Built
In **Phase 5 of Walkie Link**, we extended **Walkie Link** from a single shared room into a multi-channel, department-isolated offline industrial communication system — while preserving Phase 1 text messaging, Phase 2 recorded voice clips, Phase 3 live WebRTC PTT, Phase 4 SQLite SOS alerts, and offline photo sharing:
- **Persistent SQLite Channel & Message Store (`server/`):** Added `ChannelStore` (`channels`, `channel_members`, `channel_join_requests`, `known_devices`) seeding 6 initial channels (`General`, `Production`, `Maintenance`, `Safety`, `Security`, `Emergency`), plus `MessageStore` (`chat_messages`) so text, voice clips, and photos persist per channel across restarts.
- **Strict Channel Access & Media Enforcement:** Channel managers can create custom channels, rename/edit descriptions, add/remove members, promote/demote managers, approve/reject join requests, and archive non-protected channels. `Emergency` and `General` are protected against deletion/archival. HTTP downloads (`/api/photos/:filename`, `/api/voice/:filename`) enforce membership via `X-Device-Id` (`HTTP 403` for non-members on restricted channels).
- **Per-Channel Group WebRTC Push-to-Talk:** Floor control (`channelLocks`) is isolated per `channelId`. Live WebRTC audio fans out via separate per-listener `PeerConnection`s ONLY to registered members currently tuned to the speaker's active channel (`ptt:listener_joined` / `ptt:listener_left` dynamic updates).
- **Android Channel UI & Department SOS Integration (`android/`):** Added `ActiveChannelBar`, `ChannelListDialog`, `CreateChannelDialog`, `ChannelDetailDialog` (with online/offline member dots & manager tools), channel indicator on `PttButton`, and **Factory-Wide vs Department-Specific** SOS scope in `SosTriggerDialog`.

---

## 2. Technologies and Tools Used
- **Backend Database:** Node.js `node:sqlite` (`DatabaseSync`, WAL mode) in `server/data/walkie.db`:
  - Tables: `channels`, `channel_members`, `channel_join_requests`, `known_devices`, `chat_messages`, `photo_messages`, `sos_alerts`, `sos_acknowledgements`.
- **Realtime Signaling & Sync:** Socket.IO (`channel:create`, `channel:update`, `channel:join`, `channel:leave`, `channel:members`, `channel:sync`, `channel:kicked`, plus channel-scoped `chat:*`, `ptt:*`, `webrtc:*`).
- **Group Live Audio:** Native WebRTC multi-peer mesh (`ConcurrentHashMap<String, PeerSession>`) sharing a single hardware-AEC `AudioTrack` across dedicated `SEND_ONLY` PeerConnections per active listener in the room.
- **Android UI:** Jetpack Compose industrial dark theme with 48dp+ touch targets and isolated `messagesByChannel` projection.

---

## 3. Why Each Technology Was Selected
- **Multi-Peer Mesh (`WebRtcManager`) over Server Audio Mixing:** On a laptop-hosted local Wi-Fi network without internet, creating one `PeerConnection` per tuned listener in the speaker's channel requires zero C++ SFU/mediasoup native builds and keeps voice ultra-low-latency (2–6 local factory radios per department room).
- **Normalized SQLite Tables (`ChannelStore` + `MessageStore`):** Ensures channel memberships, roles, pending join requests, and offline chat/photo/voice history survive server restarts and automatically re-sync when phones rejoin Wi-Fi.
- **Header-Gated Local Downloads (`X-Device-Id`):** Prevents a non-member from bypassing Socket.IO filtering by guessing `/api/photos/...` or `/api/voice/...` URLs directly over HTTP.

---

## 4. Complete Architecture and Workflow
```text
Device 1 (Manager in #Maintenance) ──> Socket.IO channel:members / chat:send / ptt:request
        │
        ▼
Node.js Server (validates membership in SQLite `channel_members`)
        │
        ├── Text / Photo / Voice ──> Emits ONLY to sockets whose deviceId is a member
        │
        ├── Live WebRTC PTT ───────> Grants floor lock for `channelLocks.get('maintenance')`
        │                            Returns `listeners` = members CURRENTLY tuned to #Maintenance
        │                            Devices tuned to #General do NOT receive audio/offers!
        │
        └── SOS Emergency ─────────> Broadcasts Factory-Wide (`ALL`) OR Department (`CHANNEL`)
                                     to eligible recipients REGARDLESS of currently viewed chat screen
```

---

## 5. How Data Travels Between Devices
1. On connect (`device:register`), the server records the device in `known_devices`, enrolls it in `General`, and emits personalized `channel:sync` containing active channels, member online/offline states, and message history **strictly limited to joined channels**.
2. Creating a channel (`channel:create`) assigns creator as initial `MANAGER` and enforces case-insensitive uniqueness on active names.
3. Non-members trying restricted channels submit a join request (`channel_join_requests`), or managers directly add/remove units (`channel:members`). Removing an online member immediately evicts them back to `#General` (`channel:kicked`).
4. Pressing TALK on `#Maintenance` acquires the `#Maintenance` lock only (`production` / `general` can talk independently at the same time) and sends WebRTC offers only to listeners tuned into `#Maintenance`.

---

## 6. Explanation of Important Files
- [channelStore.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/db/channelStore.js) — SQLite schema, 6 initial seeded channels, manager authorization checks, join requests, and safe protection for `General`/`Emergency`.
- [messageStore.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/db/messageStore.js) — Channel-scoped persistent text and voice clip history + download ownership lookup.
- [channelAccess.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/channelAccess.js) — Online/offline presence calculation, leak-proof `emitToChannelMembers`, personalized `channel:sync`, and HTTP media access verification.
- [chatHandler.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/chatHandler.js) — Channel CRUD/member handlers, isolated per-channel PTT floor locks, and tuned-listener WebRTC signaling filtering.
- [WebRtcManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/webrtc/WebRtcManager.kt) — Multi-listener `PeerSession` mesh, `removeListenerSession` for departing peers, and aggregate group ICE state tracking.
- [ChannelModels.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/model/ChannelModels.kt) & [ChannelDialogs.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/channel/ChannelDialogs.kt) — Industrial channel bar, channel list drawer, creation dialog, and member management/settings modal.

---

## 7. Important Code Explained in Easy Hinglish
- **Non-members ko channel ke messages, photos ya voice clips kyun nahi milte (`channelAccess.js`)?**
  Server har socket message aur har HTTP photo/voice download par check karta hai ki requesting `deviceId` SQLite ki `channel_members` table mein us `channelId` ka member hai ya nahi. Agar member nahi hai toh Socket.IO notify bhi nahi karta aur HTTP `403 Forbidden` de deta hai.
- **Ek phone `#General` par hai aur doosra `#Maintenance` par bol raha hai — aawaz kyun nahi sunai deti (`chatHandler.js`)?**
  `getActiveListenerSocketIds()` sirf unhi phones ki list SPEAKER ko deta hai jo us channel ke member bhi hain **aur** abhi wahi channel active khol kar baithe hain. Doosre channel par tuned devices ko WebRTC offer hi nahi bheja jaata.
- **Client `deviceId` abhi strong security kyun nahi hai?**
  Abhi Phase 5 mein user login/password/JWT tokens nahi bane hain; isliye koi technical user HTTP header ya JSON mein `deviceId` spoof kar sakta hai. Yeh current prototype limitation documented hai aur future Authentication phase ke liye code structured hai.

---

## 8. Common Errors and Solutions
1. **HTTP 403 / "Membership required" when switching or sending in Maintenance/Production:**
   - *Cause:* Another device already claimed/created that department channel, so new phones require approval or being added by a Manager.
   - *Fix:* Manager opens **Members** → taps **+ Add** next to the peer device (or approves their pending Join Request).
2. **Cannot Archive or Delete `Emergency` channel:**
   - *Expected behavior:* `Emergency` (`protected = 1`) and `General` are protected system channels and cannot be archived.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: Can two departments hold live WebRTC Push-to-Talk calls simultaneously without interfering?**
   *A:* Yes — `channelLocks` stores an independent floor lock per `channelId`, and WebRTC offers are routed only to listeners currently tuned into that channel.
2. **Q: What happens when a user is in `#Maintenance` chat and someone sends a Factory-Wide SOS?**
   *A:* Factory-wide SOS alerts bypass ordinary channel membership/active-room selection (`sosHandler.js`) and trigger full-screen emergency modal, alarm audio, and vibration on every connected phone immediately.
3. **Q: What happens if someone is removed from a restricted channel while actively listening?**
   *A:* `channel:members` (`remove`) immediately emits `channel:kicked`, switches their socket back to `#General`, triggers `ptt:listener_left` so the speaker disposes that PeerConnection, and deletes restricted history from that phone's active state.
4. **Q: Why use mesh PeerConnections instead of streaming raw audio through Node.js?**
   *A:* Direct LAN WebRTC peer streams keep audio sub-50ms and hardware-echo-cancelled without turning the laptop relay server into a CPU-heavy media mixer.
5. **Q: How trustworthy are Manager permissions before authentication is implemented?**
   *A:* Current manager checks enforce business rules over `deviceId`, but without signed user sessions a modified client could spoof `deviceId`. Role-based credentials are designed as the next phase.

---

## 10. Manual Testing Checklist (Two Physical Phones)
- [ ] Phone 1 & Phone 2 send text, photo, and voice clip in **General**.
- [ ] Phone 1 creates or joins **Maintenance** and adds Phone 2 (`Members` → `+ Add`); both exchange text, photo, voice clip, and live WebRTC PTT inside Maintenance.
- [ ] Switch Phone 2 back to **General** while Phone 1 holds TALK on **Maintenance** → Phone 2 does **not** hear Phone 1's Maintenance audio.
- [ ] Phone 1 removes Phone 2 from **Maintenance** → Phone 2 immediately receives removal notice and cannot send/download Maintenance content (`403` blocked).
- [ ] Both phones press TALK simultaneously in the same channel → second receives `BUSY`.
- [ ] Trigger Factory-Wide **SOS** from `#Maintenance` while Phone 2 is on `#General` → Phone 2 receives the emergency alert immediately.
- [ ] Restart Node.js server or toggle Wi-Fi OFF/ON → channels, memberships, and history sync cleanly offline.
