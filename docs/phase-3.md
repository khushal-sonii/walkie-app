# Phase 3 Documentation — Real-Time Live Push-to-Talk (WebRTC)

## 1. What We Built
In Phase 3 of **Walkie Link**, we implemented genuine **half-duplex real-time live audio streaming** using **WebRTC**, while preserving Phase 1 text chat and Phase 2 recorded voice clips:
- **Backend Signaling & Floor Control (`server/`):** Added half-duplex floor lock (`device:register`, `ptt:request`, `ptt:granted`, `ptt:denied`, `ptt:release`, `ptt:state`, `ptt:listener_joined`) and WebRTC SDP/ICE relay (`webrtc:offer`, `webrtc:answer`, `webrtc:ice`) in [chatHandler.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/chatHandler.js) and [validation.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/utils/validation.js).
- **Android WebRTC Engine (`android/`):** Added `io.github.webrtc-sdk:android:150.7871.10`, implemented [WebRtcManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/webrtc/WebRtcManager.kt) (`PeerConnectionFactory`, `JavaAudioDeviceModule`, loudspeaker `AudioManager` routing, local LAN ICE host candidates, DTLS-SRTP encryption enabled by default, immediate track/connection teardown on release), mutual microphone exclusion with Phase 2 clips, and all 6 UI states (`DISCONNECTED`, `READY`, `REQUESTING`, `TRANSMITTING`, `LISTENING`, `BUSY`) in [PttButton.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/chat/components/PttButton.kt).

---

## 2. Technologies and Tools Used
- **WebRTC SDK:** `io.github.webrtc-sdk:android:150.7871.10` (`org.webrtc.PeerConnectionFactory`, `JavaAudioDeviceModule`, Opus audio codec, built-in DTLS-SRTP media encryption)
- **Signaling & Floor Lock:** Node.js + Socket.IO (`^4.8.4`) + `io.socket:socket.io-client:2.1.2`
- **Audio Routing:** Android `AudioManager` (`MODE_IN_COMMUNICATION` + built-in speakerphone) + `MODIFY_AUDIO_SETTINGS`
- **UI:** Jetpack Compose (`LivePttState` + `PttButton` + `MessageInputBar` `CLIP` fallback)

---

## 3. Why Each Technology Was Selected
- **`io.github.webrtc-sdk:android:150.7871.10`:** Actively maintained Maven Central distribution of Google's native WebRTC library (`libjingle_peerconnection_so.so`) supporting `minSdk 21+`, Opus speech compression, hardware echo cancellation/noise suppression, and local LAN ICE host candidates without STUN/TURN.
- **Half-Duplex Floor Lock on Server:** Real industrial walkie-talkies allow one speaker at a time so workers don't talk over each other and feedback/howling is prevented. Node.js's single-threaded event loop resolves simultaneous `ptt:request` packets atomically.
- **HTTP/Socket.IO Signaling Only (No Server Audio Relay):** The laptop coordinates SDP/ICE handshakes only; live audio streams directly peer-to-peer over Wi-Fi between Android devices with minimal latency.

---

## 4. Complete Architecture and Workflow
```text
Phone 1 (Hold TALK) --[ptt:request]--> Laptop Socket.IO Server (acquires floor lock)
Phone 1 <--[ptt:granted (listeners)]-- Laptop Server --[ptt:state: transmitting]--> All Phones
Phone 1 <--[webrtc:offer / answer / ice via Socket.IO]--> Phone 2
Phone 1 ============ Direct Encrypted WebRTC Opus Audio (LAN) ============> Phone 2 (Speaker)
Phone 1 (Release) --[ptt:release]--> Laptop Server --[ptt:state: idle]--> All Phones (Mic Released)
```

---

## 5. How Data Travels Between Devices
1. On connect, each Android device emits `device:register` (`{ deviceId, channelId: "general" }`) so the server binds `deviceId` to `socket.id` and sends the current `ptt:state`.
2. When Phone 1 holds **HOLD TO TALK**, `ChatRepository` blocks Phase 2 clip recording/playback and emits `ptt:request`.
3. Server checks `channelLocks.get("general")`. If free, it grants the lock to Phone 1 (`ptt:granted` with active listener socket IDs) and broadcasts `ptt:state` (`transmitting`).
4. `WebRtcManager` opens `JavaAudioDeviceModule` mic capture, creates a `PeerConnection(iceServers = emptyList())` for each listener, attaches `AudioTrack`, and sends `webrtc:offer`.
5. Listeners respond with `webrtc:answer` and exchange local host `webrtc:ice` candidates; DTLS-SRTP encrypted Opus audio flows directly across local Wi-Fi.
6. When Phone 1 releases (or `ON_STOP` / disconnect happens), `WebRtcManager.stopAllSessions()` disables & disposes `AudioTrack`/`AudioSource`, closes every `PeerConnection`, resets `AudioManager` to `MODE_NORMAL`, and Phone 1 emits `ptt:release`.

---

