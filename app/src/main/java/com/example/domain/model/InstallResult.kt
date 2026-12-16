package com.example.domain.model

import android.net.Uri

/**
 * Metadata extracted safely via ContentResolver / SAF for a selected APK file.
 */
data class ApkFileInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val isValidApk: Boolean,
    val validationMessage: String
)

/**
 * Streamed progress state of APK transfer & remote installation over ADB.
 */
sealed interface InstallProgress {
    data object Idle : InstallProgress
    data object Validating : InstallProgress
    data class Preparing(val message: String) : InstallProgress
    data class Transferring(
        val bytesTransferred: Long,
        val totalBytes: Long
    ) : InstallProgress {
        val fraction: Float
            get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
        val percent: Int
            get() = (fraction * 100f).toInt()
    }
    data class Installing(val stageMessage: String) : InstallProgress
    data class Completed(val result: InstallResult) : InstallProgress
}

/**
 * Final outcome of an ADB APK installation operation.
 */
sealed interface InstallResult {
    data class Success(
        val fileName: String,
        val message: String
    ) : InstallResult

    data class Failure(
        val fileName: String,
        val error: AdbError,
        val rawOutput: String = ""
    ) : InstallResult
}
