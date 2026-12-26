# Phase 2 Documentation — Push-to-Talk Voice Communication

## 1. What We Built
In Phase 2 of **Walkie Link**, we added **Push-to-Talk (PTT) recorded voice messaging** on top of the working Phase 1 offline text relay:
- **Backend (`server/`):** Added `multer` (`v2.0.1+`) multipart audio upload (`POST /api/voice/upload`), safe server-generated filenames, MIME/size/duration validation, streaming download (`GET /api/voice/:filename`), shared `clientMessageId` deduplication, `voice:message` Socket.IO broadcasts, and an automatic 24-hour voice clip cleanup scheduler.
- **Android (`android/`):** Added `RECORD_AUDIO` runtime permission flow, foreground `MediaRecorder` capture (`MPEG_4` + `AAC` `.m4a` supporting API 26–35), a large press-and-hold `HOLD TO TALK` button (`PttButton.kt`) with live timer and pulse indicator, multipart HTTP upload with progress, automatic clip download/caching, `MediaPlayer` voice bubble playback with Play/Pause and progress bar, and full preservation of Phase 1 text messaging.

---

## 2. Technologies and Tools Used
- **Backend:** Node.js, Express, Socket.IO (`^4.8.4`), Multer (`^2.0.1`)
- **Android Audio:** `android.media.MediaRecorder` (API 26–30 & API 31+ constructors), `android.media.MediaPlayer`, `AudioAttributes`
- **Android Networking:** `java.net.HttpURLConnection` (`multipart/form-data` upload + streaming download), `io.socket:socket.io-client:2.1.2` (`voice:message`)
- **Android UI:** Jetpack Compose (`detectTapGestures`, `rememberInfiniteTransition`, `LinearProgressIndicator`, `Canvas` vector glyphs)

---

## 3. Why Each Technology Was Selected
- **HTTP Multipart (`POST /api/voice/upload`) + Socket.IO Notification (`voice:message`):** Sending raw audio/base64 inside WebSocket JSON frames bloats memory and blocks text heartbeats. Uploading binary `.m4a` via HTTP and sending a tiny metadata notification over Socket.IO keeps real-time chat fast and reliable.
- **Multer `2.0.x`:** Official Express multipart parser with CVE security fixes against malformed stream DoS, custom `fileFilter`, and strict `5 MB` size limits.
- **AAC inside MPEG-4 (`.m4a`):** Universally supported across Android 8.0+ (`minSdk 26`) hardware/software codecs with crisp speech quality at small file sizes (~8 KB/sec).
- **`HttpURLConnection` in `VoiceHttpClient.kt`:** Built into the Android SDK with zero OkHttp version conflict against `socket.io-client:2.1.2`, supporting byte-level upload progress and offline LAN URLs cleanly.

---

## 4. Complete Architecture and Workflow
```text
Phone 1 (Hold TALK -> MediaRecorder -> .m4a in cacheDir)
        │
        ├── Release -> POST /api/voice/upload (multipart/form-data)
        ▼
Laptop Relay Server (Multer validates MIME <=5MB, saves safe UUID .m4a)
        │
        ├── Broadcasts Socket.IO event: `voice:message` (metadata + audioUrl)
        ▼
Phone 2 (Receives `voice:message` -> GET /api/voice/<file>.m4a -> caches locally)
        │
        └── User taps Play -> MediaPlayer plays cached .m4a with progress bar
```

---

## 5. How Data Travels Between Devices
1. User presses and holds **HOLD TO TALK** on Phone 1 (`PttButton.kt`).
2. `VoiceRecorderManager` starts `MediaRecorder` (`44.1 kHz`, `64 kbps` mono AAC) writing to `cacheDir/ptt_recordings/rec_<uuid>.m4a`.
3. On release, if duration `>= 450 ms`, `VoiceHttpClient` streams the `.m4a` file over local Wi-Fi to `POST http://<LAPTOP-IP>:3000/api/voice/upload`.
4. `voiceRoutes.js` ignores the client filename, validates MIME type (`audio/mp4`, `audio/aac`, `audio/3gpp`, `audio/ogg`, `audio/webm`, `audio/mpeg`), size (`<= 5 MB`), and duration (`300 ms .. 120000 ms`), saves it under `server/uploads/voice/voice_<timestamp>_<uuid>.m4a`, deduplicates by `deviceId:clientMessageId`, and emits `voice:message`.
5. Phone 2 receives `voice:message` via `SocketManager`, deduplicates it, downloads `/api/voice/...` into `cacheDir/ptt_cache/<messageId>.m4a`, and marks the bubble ready to play.

---

## 6. Explanation of Important Files
- [voiceRoutes.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/routes/voiceRoutes.js) — Handles `POST /api/voice/upload` and `GET /api/voice/:filename` with Multer error handling and path-traversal protection.
- [voiceStorage.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/utils/voiceStorage.js) — Generates safe UUID filenames, enforces strict regex path checks, and deletes clips older than 24 hours.
- [VoiceRecorderManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/audio/VoiceRecorderManager.kt) — Safely manages `MediaRecorder` lifecycle across API 26–35 and discards `<450 ms` accidental taps.
- [VoicePlayerManager.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/audio/VoicePlayerManager.kt) — Manages a single shared `MediaPlayer` with play/pause, auto-stop when switching clips, and 100 ms progress updates.
- [VoiceHttpClient.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/network/VoiceHttpClient.kt) — Performs multipart upload with progress and atomic `.tmp` file downloads.
- [PttButton.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/chat/components/PttButton.kt) — Industrial press-and-hold Talk button with permission gate, pulse ring, elapsed timer, and upload progress bar.

