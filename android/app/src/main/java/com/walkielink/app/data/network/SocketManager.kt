package com.walkielink.app.data.network

import android.util.Log
import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Manager
import io.socket.client.Socket
import org.json.JSONObject
import java.net.URI

class SocketManager {

    interface Listener {
        fun onConnecting(serverUrl: String)
        fun onConnected(serverUrl: String)
        fun onReconnecting(serverUrl: String, attempt: Int)
        fun onDisconnected(reason: String)
        fun onConnectionError(serverUrl: String, errorMessage: String)
        fun onSystemStatus(connectedDevices: Int)
        fun onChatMessage(payload: JSONObject)
        fun onVoiceMessage(payload: JSONObject)
        fun onPttGranted(payload: JSONObject)
        fun onPttDenied(payload: JSONObject)
        fun onPttInterrupted(payload: JSONObject) {}
        fun onPttState(payload: JSONObject)
        fun onPttListenerJoined(payload: JSONObject)
        fun onPttListenerLeft(payload: JSONObject)
        fun onWebRtcOffer(payload: JSONObject)
        fun onWebRtcAnswer(payload: JSONObject)
        fun onWebRtcIce(payload: JSONObject)
        fun onSosCreated(payload: JSONObject)
        fun onSosAlert(payload: JSONObject)
        fun onSosAcknowledged(payload: JSONObject)
        fun onSosAckRead(payload: JSONObject) {}
        fun onSosResolved(payload: JSONObject)
        fun onSosSync(payload: JSONObject)
        fun onPhotoMessage(payload: JSONObject)
        fun onPhotoSync(payload: JSONObject)
        fun onChannelSync(payload: JSONObject)
        fun onChannelKicked(payload: JSONObject)
        fun onIdentitySync(payload: JSONObject) {}
        fun onChannelJoinDecision(payload: JSONObject) {}
        fun onAccessRevoked(payload: JSONObject) {}
    }

    private val lock = Any()
    private var socket: Socket? = null
    private var currentUrl: String = ""
    private var currentDeviceId: String = ""
    private var currentChannelId: String = DEFAULT_CHANNEL
    private var currentAuthToken: String = ""
    private var currentDeviceSecret: String = ""
    private var listener: Listener? = null
    @Volatile
    private var isConnectingOrActive: Boolean = false

    fun setListener(listener: Listener?) {
        synchronized(lock) {
            this.listener = listener
        }
    }

    fun updateAuthCredentials(authToken: String, deviceSecret: String, reRegisterIfConnected: Boolean = true) {
        val active: Socket?
        val devId: String
        synchronized(lock) {
            currentAuthToken = authToken
            currentDeviceSecret = deviceSecret
            active = socket
            devId = currentDeviceId
        }
        if (reRegisterIfConnected && active != null && active.connected() && devId.isNotBlank()) {
            registerDeviceInternal(active, devId)
        }
    }

