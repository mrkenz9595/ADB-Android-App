package com.example.domain.usecase

import com.example.domain.repository.DeviceRepository
import javax.inject.Inject

class PairDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository
) {
    suspend operator fun invoke(host: String, port: Int, pairingCode: String): Result<Unit> {
        return deviceRepository.pairWireless(host, port, pairingCode)
    }
}