---

## 7. Important Code Explained in Easy Hinglish
- **Audio ko Socket.IO par seedha kyun nahi bheja?**
  Agar badi audio file ko text-chat wale Socket.IO message ke andar daal dein toh connection slow ya jam ho sakta hai. Isliye audio file HTTP `POST /api/voice/upload` se jaati hai, aur Socket.IO par sirf chhota sa `voice:message` address (`audioUrl`) jaata hai!
- **`MediaRecorder.stop()` mein `try/catch` aur `450 ms` check kyun lagaya?**
  Agar koi user galti se Talk button ko ekdum halke se tap karke chhod de (`< 0.45 sec`), toh Android ka `MediaRecorder.stop()` crash kar deta hai (`RuntimeException`) aur khali file ban jaati hai. Hum us exception ko pakad kar temp file delete kar dete hain aur user ko bolte hain ki thoda der dabakar rakhein.
- **Server par user ka filename kyun ignore karte hain?**
  Agar koi `../../evil.exe` jaisa filename bhej de toh server ki files khatre mein pad sakti hain. Isliye `generateSafeVoiceFilename()` hamesha server par khud naya `voice_<time>_<uuid>.m4a` naam banata hai.
- **24-hour auto-cleanup kyun rakha?**
  Industrial use mein roz bahut saare voice clips upload honge; purani files laptop ki disk na bhar dein isliye `voiceStorage.js` har 30 minute mein 24 ghante se purani recordings khud saaf kar deta hai.

---

## 8. Common Errors and Solutions
1. **First tap on `HOLD TO TALK` doesn't record immediately:**
   - *Reason:* On the very first tap before permission is granted, Android opens the system Microphone permission dialog (which cancels touch gestures). Grant **Allow**, then press and hold again.
2. **User tapped "Don't allow" twice and mic prompt stops appearing:**
   - *Fix:* Tap the **Settings** action shown directly on the error banner to enable Microphone access in Android App Settings.
3. **`MediaRecorder` fails if another app holds the mic or emulator has no mic input:**
   - *Fix:* Test on physical Android phones and close any active call/recorder app.
4. **Voice bubble shows "Download failed · Tap to retry":**
   - *Reason:* Wi-Fi dropped right as `voice:message` arrived. Once Wi-Fi reconnects, tap the voice bubble's `!` icon to re-download and play immediately.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: Why record-and-send clips instead of continuous streaming in Phase 2?**
   *A:* In factories, tunnels, and basements where Wi-Fi fluctuates, short buffered `.m4a` clips uploaded over HTTP and cached locally play reliably without choppy packet loss. Live WebRTC streaming is planned on top of this in a later milestone.
2. **Q: How do you protect the server from malicious or oversized audio uploads?**
   *A:* Multer enforces a strict 5 MB limit, `fileFilter` accepts only validated audio MIME types, server generates UUID filenames (zero user filename trust), `GET /api/voice/:filename` validates a strict regex against path traversal, and invalid metadata uploads immediately delete the temp file.
3. **Q: What happens if a worker receives a phone call or leaves the app while holding Talk?**
   *A:* A `LifecycleEventObserver` watches `ON_STOP`, immediately calls `cancelVoiceRecording()` and `stopVoicePlayback()`, releases `MediaRecorder`/`MediaPlayer`, and deletes the incomplete temp file.
4. **Q: Why does a single `VoicePlayerManager` handle all bubbles instead of one `MediaPlayer` per bubble?**
   *A:* Creating a `MediaPlayer` per list item leaks native audio codecs and plays clips over each other. A single shared `MediaPlayer` stops the old clip cleanly before starting the newly tapped one.
5. **Q: How do you prevent duplicate voice bubbles on reconnect or retry?**
   *A:* Both HTTP upload and Socket.IO `voice:message` share the same `deviceId:clientMessageId` bounded deduplication cache on the server and in Android `ChatRepository`.

---

## 10. Manual Testing Checklist (Two Physical Phones)
- [ ] Phone 1 records and sends a voice clip (`HOLD TO TALK` → release).
- [ ] Phone 2 receives `voice:message`, downloads it, and plays audio with Play/Pause & progress bar.
- [ ] Phone 2 records and sends a voice clip back to Phone 1.
- [ ] Deny Microphone permission on first prompt → verify clear error banner + `Settings` link without crash.
- [ ] Quick tap (<0.4s) on `HOLD TO TALK` → verify clip is discarded and NOT sent.
- [ ] Toggle Wi-Fi OFF mid-session → verify graceful error/reconnect without crash.
- [ ] Phase 1 text messaging still works both ways.
- [ ] Restart Node server → verify app transitions to Reconnecting/Offline and recovers without crashing.
- [ ] Disable mobile data and unplug router WAN/internet → verify voice upload, download, and playback work completely offline.
