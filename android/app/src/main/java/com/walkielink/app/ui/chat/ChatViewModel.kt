package com.walkielink.app.ui.chat

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.walkielink.app.WalkieApplication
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
import com.walkielink.app.data.model.PlaybackState
import com.walkielink.app.data.model.PttState
import com.walkielink.app.data.model.RadioBodyPreset
import com.walkielink.app.data.model.RadioBroadcastMode
import com.walkielink.app.data.model.RadioChannelTarget
import com.walkielink.app.data.model.SosAlert
import com.walkielink.app.data.model.SosLocation
import com.walkielink.app.data.model.SosTargetScope
import com.walkielink.app.data.model.VerifiedUserProfile
import com.walkielink.app.data.model.WalkieChannel
import com.walkielink.app.data.repository.SosDraftAttachment
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.io.File

data class ChatUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val messages: List<ChatMessage> = emptyList(),
    val generalMessages: List<ChatMessage> = emptyList(),
    val channelLastMessages: Map<String, ChatMessage> = emptyMap(),
    val savedServerAddress: String = "",
    val savedZone: String = "",
    val deviceId: String = "",
    val isWifiAvailable: Boolean = false,
    val errorBanner: String? = null,
    val photoStatusNotice: String? = null,
    val isSending: Boolean = false,
    val pttState: PttState = PttState.Idle,
    val livePttState: LivePttState = LivePttState.Disconnected,
    val playbackState: PlaybackState = PlaybackState(),
    val audioLevel: Float = 0f,
    val isOutputMuted: Boolean = false,
    val isSpeakerphoneEnabled: Boolean = true,
    val isRadioStandbyOff: Boolean = false,
    val voiceVolumePercent: Int = 70,
    val sosAlerts: List<SosAlert> = emptyList(),
    val resolvedSosAlerts: List<SosAlert> = emptyList(),
    val incomingSosPopup: SosAlert? = null,
    val sosDraftAttachments: List<SosDraftAttachment> = emptyList(),
    val channels: List<WalkieChannel> = emptyList(),
    val activeChannelId: String = "general",
    val knownDevices: List<KnownDevice> = emptyList(),
    val unreadCountsByChannel: Map<String, Int> = emptyMap(),
    val readSosAckMap: Map<String, Long> = emptyMap(),
    val radioBodyPreset: RadioBodyPreset = RadioBodyPreset.INDUSTRIAL_BLACK,
    val radioCustomColorArgb: Int = 0xFF4B3B5E.toInt(),
    val chatThemePreset: ChatThemePreset = ChatThemePreset.MIDNIGHT_DARK,
    val discoveryStatus: DiscoveryStatus = DiscoveryStatus.IDLE,
    val discoveredServers: List<DiscoveredServer> = emptyList(),
    val connectedServerName: String = "",
    val userProfile: VerifiedUserProfile? = null,
    val setupRequired: Boolean = false,
    val adminDirectory: AdminDirectoryState = AdminDirectoryState(),
    val isIdentitySubmitting: Boolean = false,
    val identityError: String? = null,
    val radioMode: RadioBroadcastMode = RadioBroadcastMode.DEPARTMENT,
    val selectedPrivatePeerDeviceId: String? = null,
    val isLoggedOut: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true
) {
    val activeChannel: WalkieChannel?
        get() = channels.firstOrNull { it.channelId == activeChannelId }

    val radioChannelTargets: List<RadioChannelTarget>
        get() = RadioChannelTarget.buildOrderedList(
            channels = channels,
            knownDevices = knownDevices,
            selfDeviceId = deviceId,
            selfUserId = userProfile?.userId
        )

    val activeRadioTarget: RadioChannelTarget?
        get() {
            val targets = radioChannelTargets
            val privId = selectedPrivatePeerDeviceId
            if (!privId.isNullOrBlank()) {
                targets.firstOrNull { it is RadioChannelTarget.Individual && it.peer.deviceId == privId }
                    ?.let { return it }
            }
            return targets.firstOrNull { it is RadioChannelTarget.Department && it.channel.channelId == activeChannelId }
                ?: targets.firstOrNull()
        }
}

