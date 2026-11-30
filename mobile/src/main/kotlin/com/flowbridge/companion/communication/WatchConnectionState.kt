package com.flowbridge.companion.communication

/**
 * Live Wear OS node connectivity and package identity status observed on the phone companion.
 */
data class WatchConnectionState(
    val isConnected: Boolean = false,
    val connectedNodeCount: Int = 0,
    val connectedNodeNames: List<String> = emptyList(),
    val localApplicationId: String = "",
    val lastSyncAtMillis: Long? = null,
    val lastError: String? = null,
)
