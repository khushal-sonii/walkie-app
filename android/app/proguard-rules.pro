# Add project specific ProGuard rules here.
# Socket.IO / OkHttp / WebRTC rules if release minification is enabled later:
-dontwarn okio.**
-dontwarn javax.annotation.**
-keep class org.webrtc.** { *; }
