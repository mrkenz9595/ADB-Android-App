package com.example.presentation.install

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AdbError
import com.example.domain.model.ApkFileInfo
import com.example.domain.model.ConnectionState
import com.example.domain.model.InstallProgress
import com.example.domain.model.InstallResult
import com.example.domain.repository.DeviceRepository
import com.example.domain.usecase.InstallApkUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class InstallApkUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val selectedApk: ApkFileInfo? = null,
    val inspectError: AdbError? = null,
    val isInspecting: Boolean = false,
    val showConfirmDialog: Boolean = false,
    val progress: InstallProgress = InstallProgress.Idle
) {
    val isInstalling: Boolean
        get() = progress is InstallProgress.Validating ||
            progress is InstallProgress.Preparing ||
            progress is InstallProgress.Transferring ||
            progress is InstallProgress.Installing
}

@HiltViewModel
class InstallApkViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val installApkUseCase: InstallApkUseCase
) : ViewModel() {

    private val localState = MutableStateFlow(LocalInstallState())
    private var installJob: Job? = null

    val uiState: StateFlow<InstallApkUiState> = combine(
        deviceRepository.connectionState,
        localState
    ) { conn, local ->
        InstallApkUiState(
            connectionState = conn,
            selectedApk = local.selectedApk,
            inspectError = local.inspectError,
            isInspecting = local.isInspecting,
            showConfirmDialog = local.showConfirmDialog,
            progress = local.progress
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = InstallApkUiState()
    )

    fun onApkUriSelected(uri: Uri) {
        installJob?.cancel()
        viewModelScope.launch {
            localState.value = localState.value.copy(
                isInspecting = true,
                inspectError = null,
                progress = InstallProgress.Idle
            )
            installApkUseCase.inspect(uri).fold(
                onSuccess = { info ->
                    localState.value = localState.value.copy(
                        selectedApk = info,
                        inspectError = if (!info.isValidApk) AdbError.InvalidApk(info.validationMessage) else null,
                        isInspecting = false
                    )
                },
                onFailure = { throwable ->
                    localState.value = localState.value.copy(
                        selectedApk = null,
                        inspectError = deviceRepository.mapThrowableToAdbError(throwable),
                        isInspecting = false
                    )
                }
            )
        }
    }

    fun requestInstallConfirmation() {
        val apk = localState.value.selectedApk ?: return
        if (!apk.isValidApk) return
        localState.value = localState.value.copy(showConfirmDialog = true)
    }

    fun dismissInstallConfirmation() {
        localState.value = localState.value.copy(showConfirmDialog = false)
    }

    fun confirmAndStartInstall() {
        val apk = localState.value.selectedApk ?: return
        localState.value = localState.value.copy(
            showConfirmDialog = false,
            progress = InstallProgress.Validating
        )

        installJob?.cancel()
        installJob = viewModelScope.launch {
            try {
                installApkUseCase(apk).collect { step ->
                    localState.value = localState.value.copy(progress = step)
                }
            } catch (e: CancellationException) {
                localState.value = localState.value.copy(
                    progress = InstallProgress.Completed(
                        InstallResult.Failure(
                            fileName = apk.displayName,
                            error = AdbError.Cancelled()
                        )
                    )
                )
            }
        }
    }

    fun cancelInstall() {
        installJob?.cancel()
        installJob = null
    }

    private data class LocalInstallState(
        val selectedApk: ApkFileInfo? = null,
        val inspectError: AdbError? = null,
        val isInspecting: Boolean = false,
        val showConfirmDialog: Boolean = false,
        val progress: InstallProgress = InstallProgress.Idle
    )
}
