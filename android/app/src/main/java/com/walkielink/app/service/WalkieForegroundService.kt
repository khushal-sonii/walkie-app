package com.walkielink.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.walkielink.app.MainActivity
import com.walkielink.app.R
import com.walkielink.app.WalkieApplication
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.DiscoveryStatus
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.data.model.PttState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps Walkie Link local Wi-Fi Socket.IO signaling, channel sync, SOS alerts,
 * and active WebRTC audio sessions alive cleanly in background and screen-locked states,
 * independent of Compose UI / Activity lifecycle.
 */
class WalkieForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var notificationManager: NotificationManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotificationSummary: String = ""
    private var lastNotificationPriorityKey: String = ""

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createServiceChannel()
        Log.i(TAG, "WalkieForegroundService created")
        observeRepositoryState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                Log.i(TAG, "Stopping WalkieForegroundService per user action")
                releaseAudioPowerLocks()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESCAN -> {
                val repo = (application as WalkieApplication).chatRepository
                repo.discoverAndAutoConnect(forceScan = true, reason = "notification_scan")
            }
        }

        // Promote immediately on start so Android 12-15 foreground service contract is honored
        promoteForegroundNotification(allowMicType = false)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Release active mic cleanly if user swiped app from Recents and ensure background state
        val repo = (application as WalkieApplication).chatRepository
        repo.onAppBackgrounded()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        releaseAudioPowerLocks()
        serviceScope.cancel()
        Log.i(TAG, "WalkieForegroundService destroyed")
        super.onDestroy()
    }

    private fun observeRepositoryState() {
        val repo = (application as WalkieApplication).chatRepository
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                repo.connectionState,
                repo.discoveryStatus,
                repo.activeChannelId,
                repo.channels,
                repo.livePttState,
                repo.pttState,
                repo.connectedServerName
            ) { values ->
                val conn = values[0] as ConnectionState
                val disc = values[1] as DiscoveryStatus
                val chId = values[2] as String
                @Suppress("UNCHECKED_CAST")
                val channels = values[3] as List<com.walkielink.app.data.model.WalkieChannel>
                val livePtt = values[4] as LivePttState
                val clipPtt = values[5] as PttState
                val srvName = values[6] as String

                val chName = channels.firstOrNull { it.channelId == chId }?.channelName
                    ?: chId.replaceFirstChar { it.uppercase() }
                ServiceRenderState(conn, disc, chName, livePtt, clipPtt, srvName)
            }.collect { render ->
                val isMicCapturing = render.livePttState is LivePttState.Transmitting ||
                    render.clipState is PttState.Recording
                val isAudioActive = isMicCapturing || render.livePttState is LivePttState.Listening

                if (isAudioActive) {
                    acquireAudioPowerLocks()
                } else {
                    releaseAudioPowerLocks()
                }

                updateNotificationFromState(render, allowMicType = isMicCapturing)
            }
        }
    }

    private fun promoteForegroundNotification(allowMicType: Boolean, notification: Notification? = null) {
        val notif = notification ?: buildNotification(
            title = "Walkie Link · Standby",
            body = "Ready for offline local Wi-Fi communication",
            showScanAction = false
        )

        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (allowMicType && hasMicPerm) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, serviceType)
        } catch (ex: Exception) {
            // Safeguard for Android 14+ when starting from restricted state
            Log.w(TAG, "startForeground fallback (allowMic=$allowMicType): ${ex.message}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && allowMicType) {
                try {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } catch (inner: Exception) {
                    Log.e(TAG, "Unable to elevate foreground service: ${inner.message}")
                }
            }
        }
    }

    private fun updateNotificationFromState(render: ServiceRenderState, allowMicType: Boolean) {
        val statusTitle = when (render.connectionState) {
            is ConnectionState.Connected -> {
                val peers = render.connectionState.connectedDevices
                val label = render.serverName.ifBlank { "Relay" }
                "Walkie Link · Online ($peers ${if (peers == 1) "unit" else "units"}) · $label"
            }
            is ConnectionState.Connecting -> "Walkie Link · Connecting..."
            is ConnectionState.Reconnecting -> "Walkie Link · Reconnecting (#${render.connectionState.attempt})"
            is ConnectionState.Error -> "Walkie Link · Server unreachable"
            ConnectionState.Disconnected -> when (render.discoveryStatus) {
                DiscoveryStatus.SEARCHING -> "Walkie Link · Searching Wi-Fi..."
                DiscoveryStatus.NO_SERVER_FOUND -> "Walkie Link · No server found"
                else -> "Walkie Link · Offline"
            }
        }

        val pttText = when (val ptt = render.livePttState) {
            is LivePttState.Transmitting -> "TRANSMITTING LIVE · #${render.channelName}"
            is LivePttState.Listening -> "RECEIVING ${ptt.speakerDeviceId} · #${render.channelName}"
            is LivePttState.Busy -> "Busy (${ptt.speakerDeviceId}) · #${render.channelName}"
            LivePttState.Requesting -> "Requesting mic · #${render.channelName}"
            LivePttState.Ready -> "#${render.channelName} · Ready in background"
            is LivePttState.ConnectionFailed -> "#${render.channelName} · Audio retry needed"
            LivePttState.Disconnected -> "#${render.channelName} · Waiting for local server"
        }

        val summary = "$statusTitle|$pttText|$allowMicType"
        val key = "${render.connectionState::class.simpleName}|$allowMicType"
        if (summary == lastNotificationSummary) return
        lastNotificationSummary = summary

        val showScan = render.connectionState is ConnectionState.Disconnected ||
            render.connectionState is ConnectionState.Error
        val notif = buildNotification(statusTitle, pttText, showScanAction = showScan)

        if (key != lastNotificationPriorityKey || allowMicType) {
            lastNotificationPriorityKey = key
            promoteForegroundNotification(allowMicType = allowMicType, notification = notif)
        } else {
            notificationManager?.notify(NOTIFICATION_ID, notif)
        }
    }

    private fun buildNotification(
        title: String,
        body: String,
        showScanAction: Boolean
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)

        if (showScanAction) {
            val scanIntent = Intent(this, WalkieForegroundService::class.java).apply {
                action = ACTION_RESCAN
            }
            val scanPending = PendingIntent.getService(
                this,
                1,
                scanIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Scan Server", scanPending)
        }

        val stopIntent = Intent(this, WalkieForegroundService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPending = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(0, "Exit Service", stopPending)

        return builder.build()
    }

    private fun createServiceChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                SERVICE_CHANNEL_ID,
                "Walkie Link Radio Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Maintains local Wi-Fi Walkie Link connection, SOS alerts, and live audio"
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    /**
     * Acquired strictly while live WebRTC audio is transmitting or receiving so
     * Android screen-off / Doze does not suspend audio packets, and released immediately when idle.
     */
    private fun acquireAudioPowerLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WalkieLink::LivePttWake").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(MAX_AUDIO_LOCK_MS)
            }

            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "WalkieLink::LivePttWifi")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Power/WifiLock acquire warning: ${ex.message}")
        }
    }

    private fun releaseAudioPowerLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private data class ServiceRenderState(
        val connectionState: ConnectionState,
        val discoveryStatus: DiscoveryStatus,
        val channelName: String,
        val livePttState: LivePttState,
        val clipState: PttState,
        val serverName: String
    )

    companion object {
        private const val TAG = "WALKIE_SERVICE"
        const val SERVICE_CHANNEL_ID = "walkie_service_status"
        const val NOTIFICATION_ID = 7001
        const val ACTION_START_OR_SYNC = "com.walkielink.app.action.START_SERVICE"
        const val ACTION_STOP_SERVICE = "com.walkielink.app.action.STOP_SERVICE"
        const val ACTION_RESCAN = "com.walkielink.app.action.RESCAN"
        private const val MAX_AUDIO_LOCK_MS = 180_000L

        fun ensureStarted(context: Context) {
            val intent = Intent(context.applicationContext, WalkieForegroundService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            try {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } catch (ex: Exception) {
                Log.w(TAG, "Unable to start foreground service: ${ex.message}")
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context.applicationContext, WalkieForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            try {
                context.applicationContext.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
