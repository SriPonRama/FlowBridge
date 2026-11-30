package com.flowbridge.companion.data.models

import com.flowbridge.companion.communication.WatchConnectionState
import com.flowbridge.companion.network.SpeechBackendConfig
import com.flowbridge.companion.orchestration.OrchestratedSessionSnapshot
import com.flowbridge.shared.session.ReplySession

/**
 * Reactive UI state rendered by the FlowBridge Companion dashboard and settings screens.
 */
data class CompanionUiState(
    val hasNotificationAccess: Boolean = false,
    val isListenerConnected: Boolean = false,
    val watchConnection: WatchConnectionState = WatchConnectionState(),
    val backendConfig: SpeechBackendConfig = SpeechBackendConfig(),
    val backendHealthStatus: String? = null,
    val backendHealthOk: Boolean? = null,
    val backendUrlError: String? = null,
    val recentNotifications: List<WhatsAppNotificationRecord> = emptyList(),
    val activeReplySessions: List<ReplySession> = emptyList(),
    val orchestratedSessions: List<OrchestratedSessionSnapshot> = emptyList(),
    val integrationPlaceholders: List<IntegrationPlaceholderInfo> = PhaseAIntegrationPlaceholders.statusList,
    val lastUpdatedMillis: Long? = null,
)
