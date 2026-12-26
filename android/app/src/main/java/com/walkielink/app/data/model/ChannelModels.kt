package com.walkielink.app.data.model

import org.json.JSONArray
import org.json.JSONObject

enum class ChannelType(val label: String) {
    DEFAULT("DEFAULT"),
    DEPARTMENT("DEPT"),
    EMERGENCY("EMERGENCY"),
    CUSTOM("GROUP");

    companion object {
        fun fromString(raw: String): ChannelType {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                ?: CUSTOM
        }
    }
}

enum class ChannelStatus {
    ACTIVE,
    ARCHIVED;

    companion object {
        fun fromString(raw: String): ChannelStatus {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                ?: ACTIVE
        }
    }
}

data class KnownDevice(
    val deviceId: String,
    val online: Boolean,
    val userId: String? = null,
    val fullName: String? = null,
    val employeeId: String? = null,
    val department: String? = null,
    val designation: String? = null,
    val globalRole: GlobalRole = GlobalRole.WORKER,
    val verificationStatus: VerificationStatus = VerificationStatus.UNREGISTERED,
    val ipAddress: String = ""
) {
    val displayTitle: String
        get() = fullName?.takeIf { it.isNotBlank() } ?: deviceId

    companion object {
        fun fromJson(obj: JSONObject?): KnownDevice? {
            if (obj == null) return null
            val devId = obj.optString("deviceId", "").trim()
            if (devId.isBlank()) return null
            return KnownDevice(
                deviceId = devId,
                online = obj.optBoolean("online", false),
                userId = obj.optCleanString("userId"),
                fullName = obj.optCleanString("fullName"),
                employeeId = obj.optCleanString("employeeId"),
                department = obj.optCleanString("department"),
                designation = obj.optCleanString("designation"),
                globalRole = GlobalRole.fromString(obj.optString("globalRole", "WORKER")),
                verificationStatus = VerificationStatus.fromString(
                    obj.optString("verificationStatus", "UNREGISTERED")
                ),
                ipAddress = obj.optString("ipAddress", "").trim()
            )
        }
    }
}

data class WalkieChannel(
    val channelId: String,
    val channelName: String,
    val description: String,
    val channelType: ChannelType,
    val createdAt: Long,
    val createdBy: String,
    val memberDeviceIds: List<String>,
    val managerDeviceIds: List<String>,
    val onlineDeviceIds: List<String>,
    val pendingJoinDeviceIds: List<String>,
    val memberProfiles: List<ChannelMemberProfile> = emptyList(),
    val pendingRequests: List<JoinRequestProfile> = emptyList(),
    val status: ChannelStatus,
    val isProtected: Boolean,
    val isMember: Boolean,
    val isManager: Boolean,
    val hasPendingRequest: Boolean,
    val activeSpeakerDeviceId: String? = null
) {
    val onlineMemberCount: Int
        get() = onlineDeviceIds.size

    companion object {
        fun generalFallback(deviceId: String): WalkieChannel = WalkieChannel(
            channelId = "general",
            channelName = "General",
            description = "Plant-wide default announcements and all-hands channel",
            channelType = ChannelType.DEFAULT,
            createdAt = 0L,
            createdBy = "system",
            memberDeviceIds = if (deviceId.isNotBlank()) listOf(deviceId) else emptyList(),
            managerDeviceIds = emptyList(),
            onlineDeviceIds = if (deviceId.isNotBlank()) listOf(deviceId) else emptyList(),
            pendingJoinDeviceIds = emptyList(),
            memberProfiles = emptyList(),
            pendingRequests = emptyList(),
            status = ChannelStatus.ACTIVE,
            isProtected = true,
            isMember = true,
            isManager = false,
            hasPendingRequest = false,
            activeSpeakerDeviceId = null
        )

        fun fromJson(obj: JSONObject): WalkieChannel? {
            val channelId = obj.optString("channelId", "").trim()
            val channelName = obj.optString("channelName", "").trim()
            if (channelId.isBlank() || channelName.isBlank()) return null

            val memberProfilesArr = obj.optJSONArray("memberProfiles")
            val memberProfiles = if (memberProfilesArr != null) {
                buildList {
                    for (i in 0 until memberProfilesArr.length()) {
                        ChannelMemberProfile.fromJson(memberProfilesArr.optJSONObject(i))?.let(::add)
                    }
                }
            } else {
                emptyList()
            }

            val pendingReqArr = obj.optJSONArray("pendingRequests")
            val pendingRequests = if (pendingReqArr != null) {
                buildList {
                    for (i in 0 until pendingReqArr.length()) {
                        JoinRequestProfile.fromJson(pendingReqArr.optJSONObject(i))?.let(::add)
                    }
                }
            } else {
                emptyList()
            }

            return WalkieChannel(
                channelId = channelId,
                channelName = channelName,
                description = obj.optString("description", ""),
                channelType = ChannelType.fromString(obj.optString("channelType", "CUSTOM")),
                createdAt = obj.optLong("createdAt", 0L),
                createdBy = obj.optString("createdBy", "system"),
                memberDeviceIds = obj.optJSONArray("memberDeviceIds").toStringList(),
                managerDeviceIds = obj.optJSONArray("managerDeviceIds").toStringList(),
                onlineDeviceIds = obj.optJSONArray("onlineDeviceIds").toStringList(),
                pendingJoinDeviceIds = obj.optJSONArray("pendingJoinDeviceIds").toStringList(),
                memberProfiles = memberProfiles,
                pendingRequests = pendingRequests,
                status = ChannelStatus.fromString(obj.optString("status", "ACTIVE")),
                isProtected = obj.optBoolean("protected", false),
                isMember = obj.optBoolean("isMember", false),
                isManager = obj.optBoolean("isManager", false),
                hasPendingRequest = obj.optBoolean("hasPendingRequest", false),
                activeSpeakerDeviceId = obj.optCleanString("activeSpeakerDeviceId")
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            return buildList {
                for (i in 0 until length()) {
                    val v = optString(i, "").trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }
    }
}
