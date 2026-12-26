package com.walkielink.app.data.model

enum class RadioBroadcastMode(val label: String) {
    DEPARTMENT("Department Radio"),
    ALL_CALL("All-Call · All Departments")
}

sealed class RadioChannelTarget {
    abstract val slotLabel: String
    abstract val displayTitle: String
    abstract val isDepartment: Boolean

    data class Department(
        override val slotLabel: String,
        val channel: WalkieChannel
    ) : RadioChannelTarget() {
        override val displayTitle: String get() = channel.channelName
        override val isDepartment: Boolean get() = true
    }

    data class Individual(
        override val slotLabel: String,
        val peer: KnownDevice
    ) : RadioChannelTarget() {
        override val displayTitle: String get() = "${peer.displayTitle} (Individual)"
        override val isDepartment: Boolean get() = false
    }

    companion object {
        fun buildOrderedList(
            channels: List<WalkieChannel>,
            knownDevices: List<KnownDevice>,
            selfDeviceId: String,
            selfUserId: String? = null
        ): List<RadioChannelTarget> {
            val joinedDepts = channels
                .filter { it.isMember && it.status == ChannelStatus.ACTIVE }
                .sortedWith(
                    compareBy<WalkieChannel> {
                        when (it.channelId) {
                            "general" -> 0
                            "emergency" -> 2
                            else -> 1
                        }
                    }.thenBy { it.channelName.lowercase() }
                )

            val onlineUsers = knownDevices
                .filter { dev ->
                    dev.online &&
                        dev.deviceId != selfDeviceId &&
                        !dev.deviceId.startsWith("acct:") &&
                        (selfUserId.isNullOrBlank() || dev.userId != selfUserId) &&
                        dev.verificationStatus == VerificationStatus.VERIFIED
                }
                .sortedBy { (it.fullName ?: it.deviceId).lowercase() }

            val items = mutableListOf<RadioChannelTarget>()
            var slot = 1
            joinedDepts.forEach { ch ->
                items += Department(slotLabel = "CH %02d".format(slot), channel = ch)
                slot += 1
            }
            onlineUsers.forEach { peer ->
                items += Individual(slotLabel = "CH %02d".format(slot), peer = peer)
                slot += 1
            }
            return items
        }
    }
}

sealed interface PttState {
    data object Idle : PttState
    data class Recording(val elapsedMs: Long) : PttState
    data class Uploading(val progressPercent: Int) : PttState
}

sealed interface LivePttState {
    data object Disconnected : LivePttState
    data object Ready : LivePttState
    data object Requesting : LivePttState
    data class Transmitting(
        val elapsedMs: Long,
        val activeListeners: Int,
        val iceState: String = "connecting",
        val isAllCall: Boolean = false,
        val isPrivate: Boolean = false,
        val speakerDisplayName: String = "",
        val peerEmployeeId: String = "",
        val peerDepartment: String = ""
    ) : LivePttState

    data class Listening(
        val speakerDeviceId: String,
        val iceState: String = "connecting",
        val isAllCall: Boolean = false,
        val isPrivate: Boolean = false,
        val speakerDisplayName: String = "",
        val peerEmployeeId: String = "",
        val peerDepartment: String = ""
    ) : LivePttState

    data class Busy(
        val speakerDeviceId: String,
        val message: String,
        val isAllCall: Boolean = false,
        val isPrivate: Boolean = false,
        val speakerDisplayName: String = ""
    ) : LivePttState

    data class ConnectionFailed(
        val reason: String
    ) : LivePttState
}

data class PlaybackState(
    val playingMessageId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)
