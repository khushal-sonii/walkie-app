package com.walkielink.app.data.model

import org.json.JSONArray
import org.json.JSONObject

enum class EmergencyCategory(val label: String) {
    ACCIDENT("Accident"),
    FIRE("Fire"),
    MEDICAL_EMERGENCY("Medical Emergency"),
    MACHINE_FAILURE("Machine Failure"),
    SECURITY_EMERGENCY("Security Emergency"),
    OTHER("Other");

    companion object {
        fun fromLabel(label: String): EmergencyCategory {
            return entries.firstOrNull { it.label.equals(label.trim(), ignoreCase = true) }
                ?: OTHER
        }
    }
}

enum class SosStatus {
    ACTIVE,
    ACKNOWLEDGED,
    RESOLVED;

    companion object {
        fun fromString(raw: String): SosStatus {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                ?: ACTIVE
        }
    }
}

enum class SosDeliveryStatus {
    QUEUED_OFFLINE,
    SENDING,
    SYNCED_ON_SERVER
}

data class SosAttachment(
    val photoId: String,
    val imageUrl: String = "",
    val thumbnailUrl: String = "",
    val mimeType: String = "image/jpeg",
    val sizeBytes: Long = 0L,
    val localPreviewPath: String? = null,
    val localImagePath: String? = null,
    val uploadFailed: Boolean = false,
    val statusNote: String = ""
) {
    fun toServerJson(): JSONObject = JSONObject().apply {
        put("photoId", photoId)
        put("imageUrl", imageUrl)
        put("thumbnailUrl", thumbnailUrl)
        put("mimeType", mimeType)
        put("sizeBytes", sizeBytes)
        put("uploadFailed", uploadFailed)
        put("statusNote", statusNote)
    }

    fun toFullJson(): JSONObject = toServerJson().apply {
        if (localPreviewPath != null) put("localPreviewPath", localPreviewPath)
        if (localImagePath != null) put("localImagePath", localImagePath)
    }

    companion object {
        fun fromJson(json: JSONObject): SosAttachment = SosAttachment(
            photoId = json.optString("photoId", ""),
            imageUrl = json.optString("imageUrl", ""),
            thumbnailUrl = json.optString("thumbnailUrl", json.optString("imageUrl", "")),
            mimeType = json.optString("mimeType", "image/jpeg"),
            sizeBytes = json.optLong("sizeBytes", 0L),
            localPreviewPath = json.optCleanString("localPreviewPath"),
            localImagePath = json.optCleanString("localImagePath"),
            uploadFailed = json.optBoolean("uploadFailed", false),
            statusNote = json.optString("statusNote", "")
        )
    }
}

data class SosLocation(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val capturedAt: Long? = null,
    val statusLabel: String = "Location unavailable"
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val isLowAccuracy: Boolean
        get() = accuracyMeters != null && accuracyMeters > 50f

    fun toJson(): JSONObject = JSONObject().apply {
        if (latitude != null && longitude != null) {
            put("latitude", latitude)
            put("longitude", longitude)
        }
        if (accuracyMeters != null) {
            put("accuracyMeters", accuracyMeters.toDouble())
        }
        if (capturedAt != null) {
            put("capturedAt", capturedAt)
        }
        put("statusLabel", statusLabel)
    }

    companion object {
        fun fromJson(json: JSONObject?): SosLocation {
            if (json == null) return SosLocation()
            val lat = if (json.has("latitude") && !json.isNull("latitude")) {
                json.optDouble("latitude")
            } else null
            val lng = if (json.has("longitude") && !json.isNull("longitude")) {
                json.optDouble("longitude")
            } else null
            val acc = if (json.has("accuracyMeters") && !json.isNull("accuracyMeters")) {
                json.optDouble("accuracyMeters").toFloat()
            } else null
            val captured = if (json.has("capturedAt") && !json.isNull("capturedAt")) {
                json.optLong("capturedAt")
            } else null
            val label = json.optString("statusLabel", "Location unavailable")
            return SosLocation(
                latitude = lat?.takeIf { !it.isNaN() },
                longitude = lng?.takeIf { !it.isNaN() },
                accuracyMeters = acc?.takeIf { !it.isNaN() },
                capturedAt = captured,
                statusLabel = label
            )
        }
    }
}

data class SosAcknowledgement(
    val deviceId: String,
    val deviceName: String,
    val acknowledgedAt: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("acknowledgedAt", acknowledgedAt)
    }

    companion object {
        fun fromJson(json: JSONObject): SosAcknowledgement = SosAcknowledgement(
            deviceId = json.optString("deviceId", ""),
            deviceName = json.optString("deviceName", json.optString("deviceId", "")),
            acknowledgedAt = json.optLong("acknowledgedAt", System.currentTimeMillis())
        )
    }
}

enum class SosTargetScope {
    ALL,
    CHANNEL;

    companion object {
        fun fromString(raw: String): SosTargetScope {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                ?: ALL
        }
    }
}

