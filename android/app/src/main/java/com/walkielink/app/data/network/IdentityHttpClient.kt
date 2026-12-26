package com.walkielink.app.data.network

import android.util.Log
import com.walkielink.app.data.model.AdminDirectoryState
import com.walkielink.app.data.model.EnrolledEmployee
import com.walkielink.app.data.model.SecurityAuditLogItem
import com.walkielink.app.data.model.VerifiedUserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class IdentityStatusResponse(
    val setupRequired: Boolean,
    val hasSuperAdmin: Boolean,
    val profile: VerifiedUserProfile?
)

data class AuthSessionResponse(
    val profile: VerifiedUserProfile,
    val token: String,
    val setupRequired: Boolean
)

/**
 * Offline LAN HTTP client for identity setup, employee roster enrollment,
 * Super Admin / Department Admin RBAC assignment, and audit log queries.
 */
class IdentityHttpClient {

    suspend fun fetchIdentityStatus(
        baseUrl: String,
        authToken: String = ""
    ): Result<IdentityStatusResponse> = withContext(Dispatchers.IO) {
        requestJson(
            method = "GET",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/status",
            authToken = authToken,
            body = null
        ).map { json ->
            IdentityStatusResponse(
                setupRequired = json.optBoolean("setupRequired", false),
                hasSuperAdmin = json.optBoolean("hasSuperAdmin", false),
                profile = VerifiedUserProfile.fromJson(json.optJSONObject("profile"))
            )
        }
    }

