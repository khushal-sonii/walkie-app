# Phase 4 Addendum Documentation — Offline Photo Sharing & SOS Photo Attachments

## 1. What We Built
We extended **Walkie Link (Walkie Link — IN-08)** with complete offline **Photo Sharing** and **SOS Hazard Photo Attachments** over the local Wi-Fi Node.js relay, preserving Phase 1 text chat, Phase 2 `CLIP` voice messages, Phase 3 live WebRTC PTT, and Phase 4 SQLite SOS alerts:
- **Backend Photo Upload, Storage & Validation (`server/`):** Added `POST /api/photos/upload` (multipart `photo` + optional `thumbnail`, max 10 MB, UUID filenames, magic-byte validation for JPEG/PNG/WebP), `GET /api/photos/:filename`, SQLite persistence (`photo_messages` table + `sos_alerts.attachments_json` migration), duplicate upload protection (`(device_id, client_message_id)`), and `photo:message` / `photo:sync` Socket.IO events.
- **Android Photo Flow & Non-Blocking SOS Attachments (`android/`):** Added Gallery picking via Android Photo Picker (`PickVisualMedia`), Camera capture via `TakePicture` + `FileProvider`, preview + optional caption dialog, offline EXIF orientation correction & compression + thumbnail generation (`PhotoProcessor`), progress/retry chat photo bubbles, zoomable full-screen viewer with `Save` to Gallery (`MediaStore` `IS_PENDING` on API 29+), and optional hazard photo attachments in `SosTriggerDialog`.

---

## 2. Technologies and Tools Used
- **Image Picker & Camera:** `ActivityResultContracts.PickVisualMedia` (no broad read storage permission needed) and `ActivityResultContracts.TakePicture` via `androidx.core.content.FileProvider` (`file_paths.xml`).
- **Orientation & Compression:** `androidx.exifinterface:exifinterface:1.4.2` + `BitmapFactory` downsampling (max 1920px full image, < 9.5 MB, plus 480px JPEG thumbnail).
- **Gallery Saving:** `MediaStore.Images.Media` (`IS_PENDING` on Android 10+/API 29+) and `Pictures/WalkieLink` with `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) on Android 8–9.
- **Server Multipart & Persistence:** `multer` (10 MB cap), `node:sqlite` (`photo_messages` & `sos_alerts`), and magic-byte header validation (`photoStorage.js`).

---

## 3. Why Each Technology Was Selected
- **Android Photo Picker (`PickVisualMedia`):** Follows modern Android privacy practices — lets users select photos without requesting `READ_EXTERNAL_STORAGE` or `READ_MEDIA_IMAGES` across the whole device.
- **FileProvider + System Camera (`TakePicture`):** Avoids declaring dangerous `CAMERA` runtime permission and prevents raw `file://` URI crashes on Android 7+.
- **HTTP Multipart Upload + Socket.IO Notification:** Avoids bloating WebSocket frames with raw/Base64 image bytes (preventing Socket.IO disconnects on multi-MB photos), while still broadcasting lightweight metadata (`photo:message`) instantly to peers.
- **Magic-Byte Header Validation (`validateActualImageFile`):** Prevents corrupted files or renamed non-image payloads even if a client sends a spoofed `Content-Type`.

---

## 4. Complete Architecture and Workflow
```text
Chat Photo:
Phone 1 (Gallery/Camera -> PhotoPreviewDialog + Caption)
        │  EXIF rotate + scale <= 1920px + generate 480px thumb
        ▼
HTTP POST /api/photos/upload (multipart photo + thumbnail, <= 10 MB)
        │  Node validates MIME + magic bytes -> saves UUID files -> SQLite photo_messages
        ▼
Socket.IO `photo:message` ──> Phone 2..N (Downloads thumb/full via GET /api/photos/:filename)
        │
Tap thumbnail -> FullScreenPhotoDialog (Pinch/Double-Tap Zoom + Save to Gallery)
Reconnect     -> `photo:sync` restores recent photo history from SQLite

SOS Photo Attachment (Non-Blocking):
Phone 1 -> Opens SOS -> "+ Attach Photo" -> Background pre-upload (`purpose="sos"`)
        │  Tapping "CONFIRM SOS" NEVER waits for unfinished photo uploads
        └── If still uploading/failed: SOS transmits immediately with `uploadFailed = true` note
```

---

## 5. How Data Travels Between Devices
1. User taps **PIC** in `MessageInputBar` (or **+ Attach Photo** inside `SosTriggerDialog`) and chooses **Gallery** or **Camera**.
2. For chat photos, `PhotoPreviewDialog` renders a downsampled local preview and lets the user enter an optional caption (`0–300` chars) or cancel.
3. `PhotoProcessor.preparePhotoForUpload()` copies the image into app cache without altering the original file, fixes EXIF rotation (`ExifInterface`), scales down oversized dimensions cleanly, generates a 480px JPEG thumbnail, and ensures JPEG/PNG/WebP size stays within 10 MB.
4. `PhotoHttpClient.uploadPhoto()` streams multipart `photo` and `thumbnail` to `POST /api/photos/upload` with real upload percentage callbacks.
5. For `purpose="chat"`, the Express route persists metadata in `photo_messages` and emits `photo:message` over Socket.IO. Receivers download the thumbnail and full image via `GET /api/photos/:filename` using atomic `.tmp` writes.
6. On failure, `Retry` re-runs the failed upload (`retryPhotoUpload`) or failed download (`retryPhotoDownload`).

---

