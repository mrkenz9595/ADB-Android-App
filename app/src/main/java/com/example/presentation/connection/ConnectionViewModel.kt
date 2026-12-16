package com.example.presentation.connection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AdbError
import com.example.domain.model.ConnectionState
import com.example.domain.model.PairingState
import com.example.domain.model.SavedDevice
import com.example.domain.repository.DeviceRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.usecase.ConnectDeviceUseCase
import com.example.domain.usecase.DisconnectDeviceUseCase
import com.example.domain.usecase.PairDeviceUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConnectionUiState(
    val hostInput: String = "",
    val portInput: String = "5555",
    val pairHostInput: String = "",
    val pairPortInput: String = "",
    val pairCodeInput: String = "",
    val selectedTabIndex: Int = 0, // 0 = Connect, 1 = Wireless Pairing
    val inputError: String? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val pairingState: PairingState = PairingState.Idle,
    val savedDevices: List<SavedDevice> = emptyList()
)

@HiltViewModel
class ConnectionViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val settingsRepository: SettingsRepository,
    private val connectDeviceUseCase: ConnectDeviceUseCase,
    private val disconnectDeviceUseCase: DisconnectDeviceUseCase,
    private val pairDeviceUseCase: PairDeviceUseCase
) : ViewModel() {

    private val formState = MutableStateFlow(ConnectionFormState())
    private var connectJob: Job? = null
    private var pairJob: Job? = null

    val uiState: StateFlow<ConnectionUiState> = combine(
        formState,
        deviceRepository.connectionState,
        deviceRepository.pairingState,
        deviceRepository.savedDevices
    ) { form, conn, pairing, saved ->
        ConnectionUiState(
            hostInput = form.host,
            portInput = form.port,
            pairHostInput = form.pairHost,
            pairPortInput = form.pairPort,
            pairCodeInput = form.pairCode,
            selectedTabIndex = form.tabIndex,
            inputError = form.inputError,
            connectionState = conn,
            pairingState = pairing,
            savedDevices = saved
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ConnectionUiState()
    )

    init {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            if (settings.lastHost.isNotBlank()) {
                formState.value = formState.value.copy(
                    host = settings.lastHost,
                    port = settings.lastPort.toString(),
                    pairHost = settings.lastHost
                )
            }
        }
    }

    fun selectTab(index: Int) {
        formState.value = formState.value.copy(tabIndex = index, inputError = null)
    }

    fun onHostChange(value: String) {
        formState.value = formState.value.copy(
            host = value.trim(),
            pairHost = if (formState.value.pairHost.isBlank()) value.trim() else formState.value.pairHost,
            inputError = null
        )
    }

    fun onPortChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(5)
        formState.value = formState.value.copy(port = digits, inputError = null)
    }

    fun onPairHostChange(value: String) {
        formState.value = formState.value.copy(pairHost = value.trim(), inputError = null)
    }

    fun onPairPortChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(5)
        formState.value = formState.value.copy(pairPort = digits, inputError = null)
    }

    fun onPairCodeChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(6)
        formState.value = formState.value.copy(pairCode = digits, inputError = null)
    }

    fun selectSavedDevice(device: SavedDevice, connectImmediately: Boolean = false) {
        formState.value = formState.value.copy(
            host = device.host,
            port = device.port.toString(),
            pairHost = device.host,
            tabIndex = 0,
            inputError = null
        )
        if (connectImmediately) {
            connect()
        }
    }

    fun removeSavedDevice(device: SavedDevice) {
        viewModelScope.launch {
            deviceRepository.removeSavedDevice(device.host, device.port)
        }
    }

    fun connect() {
        val host = formState.value.host.trim()
        val port = formState.value.port.toIntOrNull()
        if (host.isBlank()) {
            formState.value = formState.value.copy(inputError = AdbError.InvalidIp().userMessage)
            return
        }
        if (port == null || port !in 1..65535) {
            formState.value = formState.value.copy(inputError = AdbError.InvalidPort().userMessage)
            return
        }

        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            val result = connectDeviceUseCase(host, port)
            result.onFailure { throwable ->
                val err = deviceRepository.mapThrowableToAdbError(throwable)
                formState.value = formState.value.copy(inputError = err.userMessage)
            }
        }
    }

    fun cancelConnecting() {
        connectJob?.cancel()
        connectJob = null
        viewModelScope.launch {
            disconnectDeviceUseCase()
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        viewModelScope.launch {
            disconnectDeviceUseCase()
        }
    }

    fun pairWireless() {
        val host = formState.value.pairHost.trim().ifBlank { formState.value.host.trim() }
        val port = formState.value.pairPort.toIntOrNull()
        val code = formState.value.pairCode.trim()

        if (host.isBlank()) {
            formState.value = formState.value.copy(inputError = AdbError.InvalidIp().userMessage)
            return
        }
        if (port == null || port !in 1..65535) {
            formState.value = formState.value.copy(inputError = AdbError.InvalidPort().userMessage)
            return
        }
        if (code.length != 6) {
            formState.value = formState.value.copy(inputError = AdbError.InvalidPairingCode().userMessage)
            return
        }

        pairJob?.cancel()
        pairJob = viewModelScope.launch {
            val res = pairDeviceUseCase(host, port, code)
            if (res.isSuccess) {
                // Pre-fill main connection host after successful pairing
                formState.value = formState.value.copy(host = host, pairCode = "")
            }
        }
    }

    fun resetPairingState() {
        deviceRepository.resetPairingState()
    }

    private data class ConnectionFormState(
        val host: String = "",
        val port: String = "5555",
        val pairHost: String = "",
        val pairPort: String = "",
        val pairCode: String = "",
        val tabIndex: Int = 0,
        val inputError: String? = null
    )
}
