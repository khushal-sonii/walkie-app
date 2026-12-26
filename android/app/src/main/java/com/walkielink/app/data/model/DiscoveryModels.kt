package com.walkielink.app.data.model

enum class DiscoveryStatus {
    IDLE,
    SEARCHING,
    SERVER_FOUND,
    NO_SERVER_FOUND
}

data class DiscoveredServer(
    val serverId: String,
    val serverName: String,
    val host: String,
    val port: Int,
    val protocolVersion: String,
    val discoveryMethod: String,
    val latencyMs: Long = 0L
) {
    val displayAddress: String
        get() = "$host:$port"

    val httpUrl: String
        get() = "http://$host:$port"
}
