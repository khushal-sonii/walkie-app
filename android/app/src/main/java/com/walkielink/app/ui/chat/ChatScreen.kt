package com.walkielink.app.ui.chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.walkielink.app.data.model.ChatMessage
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.DiscoveryStatus
import com.walkielink.app.data.model.GlobalRole
import com.walkielink.app.data.model.SosLocation
import com.walkielink.app.data.model.SosStatus
import com.walkielink.app.ui.channel.ChannelDetailDialog
import com.walkielink.app.ui.channel.CreateChannelDialog
import com.walkielink.app.ui.identity.AccountAuthScreen
import com.walkielink.app.ui.identity.ChangePasswordDialog
import com.walkielink.app.ui.identity.SuperAdminConsoleDialog
import com.walkielink.app.ui.identity.VerifiedProfileDialog
import com.walkielink.app.ui.settings.SettingsScreen
import com.walkielink.app.ui.chat.components.ServerConnectionDialog
import com.walkielink.app.ui.chat.components.ServerSelectionDialog
import com.walkielink.app.ui.groups.GroupsScreen
import com.walkielink.app.ui.media.FullScreenPhotoDialog
import com.walkielink.app.ui.media.FullScreenPhotoPayload
import com.walkielink.app.ui.media.PhotoPreviewDialog
import com.walkielink.app.ui.media.PhotoSourcePickerDialog
import com.walkielink.app.ui.messages.MessagesScreen
import com.walkielink.app.ui.navigation.FloatingTabDock
import com.walkielink.app.ui.navigation.WalkieTab
import com.walkielink.app.ui.radio.RadioScreen
import com.walkielink.app.ui.sos.ActiveEmergencyBanner
import com.walkielink.app.ui.sos.SosDetailDialog
import com.walkielink.app.ui.sos.SosHistoryDialog
import com.walkielink.app.ui.sos.SosIncomingAlertDialog
import com.walkielink.app.ui.sos.SosTriggerDialog
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AckGreenSurface
import com.walkielink.app.ui.theme.AppearanceSettingsDialog
import com.walkielink.app.ui.theme.BgObsidianDeep
import com.walkielink.app.ui.theme.BgObsidianMid
import com.walkielink.app.ui.theme.BgObsidianTop
import com.walkielink.app.ui.theme.ErrorBorder
import com.walkielink.app.ui.theme.ErrorSurface
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextPrimary
import java.io.File

private enum class PhotoPickTarget {
    CHAT_GENERAL,
    CHAT_GROUP,
    SOS
}

