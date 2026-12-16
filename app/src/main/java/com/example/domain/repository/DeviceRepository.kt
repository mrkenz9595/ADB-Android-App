package com.example.domain.repository

import com.example.domain.model.AdbError
import com.example.domain.model.ConnectionState
import com.example.domain.model.PairingState
import com.example.domain.model.SavedDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    val connectionState: StateFlow<ConnectionState>
    val pairingState: StateFlow<PairingState>
    val lastCommandStatus: StateFlow<String>
    val savedDevices: Flow<List<SavedDevice>>

    suspend fun connect(host: String, port: Int): Result<Unit>
    suspend fun disconnect()
    suspend fun pairWireless(host: String, port: Int, pairingCode: String): Result<Unit>
    fun resetPairingState()
    suspend fun removeSavedDevice(host: String, port: Int)
    fun getRsaKeyFingerprint(): String
    fun mapThrowableToAdbError(throwable: Throwable): AdbError
}
