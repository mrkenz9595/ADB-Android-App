package com.example.domain.usecase

import com.example.domain.model.UninstallResult
import com.example.domain.repository.AppRepository
import javax.inject.Inject

class UninstallAppUseCase @Inject constructor(
    private val appRepository: AppRepository
) {
    suspend operator fun invoke(packageName: String, isSystemApp: Boolean): UninstallResult {
        return appRepository.uninstallApp(packageName, isSystemApp)
    }
}