    fun connect(
        serverUrl: String,
        deviceId: String,
        channelId: String = DEFAULT_CHANNEL,
        authToken: String = "",
        deviceSecret: String = ""
    ) {
        synchronized(lock) {
            if (authToken.isNotBlank()) currentAuthToken = authToken
            if (deviceSecret.isNotBlank()) currentDeviceSecret = deviceSecret
            val active = socket
            if (active != null &&
                (active.connected() || isConnectingOrActive) &&
                currentUrl == serverUrl &&
                currentDeviceId == deviceId
            ) {
                Log.d(TAG_SIGNALING, "Already connected/connecting to $serverUrl; skipping duplicate connect")
                return
            }
            disconnectInternal()
            currentUrl = serverUrl
            currentDeviceId = deviceId
            currentChannelId = channelId.ifBlank { DEFAULT_CHANNEL }
            isConnectingOrActive = true
            listener?.onConnecting(serverUrl)

            val options = IO.Options().apply {
                reconnection = true
                reconnectionAttempts = Int.MAX_VALUE
                reconnectionDelay = 1000
                reconnectionDelayMax = 5000
                timeout = 8000
            }

            val newSocket = try {
                IO.socket(URI.create(serverUrl), options)
            } catch (ex: Exception) {
                isConnectingOrActive = false
                Log.e(TAG_SIGNALING, "Invalid server URI: $serverUrl", ex)
                listener?.onConnectionError(
                    serverUrl,
                    ex.localizedMessage ?: "Invalid server URL."
                )
                return
            }

            newSocket.on(Socket.EVENT_CONNECT) {
                isConnectingOrActive = false
                Log.i(TAG_SIGNALING, "Socket connected id=${newSocket.id()} url=$serverUrl")
                registerDeviceInternal(newSocket, deviceId)
                listener?.onConnected(serverUrl)
            }

            newSocket.on(Socket.EVENT_DISCONNECT) { args ->
                val reason = args.firstOrNull()?.toString() ?: "disconnected"
                Log.w(TAG_SIGNALING, "Socket disconnected reason=$reason")
                listener?.onDisconnected(reason)
            }

            newSocket.on(Socket.EVENT_CONNECT_ERROR) { args ->
                val detail = args.firstOrNull()?.toString()
                    ?: "Unable to reach relay server."
                Log.e(TAG_SIGNALING, "Socket connect error: $detail")
                listener?.onConnectionError(serverUrl, detail)
            }

            newSocket.io().on(Manager.EVENT_RECONNECT_ATTEMPT) { args ->
                val attempt = (args.firstOrNull() as? Number)?.toInt() ?: 1
                Log.d(TAG_SIGNALING, "Socket reconnect attempt #$attempt")
                listener?.onReconnecting(serverUrl, attempt)
            }

            newSocket.on("system:status") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val count = payload.optInt("connectedDevices", 1)
                listener?.onSystemStatus(count)
            }

            newSocket.on("chat:message") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                listener?.onChatMessage(payload)
            }