## 6. Explanation of Important Files
- [chatHandler.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/chatHandler.js) — Owns per-channel half-duplex `channelLocks`, 120s watchdog timer, auto-release on disconnect, late-joiner notification (`ptt:listener_joined`), and validated SDP/ICE forwarding.
- [WebRtcManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/webrtc/WebRtcManager.kt) — Manages `PeerConnectionFactory`, `JavaAudioDeviceModule`, speakerphone routing, early-ICE candidate buffering, and strict teardown on release.
- [ChatRepository.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/repository/ChatRepository.kt) — Coordinates floor-control states, mutual mic exclusion between Live PTT and Phase 2 `CLIP` recording, and race-safe `isHoldingLivePtt` release handling.
- [PttButton.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/chat/components/PttButton.kt) — Renders all 6 Live PTT states (`DISCONNECTED`, `READY`, `REQUESTING`, `TRANSMITTING`, `LISTENING`, `BUSY`).
- [MessageInputBar.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/chat/components/MessageInputBar.kt) — Preserves Phase 1 text messaging and exposes Phase 2 `CLIP` hold-to-record fallback.

---

## 7. Important Code Explained in Easy Hinglish
- **Half-duplex floor control kya hota hai?**
  Asli walkie-talkie mein ek waqt par sirf ek hi aadmi bol sakta hai. Jab Phone 1 button dabata hai, woh server se permission (`ptt:request`) maangta hai. Server lock Phone 1 ko deta hai (`ptt:granted`) aur baaki sabko `BUSY` / `LISTENING` dikhata hai taaki do log ek saath na bolein.
- **WebRTC audio bina internet ke kaise chalta hai?**
  Humne `RTCConfiguration(emptyList())` pass kiya hai — koi public Google STUN ya TURN server nahi! Dono phones ek hi Wi-Fi par hone ke kaaran seedhe apne local Wi-Fi IP (`host` ICE candidates) se ek-doosre ko dhoondh kar direct audio bhejte hain.
- **Button chhodne par mic turant band kaise hota hai?**
  Jaise hi ungli uthti hai ya app background mein jaata hai, `stopAllSessions()` turant `localAudioTrack` aur `localAudioSource` ko `dispose()` karta hai aur `PeerConnection` band kar deta hai — isse Android ka `AudioRecord` mic 100% band ho jaata hai.
- **Phase 2 `CLIP` aur Phase 3 `HOLD TO TALK` aapas mein ladte kyun nahi?**
  Android par ek waqt par do features mic (`AudioRecord`) nahi chala sakte. `ChatRepository` check karta hai ki agar Live PTT chal raha hai toh `CLIP` lock rahe, aur agar `CLIP` record ho raha hai toh Live PTT wait kare.

---

## 8. Common Errors and Solutions
1. **Live PTT shows `BUSY` right when pressed:**
   - *Reason:* Another connected phone is holding the floor (`ptt:denied` with `channel_busy`). Wait until the channel returns to `READY`.
2. **Audio plays softly from earpiece instead of loudspeaker:**
   - *Fix:* `WebRtcManager` enables built-in speakerphone via `AudioManager.MODE_IN_COMMUNICATION` (`setCommunicationDevice` on API 31+); ensure Bluetooth headsets are disconnected during speaker tests.
3. **Speaker disconnects mid-sentence:**
   - *Handled automatically:* Server's `disconnect` listener detects the drop, releases `channelLocks`, and broadcasts `ptt:state` (`idle`) so another phone can transmit.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: How do you achieve low latency without internet STUN/TURN servers?**
   *A:* Both phones sit on the same LAN subnet, so WebRTC gathers local `host` ICE candidates directly over Wi-Fi without external DNS/STUN round-trips, and audio travels peer-to-peer without hopping through the Node.js server.
2. **Q: How do you prevent two workers from talking at the exact same millisecond?**
   *A:* Every `ptt:request` goes through the single-threaded Node.js floor lock (`channelLocks`). Whichever packet arrives first acquires the lock (`ptt:granted`); the second immediately gets `ptt:denied` (`channel_busy`).
3. **Q: What happens if the active speaker walks out of Wi-Fi range while holding Talk?**
   *A:* The speaker's `PeerConnection` tears down locally, and the server's Socket.IO heartbeat (`10s` ping / `5s` timeout) triggers `disconnect` and automatically releases the floor lock for everyone else.
4. **Q: Is the live audio encrypted even on an offline router?**
   *A:* Yes — WebRTC's built-in DTLS-SRTP media encryption remains enabled by default, encrypting the audio RTP stream end-to-end between the phones (while local Socket.IO signaling remains unencrypted HTTP/WS, documented as a Phase 3 limitation).
5. **Q: Why keep Phase 2 voice clips alongside Phase 3 WebRTC?**
   *A:* Live WebRTC is ideal when teammates are actively listening, whereas Phase 2 recorded `CLIP` messages work as an asynchronous store-and-play fallback for noisy industrial zones or replayable logs.

---

## 10. Manual Testing Checklist (Two Physical Phones)
- [ ] Phone 1 holds **HOLD TO TALK · LIVE** (`REQUESTING` → `TRANSMITTING`) and Phone 2 hears live audio (`LISTENING · <deviceId>`).
- [ ] Phone 1 releases → `TRANSMITTING` stops immediately, mic is released, both return to `READY`.
- [ ] Phone 2 holds **HOLD TO TALK · LIVE** and transmits back to Phone 1.
- [ ] Both phones press **HOLD TO TALK** simultaneously → only one gets `TRANSMITTING`, the other shows `BUSY`.
- [ ] Kill/disconnect active speaker while holding Talk → other phone automatically returns to `READY` and can transmit.
- [ ] Toggle Wi-Fi OFF/ON on one phone → app recovers cleanly without crashing.
- [ ] Phase 1 text messaging and Phase 2 `CLIP` recording/playback both still work.
- [ ] Disable mobile data & unplug router internet/WAN cable → live WebRTC audio works completely offline.
