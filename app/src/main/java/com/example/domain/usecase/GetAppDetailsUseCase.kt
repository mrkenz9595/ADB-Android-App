package com.example.domain.usecase

import com.example.domain.model.AppInfo
import com.example.domain.repository.AppRepository
import javax.inject.Inject

class GetAppDetailsUseCase @Inject constructor(
    private val appRepository: AppRepository
) {
    suspend operator fun invoke(packageName: String): Result<AppInfo> {
        return appRepository.getAppDetails(packageName)
    }
}
