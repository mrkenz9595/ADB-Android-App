package com.example.domain.usecase

import com.example.domain.model.AppInfo
import com.example.domain.repository.AppRepository
import javax.inject.Inject

class GetInstalledAppsUseCase @Inject constructor(
    private val appRepository: AppRepository
) {
    suspend operator fun invoke(forceRefresh: Boolean = false): Result<List<AppInfo>> {
        return appRepository.getInstalledApps(forceRefresh)
    }
}
