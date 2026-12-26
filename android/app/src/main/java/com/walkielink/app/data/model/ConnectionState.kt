package com.walkielink.app.data.model

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val serverUrl: String) : ConnectionState
    data class Connected(val serverUrl: String, val connectedDevices: Int) : ConnectionState
    data class Reconnecting(val serverUrl: String, val attempt: Int = 0) : ConnectionState
    data class Error(val message: String, val serverUrl: String) : ConnectionState
}
