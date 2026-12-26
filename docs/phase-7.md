# Phase 7 Documentation — Background Operation & Industrial Reliability

## 1. What We Built
In **Phase 7 of Walkie Link**, we added **Android Foreground Service background operation**, **persistent radio status notification**, **smart Wi-Fi/reconnect recovery**, and **scoped audio power management** so **Walkie Link** stays connected and receives live PTT/SOS/messages even when backgrounded or when the phone screen locks:
- **`WalkieForegroundService` ([WalkieForegroundService.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/service/WalkieForegroundService.kt)):** App-scoped foreground service observing `ChatRepository` `StateFlow`s independently of Compose/`MainActivity` lifecycle, displaying a silent low-priority persistent status notification (`walkie_service_status`) showing connection status, active channel, server identity, and live transmission/reception state (with **Scan Server** and **Exit Service** actions).
- **Android 14/15 (`targetSdk = 35`) Typed Foreground Service Compliance:** Starts safely as `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` while idle/listening (no `RECORD_AUDIO` crash if mic permission isn't granted yet) and elevates cleanly to `MEDIA_PLAYBACK | MICROPHONE` only during active mic capture when `RECORD_AUDIO` is granted.
- **Scoped Battery & Radio Guards:** Acquires `PARTIAL_WAKE_LOCK` (180s max safety timeout) and `WIFI_MODE_FULL_LOW_LATENCY` `WifiLock` **strictly while actively transmitting or receiving live WebRTC audio**, releasing immediately when idle.
- **Smart Reconnection & Recovery ([ChatRepository.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/repository/ChatRepository.kt)):** Handles Wi-Fi switch verification (`wifiCallback.onAvailable` checks whether existing relay URL is still reachable before triggering discovery), immediate cleanup on Wi-Fi loss (`onLost`), controlled exponential rediscovery backoff (`attempts 3, 6, 12, then every 10`), and foreground resume sync cooldowns without spawning duplicate sockets.

---

## 2. Permissions & Manifest Changes
Added in [AndroidManifest.xml](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/AndroidManifest.xml):
- `android.permission.FOREGROUND_SERVICE`
- `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- `android.permission.FOREGROUND_SERVICE_MICROPHONE`
- `android.permission.WAKE_LOCK`
- Registered `<service android:name=".service.WalkieForegroundService" android:exported="false" android:foregroundServiceType="mediaPlayback|microphone" />`

---

## 3. Lifecycle Limitations Honored Honestly
- If a user explicitly **force-stops** Walkie Link in Android System Settings or kills it via OEM battery killer, Android terminates all services and background microphone/network listeners cannot run until reopened.
- When `ChatScreen` enters `ON_STOP` (screen locks or user presses Home), `releaseTouchHoldOnBackground()` safely releases any open UI touch hold so the microphone never stays stuck transmitting without a finger on screen, while keeping incoming WebRTC listening, Socket.IO, channels, and SOS alerts active in `WalkieForegroundService`.

---

## 4. Hinglish Summary & Understanding Check
- **Background service aur scoped locks kaise kaam karte hain:**
  `WalkieForegroundService` ek silent status notification ke saath background mein chalta rehta hai taaki screen lock hone ya app minimize karne par bhi SOS, channels aur incoming live aawaz aati rahe. CPU `WakeLock` aur `WifiLock` sirf tabhi lagte hain jab live audio chal raha ho — idle par turant release ho jaate hain taaki battery kharab na ho.