data class SosAlert(
    val alertId: String,
    val senderDeviceId: String,
    val senderName: String,
    val channelId: String,
    val channelName: String = "",
    val targetScope: SosTargetScope = SosTargetScope.ALL,
    val category: EmergencyCategory,
    val description: String,
    val zone: String,
    val location: SosLocation,
    val status: SosStatus,
    val createdAt: Long,
    val acknowledgements: List<SosAcknowledgement> = emptyList(),
    val ackReadByDevice: Map<String, Long> = emptyMap(),
    val attachments: List<SosAttachment> = emptyList(),
    val resolvedByDeviceId: String? = null,
    val resolvedByName: String? = null,
    val resolvedAt: Long? = null,
    val resolutionNote: String = "",
    val deliveryStatus: SosDeliveryStatus = SosDeliveryStatus.SYNCED_ON_SERVER
) {
    fun hasAcknowledged(deviceId: String): Boolean {
        return acknowledgements.any { it.deviceId == deviceId }
    }

    val latestAckAt: Long
        get() = acknowledgements.maxOfOrNull { it.acknowledgedAt } ?: 0L

    fun hasDeviceReadAcknowledgements(deviceId: String, localReadAt: Long = 0L): Boolean {
        if (acknowledgements.isEmpty()) return true
        val serverReadAt = ackReadByDevice[deviceId] ?: 0L
        val effectiveReadAt = maxOf(serverReadAt, localReadAt)
        return effectiveReadAt >= latestAckAt
    }

    fun toCreatePayloadJson(): JSONObject = JSONObject().apply {
        put("alertId", alertId)
        put("deviceId", senderDeviceId)
        put("senderName", senderName)
        put("channelId", channelId)
        put("channelName", channelName)
        put("targetScope", targetScope.name)
        put("category", category.label)
        put("description", description)
        put("zone", zone)
        put("location", location.toJson())
        put("timestamp", createdAt)
        put("attachments", JSONArray().apply {
            attachments.forEach { put(it.toServerJson()) }
        })
    }

    fun toFullJson(): JSONObject = JSONObject().apply {
        put("alertId", alertId)
        put("senderDeviceId", senderDeviceId)
        put("senderName", senderName)
        put("channelId", channelId)
        put("channelName", channelName)
        put("targetScope", targetScope.name)
        put("category", category.label)
        put("description", description)
        put("zone", zone)
        put("location", location.toJson())
        put("status", status.name)
        put("createdAt", createdAt)
        put("acknowledgements", JSONArray().apply {
            acknowledgements.forEach { put(it.toJson()) }
        })
        if (ackReadByDevice.isNotEmpty()) {
            put("ackReadByDevice", JSONObject().apply {
                ackReadByDevice.forEach { (k, v) -> put(k, v) }
            })
        }
        put("attachments", JSONArray().apply {
            attachments.forEach { put(it.toFullJson()) }
        })
        if (resolvedByDeviceId != null) put("resolvedByDeviceId", resolvedByDeviceId)
        if (resolvedByName != null) put("resolvedByName", resolvedByName)
        if (resolvedAt != null) put("resolvedAt", resolvedAt)
        put("resolutionNote", resolutionNote)
        put("deliveryStatus", deliveryStatus.name)
    }

    companion object {
        fun fromServerJson(
            json: JSONObject,
            deliveryStatus: SosDeliveryStatus = SosDeliveryStatus.SYNCED_ON_SERVER
        ): SosAlert? {
            val alertId = json.optString("alertId", "")
            val senderDeviceId = json.optString("senderDeviceId", json.optString("deviceId", ""))
            if (alertId.isBlank() || senderDeviceId.isBlank()) return null

            val ackArray = json.optJSONArray("acknowledgements")
            val acks = buildList {
                if (ackArray != null) {
                    for (i in 0 until ackArray.length()) {
                        val obj = ackArray.optJSONObject(i) ?: continue
                        val ack = SosAcknowledgement.fromJson(obj)
                        if (ack.deviceId.isNotBlank()) add(ack)
                    }
                }
            }

            val attachArray = json.optJSONArray("attachments")
            val attachments = buildList {
                if (attachArray != null) {
                    for (i in 0 until attachArray.length()) {
                        val obj = attachArray.optJSONObject(i) ?: continue
                        add(SosAttachment.fromJson(obj))
                    }
                }
            }

            val resolvedAt = if (json.has("resolvedAt") && !json.isNull("resolvedAt")) {
                json.optLong("resolvedAt")
            } else null

            val delivery = if (json.has("deliveryStatus")) {
                SosDeliveryStatus.entries.firstOrNull {
                    it.name == json.optString("deliveryStatus")
                } ?: deliveryStatus
            } else {
                deliveryStatus
            }

            val ackReadMap = buildMap {
                val readObj = json.optJSONObject("ackReadByDevice")
                if (readObj != null) {
                    val keys = readObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val ts = readObj.optLong(k, 0L)
                        if (k.isNotBlank() && ts > 0L) put(k, ts)
                    }
                }
            }

            return SosAlert(
                alertId = alertId,
                senderDeviceId = senderDeviceId,
                senderName = json.optString("senderName", senderDeviceId),
                channelId = json.optString("channelId", "general"),
                channelName = json.optString("channelName", ""),
                targetScope = SosTargetScope.fromString(json.optString("targetScope", "ALL")),
                category = EmergencyCategory.fromLabel(json.optString("category", "Other")),
                description = json.optString("description", ""),
                zone = json.optString("zone", ""),
                location = SosLocation.fromJson(json.optJSONObject("location")),
                status = SosStatus.fromString(json.optString("status", "ACTIVE")),
                createdAt = json.optLong("createdAt", json.optLong("timestamp", System.currentTimeMillis())),
                acknowledgements = acks,
                ackReadByDevice = ackReadMap,
                attachments = attachments,
                resolvedByDeviceId = json.optCleanString("resolvedByDeviceId"),
                resolvedByName = json.optCleanString("resolvedByName"),
                resolvedAt = resolvedAt,
                resolutionNote = json.optString("resolutionNote", ""),
                deliveryStatus = delivery
            )
        }
    }
}
