package com.example.presentation.appdetails

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AdbError
import com.example.domain.model.AppInfo
import com.example.domain.model.AppType
import com.example.domain.model.UninstallResult
import com.example.domain.repository.DeviceRepository
import com.example.domain.usecase.GetAppDetailsUseCase
import com.example.domain.usecase.UninstallAppUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppDetailsUiState(
    val packageName: String = "",
    val appInfo: AppInfo? = null,
    val isLoading: Boolean = true,
    val error: AdbError? = null,
    val showUninstallConfirmDialog: Boolean = false,
    val showRawPackageSheet: Boolean = false,
    val isUninstalling: Boolean = false,
    val uninstallResult: UninstallResult? = null
)

@HiltViewModel
class AppDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val deviceRepository: DeviceRepository,
    private val getAppDetailsUseCase: GetAppDetailsUseCase,
    private val uninstallAppUseCase: UninstallAppUseCase
) : ViewModel() {

    private val packageNameArg: String = savedStateHandle.get<String>("packageName").orEmpty()

    private val _uiState = MutableStateFlow(AppDetailsUiState(packageName = packageNameArg))
    val uiState: StateFlow<AppDetailsUiState> = _uiState.asStateFlow()

    init {
        if (packageNameArg.isNotBlank()) {
            loadDetails()
        }
    }

    fun loadDetails() {
        val pkg = _uiState.value.packageName
        if (pkg.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            getAppDetailsUseCase(pkg).fold(
                onSuccess = { details ->
                    _uiState.update { it.copy(appInfo = details, isLoading = false, error = null) }
                },
                onFailure = { throwable ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = deviceRepository.mapThrowableToAdbError(throwable)
                        )
                    }
                }
            )
        }
    }

    fun openUninstallConfirm() {
        _uiState.update { it.copy(showUninstallConfirmDialog = true, uninstallResult = null) }
    }

    fun dismissUninstallConfirm() {
        _uiState.update { it.copy(showUninstallConfirmDialog = false) }
    }

    fun openRawPackageInfo() {
        _uiState.update { it.copy(showRawPackageSheet = true) }
    }

    fun dismissRawPackageInfo() {
        _uiState.update { it.copy(showRawPackageSheet = false) }
    }

    /**
     * Executes ADB uninstall ONLY after explicit user confirmation from the dialog.
     */
    fun confirmUninstall() {
        val info = _uiState.value.appInfo ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showUninstallConfirmDialog = false,
                    isUninstalling = true,
                    uninstallResult = null
                )
            }
            val result = uninstallAppUseCase(
                packageName = info.packageName,
                isSystemApp = info.appType == AppType.SYSTEM
            )
            _uiState.update {
                it.copy(
                    isUninstalling = false,
                    uninstallResult = result
                )
            }
        }
    }
}