@Composable
fun ChatScreen(
    viewModel: ChatViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    var selectedTab by rememberSaveable { mutableStateOf(WalkieTab.RADIO) }
    var inGroupChat by rememberSaveable { mutableStateOf(false) }
    var viewingMessagesAtBottom by remember { mutableStateOf(false) }
    var viewingGroupChannelAtBottom by remember { mutableStateOf<String?>(null) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var appearanceInitialSection by rememberSaveable { mutableIntStateOf(0) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(viewModel.hasLocationPermission())
    }
    var showOpenSettingsHint by remember { mutableStateOf(false) }

    // Modals & pickers
    var showSosTriggerDialog by remember { mutableStateOf(false) }
    var showSosHistoryDialog by remember { mutableStateOf(false) }
    var showCreateChannelDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showAdminConsoleDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showAccountLoginDialog by remember { mutableStateOf(false) }
    var showServerConnectionDialog by remember { mutableStateOf(false) }
    var showServerPickerDialog by remember { mutableStateOf(false) }
    var dismissedMultiServerDialog by remember { mutableStateOf(false) }
    var inspectingChannelId by remember { mutableStateOf<String?>(null) }
    var selectedAlertId by remember { mutableStateOf<String?>(null) }
    var inspectingResolvedAuditId by remember { mutableStateOf<String?>(null) }
    var capturedSosLocation by remember { mutableStateOf(SosLocation()) }
    var activePhotoPickerTarget by remember { mutableStateOf<PhotoPickTarget?>(null) }
    var pendingPhotoPickTarget by rememberSaveable { mutableStateOf(PhotoPickTarget.CHAT_GENERAL) }
    var pendingPhotoChannelId by rememberSaveable { mutableStateOf("general") }
    var pendingChatPhotoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var fullScreenPhoto by remember { mutableStateOf<FullScreenPhotoPayload?>(null) }
    var pendingSavePhotoRequest by remember { mutableStateOf<Pair<String, String>?>(null) }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        Log.i("WALKIE_PHOTO", "Gallery picked uri=$uri target=$pendingPhotoPickTarget")
        when (pendingPhotoPickTarget) {
            PhotoPickTarget.CHAT_GENERAL -> {
                pendingPhotoChannelId = "general"
                pendingChatPhotoUriString = uri.toString()
            }
            PhotoPickTarget.CHAT_GROUP -> {
                pendingPhotoChannelId = state.activeChannelId
                pendingChatPhotoUriString = uri.toString()
            }
            PhotoPickTarget.SOS -> viewModel.addSosDraftPhoto(uri)
        }
    }

    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUriStr = pendingCameraUriString
        val capturedPath = pendingCameraFilePath
        pendingCameraUriString = null
        pendingCameraFilePath = null
        if (!success || capturedUriStr.isNullOrBlank()) {
            capturedPath?.let { File(it).delete() }
            return@rememberLauncherForActivityResult
        }
        val capturedUri = Uri.parse(capturedUriStr)
        Log.i("WALKIE_PHOTO", "Camera captured uri=$capturedUri target=$pendingPhotoPickTarget")
        when (pendingPhotoPickTarget) {
            PhotoPickTarget.CHAT_GENERAL -> {
                pendingPhotoChannelId = "general"
                pendingChatPhotoUriString = capturedUri.toString()
            }
            PhotoPickTarget.CHAT_GROUP -> {
                pendingPhotoChannelId = state.activeChannelId
                pendingChatPhotoUriString = capturedUri.toString()
            }
            PhotoPickTarget.SOS -> viewModel.addSosDraftPhoto(capturedUri)
        }
    }

    val saveStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingSavePhotoRequest
        pendingSavePhotoRequest = null
        if (granted && req != null) {
            viewModel.savePhotoToGallery(req.first, req.second)
        } else if (!granted) {
            viewModel.reportError("Storage permission is required to save photos on Android 8/9.")
        }
    }

    fun requestSavePhotoToGallery(filePath: String, mimeType: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            viewModel.savePhotoToGallery(filePath, mimeType)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.savePhotoToGallery(filePath, mimeType)
        } else {
            pendingSavePhotoRequest = filePath to mimeType
            saveStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            showOpenSettingsHint = false
            viewModel.dismissError()
        } else {
            val activity = context.findActivity()
            val permanentlyDenied = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.RECORD_AUDIO
                )
            showOpenSettingsHint = permanentlyDenied
            viewModel.reportError(
                if (permanentlyDenied) {
                    "Microphone access denied. Enable Microphone permission in App Settings to use Push-to-Talk."
                } else {
                    "Microphone permission is required for Push-to-Talk."
                }
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Notification denial still allows in-app SOS alerts */ }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        if (granted) {
            viewModel.captureLocationForSos { loc -> capturedSosLocation = loc }
        } else {
            capturedSosLocation = SosLocation(statusLabel = "Location permission denied (manual zone only)")
        }
    }

    // Request POST_NOTIFICATIONS once on API 33+ so SOS & background message alerts appear
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !viewModel.hasNotificationPermission()
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Keep view-accurate unread tracking strictly tied to actually viewing bottom of Messages / Group Chat
    LaunchedEffect(selectedTab, viewingMessagesAtBottom, viewingGroupChannelAtBottom) {
        viewModel.updateActiveChatViewport(
            viewingMessagesAtBottom = (selectedTab == WalkieTab.MESSAGES) && viewingMessagesAtBottom,
            viewingGroupChannelAtBottom = if (selectedTab == WalkieTab.GROUPS && inGroupChat) {
                viewingGroupChannelAtBottom
            } else {
                null
            }
        )
    }

    // Foreground service keeps background Socket.IO, SOS, and incoming live audio running;
    // ON_STOP only releases any in-flight UI touch hold safely so mic never stays stuck.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_RESUME -> {
                    val micGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    hasMicPermission = micGranted
                    hasLocationPermission = viewModel.hasLocationPermission()
                    if (micGranted) showOpenSettingsHint = false
                    viewModel.onAppForegrounded()
                }
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val activeError = state.errorBanner ?: (state.connectionState as? ConnectionState.Error)?.message
    val isConnected = state.connectionState is ConnectionState.Connected
    val openSosAlerts = state.sosAlerts.filter { it.status != SosStatus.RESOLVED }
    // Show banner ONLY for ACTIVE emergencies or ACKNOWLEDGED alerts whose latest ack hasn't been read by this device
    val bannerSosAlerts = remember(openSosAlerts, state.deviceId, state.readSosAckMap) {
        openSosAlerts.filter { alert ->
            when (alert.status) {
                SosStatus.ACTIVE -> true
                SosStatus.ACKNOWLEDGED -> !alert.hasDeviceReadAcknowledgements(
                    deviceId = state.deviceId,
                    localReadAt = state.readSosAckMap[alert.alertId] ?: 0L
                )
                SosStatus.RESOLVED -> false
            }
        }
    }
    val primaryOpenSos = bannerSosAlerts.firstOrNull()

    // Auto-dismiss active SOS dialog once resolved on server
    LaunchedEffect(state.sosAlerts) {
        val currentId = selectedAlertId
        if (currentId != null && state.sosAlerts.none { it.alertId == currentId }) {
            selectedAlertId = null
        }
    }

    val selectedAlert = selectedAlertId?.let { id ->
        state.sosAlerts.firstOrNull { it.alertId == id }
    } ?: inspectingResolvedAuditId?.let { id ->
        state.resolvedSosAlerts.firstOrNull { it.alertId == id }
    }

    // Automatically show server chooser if multiple servers are found while disconnected
    LaunchedEffect(state.discoveredServers.size, state.connectionState) {
        if (state.discoveredServers.size > 1 &&
            state.connectionState !is ConnectionState.Connected &&
            !dismissedMultiServerDialog
        ) {
            showServerPickerDialog = true
        } else if (state.discoveredServers.size <= 1) {
            dismissedMultiServerDialog = false
        }
    }

    fun openPhotoFullscreen(msg: ChatMessage) {
        val directPath = msg.localImagePath
        if (directPath != null && File(directPath).exists()) {
            fullScreenPhoto = FullScreenPhotoPayload(
                title = if (msg.isFromMe) "Me (${msg.deviceId})" else msg.deviceId,
                subtitle = msg.mimeType ?: "image/jpeg",
                caption = msg.text,
                filePath = directPath,
                mimeType = msg.mimeType ?: "image/jpeg"
            )
        } else {
            viewModel.ensureFullPhotoDownloaded(msg) { readyPath ->
                val resolved = readyPath ?: msg.localThumbnailPath
                if (!resolved.isNullOrBlank()) {
                    fullScreenPhoto = FullScreenPhotoPayload(
                        title = if (msg.isFromMe) "Me (${msg.deviceId})" else msg.deviceId,
                        subtitle = msg.mimeType ?: "image/jpeg",
                        caption = msg.text,
                        filePath = resolved,
                        mimeType = msg.mimeType ?: "image/jpeg"
                    )
                }
            }
        }
    }

    val openSosTriggerFlow = {
        viewModel.captureLocationForSos { loc -> capturedSosLocation = loc }
        showSosTriggerDialog = true
    }

    val generalUnread = state.unreadCountsByChannel["general"] ?: 0
    val groupsUnread = state.unreadCountsByChannel
        .filterKeys { it != "general" }
        .values
        .sum()

    val rootBackgroundModifier = if (selectedTab != WalkieTab.RADIO && state.chatThemePreset.isLight) {
        Modifier.background(Color(0xFFE2E8F0))
    } else {
        Modifier.background(
            Brush.verticalGradient(
                colors = listOf(BgObsidianTop, BgObsidianMid, BgObsidianDeep)
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(rootBackgroundModifier)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Global Non-Intrusive Critical Banners (SOS / Error / Photo Notice)
            if (primaryOpenSos != null) {
                ActiveEmergencyBanner(
                    activeAlert = primaryOpenSos,
                    openCount = bannerSosAlerts.size,
                    onClick = { selectedAlertId = primaryOpenSos.alertId }
                )
            }
            if (!activeError.isNullOrBlank()) {
                ErrorStatusBanner(
                    message = activeError,
                    showSettingsAction = showOpenSettingsHint,
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    },
                    onDismiss = {
                        showOpenSettingsHint = false
                        viewModel.dismissError()
                    }
                )
            }
            val notice = state.photoStatusNotice
            if (!notice.isNullOrBlank()) {
                PhotoNoticeBanner(
                    message = notice,
                    onDismiss = viewModel::clearPhotoStatusNotice
                )
            }

            val incomingAllCall = (state.livePttState as? com.walkielink.app.data.model.LivePttState.Listening)
                ?.takeIf { it.isAllCall }
            if (incomingAllCall != null) {
                val speakerTitle = incomingAllCall.speakerDisplayName.ifBlank { incomingAllCall.speakerDeviceId }
                AllCallLiveBanner(
                    speakerName = speakerTitle,
                    isMuted = state.isOutputMuted,
                    onToggleMute = viewModel::toggleOutputMute
                )
            }

            val incomingPrivate = (state.livePttState as? com.walkielink.app.data.model.LivePttState.Listening)
                ?.takeIf { it.isPrivate }
            if (incomingPrivate != null) {
                val callerTitle = incomingPrivate.speakerDisplayName.ifBlank { incomingPrivate.speakerDeviceId }
                PrivateCallLiveBanner(
                    speakerName = callerTitle,
                    employeeId = incomingPrivate.peerEmployeeId,
                    department = incomingPrivate.peerDepartment,
                    isMuted = state.isOutputMuted,
                    onToggleMute = viewModel::toggleOutputMute,
                    onSwitchToRadio = {
                        viewModel.selectPrivatePeerByDeviceId(incomingPrivate.speakerDeviceId)
                        selectedTab = WalkieTab.RADIO
                    },
                    showSwitchToRadio = selectedTab != WalkieTab.RADIO
                )
            }

            // Primary 3-Tab Content Surface
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = if (isImeVisible) 4.dp else 74.dp)
            ) {
                when (selectedTab) {
                    WalkieTab.RADIO -> {
                        RadioScreen(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onStartLivePtt = { viewModel.startLivePttRequest(forceDepartment = false) },
                            onReleaseLivePtt = viewModel::releaseLivePtt,
                            onSelectRadioMode = viewModel::setRadioMode,
                            onCycleChannel = viewModel::cycleRadioChannel,
                            onAdjustVolume = viewModel::adjustVoiceVolume,
                            onToggleMute = viewModel::toggleOutputMute,
                            onToggleSpeakerphone = viewModel::toggleSpeakerphone,
                            onTogglePower = viewModel::toggleRadioPower,
                            onOpenSosTrigger = openSosTriggerFlow,
                            onOpenSosHistory = {
                                if (isConnected) viewModel.syncSosAlerts()
                                showSosHistoryDialog = true
                            },
                            onOpenServerSheet = { showServerConnectionDialog = true },
                            onOpenAppearance = {
                                appearanceInitialSection = 0
                                showAppearanceDialog = true
                            },
                            onShowError = viewModel::reportError
                        )
                    }

                    WalkieTab.MESSAGES -> {
                        MessagesScreen(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onSendGeneralText = { text ->
                                viewModel.sendMessage(text, channelId = "general")
                            },
                            onStartClipRecording = viewModel::startVoiceRecording,
                            onStopAndSendGeneralClip = {
                                viewModel.stopAndSendVoiceRecording(channelId = "general")
                            },
                            onCancelClipRecording = viewModel::cancelVoiceRecording,
                            onOpenGeneralPhotoPicker = {
                                activePhotoPickerTarget = PhotoPickTarget.CHAT_GENERAL
                            },
                            onToggleVoicePlayback = viewModel::toggleVoicePlayback,
                            onOpenPhoto = ::openPhotoFullscreen,
                            onRetryPhoto = { msg ->
                                if (msg.photoTransferState == com.walkielink.app.data.model.PhotoTransferState.UPLOAD_FAILED) {
                                    viewModel.retryPhotoUpload(msg)
                                } else {
                                    viewModel.retryPhotoDownload(msg)
                                }
                            },
                            onOpenServerSheet = { showServerConnectionDialog = true },
                            onOpenAppearance = {
                                appearanceInitialSection = 1
                                showAppearanceDialog = true
                            },
                            onOpenSosTrigger = openSosTriggerFlow,
                            onOpenSosHistory = {
                                if (isConnected) viewModel.syncSosAlerts()
                                showSosHistoryDialog = true
                            },
                            onViewportBottomChanged = { atBottom ->
                                viewingMessagesAtBottom = atBottom
                            }
                        )
                    }

                    WalkieTab.GROUPS -> {
                        GroupsScreen(
                            state = state,
                            inGroupChat = inGroupChat,
                            onEnterGroupChat = { ch ->
                                if (ch.isMember || ch.channelId == "general") {
                                    viewModel.selectOrJoinChannel(ch.channelId, requestOnly = false)
                                    inGroupChat = true
                                } else {
                                    viewModel.selectOrJoinChannel(ch.channelId, requestOnly = false)
                                }
                            },
                            onExitGroupChat = { inGroupChat = false },
                            onOpenCreateGroup = { showCreateChannelDialog = true },
                            onOpenChannelDetails = { chId ->
                                if (isConnected) viewModel.refreshChannels()
                                inspectingChannelId = chId
                            },
                            onOpenProfileDialog = {
                                if (isConnected) viewModel.refreshIdentityStatus()
                                showProfileDialog = true
                            },
                            onOpenAdminConsole = {
                                if (isConnected) viewModel.refreshAdminDirectory()
                                showAdminConsoleDialog = true
                            },
                            onOpenAppearance = {
                                appearanceInitialSection = 1
                                showAppearanceDialog = true
                            },
                            onRefreshChannels = viewModel::refreshChannels,
                            hasMicPermission = hasMicPermission,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onStartLivePtt = { viewModel.startLivePttRequest(forceDepartment = true) },
                            onReleaseLivePtt = viewModel::releaseLivePtt,
                            onStartClipRecording = viewModel::startVoiceRecording,
                            onStopAndSendGroupClip = {
                                viewModel.stopAndSendVoiceRecording(channelId = state.activeChannelId)
                            },
                            onCancelClipRecording = viewModel::cancelVoiceRecording,
                            onOpenGroupPhotoPicker = {
                                activePhotoPickerTarget = PhotoPickTarget.CHAT_GROUP
                            },
                            onSendGroupMessage = { text ->
                                viewModel.sendMessage(text, channelId = state.activeChannelId)
                            },
                            onToggleVoicePlayback = viewModel::toggleVoicePlayback,
                            onOpenPhoto = ::openPhotoFullscreen,
                            onRetryPhoto = { msg ->
                                if (msg.photoTransferState == com.walkielink.app.data.model.PhotoTransferState.UPLOAD_FAILED) {
                                    viewModel.retryPhotoUpload(msg)
                                } else {
                                    viewModel.retryPhotoDownload(msg)
                                }
                            },
                            onViewportGroupBottomChanged = { chId ->
                                viewingGroupChannelAtBottom = chId
                            },
                            onShowError = viewModel::reportError
                        )
                    }

                    WalkieTab.SETTINGS -> {
                        SettingsScreen(
                            state = state,
                            hasMicPermission = hasMicPermission,
                            hasNotificationPermission = viewModel.hasNotificationPermission(),
                            onOpenProfileDialog = {
                                if (isConnected) viewModel.refreshIdentityStatus()
                                showProfileDialog = true
                            },
                            onOpenChangePassword = {
                                viewModel.clearIdentityError()
                                showChangePasswordDialog = true
                            },
                            onOpenAccountSwitchLogin = {
                                viewModel.clearIdentityError()
                                showAccountLoginDialog = true
                            },
                            onConfirmLogout = {
                                inGroupChat = false
                                viewModel.logoutAccount {
                                    selectedTab = WalkieTab.RADIO
                                }
                            },
                            onOpenRadioAppearance = {
                                appearanceInitialSection = 0
                                showAppearanceDialog = true
                            },
                            onOpenChatAppearance = {
                                appearanceInitialSection = 1
                                showAppearanceDialog = true
                            },
                            onToggleNotifications = viewModel::setNotificationsEnabled,
                            onToggleSound = viewModel::setSoundEnabled,
                            onToggleVibration = viewModel::setVibrationEnabled,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onOpenAppSystemSettings = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                                context.startActivity(intent)
                            },
                            onOpenAdminConsole = {
                                if (isConnected) viewModel.refreshAdminDirectory()
                                showAdminConsoleDialog = true
                            },
                            onOpenCreateDepartment = {
                                showCreateChannelDialog = true
                            },
                            onInspectManagedChannel = { chId ->
                                if (isConnected) viewModel.refreshChannels()
                                inspectingChannelId = chId
                            },
                            onOpenServerSheet = { showServerConnectionDialog = true }
                        )
                    }
                }
            }
        }

        // Floating 4-Tab Bottom Pill Dock (hides when keyboard opens or signed out)
        AnimatedVisibility(
            visible = !isImeVisible && !state.isLoggedOut && !showAccountLoginDialog,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        ) {
            FloatingTabDock(
                selectedTab = selectedTab,
                onSelectTab = { nextTab ->
                    selectedTab = nextTab
                },
                unreadGeneralCount = generalUnread,
                unreadGroupsCount = groupsUnread,
                chatTheme = state.chatThemePreset
            )
        }

        if (state.isLoggedOut || showAccountLoginDialog) {
            AccountAuthScreen(
                deviceId = state.deviceId,
                serverAddress = state.savedServerAddress,
                setupRequired = state.setupRequired,
                isSubmitting = state.isIdentitySubmitting,
                identityError = state.identityError,
                allowDismiss = !state.isLoggedOut && showAccountLoginDialog,
                onLogin = { empId, pwd ->
                    viewModel.loginAccount(empId, pwd) { ok, _ ->
                        if (ok) {
                            showAccountLoginDialog = false
                            selectedTab = WalkieTab.RADIO
                        }
                    }
                },
                onRegister = { fullName, empId, dept, desig, pwd ->
                    viewModel.registerUserProfile(fullName, empId, dept, desig, pwd) { ok, _ ->
                        if (ok) {
                            showAccountLoginDialog = false
                            selectedTab = WalkieTab.RADIO
                        }
                    }
                },
                onSetupSuperAdmin = { secret, fullName, empId, dept, desig, pwd ->
                    viewModel.setupSuperAdmin(secret, fullName, empId, dept, desig, pwd) { ok, _ ->
                        if (ok) {
                            showAccountLoginDialog = false
                            selectedTab = WalkieTab.RADIO
                        }
                    }
                },
                onOpenServerSheet = { showServerConnectionDialog = true },
                onClearError = viewModel::clearIdentityError,
                onDismiss = {
                    viewModel.clearIdentityError()
                    showAccountLoginDialog = false
                }
            )
        }
    }

    if (showAppearanceDialog) {
        AppearanceSettingsDialog(
            currentRadioPreset = state.radioBodyPreset,
            currentCustomColorArgb = state.radioCustomColorArgb,
            currentChatTheme = state.chatThemePreset,
            initialSection = appearanceInitialSection,
            onApplyAppearance = { radioPreset, customArgb, chatTheme ->
                viewModel.applyAppearance(radioPreset, customArgb, chatTheme)
                showAppearanceDialog = false
            },
            onDismiss = { showAppearanceDialog = false }
        )
    }

    // Shared Phase 2-6 Dialogs & Sheets
    if (showServerConnectionDialog) {
        ServerConnectionDialog(
            savedAddress = state.savedServerAddress,
            connectedServerName = state.connectedServerName,
            connectionState = state.connectionState,
            discoveryStatus = state.discoveryStatus,
            discoveredServers = state.discoveredServers,
            isWifiAvailable = state.isWifiAvailable,
            onRetryDiscovery = {
                dismissedMultiServerDialog = false
                viewModel.retryDiscovery()
            },
            onOpenServerSelection = { showServerPickerDialog = true },
            onConnect = viewModel::connect,
            onDisconnect = viewModel::disconnect,
            onDismiss = { showServerConnectionDialog = false }
        )
    }

    if (showSosTriggerDialog) {
        SosTriggerDialog(
            savedZone = state.savedZone,
            activeChannelName = state.activeChannel?.channelName ?: state.activeChannelId,
            isConnected = isConnected,
            hasLocationPermission = hasLocationPermission,
            locationState = capturedSosLocation,
            draftAttachments = state.sosDraftAttachments,
            onRequestLocationPermission = {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            onRefreshLocation = {
                viewModel.captureLocationForSos { loc -> capturedSosLocation = loc }
            },
            onAddPhoto = { activePhotoPickerTarget = PhotoPickTarget.SOS },
            onRemovePhoto = viewModel::removeSosDraftPhoto,
            onConfirmSendSos = { category, zone, desc, loc, scope ->
                viewModel.triggerSosAlert(category, zone, desc, loc, scope)
                showSosTriggerDialog = false
            },
            onDismiss = {
                viewModel.clearSosDraftPhotos()
                showSosTriggerDialog = false
            }
        )
    }

    if (showCreateChannelDialog) {
        CreateChannelDialog(
            currentDeviceId = state.deviceId,
            knownDevices = state.knownDevices,
            onConfirmCreate = { name, desc, type, members ->
                viewModel.createChannel(name, desc, type, members) { ok, _ ->
                    if (ok) {
                        showCreateChannelDialog = false
                        inGroupChat = true
                    }
                }
            },
            onDismiss = { showCreateChannelDialog = false }
        )
    }

    val inspectedChannel = inspectingChannelId?.let { id ->
        state.channels.firstOrNull { it.channelId == id }
    }
    if (inspectedChannel != null) {
        ChannelDetailDialog(
            channel = inspectedChannel,
            currentDeviceId = state.deviceId,
            currentUserRole = state.userProfile?.globalRole ?: GlobalRole.WORKER,
            knownDevices = state.knownDevices,
            isConnected = isConnected,
            onRenameUpdate = { newName, newDesc ->
                viewModel.renameOrUpdateChannel(
                    channelId = inspectedChannel.channelId,
                    newName = newName,
                    newDescription = newDesc
                ) { _, _ -> }
            },
            onArchiveChannel = {
                viewModel.renameOrUpdateChannel(
                    channelId = inspectedChannel.channelId,
                    archive = true
                ) { ok, _ ->
                    if (ok) {
                        inspectingChannelId = null
                        inGroupChat = false
                    }
                }
            },
            onAddMember = { targetId ->
                viewModel.manageChannelMember(inspectedChannel.channelId, "add", targetId)
            },
            onRemoveMember = { targetId ->
                viewModel.manageChannelMember(inspectedChannel.channelId, "remove", targetId)
            },
            onToggleManagerRole = { targetId, promote ->
                viewModel.manageChannelMember(
                    channelId = inspectedChannel.channelId,
                    action = "set_role",
                    targetDeviceId = targetId,
                    role = if (promote) "MANAGER" else "MEMBER"
                )
            },
            onApproveJoin = { targetId, approve ->
                viewModel.manageChannelMember(
                    channelId = inspectedChannel.channelId,
                    action = if (approve) "approve_request" else "reject_request",
                    targetDeviceId = targetId
                )
            },
            onLeaveChannel = {
                viewModel.leaveChannel(inspectedChannel.channelId) { ok, _ ->
                    if (ok) {
                        inspectingChannelId = null
                        inGroupChat = false
                    }
                }
            },
            onDismiss = { inspectingChannelId = null }
        )
    }

    if (showProfileDialog) {
        VerifiedProfileDialog(
            deviceId = state.deviceId,
            profile = state.userProfile,
            setupRequired = state.setupRequired,
            isConnected = isConnected,
            isSubmitting = state.isIdentitySubmitting,
            identityError = state.identityError,
            onRegisterWorker = { fullName, empId, dept, desig, pwd ->
                viewModel.registerUserProfile(fullName, empId, dept, desig, pwd) { ok, _ ->
                    if (ok && state.userProfile?.isVerified == true) {
                        showProfileDialog = false
                    }
                }
            },
            onSetupSuperAdmin = { secret, fullName, empId, dept, desig, pwd ->
                viewModel.setupSuperAdmin(secret, fullName, empId, dept, desig, pwd) { ok, _ ->
                    if (ok) {
                        showProfileDialog = false
                    }
                }
            },
            onClearError = viewModel::clearIdentityError,
            onDismiss = {
                viewModel.clearIdentityError()
                showProfileDialog = false
            }
        )
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            isSubmitting = state.isIdentitySubmitting,
            identityError = state.identityError,
            onClearError = viewModel::clearIdentityError,
            onChangePassword = { currentPwd, newPwd ->
                viewModel.changePassword(currentPwd, newPwd) { ok, _ ->
                    if (ok) {
                        showChangePasswordDialog = false
                    }
                }
            },
            onDismiss = {
                viewModel.clearIdentityError()
                showChangePasswordDialog = false
            }
        )
    }

    if (showAdminConsoleDialog && state.userProfile?.isSuperAdmin == true) {
        SuperAdminConsoleDialog(
            currentDeviceId = state.deviceId,
            directory = state.adminDirectory,
            channels = state.channels,
            isConnected = isConnected,
            onRefreshDirectory = viewModel::refreshAdminDirectory,
            onEnrollEmployee = { empId, fullName, dept, desig ->
                viewModel.enrollEmployee(empId, fullName, dept, desig) { _, _ -> }
            },
            onVerifyPendingUser = { targetId, approve ->
                viewModel.verifyPendingUser(targetId, approve)
            },
            onAssignDeptAdmin = { chId, targetId, assign, transfer ->
                viewModel.assignDepartmentAdmin(chId, targetId, assign, transfer)
            },
            onRevokeUserAccess = { targetId, revoke ->
                viewModel.revokeUserAccess(targetId, revoke)
            },
            onSetAllCallPermission = { targetId, enabled ->
                viewModel.setAllCallPermission(targetId, enabled)
            },
            onDismiss = { showAdminConsoleDialog = false }
        )
    }

    if (showSosHistoryDialog) {
        SosHistoryDialog(
            alerts = state.sosAlerts,
            resolvedAlerts = state.resolvedSosAlerts,
            currentDeviceId = state.deviceId,
            readAckMap = state.readSosAckMap,
            onSelectAlert = { alert ->
                showSosHistoryDialog = false
                if (alert.status == SosStatus.RESOLVED) {
                    inspectingResolvedAuditId = alert.alertId
                } else {
                    selectedAlertId = alert.alertId
                }
            },
            onRefreshSync = viewModel::syncSosAlerts,
            onDismiss = { showSosHistoryDialog = false }
        )
    }

    if (selectedAlert != null) {
        SosDetailDialog(
            alert = selectedAlert,
            currentDeviceId = state.deviceId,
            isConnected = isConnected,
            onMarkAckRead = { viewModel.markSosAckRead(selectedAlert.alertId) },
            onAcknowledge = { viewModel.acknowledgeSosAlert(selectedAlert.alertId) },
            onResolve = { note -> viewModel.resolveSosAlert(selectedAlert.alertId, note) },
            onOpenAttachment = { att ->
                val localPath = att.localImagePath ?: att.localPreviewPath
                if (!localPath.isNullOrBlank()) {
                    fullScreenPhoto = FullScreenPhotoPayload(
                        title = "SOS Attachment",
                        subtitle = "${selectedAlert.category.label} · ${selectedAlert.senderName}",
                        caption = selectedAlert.description,
                        filePath = localPath,
                        mimeType = att.mimeType
                    )
                } else {
                    viewModel.reportError(
                        att.statusNote.ifBlank { "Photo attachment is unavailable or failed to upload." }
                    )
                }
            },
            onDismiss = {
                selectedAlertId = null
                inspectingResolvedAuditId = null
            }
        )
    }

    val incomingPopup = state.incomingSosPopup
    if (incomingPopup != null && selectedAlert == null) {
        SosIncomingAlertDialog(
            alert = incomingPopup,
            onAcknowledge = { viewModel.acknowledgeSosAlert(incomingPopup.alertId) },
            onOpenDetails = {
                val id = incomingPopup.alertId
                viewModel.dismissIncomingSosPopup()
                selectedAlertId = id
            },
            onOpenAttachment = { att ->
                val localPath = att.localImagePath ?: att.localPreviewPath
                if (!localPath.isNullOrBlank()) {
                    fullScreenPhoto = FullScreenPhotoPayload(
                        title = "SOS Attachment",
                        subtitle = "${incomingPopup.category.label} · ${incomingPopup.senderName}",
                        caption = incomingPopup.description,
                        filePath = localPath,
                        mimeType = att.mimeType
                    )
                } else {
                    viewModel.reportError(
                        att.statusNote.ifBlank { "Photo attachment is unavailable or failed to upload." }
                    )
                }
            },
            onDismiss = viewModel::dismissIncomingSosPopup
        )
    }

    val pickerTarget = activePhotoPickerTarget
    if (pickerTarget != null) {
        PhotoSourcePickerDialog(
            onPickGallery = {
                pendingPhotoPickTarget = pickerTarget
                activePhotoPickerTarget = null
                galleryPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onTakeCamera = {
                pendingPhotoPickTarget = pickerTarget
                activePhotoPickerTarget = null
                try {
                    val (uri, file) = viewModel.createCameraCaptureUri()
                    pendingCameraUriString = uri.toString()
                    pendingCameraFilePath = file.absolutePath
                    cameraCaptureLauncher.launch(uri)
                } catch (ex: Exception) {
                    viewModel.reportError("Unable to open camera: ${ex.message ?: "unknown error"}")
                }
            },
            onDismiss = { activePhotoPickerTarget = null }
        )
    }

    val chatPhotoUri = pendingChatPhotoUriString?.let { Uri.parse(it) }
    if (chatPhotoUri != null) {
        PhotoPreviewDialog(
            sourceUri = chatPhotoUri,
            onSendPhoto = { caption ->
                pendingChatPhotoUriString = null
                Log.i("WALKIE_CHAT", "PhotoPreviewDialog confirmed send uri=$chatPhotoUri ch=$pendingPhotoChannelId")
                viewModel.sendChatPhoto(chatPhotoUri, caption, channelId = pendingPhotoChannelId)
            },
            onCancel = { pendingChatPhotoUriString = null }
        )
    }

    if (showServerPickerDialog && state.discoveredServers.isNotEmpty()) {
        ServerSelectionDialog(
            servers = state.discoveredServers,
            isSearching = state.discoveryStatus == DiscoveryStatus.SEARCHING,
            onSelectServer = { srv ->
                showServerPickerDialog = false
                viewModel.selectDiscoveredServer(srv)
            },
            onRescan = {
                dismissedMultiServerDialog = false
                viewModel.retryDiscovery()
            },
            onDismiss = {
                dismissedMultiServerDialog = true
                showServerPickerDialog = false
            }
        )
    }

    val fsPhoto = fullScreenPhoto
    if (fsPhoto != null) {
        FullScreenPhotoDialog(
            payload = fsPhoto,
            onSaveToGallery = { path, mime ->
                requestSavePhotoToGallery(path, mime)
            },
            onDismiss = { fullScreenPhoto = null }
        )
    }
}

