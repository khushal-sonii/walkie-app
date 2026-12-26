# Phase 4 Documentation — Industrial SOS Emergency Alert System

## 1. What We Built
In Phase 4 of **Walkie Link**, we built a persistent, offline-first **Industrial SOS Emergency Alert System** without disturbing Phase 1 text messaging, Phase 2 recorded voice clips, or Phase 3 live WebRTC Push-to-Talk:
- **Backend SQLite Persistence & SOS Events (`server/`):** Added `SosStore` using Node.js `v22.18.0` built-in `node:sqlite` (`DatabaseSync` in WAL mode, stored at `server/data/walkie.db`) and Socket.IO handlers (`sos:create`, `sos:created`, `sos:alert`, `sos:acknowledge`, `sos:acknowledged`, `sos:resolve`, `sos:resolved`, `sos:sync`, plus `GET /api/sos`).
- **Android SOS Interface & Reliability (`android/`):** Added prominent red **SOS** trigger and **Alerts** history controls in the top bar, two-step confirmation trigger dialog with 6 emergency categories + manual zone + non-blocking GPS capture, incoming full-attention emergency modal + alarm sound + vibration + Android NotificationChannel, multi-device acknowledgement, creator-only resolution confirmation, and offline pending-SOS queue persistence.

---

## 2. Technologies and Tools Used
- **Backend Persistence:** Node.js `node:sqlite` (`DatabaseSync`, WAL mode, foreign-key relational tables `sos_alerts` & `sos_acknowledgements`)
- **Realtime Sync:** Socket.IO (`sos:*` events + automatic `sos:sync` on `device:register`)
- **Android Notifications & Haptics:** `NotificationChannel` (`IMPORTANCE_HIGH`), `POST_NOTIFICATIONS` (API 33+), `VibratorManager` (API 31+) / `Vibrator` (API 26–30), `RingtoneManager` (`USAGE_ALARM`)
- **Android Location:** `android.location.LocationManager` (`getLastKnownLocation`, `getCurrentLocation` on API 30+, `requestSingleUpdate` on API 26–29) — 100% offline-capable without Google Play Services

---

## 3. Why Each Technology Was Selected
- **Built-in `node:sqlite` (`DatabaseSync`):** Provides real ACID SQLite persistence (matching `PROJECT_RULES.md`) so active emergencies and acknowledgements survive server crashes and restarts without requiring C++ `node-gyp` build tools on Windows.
- **Two-Step SOS Confirmation + Non-Blocking GPS:** Prevents accidental pocket triggers while ensuring a worker in an underground tunnel or basement (where GPS times out) can still broadcast an emergency immediately using a manual zone.
- **System `LocationManager` & `RingtoneManager`:** Works with zero internet, zero Google Play Services, and zero microphone collision with WebRTC or `MediaRecorder`.

---

## 4. Complete Architecture and Workflow
```text
Phone 1 (Tap SOS -> Select Category + Zone/GPS -> Confirm)
        │  (if offline: queued in SharedPreferences until reconnect)
        ▼
Socket.IO `sos:create` ──> Node.js Server (validates + inserts into SQLite `walkie.db`)
        │
        ├── `sos:created` ──> Phone 1 (Delivery: SYNCED_ON_SERVER)
        └── `sos:alert`   ──> Phone 2..N (Popup + Alarm Chime + Vibration + Notification)
                                   │
Phone 2 (Tap ACKNOWLEDGE) ─────────┴──> `sos:acknowledge` -> SQLite (`ACKNOWLEDGED`) -> `sos:acknowledged`
Phone 1 (Tap RESOLVE -> Confirm) ─────> `sos:resolve`     -> SQLite (`RESOLVED`)     -> `sos:resolved`
Any Reconnecting Phone / Server Restart ──> `device:register` -> automatic `sos:sync` from SQLite
```

---

## 5. How Data Travels Between Devices
1. User taps **SOS** in `ConnectionBanner`, picks a category (`Accident`, `Fire`, `Medical Emergency`, `Machine Failure`, `Security Emergency`, `Other`), optionally enters a zone/description, and confirms **CONFIRM SOS**.
2. `ChatRepository.triggerSosAlert()` assigns a UUID `alertId`. If offline, it saves the alert in `ServerPrefs` (`pending_sos_queue`) as `QUEUED_OFFLINE` and auto-flushes on reconnect. If online, it emits `sos:create`.
3. `sosHandler.js` validates fields, deduplicates by `alert_id` in SQLite, inserts `ACTIVE`, emits `sos:created` to sender, and broadcasts `sos:alert` to all devices.
4. Receiving phones show `SosIncomingAlertDialog`, play an alarm chime, vibrate, and post a high-priority notification.
5. Multiple responders can tap **ACKNOWLEDGE EMERGENCY** (`sos:acknowledge`), inserting rows into `sos_acknowledgements` and transitioning status to `ACKNOWLEDGED`.
6. When the creator resolves (`sos:resolve` with confirmation), status becomes `RESOLVED` and broadcasts `sos:resolved`.

---

