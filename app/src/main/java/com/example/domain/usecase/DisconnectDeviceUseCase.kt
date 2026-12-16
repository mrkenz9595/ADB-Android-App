package com.example.domain.usecase

import com.example.domain.repository.AppRepository
import com.example.domain.repository.DeviceRepository
import javax.inject.Inject

class DisconnectDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val appRepository: AppRepository
) {
    suspend operator fun invoke() {
        deviceRepository.disconnect()
        appRepository.clearCachedApps()
    }
}
