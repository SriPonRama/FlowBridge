package com.flowbridge.companion.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowbridge.companion.communication.WatchConnectionState
import com.flowbridge.companion.data.models.CompanionUiState
import com.flowbridge.companion.data.models.PhaseAIntegrationPlaceholders
import com.flowbridge.companion.data.repository.FlowBridgeServiceLocator
import com.flowbridge.companion.network.HealthCheckResult
import com.flowbridge.companion.network.SpeechBackendConfig
import com.flowbridge.companion.orchestration.OrchestratedSessionSnapshot
import com.flowbridge.companion.permissions.NotificationPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BackendUiStatus(
    val config: SpeechBackendConfig = SpeechBackendConfig(),
    val healthSummary: String? = null,
    val healthOk: Boolean? = null,
    val urlError: String? = null,
)

/**
 * Coordinates reactive UI state for the FlowBridge Companion dashboard and settings screens.
 */
class CompanionViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val repository = FlowBridgeServiceLocator.notificationRepository
    private val wearDataLayerManager = FlowBridgeServiceLocator.getWearDataLayerManager(application)
    private val backendConfigStore = FlowBridgeServiceLocator.getSpeechBackendConfigStore(application)
    private val backendGateway = FlowBridgeServiceLocator.getSpeechBackendGateway(application)
    private val sessionOrchestrator = FlowBridgeServiceLocator.getSessionOrchestrator(application)

    private val hasNotificationAccess = MutableStateFlow(false)
    private val backendHealthSummary = MutableStateFlow<String?>(null)
    private val backendHealthOk = MutableStateFlow<Boolean?>(null)
    private val backendUrlError = MutableStateFlow<String?>(null)

    private val backendStatusFlow = combine(
        backendConfigStore.config,
        backendHealthSummary,
        backendHealthOk,
        backendUrlError,
    ) { config, summary, ok, urlError ->
        BackendUiStatus(
            config = config,
            healthSummary = summary,
            healthOk = ok,
            urlError = urlError,
        )
    }

    val uiState: StateFlow<CompanionUiState> = combine(
        listOf(
            hasNotificationAccess,
            repository.isListenerConnected,
            wearDataLayerManager.watchConnectionState,
            backendStatusFlow,
            repository.notifications,
            repository.replySessions,
            sessionOrchestrator.sessionSnapshots,
        ),
    ) { values ->
        val permissionGranted = values[0] as Boolean
        val listenerConnected = values[1] as Boolean
        val watchState = values[2] as WatchConnectionState
        val backend = values[3] as BackendUiStatus
        @Suppress("UNCHECKED_CAST")
        val notifications = values[4] as List<com.flowbridge.companion.data.models.WhatsAppNotificationRecord>
        @Suppress("UNCHECKED_CAST")
        val sessions = values[5] as List<com.flowbridge.shared.session.ReplySession>
        @Suppress("UNCHECKED_CAST")
        val snapshots = values[6] as Map<String, OrchestratedSessionSnapshot>

        val orderedSnapshots = sessions.mapNotNull { snapshots[it.replySessionId] }

        CompanionUiState(
            hasNotificationAccess = permissionGranted,
            isListenerConnected = listenerConnected,
            watchConnection = watchState,
            backendConfig = backend.config,
            backendHealthStatus = backend.healthSummary,
            backendHealthOk = backend.healthOk,
            backendUrlError = backend.urlError,
            recentNotifications = notifications,
            activeReplySessions = sessions,
            orchestratedSessions = orderedSnapshots,
            integrationPlaceholders = PhaseAIntegrationPlaceholders.statusList,
            lastUpdatedMillis = repository.lastUpdatedMillis.value,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CompanionUiState(
            watchConnection = WatchConnectionState(localApplicationId = application.packageName),
            backendConfig = backendConfigStore.config.value,
        ),
    )

    fun refreshStatus(context: Context) {
        hasNotificationAccess.value = NotificationPermissionHelper.isNotificationAccessEnabled(context)
        viewModelScope.launch {
            wearDataLayerManager.refreshConnectionState()
        }
    }

    fun syncWatchNow() {
        viewModelScope.launch {
            wearDataLayerManager.syncNotificationsToWatch()
        }
    }

    fun updateBackendBaseUrl(rawUrl: String) {
        backendConfigStore.updateBaseUrl(rawUrl)
            .onSuccess {
                backendUrlError.value = null
                backendHealthSummary.value = "Saved URL: ${it.baseUrl}"
                backendHealthOk.value = null
            }
            .onFailure { error ->
                backendUrlError.value = error.message ?: "Invalid backend URL."
            }
    }

    fun testBackendHealth() {
        val config = backendConfigStore.config.value
        backendHealthSummary.value = "Checking ${config.baseUrl}health ..."
        backendHealthOk.value = null

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                backendGateway.checkHealth(config)
            }
            when (result) {
                is HealthCheckResult.Reachable -> {
                    val sttReady = result.health.speechToText.configured
                    val ttsReady = result.health.textToSpeech.configured
                    val authReady = result.health.auth?.configured == true
                    backendHealthOk.value = sttReady && ttsReady && authReady
                    val speechPart = if (sttReady && ttsReady) "Speech configured" else "Speech NOT configured"
                    val authPart = if (authReady) "Auth configured" else "Auth NOT configured"
                    backendHealthSummary.value = "Reachable (${result.health.apiVersion}) • $authPart • $speechPart"
                }

                is HealthCheckResult.Unavailable -> {
                    backendHealthOk.value = false
                    backendHealthSummary.value = result.message
                }
            }
        }
    }

    fun openNotificationAccessSettings(context: Context) {
        NotificationPermissionHelper.openNotificationAccessSettings(context)
    }
}
