package com.example.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.domain.repository.DeviceRepository
import com.example.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val rsaFingerprint: String = "",
    val appVersion: String = BuildConfig.VERSION_NAME,
    val showClearConfirmDialog: Boolean = false,
    val statusBanner: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val deviceRepository: DeviceRepository
) : ViewModel() {

    private val dialogVisible = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val fingerprint: String by lazy { deviceRepository.getRsaKeyFingerprint() }

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        dialogVisible,
        statusMessage
    ) { settings, showDialog, msg ->
        SettingsUiState(
            settings = settings,
            rsaFingerprint = fingerprint,
            appVersion = BuildConfig.VERSION_NAME,
            showClearConfirmDialog = showDialog,
            statusBanner = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(rsaFingerprint = fingerprint)
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoReconnect(enabled)
        }
    }

    fun setSaveConnectionHistory(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSaveConnectionHistory(enabled)
        }
    }

    fun openClearDataDialog() {
        dialogVisible.value = true
    }

    fun dismissClearDataDialog() {
        dialogVisible.value = false
    }

    fun confirmClearConnectionData() {
        viewModelScope.launch {
            settingsRepository.clearConnectionData()
            dialogVisible.value = false
            statusMessage.value = "Đã xóa toàn bộ lịch sử thiết bị và dữ liệu kết nối đã lưu."
        }
    }
}
