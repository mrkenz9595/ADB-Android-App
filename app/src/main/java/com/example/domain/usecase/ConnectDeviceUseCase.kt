package com.example.domain.usecase

import com.example.domain.repository.AppRepository
import com.example.domain.repository.DeviceRepository
import javax.inject.Inject

class ConnectDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val appRepository: AppRepository
) {
    suspend operator fun invoke(host: String, port: Int): Result<Unit> {
        appRepository.clearCachedApps()
        return deviceRepository.connect(host, port)
    }
}