## 6. Explanation of Important Files
- [photoRoutes.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/routes/photoRoutes.js) — `POST /api/photos/upload` & `GET /api/photos/:filename` with 10 MB multer cap, dedup, and Socket.IO broadcast.
- [photoStorage.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/utils/photoStorage.js) — UUID filename generation, regex path-traversal guard, and 16-byte image header validation.
- [photoStore.js](file:///c:/Users/Admin/Downloads/walkie-app/server/src/db/photoStore.js) — SQLite `photo_messages` storage and `listRecentChatPhotos` for `photo:sync`.
- [PhotoProcessor.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/media/PhotoProcessor.kt) — Safe bitmap decoding, EXIF orientation normalization, compression, thumbnail creation, `FileProvider` URI helper, and `MediaStore` Gallery export.
- [PhotoHttpClient.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/data/network/PhotoHttpClient.kt) — Streaming multipart upload with progress and atomic `.tmp` download.
- [PhotoDialogs.kt](file:///c:/Users/Admin/Downloads/walkie-app/android/app/src/main/java/com/walkielink/app/ui/media/PhotoDialogs.kt) — `PhotoSourcePickerDialog`, `PhotoPreviewDialog`, and pinch-zoomable `FullScreenPhotoDialog`.

---

## 7. Important Code Explained in Easy Hinglish
- **Photo Socket.IO se kyun nahi bheji, HTTP upload kyun use kiya (`PhotoHttpClient.kt`, `photoRoutes.js`)?**
  Badi photos (jaise 2–5 MB) agar seedha Socket.IO WebSocket message mein bheji jaayein toh connection slow ya disconnect ho sakta hai. Isliye photo HTTP POST `/api/photos/upload` se upload hoti hai aur Socket.IO par sirf chhota URL + caption notification (`photo:message`) jaata hai.
- **Gallery photo bhejne ke liye storage permission kyun nahi maangi (`ChatScreen.kt`)?**
  Modern Android ka `PickVisualMedia` system picker sirf wahi 1 photo share karta hai jo user select karta hai — poori gallery read karne ki permission lene ki zaroorat hi nahi padti.
- **SOS alert ke saath photo attach karne se emergency delay kyun nahi hoti (`SosDialogs.kt`, `ChatRepository.kt`)?**
  SOS sabse zyada zaroori hai! Agar photo abhi upload ho rahi hai ya Wi-Fi slow hone se fail ho gayi, tab bhi `CONFIRM SOS` dabate hi alert turant chala jaata hai aur failed/pending attachment par clear warning (`Upload failed`) dikh jaati hai.

---

## 8. Common Errors and Solutions
1. **Image upload rejected with HTTP 415 or 400:**
   - *Cause:* File is not valid JPEG, PNG, or WebP (failed magic-byte inspection) or is smaller than 32 bytes.
   - *Fix:* Pick a standard camera/gallery JPEG, PNG, or WebP image.
2. **Photo bubble shows "Upload failed · Retry":**
   - *Cause:* Laptop server stopped or Wi-Fi dropped mid-upload.
   - *Fix:* Restore Wi-Fi / server connection and tap **Retry** inside the photo bubble.
3. **"Save" button prompts permission on older phone:**
   - *Cause:* Android 8/9 (API 26–28) requires `WRITE_EXTERNAL_STORAGE` to export into `Pictures/WalkieLink`. Android 10+ saves directly via `MediaStore` without storage permission.

---

## 9. Five Possible Hackathon Judge Questions with Answers
1. **Q: Why does saving a photo not ask for permissions on Android 12, yet works on Android 8?**
   *A:* On Android 10+ (API 29+), writing to app-created entries via `MediaStore` `IS_PENDING` requires zero storage permissions. On API 26–28, `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) handles the legacy fallback.
2. **Q: How do you ensure a malicious or corrupted file cannot be stored as an image?**
   *A:* Both client and server verify formats; critically, `validateActualImageFile` inspects the file's binary magic header bytes (`FF D8 FF`, PNG signature, or `RIFF...WEBP`) and deletes failed files automatically.
3. **Q: What happens to camera photos taken vertically (`portrait`) on Samsung/Xiaomi phones?**
   *A:* `PhotoProcessor` reads `ExifInterface.TAG_ORIENTATION` from the source file and rotates/flips pixels properly before generating both the compressed photo and thumbnail, preventing sideways images.
4. **Q: Can an attachment failure delay or drop a critical SOS alert?**
   *A:* Never — `triggerSosAlert()` snapshots attachment status immediately; uploaded photos include their URLs, while in-progress or failed drafts send immediately flagged as unavailable without blocking SOS broadcast.
5. **Q: How are duplicate uploads handled if the user retries?**
   *A:* `(device_id, client_message_id)` has a SQLite unique index in `photo_messages`; duplicate chat uploads reuse the stored server record instead of storing duplicate copies or broadcasting double chat bubbles.

---

## 10. Manual Testing Checklist (Two Physical Phones)
- [ ] Phone 1 taps **PIC** → **Choose from Gallery** → previews image → adds caption → **Send Photo** → Phone 2 receives thumbnail and caption over offline Wi-Fi.
- [ ] Phone 1 taps **PIC** → **Take Camera Photo** → captures photo → previews & sends → Phone 2 receives with correct upright orientation.
- [ ] Phone 2 taps the received chat photo → opens `FullScreenPhotoDialog` → pinches/double-taps to zoom → taps **Save** → verifies saved photo in Phone 2's system Gallery (`Pictures/WalkieLink`).
- [ ] Phone 1 taps **SOS** → **+ Attach Photo** → confirms SOS before/after upload → Phone 2 receives incoming SOS alert displaying the attachment thumbnail (or warning if failed without delaying SOS).
- [ ] Test interrupted upload (`Disconnect` / server off → **Send Photo** → **Retry** after reconnect) and verify Phase 1 text, Phase 2 `CLIP`, Phase 3 live PTT, and Phase 4 SOS continue working.