            newSocket.on("voice:message") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                listener?.onVoiceMessage(payload)
            }

            newSocket.on("ptt:granted") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_PTT, "RX ptt:granted payload=$payload")
                listener?.onPttGranted(payload)
            }

            newSocket.on("ptt:denied") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.w(TAG_PTT, "RX ptt:denied payload=$payload")
                listener?.onPttDenied(payload)
            }

            newSocket.on("ptt:interrupted") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.w(TAG_PTT, "RX ptt:interrupted payload=$payload")
                listener?.onPttInterrupted(payload)
            }

            newSocket.on("ptt:state") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_PTT, "RX ptt:state payload=$payload")
                listener?.onPttState(payload)
            }

            newSocket.on("ptt:listener_joined") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_PTT, "RX ptt:listener_joined payload=$payload")
                listener?.onPttListenerJoined(payload)
            }

            newSocket.on("ptt:listener_left") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_PTT, "RX ptt:listener_left payload=$payload")
                listener?.onPttListenerLeft(payload)
            }

            newSocket.on("webrtc:offer") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val fromId = payload.optString("fromSocketId", "")
                val fromDev = payload.optString("fromDeviceId", "")
                val sdpLen = payload.optString("sdp", "").length
                Log.i(TAG_SIGNALING, "RX webrtc:offer from=$fromDev($fromId) sdpBytes=$sdpLen")
                listener?.onWebRtcOffer(payload)
            }

            newSocket.on("webrtc:answer") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val fromId = payload.optString("fromSocketId", "")
                val fromDev = payload.optString("fromDeviceId", "")
                val sdpLen = payload.optString("sdp", "").length
                Log.i(TAG_SIGNALING, "RX webrtc:answer from=$fromDev($fromId) sdpBytes=$sdpLen")
                listener?.onWebRtcAnswer(payload)
            }

            newSocket.on("webrtc:ice") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val fromId = payload.optString("fromSocketId", "")
                val candStr = payload.optJSONObject("candidate")?.optString("candidate", "").orEmpty()
                Log.d(TAG_SIGNALING, "RX webrtc:ice from=$fromId ${summarizeCandidate(candStr)}")
                listener?.onWebRtcIce(payload)
            }

            newSocket.on("sos:created") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_SOS, "RX sos:created")
                listener?.onSosCreated(payload)
            }

            newSocket.on("sos:alert") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_SOS, "RX sos:alert")
                listener?.onSosAlert(payload)
            }

            newSocket.on("sos:acknowledged") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_SOS, "RX sos:acknowledged")
                listener?.onSosAcknowledged(payload)
            }

            newSocket.on("sos:resolved") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_SOS, "RX sos:resolved")
                listener?.onSosResolved(payload)
            }

            newSocket.on("sos:sync") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val count = payload.optJSONArray("alerts")?.length() ?: 0
                Log.i(TAG_SOS, "RX sos:sync alerts=$count")
                listener?.onSosSync(payload)
            }

            newSocket.on("sos:ack_read") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                listener?.onSosAckRead(payload)
            }

            newSocket.on("photo:message") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_PHOTO, "RX photo:message id=${payload.optString("messageId")}")
                listener?.onPhotoMessage(payload)
            }

            newSocket.on("photo:sync") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                val count = payload.optJSONArray("photos")?.length() ?: 0
                Log.i(TAG_PHOTO, "RX photo:sync photos=$count")
                listener?.onPhotoSync(payload)
            }

            newSocket.on("channel:sync") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_CHANNEL, "RX channel:sync active=${payload.optString("activeChannelId")}")
                listener?.onChannelSync(payload)
            }

            newSocket.on("channel:kicked") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.w(TAG_CHANNEL, "RX channel:kicked channel=${payload.optString("channelId")}")
                listener?.onChannelKicked(payload)
            }

            newSocket.on("identity:sync") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_CHANNEL, "RX identity:sync setupRequired=${payload.optBoolean("setupRequired", false)}")
                listener?.onIdentitySync(payload)
            }

            newSocket.on("channel:join_decision") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.i(TAG_CHANNEL, "RX channel:join_decision approved=${payload.optBoolean("approved")}")
                listener?.onChannelJoinDecision(payload)
            }

            newSocket.on("access:revoked") { args ->
                val payload = args.firstOrNull() as? JSONObject ?: return@on
                Log.w(TAG_CHANNEL, "RX access:revoked")
                listener?.onAccessRevoked(payload)
            }

            socket = newSocket
            newSocket.connect()
        }
    }

    fun reconnectIfNeeded() {
        synchronized(lock) {
            val activeSocket = socket ?: return
            if (!activeSocket.connected()) {
                activeSocket.connect()
            }
        }
    }

    fun disconnect() {
        synchronized(lock) {
            disconnectInternal()
            currentUrl = ""
            listener?.onDisconnected("manual_disconnect")
        }
    }

    fun isConnectedTo(serverUrl: String): Boolean {
        synchronized(lock) {
            return socket?.connected() == true && currentUrl == serverUrl
        }
    }

    fun isConnected(): Boolean {
        synchronized(lock) {
            return socket?.connected() == true
        }
    }

    fun sendChatMessage(
        clientMessageId: String,
        deviceId: String,
        channelId: String = DEFAULT_CHANNEL,
        text: String,
        onResult: (ok: Boolean, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, "Not connected to relay server.")
            return
        }

        val payload = JSONObject().apply {
            put("clientMessageId", clientMessageId)
            put("deviceId", deviceId)
            put("channelId", channelId)
            put("text", text)
        }

        activeSocket.emit("chat:send", payload, Ack { args ->
            val ackJson = args.firstOrNull() as? JSONObject
            if (ackJson == null) {
                onResult(true, null)
                return@Ack
            }
            val ok = ackJson.optBoolean("ok", false)
            val err = if (ok) null else ackJson.optString("error", "Message rejected by server.")
            onResult(ok, err)
        })
    }

    fun emitPttRequest(
        deviceId: String,
        channelId: String = DEFAULT_CHANNEL,
        targetDeviceId: String? = null
    ): Boolean {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) return false
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
            if (!targetDeviceId.isNullOrBlank()) {
                put("targetDeviceId", targetDeviceId)
            }
        }
        Log.i(TAG_PTT, "TX ptt:request device=$deviceId channel=$channelId target=${targetDeviceId ?: "-"}")
        activeSocket.emit("ptt:request", payload)
        return true
    }

    fun emitPttRelease(deviceId: String, channelId: String = DEFAULT_CHANNEL) {
        val activeSocket = synchronized(lock) { socket } ?: return
        if (!activeSocket.connected()) return
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
        }
        Log.i(TAG_PTT, "TX ptt:release device=$deviceId channel=$channelId")
        activeSocket.emit("ptt:release", payload)
    }

    fun emitWebRtcOffer(targetSocketId: String, sdp: String, channelId: String = DEFAULT_CHANNEL) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            Log.e(TAG_SIGNALING, "TX webrtc:offer dropped: socket not connected")
            return
        }
        val payload = JSONObject().apply {
            put("targetSocketId", targetSocketId)
            put("channelId", channelId)
            put("sdp", sdp)
        }
        Log.i(TAG_SIGNALING, "TX webrtc:offer target=$targetSocketId sdpBytes=${sdp.length}")
        activeSocket.emit("webrtc:offer", payload)
    }

    fun emitWebRtcAnswer(targetSocketId: String, sdp: String, channelId: String = DEFAULT_CHANNEL) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            Log.e(TAG_SIGNALING, "TX webrtc:answer dropped: socket not connected")
            return
        }
        val payload = JSONObject().apply {
            put("targetSocketId", targetSocketId)
            put("channelId", channelId)
            put("sdp", sdp)
        }
        Log.i(TAG_SIGNALING, "TX webrtc:answer target=$targetSocketId sdpBytes=${sdp.length}")
        activeSocket.emit("webrtc:answer", payload)
    }

    fun emitWebRtcIce(
        targetSocketId: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String,
        channelId: String = DEFAULT_CHANNEL
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            Log.w(TAG_SIGNALING, "TX webrtc:ice dropped: socket not connected")
            return
        }
        val candObj = JSONObject().apply {
            put("sdpMid", sdpMid)
            put("sdpMLineIndex", sdpMLineIndex)
            put("candidate", candidate)
        }
        val payload = JSONObject().apply {
            put("targetSocketId", targetSocketId)
            put("channelId", channelId)
            put("candidate", candObj)
        }
        Log.d(TAG_SIGNALING, "TX webrtc:ice target=$targetSocketId ${summarizeCandidate(candidate)}")
        activeSocket.emit("webrtc:ice", payload)
    }

    fun emitSosCreate(
        payload: JSONObject,
        onResult: (ok: Boolean, duplicate: Boolean, alertJson: JSONObject?, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, false, null, "Not connected to relay server.")
            return
        }

        Log.i(TAG_SOS, "TX sos:create alertId=${payload.optString("alertId")}")
        activeSocket.emit("sos:create", payload, Ack { args ->
            val ackJson = args.firstOrNull() as? JSONObject
            if (ackJson == null) {
                onResult(false, false, null, "No server acknowledgement received.")
                return@Ack
            }
            val ok = ackJson.optBoolean("ok", false)
            val duplicate = ackJson.optBoolean("duplicate", false)
            val alertObj = ackJson.optJSONObject("alert")
            val err = if (ok) null else ackJson.optString("error", "SOS rejected by server.")
            onResult(ok, duplicate, alertObj, err)
        })
    }

    fun emitSosAcknowledge(
        alertId: String,
        deviceId: String,
        deviceName: String,
        onResult: (ok: Boolean, alertJson: JSONObject?, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, null, "Offline. Connect to server to acknowledge SOS.")
            return
        }

        val payload = JSONObject().apply {
            put("alertId", alertId)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
        }
        Log.i(TAG_SOS, "TX sos:acknowledge alertId=$alertId device=$deviceId")
        activeSocket.emit("sos:acknowledge", payload, Ack { args ->
            val ackJson = args.firstOrNull() as? JSONObject
            if (ackJson == null) {
                onResult(false, null, "No acknowledgement response from server.")
                return@Ack
            }
            val ok = ackJson.optBoolean("ok", false)
            val alertObj = ackJson.optJSONObject("alert")
            val err = if (ok) null else ackJson.optString("error", "Acknowledge failed.")
            onResult(ok, alertObj, err)
        })
    }

    fun emitSosResolve(
        alertId: String,
        deviceId: String,
        resolverName: String,
        resolutionNote: String,
        onResult: (ok: Boolean, alertJson: JSONObject?, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, null, "Offline. Connect to server to resolve SOS.")
            return
        }

        val payload = JSONObject().apply {
            put("alertId", alertId)
            put("deviceId", deviceId)
            put("resolverName", resolverName)
            put("resolutionNote", resolutionNote)
        }
        Log.i(TAG_SOS, "TX sos:resolve alertId=$alertId device=$deviceId")
        activeSocket.emit("sos:resolve", payload, Ack { args ->
            val ackJson = args.firstOrNull() as? JSONObject
            if (ackJson == null) {
                onResult(false, null, "No resolve response from server.")
                return@Ack
            }
            val ok = ackJson.optBoolean("ok", false)
            val alertObj = ackJson.optJSONObject("alert")
            val err = if (ok) null else ackJson.optString("error", "Resolve failed.")
            onResult(ok, alertObj, err)
        })
    }

    fun emitSosSync() {
        val activeSocket = synchronized(lock) { socket } ?: return
        if (!activeSocket.connected()) return
        Log.i(TAG_SOS, "TX sos:sync")
        activeSocket.emit("sos:sync", JSONObject())
    }

    fun emitSosAckRead(alertId: String, deviceId: String, readAt: Long) {
        val activeSocket = synchronized(lock) { socket } ?: return
        if (!activeSocket.connected()) return
        val payload = JSONObject().apply {
            put("alertId", alertId)
            put("deviceId", deviceId)
            put("readAt", readAt)
        }
        activeSocket.emit("sos:ack_read", payload)
    }

    fun setActiveChannelId(channelId: String) {
        synchronized(lock) {
            currentChannelId = channelId.ifBlank { DEFAULT_CHANNEL }
        }
    }

    fun emitChannelSync() {
        val activeSocket = synchronized(lock) { socket } ?: return
        if (!activeSocket.connected()) return
        activeSocket.emit("channel:sync", JSONObject())
    }

    fun emitChannelCreate(
        deviceId: String,
        channelName: String,
        description: String,
        channelType: String,
        memberDeviceIds: List<String>,
        onResult: (ok: Boolean, channelJson: JSONObject?, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, null, "Not connected to relay server.")
            return
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelName", channelName)
            put("description", description)
            put("channelType", channelType)
            put("memberDeviceIds", org.json.JSONArray(memberDeviceIds))
        }
        activeSocket.emit("channel:create", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject
            if (ack == null) {
                onResult(false, null, "No response from server.")
                return@Ack
            }
            val ok = ack.optBoolean("ok", false)
            onResult(ok, ack.optJSONObject("channel"), if (ok) null else ack.optString("error", "Create failed."))
        })
    }

    fun emitChannelUpdate(
        deviceId: String,
        channelId: String,
        channelName: String? = null,
        description: String? = null,
        status: String? = null,
        onResult: (ok: Boolean, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, "Not connected to relay server.")
            return
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
            if (channelName != null) put("channelName", channelName)
            if (description != null) put("description", description)
            if (status != null) put("status", status)
        }
        activeSocket.emit("channel:update", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject
            val ok = ack?.optBoolean("ok", false) == true
            val err = if (ok) null else ack?.optString("error", "Update failed.") ?: "No response."
            onResult(ok, err)
        })
    }

    fun emitChannelJoin(
        deviceId: String,
        channelId: String,
        requestOnly: Boolean = false,
        onResult: (ok: Boolean, code: String, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, "OFFLINE", "Offline. Reconnect to switch or join channels.")
            return
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
            put("requestOnly", requestOnly)
        }
        activeSocket.emit("channel:join", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject
            if (ack == null) {
                onResult(false, "TIMEOUT", "No response from server.")
                return@Ack
            }
            val ok = ack.optBoolean("ok", false)
            if (ok) {
                setActiveChannelId(channelId)
            }
            onResult(
                ok,
                ack.optString("code", ""),
                if (ok) null else ack.optString("error", "Unable to join channel.")
            )
        })
    }

    fun emitChannelLeave(
        deviceId: String,
        channelId: String,
        onResult: (ok: Boolean, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, "Offline.")
            return
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
        }
        activeSocket.emit("channel:leave", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject
            val ok = ack?.optBoolean("ok", false) == true
            if (ok) setActiveChannelId(DEFAULT_CHANNEL)
            onResult(ok, if (ok) null else ack?.optString("error", "Unable to leave channel."))
        })
    }

    fun emitChannelMembers(
        deviceId: String,
        channelId: String,
        action: String,
        targetDeviceId: String,
        role: String = "MEMBER",
        onResult: (ok: Boolean, error: String?) -> Unit
    ) {
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.connected()) {
            onResult(false, "Offline.")
            return
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", channelId)
            put("action", action)
            put("targetDeviceId", targetDeviceId)
            put("role", role)
        }
        activeSocket.emit("channel:members", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject
            val ok = ack?.optBoolean("ok", false) == true
            onResult(ok, if (ok) null else ack?.optString("error", "Member update failed.") ?: "No response.")
        })
    }

    private fun registerDeviceInternal(targetSocket: Socket, deviceId: String) {
        val regChannel: String
        val token: String
        val secret: String
        synchronized(lock) {
            regChannel = currentChannelId.ifBlank { DEFAULT_CHANNEL }
            token = currentAuthToken
            secret = currentDeviceSecret
        }
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("channelId", regChannel)
            if (token.isNotBlank()) put("token", token)
            if (secret.isNotBlank()) put("deviceSecret", secret)
        }
        Log.i(TAG_SIGNALING, "TX device:register device=$deviceId channel=$regChannel hasToken=${token.isNotBlank()}")
        targetSocket.emit("device:register", payload, Ack { args ->
            val ack = args.firstOrNull() as? JSONObject ?: return@Ack
            if (!ack.optBoolean("ok", true)) {
                val code = ack.optString("code", "")
                val err = ack.optString("error", "Registration rejected.")
                Log.w(TAG_SIGNALING, "device:register rejected code=$code error=$err")
                if (code == "ACCOUNT_REVOKED") {
                    listener?.onAccessRevoked(JSONObject().apply { put("reason", err) })
                } else {
                    listener?.onChannelJoinDecision(JSONObject().apply {
                        put("channelId", regChannel)
                        put("approved", false)
                        put("message", err)
                    })
                }
            }
        })
    }

    private fun disconnectInternal() {
        isConnectingOrActive = false
        socket?.let { existing ->
            existing.off()
            existing.io().off()
            existing.disconnect()
        }
        socket = null
    }

    private fun summarizeCandidate(candidate: String): String {
        val parts = candidate.split(' ')
        if (parts.size < 8) return "cand"
        val proto = parts[2]
        val ip = parts[4]
        val port = parts[5]
        val typIndex = parts.indexOf("typ")
        val candType = if (typIndex >= 0 && typIndex + 1 < parts.size) parts[typIndex + 1] else "?"
        return "$proto $ip:$port typ=$candType"
    }

    companion object {
        private const val TAG_PTT = "WALKIE_PTT"
        private const val TAG_SIGNALING = "WALKIE_SIGNALING"
        private const val TAG_SOS = "WALKIE_SOS"
        private const val TAG_PHOTO = "WALKIE_PHOTO"
        private const val TAG_CHANNEL = "WALKIE_CHANNEL"
        private const val DEFAULT_CHANNEL = "general"
    }
}
