package com.example.domain.usecase

import android.net.Uri
import com.example.domain.model.ApkFileInfo
import com.example.domain.model.InstallProgress
import com.example.domain.repository.AppRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class InstallApkUseCase @Inject constructor(
    private val appRepository: AppRepository
) {
    suspend fun inspect(uri: Uri): Result<ApkFileInfo> = appRepository.inspectApkUri(uri)

    operator fun invoke(apkInfo: ApkFileInfo): Flow<InstallProgress> = appRepository.installApk(apkInfo)
}
