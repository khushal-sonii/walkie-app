package com.walkielink.app.data.repository

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.walkielink.app.data.audio.StopRecordingResult
import com.walkielink.app.data.audio.VoicePlayerManager
import com.walkielink.app.data.audio.VoiceRecorderManager
import com.walkielink.app.data.local.ServerPrefs
import com.walkielink.app.data.media.PhotoProcessor
import com.walkielink.app.data.media.PreparedPhoto
import com.walkielink.app.data.model.AdminDirectoryState
import com.walkielink.app.data.model.ChannelType
import com.walkielink.app.data.model.ChatMessage
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.DiscoveredServer
import com.walkielink.app.data.model.DiscoveryStatus
import com.walkielink.app.data.model.EmergencyCategory
import com.walkielink.app.data.model.KnownDevice
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.data.model.PhotoTransferState
import com.walkielink.app.data.model.PlaybackState
import com.walkielink.app.data.model.PttState
import com.walkielink.app.data.model.RadioBodyPreset
import com.walkielink.app.data.model.RadioBroadcastMode
import com.walkielink.app.data.model.RadioChannelTarget
import com.walkielink.app.data.model.SosAlert
import com.walkielink.app.data.model.SosAttachment
import com.walkielink.app.data.model.SosDeliveryStatus
import com.walkielink.app.data.model.SosLocation
import com.walkielink.app.data.model.SosStatus
import com.walkielink.app.data.model.SosTargetScope
import com.walkielink.app.data.model.VerifiedUserProfile
import com.walkielink.app.data.model.VoiceDownloadState
import com.walkielink.app.data.model.WalkieChannel
import com.walkielink.app.data.model.optCleanString
import com.walkielink.app.data.network.IdentityHttpClient
import com.walkielink.app.data.network.PhotoHttpClient
import com.walkielink.app.data.network.ServerDiscoveryManager
import com.walkielink.app.data.network.SocketManager
import com.walkielink.app.data.network.VoiceHttpClient
import com.walkielink.app.data.notify.MessageNotifier
import com.walkielink.app.data.sos.SosAlertNotifier
import com.walkielink.app.data.sos.SosLocationHelper
import com.walkielink.app.data.webrtc.WebRtcManager
import com.walkielink.app.service.WalkieForegroundService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.IceCandidate
import java.io.File
import java.util.UUID

enum class DraftAttachmentUploadState {
    PREPARING,
    UPLOADING,
    UPLOADED,
    FAILED
}

data class SosDraftAttachment(
    val localId: String,
    val localThumbPath: String? = null,
    val uploadState: DraftAttachmentUploadState = DraftAttachmentUploadState.PREPARING,
    val photoId: String = "",
    val imageUrl: String = "",
    val thumbnailUrl: String = "",
    val mimeType: String = "image/jpeg",
    val sizeBytes: Long = 0L,
    val errorNote: String = ""
)