@Composable
private fun AllCallLiveBanner(
    speakerName: String,
    isMuted: Boolean,
    onToggleMute: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF2D1E08))
            .border(1.dp, AccentAmber)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (isMuted) {
                "ALL-CALL (MUTED) · $speakerName broadcasting to all depts"
            } else {
                "ALL-CALL LIVE · $speakerName speaking to all departments"
            },
            fontSize = 11.5.sp,
            maxLines = 2,
            color = AccentAmber,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onToggleMute) {
            Text(
                if (isMuted) "Unmute" else "Mute",
                fontSize = 11.5.sp,
                maxLines = 1,
                softWrap = false,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun PrivateCallLiveBanner(
    speakerName: String,
    employeeId: String?,
    department: String?,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onSwitchToRadio: () -> Unit,
    showSwitchToRadio: Boolean
) {
    val meta = listOfNotNull(employeeId?.takeIf { it.isNotBlank() }, department?.takeIf { it.isNotBlank() })
        .joinToString(" · ")
        .let { if (it.isNotEmpty()) " ($it)" else "" }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0B2230))
            .border(1.dp, Color(0xFF38BDF8))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (isMuted) {
                "PRIVATE CALL (MUTED) · $speakerName$meta"
            } else {
                "PRIVATE CALL · $speakerName$meta calling you"
            },
            fontSize = 11.5.sp,
            maxLines = 2,
            color = Color(0xFF38BDF8),
            modifier = Modifier.weight(1f)
        )
        if (showSwitchToRadio) {
            TextButton(onClick = onSwitchToRadio) {
                Text("Reply", fontSize = 11.5.sp, maxLines = 1, softWrap = false, color = AccentAmber)
            }
        }
        TextButton(onClick = onToggleMute) {
            Text(
                if (isMuted) "Unmute" else "Mute",
                fontSize = 11.5.sp,
                maxLines = 1,
                softWrap = false,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun PhotoNoticeBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AckGreenSurface)
            .border(1.dp, StatusOnline)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onDismiss) {
            Text("Dismiss", color = AccentAmber)
        }
    }
}

@Composable
private fun ErrorStatusBanner(
    message: String,
    showSettingsAction: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ErrorSurface)
            .border(1.dp, ErrorBorder)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        if (showSettingsAction) {
            TextButton(onClick = onOpenSettings) {
                Text("Settings", color = AccentAmber)
            }
        }
        TextButton(onClick = onDismiss) {
            Text("Dismiss", color = AccentAmber)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