private data class IdentityCombineBundle(
    val userProfile: VerifiedUserProfile?,
    val setupRequired: Boolean,
    val adminDirectory: AdminDirectoryState,
    val isSubmitting: Boolean,
    val error: String?
)

private data class SettingsCombineBundle(
    val isLoggedOut: Boolean,
    val notificationsEnabled: Boolean,
    val soundEnabled: Boolean,
    val vibrationEnabled: Boolean,
    val selectedPrivatePeerDeviceId: String?
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as WalkieApplication).chatRepository

    private val coreUiState = combine(
        repository.connectionState,
        repository.messages,
        repository.generalMessages,
        repository.channelLastMessages,
        repository.savedServerAddress,
        repository.savedZone,
        repository.isWifiAvailable,
        repository.errorBanner,
        repository.photoStatusNotice,
        repository.isSending,
        repository.pttState,
        repository.livePttState,
        repository.playbackState,
        repository.audioLevel,
        repository.isOutputMuted,
        repository.isSpeakerphoneEnabled,
        repository.isRadioStandbyOff,
        repository.voiceVolumePercent,
        repository.sosAlerts,
        repository.resolvedSosAlerts,
        repository.incomingSosPopup,
        repository.sosDraftAttachments,
        repository.channels,
        repository.activeChannelId,
        repository.knownDevices,
        repository.unreadCountsByChannel,
        repository.readSosAckMap,
        repository.radioBodyPreset,
        repository.radioCustomColorArgb,
        repository.chatThemePreset,
        repository.discoveryStatus,
        repository.discoveredServers,
        repository.connectedServerName
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        ChatUiState(
            connectionState = values[0] as ConnectionState,
            messages = values[1] as List<ChatMessage>,
            generalMessages = values[2] as List<ChatMessage>,
            channelLastMessages = values[3] as Map<String, ChatMessage>,
            savedServerAddress = values[4] as String,
            savedZone = values[5] as String,
            deviceId = repository.deviceId,
            isWifiAvailable = values[6] as Boolean,
            errorBanner = values[7] as String?,
            photoStatusNotice = values[8] as String?,
            isSending = values[9] as Boolean,
            pttState = values[10] as PttState,
            livePttState = values[11] as LivePttState,
            playbackState = values[12] as PlaybackState,
            audioLevel = values[13] as Float,
            isOutputMuted = values[14] as Boolean,
            isSpeakerphoneEnabled = values[15] as Boolean,
            isRadioStandbyOff = values[16] as Boolean,
            voiceVolumePercent = values[17] as Int,
            sosAlerts = values[18] as List<SosAlert>,
            resolvedSosAlerts = values[19] as List<SosAlert>,
            incomingSosPopup = values[20] as SosAlert?,
            sosDraftAttachments = values[21] as List<SosDraftAttachment>,
            channels = values[22] as List<WalkieChannel>,
            activeChannelId = values[23] as String,
            knownDevices = values[24] as List<KnownDevice>,
            unreadCountsByChannel = values[25] as Map<String, Int>,
            readSosAckMap = values[26] as Map<String, Long>,
            radioBodyPreset = values[27] as RadioBodyPreset,
            radioCustomColorArgb = values[28] as Int,
            chatThemePreset = values[29] as ChatThemePreset,
            discoveryStatus = values[30] as DiscoveryStatus,
            discoveredServers = values[31] as List<DiscoveredServer>,
            connectedServerName = values[32] as String
        )
    }

    private val identityState = combine(
        repository.userProfile,
        repository.setupRequired,
        repository.adminDirectory,
        repository.isIdentitySubmitting,
        repository.identityError,
        repository.radioMode
    ) { values ->
        val profile = values[0] as VerifiedUserProfile?
        val setupRequired = values[1] as Boolean
        val directory = values[2] as AdminDirectoryState
        val isSubmitting = values[3] as Boolean
        val error = values[4] as String?
        val mode = values[5] as RadioBroadcastMode
        Pair(
            IdentityCombineBundle(
                userProfile = profile,
                setupRequired = setupRequired,
                adminDirectory = directory,
                isSubmitting = isSubmitting,
                error = error
            ),
            mode
        )
    }

    private val settingsState = combine(
        repository.isLoggedOut,
        repository.notificationsEnabled,
        repository.soundEnabled,
        repository.vibrationEnabled,
        repository.selectedPrivatePeerDeviceId
    ) { loggedOut, notify, sound, vibrate, privatePeer ->
        SettingsCombineBundle(
            isLoggedOut = loggedOut,
            notificationsEnabled = notify,
            soundEnabled = sound,
            vibrationEnabled = vibrate,
            selectedPrivatePeerDeviceId = privatePeer
        )
    }

    val uiState: StateFlow<ChatUiState> = combine(coreUiState, identityState, settingsState) { core, (id, mode), cfg ->
        core.copy(
            userProfile = id.userProfile,
            setupRequired = id.setupRequired,
            adminDirectory = id.adminDirectory,
            isIdentitySubmitting = id.isSubmitting,
            identityError = id.error,
            radioMode = mode,
            selectedPrivatePeerDeviceId = cfg.selectedPrivatePeerDeviceId,
            isLoggedOut = cfg.isLoggedOut,
            notificationsEnabled = cfg.notificationsEnabled,
            soundEnabled = cfg.soundEnabled,
            vibrationEnabled = cfg.vibrationEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState(
            savedServerAddress = repository.savedServerAddress.value,
            savedZone = repository.savedZone.value,
            deviceId = repository.deviceId,
            isWifiAvailable = repository.isWifiAvailable.value,
            sosAlerts = repository.sosAlerts.value,
            resolvedSosAlerts = repository.resolvedSosAlerts.value,
            channels = repository.channels.value,
            activeChannelId = repository.activeChannelId.value,
            discoveryStatus = repository.discoveryStatus.value,
            discoveredServers = repository.discoveredServers.value,
            connectedServerName = repository.connectedServerName.value,
            userProfile = repository.userProfile.value,
            setupRequired = repository.setupRequired.value,
            isLoggedOut = repository.isLoggedOut.value,
            notificationsEnabled = repository.notificationsEnabled.value,
            soundEnabled = repository.soundEnabled.value,
            vibrationEnabled = repository.vibrationEnabled.value
        )
    )

    fun onAppForegrounded() = repository.onAppForegrounded()
    fun onAppBackgrounded() = repository.onAppBackgrounded()
    fun releaseTouchHoldOnBackground() = repository.releaseTouchHoldOnBackground()

    fun retryDiscovery() = repository.discoverAndAutoConnect(forceScan = true, reason = "user_retry")
    fun selectDiscoveredServer(server: DiscoveredServer) = repository.connectToDiscoveredServer(server)
    fun connect(address: String) = repository.connect(address)
    fun disconnect() = repository.disconnect()
    fun sendMessage(text: String, channelId: String? = null) =
        if (channelId != null) repository.sendMessage(text, channelId) else repository.sendMessage(text)
    fun clearChannelUnread(channelId: String) = repository.clearChannelUnread(channelId)
    fun updateActiveChatViewport(viewingMessagesAtBottom: Boolean, viewingGroupChannelAtBottom: String?) =
        repository.updateActiveChatViewport(viewingMessagesAtBottom, viewingGroupChannelAtBottom)

    fun applyAppearance(
        radioPreset: RadioBodyPreset,
        customColorArgb: Int,
        chatTheme: ChatThemePreset
    ) = repository.applyAppearance(radioPreset, customColorArgb, chatTheme)

    fun markSosAckRead(alertId: String) = repository.markSosAckRead(alertId)

    fun toggleOutputMute() = repository.toggleOutputMute()
    fun toggleSpeakerphone() = repository.toggleSpeakerphone()
    fun toggleRadioPower() = repository.toggleRadioPower()
    fun adjustVoiceVolume(stepDirection: Int) = repository.adjustVoiceVolume(stepDirection)

    fun refreshChannels() = repository.refreshChannels()
    fun selectOrJoinChannel(channelId: String, requestOnly: Boolean = false) =
        repository.selectOrJoinChannel(channelId, requestOnly)
    fun createChannel(
        channelName: String,
        description: String,
        channelType: ChannelType,
        memberDeviceIds: List<String>,
        onComplete: (Boolean, String?) -> Unit
    ) = repository.createChannel(channelName, description, channelType, memberDeviceIds, onComplete)
    fun renameOrUpdateChannel(
        channelId: String,
        newName: String? = null,
        newDescription: String? = null,
        archive: Boolean = false,
        onComplete: (Boolean, String?) -> Unit
    ) = repository.renameOrUpdateChannel(channelId, newName, newDescription, archive, onComplete)
    fun leaveChannel(channelId: String, onComplete: (Boolean, String?) -> Unit = { _, _ -> }) =
        repository.leaveChannel(channelId, onComplete)
    fun manageChannelMember(
        channelId: String,
        action: String,
        targetDeviceId: String,
        role: String = "MEMBER",
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) = repository.manageChannelMember(channelId, action, targetDeviceId, role, onComplete)

    fun setRadioMode(mode: RadioBroadcastMode) = repository.setRadioMode(mode)
    fun cycleRadioChannel(delta: Int) = repository.cycleRadioChannel(delta)
    fun selectRadioChannelTarget(target: RadioChannelTarget) = repository.selectRadioChannelTarget(target)
    fun selectPrivatePeerByDeviceId(deviceId: String) {
        val target = uiState.value.radioChannelTargets
            .filterIsInstance<RadioChannelTarget.Individual>()
            .firstOrNull { it.peer.deviceId == deviceId }
        if (target != null) {
            repository.selectRadioChannelTarget(target)
        }
    }
    fun startLivePttRequest(forceDepartment: Boolean = false) =
        repository.startLivePttRequest(forceDepartment = forceDepartment)
    fun releaseLivePtt() = repository.releaseLivePtt()

    fun startVoiceRecording() = repository.startVoiceRecording()
    fun stopAndSendVoiceRecording(channelId: String? = null) =
        if (channelId != null) {
            repository.stopAndSendVoiceRecording(channelId)
        } else {
            repository.stopAndSendVoiceRecording()
        }
    fun cancelVoiceRecording() = repository.cancelVoiceRecording()
    fun toggleVoicePlayback(message: ChatMessage) = repository.toggleVoicePlayback(message)
    fun stopVoicePlayback() = repository.stopVoicePlayback()

    fun createCameraCaptureUri(): Pair<Uri, File> = repository.photoProcessor.createCameraCaptureUri()
    fun sendChatPhoto(sourceUri: Uri, caption: String, channelId: String? = null) =
        if (channelId != null) {
            repository.sendChatPhoto(sourceUri, caption, channelId)
        } else {
            repository.sendChatPhoto(sourceUri, caption)
        }
    fun retryPhotoUpload(message: ChatMessage) = repository.retryPhotoUpload(message)
    fun retryPhotoDownload(message: ChatMessage) = repository.retryPhotoDownload(message)
    fun ensureFullPhotoDownloaded(message: ChatMessage, onReady: (String?) -> Unit) =
        repository.ensureFullPhotoDownloaded(message, onReady)
    fun savePhotoToGallery(filePath: String?, mimeType: String?) =
        repository.savePhotoToGallery(filePath, mimeType)
    fun clearPhotoStatusNotice() = repository.clearPhotoStatusNotice()

    fun addSosDraftPhoto(uri: Uri) = repository.addSosDraftPhoto(uri)
    fun removeSosDraftPhoto(localId: String) = repository.removeSosDraftPhoto(localId)
    fun clearSosDraftPhotos() = repository.clearSosDraftPhotos()

    fun hasLocationPermission(): Boolean = repository.sosLocationHelper.hasLocationPermission()
    fun hasNotificationPermission(): Boolean = repository.sosAlertNotifier.hasNotificationPermission()
    fun captureLocationForSos(onUpdate: (SosLocation) -> Unit) =
        repository.sosLocationHelper.captureNonBlockingLocation(onUpdate)
    fun triggerSosAlert(
        category: EmergencyCategory,
        zone: String,
        description: String,
        location: SosLocation,
        targetScope: SosTargetScope = SosTargetScope.ALL
    ) = repository.triggerSosAlert(category, zone, description, location, targetScope)
    fun acknowledgeSosAlert(alertId: String) = repository.acknowledgeSosAlert(alertId)
    fun resolveSosAlert(alertId: String, resolutionNote: String) =
        repository.resolveSosAlert(alertId, resolutionNote)
    fun dismissIncomingSosPopup() = repository.dismissIncomingSosPopup()
    fun syncSosAlerts() = repository.syncSosAlerts()

    fun reportError(message: String) = repository.reportError(message)
    fun dismissError() = repository.clearError()

    fun clearIdentityError() = repository.clearIdentityError()
    fun refreshIdentityStatus() = repository.refreshIdentityStatus()
    fun setupSuperAdmin(
        setupSecret: String,
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String = "",
        onComplete: (Boolean, String?) -> Unit
    ) = repository.setupSuperAdmin(setupSecret, fullName, employeeId, department, designation, password, onComplete)

    fun registerUserProfile(
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String = "",
        onComplete: (Boolean, String?) -> Unit
    ) = repository.registerUserProfile(fullName, employeeId, department, designation, password, onComplete)

    fun loginAccount(
        employeeId: String,
        password: String,
        onComplete: (Boolean, String?) -> Unit
    ) = repository.loginAccount(employeeId, password, onComplete)

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        onComplete: (Boolean, String?) -> Unit
    ) = repository.changePassword(currentPassword, newPassword, onComplete)

    fun logoutAccount(onComplete: () -> Unit = {}) = repository.logoutAccount(onComplete)

    fun setNotificationsEnabled(enabled: Boolean) = repository.setNotificationsEnabled(enabled)
    fun setSoundEnabled(enabled: Boolean) = repository.setSoundEnabled(enabled)
    fun setVibrationEnabled(enabled: Boolean) = repository.setVibrationEnabled(enabled)

    fun refreshAdminDirectory() = repository.refreshAdminDirectory()
    fun enrollEmployee(
        employeeId: String,
        fullName: String,
        department: String,
        designation: String,
        onComplete: (Boolean, String?) -> Unit
    ) = repository.enrollEmployee(employeeId, fullName, department, designation, onComplete)

    fun verifyPendingUser(
        targetDeviceId: String,
        approve: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) = repository.verifyPendingUser(targetDeviceId, approve, onComplete)

    fun assignDepartmentAdmin(
        channelId: String,
        targetDeviceId: String,
        assign: Boolean,
        transfer: Boolean = false,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) = repository.assignDepartmentAdmin(channelId, targetDeviceId, assign, transfer, onComplete)

    fun revokeUserAccess(
        targetDeviceId: String,
        revoke: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) = repository.revokeUserAccess(targetDeviceId, revoke, onComplete)

    fun setAllCallPermission(
        targetDeviceId: String,
        enabled: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) = repository.setAllCallPermission(targetDeviceId, enabled, onComplete)
}
