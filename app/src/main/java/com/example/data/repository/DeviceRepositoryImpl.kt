package com.example.data.repository

import com.example.data.adb.AdbAuthentication
import com.example.data.adb.AdbCommandExecutor
import com.example.data.adb.AdbConnectionManager
import com.example.data.adb.AdbException
import com.example.data.adb.AdbWirelessPairing
import com.example.data.local.DataStoreManager
import com.example.domain.model.AdbError
import com.example.domain.model.ConnectionState
import com.example.domain.model.PairingState
import com.example.domain.model.SavedDevice
import com.example.domain.repository.DeviceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceRepositoryImpl @Inject constructor(
    private val connectionManager: AdbConnectionManager,
    private val commandExecutor: AdbCommandExecutor,
    private val wirelessPairing: AdbWirelessPairing,
    private val adbAuthentication: AdbAuthentication,
    private val dataStoreManager: DataStoreManager
) : DeviceRepository {

    override val connectionState: StateFlow<ConnectionState> = connectionManager.connectionState

    private val _pairingState = MutableStateFlow<PairingState>(PairingState.Idle)
    override val pairingState: StateFlow<PairingState> = _pairingState.asStateFlow()

    override val lastCommandStatus: StateFlow<String> = connectionManager.lastCommandStatus

    override val savedDevices: Flow<List<SavedDevice>> = dataStoreManager.savedDevicesFlow

    override suspend fun connect(host: String, port: Int): Result<Unit> {
        val cleanHost = host.trim()
        if (!commandExecutor.validateHost(cleanHost)) {
            return Result.failure(AdbException(AdbError.InvalidIp()))
        }
        if (!commandExecutor.validatePort(port)) {
            return Result.failure(AdbException(AdbError.InvalidPort()))
        }

        val result = connectionManager.connect(
            host = cleanHost,
            port = port,
            devicePropertyFetcher = {
                val base = (connectionManager.connectionState.value as? ConnectionState.Connected)?.device
                    ?: return@connect null
                commandExecutor.fetchDeviceProperties(base)
            }
        )

        return result.fold(
            onSuccess = { device ->
                dataStoreManager.recordSuccessfulConnection(
                    host = device.host,
                    port = device.port,
                    label = device.displayName
                )
                Result.success(Unit)
            },
            onFailure = { throwable ->
                Result.failure(throwable)
            }
        )
    }

    override suspend fun disconnect() {
        connectionManager.disconnect()
    }

    override suspend fun pairWireless(host: String, port: Int, pairingCode: String): Result<Unit> {
        val cleanHost = host.trim()
        val cleanCode = pairingCode.trim()
        if (!commandExecutor.validateHost(cleanHost)) {
            val err = AdbError.InvalidIp()
            _pairingState.value = PairingState.Failure(err)
            return Result.failure(AdbException(err))
        }
        if (!commandExecutor.validatePort(port)) {
            val err = AdbError.InvalidPort()
            _pairingState.value = PairingState.Failure(err)
            return Result.failure(AdbException(err))
        }
        if (!commandExecutor.validatePairingCode(cleanCode)) {
            val err = AdbError.InvalidPairingCode()
            _pairingState.value = PairingState.Failure(err)
            return Result.failure(AdbException(err))
        }

        _pairingState.value = PairingState.Pairing(cleanHost, port, "Đang kết nối cổng ghép đôi…")
        val result = wirelessPairing.pair(
            host = cleanHost,
            port = port,
            pairingCode = cleanCode,
            onStageUpdate = { stage ->
                _pairingState.value = PairingState.Pairing(cleanHost, port, stage)
            }
        )

        return result.fold(
            onSuccess = {
                _pairingState.value = PairingState.Success(
                    host = cleanHost,
                    port = port,
                    message = "Ghép đôi Wireless Debugging thành công! Bây giờ hãy nhập cổng kết nối chính trên thiết bị đích để kết nối ADB."
                )
                Result.success(Unit)
            },
            onFailure = { throwable ->
                val adbErr = mapThrowableToAdbError(throwable)
                _pairingState.value = PairingState.Failure(adbErr)
                Result.failure(throwable)
            }
        )
    }

    override fun resetPairingState() {
        _pairingState.value = PairingState.Idle
    }

    override suspend fun removeSavedDevice(host: String, port: Int) {
        dataStoreManager.removeSavedDevice(host, port)
    }

    override fun getRsaKeyFingerprint(): String = adbAuthentication.getPublicKeyFingerprint()

    override fun mapThrowableToAdbError(throwable: Throwable): AdbError {
        return connectionManager.mapExceptionToError(throwable, false)
    }
}
