package com.walkielink.app.data.model

import org.json.JSONArray
import org.json.JSONObject

enum class GlobalRole(val displayLabel: String) {
    SUPER_ADMIN("SUPER ADMIN"),
    DEPARTMENT_ADMIN("DEPT ADMIN"),
    WORKER("WORKER");

    companion object {
        fun fromString(raw: String?): GlobalRole {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: WORKER
        }
    }
}

enum class VerificationStatus(val displayLabel: String) {
    VERIFIED("Verified"),
    PENDING_VERIFICATION("Pending Verification"),
    REVOKED("Revoked"),
    UNREGISTERED("Not Registered");

    companion object {
        fun fromString(raw: String?): VerificationStatus {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: UNREGISTERED
        }
    }
}

data class VerifiedUserProfile(
    val userId: String,
    val deviceId: String,
    val fullName: String,
    val employeeId: String,
    val department: String,
    val designation: String,
    val globalRole: GlobalRole,
    val verificationStatus: VerificationStatus,
    val canAllCall: Boolean = false,
    val lastIp: String = ""
) {
    val isVerified: Boolean get() = verificationStatus == VerificationStatus.VERIFIED
    val isSuperAdmin: Boolean get() = isVerified && globalRole == GlobalRole.SUPER_ADMIN
    val isDepartmentAdmin: Boolean get() = isVerified && globalRole == GlobalRole.DEPARTMENT_ADMIN
    val isAnyAdmin: Boolean get() = isSuperAdmin || isDepartmentAdmin
    val canTransmitAllCall: Boolean get() = isVerified && (isSuperAdmin || canAllCall)
    val accountRoleDisplay: String
        get() = when {
            globalRole == GlobalRole.SUPER_ADMIN -> "Super Admin"
            canAllCall && globalRole == GlobalRole.DEPARTMENT_ADMIN -> "Emergency & Dept Admin"
            canAllCall -> "Emergency Admin"
            globalRole == GlobalRole.DEPARTMENT_ADMIN -> "Department Admin"
            designation.equals("Supervisor", ignoreCase = true) -> "Supervisor"
            else -> "Worker"
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("userId", userId)
        put("deviceId", deviceId)
        put("fullName", fullName)
        put("employeeId", employeeId)
        put("department", department)
        put("designation", designation)
        put("globalRole", globalRole.name)
        put("verificationStatus", verificationStatus.name)
        put("canAllCall", canAllCall)
        put("lastIp", lastIp)
    }

    companion object {
        fun fromJson(obj: JSONObject?): VerifiedUserProfile? {
            if (obj == null) return null
            val userId = obj.optString("userId", "").trim()
            val deviceId = obj.optString("deviceId", "").trim()
            val fullName = obj.optString("fullName", "").trim()
            if (userId.isBlank() || deviceId.isBlank() || fullName.isBlank()) return null

            val role = GlobalRole.fromString(obj.optString("globalRole", "WORKER"))
            return VerifiedUserProfile(
                userId = userId,
                deviceId = deviceId,
                fullName = fullName,
                employeeId = obj.optString("employeeId", "").trim(),
                department = obj.optString("department", "").trim(),
                designation = obj.optString("designation", "").trim(),
                globalRole = role,
                verificationStatus = VerificationStatus.fromString(
                    obj.optString("verificationStatus", "PENDING_VERIFICATION")
                ),
                canAllCall = role == GlobalRole.SUPER_ADMIN || obj.optBoolean("canAllCall", false),
                lastIp = obj.optString("lastIp", "").trim()
            )
        }
    }
}

data class EnrolledEmployee(
    val employeeId: String,
    val fullName: String,
    val department: String,
    val designation: String,
    val status: String,
    val claimedByUserId: String? = null
) {
    companion object {
        fun fromJson(obj: JSONObject?): EnrolledEmployee? {
            if (obj == null) return null
            val empId = obj.optString("employeeId", "").trim()
            val fullName = obj.optString("fullName", "").trim()
            if (empId.isBlank() || fullName.isBlank()) return null
            return EnrolledEmployee(
                employeeId = empId,
                fullName = fullName,
                department = obj.optString("department", "").trim(),
                designation = obj.optString("designation", "").trim(),
                status = obj.optString("status", "AVAILABLE").trim(),
                claimedByUserId = obj.optCleanString("claimedByUserId")
            )
        }
    }
}