    suspend fun setupSuperAdmin(
        baseUrl: String,
        setupSecret: String,
        deviceId: String,
        deviceSecret: String,
        password: String = "",
        fullName: String,
        employeeId: String,
        department: String,
        designation: String
    ): Result<AuthSessionResponse> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("setupSecret", setupSecret.trim())
            put("deviceId", deviceId)
            put("deviceSecret", deviceSecret)
            if (password.isNotBlank()) put("password", password)
            put("fullName", fullName.trim())
            put("employeeId", employeeId.trim())
            put("department", department.trim().ifBlank { "Management" })
            put("designation", designation.trim())
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/setup-super-admin",
            authToken = "",
            body = payload
        ).mapCatching { json ->
            val profile = VerifiedUserProfile.fromJson(json.optJSONObject("profile"))
                ?: error("Missing profile in Super Admin setup response.")
            val token = json.optString("token", "").trim()
            if (token.isBlank()) error("Missing session token.")
            AuthSessionResponse(
                profile = profile,
                token = token,
                setupRequired = json.optBoolean("setupRequired", false)
            )
        }
    }

    suspend fun registerUser(
        baseUrl: String,
        deviceId: String,
        deviceSecret: String,
        password: String = "",
        fullName: String,
        employeeId: String,
        department: String,
        designation: String
    ): Result<AuthSessionResponse> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("deviceId", deviceId)
            put("deviceSecret", deviceSecret)
            if (password.isNotBlank()) put("password", password)
            put("fullName", fullName.trim())
            put("employeeId", employeeId.trim())
            put("department", department.trim())
            put("designation", designation.trim())
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/register",
            authToken = "",
            body = payload
        ).mapCatching { json ->
            val profile = VerifiedUserProfile.fromJson(json.optJSONObject("profile"))
                ?: error("Missing profile in registration response.")
            val token = json.optString("token", "").trim()
            if (token.isBlank()) error("Missing session token.")
            AuthSessionResponse(
                profile = profile,
                token = token,
                setupRequired = json.optBoolean("setupRequired", false)
            )
        }
    }

    suspend fun loginUser(
        baseUrl: String,
        employeeId: String,
        password: String,
        deviceId: String,
        deviceSecret: String
    ): Result<AuthSessionResponse> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("employeeId", employeeId.trim())
            put("password", password)
            put("deviceId", deviceId)
            put("deviceSecret", deviceSecret)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/login",
            authToken = "",
            body = payload
        ).mapCatching { json ->
            val profile = VerifiedUserProfile.fromJson(json.optJSONObject("profile"))
                ?: error("Missing profile in login response.")
            val token = json.optString("token", "").trim()
            if (token.isBlank()) error("Missing session token.")
            AuthSessionResponse(
                profile = profile,
                token = token,
                setupRequired = json.optBoolean("setupRequired", false)
            )
        }
    }

    suspend fun logoutUser(
        baseUrl: String,
        authToken: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/logout",
            authToken = authToken,
            body = JSONObject()
        ).map { true }
    }

    suspend fun changePassword(
        baseUrl: String,
        authToken: String,
        currentPassword: String,
        newPassword: String
    ): Result<AuthSessionResponse> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/identity/change-password",
            authToken = authToken,
            body = payload
        ).mapCatching { json ->
            val profile = VerifiedUserProfile.fromJson(json.optJSONObject("profile"))
                ?: error("Missing profile in password update response.")
            val token = json.optString("token", "").trim()
            if (token.isBlank()) error("Missing rotated token.")
            AuthSessionResponse(
                profile = profile,
                token = token,
                setupRequired = false
            )
        }
    }

    suspend fun fetchAdminDirectory(
        baseUrl: String,
        authToken: String
    ): Result<AdminDirectoryState> = withContext(Dispatchers.IO) {
        requestJson(
            method = "GET",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/directory",
            authToken = authToken,
            body = null
        ).map { json ->
            AdminDirectoryState.fromDirectoryJson(json)
        }
    }

    suspend fun enrollEmployee(
        baseUrl: String,
        authToken: String,
        employeeId: String,
        fullName: String,
        department: String,
        designation: String
    ): Result<EnrolledEmployee?> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("employeeId", employeeId.trim())
            put("fullName", fullName.trim())
            put("department", department.trim())
            put("designation", designation.trim())
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/employees",
            authToken = authToken,
            body = payload
        ).map { json ->
            EnrolledEmployee.fromJson(json.optJSONObject("employee"))
        }
    }

    suspend fun verifyPendingUser(
        baseUrl: String,
        authToken: String,
        targetDeviceId: String,
        approve: Boolean
    ): Result<VerifiedUserProfile?> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("targetDeviceId", targetDeviceId)
            put("approve", approve)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/verify-user",
            authToken = authToken,
            body = payload
        ).map { json ->
            VerifiedUserProfile.fromJson(json.optJSONObject("user"))
        }
    }

    suspend fun assignDepartmentAdmin(
        baseUrl: String,
        authToken: String,
        channelId: String,
        targetDeviceId: String,
        assign: Boolean,
        transfer: Boolean = false
    ): Result<VerifiedUserProfile?> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("channelId", channelId)
            put("targetDeviceId", targetDeviceId)
            put("assign", assign)
            put("transfer", transfer)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/assign-dept-admin",
            authToken = authToken,
            body = payload
        ).map { json ->
            VerifiedUserProfile.fromJson(json.optJSONObject("user"))
        }
    }

    suspend fun revokeUserAccess(
        baseUrl: String,
        authToken: String,
        targetDeviceId: String,
        revoke: Boolean
    ): Result<VerifiedUserProfile?> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("targetDeviceId", targetDeviceId)
            put("revoke", revoke)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/revoke-user",
            authToken = authToken,
            body = payload
        ).map { json ->
            VerifiedUserProfile.fromJson(json.optJSONObject("user"))
        }
    }

    suspend fun setAllCallPermission(
        baseUrl: String,
        authToken: String,
        targetDeviceId: String,
        enabled: Boolean
    ): Result<VerifiedUserProfile?> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("targetDeviceId", targetDeviceId)
            put("enabled", enabled)
        }
        requestJson(
            method = "POST",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/all-call-permission",
            authToken = authToken,
            body = payload
        ).map { json ->
            VerifiedUserProfile.fromJson(json.optJSONObject("user"))
        }
    }

    suspend fun fetchAuditLogs(
        baseUrl: String,
        authToken: String,
        limit: Int = 80
    ): Result<List<SecurityAuditLogItem>> = withContext(Dispatchers.IO) {
        requestJson(
            method = "GET",
            endpoint = "${baseUrl.trimEnd('/')}/api/admin/audit-logs?limit=$limit",
            authToken = authToken,
            body = null
        ).map { json ->
            val arr = json.optJSONArray("auditLogs")
            buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        SecurityAuditLogItem.fromJson(arr.optJSONObject(i))?.let(::add)
                    }
                }
            }
        }
    }

    private fun requestJson(
        method: String,
        endpoint: String,
        authToken: String,
        body: JSONObject?
    ): Result<JSONObject> {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8_000
                readTimeout = 12_000
                useCaches = false
                setRequestProperty("Accept", "application/json")
                if (authToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $authToken")
                }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }

            if (body != null) {
                OutputStreamWriter(BufferedOutputStream(connection.outputStream), Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                    writer.flush()
                }
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try {
                if (text.isNotBlank()) JSONObject(text) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }

            if (code in 200..299 && json.optBoolean("ok", false)) {
                Result.success(json)
            } else {
                val err = json.optString("error", "Request failed (HTTP $code).")
                Result.failure(IllegalStateException(err))
            }
        } catch (ex: Exception) {
            Log.e(TAG, "$method $endpoint failed: ${ex.message}", ex)
            Result.failure(IllegalStateException(ex.localizedMessage ?: "Network request failed."))
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val TAG = "WALKIE_IDENTITY"
    }
}
