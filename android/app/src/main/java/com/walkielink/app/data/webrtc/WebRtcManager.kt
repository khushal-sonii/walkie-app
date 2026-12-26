package com.walkielink.app.data.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.IceCandidateErrorEvent
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.NetworkMonitor
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

class WebRtcManager(
    private val appContext: Context,
    private val signalingDelegate: SignalingDelegate
) {

    interface SignalingDelegate {
        fun sendOffer(targetSocketId: String, sdp: String)
        fun sendAnswer(targetSocketId: String, sdp: String)
        fun sendIceCandidate(targetSocketId: String, candidate: IceCandidate)
        fun onIceConnectionStateChanged(peerSocketId: String, stateLabel: String)
        fun onWebRtcError(message: String)
        fun onAudioLevelSample(level: Float) {}
    }

    private class PeerSession(
        val peerConnection: PeerConnection,
        var remoteDescriptionSet: Boolean = false,
        val pendingIceCandidates: MutableList<IceCandidate> = mutableListOf()
    )

    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor()
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var isFactoryInitialized = false
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnectionFactory: PeerConnectionFactory? = null

    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var isTransmitting = false
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var lastMicTelemetryMs = 0L
    private var lastMicWaveformMs = 0L
    private var lastInboundEnergy = -1.0
    private var lastInboundDuration = -1.0
    @Volatile
    private var activeIncomingOfferKey: String? = null
    @Volatile
    private var isRemoteAudioMuted = false
    @Volatile
    private var useSpeakerphone = true

    private val peerSessions = ConcurrentHashMap<String, PeerSession>()
    private val peerIceStates = ConcurrentHashMap<String, String>()
    private val pendingEarlyIceByPeer = ConcurrentHashMap<String, MutableList<IceCandidate>>()

    private fun ensureFactoryInitializedLocked() {
        if (peerConnectionFactory != null) return

        Log.i(TAG_WEBRTC, "Initializing PeerConnectionFactory & JavaAudioDeviceModule")

        if (!isFactoryInitialized) {
            val networkMonitor = NetworkMonitor.getInstance()
            if (networkMonitor.numObservers == 0) {
                networkMonitor.setNetworkChangeDetectorFactory(LanAwareNetworkChangeDetectorFactory())
                Log.i(TAG_WEBRTC, "Registered LanAwareNetworkChangeDetectorFactory")
            }
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            isFactoryInitialized = true
        }

        val voiceAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val adm = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .setAudioAttributes(voiceAttributes)
            .setAudioRecordStateCallback(object : JavaAudioDeviceModule.AudioRecordStateCallback {
                override fun onWebRtcAudioRecordStart() {
                    Log.i(TAG_AUDIO, "AudioRecord STARTED (mic capture active, isMicMute=${audioManager.isMicrophoneMute})")
                }

                override fun onWebRtcAudioRecordStop() {
                    Log.i(TAG_AUDIO, "AudioRecord STOPPED (mic capture released)")
                }
            })
            .setAudioTrackStateCallback(object : JavaAudioDeviceModule.AudioTrackStateCallback {
                override fun onWebRtcAudioTrackStart() {
                    // Re-enforce speakerphone/earpiece routing after Android opens communication AudioTrack (API 31+ OEM safeguard)
                    configureWalkieAudioRouting(enableSpeaker = useSpeakerphone)
                    logAudioRoutingSnapshot("AudioTrack STARTED")
                }

                override fun onWebRtcAudioTrackStop() {
                    Log.i(TAG_AUDIO, "AudioTrack STOPPED")
                }
            })
            .setSamplesReadyCallback { audioSamples ->
                val now = SystemClock.elapsedRealtime()
                val emitWaveform = now - lastMicWaveformMs >= 75L
                val emitLog = now - lastMicTelemetryMs >= 1000L
                if (emitWaveform || emitLog) {
                    val bytes = audioSamples.data
                    var peak = 0
                    var i = 0
                    while (i + 1 < bytes.size) {
                        val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt()
                        val mag = abs(sample)
                        if (mag > peak) peak = mag
                        i += 2
                    }
                    if (emitWaveform) {
                        lastMicWaveformMs = now
                        val normalized = (peak.toFloat() / 32767f * 2.2f).coerceIn(0f, 1f)
                        signalingDelegate.onAudioLevelSample(normalized)
                    }
                    if (emitLog) {
                        lastMicTelemetryMs = now
                        Log.d(
                            TAG_AUDIO,
                            "Mic capture active rate=${audioSamples.sampleRate}Hz ch=${audioSamples.channelCount} nonZeroSignal=${peak > 0}"
                        )
                    }
                }
            }
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(errorMessage: String?) {
                    Log.e(TAG_AUDIO, "AudioRecord init error: $errorMessage")
                    signalingDelegate.onWebRtcError(
                        "Microphone init error: ${errorMessage ?: "unknown"}"
                    )
                }

                override fun onWebRtcAudioRecordStartError(
                    errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                    errorMessage: String?
                ) {
                    Log.e(TAG_AUDIO, "AudioRecord start error ($errorCode): $errorMessage")
                    signalingDelegate.onWebRtcError(
                        "Microphone capture error: ${errorMessage ?: "in use"}"
                    )
                }

                override fun onWebRtcAudioRecordError(errorMessage: String?) {
                    Log.e(TAG_AUDIO, "AudioRecord runtime error: $errorMessage")
                    signalingDelegate.onWebRtcError(
                        "Microphone stream interrupted: ${errorMessage ?: "error"}"
                    )
                }
            })
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(errorMessage: String?) {
                    Log.e(TAG_AUDIO, "AudioTrack init error: $errorMessage")
                }

                override fun onWebRtcAudioTrackStartError(
                    errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode?,
                    errorMessage: String?
                ) {
                    Log.e(TAG_AUDIO, "AudioTrack start error ($errorCode): $errorMessage")
                }

                override fun onWebRtcAudioTrackError(errorMessage: String?) {
                    Log.e(TAG_AUDIO, "AudioTrack runtime error: $errorMessage")
                }
            })
            .createAudioDeviceModule()

        audioDeviceModule = adm
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        Log.i(TAG_WEBRTC, "PeerConnectionFactory ready")
    }

    fun startTransmitting(listenerSocketIds: List<String>) {
        executor.execute {
            synchronized(lock) {
                try {
                    Log.i(TAG_WEBRTC, "startTransmitting listeners=$listenerSocketIds")
                    closeSessionsInternalLocked()
                    ensureFactoryInitializedLocked()
                    requestWalkieAudioFocus()
                    configureWalkieAudioRouting(enableSpeaker = useSpeakerphone)
                    ensureMicUnmuted()

                    val factory = peerConnectionFactory ?: return@synchronized
                    val source = factory.createAudioSource(createAudioConstraints())
                    val track = factory.createAudioTrack(AUDIO_TRACK_ID, source).apply {
                        setEnabled(true)
                    }

                    localAudioSource = source
                    localAudioTrack = track
                    isTransmitting = true

                    Log.i(
                        TAG_AUDIO,
                        "Local AudioTrack created id=${track.id()} enabled=${track.enabled()} state=${track.state()}"
                    )
                    logAudioRoutingSnapshot("Speaker ready")

                    for (listenerId in listenerSocketIds) {
                        createOfferForListenerLocked(listenerId)
                    }
                } catch (ex: Exception) {
                    Log.e(TAG_WEBRTC, "Failed to start WebRTC transmission", ex)
                    closeSessionsInternalLocked()
                    signalingDelegate.onWebRtcError(
                        ex.localizedMessage ?: "Failed to initialize live audio."
                    )
                }
            }
        }
    }

    fun addListenerWhileTransmitting(listenerSocketId: String) {
        executor.execute {
            synchronized(lock) {
                if (!isTransmitting || localAudioTrack == null) return@synchronized
                if (peerSessions.containsKey(listenerSocketId)) return@synchronized
                Log.i(TAG_WEBRTC, "Adding late-joining listener=$listenerSocketId")
                createOfferForListenerLocked(listenerSocketId)
            }
        }
    }

    fun removeListenerSession(listenerSocketId: String) {
        executor.execute {
            synchronized(lock) {
                if (!isTransmitting) return@synchronized
                val removed = peerSessions.remove(listenerSocketId) ?: return@synchronized
                peerIceStates.remove(listenerSocketId)
                pendingEarlyIceByPeer.remove(listenerSocketId)
                try {
                    removed.peerConnection.close()
                    removed.peerConnection.dispose()
                } catch (_: Exception) {
                }
                Log.i(TAG_WEBRTC, "Removed departing listener=$listenerSocketId remaining=${peerSessions.size}")
                signalingDelegate.onIceConnectionStateChanged(
                    listenerSocketId,
                    computeAggregateIceLabelLocked()
                )
            }
        }
    }

    fun handleIncomingOffer(fromSocketId: String, sdp: String) {
        executor.execute {
            synchronized(lock) {
                try {
                    if (isTransmitting) {
                        Log.w(TAG_WEBRTC, "Ignoring incoming offer from=$fromSocketId while transmitting")
                        return@synchronized
                    }

                    val offerKey = "$fromSocketId:${sdp.hashCode()}"
                    if (activeIncomingOfferKey == offerKey && peerSessions.containsKey(fromSocketId)) {
                        Log.d(TAG_WEBRTC, "Ignoring duplicate offer from=$fromSocketId to prevent duplicate playback")
                        return@synchronized
                    }

                    Log.i(TAG_WEBRTC, "handleIncomingOffer from=$fromSocketId sdpBytes=${sdp.length}")
                    closeSessionsInternalLocked()
                    activeIncomingOfferKey = offerKey
                    ensureFactoryInitializedLocked()
                    requestWalkieAudioFocus()
                    configureWalkieAudioRouting(enableSpeaker = useSpeakerphone)
                    logAudioRoutingSnapshot("Listener setup")

                    val pc = createPeerConnectionLocked(fromSocketId) ?: return@synchronized
                    val session = PeerSession(pc)
                    peerSessions[fromSocketId] = session

                    // Move any early ICE candidates that arrived before PeerSession creation
                    pendingEarlyIceByPeer.remove(fromSocketId)?.let { early ->
                        session.pendingIceCandidates.addAll(early)
                    }

                    val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdp)
                    pc.setRemoteDescription(object : SimpleSdpObserver("setRemoteOffer") {
                        override fun onSetSuccess() {
                            Log.i(TAG_WEBRTC, "setRemoteOffer SUCCESS from=$fromSocketId")
                            executor.execute {
                                synchronized(lock) {
                                    val activeSession = peerSessions[fromSocketId] ?: return@synchronized
                                    activeSession.remoteDescriptionSet = true
                                    drainPendingIceLocked(fromSocketId, activeSession)

                                    activeSession.peerConnection.createAnswer(
                                        object : SimpleSdpObserver("createAnswer") {
                                            override fun onCreateSuccess(answerSdp: SessionDescription?) {
                                                val desc = answerSdp ?: return
                                                Log.i(TAG_WEBRTC, "createAnswer SUCCESS for=$fromSocketId sdpBytes=${desc.description.length}")
                                                executor.execute {
                                                    synchronized(lock) {
                                                        val s = peerSessions[fromSocketId]
                                                            ?: return@synchronized
                                                        s.peerConnection.setLocalDescription(
                                                            object : SimpleSdpObserver("setLocalAnswer") {
                                                                override fun onSetSuccess() {
                                                                    Log.i(TAG_WEBRTC, "setLocalAnswer SUCCESS -> sending answer to=$fromSocketId")
                                                                    signalingDelegate.sendAnswer(
                                                                        fromSocketId,
                                                                        desc.description
                                                                    )
                                                                }

                                                                override fun onSetFailure(error: String?) {
                                                                    super.onSetFailure(error)
                                                                    signalingDelegate.onWebRtcError(
                                                                        "WebRTC setLocalAnswer failed: ${error ?: "unknown"}"
                                                                    )
                                                                }
                                                            },
                                                            desc
                                                        )
                                                    }
                                                }
                                            }

                                            override fun onCreateFailure(error: String?) {
                                                super.onCreateFailure(error)
                                                signalingDelegate.onWebRtcError(
                                                    "WebRTC answer error: ${error ?: "unknown"}"
                                                )
                                            }
                                        },
                                        MediaConstraints()
                                    )
                                }
                            }
                        }

                        override fun onSetFailure(error: String?) {
                            super.onSetFailure(error)
                            signalingDelegate.onWebRtcError(
                                "WebRTC offer error: ${error ?: "unknown"}"
                            )
                        }
                    }, remoteDesc)
                } catch (ex: Exception) {
                    Log.e(TAG_WEBRTC, "Failed handling incoming offer", ex)
                    closeSessionsInternalLocked()
                    signalingDelegate.onWebRtcError(
                        ex.localizedMessage ?: "Failed to join live audio stream."
                    )
                }
            }
        }
    }

    fun handleIncomingAnswer(fromSocketId: String, sdp: String) {
        executor.execute {
            synchronized(lock) {
                val session = peerSessions[fromSocketId]
                if (session == null) {
                    Log.w(TAG_WEBRTC, "Ignoring answer from=$fromSocketId (no active session)")
                    return@synchronized
                }
                Log.i(TAG_WEBRTC, "handleIncomingAnswer from=$fromSocketId sdpBytes=${sdp.length}")
                val answerDesc = SessionDescription(SessionDescription.Type.ANSWER, sdp)
                session.peerConnection.setRemoteDescription(
                    object : SimpleSdpObserver("setRemoteAnswer") {
                        override fun onSetSuccess() {
                            Log.i(TAG_WEBRTC, "setRemoteAnswer SUCCESS from=$fromSocketId")
                            executor.execute {
                                synchronized(lock) {
                                    val active = peerSessions[fromSocketId] ?: return@synchronized
                                    active.remoteDescriptionSet = true
                                    drainPendingIceLocked(fromSocketId, active)
                                }
                            }
                        }

                        override fun onSetFailure(error: String?) {
                            super.onSetFailure(error)
                            signalingDelegate.onWebRtcError(
                                "WebRTC setRemoteAnswer failed: ${error ?: "unknown"}"
                            )
                        }
                    },
                    answerDesc
                )
            }
        }
    }

    fun handleIncomingIceCandidate(
        fromSocketId: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ) {
        executor.execute {
            synchronized(lock) {
                val iceCandidate = IceCandidate(sdpMid, sdpMLineIndex, candidate)
                val session = peerSessions[fromSocketId]
                if (session == null) {
                    Log.d(TAG_WEBRTC, "Buffering early ICE before PeerSession created from=$fromSocketId")
                    pendingEarlyIceByPeer.getOrPut(fromSocketId) { mutableListOf() }.add(iceCandidate)
                    return@synchronized
                }

                if (session.remoteDescriptionSet) {
                    val added = session.peerConnection.addIceCandidate(iceCandidate)
                    Log.d(TAG_WEBRTC, "addIceCandidate from=$fromSocketId added=$added")
                } else {
                    Log.d(TAG_WEBRTC, "Queueing ICE until remoteDescriptionSet from=$fromSocketId")
                    session.pendingIceCandidates.add(iceCandidate)
                }
            }
        }
    }

    fun stopAllSessions() {
        executor.execute {
            synchronized(lock) {
                closeSessionsInternalLocked()
            }
        }
    }

    fun logMediaStats() {
        executor.execute {
            val sessionsSnapshot = peerSessions.entries.toList()
            for ((peerId, session) in sessionsSnapshot) {
                try {
                    session.peerConnection.getStats { report ->
                        for (stats in report.statsMap.values) {
                            if (stats.type != "outbound-rtp" && stats.type != "inbound-rtp") continue
                            val kind = stats.members["kind"]?.toString()
                                ?: stats.members["mediaType"]?.toString()
                            if (kind != "audio") continue

                            if (stats.type == "outbound-rtp") {
                                val bytesSent = stats.members["bytesSent"] ?: 0
                                val packetsSent = stats.members["packetsSent"] ?: 0
                                Log.i(
                                    TAG_WEBRTC,
                                    "STATS peer=$peerId outbound-rtp audio packetsSent=$packetsSent bytesSent=$bytesSent"
                                )
                            } else {
                                val bytesRecv = stats.members["bytesReceived"] ?: 0
                                val packetsRecv = stats.members["packetsReceived"] ?: 0
                                val packetsLost = stats.members["packetsLost"] ?: 0
                                Log.i(
                                    TAG_WEBRTC,
                                    "STATS peer=$peerId inbound-rtp audio packetsReceived=$packetsRecv bytesReceived=$bytesRecv packetsLost=$packetsLost"
                                )
                            }
                        }
                    }
                } catch (ex: Exception) {
                    Log.w(TAG_WEBRTC, "getStats warning for peer=$peerId: ${ex.message}")
                }
            }
        }
    }

    fun setRemoteAudioMuted(muted: Boolean) {
        isRemoteAudioMuted = muted
        val vol = if (muted) 0.0 else 1.0
        executor.execute {
            for (session in peerSessions.values) {
                try {
                    session.peerConnection.receivers.forEach { receiver ->
                        val track = receiver.track()
                        if (track is AudioTrack) {
                            track.setVolume(vol)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun setSpeakerphoneEnabled(enabled: Boolean) {
        useSpeakerphone = enabled
        executor.execute {
            if (isTransmitting || peerSessions.isNotEmpty()) {
                configureWalkieAudioRouting(enableSpeaker = enabled)
            }
        }
    }

    fun sampleInboundAudioLevel(onLevel: (Float) -> Unit) {
        executor.execute {
            val session = peerSessions.values.firstOrNull()
            if (session == null) {
                lastInboundEnergy = -1.0
                lastInboundDuration = -1.0
                onLevel(0f)
                return@execute
            }
            try {
                session.peerConnection.getStats { report ->
                    var maxLevel = 0f
                    var foundEnergySample = false
                    for (stats in report.statsMap.values) {
                        val kind = stats.members["kind"]?.toString()
                            ?: stats.members["mediaType"]?.toString()
                        if (kind != "audio") continue

                        if (stats.type == "inbound-rtp" || stats.type == "track") {
                            val direct = (stats.members["audioLevel"] as? Number)?.toFloat()
                            if (direct != null && direct > maxLevel) {
                                maxLevel = (direct * 2.6f).coerceIn(0f, 1f)
                            }
                        }

                        if (stats.type == "inbound-rtp") {
                            val energy = (stats.members["totalAudioEnergy"] as? Number)?.toDouble()
                            val duration = (stats.members["totalSamplesDuration"] as? Number)?.toDouble()
                            if (energy != null && duration != null) {
                                foundEnergySample = true
                                if (lastInboundEnergy >= 0.0 && lastInboundDuration >= 0.0 && duration > lastInboundDuration) {
                                    val dEnergy = (energy - lastInboundEnergy).coerceAtLeast(0.0)
                                    val dDur = duration - lastInboundDuration
                                    if (dDur > 0.001) {
                                        val rms = sqrt(dEnergy / dDur).toFloat()
                                        val scaled = (rms * 3.4f).coerceIn(0f, 1f)
                                        if (scaled > maxLevel) {
                                            maxLevel = scaled
                                        }
                                    }
                                }
                                lastInboundEnergy = energy
                                lastInboundDuration = duration
                            }
                        }
                    }
                    if (!foundEnergySample && maxLevel == 0f) {
                        lastInboundEnergy = -1.0
                        lastInboundDuration = -1.0
                    }
                    onLevel(maxLevel)
                }
            } catch (_: Exception) {
                onLevel(0f)
            }
        }
    }

    private fun createOfferForListenerLocked(listenerSocketId: String) {
        val track = localAudioTrack ?: return
        val pc = createPeerConnectionLocked(listenerSocketId) ?: return
        val session = PeerSession(pc)
        peerSessions[listenerSocketId] = session

        val sender = pc.addTrack(track, listOf(STREAM_ID))
        // Enforce Unified Plan sendonly direction on speaker transceiver
        pc.transceivers
            .firstOrNull { it.sender.id() == sender.id() }
            ?.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)

        Log.i(TAG_WEBRTC, "Creating Unified Plan offer for listener=$listenerSocketId")

        pc.createOffer(object : SimpleSdpObserver("createOffer") {
            override fun onCreateSuccess(offerSdp: SessionDescription?) {
                val desc = offerSdp ?: return
                Log.i(TAG_WEBRTC, "createOffer SUCCESS for=$listenerSocketId sdpBytes=${desc.description.length}")
                executor.execute {
                    synchronized(lock) {
                        val s = peerSessions[listenerSocketId] ?: return@synchronized
                        s.peerConnection.setLocalDescription(
                            object : SimpleSdpObserver("setLocalOffer") {
                                override fun onSetSuccess() {
                                    Log.i(TAG_WEBRTC, "setLocalOffer SUCCESS -> sending offer to=$listenerSocketId")
                                    signalingDelegate.sendOffer(
                                        listenerSocketId,
                                        desc.description
                                    )
                                }

                                override fun onSetFailure(error: String?) {
                                    super.onSetFailure(error)
                                    signalingDelegate.onWebRtcError(
                                        "WebRTC setLocalOffer failed: ${error ?: "unknown"}"
                                    )
                                }
                            },
                            desc
                        )
                    }
                }
            }

            override fun onCreateFailure(error: String?) {
                super.onCreateFailure(error)
                signalingDelegate.onWebRtcError("WebRTC offer creation failed: ${error ?: "unknown"}")
            }
        }, MediaConstraints())
    }

    private fun createPeerConnectionLocked(peerSocketId: String): PeerConnection? {
        val factory = peerConnectionFactory ?: return null

        // Offline LAN configuration: empty iceServers -> local Wi-Fi/hotspot host candidates without STUN/TURN
        val rtcConfig = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            candidateNetworkPolicy = PeerConnection.CandidateNetworkPolicy.ALL
            networkPreference = PeerConnection.AdapterType.WIFI
            enableIceGatheringOnAnyAddressPorts = true
            disableIPv6OnWifi = false
        }

        return factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {
                Log.d(TAG_WEBRTC, "peer=$peerSocketId signalingState=$newState")
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                Log.i(TAG_WEBRTC, "peer=$peerSocketId iceConnectionState=$newState")
                val label = when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> "connected"
                    PeerConnection.IceConnectionState.CHECKING -> "connecting"
                    PeerConnection.IceConnectionState.DISCONNECTED -> "reconnecting"
                    PeerConnection.IceConnectionState.FAILED -> "failed"
                    PeerConnection.IceConnectionState.CLOSED -> "closed"
                    else -> "connecting"
                }
                peerIceStates[peerSocketId] = label
                signalingDelegate.onIceConnectionStateChanged(
                    peerSocketId,
                    computeAggregateIceLabelLocked(fallback = label)
                )
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                Log.i(TAG_WEBRTC, "peer=$peerSocketId peerConnectionState=$newState")
                if (newState == PeerConnection.PeerConnectionState.FAILED) {
                    peerIceStates[peerSocketId] = "failed"
                    signalingDelegate.onIceConnectionStateChanged(
                        peerSocketId,
                        computeAggregateIceLabelLocked(fallback = "failed")
                    )
                } else if (newState == PeerConnection.PeerConnectionState.CONNECTED) {
                    peerIceStates[peerSocketId] = "connected"
                    signalingDelegate.onIceConnectionStateChanged(
                        peerSocketId,
                        computeAggregateIceLabelLocked(fallback = "connected")
                    )
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {
                Log.d(TAG_WEBRTC, "peer=$peerSocketId iceReceiving=$receiving")
            }

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {
                Log.d(TAG_WEBRTC, "peer=$peerSocketId iceGatheringState=$newState")
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) {
                    Log.d(TAG_WEBRTC, "peer=$peerSocketId gathered local ICE: ${candidate.sdp}")
                    signalingDelegate.sendIceCandidate(peerSocketId, candidate)
                }
            }

            override fun onIceCandidateError(event: IceCandidateErrorEvent?) {
                if (event != null) {
                    Log.w(
                        TAG_WEBRTC,
                        "peer=$peerSocketId iceCandidateError code=${event.errorCode} text=${event.errorText} addr=${event.address}:${event.port}"
                    )
                }
            }

            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) {
                if (event != null) {
                    Log.i(
                        TAG_WEBRTC,
                        "peer=$peerSocketId SELECTED ICE PAIR reason=${event.reason} local=[${event.local.sdp}] remote=[${event.remote.sdp}]"
                    )
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}

            override fun onAddStream(stream: MediaStream?) {
                Log.i(TAG_WEBRTC, "peer=$peerSocketId onAddStream audioTracks=${stream?.audioTracks?.size ?: 0}")
                stream?.audioTracks?.forEach { track ->
                    track.setEnabled(true)
                    track.setVolume(if (isRemoteAudioMuted) 0.0 else 1.0)
                }
            }

            override fun onRemoveStream(stream: MediaStream?) {}

            override fun onDataChannel(dataChannel: DataChannel?) {}

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is AudioTrack) {
                    track.setEnabled(true)
                    track.setVolume(if (isRemoteAudioMuted) 0.0 else 1.0)
                    Log.i(
                        TAG_AUDIO,
                        "peer=$peerSocketId onAddTrack AudioTrack id=${track.id()} enabled=${track.enabled()} state=${track.state()}"
                    )
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is AudioTrack) {
                    track.setEnabled(true)
                    track.setVolume(if (isRemoteAudioMuted) 0.0 else 1.0)
                    Log.i(
                        TAG_AUDIO,
                        "peer=$peerSocketId onTrack remote AudioTrack id=${track.id()} enabled=${track.enabled()} state=${track.state()}"
                    )
                    configureWalkieAudioRouting(enableSpeaker = useSpeakerphone)
                    logAudioRoutingSnapshot("Remote track ready")
                }
            }
        })
    }

    private fun drainPendingIceLocked(peerSocketId: String, session: PeerSession) {
        if (session.pendingIceCandidates.isEmpty()) return
        Log.d(
            TAG_WEBRTC,
            "Draining ${session.pendingIceCandidates.size} buffered ICE candidates for peer=$peerSocketId"
        )
        for (candidate in session.pendingIceCandidates) {
            val added = session.peerConnection.addIceCandidate(candidate)
            Log.d(TAG_WEBRTC, "Drained ICE for peer=$peerSocketId added=$added")
        }
        session.pendingIceCandidates.clear()
    }

    private fun computeAggregateIceLabelLocked(fallback: String = "connecting"): String {
        if (!isTransmitting) return fallback
        if (peerSessions.isEmpty() || peerIceStates.isEmpty()) return "waiting_peers"
        val states = peerIceStates.values
        return when {
            states.any { it == "connected" } -> "connected"
            states.all { it == "failed" } -> "failed"
            states.any { it == "reconnecting" } -> "reconnecting"
            else -> "connecting"
        }
    }

    private fun closeSessionsInternalLocked() {
        val hadActive = isTransmitting || peerSessions.isNotEmpty() || localAudioTrack != null
        isTransmitting = false
        activeIncomingOfferKey = null
        lastInboundEnergy = -1.0
        lastInboundDuration = -1.0
        pendingEarlyIceByPeer.clear()
        peerIceStates.clear()

        // Dispose PeerConnections first before disposing local AudioTrack / AudioSource
        for (session in peerSessions.values) {
            try {
                session.peerConnection.close()
                session.peerConnection.dispose()
            } catch (_: Exception) {
            }
        }
        peerSessions.clear()

        localAudioTrack?.let { track ->
            try {
                track.setEnabled(false)
                track.dispose()
            } catch (_: Exception) {
            }
        }
        localAudioTrack = null

        localAudioSource?.let { source ->
            try {
                source.dispose()
            } catch (_: Exception) {
            }
        }
        localAudioSource = null

        if (hadActive) {
            restoreNormalAudioRouting()
            abandonWalkieAudioFocus()
            Log.i(TAG_WEBRTC, "All WebRTC sessions & local mic track closed cleanly")
        }
    }

    private fun ensureMicUnmuted() {
        try {
            if (audioManager.isMicrophoneMute) {
                audioManager.isMicrophoneMute = false
                Log.w(TAG_AUDIO, "Microphone was muted on AudioManager -> unmuted")
            }
        } catch (ex: Exception) {
            Log.w(TAG_AUDIO, "Could not inspect/unmute microphone: ${ex.message}")
        }
    }

    private fun requestWalkieAudioFocus() {
        try {
            if (activeAudioFocusRequest != null) return
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { change ->
                    Log.d(TAG_AUDIO, "AudioFocus change=$change")
                }
                .build()
            val result = audioManager.requestAudioFocus(req)
            activeAudioFocusRequest = req
            Log.d(TAG_AUDIO, "AudioFocus requested result=$result")
        } catch (ex: Exception) {
            Log.w(TAG_AUDIO, "AudioFocus request warning: ${ex.message}")
        }
    }

    private fun abandonWalkieAudioFocus() {
        try {
            activeAudioFocusRequest?.let { req ->
                audioManager.abandonAudioFocusRequest(req)
            }
            activeAudioFocusRequest = null
        } catch (_: Exception) {
        }
    }

    private fun configureWalkieAudioRouting(enableSpeaker: Boolean) {
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enableSpeaker) {
                    val speaker = audioManager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) {
                        val applied = audioManager.setCommunicationDevice(speaker)
                        Log.i(TAG_AUDIO, "API31+ setCommunicationDevice(SPEAKER) applied=$applied")
                    } else {
                        @Suppress("DEPRECATION")
                        audioManager.isSpeakerphoneOn = true
                        Log.w(TAG_AUDIO, "No TYPE_BUILTIN_SPEAKER found, used isSpeakerphoneOn=true")
                    }
                } else {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enableSpeaker
                Log.i(TAG_AUDIO, "Legacy isSpeakerphoneOn=$enableSpeaker")
            }
        } catch (ex: Exception) {
            Log.w(TAG_AUDIO, "AudioManager routing warning: ${ex.message}")
        }
    }

    private fun restoreNormalAudioRouting() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
            Log.i(TAG_AUDIO, "AudioManager restored to MODE_NORMAL")
        } catch (ex: Exception) {
            Log.w(TAG_AUDIO, "AudioManager restore warning: ${ex.message}")
        }
    }

    private fun logAudioRoutingSnapshot(stage: String) {
        try {
            val callVol = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            val callMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            val commDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.communicationDevice?.let { "${it.type}(${it.productName})" } ?: "none"
            } else {
                @Suppress("DEPRECATION")
                if (audioManager.isSpeakerphoneOn) "speaker" else "earpiece"
            }
            Log.i(
                TAG_AUDIO,
                "[$stage] mode=${audioManager.mode} route=$commDevice callVol=$callVol/$callMax micMute=${audioManager.isMicrophoneMute}"
            )
        } catch (_: Exception) {
        }
    }

    private fun createAudioConstraints(): MediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
    }

    private open class SimpleSdpObserver(private val label: String) : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {
            Log.e(TAG_WEBRTC, "$label onCreateFailure: $error")
        }

        override fun onSetFailure(error: String?) {
            Log.e(TAG_WEBRTC, "$label onSetFailure: $error")
        }
    }

    companion object {
        private const val TAG_WEBRTC = "WALKIE_WEBRTC"
        private const val TAG_AUDIO = "WALKIE_AUDIO"
        private const val AUDIO_TRACK_ID = "WALKIE_AUDIO_TRACK"
        private const val STREAM_ID = "WALKIE_STREAM"
    }
}
