package com.example.data.adb

import com.example.domain.model.AdbError
import com.example.domain.model.AppInfo
import com.example.domain.model.AppType
import com.example.domain.model.Device
import com.example.domain.model.InstallProgress
import com.example.domain.model.InstallResult
import com.example.domain.model.UninstallResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes strictly validated, allowlisted ADB operations (device info, package listing,
 * dumpsys metadata, uninstall, and streaming APK installation) over AdbConnectionManager.
 *
 * Security:
 * - Never accepts or executes arbitrary user-provided shell commands.
 * - Strictly validates IPv4 addresses, ports, pairing codes, and Android package names.
 * - Verifies active ADB connection before every operation.
 */
@Singleton
class AdbCommandExecutor @Inject constructor(
    private val connectionManager: AdbConnectionManager
) {
    fun validateHost(host: String): Boolean {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return false
        if (IPV4_REGEX.matches(trimmed)) {
            return trimmed.split('.').all { octet ->
                val n = octet.toIntOrNull()
                n != null && n in 0..255
            }
        }
        return LOCAL_HOSTNAME_REGEX.matches(trimmed)
    }

    fun validatePort(port: Int?): Boolean = port != null && port in 1..65535

    fun validatePairingCode(code: String): Boolean = PAIRING_CODE_REGEX.matches(code.trim())

    fun validatePackageName(packageName: String): Boolean = PACKAGE_NAME_REGEX.matches(packageName)

    private suspend fun runShellCommand(command: String, timeoutMs: Long = DEFAULT_CMD_TIMEOUT_MS): String =
        withContext(Dispatchers.IO) {
            if (!connectionManager.isConnected()) {
                throw AdbException(AdbError.Disconnected())
            }
            val stream = connectionManager.openStream("shell:$command", timeoutMs)
            try {
                withTimeout(timeoutMs) {
                    stream.readAllText()
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                throw AdbException(AdbError.ConnectionTimeout("Command timed out"), e)
            } finally {
                stream.close()
            }
        }

    /**
     * Retrieves hardware & OS build properties from the connected target device.
     */
    suspend fun fetchDeviceProperties(baseDevice: Device): Device {
        connectionManager.updateCommandStatus("Đang đọc thông tin thiết bị đích…")
        val raw = runShellCommand(
            "getprop ro.product.manufacturer && echo '---' && " +
                "getprop ro.product.model && echo '---' && " +
                "getprop ro.build.version.release && echo '---' && " +
                "getprop ro.build.version.sdk && echo '---' && " +
                "getprop ro.product.cpu.abi",
            timeoutMs = 8_000L
        )
        val parts = raw.split("---").map { it.trim() }
        val manufacturer = parts.getOrNull(0).orEmpty()
        val model = parts.getOrNull(1).orEmpty().ifBlank { baseDevice.model }
        val androidVer = parts.getOrNull(2).orEmpty()
        val sdkInt = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val abi = parts.getOrNull(4).orEmpty()

        return baseDevice.copy(
            manufacturer = manufacturer,
            model = model,
            androidVersion = androidVer,
            sdkInt = sdkInt,
            abi = abi
        )
    }

    /**
     * Lists all installed user (-3) and system (-s) packages with their APK paths over ADB.
     */
    suspend fun listInstalledPackages(): List<AppInfo> = withContext(Dispatchers.IO) {
        connectionManager.updateCommandStatus("Đang lấy danh sách ứng dụng đã cài…")
        val userRaw = runShellCommand("pm list packages -f -3", timeoutMs = 20_000L)
        val systemRaw = runShellCommand("pm list packages -f -s", timeoutMs = 20_000L)

        val appsByPackage = LinkedHashMap<String, AppInfo>()

        parsePmPackageLines(userRaw, AppType.USER).forEach { app ->
            appsByPackage[app.packageName] = app
        }
        parsePmPackageLines(systemRaw, AppType.SYSTEM).forEach { app ->
            if (!appsByPackage.containsKey(app.packageName)) {
                appsByPackage[app.packageName] = app
            }
        }

        // Fallback if both filtered queries returned empty (some restricted ROMs only allow `pm list packages -f`)
        if (appsByPackage.isEmpty()) {
            val allRaw = runShellCommand("pm list packages -f", timeoutMs = 20_000L)
            parsePmPackageLines(allRaw, AppType.USER).forEach { app ->
                val inferredType = if (
                    app.apkPath.startsWith("/system/") ||
                    app.apkPath.startsWith("/product/") ||
                    app.apkPath.startsWith("/vendor/") ||
                    app.apkPath.startsWith("/system_ext/") ||
                    app.apkPath.startsWith("/apex/")
                ) AppType.SYSTEM else AppType.USER
                appsByPackage[app.packageName] = app.copy(appType = inferredType)
            }
        }

        connectionManager.updateCommandStatus("Đã tải ${appsByPackage.size} ứng dụng")
        appsByPackage.values.sortedBy { it.appName.lowercase() }
    }

    internal fun parsePmPackageLines(output: String, appType: AppType): List<AppInfo> {
        val result = mutableListOf<AppInfo>()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (!line.startsWith("package:")) return@forEach
            val body = line.removePrefix("package:")
            val lastEq = body.lastIndexOf('=')
            val apkPath: String
            val pkg: String
            if (lastEq > 0) {
                apkPath = body.substring(0, lastEq).trim()
                pkg = body.substring(lastEq + 1).trim()
            } else {
                apkPath = ""
                pkg = body.trim()
            }
            if (pkg.isNotBlank() && validatePackageName(pkg)) {
                result.add(
                    AppInfo(
                        packageName = pkg,
                        appName = deriveReadableAppName(pkg, apkPath),
                        appType = appType,
                        apkPath = apkPath
                    )
                )
            }
        }
        return result
    }

    /**
     * Fetches comprehensive package metadata via `dumpsys package <pkg>` and APK size via `stat`.
     */
    suspend fun fetchPackageDetails(baseInfo: AppInfo): AppInfo = withContext(Dispatchers.IO) {
        if (!validatePackageName(baseInfo.packageName)) {
            throw AdbException(AdbError.Unknown("Tên package không hợp lệ."))
        }
        connectionManager.updateCommandStatus("Đang đọc chi tiết ${baseInfo.packageName}…")
        val dumpsys = runShellCommand("dumpsys package ${baseInfo.packageName}", timeoutMs = 15_000L)

        var versionName = ""
        var versionCode = 0L
        var targetSdk = 0
        var minSdk = 0
        var codePath = baseInfo.apkPath
        var installer = ""
        var firstInstall = ""
        var lastUpdate = ""
        var appType = baseInfo.appType

        dumpsys.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("versionName=") && versionName.isEmpty() ->
                    versionName = line.removePrefix("versionName=").trim()

                line.startsWith("versionCode=") && versionCode == 0L -> {
                    val tokens = line.split(' ')
                    tokens.forEach { token ->
                        when {
                            token.startsWith("versionCode=") ->
                                versionCode = token.removePrefix("versionCode=").toLongOrNull() ?: versionCode
                            token.startsWith("minSdk=") ->
                                minSdk = token.removePrefix("minSdk=").toIntOrNull() ?: minSdk
                            token.startsWith("targetSdk=") ->
                                targetSdk = token.removePrefix("targetSdk=").toIntOrNull() ?: targetSdk
                        }
                    }
                }

                line.startsWith("codePath=") && codePath.isBlank() ->
                    codePath = line.removePrefix("codePath=").trim()

                line.startsWith("installerPackageName=") ->
                    installer = line.removePrefix("installerPackageName=").trim()

                line.startsWith("firstInstallTime=") ->
                    firstInstall = line.removePrefix("firstInstallTime=").trim()

                line.startsWith("lastUpdateTime=") ->
                    lastUpdate = line.removePrefix("lastUpdateTime=").trim()

                line.contains("pkgFlags=[") -> {
                    if (line.contains("SYSTEM")) appType = AppType.SYSTEM
                }
            }
        }

        // Resolve exact APK path via `pm path` if missing
        var resolvedApkPath = baseInfo.apkPath
        if (resolvedApkPath.isBlank()) {
            val pathOut = runShellCommand("pm path ${baseInfo.packageName}", timeoutMs = 8_000L)
            resolvedApkPath = pathOut.lineSequence()
                .firstOrNull { it.trim().startsWith("package:") }
                ?.trim()
                ?.removePrefix("package:")
                .orEmpty()
        }

        // Query APK file size using stat (validate path characters to prevent injection)
        var apkSizeBytes = -1L
        if (resolvedApkPath.isNotBlank() && SAFE_PATH_REGEX.matches(resolvedApkPath)) {
            val sizeRaw = runCatching {
                runShellCommand("stat -c %s '$resolvedApkPath' 2>/dev/null || ls -l '$resolvedApkPath'", timeoutMs = 8_000L)
            }.getOrDefault("")
            apkSizeBytes = parseFileSizeBytes(sizeRaw)
        }

        val excerpt = dumpsys.lineSequence()
            .filter { it.isNotBlank() }
            .take(80)
            .joinToString("\n")

        connectionManager.updateCommandStatus("Đã tải thông tin ${baseInfo.packageName}")
        baseInfo.copy(
            appType = appType,
            apkPath = resolvedApkPath.ifBlank { codePath },
            versionName = versionName.ifBlank { "Không xác định" },
            versionCode = versionCode,
            apkSizeBytes = apkSizeBytes,
            targetSdk = targetSdk,
            minSdk = minSdk,
            installerPackage = installer.ifBlank { "Không rõ" },
            firstInstallTime = firstInstall,
            lastUpdateTime = lastUpdate,
            rawDumpsysExcerpt = excerpt,
            detailsLoaded = true
        )
    }

    /**
     * Uninstalls an application on the target device via ADB.
     * - User apps: `pm uninstall <package>`
     * - System apps: `pm uninstall --user 0 <package>` (respects standard ADB shell privileges)
     */
    suspend fun uninstallPackage(packageName: String, isSystemApp: Boolean): UninstallResult =
        withContext(Dispatchers.IO) {
            if (!validatePackageName(packageName)) {
                return@withContext UninstallResult.Failure(
                    packageName,
                    AdbError.UninstallFailed("Package name không hợp lệ.")
                )
            }
            if (!connectionManager.isConnected()) {
                return@withContext UninstallResult.Failure(packageName, AdbError.Disconnected())
            }

            try {
                connectionManager.updateCommandStatus("Đang gỡ cài đặt $packageName…")
                val cmd = if (isSystemApp) {
                    "pm uninstall --user 0 $packageName"
                } else {
                    "pm uninstall $packageName"
                }
                val output = runShellCommand(cmd, timeoutMs = 30_000L).trim()
                if (output.contains("Success", ignoreCase = true)) {
                    connectionManager.updateCommandStatus("Đã gỡ $packageName")
                    UninstallResult.Success(
                        packageName = packageName,
                        message = if (isSystemApp) {
                            "Đã gỡ ứng dụng hệ thống khỏi người dùng hiện tại (--user 0)."
                        } else {
                            "Đã gỡ cài đặt ứng dụng thành công."
                        }
                    )
                } else {
                    val error = parseUninstallError(output, isSystemApp)
                    connectionManager.updateCommandStatus("Gỡ thất bại: $packageName")
                    UninstallResult.Failure(packageName, error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val err = connectionManager.mapExceptionToError(e, false)
                UninstallResult.Failure(packageName, err)
            }
        }

    /**
     * Streams an APK directly from a ContentResolver InputStream onto the target device
     * and installs it without loading the entire APK into RAM.
     *
     * Strategy:
     * 1. Primary: Stream directly over `exec:cmd package install -r -S <sizeBytes>` (Android 7+/8+).
     * 2. Fallback: If `exec:cmd package install` is unsupported, stream via ADB `sync:` SEND protocol
     *    to `/data/local/tmp/adb_mgr_install.apk`, run `pm install -r`, and delete the temp file.
     */
    suspend fun installApkStream(
        openInputStream: () -> InputStream?,
        totalSizeBytes: Long,
        fileName: String,
        onProgress: suspend (InstallProgress) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        if (!connectionManager.isConnected()) {
            return@withContext InstallResult.Failure(fileName, AdbError.Disconnected())
        }
        if (totalSizeBytes <= 0L) {
            return@withContext InstallResult.Failure(fileName, AdbError.InvalidApk("File size is 0 bytes"))
        }

        // Attempt 1: Direct streaming install via `exec:cmd package install -r -S <size>`
        try {
            onProgress(InstallProgress.Preparing("Đang mở luồng cài đặt trực tiếp (PackageInstaller)…"))
            connectionManager.updateCommandStatus("Đang truyền APK ($fileName)…")

            val execOutput = runDirectStreamingInstall(openInputStream, totalSizeBytes, onProgress)
            if (execOutput.contains("Success", ignoreCase = true)) {
                connectionManager.updateCommandStatus("Cài đặt thành công: $fileName")
                return@withContext InstallResult.Success(
                    fileName = fileName,
                    message = "Ứng dụng đã được cài đặt thành công trên thiết bị đích."
                )
            }

            // If output indicates real PackageManager error (not unsupported exec command), report immediately
            if (execOutput.contains("Failure", ignoreCase = true) || execOutput.contains("INSTALL_", ignoreCase = true)) {
                val parsed = parseInstallError(execOutput)
                connectionManager.updateCommandStatus("Cài đặt thất bại: $fileName")
                return@withContext InstallResult.Failure(fileName, parsed, execOutput)
            }
        } catch (e: CancellationException) {
            connectionManager.updateCommandStatus("Đã hủy cài đặt APK")
            throw e
        } catch (_: Throwable) {
            // Fall through to ADB sync SEND + pm install fallback
        }

        // Attempt 2: Stream via ADB `sync:` protocol to /data/local/tmp/ then `pm install -r`
        val remoteTempPath = "/data/local/tmp/adb_mgr_${System.currentTimeMillis()}.apk"
        try {
            onProgress(InstallProgress.Preparing("Đang chuyển sang truyền file qua giao thức ADB Sync…"))
            connectionManager.updateCommandStatus("ADB Sync push $fileName…")
            pushFileViaAdbSync(openInputStream, totalSizeBytes, remoteTempPath, onProgress)

            onProgress(InstallProgress.Installing("Đang cài đặt gói APK trên thiết bị đích (pm install)…"))
            connectionManager.updateCommandStatus("Đang thực thi pm install…")
            val installOut = runShellCommand("pm install -r '$remoteTempPath'", timeoutMs = 120_000L).trim()

            return@withContext if (installOut.contains("Success", ignoreCase = true)) {
                connectionManager.updateCommandStatus("Cài đặt thành công: $fileName")
                InstallResult.Success(
                    fileName = fileName,
                    message = "Ứng dụng đã được cài đặt thành công trên thiết bị đích."
                )
            } else {
                val err = parseInstallError(installOut)
                connectionManager.updateCommandStatus("Cài đặt thất bại: $fileName")
                InstallResult.Failure(fileName, err, installOut)
            }
        } catch (e: CancellationException) {
            connectionManager.updateCommandStatus("Đã hủy cài đặt APK")
            throw e
        } catch (e: Throwable) {
            val err = connectionManager.mapExceptionToError(e, false)
            connectionManager.updateCommandStatus("Lỗi cài đặt APK")
            InstallResult.Failure(fileName, err, e.message.orEmpty())
        } finally {
            // Always clean up remote temp APK on target device
            runCatching {
                if (connectionManager.isConnected()) {
                    runShellCommand("rm -f '$remoteTempPath'", timeoutMs = 5_000L)
                }
            }
        }
    }

    private suspend fun runDirectStreamingInstall(
        openInputStream: () -> InputStream?,
        totalSizeBytes: Long,
        onProgress: suspend (InstallProgress) -> Unit
    ): String {
        val stream = connectionManager.openStream("exec:cmd package install -r -S $totalSizeBytes")
        try {
            val chunkLimit = minOf(32 * 1024, connectionManager.maxPayloadSize)
            val buffer = ByteArray(chunkLimit)
            var sentBytes = 0L

            val input = openInputStream() ?: throw IOException("Không thể mở luồng đọc file APK.")
            input.use { apkIn ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = apkIn.read(buffer)
                    if (read == -1) break
                    stream.write(buffer, 0, read, chunkLimit)
                    sentBytes += read
                    onProgress(InstallProgress.Transferring(sentBytes, totalSizeBytes))
                }
            }

            onProgress(InstallProgress.Installing("Đang xác minh chữ ký và cài đặt trên thiết bị đích…"))
            return withTimeout(120_000L) {
                stream.readAllText().trim()
            }
        } finally {
            stream.close()
        }
    }

    /**
     * Real ADB Sync Protocol (`sync:`):
     *   1. Send "SEND" + u32_le(path_mode.len) + "<remotePath>,0644"
     *   2. Repeatedly send "DATA" + u32_le(chunkLen) + chunkBytes (<= 64KB)
     *   3. Send "DONE" + u32_le(mtime_sec)
     *   4. Read 8-byte response: "OKAY" + 0 or "FAIL" + u32_le(msgLen) + msg
     */
    private suspend fun pushFileViaAdbSync(
        openInputStream: () -> InputStream?,
        totalSizeBytes: Long,
        remotePath: String,
        onProgress: suspend (InstallProgress) -> Unit
    ) {
        val stream = connectionManager.openStream("sync:")
        try {
            val pathSpec = "$remotePath,33188".toByteArray(Charsets.UTF_8) // 0100644 regular file
            val sendHeader = ByteBuffer.allocate(8 + pathSpec.size).order(ByteOrder.LITTLE_ENDIAN)
                .put("SEND".toByteArray(Charsets.US_ASCII))
                .putInt(pathSpec.size)
                .put(pathSpec)
                .array()
            stream.write(sendHeader, maxChunkSize = minOf(32 * 1024, connectionManager.maxPayloadSize))

            val chunkSize = minOf(32 * 1024, connectionManager.maxPayloadSize - 8)
            val readBuf = ByteArray(chunkSize)
            var sentBytes = 0L

            val input = openInputStream() ?: throw IOException("Không thể mở file APK.")
            input.use { apkIn ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = apkIn.read(readBuf)
                    if (read == -1) break
                    val frame = ByteBuffer.allocate(8 + read).order(ByteOrder.LITTLE_ENDIAN)
                        .put("DATA".toByteArray(Charsets.US_ASCII))
                        .putInt(read)
                        .put(readBuf, 0, read)
                        .array()
                    stream.write(frame, maxChunkSize = minOf(32 * 1024, connectionManager.maxPayloadSize))
                    sentBytes += read
                    onProgress(InstallProgress.Transferring(sentBytes, totalSizeBytes))
                }
            }

            val mtimeSeconds = (System.currentTimeMillis() / 1000L).toInt()
            val doneFrame = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .put("DONE".toByteArray(Charsets.US_ASCII))
                .putInt(mtimeSeconds)
                .array()
            stream.write(doneFrame)

            // Read sync response (OKAY or FAIL)
            val respBytes = ByteArrayOutputStream()
            withTimeout(15_000L) {
                while (respBytes.size() < 8) {
                    val chunk = stream.readChunk() ?: break
                    respBytes.write(chunk)
                }
            }
            val resp = respBytes.toByteArray()
            if (resp.size < 8) {
                throw IOException("ADB sync response incomplete")
            }
            val status = String(resp, 0, 4, Charsets.US_ASCII)
            if (status != "OKAY") {
                val failMsg = if (resp.size > 8) String(resp, 8, resp.size - 8, Charsets.UTF_8) else status
                throw IOException("ADB sync SEND failed: $failMsg")
            }
        } finally {
            stream.close()
        }
    }

    internal fun parseUninstallError(output: String, isSystemApp: Boolean): AdbError {
        return when {
            output.contains("DELETE_FAILED_DEVICE_POLICY_MANAGER", ignoreCase = true) ||
                output.contains("DELETE_FAILED_INTERNAL_ERROR", ignoreCase = true) ||
                output.contains("SecurityException", ignoreCase = true) ||
                output.contains("Permission denied", ignoreCase = true) ||
                (isSystemApp && output.contains("Failure", ignoreCase = true)) ->
                AdbError.UninstallPermissionDenied(output)

            output.contains("not installed", ignoreCase = true) ->
                AdbError.UninstallFailed("Ứng dụng không còn tồn tại hoặc đã bị gỡ cho người dùng hiện tại.", output)

            else ->
                AdbError.UninstallFailed(
                    "Gỡ cài đặt thất bại: ${output.ifBlank { "Không nhận được phản hồi từ thiết bị đích" }}",
                    output
                )
        }
    }

    internal fun parseInstallError(output: String): AdbError {
        return when {
            output.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE", ignoreCase = true) ->
                AdbError.InsufficientStorage(output)

            output.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", ignoreCase = true) ||
                output.contains("INSTALL_PARSE_FAILED_NO_CERTIFICATES", ignoreCase = true) ||
                output.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_VERSION_DOWNGRADE", ignoreCase = true) ->
                AdbError.SignatureMismatch(output)

            output.contains("INSTALL_FAILED_OLDER_SDK", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_NEWER_SDK", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_NO_MATCHING_ABIS", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_CPU_ABI_INCOMPATIBLE", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_MISSING_FEATURE", ignoreCase = true) ->
                AdbError.IncompatibleApk(output)

            output.contains("INSTALL_PARSE_FAILED", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_INVALID_APK", ignoreCase = true) ->
                AdbError.InvalidApk(output)

            else ->
                AdbError.InstallFailed(
                    "Cài đặt APK thất bại: ${output.ifBlank { "Thiết bị từ chối gói cài đặt" }}",
                    output
                )
        }
    }

    private fun parseFileSizeBytes(raw: String): Long {
        val trimmed = raw.trim()
        trimmed.lineSequence().firstOrNull()?.trim()?.toLongOrNull()?.let { return it }
        // Fallback for `ls -l` output: -rw-r--r-- 1 system system 12345678 ...
        val parts = trimmed.split(Regex("\\s+"))
        return parts.getOrNull(4)?.toLongOrNull() ?: -1L
    }

    private fun deriveReadableAppName(packageName: String, apkPath: String): String {
        // Check if APK folder has a meaningful capitalized app name (e.g., /system/app/Calculator/Calculator.apk)
        val pathSegments = apkPath.split('/')
        val parentDir = pathSegments.getOrNull(pathSegments.size - 2).orEmpty()
        if (parentDir.isNotBlank() &&
            !parentDir.startsWith("~~") &&
            !parentDir.contains(packageName) &&
            parentDir != "app" &&
            parentDir != "priv-app" &&
            parentDir != "base"
        ) {
            return parentDir.replace('_', ' ')
        }

        // Otherwise prettify the trailing segment of the package name
        val lastSeg = packageName.substringAfterLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
        return lastSeg.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> ch.uppercaseChar() }
            }
            .ifBlank { packageName }
    }

    companion object {
        private const val DEFAULT_CMD_TIMEOUT_MS = 15_000L
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val LOCAL_HOSTNAME_REGEX = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\\.[a-zA-Z0-9-]+)*$")
        private val PAIRING_CODE_REGEX = Regex("^\\d{6}$")
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
        private val SAFE_PATH_REGEX = Regex("^/[a-zA-Z0-9._/~=-]+$")
    }
}
