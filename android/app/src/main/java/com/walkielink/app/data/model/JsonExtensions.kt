package com.walkielink.app.data.model

import org.json.JSONObject

/**
 * Safely reads a nullable JSON string field, guarding against Android org.json returning
 * the literal 4-character string `"null"` when a JSON property value is `null`.
 */
fun JSONObject.optCleanString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val trimmed = optString(key, "").trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
        return null
    }
    return trimmed
}