class ChatRepository(
    private val appContext: Context,
    private val serverPrefs: ServerPrefs,
    private val socketManager: SocketManager
) : SocketManager.Listener, WebRtcManager.SignalingDelegate {

    val deviceId: String = serverPrefs.getOrCreateDeviceId()
    val deviceSecret: String = serverPrefs.getOrCreateDeviceSecret()

    private val repositoryExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG_CHAT, "Uncaught repository coroutine error: ${throwable.message}", throwable)
        _errorBanner.value = throwable.localizedMessage ?: "Unexpected background error."
    }

    private val repositoryScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + repositoryExceptionHandler
    )
    private val voiceRecorderManager = VoiceRecorderManager(appContext)
    private val voicePlayerManager = VoicePlayerManager(repositoryScope)
    private val voiceHttpClient = VoiceHttpClient()
    private val photoHttpClient = PhotoHttpClient()
    private val identityHttpClient = IdentityHttpClient()
    private val serverDiscoveryManager = ServerDiscoveryManager(appContext)
    val photoProcessor = PhotoProcessor(appContext)
    private val webRtcManager = WebRtcManager(appContext, this)
    val sosLocationHelper = SosLocationHelper(appContext)
    val sosAlertNotifier = SosAlertNotifier(appContext)
    val messageNotifier = MessageNotifier(appContext)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _generalMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val generalMessages: StateFlow<List<ChatMessage>> = _generalMessages.asStateFlow()

    private val _channelLastMessages = MutableStateFlow<Map<String, ChatMessage>>(emptyMap())
    val channelLastMessages: StateFlow<Map<String, ChatMessage>> = _channelLastMessages.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isOutputMuted = MutableStateFlow(false)
    val isOutputMuted: StateFlow<Boolean> = _isOutputMuted.asStateFlow()

    private val _isSpeakerphoneEnabled = MutableStateFlow(true)
    val isSpeakerphoneEnabled: StateFlow<Boolean> = _isSpeakerphoneEnabled.asStateFlow()

    private val _isRadioStandbyOff = MutableStateFlow(false)
    val isRadioStandbyOff: StateFlow<Boolean> = _isRadioStandbyOff.asStateFlow()

    private val _voiceVolumePercent = MutableStateFlow(readVoiceCallVolumePercent())
    val voiceVolumePercent: StateFlow<Int> = _voiceVolumePercent.asStateFlow()

    private val _savedServerAddress = MutableStateFlow(serverPrefs.getLastServerAddress())
    val savedServerAddress: StateFlow<String> = _savedServerAddress.asStateFlow()

    private val _savedZone = MutableStateFlow(serverPrefs.getLastZone())
    val savedZone: StateFlow<String> = _savedZone.asStateFlow()

    private val _isWifiAvailable = MutableStateFlow(false)
    val isWifiAvailable: StateFlow<Boolean> = _isWifiAvailable.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    // Phase 2 recorded voice clip state
    private val _pttState = MutableStateFlow<PttState>(PttState.Idle)
    val pttState: StateFlow<PttState> = _pttState.asStateFlow()

    // Phase 3 WebRTC live PTT state
    private val _livePttState = MutableStateFlow<LivePttState>(LivePttState.Disconnected)
    val livePttState: StateFlow<LivePttState> = _livePttState.asStateFlow()

    // Phase 4 SOS Alerts (Active/Acknowledged only in main UI) & Audit History + Draft Attachments
    private val _sosAlerts = MutableStateFlow<List<SosAlert>>(emptyList())
    val sosAlerts: StateFlow<List<SosAlert>> = _sosAlerts.asStateFlow()

    private val _resolvedSosAlerts = MutableStateFlow<List<SosAlert>>(emptyList())
    val resolvedSosAlerts: StateFlow<List<SosAlert>> = _resolvedSosAlerts.asStateFlow()

    private val _incomingSosPopup = MutableStateFlow<SosAlert?>(null)
    val incomingSosPopup: StateFlow<SosAlert?> = _incomingSosPopup.asStateFlow()

    private val _sosDraftAttachments = MutableStateFlow<List<SosDraftAttachment>>(emptyList())
    val sosDraftAttachments: StateFlow<List<SosDraftAttachment>> = _sosDraftAttachments.asStateFlow()

    private val _photoStatusNotice = MutableStateFlow<String?>(null)
    val photoStatusNotice: StateFlow<String?> = _photoStatusNotice.asStateFlow()

    // Phase 5: Group Channels, Membership & Per-Channel History
    private val _channels = MutableStateFlow<List<WalkieChannel>>(
        listOf(WalkieChannel.generalFallback(deviceId))
    )
    val channels: StateFlow<List<WalkieChannel>> = _channels.asStateFlow()

    private val _activeChannelId = MutableStateFlow(serverPrefs.getLastSelectedChannelId())
    val activeChannelId: StateFlow<String> = _activeChannelId.asStateFlow()

    private val _knownDevices = MutableStateFlow<List<KnownDevice>>(emptyList())
    val knownDevices: StateFlow<List<KnownDevice>> = _knownDevices.asStateFlow()

    private val _unreadCountsByChannel = MutableStateFlow<Map<String, Int>>(emptyMap())
    val unreadCountsByChannel: StateFlow<Map<String, Int>> = _unreadCountsByChannel.asStateFlow()

    private val _readSosAckMap = MutableStateFlow(serverPrefs.loadReadSosAckMap())
    val readSosAckMap: StateFlow<Map<String, Long>> = _readSosAckMap.asStateFlow()

    // Phase 8: Verified User Identity, Super Admin & Department Admin RBAC
    private val _userProfile = MutableStateFlow(serverPrefs.getUserProfile())
    val userProfile: StateFlow<VerifiedUserProfile?> = _userProfile.asStateFlow()

    private val _setupRequired = MutableStateFlow(false)
    val setupRequired: StateFlow<Boolean> = _setupRequired.asStateFlow()

    private val _adminDirectory = MutableStateFlow(AdminDirectoryState())
    val adminDirectory: StateFlow<AdminDirectoryState> = _adminDirectory.asStateFlow()

    private val _isIdentitySubmitting = MutableStateFlow(false)
    val isIdentitySubmitting: StateFlow<Boolean> = _isIdentitySubmitting.asStateFlow()

    private val _identityError = MutableStateFlow<String?>(null)
    val identityError: StateFlow<String?> = _identityError.asStateFlow()

    // Prioritized Plant-Wide All-Call Broadcast mode
    private val _radioMode = MutableStateFlow(RadioBroadcastMode.DEPARTMENT)
    val radioMode: StateFlow<RadioBroadcastMode> = _radioMode.asStateFlow()

    // Smart Radio individual peer target (null = tuned to Department channel; non-null = 1-to-1 private peer deviceId)
    private val _selectedPrivatePeerDeviceId = MutableStateFlow<String?>(null)
    val selectedPrivatePeerDeviceId: StateFlow<String?> = _selectedPrivatePeerDeviceId.asStateFlow()

    // Account session & Settings preferences
    private val _isLoggedOut = MutableStateFlow(serverPrefs.isLoggedOut())
    val isLoggedOut: StateFlow<Boolean> = _isLoggedOut.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(serverPrefs.isNotificationsEnabled())
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _soundEnabled = MutableStateFlow(serverPrefs.isSoundEnabled())
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _vibrationEnabled = MutableStateFlow(serverPrefs.isVibrationEnabled())
    val vibrationEnabled: StateFlow<Boolean> = _vibrationEnabled.asStateFlow()

    private val _radioBodyPreset = MutableStateFlow(
        RadioBodyPreset.fromId(serverPrefs.getRadioBodyPresetId())
    )
    val radioBodyPreset: StateFlow<RadioBodyPreset> = _radioBodyPreset.asStateFlow()

    private val _radioCustomColorArgb = MutableStateFlow(serverPrefs.getRadioCustomColorArgb())
    val radioCustomColorArgb: StateFlow<Int> = _radioCustomColorArgb.asStateFlow()

    private val _chatThemePreset = MutableStateFlow(
        ChatThemePreset.fromId(serverPrefs.getChatThemePresetId())
    )
    val chatThemePreset: StateFlow<ChatThemePreset> = _chatThemePreset.asStateFlow()

    @Volatile
    private var isViewingMessagesAtBottom = false
    @Volatile
    private var viewingGroupAtBottomChannelId: String? = null

    // Phase 6: Automatic Local Server Discovery (mDNS + UDP Fallback)
    private val _discoveryStatus = MutableStateFlow(DiscoveryStatus.IDLE)
    val discoveryStatus: StateFlow<DiscoveryStatus> = _discoveryStatus.asStateFlow()

    private val _discoveredServers = MutableStateFlow<List<DiscoveredServer>>(emptyList())
    val discoveredServers: StateFlow<List<DiscoveredServer>> = _discoveredServers.asStateFlow()

    private val _connectedServerName = MutableStateFlow("")
    val connectedServerName: StateFlow<String> = _connectedServerName.asStateFlow()

    val playbackState: StateFlow<PlaybackState> = voicePlayerManager.playbackState

    private val channelMessagesLock = Any()
    private val messagesByChannel = LinkedHashMap<String, List<ChatMessage>>()
    private val dedupLock = Any()
    private val seenMessageKeys = LinkedHashSet<String>()
    private val notifiedSosAlertIds = HashSet<String>()
    private val pendingSosQueue = mutableListOf<SosAlert>()
    private val preparedPhotoOutbox = mutableMapOf<String, PreparedPhoto>()
    private var lastKnownPeerCount = 1
    private var activeServerUrl: String = ""
    private var recordingTimerJob: Job? = null
    private var discoveryJob: Job? = null
    @Volatile
    private var isManualDisconnect = false
    @Volatile
    private var isAppInForeground = false
    @Volatile
    private var lastDiscoveryAtMs = 0L
    @Volatile
    private var lastForegroundSyncMs = 0L
    @Volatile
    private var lastReconnectRediscoveryAttempt = 0

    @Volatile
    private var isHoldingLivePtt = false
    @Volatile
    private var isAllCallFloorActive = false
    private var activeLiveChannelId: String = "general"
    private var incomingWebRtcChannelId: String = "general"
    private var currentFloorSpeakerDeviceId: String? = null
    private var liveTransmitStartMs = 0L
    private var liveTimerJob: Job? = null
    private var statsPollingJob: Job? = null

    private val voiceCacheDir: File by lazy {
        File(appContext.cacheDir, "ptt_cache").apply { if (!exists()) mkdirs() }
    }

    private val photoCacheDir: File by lazy {
        File(appContext.cacheDir, "photo_cache").apply { if (!exists()) mkdirs() }
    }

    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateWifiStatus()
            if (isManualDisconnect) return
            if (!socketManager.isConnected()) {
                discoverAndAutoConnect(forceScan = false, reason = "wifi_available")
            } else {
                // Verify existing server URL is actually reachable on this newly available Wi-Fi network
                val currentHttp = currentServerHttpUrl()
                val parsed = ServerPrefs.parseServerAddress(currentHttp)
                if (parsed != null) {
                    val host = parsed.displayAddress.substringBefore(':')
                    val port = parsed.displayAddress.substringAfter(':', "3000").toIntOrNull() ?: 3000
                    repositoryScope.launch {
                        val healthy = serverDiscoveryManager.validateServerHealth(host, port, "Verify")
                        if (healthy == null && !isManualDisconnect) {
                            Log.w(TAG_DISCOVERY, "Existing relay $currentHttp unreachable on new Wi-Fi; rediscovering")
                            socketManager.disconnect()
                            discoverAndAutoConnect(forceScan = true, reason = "wifi_switched")
                        }
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            updateWifiStatus()
            if (!_isWifiAvailable.value) {
                Log.w(TAG_DISCOVERY, "Wi-Fi link lost; releasing live audio session")
                cleanupLivePttOnLinkLoss()
                if (!isManualDisconnect && _connectionState.value is ConnectionState.Connected) {
                    val activeUrl = currentServerHttpUrl()
                    if (activeUrl.isNotBlank()) {
                        _connectionState.value = ConnectionState.Reconnecting(activeUrl, attempt = 1)
                    }
                }
                _livePttState.value = LivePttState.Disconnected
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            updateWifiStatus()
        }
    }

    init {
        messageNotifier.notificationsEnabled = _notificationsEnabled.value
        messageNotifier.soundEnabled = _soundEnabled.value
        messageNotifier.vibrationEnabled = _vibrationEnabled.value
        sosAlertNotifier.soundEnabled = _soundEnabled.value
        sosAlertNotifier.vibrationEnabled = _vibrationEnabled.value

        socketManager.setListener(this)
        voiceRecorderManager.setOnMaxDurationReachedListener {
            repositoryScope.launch {
                if (_pttState.value is PttState.Recording) {
                    stopAndSendVoiceRecording()
                }
            }
        }
        val restoredPending = serverPrefs.loadPendingSosQueue()
        if (restoredPending.isNotEmpty()) {
            val openOnly = restoredPending.filter { it.status != SosStatus.RESOLVED }
            pendingSosQueue.addAll(openOnly)
            if (openOnly.size != restoredPending.size) {
                serverPrefs.savePendingSosQueue(openOnly)
            }
            _sosAlerts.value = sortSosAlerts(openOnly)
        }
    }

    fun startNetworkMonitoring() {
        updateWifiStatus()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        try {
            connectivityManager.registerNetworkCallback(request, wifiCallback)
        } catch (_: Exception) {
        }
        discoverAndAutoConnect(forceScan = false, reason = "app_launch")
    }

    fun discoverAndAutoConnect(forceScan: Boolean = true, reason: String = "manual") {
        if (forceScan) {
            isManualDisconnect = false
        }
        if (isManualDisconnect && !forceScan) return
        if (!forceScan && socketManager.isConnected()) return

        val now = SystemClock.elapsedRealtime()
        if (!forceScan && (now - lastDiscoveryAtMs) < DISCOVERY_COOLDOWN_MS) {
            Log.d(TAG_DISCOVERY, "Skipping discovery ($reason): within cooldown")
            return
        }
        if (!forceScan && discoveryJob?.isActive == true) {
            return
        }

        discoveryJob?.cancel()
        lastDiscoveryAtMs = now
        discoveryJob = repositoryScope.launch {
            Log.i(TAG_DISCOVERY, "Starting auto-discovery reason=$reason force=$forceScan")
            _discoveryStatus.value = DiscoveryStatus.SEARCHING
            _errorBanner.value = null

            val found = serverDiscoveryManager.discoverServers(deviceId)
            if (isManualDisconnect) {
                _discoveryStatus.value = DiscoveryStatus.IDLE
                return@launch
            }

            if (found.size == 1) {
                val target = found.first()
                _discoveredServers.value = found
                _discoveryStatus.value = DiscoveryStatus.SERVER_FOUND
                connectToDiscoveredServer(target)
                return@launch
            }

            if (found.size > 1) {
                // Multiple servers found: show selection UI instead of connecting randomly
                _discoveredServers.value = found
                _discoveryStatus.value = DiscoveryStatus.SERVER_FOUND
                Log.i(TAG_DISCOVERY, "Multiple servers (${found.size}) found; awaiting user selection")
                return@launch
            }

            // Fallback: check previously saved address with /api/health before giving up
            val savedParsed = ServerPrefs.parseServerAddress(_savedServerAddress.value)
            if (savedParsed != null) {
                val hostOnly = savedParsed.displayAddress.substringBefore(':')
                val portOnly = savedParsed.displayAddress.substringAfter(':', "3000").toIntOrNull() ?: 3000
                val healthySaved = serverDiscoveryManager.validateServerHealth(hostOnly, portOnly, "Saved")
                if (healthySaved != null && !isManualDisconnect) {
                    _discoveredServers.value = listOf(healthySaved)
                    _discoveryStatus.value = DiscoveryStatus.SERVER_FOUND
                    connectToDiscoveredServer(healthySaved)
                    return@launch
                }
            }

            _discoveredServers.value = emptyList()
            _discoveryStatus.value = DiscoveryStatus.NO_SERVER_FOUND
            Log.w(TAG_DISCOVERY, "No Walkie Link server found on local network ($reason)")
        }
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        updateWifiStatus()
        messageNotifier.clearChannelNotifications(_activeChannelId.value)
        WalkieForegroundService.ensureStarted(appContext)
        if (isManualDisconnect) return

        val now = SystemClock.elapsedRealtime()
        if (!socketManager.isConnected()) {
            discoverAndAutoConnect(forceScan = false, reason = "app_foreground")
        } else if ((now - lastForegroundSyncMs) >= FOREGROUND_SYNC_COOLDOWN_MS) {
            lastForegroundSyncMs = now
            socketManager.emitChannelSync()
            socketManager.emitSosSync()
        }
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
        releaseTouchHoldOnBackground()
    }

    fun handleNotificationIntent(intent: Intent?) {
        val targetChannelId = intent?.getStringExtra(MessageNotifier.EXTRA_CHANNEL_ID)?.trim().orEmpty()
        if (targetChannelId.isNotBlank()) {
            messageNotifier.clearChannelNotifications(targetChannelId)
            if (socketManager.isConnected()) {
                selectOrJoinChannel(targetChannelId)
            } else {
                switchActiveChannelLocally(targetChannelId)
            }
        }
    }

    fun releaseTouchHoldOnBackground() {
        if (isHoldingLivePtt) {
            Log.i(TAG_PTT, "UI moved to background while holding PTT; releasing local mic hold cleanly")
            releaseLivePtt()
        }
        cancelVoiceRecording()
    }

    fun connectToDiscoveredServer(server: DiscoveredServer) {
        isManualDisconnect = false
        lastReconnectRediscoveryAttempt = 0
        WalkieForegroundService.ensureStarted(appContext)
        _errorBanner.value = null
        _connectedServerName.value = server.serverName
        _discoveryStatus.value = DiscoveryStatus.SERVER_FOUND
        activeServerUrl = server.httpUrl
        serverPrefs.saveLastServerAddress(server.displayAddress)
        _savedServerAddress.value = server.displayAddress

        if (socketManager.isConnectedTo(server.httpUrl)) {
            Log.d(TAG_DISCOVERY, "Already connected to discovered ${server.displayAddress}")
            return
        }
        if (_isLoggedOut.value) {
            Log.d(TAG_DISCOVERY, "Recorded server ${server.displayAddress} while signed out; awaiting login.")
            return
        }
        socketManager.connect(
            serverUrl = server.httpUrl,
            deviceId = deviceId,
            channelId = _activeChannelId.value,
            authToken = serverPrefs.getAuthToken(),
            deviceSecret = deviceSecret
        )
    }

    fun connect(rawAddress: String) {
        val parsed = ServerPrefs.parseServerAddress(rawAddress)
        if (parsed == null) {
            _errorBanner.value = "Enter a valid server IP and port, e.g. 192.168.1.42:3000."
            return
        }

        isManualDisconnect = false
        lastReconnectRediscoveryAttempt = 0
        WalkieForegroundService.ensureStarted(appContext)
        discoveryJob?.cancel()
        _errorBanner.value = null
        _connectedServerName.value = ""
        activeServerUrl = parsed.httpUrl
        serverPrefs.saveLastServerAddress(parsed.displayAddress)
        _savedServerAddress.value = parsed.displayAddress
        socketManager.connect(
            serverUrl = parsed.httpUrl,
            deviceId = deviceId,
            channelId = _activeChannelId.value,
            authToken = serverPrefs.getAuthToken(),
            deviceSecret = deviceSecret
        )
    }

    fun disconnect() {
        isManualDisconnect = true
        discoveryJob?.cancel()
        releaseLivePtt()
        cancelVoiceRecording()
        voicePlayerManager.stop()
        sosAlertNotifier.stopEmergencyFeedback()
        _errorBanner.value = null
        _discoveryStatus.value = DiscoveryStatus.IDLE
        socketManager.disconnect()
    }

    fun sendMessage(rawText: String, channelId: String = _activeChannelId.value) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            _errorBanner.value = "Type a message before sending."
            return
        }
        if (trimmed.length > MAX_MESSAGE_LENGTH) {
            _errorBanner.value = "Message cannot exceed $MAX_MESSAGE_LENGTH characters."
            return
        }
        if (!socketManager.isConnected()) {
            _errorBanner.value = "Offline. Connect to the relay server before sending."
            return
        }

        val targetChannelId = channelId.ifBlank { _activeChannelId.value }
        _errorBanner.value = null
        _isSending.value = true
        val clientMessageId = UUID.randomUUID().toString()

        socketManager.sendChatMessage(
            clientMessageId = clientMessageId,
            deviceId = deviceId,
            channelId = targetChannelId,
            text = trimmed
        ) { ok, error ->
            _isSending.value = false
            if (!ok && error != null) {
                _errorBanner.value = error
            }
        }
    }

    fun clearChannelUnread(channelId: String) {
        _unreadCountsByChannel.update { map -> map - channelId }
        messageNotifier.clearChannelNotifications(channelId)
    }

    fun updateActiveChatViewport(
        viewingMessagesAtBottom: Boolean,
        viewingGroupChannelAtBottom: String?
    ) {
        isViewingMessagesAtBottom = viewingMessagesAtBottom
        viewingGroupAtBottomChannelId = viewingGroupChannelAtBottom
        if (viewingMessagesAtBottom) {
            clearChannelUnread("general")
        }
        if (!viewingGroupChannelAtBottom.isNullOrBlank()) {
            clearChannelUnread(viewingGroupChannelAtBottom)
        }
    }

    private fun isChannelViewedAtBottom(channelId: String): Boolean {
        if (!isAppInForeground) return false
        return if (channelId == "general") {
            isViewingMessagesAtBottom
        } else {
            viewingGroupAtBottomChannelId == channelId
        }
    }

    fun applyAppearance(
        radioPreset: RadioBodyPreset,
        customColorArgb: Int,
        chatTheme: ChatThemePreset
    ) {
        _radioBodyPreset.value = radioPreset
        _radioCustomColorArgb.value = customColorArgb
        _chatThemePreset.value = chatTheme
        serverPrefs.saveRadioBodyPresetId(radioPreset.id)
        serverPrefs.saveRadioCustomColorArgb(customColorArgb)
        serverPrefs.saveChatThemePresetId(chatTheme.id)
    }

    fun markSosAckRead(alertId: String) {
        val alert = _sosAlerts.value.firstOrNull { it.alertId == alertId }
        val targetReadAt = maxOf(alert?.latestAckAt ?: 0L, System.currentTimeMillis())
        _readSosAckMap.update { current ->
            val prev = current[alertId] ?: 0L
            if (targetReadAt > prev) {
                val updated = current + (alertId to targetReadAt)
                serverPrefs.saveReadSosAckMap(updated)
                updated
            } else {
                current
            }
        }
        socketManager.emitSosAckRead(alertId, deviceId, targetReadAt)
    }

    fun toggleOutputMute() {
        val next = !_isOutputMuted.value
        _isOutputMuted.value = next
        webRtcManager.setRemoteAudioMuted(next)
    }

    fun toggleSpeakerphone() {
        val next = !_isSpeakerphoneEnabled.value
        _isSpeakerphoneEnabled.value = next
        webRtcManager.setSpeakerphoneEnabled(next)
    }

    fun toggleRadioPower() {
        val nextOff = !_isRadioStandbyOff.value
        _isRadioStandbyOff.value = nextOff
        if (nextOff) {
            if (isHoldingLivePtt) {
                releaseLivePtt()
            }
        } else if (!socketManager.isConnected()) {
            discoverAndAutoConnect(forceScan = true, reason = "radio_power_on")
        }
    }

    fun adjustVoiceVolume(stepDirection: Int) {
        try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val dir = if (stepDirection >= 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            am.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, dir, 0)
            _voiceVolumePercent.value = readVoiceCallVolumePercent()
        } catch (_: Exception) {
        }
    }

    private fun readVoiceCallVolumePercent(): Int {
        return try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 70
            val max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL).coerceIn(0, max)
            ((cur * 100f) / max.toFloat()).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            70
        }
    }

    // -------------------------------------------------------------------------
    // Phase 5: Channel Selection, Creation & Membership Management
    // -------------------------------------------------------------------------

    fun refreshChannels() {
        socketManager.emitChannelSync()
    }

    fun selectOrJoinChannel(channelId: String, requestOnly: Boolean = false) {
        if (channelId.isBlank()) return
        if (!socketManager.isConnected()) {
            // Allow switching between locally cached joined channels when disconnected
            val target = _channels.value.firstOrNull { it.channelId == channelId }
            if (target != null && (target.isMember || channelId == "general")) {
                switchActiveChannelLocally(channelId)
            } else {
                _errorBanner.value = "Offline. Connect to the server to join new channels."
            }
            return
        }

        socketManager.emitChannelJoin(deviceId, channelId, requestOnly) { ok, _, err ->
            if (ok) {
                switchActiveChannelLocally(channelId)
                _photoStatusNotice.value = null
            } else if (!err.isNullOrBlank()) {
                _photoStatusNotice.value = err
            }
        }
    }

    fun getOrderedRadioChannelTargets(): List<RadioChannelTarget> {
        return RadioChannelTarget.buildOrderedList(
            channels = _channels.value,
            knownDevices = _knownDevices.value,
            selfDeviceId = deviceId,
            selfUserId = _userProfile.value?.userId
        )
    }

    fun selectRadioChannelTarget(target: RadioChannelTarget) {
        if (isHoldingLivePtt) {
            releaseLivePtt()
        }
        when (target) {
            is RadioChannelTarget.Department -> {
                _selectedPrivatePeerDeviceId.value = null
                _radioMode.value = RadioBroadcastMode.DEPARTMENT
                selectOrJoinChannel(target.channel.channelId)
            }
            is RadioChannelTarget.Individual -> {
                if (!target.peer.online) {
                    _errorBanner.value = "${target.peer.displayTitle} is offline."
                    return
                }
                _radioMode.value = RadioBroadcastMode.DEPARTMENT
                _selectedPrivatePeerDeviceId.value = target.peer.deviceId
                currentFloorSpeakerDeviceId = null
                if (!isAllCallFloorActive) {
                    _livePttState.value = if (socketManager.isConnected()) {
                        LivePttState.Ready
                    } else {
                        LivePttState.Disconnected
                    }
                }
            }
        }
    }

    fun cycleRadioChannel(delta: Int) {
        val targets = getOrderedRadioChannelTargets()
        if (targets.isEmpty()) return

        val privatePeer = _selectedPrivatePeerDeviceId.value
        val currentIdx = if (privatePeer != null) {
            targets.indexOfFirst { it is RadioChannelTarget.Individual && it.peer.deviceId == privatePeer }
        } else {
            targets.indexOfFirst { it is RadioChannelTarget.Department && it.channel.channelId == _activeChannelId.value }
        }.coerceAtLeast(0)

        val nextIdx = (currentIdx + delta).mod(targets.size)
        selectRadioChannelTarget(targets[nextIdx])
    }

    fun createChannel(
        channelName: String,
        description: String,
        channelType: ChannelType,
        memberDeviceIds: List<String>,
        onComplete: (Boolean, String?) -> Unit
    ) {
        socketManager.emitChannelCreate(
            deviceId = deviceId,
            channelName = channelName.trim(),
            description = description.trim(),
            channelType = channelType.name,
            memberDeviceIds = memberDeviceIds
        ) { ok, channelJson, err ->
            if (ok && channelJson != null) {
                val createdId = channelJson.optString("channelId", "")
                if (createdId.isNotBlank()) {
                    switchActiveChannelLocally(createdId)
                }
            } else if (!ok && !err.isNullOrBlank()) {
                _errorBanner.value = err
            }
            onComplete(ok, err)
        }
    }

    fun renameOrUpdateChannel(
        channelId: String,
        newName: String? = null,
        newDescription: String? = null,
        archive: Boolean = false,
        onComplete: (Boolean, String?) -> Unit
    ) {
        socketManager.emitChannelUpdate(
            deviceId = deviceId,
            channelId = channelId,
            channelName = newName?.trim(),
            description = newDescription?.trim(),
            status = if (archive) "ARCHIVED" else null
        ) { ok, err ->
            if (!ok && !err.isNullOrBlank()) {
                _errorBanner.value = err
            } else if (ok && archive && _activeChannelId.value == channelId) {
                switchActiveChannelLocally("general")
            }
            onComplete(ok, err)
        }
    }

    fun leaveChannel(channelId: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) {
        socketManager.emitChannelLeave(deviceId, channelId) { ok, err ->
            if (ok) {
                synchronized(channelMessagesLock) {
                    messagesByChannel.remove(channelId)
                }
                if (_activeChannelId.value == channelId) {
                    switchActiveChannelLocally("general")
                }
            } else if (!err.isNullOrBlank()) {
                _errorBanner.value = err
            }
            onComplete(ok, err)
        }
    }

    fun manageChannelMember(
        channelId: String,
        action: String,
        targetDeviceId: String,
        role: String = "MEMBER",
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        socketManager.emitChannelMembers(
            deviceId = deviceId,
            channelId = channelId,
            action = action,
            targetDeviceId = targetDeviceId.trim(),
            role = role
        ) { ok, err ->
            if (!ok && !err.isNullOrBlank()) {
                _errorBanner.value = err
            }
            onComplete(ok, err)
        }
    }

    private fun switchActiveChannelLocally(nextChannelId: String) {
        val prev = _activeChannelId.value
        if (prev != nextChannelId) {
            releaseLivePtt()
            cancelVoiceRecording()
            voicePlayerManager.stop()
        }
        _activeChannelId.value = nextChannelId
        serverPrefs.saveLastSelectedChannelId(nextChannelId)
        socketManager.setActiveChannelId(nextChannelId)
        _messages.value = synchronized(channelMessagesLock) {
            messagesByChannel[nextChannelId] ?: emptyList()
        }
        val activeLockSpeaker = _channels.value
            .firstOrNull { it.channelId == nextChannelId }
            ?.activeSpeakerDeviceId
            ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
        currentFloorSpeakerDeviceId = activeLockSpeaker
        if (!isHoldingLivePtt) {
            _livePttState.value = when {
                !socketManager.isConnected() -> LivePttState.Disconnected
                activeLockSpeaker != null && activeLockSpeaker != deviceId ->
                    LivePttState.Listening(speakerDeviceId = activeLockSpeaker, iceState = "connecting")
                else -> LivePttState.Ready
            }
        }
        Log.i(
            TAG_PTT,
            "Switched channel=$nextChannelId activeSpeaker=${activeLockSpeaker ?: "none"} livePttState=${_livePttState.value}"
        )
    }

    // -------------------------------------------------------------------------
    // Phase 4 Addendum: Offline Photo Sharing (Chat & SOS Attachments)
    // -------------------------------------------------------------------------

    fun sendChatPhoto(
        sourceUri: Uri,
        rawCaption: String,
        channelId: String = _activeChannelId.value
    ) {
        val caption = rawCaption.trim().take(300)
        val clientMessageId = UUID.randomUUID().toString()
        val localId = "local_$clientMessageId"
        val targetChannelId = channelId.ifBlank { _activeChannelId.value }

        Log.i(TAG_PHOTO, "sendChatPhoto start channel=$targetChannelId clientMessageId=$clientMessageId uri=$sourceUri")

        val placeholder = ChatMessage(
            id = localId,
            clientMessageId = clientMessageId,
            senderId = deviceId,
            deviceId = deviceId,
            senderName = _userProfile.value?.fullName,
            senderEmployeeId = _userProfile.value?.employeeId,
            channelId = targetChannelId,
            type = "photo",
            text = caption,
            timestamp = System.currentTimeMillis(),
            isFromMe = true,
            photoTransferState = PhotoTransferState.UPLOADING,
            uploadProgress = 0,
            sourceUriString = sourceUri.toString()
        )
        upsertChannelMessage(targetChannelId, placeholder)

        repositoryScope.launch {
            val prepResult = photoProcessor.preparePhotoForUpload(sourceUri)
            if (prepResult.isFailure) {
                val errMsg = prepResult.exceptionOrNull()?.message ?: "Unable to process selected image."
                Log.w(TAG_PHOTO, "preparePhotoForUpload failed clientMessageId=$clientMessageId: $errMsg")
                _errorBanner.value = errMsg
                removeChannelMessageById(targetChannelId, localId)
                return@launch
            }

            val prepared = prepResult.getOrThrow()
            preparedPhotoOutbox[clientMessageId] = prepared
            Log.i(
                TAG_PHOTO,
                "Prepared photo clientMessageId=$clientMessageId mime=${prepared.mimeType} size=${prepared.sizeBytes}"
            )

            updatePhotoBubble(targetChannelId, localId, clientMessageId, deviceId) {
                it.copy(
                    localImagePath = prepared.imageFile.absolutePath,
                    localThumbnailPath = prepared.thumbnailFile.absolutePath,
                    imageSizeBytes = prepared.sizeBytes,
                    mimeType = prepared.mimeType
                )
            }

            performChatPhotoUpload(targetChannelId, localId, clientMessageId, prepared, caption)
        }
    }

    fun retryPhotoUpload(message: ChatMessage) {
        if (message.type != "photo") return
        val prepared = preparedPhotoOutbox[message.clientMessageId]
        if (prepared == null) {
            val uriStr = message.sourceUriString
            if (uriStr != null) {
                removeChannelMessageById(message.channelId, message.id)
                switchActiveChannelLocally(message.channelId)
                sendChatPhoto(Uri.parse(uriStr), message.text)
            } else {
                _errorBanner.value = "Original local photo is no longer available to retry."
            }
            return
        }

        updatePhotoBubble(message.channelId, message.id) {
            it.copy(photoTransferState = PhotoTransferState.UPLOADING, uploadProgress = 0)
        }
        repositoryScope.launch {
            performChatPhotoUpload(message.channelId, message.id, message.clientMessageId, prepared, message.text)
        }
    }

    fun retryPhotoDownload(message: ChatMessage) {
        if (message.type != "photo") return
        downloadChatPhotoAssets(
            messageId = message.id,
            imageUrl = message.imageUrl,
            thumbnailUrl = message.thumbnailUrl,
            channelId = message.channelId
        )
    }

    fun ensureFullPhotoDownloaded(message: ChatMessage, onReady: (String?) -> Unit) {
        val existingFull = message.localImagePath
        if (existingFull != null && File(existingFull).exists()) {
            onReady(existingFull)
            return
        }
        val imageUrl = message.imageUrl
        val baseUrl = currentServerHttpUrl()
        if (imageUrl.isNullOrBlank() || baseUrl.isBlank()) {
            onReady(message.localThumbnailPath)
            return
        }

        val fullUrl = resolveServerUrl(baseUrl, imageUrl)
        val targetFile = File(photoCacheDir, "${message.id}_full")
        repositoryScope.launch {
            val res = photoHttpClient.downloadPhoto(
                fullUrl,
                targetFile,
                deviceId = deviceId,
                authToken = serverPrefs.getAuthToken()
            )
            res.onSuccess { file ->
                updatePhotoBubble(message.channelId, message.id) {
                    it.copy(
                        localImagePath = file.absolutePath,
                        photoTransferState = PhotoTransferState.READY
                    )
                }
                onReady(file.absolutePath)
            }.onFailure {
                onReady(message.localThumbnailPath)
            }
        }
    }

    fun savePhotoToGallery(filePath: String?, mimeType: String?) {
        if (filePath.isNullOrBlank()) {
            _errorBanner.value = "Photo is not downloaded yet."
            return
        }
        repositoryScope.launch {
            val res = photoProcessor.savePhotoToGallery(
                localFile = File(filePath),
                mimeType = mimeType ?: "image/jpeg"
            )
            res.onSuccess { msg ->
                _photoStatusNotice.value = msg
            }.onFailure { err ->
                _errorBanner.value = err.message ?: "Failed to save image to gallery."
            }
        }
    }

    fun clearPhotoStatusNotice() {
        _photoStatusNotice.value = null
    }

    private suspend fun performChatPhotoUpload(
        channelId: String,
        bubbleId: String,
        clientMessageId: String,
        prepared: PreparedPhoto,
        caption: String
    ) {
        val baseUrl = currentServerHttpUrl()
        if (baseUrl.isBlank() || !socketManager.isConnected()) {
            updatePhotoBubble(channelId, bubbleId) {
                it.copy(photoTransferState = PhotoTransferState.UPLOAD_FAILED, uploadProgress = 0)
            }
            _errorBanner.value = "Offline. Connect to the relay server and tap Retry on the photo."
            return
        }

        val result = photoHttpClient.uploadPhoto(
            baseServerUrl = baseUrl,
            prepared = prepared,
            clientMessageId = clientMessageId,
            deviceId = deviceId,
            channelId = channelId,
            caption = caption,
            purpose = "chat",
            authToken = serverPrefs.getAuthToken()
        ) { pct ->
            updatePhotoBubble(channelId, bubbleId, clientMessageId, deviceId) { msg ->
                if (msg.photoTransferState == PhotoTransferState.UPLOADING) {
                    msg.copy(uploadProgress = pct)
                } else {
                    msg
                }
            }
        }

        result.onSuccess { respJson ->
            val msgObj = respJson.optJSONObject("message")
            val serverId = msgObj?.optString("messageId", msgObj.optString("id", "")) ?: ""
            val imageUrl = msgObj?.optString("imageUrl", "") ?: ""
            val thumbUrl = msgObj?.optString("thumbnailUrl", imageUrl) ?: imageUrl
            Log.i(TAG_UPLOAD, "Upload HTTP success channel=$channelId serverId=$serverId clientMessageId=$clientMessageId")

            if (serverId.isNotBlank()) {
                val cachedFull = File(photoCacheDir, "${serverId}_full")
                val cachedThumb = File(photoCacheDir, "${serverId}_thumb")
                var fullCopied = cachedFull.exists() && cachedFull.length() > 0L
                var thumbCopied = cachedThumb.exists() && cachedThumb.length() > 0L
                try {
                    if (!fullCopied && prepared.imageFile.exists()) {
                        prepared.imageFile.copyTo(cachedFull, overwrite = true)
                        fullCopied = cachedFull.exists() && cachedFull.length() > 0L
                    }
                    if (!thumbCopied && prepared.thumbnailFile.exists()) {
                        prepared.thumbnailFile.copyTo(cachedThumb, overwrite = true)
                        thumbCopied = cachedThumb.exists() && cachedThumb.length() > 0L
                    }
                } catch (ex: Exception) {
                    Log.w(TAG_PHOTO, "Cache copy failed for $serverId: ${ex.message}")
                }

                markMessageKeyIfNew(buildDedupKey(deviceId, clientMessageId, serverId))
                reconcilePhotoInChannel(channelId) { list ->
                    var merged = false
                    buildList {
                        for (item in list) {
                            val matchesBubble = item.id == bubbleId ||
                                item.id == serverId ||
                                (item.deviceId == deviceId && item.clientMessageId == clientMessageId)
                            if (!matchesBubble) {
                                add(item)
                            } else if (!merged) {
                                merged = true
                                add(
                                    item.copy(
                                        id = serverId,
                                        channelId = channelId,
                                        imageUrl = imageUrl.ifBlank { item.imageUrl },
                                        thumbnailUrl = thumbUrl.ifBlank { item.thumbnailUrl },
                                        localImagePath = if (fullCopied) cachedFull.absolutePath else item.localImagePath,
                                        localThumbnailPath = if (thumbCopied) cachedThumb.absolutePath else item.localThumbnailPath,
                                        photoTransferState = PhotoTransferState.READY,
                                        uploadProgress = 100
                                    )
                                )
                            }
                        }
                    }
                }

                if (fullCopied) {
                    prepared.imageFile.delete()
                }
                if (thumbCopied) {
                    prepared.thumbnailFile.delete()
                }
                if (fullCopied && thumbCopied) {
                    preparedPhotoOutbox.remove(clientMessageId)
                }
            }
        }.onFailure { err ->
            Log.e(TAG_UPLOAD, "Upload failed clientMessageId=$clientMessageId: ${err.message}", err)
            updatePhotoBubble(channelId, bubbleId, clientMessageId, deviceId) {
                it.copy(photoTransferState = PhotoTransferState.UPLOAD_FAILED, uploadProgress = 0)
            }
            _errorBanner.value = err.message ?: "Photo upload failed. Tap Retry."
        }
    }

    private fun downloadChatPhotoAssets(
        messageId: String,
        imageUrl: String?,
        thumbnailUrl: String?,
        channelId: String = "general"
    ) {
        val baseUrl = currentServerHttpUrl()
        if (baseUrl.isBlank() || imageUrl.isNullOrBlank()) {
            updatePhotoBubble(channelId, messageId) { it.copy(photoTransferState = PhotoTransferState.DOWNLOAD_FAILED) }
            return
        }

        updatePhotoBubble(channelId, messageId) { it.copy(photoTransferState = PhotoTransferState.DOWNLOADING) }

        repositoryScope.launch {
            val thumbTarget = File(photoCacheDir, "${messageId}_thumb")
            val thumbSourceUrl = resolveServerUrl(baseUrl, thumbnailUrl ?: imageUrl)
            val thumbRes = photoHttpClient.downloadPhoto(
                thumbSourceUrl,
                thumbTarget,
                deviceId = deviceId,
                authToken = serverPrefs.getAuthToken()
            )

            if (thumbRes.isFailure) {
                updatePhotoBubble(channelId, messageId) {
                    it.copy(photoTransferState = PhotoTransferState.DOWNLOAD_FAILED)
                }
                return@launch
            }

            updatePhotoBubble(channelId, messageId) {
                it.copy(
                    localThumbnailPath = thumbTarget.absolutePath,
                    photoTransferState = PhotoTransferState.READY
                )
            }

            // Pre-fetch full image in background so full-screen view & Save work immediately
            val fullTarget = File(photoCacheDir, "${messageId}_full")
            if (!fullTarget.exists()) {
                val fullRes = photoHttpClient.downloadPhoto(
                    resolveServerUrl(baseUrl, imageUrl),
                    fullTarget,
                    deviceId = deviceId,
                    authToken = serverPrefs.getAuthToken()
                )
                fullRes.onSuccess { fullFile ->
                    updatePhotoBubble(channelId, messageId) {
                        it.copy(localImagePath = fullFile.absolutePath)
                    }
                }
            }
        }
    }

    private fun updatePhotoBubble(
        channelId: String,
        messageId: String,
        clientMessageId: String = "",
        msgDeviceId: String = "",
        transform: (ChatMessage) -> ChatMessage
    ) {
        reconcilePhotoInChannel(channelId) { list ->
            list.map { msg ->
                val matches = msg.id == messageId || (
                    clientMessageId.isNotBlank() &&
                        msgDeviceId.isNotBlank() &&
                        msg.clientMessageId == clientMessageId &&
                        msg.deviceId == msgDeviceId
                    )
                if (matches) transform(msg) else msg
            }
        }
    }

    private fun upsertChannelMessage(channelId: String, message: ChatMessage) {
        synchronized(channelMessagesLock) {
            val current = messagesByChannel[channelId] ?: emptyList()
            val filtered = current.filterNot {
                it.id == message.id || (
                    message.clientMessageId.isNotBlank() &&
                        it.clientMessageId == message.clientMessageId &&
                        it.deviceId == message.deviceId
                    )
            }
            messagesByChannel[channelId] = filtered + message
            if (_activeChannelId.value == channelId) {
                _messages.value = messagesByChannel[channelId] ?: emptyList()
            }
            if (!message.isFromMe && !isChannelViewedAtBottom(channelId)) {
                _unreadCountsByChannel.update { map ->
                    map + (channelId to ((map[channelId] ?: 0) + 1))
                }
            }
            refreshChannelDerivedFlowsLocked()
        }
    }

    private fun removeChannelMessageById(channelId: String, messageId: String) {
        synchronized(channelMessagesLock) {
            val current = messagesByChannel[channelId] ?: return
            messagesByChannel[channelId] = current.filterNot { it.id == messageId }
            if (_activeChannelId.value == channelId) {
                _messages.value = messagesByChannel[channelId] ?: emptyList()
            }
            refreshChannelDerivedFlowsLocked()
        }
    }

    private inline fun reconcilePhotoInChannel(
        channelId: String,
        transform: (List<ChatMessage>) -> List<ChatMessage>
    ) {
        synchronized(channelMessagesLock) {
            val current = messagesByChannel[channelId] ?: emptyList()
            val next = transform(current)
            messagesByChannel[channelId] = next
            if (_activeChannelId.value == channelId) {
                _messages.value = next
            }
            refreshChannelDerivedFlowsLocked()
        }
    }

    private fun refreshChannelDerivedFlowsLocked() {
        _generalMessages.value = messagesByChannel["general"] ?: emptyList()
        _channelLastMessages.value = buildMap {
            for ((chId, list) in messagesByChannel) {
                val last = list.lastOrNull()
                if (last != null) {
                    put(chId, last)
                }
            }
        }
    }

    private fun isMemberOfChannelLocally(channelId: String): Boolean {
        if (channelId == "general") return true
        val ch = _channels.value.firstOrNull { it.channelId == channelId }
        return ch?.isMember == true
    }

    // SOS Photo Attachment Helpers
    fun addSosDraftPhoto(sourceUri: Uri) {
        if (_sosDraftAttachments.value.size >= 5) {
            _errorBanner.value = "Maximum 5 photos per SOS alert."
            return
        }

        val localId = "sosdraft_${UUID.randomUUID()}"
        _sosDraftAttachments.update {
            it + SosDraftAttachment(localId = localId, uploadState = DraftAttachmentUploadState.PREPARING)
        }

        repositoryScope.launch {
            val prepResult = photoProcessor.preparePhotoForUpload(sourceUri)
            if (prepResult.isFailure) {
                val errMsg = prepResult.exceptionOrNull()?.message ?: "Image invalid"
                _sosDraftAttachments.update { list ->
                    list.map { d ->
                        if (d.localId == localId) {
                            d.copy(uploadState = DraftAttachmentUploadState.FAILED, errorNote = errMsg)
                        } else d
                    }
                }
                return@launch
            }

            val prepared = prepResult.getOrThrow()
            _sosDraftAttachments.update { list ->
                list.map { d ->
                    if (d.localId == localId) {
                        d.copy(
                            localThumbPath = prepared.thumbnailFile.absolutePath,
                            uploadState = DraftAttachmentUploadState.UPLOADING,
                            mimeType = prepared.mimeType,
                            sizeBytes = prepared.sizeBytes
                        )
                    } else d
                }
            }

            val baseUrl = currentServerHttpUrl()
            if (baseUrl.isBlank() || !socketManager.isConnected()) {
                _sosDraftAttachments.update { list ->
                    list.map { d ->
                        if (d.localId == localId) {
                            d.copy(
                                uploadState = DraftAttachmentUploadState.FAILED,
                                errorNote = "Offline — photo not uploaded"
                            )
                        } else d
                    }
                }
                return@launch
            }

            val clientMsgId = "sosphoto_${UUID.randomUUID()}"
            val upRes = photoHttpClient.uploadPhoto(
                baseServerUrl = baseUrl,
                prepared = prepared,
                clientMessageId = clientMsgId,
                deviceId = deviceId,
                caption = "",
                purpose = "sos",
                authToken = serverPrefs.getAuthToken(),
                onProgress = {}
            )

            upRes.onSuccess { respJson ->
                val msgObj = respJson.optJSONObject("message")
                val photoId = msgObj?.optString("messageId", "") ?: ""
                val imageUrl = msgObj?.optString("imageUrl", "") ?: ""
                val thumbUrl = msgObj?.optString("thumbnailUrl", imageUrl) ?: imageUrl

                if (photoId.isNotBlank()) {
                    try {
                        prepared.imageFile.copyTo(File(photoCacheDir, "${photoId}_full"), overwrite = true)
                        prepared.thumbnailFile.copyTo(File(photoCacheDir, "${photoId}_thumb"), overwrite = true)
                    } catch (_: Exception) {
                    }
                }
                prepared.imageFile.delete()

                _sosDraftAttachments.update { list ->
                    list.map { d ->
                        if (d.localId == localId) {
                            d.copy(
                                uploadState = DraftAttachmentUploadState.UPLOADED,
                                photoId = photoId,
                                imageUrl = imageUrl,
                                thumbnailUrl = thumbUrl
                            )
                        } else d
                    }
                }
            }.onFailure { err ->
                prepared.imageFile.delete()
                _sosDraftAttachments.update { list ->
                    list.map { d ->
                        if (d.localId == localId) {
                            d.copy(
                                uploadState = DraftAttachmentUploadState.FAILED,
                                errorNote = err.message ?: "Photo upload failed"
                            )
                        } else d
                    }
                }
            }
        }
    }

    fun removeSosDraftPhoto(localId: String) {
        _sosDraftAttachments.update { list -> list.filterNot { it.localId == localId } }
    }

    fun clearSosDraftPhotos() {
        _sosDraftAttachments.value = emptyList()
    }

    private fun downloadSosAttachments(alert: SosAlert) {
        val baseUrl = currentServerHttpUrl()
        if (baseUrl.isBlank() || alert.attachments.isEmpty()) return

        for (att in alert.attachments) {
            if (att.uploadFailed || att.imageUrl.isBlank()) continue
            val thumbId = att.photoId.ifBlank { att.imageUrl.hashCode().toString() }
            val thumbTarget = File(photoCacheDir, "${thumbId}_thumb")
            val fullTarget = File(photoCacheDir, "${thumbId}_full")

            if (!thumbTarget.exists() || !fullTarget.exists()) {
                repositoryScope.launch {
                    if (!thumbTarget.exists()) {
                        photoHttpClient.downloadPhoto(
                            resolveServerUrl(baseUrl, att.thumbnailUrl.ifBlank { att.imageUrl }),
                            thumbTarget,
                            deviceId = deviceId,
                            authToken = serverPrefs.getAuthToken()
                        )
                    }
                    if (!fullTarget.exists()) {
                        photoHttpClient.downloadPhoto(
                            resolveServerUrl(baseUrl, att.imageUrl),
                            fullTarget,
                            deviceId = deviceId,
                            authToken = serverPrefs.getAuthToken()
                        )
                    }
                    // Refresh alert attachment local paths so UI updates immediately
                    _sosAlerts.update { list ->
                        list.map { existing ->
                            if (existing.alertId == alert.alertId) {
                                existing.copy(
                                    attachments = existing.attachments.map { item ->
                                        if (item.photoId == att.photoId) {
                                            item.copy(
                                                localPreviewPath = thumbTarget.takeIf { it.exists() }?.absolutePath,
                                                localImagePath = fullTarget.takeIf { it.exists() }?.absolutePath
                                            )
                                        } else item
                                    }
                                )
                            } else existing
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Phase 4: SOS Emergency Alert System
    // -------------------------------------------------------------------------

    fun triggerSosAlert(
        category: EmergencyCategory,
        zone: String,
        description: String,
        location: SosLocation,
        targetScope: SosTargetScope = SosTargetScope.ALL
    ) {
        val trimmedZone = zone.trim().take(120)
        val trimmedDesc = description.trim().take(500)
        serverPrefs.saveLastZone(trimmedZone)
        _savedZone.value = trimmedZone

        val currentChannelId = _activeChannelId.value
        val currentChannel = _channels.value.firstOrNull { it.channelId == currentChannelId }
        val sosChannelId = if (targetScope == SosTargetScope.CHANNEL) currentChannelId else "emergency"
        val sosChannelName = if (targetScope == SosTargetScope.CHANNEL) {
            currentChannel?.channelName ?: currentChannelId
        } else {
            "Factory-Wide"
        }

        // Snapshot attachments immediately without delaying SOS delivery
        val draftSnapshot = _sosDraftAttachments.value
        val sosAttachments = draftSnapshot.map { draft ->
            when (draft.uploadState) {
                DraftAttachmentUploadState.UPLOADED -> SosAttachment(
                    photoId = draft.photoId,
                    imageUrl = draft.imageUrl,
                    thumbnailUrl = draft.thumbnailUrl,
                    mimeType = draft.mimeType,
                    sizeBytes = draft.sizeBytes,
                    localPreviewPath = draft.localThumbPath,
                    uploadFailed = false
                )
                DraftAttachmentUploadState.FAILED -> SosAttachment(
                    photoId = draft.localId,
                    localPreviewPath = draft.localThumbPath,
                    uploadFailed = true,
                    statusNote = draft.errorNote.ifBlank { "Photo upload failed" }
                )
                DraftAttachmentUploadState.PREPARING,
                DraftAttachmentUploadState.UPLOADING -> SosAttachment(
                    photoId = draft.localId,
                    localPreviewPath = draft.localThumbPath,
                    uploadFailed = true,
                    statusNote = "Photo upload did not finish before SOS sent"
                )
            }
        }
        clearSosDraftPhotos()

        val alertId = "sos-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        val connected = socketManager.isConnected()

        val newAlert = SosAlert(
            alertId = alertId,
            senderDeviceId = deviceId,
            senderName = deviceId,
            channelId = sosChannelId,
            channelName = sosChannelName,
            targetScope = targetScope,
            category = category,
            description = trimmedDesc,
            zone = trimmedZone,
            location = location,
            status = SosStatus.ACTIVE,
            createdAt = now,
            attachments = sosAttachments,
            deliveryStatus = if (connected) {
                SosDeliveryStatus.SENDING
            } else {
                SosDeliveryStatus.QUEUED_OFFLINE
            }
        )

        upsertSosAlert(newAlert)

        if (!connected) {
            enqueuePendingSos(newAlert)
            _errorBanner.value =
                "Offline: SOS queued locally and will transmit automatically when connected."
            return
        }

        sendSosToServer(newAlert)
    }

    fun acknowledgeSosAlert(alertId: String) {
        sosAlertNotifier.stopEmergencyFeedback()
        sosAlertNotifier.cancelNotification(alertId)

        if (_incomingSosPopup.value?.alertId == alertId) {
            _incomingSosPopup.value = null
        }

        if (!socketManager.isConnected()) {
            _errorBanner.value = "Offline. Reconnect to send SOS acknowledgement."
            return
        }

        socketManager.emitSosAcknowledge(
            alertId = alertId,
            deviceId = deviceId,
            deviceName = deviceId
        ) { ok, alertJson, error ->
            if (ok && alertJson != null) {
                SosAlert.fromServerJson(alertJson)?.let {
                    upsertSosAlert(it)
                    // This unit triggered the acknowledgement itself, so mark own ack read
                    markSosAckRead(it.alertId)
                }
            } else if (!ok && error != null) {
                _errorBanner.value = error
            }
        }
    }

    fun resolveSosAlert(alertId: String, resolutionNote: String) {
        sosAlertNotifier.stopEmergencyFeedback()
        sosAlertNotifier.cancelNotification(alertId)

        if (_incomingSosPopup.value?.alertId == alertId) {
            _incomingSosPopup.value = null
        }

        if (!socketManager.isConnected()) {
            _errorBanner.value = "Offline. Reconnect to resolve SOS alert."
            return
        }

        socketManager.emitSosResolve(
            alertId = alertId,
            deviceId = deviceId,
            resolverName = deviceId,
            resolutionNote = resolutionNote.trim().take(300)
        ) { ok, alertJson, error ->
            if (ok && alertJson != null) {
                val resolved = SosAlert.fromServerJson(alertJson)
                if (resolved != null) {
                    upsertSosAlert(resolved)
                }
                _photoStatusNotice.value = "SOS emergency resolved and cleared from active alerts."
            } else if (!ok && error != null) {
                _errorBanner.value = error
            }
        }
    }

    fun dismissIncomingSosPopup() {
        sosAlertNotifier.stopEmergencyFeedback()
        _incomingSosPopup.value = null
    }

    fun syncSosAlerts() {
        socketManager.emitSosSync()
    }

    private fun sendSosToServer(alert: SosAlert) {
        socketManager.emitSosCreate(alert.toCreatePayloadJson()) { ok, _, serverAlertJson, error ->
            if (ok) {
                removeFromPendingSos(alert.alertId)
                val synced = serverAlertJson?.let { SosAlert.fromServerJson(it) }
                    ?: alert.copy(deliveryStatus = SosDeliveryStatus.SYNCED_ON_SERVER)
                upsertSosAlert(synced)
            } else {
                val queued = alert.copy(deliveryStatus = SosDeliveryStatus.QUEUED_OFFLINE)
                enqueuePendingSos(queued)
                upsertSosAlert(queued)
                if (error != null) {
                    _errorBanner.value = "SOS queued ($error)"
                }
            }
        }
    }

    private fun flushPendingSosQueue() {
        val snapshot = synchronized(pendingSosQueue) { pendingSosQueue.toList() }
        if (snapshot.isEmpty() || !socketManager.isConnected()) return
        Log.i(TAG_SOS, "Flushing ${snapshot.size} queued offline SOS alert(s)")
        for (pending in snapshot) {
            sendSosToServer(pending.copy(deliveryStatus = SosDeliveryStatus.SENDING))
        }
    }

    private fun enqueuePendingSos(alert: SosAlert) {
        synchronized(pendingSosQueue) {
            pendingSosQueue.removeAll { it.alertId == alert.alertId }
            pendingSosQueue.add(alert)
            serverPrefs.savePendingSosQueue(pendingSosQueue)
        }
    }

    private fun removeFromPendingSos(alertId: String) {
        synchronized(pendingSosQueue) {
            val changed = pendingSosQueue.removeAll { it.alertId == alertId }
            if (changed) {
                serverPrefs.savePendingSosQueue(pendingSosQueue)
            }
        }
    }

    private fun upsertSosAlert(alert: SosAlert) {
        if (alert.status == SosStatus.RESOLVED) {
            removeFromPendingSos(alert.alertId)
            synchronized(notifiedSosAlertIds) {
                notifiedSosAlertIds.add(alert.alertId)
            }
            sosAlertNotifier.cancelNotification(alert.alertId)
            _sosAlerts.update { existing -> existing.filterNot { it.alertId == alert.alertId } }
            _resolvedSosAlerts.update { existing ->
                val filtered = existing.filterNot { it.alertId == alert.alertId }
                (filtered + alert).sortedByDescending { it.resolvedAt ?: it.createdAt }
            }
            if (_incomingSosPopup.value?.alertId == alert.alertId) {
                _incomingSosPopup.value = null
            }
            if (_sosAlerts.value.none { it.status == SosStatus.ACTIVE && it.senderDeviceId != deviceId && !it.hasAcknowledged(deviceId) }) {
                sosAlertNotifier.stopEmergencyFeedback()
            }
            return
        }

        val enrichedAttachments = alert.attachments.map { att ->
            if (att.uploadFailed || att.photoId.isBlank()) att
            else {
                val thumbFile = File(photoCacheDir, "${att.photoId}_thumb")
                val fullFile = File(photoCacheDir, "${att.photoId}_full")
                att.copy(
                    localPreviewPath = att.localPreviewPath ?: thumbFile.takeIf { it.exists() }?.absolutePath,
                    localImagePath = att.localImagePath ?: fullFile.takeIf { it.exists() }?.absolutePath
                )
            }
        }
        val enrichedAlert = alert.copy(attachments = enrichedAttachments)

        _sosAlerts.update { existing ->
            val filtered = existing.filterNot { it.alertId == enrichedAlert.alertId }
            sortSosAlerts(filtered + enrichedAlert)
        }
        val currentPopup = _incomingSosPopup.value
        if (currentPopup != null && currentPopup.alertId == enrichedAlert.alertId) {
            _incomingSosPopup.value = enrichedAlert
        }
        if (enrichedAlert.attachments.any { !it.uploadFailed && it.imageUrl.isNotBlank() }) {
            downloadSosAttachments(enrichedAlert)
        }
    }

    private fun sortSosAlerts(list: List<SosAlert>): List<SosAlert> {
        return list.sortedWith(
            compareBy<SosAlert>(
                {
                    when (it.status) {
                        SosStatus.ACTIVE -> 0
                        SosStatus.ACKNOWLEDGED -> 1
                        SosStatus.RESOLVED -> 2
                    }
                },
                { -it.createdAt }
            )
        )
    }

    private fun notifyIfNewIncomingActiveAlert(alert: SosAlert) {
        if (alert.senderDeviceId == deviceId) return
        if (alert.status != SosStatus.ACTIVE) return
        if (alert.hasAcknowledged(deviceId)) return

        val shouldNotify = synchronized(notifiedSosAlertIds) {
            notifiedSosAlertIds.add(alert.alertId)
        }
        if (shouldNotify) {
            sosAlertNotifier.triggerIncomingSosAlert(alert)
            _incomingSosPopup.value = alert
        }
    }

    // -------------------------------------------------------------------------
    // Phase 3: Real-Time Live PTT (WebRTC + Half-Duplex Floor Control)
    // -------------------------------------------------------------------------

    fun startLivePttRequest(forceDepartment: Boolean = false) {
        Log.i(TAG_PTT, "startLivePttRequest device=$deviceId forceDept=$forceDepartment mode=${_radioMode.value} state=${_livePttState.value}")
        if (!socketManager.isConnected()) {
            _livePttState.value = LivePttState.Disconnected
            _errorBanner.value = "Offline. Connect to the relay server before talking."
            return
        }

        if (_pttState.value !is PttState.Idle) {
            Log.w(TAG_PTT, "Blocked Live PTT because Phase 2 clip state=${_pttState.value}")
            _errorBanner.value = "Finish or cancel the recorded voice clip first."
            return
        }

        voicePlayerManager.stop()
        _errorBanner.value = null

        val useAllCall = !forceDepartment && _radioMode.value == RadioBroadcastMode.ALL_CALL
        if (useAllCall && _userProfile.value?.canTransmitAllCall != true) {
            _radioMode.value = RadioBroadcastMode.DEPARTMENT
            _errorBanner.value = "All-Call permission required (Super Admin or authorized Emergency Admin)."
            return
        }

        val selectedPrivateDevId = if (!forceDepartment && !useAllCall) _selectedPrivatePeerDeviceId.value else null
        var privateTargetDeviceId: String? = null
        var targetChannel = if (useAllCall) ALL_CALL_CHANNEL_ID else _activeChannelId.value

        if (selectedPrivateDevId != null) {
            val peer = _knownDevices.value.firstOrNull { it.deviceId == selectedPrivateDevId }
            if (peer == null || !peer.online) {
                _selectedPrivatePeerDeviceId.value = null
                _errorBanner.value = "${peer?.displayTitle ?: "Selected user"} is offline."
                return
            }
            if (_userProfile.value?.isVerified != true) {
                _errorBanner.value = "Verified Employee ID required for Private PTT."
                return
            }
            privateTargetDeviceId = selectedPrivateDevId
            targetChannel = buildPrivateChannelId(deviceId, selectedPrivateDevId)
        }

        val activeSpeaker = currentFloorSpeakerDeviceId
            ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }

        Log.i(
            TAG_PTT,
            "startLivePttRequest requester=$deviceId target=$targetChannel privateTarget=${privateTargetDeviceId ?: "-"} activeSpeaker=${activeSpeaker ?: "none"} allCallActive=$isAllCallFloorActive"
        )

        if (!useAllCall && isAllCallFloorActive && activeSpeaker != null && activeSpeaker != deviceId) {
            _livePttState.value = LivePttState.Busy(
                speakerDeviceId = activeSpeaker,
                isAllCall = true,
                message = "Plant-Wide All-Call active by $activeSpeaker."
            )
            return
        }

        if (activeSpeaker != null && activeSpeaker != deviceId && !useAllCall && privateTargetDeviceId == null) {
            Log.w(TAG_PTT, "Channel busy locally: channel=$targetChannel activeSpeaker=$activeSpeaker")
            _livePttState.value = LivePttState.Busy(
                speakerDeviceId = activeSpeaker,
                message = "$activeSpeaker is currently speaking."
            )
            return
        }

        if (useAllCall && isAllCallFloorActive && activeSpeaker != null && activeSpeaker != deviceId) {
            _livePttState.value = LivePttState.Busy(
                speakerDeviceId = activeSpeaker,
                isAllCall = true,
                message = "$activeSpeaker is already broadcasting All-Call."
            )
            return
        }

        activeLiveChannelId = targetChannel
        isHoldingLivePtt = true
        _livePttState.value = LivePttState.Requesting
        val sent = socketManager.emitPttRequest(deviceId, targetChannel, targetDeviceId = privateTargetDeviceId)
        if (!sent) {
            isHoldingLivePtt = false
            _livePttState.value = LivePttState.Disconnected
            _errorBanner.value = "Unable to request floor. Connection lost."
        }
    }

    fun releaseLivePtt() {
        val wasHoldingOrTransmitting = isHoldingLivePtt ||
            _livePttState.value is LivePttState.Requesting ||
            _livePttState.value is LivePttState.Transmitting ||
            _livePttState.value is LivePttState.ConnectionFailed

        Log.i(TAG_PTT, "releaseLivePtt device=$deviceId channel=$activeLiveChannelId active=$wasHoldingOrTransmitting")
        isHoldingLivePtt = false
        _audioLevel.value = 0f
        liveTimerJob?.cancel()
        liveTimerJob = null
        statsPollingJob?.cancel()
        statsPollingJob = null

        if (wasHoldingOrTransmitting) {
            webRtcManager.stopAllSessions()
            socketManager.emitPttRelease(deviceId, activeLiveChannelId)
            if (currentFloorSpeakerDeviceId == deviceId) {
                currentFloorSpeakerDeviceId = null
            }
            _livePttState.value = if (!socketManager.isConnected()) {
                LivePttState.Disconnected
            } else {
                val otherSpeaker = currentFloorSpeakerDeviceId
                if (otherSpeaker != null && otherSpeaker != deviceId) {
                    LivePttState.Listening(speakerDeviceId = otherSpeaker)
                } else {
                    LivePttState.Ready
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Phase 2: Recorded Voice Clip Fallback (Preserved & Mutually Exclusive)
    // -------------------------------------------------------------------------

    fun startVoiceRecording() {
        if (!socketManager.isConnected()) {
            _errorBanner.value = "Offline. Connect to the relay server before recording."
            return
        }
        if (isHoldingLivePtt ||
            _livePttState.value is LivePttState.Requesting ||
            _livePttState.value is LivePttState.Transmitting ||
            _livePttState.value is LivePttState.Listening
        ) {
            _errorBanner.value = "Live PTT is active. Wait until the channel is idle."
            return
        }
        if (_pttState.value !is PttState.Idle) {
            return
        }

        voicePlayerManager.stop()
        _errorBanner.value = null

        val result = voiceRecorderManager.startRecording()
        if (result.isFailure) {
            _errorBanner.value = result.exceptionOrNull()?.message
                ?: "Unable to start microphone recording."
            return
        }

        _pttState.value = PttState.Recording(elapsedMs = 0L)
        recordingTimerJob?.cancel()
        recordingTimerJob = repositoryScope.launch {
            while (isActive && _pttState.value is PttState.Recording) {
                _pttState.value = PttState.Recording(voiceRecorderManager.getCurrentElapsedMs())
                _audioLevel.value = voiceRecorderManager.getNormalizedAmplitude()
                delay(75)
            }
        }
    }

    fun stopAndSendVoiceRecording(channelId: String = _activeChannelId.value) {
        if (_pttState.value !is PttState.Recording) return
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        _audioLevel.value = 0f

        when (val result = voiceRecorderManager.stopRecording()) {
            StopRecordingResult.TooShort -> {
                _pttState.value = PttState.Idle
                _errorBanner.value = "Hold CLIP slightly longer to send a recorded message."
            }

            is StopRecordingResult.Failed -> {
                _pttState.value = PttState.Idle
                _errorBanner.value = result.error
            }

            is StopRecordingResult.Success -> {
                val baseUrl = currentServerHttpUrl()
                if (baseUrl.isBlank() || !socketManager.isConnected()) {
                    result.file.delete()
                    _pttState.value = PttState.Idle
                    _errorBanner.value = "Connection lost before upload. Reconnect and try again."
                    return
                }

                uploadRecordedClip(baseUrl, result.file, result.durationMs, channelId)
            }
        }
    }

    fun cancelVoiceRecording() {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        _audioLevel.value = 0f
        voiceRecorderManager.cancelRecording()
        if (_pttState.value is PttState.Recording) {
            _pttState.value = PttState.Idle
        }
    }

    fun toggleVoicePlayback(message: ChatMessage) {
        if (message.type != "voice") return

        if (isHoldingLivePtt ||
            _livePttState.value is LivePttState.Transmitting ||
            _livePttState.value is LivePttState.Listening
        ) {
            _errorBanner.value = "Live PTT is active. Pause live channel before playing clips."
            return
        }

        if (message.downloadState == VoiceDownloadState.DOWNLOADING) {
            return
        }

        val localPath = message.localAudioPath
        if (localPath != null && File(localPath).exists()) {
            voicePlayerManager.togglePlayback(
                messageId = message.id,
                localFilePath = localPath,
                fallbackDurationMs = message.durationMs
            ) { errorMsg ->
                _errorBanner.value = errorMsg
            }
            return
        }

        val audioPath = message.audioUrl ?: return
        downloadVoiceClipForMessage(
            messageId = message.id,
            audioPath = audioPath,
            autoPlayOnReady = true,
            channelId = message.channelId
        )
    }

    fun stopVoicePlayback() {
        voicePlayerManager.stop()
    }

    fun reportError(message: String) {
        _errorBanner.value = message
    }

    fun clearError() {
        _errorBanner.value = null
    }

    fun clearIdentityError() {
        _identityError.value = null
    }

    fun refreshIdentityStatus() {
        val baseUrl = currentServerHttpUrl()
        if (baseUrl.isBlank()) return
        repositoryScope.launch {
            identityHttpClient.fetchIdentityStatus(baseUrl, serverPrefs.getAuthToken())
                .onSuccess { status ->
                    _setupRequired.value = status.setupRequired
                    if (status.profile != null) {
                        _userProfile.value = status.profile
                        serverPrefs.saveUserProfile(status.profile)
                    }
                }
        }
    }

    fun setupSuperAdmin(
        setupSecret: String,
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String = "",
        onComplete: (Boolean, String?) -> Unit
    ) {
        val baseUrl = resolveReachableServerUrl()
        if (baseUrl.isBlank()) {
            onComplete(false, "Connect to the Walkie Link relay server first.")
            return
        }
        _isIdentitySubmitting.value = true
        _identityError.value = null
        repositoryScope.launch {
            val res = identityHttpClient.setupSuperAdmin(
                baseUrl = baseUrl,
                setupSecret = setupSecret,
                deviceId = deviceId,
                deviceSecret = deviceSecret,
                password = password,
                fullName = fullName,
                employeeId = employeeId,
                department = department,
                designation = designation
            )
            _isIdentitySubmitting.value = false
            res.onSuccess { session ->
                applyAuthenticatedSession(session, baseUrl)
                _photoStatusNotice.value = "Super Admin provisioned: ${session.profile.fullName}"
                refreshAdminDirectory()
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Super Admin setup failed."
                _identityError.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun registerUserProfile(
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String = "",
        onComplete: (Boolean, String?) -> Unit
    ) {
        val baseUrl = resolveReachableServerUrl()
        if (baseUrl.isBlank()) {
            onComplete(false, "Connect to the Walkie Link relay server first.")
            return
        }
        _isIdentitySubmitting.value = true
        _identityError.value = null
        repositoryScope.launch {
            val res = identityHttpClient.registerUser(
                baseUrl = baseUrl,
                deviceId = deviceId,
                deviceSecret = deviceSecret,
                password = password,
                fullName = fullName,
                employeeId = employeeId,
                department = department,
                designation = designation
            )
            _isIdentitySubmitting.value = false
            res.onSuccess { session ->
                applyAuthenticatedSession(session, baseUrl)
                _photoStatusNotice.value = "Account active: ${session.profile.fullName} (${session.profile.employeeId})"
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Registration failed."
                _identityError.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun loginAccount(
        employeeId: String,
        password: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val baseUrl = resolveReachableServerUrl()
        if (baseUrl.isBlank()) {
            onComplete(false, "Relay server URL not found. Check Wi-Fi and discover server first.")
            return
        }
        _isIdentitySubmitting.value = true
        _identityError.value = null
        repositoryScope.launch {
            val res = identityHttpClient.loginUser(
                baseUrl = baseUrl,
                employeeId = employeeId,
                password = password,
                deviceId = deviceId,
                deviceSecret = deviceSecret
            )
            _isIdentitySubmitting.value = false
            res.onSuccess { session ->
                applyAuthenticatedSession(session, baseUrl)
                _photoStatusNotice.value = "Signed in as ${session.profile.fullName} (${session.profile.accountRoleDisplay})"
                if (session.profile.isAnyAdmin) {
                    refreshAdminDirectory()
                }
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Login failed."
                _identityError.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val baseUrl = resolveReachableServerUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Sign in to change your password.")
            return
        }
        _isIdentitySubmitting.value = true
        _identityError.value = null
        repositoryScope.launch {
            val res = identityHttpClient.changePassword(baseUrl, token, currentPassword, newPassword)
            _isIdentitySubmitting.value = false
            res.onSuccess { session ->
                serverPrefs.saveAuthToken(session.token)
                serverPrefs.saveUserProfile(session.profile)
                _userProfile.value = session.profile
                socketManager.updateAuthCredentials(session.token, deviceSecret, reRegisterIfConnected = true)
                _photoStatusNotice.value = "Password updated."
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Password update failed."
                _identityError.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun logoutAccount(onComplete: () -> Unit = {}) {
        releaseLivePtt()
        cancelVoiceRecording()
        voicePlayerManager.stop()
        sosAlertNotifier.stopEmergencyFeedback()

        val baseUrl = resolveReachableServerUrl()
        val token = serverPrefs.getAuthToken()
        repositoryScope.launch {
            if (baseUrl.isNotBlank() && token.isNotBlank()) {
                identityHttpClient.logoutUser(baseUrl, token)
            }
            serverPrefs.clearSession()
            serverPrefs.setLoggedOut(true)
            isManualDisconnect = true
            _userProfile.value = null
            _adminDirectory.value = AdminDirectoryState()
            _radioMode.value = RadioBroadcastMode.DEPARTMENT
            _selectedPrivatePeerDeviceId.value = null
            _activeChannelId.value = "general"
            serverPrefs.saveLastSelectedChannelId("general")
            synchronized(channelMessagesLock) {
                val keysToDrop = messagesByChannel.keys.filter { it != "general" }
                keysToDrop.forEach { messagesByChannel.remove(it) }
                _messages.value = messagesByChannel["general"] ?: emptyList()
                refreshChannelDerivedFlowsLocked()
            }
            _channels.value = listOf(WalkieChannel.generalFallback(deviceId))
            _knownDevices.value = emptyList()
            _isLoggedOut.value = true
            _identityError.value = null
            socketManager.updateAuthCredentials("", deviceSecret, reRegisterIfConnected = false)
            socketManager.disconnect()
            onComplete()
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
        serverPrefs.setNotificationsEnabled(enabled)
        messageNotifier.notificationsEnabled = enabled
        if (!enabled) {
            messageNotifier.clearAllMessageNotifications()
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        _soundEnabled.value = enabled
        serverPrefs.setSoundEnabled(enabled)
        messageNotifier.soundEnabled = enabled
        sosAlertNotifier.soundEnabled = enabled
        if (!enabled) {
            sosAlertNotifier.stopEmergencyFeedback()
        }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        _vibrationEnabled.value = enabled
        serverPrefs.setVibrationEnabled(enabled)
        messageNotifier.vibrationEnabled = enabled
        sosAlertNotifier.vibrationEnabled = enabled
        if (!enabled) {
            sosAlertNotifier.stopEmergencyFeedback()
        }
    }

    private fun resolveReachableServerUrl(): String {
        val current = currentServerHttpUrl()
        if (current.isNotBlank()) return current
        val saved = ServerPrefs.parseServerAddress(_savedServerAddress.value)?.httpUrl
        return saved.orEmpty()
    }

    private fun applyAuthenticatedSession(session: com.walkielink.app.data.network.AuthSessionResponse, baseUrl: String) {
        isManualDisconnect = false
        serverPrefs.setLoggedOut(false)
        _isLoggedOut.value = false
        serverPrefs.saveAuthToken(session.token)
        serverPrefs.saveUserProfile(session.profile)
        _userProfile.value = session.profile
        _setupRequired.value = session.setupRequired
        WalkieForegroundService.ensureStarted(appContext)
        activeServerUrl = baseUrl
        if (socketManager.isConnectedTo(baseUrl)) {
            socketManager.updateAuthCredentials(session.token, deviceSecret, reRegisterIfConnected = true)
            socketManager.emitChannelSync()
            socketManager.emitSosSync()
        } else {
            socketManager.connect(
                serverUrl = baseUrl,
                deviceId = deviceId,
                channelId = _activeChannelId.value,
                authToken = session.token,
                deviceSecret = deviceSecret
            )
        }
    }

    fun refreshAdminDirectory() {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) return
        _adminDirectory.update { it.copy(isLoading = true, error = null) }
        repositoryScope.launch {
            val res = identityHttpClient.fetchAdminDirectory(baseUrl, token)
            res.onSuccess { dir ->
                _adminDirectory.value = dir
            }.onFailure { err ->
                _adminDirectory.update {
                    it.copy(isLoading = false, error = err.message ?: "Unable to load admin directory.")
                }
            }
        }
    }

    fun enrollEmployee(
        employeeId: String,
        fullName: String,
        department: String,
        designation: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Sign in as Super Admin first.")
            return
        }
        repositoryScope.launch {
            val res = identityHttpClient.enrollEmployee(
                baseUrl = baseUrl,
                authToken = token,
                employeeId = employeeId,
                fullName = fullName,
                department = department,
                designation = designation
            )
            res.onSuccess {
                refreshAdminDirectory()
                _photoStatusNotice.value = "Enrolled $employeeId ($fullName)"
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Enrollment failed."
                _identityError.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun verifyPendingUser(
        targetDeviceId: String,
        approve: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Not authenticated.")
            return
        }
        repositoryScope.launch {
            val res = identityHttpClient.verifyPendingUser(baseUrl, token, targetDeviceId, approve)
            res.onSuccess {
                refreshAdminDirectory()
                socketManager.emitChannelSync()
                _photoStatusNotice.value = if (approve) {
                    "Employee verified."
                } else {
                    "User verification rejected."
                }
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Verification update failed."
                _errorBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun assignDepartmentAdmin(
        channelId: String,
        targetDeviceId: String,
        assign: Boolean,
        transfer: Boolean = false,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Not authenticated.")
            return
        }
        repositoryScope.launch {
            val res = identityHttpClient.assignDepartmentAdmin(
                baseUrl = baseUrl,
                authToken = token,
                channelId = channelId,
                targetDeviceId = targetDeviceId,
                assign = assign,
                transfer = transfer
            )
            res.onSuccess {
                refreshAdminDirectory()
                socketManager.emitChannelSync()
                _photoStatusNotice.value = when {
                    transfer -> "Department Admin permissions transferred."
                    assign -> "Department Admin assigned."
                    else -> "Department Admin permissions revoked."
                }
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Admin role update failed."
                _errorBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun setRadioMode(mode: RadioBroadcastMode) {
        if (mode == _radioMode.value) return
        if (mode == RadioBroadcastMode.ALL_CALL && _userProfile.value?.canTransmitAllCall != true) {
            _errorBanner.value = "All-Call is restricted to Super Admin or authorized Emergency Admin."
            _radioMode.value = RadioBroadcastMode.DEPARTMENT
            return
        }
        if (isHoldingLivePtt) {
            releaseLivePtt()
        }
        _radioMode.value = mode
    }

    fun setAllCallPermission(
        targetDeviceId: String,
        enabled: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Not authenticated.")
            return
        }
        repositoryScope.launch {
            val res = identityHttpClient.setAllCallPermission(baseUrl, token, targetDeviceId, enabled)
            res.onSuccess {
                refreshAdminDirectory()
                socketManager.emitChannelSync()
                _photoStatusNotice.value = if (enabled) {
                    "Authorized Emergency All-Call permission."
                } else {
                    "Revoked Emergency All-Call permission."
                }
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Unable to update All-Call permission."
                _errorBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun revokeUserAccess(
        targetDeviceId: String,
        revoke: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val baseUrl = currentServerHttpUrl()
        val token = serverPrefs.getAuthToken()
        if (baseUrl.isBlank() || token.isBlank()) {
            onComplete(false, "Not authenticated.")
            return
        }
        repositoryScope.launch {
            val res = identityHttpClient.revokeUserAccess(baseUrl, token, targetDeviceId, revoke)
            res.onSuccess {
                refreshAdminDirectory()
                socketManager.emitChannelSync()
                _photoStatusNotice.value = if (revoke) "Access revoked." else "Access restored."
                onComplete(true, null)
            }.onFailure { err ->
                val msg = err.message ?: "Access update failed."
                _errorBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    // -------------------------------------------------------------------------
    // SocketManager.Listener
    // -------------------------------------------------------------------------

    override fun onConnecting(serverUrl: String) {
        activeServerUrl = serverUrl
        _connectionState.value = ConnectionState.Connecting(serverUrl)
        _livePttState.value = LivePttState.Disconnected
    }

    override fun onConnected(serverUrl: String) {
        activeServerUrl = serverUrl
        lastReconnectRediscoveryAttempt = 0
        _discoveryStatus.value = DiscoveryStatus.SERVER_FOUND
        _errorBanner.value = null
        _connectionState.value = ConnectionState.Connected(
            serverUrl = serverUrl,
            connectedDevices = lastKnownPeerCount
        )
        if (!isHoldingLivePtt && currentFloorSpeakerDeviceId == null) {
            _livePttState.value = LivePttState.Ready
        }
        flushPendingSosQueue()
        refreshIdentityStatus()
    }

    override fun onReconnecting(serverUrl: String, attempt: Int) {
        cleanupLivePttOnLinkLoss()
        _connectionState.value = ConnectionState.Reconnecting(
            serverUrl = serverUrl,
            attempt = attempt
        )
        _livePttState.value = LivePttState.Disconnected

        val shouldRediscover = attempt == 3 ||
            attempt == 6 ||
            attempt == 12 ||
            (attempt > 12 && attempt % 10 == 0)
        if (shouldRediscover && !isManualDisconnect && attempt != lastReconnectRediscoveryAttempt) {
            lastReconnectRediscoveryAttempt = attempt
            discoverAndAutoConnect(forceScan = false, reason = "reconnect_attempt_$attempt")
        }
    }

    override fun onDisconnected(reason: String) {
        cleanupLivePttOnLinkLoss()
        _livePttState.value = LivePttState.Disconnected

        if (reason == "manual_disconnect") {
            _connectionState.value = ConnectionState.Disconnected
        } else {
            val activeUrl = currentServerHttpUrl()
            if (activeUrl.isNotBlank()) {
                _connectionState.value = ConnectionState.Reconnecting(activeUrl, attempt = 1)
            } else {
                _connectionState.value = ConnectionState.Disconnected
            }
        }
    }

    override fun onConnectionError(serverUrl: String, errorMessage: String) {
        cleanupLivePttOnLinkLoss()
        _livePttState.value = LivePttState.Disconnected

        val friendlyMessage = if (!_isWifiAvailable.value) {
            "Wi-Fi is disconnected. Connect to the same Wi-Fi/hotspot as the laptop server."
        } else {
            "Cannot reach server at $serverUrl. Check server terminal and Windows Firewall."
        }
        _connectionState.value = ConnectionState.Error(
            message = friendlyMessage,
            serverUrl = serverUrl
        )
    }

    override fun onSystemStatus(connectedDevices: Int) {
        lastKnownPeerCount = connectedDevices.coerceAtLeast(1)
        val current = _connectionState.value
        if (current is ConnectionState.Connected) {
            _connectionState.value = current.copy(connectedDevices = lastKnownPeerCount)
        }
    }

    override fun onChatMessage(payload: JSONObject) {
        handleChatMessage(payload, notifyIfBackground = true)
    }

    private fun handleChatMessage(payload: JSONObject, notifyIfBackground: Boolean) {
        val id = payload.optString("id", "")
        val clientMessageId = payload.optString("clientMessageId", "")
        val senderId = payload.optString("senderId", "")
        val msgDeviceId = payload.optString("deviceId", "peer")
        val payloadSenderName = payload.optCleanString("senderName")
        val payloadSenderEmpId = payload.optCleanString("senderEmployeeId")
        val channelId = payload.optString("channelId", "general")
        val type = payload.optString("type", "text")
        val text = payload.optString("text", "")
        val timestamp = payload.optLong("timestamp", System.currentTimeMillis())

        if (text.isBlank()) return
        if (!isMemberOfChannelLocally(channelId)) return

        val dedupKey = buildDedupKey(msgDeviceId, clientMessageId, id)
        if (!markMessageKeyIfNew(dedupKey)) return

        val knownPeer = _knownDevices.value.firstOrNull { it.deviceId == msgDeviceId }
        val resolvedName = payloadSenderName
            ?: knownPeer?.fullName?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.fullName
        val resolvedEmpId = payloadSenderEmpId
            ?: knownPeer?.employeeId?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.employeeId

        val isFromMe = msgDeviceId == deviceId
        val message = ChatMessage(
            id = id.ifBlank { dedupKey },
            clientMessageId = clientMessageId,
            senderId = senderId,
            deviceId = msgDeviceId,
            senderName = resolvedName,
            senderEmployeeId = resolvedEmpId,
            channelId = channelId,
            type = type,
            text = text,
            timestamp = timestamp,
            isFromMe = isFromMe
        )

        upsertChannelMessage(channelId, message)
        if (notifyIfBackground) {
            maybeNotifyBackgroundMessage(
                channelId = channelId,
                senderDisplay = resolvedName ?: msgDeviceId,
                isFromMe = isFromMe,
                previewText = text
            )
        }
    }

    override fun onVoiceMessage(payload: JSONObject) {
        handleVoiceMessage(payload, notifyIfBackground = true)
    }

    private fun handleVoiceMessage(payload: JSONObject, notifyIfBackground: Boolean) {
        val messageId = payload.optString("messageId", payload.optString("id", ""))
        val clientMessageId = payload.optString("clientMessageId", "")
        val senderId = payload.optString("senderId", "")
        val msgDeviceId = payload.optString("deviceId", "peer")
        val payloadSenderName = payload.optCleanString("senderName")
        val payloadSenderEmpId = payload.optCleanString("senderEmployeeId")
        val channelId = payload.optString("channelId", "general")
        val audioUrl = payload.optString("audioUrl", "")
        val durationMs = payload.optLong("durationMs", payload.optLong("duration", 0L))
        val timestamp = payload.optLong("timestamp", System.currentTimeMillis())

        if (messageId.isBlank() || audioUrl.isBlank()) return
        if (!isMemberOfChannelLocally(channelId)) return

        val dedupKey = buildDedupKey(msgDeviceId, clientMessageId, messageId)
        if (!markMessageKeyIfNew(dedupKey)) return

        val cachedFile = File(voiceCacheDir, "$messageId.m4a")
        val hasLocalCache = cachedFile.exists() && cachedFile.length() > 0L
        val isFromMe = msgDeviceId == deviceId
        val knownPeer = _knownDevices.value.firstOrNull { it.deviceId == msgDeviceId }
        val resolvedName = payloadSenderName
            ?: knownPeer?.fullName?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.fullName
        val resolvedEmpId = payloadSenderEmpId
            ?: knownPeer?.employeeId?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.employeeId

        val voiceMessage = ChatMessage(
            id = messageId,
            clientMessageId = clientMessageId,
            senderId = senderId,
            deviceId = msgDeviceId,
            senderName = resolvedName,
            senderEmployeeId = resolvedEmpId,
            channelId = channelId,
            type = "voice",
            text = "",
            timestamp = timestamp,
            isFromMe = isFromMe,
            audioUrl = audioUrl,
            durationMs = durationMs,
            localAudioPath = if (hasLocalCache) cachedFile.absolutePath else null,
            downloadState = if (hasLocalCache) VoiceDownloadState.READY else VoiceDownloadState.DOWNLOADING
        )

        upsertChannelMessage(channelId, voiceMessage)
        if (notifyIfBackground) {
            val sec = ((durationMs + 500L) / 1000L).coerceAtLeast(1L)
            maybeNotifyBackgroundMessage(
                channelId = channelId,
                senderDisplay = resolvedName ?: msgDeviceId,
                isFromMe = isFromMe,
                previewText = if (durationMs > 0L) "Voice clip (${sec}s)" else "Voice clip"
            )
        }

        if (!hasLocalCache) {
            downloadVoiceClipForMessage(
                messageId = messageId,
                audioPath = audioUrl,
                autoPlayOnReady = false,
                channelId = channelId
            )
        }
    }

    override fun onPhotoMessage(payload: JSONObject) {
        handlePhotoMessage(payload, notifyIfBackground = true)
    }

    private fun handlePhotoMessage(payload: JSONObject, notifyIfBackground: Boolean) {
        val messageId = payload.optString("messageId", payload.optString("id", ""))
        val clientMessageId = payload.optString("clientMessageId", "")
        val senderId = payload.optString("senderId", "")
        val msgDeviceId = payload.optString("deviceId", "peer")
        val payloadSenderName = payload.optCleanString("senderName")
        val payloadSenderEmpId = payload.optCleanString("senderEmployeeId")
        val knownPeer = _knownDevices.value.firstOrNull { it.deviceId == msgDeviceId }
        val resolvedName = payloadSenderName
            ?: knownPeer?.fullName?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.fullName
        val resolvedEmpId = payloadSenderEmpId
            ?: knownPeer?.employeeId?.takeIf { it.isNotBlank() }
            ?: _userProfile.value?.takeIf { it.deviceId == msgDeviceId }?.employeeId
        val channelId = payload.optString("channelId", "general")
        val imageUrl = payload.optString("imageUrl", "")
        val thumbnailUrl = payload.optString("thumbnailUrl", imageUrl)
        val mimeType = payload.optString("mimeType", "image/jpeg")
        val sizeBytes = payload.optLong("sizeBytes", payload.optLong("imageSize", 0L))
        val caption = payload.optString("caption", "")
        val timestamp = payload.optLong("timestamp", System.currentTimeMillis())

        if (messageId.isBlank() || imageUrl.isBlank()) return
        if (!isMemberOfChannelLocally(channelId)) return

        val dedupKey = buildDedupKey(msgDeviceId, clientMessageId, messageId)
        val thumbFile = File(photoCacheDir, "${messageId}_thumb")
        val fullFile = File(photoCacheDir, "${messageId}_full")
        val hasThumb = thumbFile.exists() && thumbFile.length() > 0L
        val hasFull = fullFile.exists() && fullFile.length() > 0L

        var shouldDownloadAssets = false
        var isBrandNewIncomingPhoto = false

        reconcilePhotoInChannel(channelId) { list ->
            shouldDownloadAssets = false
            val existingIndex = list.indexOfFirst { existing ->
                existing.id == messageId || (
                    clientMessageId.isNotBlank() &&
                        existing.clientMessageId == clientMessageId &&
                        existing.deviceId == msgDeviceId
                    )
            }

            if (existingIndex >= 0) {
                val existing = list[existingIndex]
                val keptFull = existing.localImagePath?.takeIf { File(it).exists() }
                    ?: fullFile.takeIf { hasFull }?.absolutePath
                val keptThumb = existing.localThumbnailPath?.takeIf { File(it).exists() }
                    ?: thumbFile.takeIf { hasThumb }?.absolutePath

                shouldDownloadAssets = keptThumb == null
                markMessageKeyIfNew(dedupKey)

                var replaced = false
                buildList {
                    for (item in list) {
                        val isMatch = item.id == messageId || (
                            clientMessageId.isNotBlank() &&
                                item.clientMessageId == clientMessageId &&
                                item.deviceId == msgDeviceId
                            )
                        if (!isMatch) {
                            add(item)
                        } else if (!replaced) {
                            replaced = true
                            add(
                                item.copy(
                                    id = messageId,
                                    senderName = item.senderName ?: resolvedName,
                                    senderEmployeeId = item.senderEmployeeId ?: resolvedEmpId,
                                    channelId = channelId,
                                    imageUrl = imageUrl,
                                    thumbnailUrl = thumbnailUrl,
                                    localImagePath = keptFull,
                                    localThumbnailPath = keptThumb,
                                    imageSizeBytes = if (sizeBytes > 0L) sizeBytes else item.imageSizeBytes,
                                    mimeType = mimeType,
                                    photoTransferState = if (keptThumb != null) {
                                        PhotoTransferState.READY
                                    } else {
                                        PhotoTransferState.DOWNLOADING
                                    },
                                    uploadProgress = 100
                                )
                            )
                        }
                    }
                }
            } else {
                if (!markMessageKeyIfNew(dedupKey)) {
                    list
                } else {
                    shouldDownloadAssets = !hasThumb || !hasFull
                    isBrandNewIncomingPhoto = msgDeviceId != deviceId
                    val photoMessage = ChatMessage(
                        id = messageId,
                        clientMessageId = clientMessageId,
                        senderId = senderId,
                        deviceId = msgDeviceId,
                        senderName = resolvedName,
                        senderEmployeeId = resolvedEmpId,
                        channelId = channelId,
                        type = "photo",
                        text = caption,
                        timestamp = timestamp,
                        isFromMe = msgDeviceId == deviceId,
                        imageUrl = imageUrl,
                        thumbnailUrl = thumbnailUrl,
                        localImagePath = fullFile.takeIf { hasFull }?.absolutePath,
                        localThumbnailPath = thumbFile.takeIf { hasThumb }?.absolutePath,
                        imageSizeBytes = sizeBytes,
                        mimeType = mimeType,
                        photoTransferState = if (hasThumb) {
                            PhotoTransferState.READY
                        } else {
                            PhotoTransferState.DOWNLOADING
                        }
                    )
                    if (!photoMessage.isFromMe && !isChannelViewedAtBottom(channelId)) {
                        _unreadCountsByChannel.update { map ->
                            map + (channelId to ((map[channelId] ?: 0) + 1))
                        }
                    }
                    list + photoMessage
                }
            }
        }

        Log.i(
            TAG_CHAT,
            "onPhotoMessage reconciled channel=$channelId id=$messageId clientMessageId=$clientMessageId from=$msgDeviceId download=$shouldDownloadAssets"
        )

        if (notifyIfBackground && isBrandNewIncomingPhoto) {
            maybeNotifyBackgroundMessage(
                channelId = channelId,
                senderDisplay = resolvedName ?: msgDeviceId,
                isFromMe = false,
                previewText = if (caption.isNotBlank()) "Photo: $caption" else "Sent a photo"
            )
        }

        if (shouldDownloadAssets) {
            downloadChatPhotoAssets(messageId, imageUrl, thumbnailUrl, channelId)
        }
    }

    private fun maybeNotifyBackgroundMessage(
        channelId: String,
        senderDisplay: String,
        isFromMe: Boolean,
        previewText: String
    ) {
        if (isFromMe || isAppInForeground) return
        val channelName = _channels.value
            .firstOrNull { it.channelId == channelId }
            ?.channelName
            ?: channelId.replaceFirstChar { it.uppercase() }
        messageNotifier.notifyIncomingMessage(
            channelId = channelId,
            channelName = channelName,
            senderDeviceId = senderDisplay,
            previewText = previewText
        )
    }

    override fun onPhotoSync(payload: JSONObject) {
        val arr = payload.optJSONArray("photos") ?: return
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            handlePhotoMessage(obj, notifyIfBackground = false)
        }
    }

    override fun onChannelSync(payload: JSONObject) {
        val channelsArr = payload.optJSONArray("channels")
        val syncedChannels = buildList {
            if (channelsArr != null) {
                for (i in 0 until channelsArr.length()) {
                    val obj = channelsArr.optJSONObject(i) ?: continue
                    WalkieChannel.fromJson(obj)?.let { add(it) }
                }
            }
        }
        if (syncedChannels.isNotEmpty()) {
            _channels.value = syncedChannels
        }

        val knownArr = payload.optJSONArray("knownDevices")
        if (knownArr != null) {
            _knownDevices.value = buildList {
                for (i in 0 until knownArr.length()) {
                    val obj = knownArr.optJSONObject(i) ?: continue
                    KnownDevice.fromJson(obj)?.let { add(it) }
                }
            }
        }

        val serverActiveId = payload.optString("activeChannelId", _activeChannelId.value)
        val validTarget = syncedChannels.firstOrNull {
            it.channelId == _activeChannelId.value && it.isMember
        }?.channelId ?: syncedChannels.firstOrNull {
            it.channelId == serverActiveId && it.isMember
        }?.channelId ?: "general"

        val historyObj = payload.optJSONObject("messagesByChannel")
        val pendingPhotoDownloads = mutableListOf<Triple<String, String, String>>()
        val pendingVoiceDownloads = mutableListOf<Triple<String, String, String>>()

        if (historyObj != null) {
            val keys = historyObj.keys()
            while (keys.hasNext()) {
                val chId = keys.next()
                val arr = historyObj.optJSONArray(chId) ?: continue
                for (i in 0 until arr.length()) {
                    val msgObj = arr.optJSONObject(i) ?: continue
                    when (msgObj.optString("type", "text")) {
                        "photo" -> {
                            handlePhotoMessage(msgObj, notifyIfBackground = false)
                        }
                        "voice" -> {
                            val msgId = msgObj.optString("messageId", msgObj.optString("id", ""))
                            val audioUrl = msgObj.optString("audioUrl", "")
                            if (msgId.isNotBlank() && audioUrl.isNotBlank()) {
                                val prevSize = synchronized(channelMessagesLock) {
                                    messagesByChannel[chId]?.size ?: 0
                                }
                                handleVoiceMessage(msgObj, notifyIfBackground = false)
                                val cachedFile = File(voiceCacheDir, "$msgId.m4a")
                                if (!cachedFile.exists() && prevSize >= 0) {
                                    pendingVoiceDownloads.add(Triple(msgId, audioUrl, chId))
                                }
                            }
                        }
                        else -> {
                            handleChatMessage(msgObj, notifyIfBackground = false)
                        }
                    }
                }
            }
        }

        // Remove any local cached history for channels user is no longer a member of
        val joinedIds = syncedChannels.filter { it.isMember }.map { it.channelId }.toSet() + "general"
        synchronized(channelMessagesLock) {
            val nonMemberKeys = messagesByChannel.keys.filterNot { joinedIds.contains(it) }
            nonMemberKeys.forEach { messagesByChannel.remove(it) }
            refreshChannelDerivedFlowsLocked()
        }

        val selectedPrivId = _selectedPrivatePeerDeviceId.value
        if (selectedPrivId != null) {
            val stillOnline = _knownDevices.value.firstOrNull {
                it.deviceId == selectedPrivId &&
                    it.online &&
                    it.verificationStatus == com.walkielink.app.data.model.VerificationStatus.VERIFIED
            }
            if (stillOnline == null) {
                _selectedPrivatePeerDeviceId.value = null
                val curLive = _livePttState.value
                val inPrivWithDropped = (curLive as? LivePttState.Listening)?.isPrivate == true ||
                    (curLive as? LivePttState.Transmitting)?.isPrivate == true
                if (inPrivWithDropped) {
                    webRtcManager.stopAllSessions()
                    isHoldingLivePtt = false
                    currentFloorSpeakerDeviceId = null
                    _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
                }
                _photoStatusNotice.value = "Selected user went offline — returned to #${validTarget}."
            }
        }

        if (validTarget != _activeChannelId.value) {
            switchActiveChannelLocally(validTarget)
        } else {
            _messages.value = synchronized(channelMessagesLock) {
                messagesByChannel[_activeChannelId.value] ?: emptyList()
            }
            val activeChannelObj = syncedChannels.firstOrNull { it.channelId == validTarget }
            val syncedSpeaker = activeChannelObj?.activeSpeakerDeviceId
                ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
            if (!isHoldingLivePtt) {
                val curLive = _livePttState.value
                val inSpecialLive = isAllCallFloorActive ||
                    (curLive as? LivePttState.Listening)?.let { it.isAllCall || it.isPrivate } == true ||
                    (curLive as? LivePttState.Busy)?.let { it.isAllCall || it.isPrivate } == true
                if (!inSpecialLive) {
                    if (syncedSpeaker == null) {
                        currentFloorSpeakerDeviceId = null
                        if (curLive is LivePttState.Listening || curLive is LivePttState.Busy) {
                            webRtcManager.stopAllSessions()
                            _livePttState.value = if (socketManager.isConnected()) {
                                LivePttState.Ready
                            } else {
                                LivePttState.Disconnected
                            }
                        }
                    } else if (syncedSpeaker != deviceId) {
                        currentFloorSpeakerDeviceId = syncedSpeaker
                    }
                }
            }
        }
        Log.i(TAG_CHANNEL, "Synced ${syncedChannels.size} channel(s), active=$validTarget")
    }

    override fun onChannelKicked(payload: JSONObject) {
        val kickedChannelId = payload.optString("channelId", "")
        val channelName = payload.optString("channelName", kickedChannelId)
        val byDevice = payload.optString("byDeviceId", "manager")
        synchronized(channelMessagesLock) {
            messagesByChannel.remove(kickedChannelId)
        }
        if (_activeChannelId.value == kickedChannelId) {
            switchActiveChannelLocally("general")
        }
        _errorBanner.value = "Removed from \"$channelName\" by $byDevice. Switched to General."
    }

    override fun onIdentitySync(payload: JSONObject) {
        _setupRequired.value = payload.optBoolean("setupRequired", _setupRequired.value)
        val profileObj = payload.optJSONObject("profile")
        val synced = VerifiedUserProfile.fromJson(profileObj)
        if (synced != null) {
            _userProfile.value = synced
            serverPrefs.saveUserProfile(synced)
            if (!synced.canTransmitAllCall && _radioMode.value == RadioBroadcastMode.ALL_CALL) {
                _radioMode.value = RadioBroadcastMode.DEPARTMENT
            }
            if (synced.isAnyAdmin) {
                refreshAdminDirectory()
            }
        }
    }

    override fun onChannelJoinDecision(payload: JSONObject) {
        val channelId = payload.optString("channelId", "")
        val channelName = payload.optString("channelName", channelId)
        val approved = payload.optBoolean("approved", false)
        val msg = payload.optString(
            "message",
            if (approved) "Join request approved for #$channelName." else "Join request declined for #$channelName."
        )
        _photoStatusNotice.value = msg
        val chName = channelName.ifBlank { "Groups" }
        messageNotifier.notifyIncomingMessage(
            channelId = channelId.ifBlank { "general" },
            channelName = chName,
            senderDeviceId = payload.optString("decidedByName", "Admin"),
            previewText = msg
        )
        socketManager.emitChannelSync()
    }

    override fun onAccessRevoked(payload: JSONObject) {
        val reason = payload.optString("reason", "Access revoked by administrator.")
        serverPrefs.clearSession()
        _userProfile.value = _userProfile.value?.copy(
            verificationStatus = com.walkielink.app.data.model.VerificationStatus.REVOKED
        )
        _errorBanner.value = reason
    }

    override fun onPttGranted(payload: JSONObject) {
        val grantedChannelId = payload.optString("channelId", activeLiveChannelId)
        val isAllCall = payload.optBoolean("isAllCall", grantedChannelId == ALL_CALL_CHANNEL_ID)
        val isPrivate = payload.optBoolean("isPrivate", grantedChannelId.startsWith(PRIVATE_CHANNEL_PREFIX))
        val targetDeviceId = payload.optCleanString("targetDeviceId")
        val targetName = payload.optCleanString("targetName")
        val targetPeer = targetDeviceId?.let { tid -> _knownDevices.value.firstOrNull { it.deviceId == tid } }
        val speakerName = if (isPrivate && !targetName.isNullOrBlank()) {
            targetName
        } else {
            payload.optCleanString("speakerName") ?: _userProfile.value?.fullName ?: deviceId
        }
        Log.i(
            TAG_PTT,
            "onPttGranted device=$deviceId grantedChannel=$grantedChannelId activeLive=$activeLiveChannelId isAllCall=$isAllCall isPrivate=$isPrivate holding=$isHoldingLivePtt"
        )
        if (!isHoldingLivePtt || grantedChannelId != activeLiveChannelId) {
            socketManager.emitPttRelease(deviceId, grantedChannelId)
            return
        }

        val listenersJson = payload.optJSONArray("listeners")
        val listenerIds = buildList {
            if (listenersJson != null) {
                for (i in 0 until listenersJson.length()) {
                    val id = listenersJson.optString(i, "")
                    if (id.isNotBlank()) add(id)
                }
            }
        }

        activeLiveChannelId = grantedChannelId
        if (isAllCall) {
            isAllCallFloorActive = true
        }
        currentFloorSpeakerDeviceId = deviceId
        liveTransmitStartMs = SystemClock.elapsedRealtime()
        _livePttState.value = LivePttState.Transmitting(
            elapsedMs = 0L,
            activeListeners = listenerIds.size,
            iceState = if (listenerIds.isEmpty()) "waiting_peers" else "connecting",
            isAllCall = isAllCall,
            isPrivate = isPrivate,
            speakerDisplayName = speakerName,
            peerEmployeeId = targetPeer?.employeeId.orEmpty(),
            peerDepartment = targetPeer?.department.orEmpty()
        )

        webRtcManager.startTransmitting(listenerIds)
        startStatsPolling()

        liveTimerJob?.cancel()
        liveTimerJob = repositoryScope.launch {
            while (isActive && _livePttState.value is LivePttState.Transmitting) {
                val current = _livePttState.value as? LivePttState.Transmitting ?: break
                val elapsed = (SystemClock.elapsedRealtime() - liveTransmitStartMs).coerceAtLeast(0L)
                _livePttState.value = current.copy(elapsedMs = elapsed)
                delay(100)
            }
        }
    }

    override fun onPttDenied(payload: JSONObject) {
        val deniedChannel = payload.optString("channelId", activeLiveChannelId)
        val isAllCall = payload.optBoolean("isAllCall", deniedChannel == ALL_CALL_CHANNEL_ID)
        val isPrivate = payload.optBoolean("isPrivate", deniedChannel.startsWith(PRIVATE_CHANNEL_PREFIX))
        if (!isAllCall && !isPrivate && deniedChannel != _activeChannelId.value && deniedChannel != activeLiveChannelId) return
        isHoldingLivePtt = false
        liveTimerJob?.cancel()
        liveTimerJob = null

        val speaker = payload.optCleanString("speakerDeviceId")
        val speakerName = payload.optCleanString("speakerName") ?: speaker.orEmpty()
        val reason = payload.optString("reason", "")
        val message = payload.optString("message", "Channel busy.")
        Log.w(
            TAG_PTT,
            "onPttDenied channel=$deniedChannel reason=$reason isAllCall=$isAllCall isPrivate=$isPrivate speaker=${speaker ?: "none"} msg=$message"
        )
        if (reason == "peer_offline") {
            _selectedPrivatePeerDeviceId.value = null
            currentFloorSpeakerDeviceId = null
            _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
            _errorBanner.value = message
            return
        }
        if ((reason == "channel_busy" || reason == "all_call_active") && !speaker.isNullOrBlank()) {
            if (reason == "all_call_active") isAllCallFloorActive = true
            currentFloorSpeakerDeviceId = speaker
            _livePttState.value = LivePttState.Busy(
                speakerDeviceId = speaker,
                message = message,
                isAllCall = isAllCall,
                isPrivate = isPrivate,
                speakerDisplayName = speakerName
            )
            _errorBanner.value = message
        } else {
            currentFloorSpeakerDeviceId = null
            _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
            _errorBanner.value = message
        }
    }

    override fun onPttInterrupted(payload: JSONObject) {
        val byName = payload.optCleanString("byName") ?: payload.optCleanString("byDeviceId") ?: "Admin"
        val message = payload.optString(
            "message",
            "Transmission paused: Priority interruption by $byName."
        )
        Log.w(TAG_PTT, "onPttInterrupted reason=${payload.optString("reason")} by=$byName")
        if (payload.optString("reason") == "peer_disconnected") {
            _selectedPrivatePeerDeviceId.value = null
        }
        isHoldingLivePtt = false
        _audioLevel.value = 0f
        liveTimerJob?.cancel()
        liveTimerJob = null
        statsPollingJob?.cancel()
        statsPollingJob = null
        webRtcManager.stopAllSessions()
        currentFloorSpeakerDeviceId = null
        _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
        _errorBanner.value = message
    }

    override fun onPttState(payload: JSONObject) {
        val stateChannel = payload.optString("channelId", "general")
        val isAllCallState = payload.optBoolean("isAllCall", stateChannel == ALL_CALL_CHANNEL_ID)
        val isPrivateState = payload.optBoolean("isPrivate", stateChannel.startsWith(PRIVATE_CHANNEL_PREFIX))
        val state = payload.optString("state", "idle")
        val speakerDevice = payload.optCleanString("speakerDeviceId")
        val speakerName = payload.optCleanString("speakerName") ?: speakerDevice.orEmpty()
        val empId = payload.optCleanString("speakerEmployeeId") ?: ""
        val dept = payload.optCleanString("speakerDepartment") ?: ""

        if (isPrivateState) {
            if (state == "idle" || speakerDevice.isNullOrBlank()) {
                currentFloorSpeakerDeviceId = null
                if (!isHoldingLivePtt) {
                    webRtcManager.stopAllSessions()
                    _audioLevel.value = 0f
                    _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
                }
                return
            }
            if (speakerDevice != deviceId && !isHoldingLivePtt) {
                voicePlayerManager.stop()
                cancelVoiceRecording()
                currentFloorSpeakerDeviceId = speakerDevice
                _radioMode.value = RadioBroadcastMode.DEPARTMENT
                _selectedPrivatePeerDeviceId.value = speakerDevice
                _livePttState.value = LivePttState.Listening(
                    speakerDeviceId = speakerDevice,
                    iceState = "connecting",
                    isAllCall = false,
                    isPrivate = true,
                    speakerDisplayName = speakerName,
                    peerEmployeeId = empId,
                    peerDepartment = dept
                )
            }
            return
        }

        if (isAllCallState || stateChannel == ALL_CALL_CHANNEL_ID) {
            isAllCallFloorActive = state != "idle" && !speakerDevice.isNullOrBlank()
            if (!isAllCallFloorActive) {
                currentFloorSpeakerDeviceId = null
                if (!isHoldingLivePtt) {
                    webRtcManager.stopAllSessions()
                    _audioLevel.value = 0f
                    _livePttState.value = if (socketManager.isConnected()) LivePttState.Ready else LivePttState.Disconnected
                }
                return
            }
            currentFloorSpeakerDeviceId = speakerDevice
            if (speakerDevice != deviceId && !isHoldingLivePtt) {
                voicePlayerManager.stop()
                cancelVoiceRecording()
                _livePttState.value = LivePttState.Listening(
                    speakerDeviceId = speakerDevice!!,
                    iceState = "connecting",
                    isAllCall = true,
                    speakerDisplayName = speakerName
                )
            }
            return
        }

        if (stateChannel != _activeChannelId.value || _selectedPrivatePeerDeviceId.value != null) {
            return
        }
        if (isAllCallFloorActive) {
            // Global All-Call has higher display & audio priority than department channel idle ticks
            return
        }

        Log.i(
            TAG_PTT,
            "onPttState channel=$stateChannel state=$state speaker=${speakerDevice ?: "none"} holding=$isHoldingLivePtt"
        )

        if (state == "idle" || speakerDevice.isNullOrBlank()) {
            currentFloorSpeakerDeviceId = null
            if (!isHoldingLivePtt) {
                webRtcManager.stopAllSessions()
                _livePttState.value = if (socketManager.isConnected()) {
                    LivePttState.Ready
                } else {
                    LivePttState.Disconnected
                }
            }
            return
        }

        currentFloorSpeakerDeviceId = speakerDevice
        if (speakerDevice != deviceId && !isHoldingLivePtt) {
            voicePlayerManager.stop()
            cancelVoiceRecording()
            _livePttState.value = LivePttState.Listening(
                speakerDeviceId = speakerDevice,
                iceState = "connecting",
                isAllCall = false,
                speakerDisplayName = speakerName
            )
        }
    }

    override fun onPttListenerJoined(payload: JSONObject) {
        val channelId = payload.optString("channelId", activeLiveChannelId)
        val listenerSocketId = payload.optString("listenerSocketId", "")
        if (listenerSocketId.isBlank() || !isHoldingLivePtt || channelId != activeLiveChannelId) return

        webRtcManager.addListenerWhileTransmitting(listenerSocketId)
        val current = _livePttState.value
        if (current is LivePttState.Transmitting) {
            _livePttState.value = current.copy(activeListeners = current.activeListeners + 1)
        }
    }

    override fun onPttListenerLeft(payload: JSONObject) {
        val channelId = payload.optString("channelId", activeLiveChannelId)
        val listenerSocketId = payload.optString("listenerSocketId", "")
        if (listenerSocketId.isBlank() || !isHoldingLivePtt || channelId != activeLiveChannelId) return

        webRtcManager.removeListenerSession(listenerSocketId)
        val current = _livePttState.value
        if (current is LivePttState.Transmitting) {
            _livePttState.value = current.copy(
                activeListeners = (current.activeListeners - 1).coerceAtLeast(0)
            )
        }
    }

    override fun onWebRtcOffer(payload: JSONObject) {
        val fromSocketId = payload.optString("fromSocketId", "")
        val fromDeviceId = payload.optString("fromDeviceId", "peer")
        val fromName = payload.optCleanString("fromName") ?: fromDeviceId
        val fromEmpId = payload.optCleanString("fromEmployeeId") ?: ""
        val fromDept = payload.optCleanString("fromDepartment") ?: ""
        val offerChannel = payload.optString("channelId", "general")
        val isAllCallOffer = payload.optBoolean("isAllCall", offerChannel == ALL_CALL_CHANNEL_ID)
        val isPrivateOffer = payload.optBoolean("isPrivate", offerChannel.startsWith(PRIVATE_CHANNEL_PREFIX))
        val sdp = payload.optString("sdp", "")
        if (fromSocketId.isBlank() || sdp.isBlank()) return
        if (isHoldingLivePtt) return
        if (!isAllCallOffer && !isPrivateOffer && offerChannel != _activeChannelId.value) return

        incomingWebRtcChannelId = offerChannel
        if (isAllCallOffer) isAllCallFloorActive = true
        if (isPrivateOffer) {
            _radioMode.value = RadioBroadcastMode.DEPARTMENT
            _selectedPrivatePeerDeviceId.value = fromDeviceId
        }
        voicePlayerManager.stop()
        cancelVoiceRecording()
        currentFloorSpeakerDeviceId = fromDeviceId
        _livePttState.value = LivePttState.Listening(
            speakerDeviceId = fromDeviceId,
            iceState = "connecting",
            isAllCall = isAllCallOffer,
            isPrivate = isPrivateOffer,
            speakerDisplayName = fromName,
            peerEmployeeId = fromEmpId,
            peerDepartment = fromDept
        )
        webRtcManager.handleIncomingOffer(fromSocketId, sdp)
        startStatsPolling()
    }

    override fun onWebRtcAnswer(payload: JSONObject) {
        val fromSocketId = payload.optString("fromSocketId", "")
        val sdp = payload.optString("sdp", "")
        if (fromSocketId.isBlank() || sdp.isBlank()) return
        webRtcManager.handleIncomingAnswer(fromSocketId, sdp)
    }

    override fun onWebRtcIce(payload: JSONObject) {
        val fromSocketId = payload.optString("fromSocketId", "")
        val candObj = payload.optJSONObject("candidate") ?: return
        val sdpMid = candObj.optString("sdpMid", "0")
        val sdpMLineIndex = candObj.optInt("sdpMLineIndex", 0)
        val candidate = candObj.optString("candidate", "")
        if (fromSocketId.isBlank() || candidate.isBlank()) return
        webRtcManager.handleIncomingIceCandidate(fromSocketId, sdpMid, sdpMLineIndex, candidate)
    }

    override fun onSosCreated(payload: JSONObject) {
        val alertObj = payload.optJSONObject("alert") ?: return
        val alert = SosAlert.fromServerJson(alertObj) ?: return
        removeFromPendingSos(alert.alertId)
        upsertSosAlert(alert)
    }

    override fun onSosAlert(payload: JSONObject) {
        val alertObj = payload.optJSONObject("alert") ?: return
        val alert = SosAlert.fromServerJson(alertObj) ?: return
        upsertSosAlert(alert)
        notifyIfNewIncomingActiveAlert(alert)
    }

    override fun onSosAcknowledged(payload: JSONObject) {
        val alertObj = payload.optJSONObject("alert") ?: return
        val alert = SosAlert.fromServerJson(alertObj) ?: return
        upsertSosAlert(alert)
        mergeServerAckReads(listOf(alert))
        if (alert.hasAcknowledged(deviceId)) {
            sosAlertNotifier.stopEmergencyFeedback()
            sosAlertNotifier.cancelNotification(alert.alertId)
        }
    }

    override fun onSosAckRead(payload: JSONObject) {
        val alertObj = payload.optJSONObject("alert") ?: return
        val alert = SosAlert.fromServerJson(alertObj) ?: return
        upsertSosAlert(alert)
        mergeServerAckReads(listOf(alert))
    }

    private fun mergeServerAckReads(alerts: List<SosAlert>) {
        var changed = false
        val updatedMap = _readSosAckMap.value.toMutableMap()
        for (a in alerts) {
            val serverReadAt = a.ackReadByDevice[deviceId] ?: 0L
            val localReadAt = updatedMap[a.alertId] ?: 0L
            if (serverReadAt > localReadAt) {
                updatedMap[a.alertId] = serverReadAt
                changed = true
            }
        }
        if (changed) {
            _readSosAckMap.value = updatedMap
            serverPrefs.saveReadSosAckMap(updatedMap)
        }
    }

    override fun onSosResolved(payload: JSONObject) {
        val alertObj = payload.optJSONObject("alert") ?: return
        val alert = SosAlert.fromServerJson(alertObj) ?: return
        Log.i(TAG_SOS, "onSosResolved alertId=${alert.alertId} by=${alert.resolvedByDeviceId ?: "unknown"}")
        upsertSosAlert(alert)
        if (alert.senderDeviceId != deviceId) {
            _photoStatusNotice.value =
                "${alert.category.label} SOS resolved by ${alert.resolvedByName ?: alert.senderName}."
        }
    }

    override fun onSosSync(payload: JSONObject) {
        val arr = payload.optJSONArray("alerts") ?: return
        val serverAlerts = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                SosAlert.fromServerJson(obj)?.let { add(it) }
            }
        }
        val resolvedFromServer = serverAlerts.filter { it.status == SosStatus.RESOLVED }
        val resolvedIds = resolvedFromServer.map { it.alertId }.toSet()
        resolvedFromServer.forEach { resolved ->
            removeFromPendingSos(resolved.alertId)
            sosAlertNotifier.cancelNotification(resolved.alertId)
            synchronized(notifiedSosAlertIds) {
                notifiedSosAlertIds.add(resolved.alertId)
            }
            if (_incomingSosPopup.value?.alertId == resolved.alertId) {
                _incomingSosPopup.value = null
            }
        }

        val openServerAlerts = serverAlerts.filter { it.status != SosStatus.RESOLVED }
        val pendingSnapshot = synchronized(pendingSosQueue) {
            pendingSosQueue.filter { it.status != SosStatus.RESOLVED && !resolvedIds.contains(it.alertId) }
        }
        val openServerIds = openServerAlerts.map { it.alertId }.toSet()
        val combinedOpen = openServerAlerts + pendingSnapshot.filterNot { openServerIds.contains(it.alertId) }

        _sosAlerts.value = sortSosAlerts(combinedOpen)
        _resolvedSosAlerts.value = resolvedFromServer.sortedByDescending { it.resolvedAt ?: it.createdAt }
        mergeServerAckReads(combinedOpen + resolvedFromServer)
        openServerAlerts.forEach { downloadSosAttachments(it) }

        val unackedIncoming = openServerAlerts.firstOrNull {
            it.status == SosStatus.ACTIVE &&
                it.senderDeviceId != deviceId &&
                !it.hasAcknowledged(deviceId)
        }
        if (unackedIncoming != null) {
            notifyIfNewIncomingActiveAlert(unackedIncoming)
        } else if (openServerAlerts.none {
                it.status == SosStatus.ACTIVE &&
                    it.senderDeviceId != deviceId &&
                    !it.hasAcknowledged(deviceId)
            }
        ) {
            sosAlertNotifier.stopEmergencyFeedback()
        }
    }

    // -------------------------------------------------------------------------
    // WebRtcManager.SignalingDelegate
    // -------------------------------------------------------------------------

    override fun sendOffer(targetSocketId: String, sdp: String) {
        socketManager.emitWebRtcOffer(targetSocketId, sdp, activeLiveChannelId)
    }

    override fun sendAnswer(targetSocketId: String, sdp: String) {
        socketManager.emitWebRtcAnswer(targetSocketId, sdp, incomingWebRtcChannelId)
    }

    override fun sendIceCandidate(targetSocketId: String, candidate: IceCandidate) {
        val ch = if (isHoldingLivePtt) activeLiveChannelId else incomingWebRtcChannelId
        socketManager.emitWebRtcIce(
            targetSocketId = targetSocketId,
            sdpMid = candidate.sdpMid ?: "0",
            sdpMLineIndex = candidate.sdpMLineIndex,
            candidate = candidate.sdp,
            channelId = ch
        )
    }

    override fun onIceConnectionStateChanged(peerSocketId: String, stateLabel: String) {
        if (stateLabel == "failed") {
            statsPollingJob?.cancel()
            statsPollingJob = null
            _livePttState.value = LivePttState.ConnectionFailed(
                reason = "WebRTC ICE connection failed (check Wi-Fi client isolation)."
            )
            _errorBanner.value = "WebRTC connection failed. Check Wi-Fi network or hotspot isolation."
            return
        }

        val current = _livePttState.value
        when (current) {
            is LivePttState.Transmitting -> {
                _livePttState.value = current.copy(iceState = stateLabel)
            }
            is LivePttState.Listening -> {
                _livePttState.value = current.copy(iceState = stateLabel)
            }
            else -> {}
        }
    }

    override fun onWebRtcError(message: String) {
        _audioLevel.value = 0f
        _errorBanner.value = message
        releaseLivePtt()
    }

    override fun onAudioLevelSample(level: Float) {
        if (_livePttState.value is LivePttState.Transmitting) {
            _audioLevel.value = level
        }
    }

    private fun startStatsPolling() {
        statsPollingJob?.cancel()
        statsPollingJob = repositoryScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(80)
                tickCount += 1
                val s = _livePttState.value
                when (s) {
                    is LivePttState.Listening -> {
                        webRtcManager.sampleInboundAudioLevel { level ->
                            if (_livePttState.value is LivePttState.Listening) {
                                _audioLevel.value = if (_isOutputMuted.value) 0f else level
                            }
                        }
                        if (tickCount % 20 == 0) {
                            webRtcManager.logMediaStats()
                        }
                    }
                    is LivePttState.Transmitting -> {
                        if (tickCount % 20 == 0) {
                            webRtcManager.logMediaStats()
                        }
                    }
                    else -> {
                        _audioLevel.value = 0f
                        break
                    }
                }
            }
        }
    }

    private fun cleanupLivePttOnLinkLoss() {
        isHoldingLivePtt = false
        isAllCallFloorActive = false
        currentFloorSpeakerDeviceId = null
        _audioLevel.value = 0f
        liveTimerJob?.cancel()
        liveTimerJob = null
        statsPollingJob?.cancel()
        statsPollingJob = null
        webRtcManager.stopAllSessions()
    }

    private fun buildPrivateChannelId(devA: String, devB: String): String {
        val sorted = listOf(devA.trim(), devB.trim()).sorted()
        return "$PRIVATE_CHANNEL_PREFIX${sorted[0]}__${sorted[1]}"
    }

    // -------------------------------------------------------------------------
    // Phase 2 Upload / Download Helpers
    // -------------------------------------------------------------------------

    private fun uploadRecordedClip(
        baseUrl: String,
        recordedFile: File,
        durationMs: Long,
        channelId: String = _activeChannelId.value
    ) {
        val clientMessageId = UUID.randomUUID().toString()
        val targetChannelId = channelId.ifBlank { _activeChannelId.value }
        _pttState.value = PttState.Uploading(progressPercent = 0)

        repositoryScope.launch {
            try {
                val uploadResult = voiceHttpClient.uploadVoiceClip(
                    baseServerUrl = baseUrl,
                    audioFile = recordedFile,
                    clientMessageId = clientMessageId,
                    deviceId = deviceId,
                    channelId = targetChannelId,
                    durationMs = durationMs,
                    authToken = serverPrefs.getAuthToken()
                ) { percent ->
                    _pttState.value = PttState.Uploading(progressPercent = percent)
                }

                uploadResult.onSuccess { responseJson ->
                    val msgObj = responseJson.optJSONObject("message")
                    if (msgObj != null) {
                        val serverId = msgObj.optString("messageId", msgObj.optString("id", ""))
                        if (serverId.isNotBlank()) {
                            val cachedCopy = File(voiceCacheDir, "$serverId.m4a")
                            try {
                                recordedFile.copyTo(cachedCopy, overwrite = true)
                            } catch (_: Exception) {
                            }
                        }
                        onVoiceMessage(msgObj)
                    }
                }.onFailure { err ->
                    _errorBanner.value = err.message ?: "Voice upload failed. Check Wi-Fi and try again."
                }
            } finally {
                recordedFile.delete()
                _pttState.value = PttState.Idle
            }
        }
    }

    private fun downloadVoiceClipForMessage(
        messageId: String,
        audioPath: String,
        autoPlayOnReady: Boolean,
        channelId: String = _activeChannelId.value
    ) {
        val baseUrl = currentServerHttpUrl()
        if (baseUrl.isBlank()) {
            updateMessageDownloadState(channelId, messageId, null, VoiceDownloadState.FAILED)
            return
        }

        val fullUrl = resolveServerUrl(baseUrl, audioPath)
        updateMessageDownloadState(channelId, messageId, null, VoiceDownloadState.DOWNLOADING)

        repositoryScope.launch {
            val targetFile = File(voiceCacheDir, "$messageId.m4a")
            val result = voiceHttpClient.downloadVoiceClip(
                fullUrl,
                targetFile,
                deviceId = deviceId,
                authToken = serverPrefs.getAuthToken()
            )

            result.onSuccess { file ->
                updateMessageDownloadState(
                    channelId = channelId,
                    messageId = messageId,
                    localPath = file.absolutePath,
                    downloadState = VoiceDownloadState.READY
                )
                if (autoPlayOnReady) {
                    val msg = synchronized(channelMessagesLock) {
                        messagesByChannel[channelId]?.firstOrNull { it.id == messageId }
                    }
                    if (msg != null) {
                        voicePlayerManager.togglePlayback(
                            messageId = msg.id,
                            localFilePath = file.absolutePath,
                            fallbackDurationMs = msg.durationMs
                        ) { err ->
                            _errorBanner.value = err
                        }
                    }
                }
            }.onFailure {
                updateMessageDownloadState(channelId, messageId, null, VoiceDownloadState.FAILED)
                if (autoPlayOnReady) {
                    _errorBanner.value = "Unable to download voice clip. Tap clip to retry."
                }
            }
        }
    }

    private fun updateMessageDownloadState(
        channelId: String,
        messageId: String,
        localPath: String?,
        downloadState: VoiceDownloadState
    ) {
        synchronized(channelMessagesLock) {
            val current = messagesByChannel[channelId] ?: return
            val updated = current.map { item ->
                if (item.id == messageId) {
                    item.copy(
                        localAudioPath = localPath ?: item.localAudioPath,
                        downloadState = downloadState
                    )
                } else {
                    item
                }
            }
            messagesByChannel[channelId] = updated
            if (_activeChannelId.value == channelId) {
                _messages.value = updated
            }
        }
    }

    private fun resolveServerUrl(baseUrl: String, pathOrUrl: String): String {
        return if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            pathOrUrl
        } else {
            "${baseUrl.trimEnd('/')}/${pathOrUrl.trimStart('/')}"
        }
    }

    private fun currentServerHttpUrl(): String {
        if (activeServerUrl.isNotBlank()) return activeServerUrl
        val saved = _savedServerAddress.value
        return ServerPrefs.parseServerAddress(saved)?.httpUrl ?: ""
    }

    private fun buildDedupKey(msgDeviceId: String, clientMessageId: String, fallbackId: String): String {
        return if (clientMessageId.isNotBlank()) {
            "$msgDeviceId:$clientMessageId"
        } else {
            fallbackId
        }
    }

    private fun markMessageKeyIfNew(dedupKey: String): Boolean {
        return synchronized(dedupLock) {
            if (seenMessageKeys.contains(dedupKey)) {
                false
            } else {
                seenMessageKeys.add(dedupKey)
                if (seenMessageKeys.size > DEDUP_LIMIT) {
                    val first = seenMessageKeys.first()
                    seenMessageKeys.remove(first)
                }
                true
            }
        }
    }

    private fun updateWifiStatus() {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = if (activeNetwork != null) {
            connectivityManager.getNetworkCapabilities(activeNetwork)
        } else {
            null
        }
        val wifiReady = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        _isWifiAvailable.value = wifiReady
    }

    companion object {
        private const val TAG_PTT = "WALKIE_PTT"
        private const val TAG_SOS = "WALKIE_SOS"
        private const val TAG_PHOTO = "WALKIE_PHOTO"
        private const val TAG_UPLOAD = "WALKIE_UPLOAD"
        private const val TAG_CHAT = "WALKIE_CHAT"
        private const val TAG_CHANNEL = "WALKIE_CHANNEL"
        private const val TAG_DISCOVERY = "WALKIE_DISCOVERY"
        private const val ALL_CALL_CHANNEL_ID = "__all_call__"
        private const val PRIVATE_CHANNEL_PREFIX = "priv:"
        private const val DISCOVERY_COOLDOWN_MS = 5_000L
        private const val FOREGROUND_SYNC_COOLDOWN_MS = 4_000L
        private const val MAX_MESSAGE_LENGTH = 1000
        private const val DEDUP_LIMIT = 500
    }
}
