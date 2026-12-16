package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.adb.AdbCommandExecutor
import com.example.data.adb.AdbConnectionManager
import com.example.data.adb.AdbException
import com.example.domain.model.AdbError
import com.example.domain.model.ApkFileInfo
import com.example.domain.model.AppInfo
import com.example.domain.model.AppType
import com.example.domain.model.InstallProgress
import com.example.domain.model.InstallResult
import com.example.domain.model.UninstallResult
import com.example.domain.repository.AppRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val commandExecutor: AdbCommandExecutor,
    private val connectionManager: AdbConnectionManager
) : AppRepository {

    private val appCache = ConcurrentHashMap<String, AppInfo>()

    override suspend fun getInstalledApps(forceRefresh: Boolean): Result<List<AppInfo>> {
        if (!connectionManager.isConnected()) {
            return Result.failure(AdbException(AdbError.Disconnected()))
        }
        if (!forceRefresh && appCache.isNotEmpty()) {
            return Result.success(appCache.values.sortedBy { it.appName.lowercase() })
        }
        return try {
            val fetched = commandExecutor.listInstalledPackages()
            val merged = fetched.map { fresh ->
                val prev = appCache[fresh.packageName]
                if (prev != null && prev.detailsLoaded && prev.apkPath == fresh.apkPath) {
                    prev
                } else {
                    fresh
                }
            }
            appCache.clear()
            merged.forEach { appCache[it.packageName] = it }
            Result.success(merged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val err = if (e is AdbException) e.adbError else AdbError.AppListFailed(e.message)
            Result.failure(AdbException(err, e))
        }
    }

    override suspend fun getAppDetails(packageName: String): Result<AppInfo> {
        if (!connectionManager.isConnected()) {
            return Result.failure(AdbException(AdbError.Disconnected()))
        }
        val base = appCache[packageName] ?: AppInfo(
            packageName = packageName,
            appName = packageName.substringAfterLast('.').replaceFirstChar { it.uppercaseChar() },
            appType = AppType.USER
        )
        return try {
            val detailed = commandExecutor.fetchPackageDetails(base)
            appCache[packageName] = detailed
            Result.success(detailed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    override suspend fun uninstallApp(packageName: String, isSystemApp: Boolean): UninstallResult {
        val result = commandExecutor.uninstallPackage(packageName, isSystemApp)
        if (result is UninstallResult.Success) {
            appCache.remove(packageName)
        }
        return result
    }

    /**
     * Validates an APK selected via Storage Access Framework (ACTION_OPEN_DOCUMENT)
     * by checking its ContentResolver metadata, ZIP magic header (PK\x03\x04),
     * and verifying the presence of AndroidManifest.xml without loading the APK into RAM.
     */
    override suspend fun inspectApkUri(uri: Uri): Result<ApkFileInfo> = withContext(Dispatchers.IO) {
        try {
            var displayName = "package.apk"
            var sizeBytes = -1L

            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx) ?: displayName
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (sizeBytes <= 0L) {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }

            // Stream-inspect header & entries (does NOT buffer entire APK into memory)
            var hasZipMagic = false
            var hasAndroidManifest = false

            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                val buffered = BufferedInputStream(rawStream, 8192)
                buffered.mark(4)
                val magic = ByteArray(4)
                val read = buffered.read(magic)
                hasZipMagic = read == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
                buffered.reset()

                if (hasZipMagic) {
                    ZipInputStream(buffered).use { zis ->
                        var entry = zis.nextEntry
                        var inspected = 0
                        while (entry != null && inspected < 256) {
                            if (entry.name == "AndroidManifest.xml") {
                                hasAndroidManifest = true
                                break
                            }
                            inspected++
                            entry = zis.nextEntry
                        }
                    }
                }
            } ?: return@withContext Result.failure(
                AdbException(AdbError.InvalidApk("Không thể đọc dữ liệu từ URI đã chọn."))
            )

            val isValid = hasZipMagic && hasAndroidManifest && sizeBytes > 0L
            val validationMsg = when {
                sizeBytes <= 0L -> "Tệp trống hoặc không xác định được dung lượng."
                !hasZipMagic -> "Tệp không đúng định dạng kho lưu trữ APK (ZIP)."
                !hasAndroidManifest -> "Không tìm thấy AndroidManifest.xml bên trong tệp APK."
                else -> "Tệp APK hợp lệ (đã xác minh AndroidManifest.xml)."
            }

            Result.success(
                ApkFileInfo(
                    uri = uri,
                    displayName = displayName,
                    sizeBytes = sizeBytes,
                    isValidApk = isValid,
                    validationMessage = validationMsg
                )
            )
        } catch (e: Throwable) {
            Result.failure(AdbException(AdbError.InvalidApk(e.message), e))
        }
    }

    override fun installApk(apkInfo: ApkFileInfo): Flow<InstallProgress> = channelFlow {
        send(InstallProgress.Validating)
        if (!apkInfo.isValidApk || apkInfo.sizeBytes <= 0L) {
            send(
                InstallProgress.Completed(
                    InstallResult.Failure(
                        fileName = apkInfo.displayName,
                        error = AdbError.InvalidApk(apkInfo.validationMessage)
                    )
                )
            )
            return@channelFlow
        }

        val result = commandExecutor.installApkStream(
            openInputStream = { context.contentResolver.openInputStream(apkInfo.uri) },
            totalSizeBytes = apkInfo.sizeBytes,
            fileName = apkInfo.displayName,
            onProgress = { progress -> send(progress) }
        )

        if (result is InstallResult.Success) {
            // Invalidate app cache so App Manager refreshes newly installed package
            appCache.clear()
        }
        send(InstallProgress.Completed(result))
    }.flowOn(Dispatchers.IO)

    override fun clearCachedApps() {
        appCache.clear()
    }
}