## 6. Explanation of Important Files
- [sosStore.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/db/sosStore.js) — SQLite schema (`sos_alerts`, `sos_acknowledgements`), transactional acknowledgement/resolution, and deduplication.
- [sosHandler.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/socket/sosHandler.js) — Validates SOS Socket.IO events, enforces creator resolution check (with documented hook for Phase 5 supervisor roles), and emits `sos:sync`.
- [SosModels.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/model/SosModels.kt) — Immutable Kotlin models and JSON serialization for offline queuing.
- [SosLocationHelper.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/sos/SosLocationHelper.kt) — Non-blocking cached + 2.5s timeout GPS helper with accuracy reporting.
- [SosAlertNotifier.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/sos/SosAlertNotifier.kt) — NotificationChannel, alarm sound, and vibration controller.
- [SosDialogs.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/sos/SosDialogs.kt) — Active emergency banner, two-step SOS trigger dialog, incoming emergency screen, history list, and detail/resolution confirmation dialogs.

---

## 7. Important Code Explained in Easy Hinglish
- **SOS alerts SQLite mein kyun save kiye (`sosStore.js`)?**
  Pehle wale chat messages memory mein the, lekin emergency alert agar laptop server restart hone par gayab ho jaaye toh khatarnak ho sakta hai! SQLite (`walkie.db`) laptop disk par permanent save rakhta hai, isliye server restart ya phone reconnect hone par `sos:sync` se saare active aur acknowledged alerts turant wapas mil jaate hain.
- **GPS na milne par bhi SOS kyun nahi rukta (`SosLocationHelper.kt`)?**
  Factory basement ya tunnel mein GPS signal nahi aata. Isliye hum `2.5s` non-blocking timeout aur manual "Factory Zone" box rakhte hain — GPS wait karne ki wajah se SOS kabhi delay nahi hota.
- **Resolve sirf creator unit hi kyun kar sakta hai abhi (`canResolveAlert`)?**
  Abhi Phase 4 mein login/password aur supervisor role system nahi hai, isliye hum jhootha supervisor claim nahi karte. Abhi sirf SOS bhejne wala device hi use resolve kar sakta hai; Phase 5 authentication ke baad authorized supervisors bhi resolve kar payenge.

---

## 8. Common Errors and Solutions
1. **No system notification banner on Android 13+ when app is in background:**
   - *Fix:* Allow the **Notifications** permission requested on startup (`POST_NOTIFICATIONS`), or check Android App Info → Notifications → `Emergency SOS Alerts`.
2. **GPS shows `GPS unavailable (offline/indoors)`:**
   - *Expected behavior indoors:* Enter the manual **Factory zone / location** (e.g., `Tunnel B`) and send SOS immediately — GPS is optional.
3. **Second phone sees "Only creator unit can resolve":**
   - *Expected in Phase 4:* Only the creator device can resolve until supervisor role authentication is implemented.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: What happens if a worker is temporarily out of Wi-Fi range when an SOS happens?**
   *A:* If the sender is offline, the SOS is persisted locally as `QUEUED_OFFLINE` and auto-sent on reconnect. If a responder was offline, the server stores the SOS in SQLite (`walkie.db`) and pushes it immediately via `sos:sync` as soon as the responder reconnects.
2. **Q: How do you prevent false/accidental SOS triggers in a factory?**
   *A:* Tapping the red `SOS` button opens a category & zone modal, and tapping `Send SOS` requires an explicit second `CONFIRM SOS` step before broadcasting.
3. **Q: Can multiple supervisors/workers acknowledge the same emergency?**
   *A:* Yes — `sos_acknowledgements` uses a composite primary key `(alert_id, device_id)` in SQLite, recording every responder's device ID and timestamp while preventing duplicate ack rows per device.
4. **Q: Does SOS interfere with active WebRTC Push-to-Talk or microphone access?**
   *A:* No — SOS uses Socket.IO `sos:*` events and `RingtoneManager`/`Vibrator`/`NotificationManager` (output only), so it never opens `AudioRecord` or interrupts microphone ownership.
5. **Q: Is `sos:resolve` cryptographically secure right now?**
   *A:* Not yet — we explicitly document that unauthenticated device IDs are not full authorization; full user login and supervisor role tokens are reserved for the authentication phase.

---

## 10. Manual Testing Checklist (Two Physical Phones)
- [ ] Phone 1 taps **SOS**, picks **Accident**, enters Zone, confirms → Phone 2 immediately receives modal + alarm sound + vibration + notification.
- [ ] Phone 2 taps **ACKNOWLEDGE EMERGENCY** → both phones show `ACKNOWLEDGED` with Phone 2's timestamp.
- [ ] Toggle Wi-Fi OFF on Phone 2, trigger SOS on Phone 1, reconnect Phone 2 → `sos:sync` delivers the active alert automatically.
- [ ] Restart Node.js server (`Ctrl+C` then `npm start`) → active/acknowledged alerts persist from `server/data/walkie.db` and sync on reconnect.
- [ ] Phone 1 opens alert detail → **Resolve Emergency** → **CONFIRM RESOLVE** → both phones transition to `RESOLVED`.
- [ ] Verify Phase 1 text, Phase 2 `CLIP`, and Phase 3 live WebRTC PTT still work cleanly with zero internet.
