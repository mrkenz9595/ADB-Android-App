package com.example.domain.repository

import android.net.Uri
import com.example.domain.model.ApkFileInfo
import com.example.domain.model.AppInfo
import com.example.domain.model.InstallProgress
import com.example.domain.model.UninstallResult
import kotlinx.coroutines.flow.Flow

interface AppRepository {
    suspend fun getInstalledApps(forceRefresh: Boolean = false): Result<List<AppInfo>>
    suspend fun getAppDetails(packageName: String): Result<AppInfo>
    suspend fun uninstallApp(packageName: String, isSystemApp: Boolean): UninstallResult
    suspend fun inspectApkUri(uri: Uri): Result<ApkFileInfo>
    fun installApk(apkInfo: ApkFileInfo): Flow<InstallProgress>
    fun clearCachedApps()
}