data class ChannelMemberProfile(
    val deviceId: String,
    val userId: String?,
    val fullName: String,
    val employeeId: String,
    val department: String,
    val designation: String,
    val globalRole: GlobalRole,
    val channelRole: String,
    val verificationStatus: VerificationStatus,
    val online: Boolean,
    val ipAddress: String
) {
    val isDeptAdminOnChannel: Boolean
        get() = channelRole.equals("MANAGER", ignoreCase = true) || globalRole == GlobalRole.SUPER_ADMIN

    companion object {
        fun fromJson(obj: JSONObject?): ChannelMemberProfile? {
            if (obj == null) return null
            val deviceId = obj.optString("deviceId", "").trim()
            if (deviceId.isBlank()) return null
            return ChannelMemberProfile(
                deviceId = deviceId,
                userId = obj.optCleanString("userId"),
                fullName = obj.optString("fullName", deviceId).trim().ifBlank { deviceId },
                employeeId = obj.optString("employeeId", "").trim(),
                department = obj.optString("department", "").trim(),
                designation = obj.optString("designation", "").trim(),
                globalRole = GlobalRole.fromString(obj.optString("globalRole", "WORKER")),
                channelRole = obj.optString("channelRole", "MEMBER").trim(),
                verificationStatus = VerificationStatus.fromString(
                    obj.optString("verificationStatus", "UNREGISTERED")
                ),
                online = obj.optBoolean("online", false),
                ipAddress = obj.optString("ipAddress", "").trim()
            )
        }
    }
}

data class JoinRequestProfile(
    val deviceId: String,
    val userId: String?,
    val fullName: String,
    val employeeId: String,
    val department: String,
    val designation: String,
    val globalRole: GlobalRole,
    val verificationStatus: VerificationStatus,
    val ipAddress: String,
    val requestedAt: Long,
    val status: String
) {
    companion object {
        fun fromJson(obj: JSONObject?): JoinRequestProfile? {
            if (obj == null) return null
            val deviceId = obj.optString("deviceId", "").trim()
            if (deviceId.isBlank()) return null
            return JoinRequestProfile(
                deviceId = deviceId,
                userId = obj.optCleanString("userId"),
                fullName = obj.optString("fullName", deviceId).trim().ifBlank { deviceId },
                employeeId = obj.optString("employeeId", "UNVERIFIED").trim(),
                department = obj.optString("department", "").trim(),
                designation = obj.optString("designation", "").trim(),
                globalRole = GlobalRole.fromString(obj.optString("globalRole", "WORKER")),
                verificationStatus = VerificationStatus.fromString(
                    obj.optString("verificationStatus", "UNREGISTERED")
                ),
                ipAddress = obj.optString("ipAddress", "").trim(),
                requestedAt = obj.optLong("requestedAt", 0L),
                status = obj.optString("status", "Pending Approval").trim()
            )
        }
    }
}

data class SecurityAuditLogItem(
    val id: Long,
    val timestamp: Long,
    val actorDeviceId: String?,
    val actorRole: String?,
    val eventType: String,
    val targetDeviceId: String?,
    val channelId: String?,
    val ipAddress: String,
    val outcome: String,
    val summary: String
) {
    companion object {
        fun fromJson(obj: JSONObject?): SecurityAuditLogItem? {
            if (obj == null) return null
            val eventType = obj.optString("eventType", "").trim()
            if (eventType.isBlank()) return null
            val details = obj.optJSONObject("details")
            val summary = buildString {
                details?.keys()?.forEach { key ->
                    val v = details.opt(key)
                    if (v != null && v.toString().isNotBlank() && v.toString() != "null") {
                        if (isNotEmpty()) append(" · ")
                        append("$key: $v")
                    }
                }
            }
            return SecurityAuditLogItem(
                id = obj.optLong("id", 0L),
                timestamp = obj.optLong("timestamp", 0L),
                actorDeviceId = obj.optCleanString("actorDeviceId"),
                actorRole = obj.optCleanString("actorRole"),
                eventType = eventType,
                targetDeviceId = obj.optCleanString("targetDeviceId"),
                channelId = obj.optCleanString("channelId"),
                ipAddress = obj.optString("ipAddress", "").trim(),
                outcome = obj.optString("outcome", "SUCCESS").trim(),
                summary = summary
            )
        }
    }
}

data class AdminDirectoryState(
    val users: List<VerifiedUserProfile> = emptyList(),
    val employees: List<EnrolledEmployee> = emptyList(),
    val auditLogs: List<SecurityAuditLogItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
) {
    companion object {
        fun fromDirectoryJson(obj: JSONObject): AdminDirectoryState {
            val usersArr = obj.optJSONArray("users") ?: JSONArray()
            val empArr = obj.optJSONArray("employees") ?: JSONArray()
            val logsArr = obj.optJSONArray("auditLogs") ?: JSONArray()
            return AdminDirectoryState(
                users = buildList {
                    for (i in 0 until usersArr.length()) {
                        VerifiedUserProfile.fromJson(usersArr.optJSONObject(i))?.let(::add)
                    }
                },
                employees = buildList {
                    for (i in 0 until empArr.length()) {
                        EnrolledEmployee.fromJson(empArr.optJSONObject(i))?.let(::add)
                    }
                },
                auditLogs = buildList {
                    for (i in 0 until logsArr.length()) {
                        SecurityAuditLogItem.fromJson(logsArr.optJSONObject(i))?.let(::add)
                    }
                },
                isLoading = false,
                error = null
            )
        }
    }
}
