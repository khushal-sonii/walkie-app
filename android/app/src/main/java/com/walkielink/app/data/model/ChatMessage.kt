package com.walkielink.app.data.model

enum class VoiceDownloadState {
    NOT_APPLICABLE,
    DOWNLOADING,
    READY,
    FAILED
}

enum class PhotoTransferState {
    NOT_APPLICABLE,
    UPLOADING,
    UPLOAD_FAILED,
    DOWNLOADING,
    READY,
    DOWNLOAD_FAILED
}

data class ChatMessage(
    val id: String,
    val clientMessageId: String,
    val senderId: String,
    val deviceId: String,
    val senderName: String? = null,
    val senderEmployeeId: String? = null,
    val channelId: String,
    val type: String,
    val text: String,
    val timestamp: Long,
    val isFromMe: Boolean,
    val audioUrl: String? = null,
    val durationMs: Long = 0L,
    val localAudioPath: String? = null,
    val downloadState: VoiceDownloadState = VoiceDownloadState.NOT_APPLICABLE,
    val imageUrl: String? = null,
    val thumbnailUrl: String? = null,
    val localImagePath: String? = null,
    val localThumbnailPath: String? = null,
    val imageSizeBytes: Long = 0L,
    val mimeType: String? = null,
    val photoTransferState: PhotoTransferState = PhotoTransferState.NOT_APPLICABLE,
    val uploadProgress: Int = 0,
    val sourceUriString: String? = null
) {
    fun resolveSenderDisplayName(knownDevices: List<KnownDevice> = emptyList()): String {
        if (isFromMe) return "You"
        val peer = knownDevices.firstOrNull { it.deviceId == deviceId }
        val knownName = peer?.fullName?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        if (knownName != null) {
            val emp = peer.employeeId?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            return if (emp != null) "$knownName ($emp)" else knownName
        }
        val storedName = senderName?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        if (storedName != null) {
            val emp = senderEmployeeId?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            return if (emp != null) "$storedName ($emp)" else storedName
        }
        return deviceId
    }

    /**
     * Invariant UI key for Compose LazyColumn so promoting a local optimistic bubble ID
     * (`local_<uuid>`) to a server ID (`photo_<ts>_<seq>`) never collides or recreates slots.
     */
    val listKey: String
        get() = if (clientMessageId.isNotBlank()) "$type:$deviceId:$clientMessageId" else id
}
