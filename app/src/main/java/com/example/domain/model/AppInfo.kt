package com.example.domain.model

enum class AppType {
    USER,
    SYSTEM
}

enum class AppFilter {
    ALL,
    USER,
    SYSTEM
}

enum class AppSortOrder {
    NAME_ASC,
    NAME_DESC,
    PACKAGE_ASC
}

/**
 * Represents an installed Android application retrieved from the target device over ADB.
 */
data class AppInfo(
    val packageName: String,
    val appName: String,
    val appType: AppType,
    val apkPath: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val apkSizeBytes: Long = -1L,
    val targetSdk: Int = 0,
    val minSdk: Int = 0,
    val installerPackage: String = "",
    val firstInstallTime: String = "",
    val lastUpdateTime: String = "",
    val rawDumpsysExcerpt: String = "",
    val detailsLoaded: Boolean = false
)

/**
 * Result of uninstalling an application on the target device via ADB.
 */
sealed interface UninstallResult {
    data class Success(
        val packageName: String,
        val message: String
    ) : UninstallResult

    data class Failure(
        val packageName: String,
        val error: AdbError
    ) : UninstallResult
}
