package com.example.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AppType
import com.example.domain.model.ConnectionState
import com.example.domain.repository.DeviceRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.usecase.ConnectDeviceUseCase
import com.example.domain.usecase.DisconnectDeviceUseCase
import com.example.domain.usecase.GetInstalledAppsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val lastCommandStatus: String = "Sẵn sàng kết nối",
    val totalAppsCount: Int? = null,
    val userAppsCount: Int? = null,
    val systemAppsCount: Int? = null,
    val isLoadingAppCounts: Boolean = false
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val settingsRepository: SettingsRepository,
    private val connectDeviceUseCase: ConnectDeviceUseCase,
    private val disconnectDeviceUseCase: DisconnectDeviceUseCase,
    private val getInstalledAppsUseCase: GetInstalledAppsUseCase
) : ViewModel() {

    private val appCountsFlow = MutableStateFlow<Triple<Int?, Int?, Int?>>(Triple(null, null, null))
    private val loadingCountsFlow = MutableStateFlow(false)
    private var autoReconnectAttempted = false

    val uiState: StateFlow<DashboardUiState> = combine(
        deviceRepository.connectionState,
        deviceRepository.lastCommandStatus,
        appCountsFlow,
        loadingCountsFlow
    ) { connState, cmdStatus, counts, loading ->
        DashboardUiState(
            connectionState = connState,
            lastCommandStatus = cmdStatus,
            totalAppsCount = counts.first,
            userAppsCount = counts.second,
            systemAppsCount = counts.third,
            isLoadingAppCounts = loading
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DashboardUiState()
    )

    init {
        observeConnectionForAppStats()
        attemptAutoReconnectIfEnabled()
    }

    private fun observeConnectionForAppStats() {
        viewModelScope.launch {
            deviceRepository.connectionState.collect { state ->
                if (state is ConnectionState.Connected) {
                    refreshAppCounts(forceRefresh = false)
                } else {
                    appCountsFlow.value = Triple(null, null, null)
                    loadingCountsFlow.value = false
                }
            }
        }
    }

    private fun attemptAutoReconnectIfEnabled() {
        if (autoReconnectAttempted) return
        autoReconnectAttempted = true
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            if (settings.autoReconnect &&
                settings.lastHost.isNotBlank() &&
                deviceRepository.connectionState.value is ConnectionState.Disconnected
            ) {
                connectDeviceUseCase(settings.lastHost, settings.lastPort)
            }
        }
    }

    fun refreshAppCounts(forceRefresh: Boolean = true) {
        if (deviceRepository.connectionState.value !is ConnectionState.Connected) return
        viewModelScope.launch {
            loadingCountsFlow.value = true
            getInstalledAppsUseCase(forceRefresh = forceRefresh).onSuccess { apps ->
                val userCount = apps.count { it.appType == AppType.USER }
                val sysCount = apps.count { it.appType == AppType.SYSTEM }
                appCountsFlow.value = Triple(apps.size, userCount, sysCount)
            }
            loadingCountsFlow.value = false
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            disconnectDeviceUseCase()
        }
    }
}
