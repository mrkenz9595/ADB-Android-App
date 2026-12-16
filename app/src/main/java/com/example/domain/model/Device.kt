package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * Represents a connected or target Android device accessible over ADB TCP/IP or Wireless Debugging.
 */
data class Device(
    val host: String,
    val port: Int,
    val model: String = "",
    val manufacturer: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val abi: String = "",
    val isTlsConnection: Boolean = false,
    val connectedAtMillis: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = when {
            manufacturer.isNotBlank() && model.isNotBlank() -> {
                if (model.startsWith(manufacturer, ignoreCase = true)) model
                else "$manufacturer $model"
            }
            model.isNotBlank() -> model
            else -> "$host:$port"
        }

    val address: String get() = "$host:$port"
}

/**
 * Saved connection entry persisted in DataStore.
 */
@Serializable
data class SavedDevice(
    val host: String,
    val port: Int,
    val label: String = "",
    val lastConnectedMillis: Long = 0L
)

/**
 * Real-time ADB connection lifecycle state.
 */
sealed interface ConnectionState {
    data object Disconnected : ConnectionState

    data class Connecting(
        val host: String,
        val port: Int,
        val statusMessage: String = "Đang thiết lập kết nối TCP…"
    ) : ConnectionState

    data class AwaitingAuthorization(
        val host: String,
        val port: Int
    ) : ConnectionState

    data class Connected(
        val device: Device
    ) : ConnectionState

    data class Error(
        val error: AdbError,
        val host: String? = null,
        val port: Int? = null
    ) : ConnectionState
}

/**
 * State for Android 11+ Wireless Debugging pairing flow.
 */
sealed interface PairingState {
    data object Idle : PairingState
    data class Pairing(val host: String, val port: Int, val stage: String) : PairingState
    data class Success(val host: String, val port: Int, val message: String) : PairingState
    data class Failure(val error: AdbError) : PairingState
}

/**
 * Typed domain errors covering all ADB network, auth, pairing, package, and APK scenarios.
 */
sealed class AdbError(val userMessage: String, val technicalDetail: String? = null) {
    class InvalidIp(detail: String? = null) :
        AdbError("Địa chỉ IP không hợp lệ. Vui lòng nhập IPv4 đúng định dạng (ví dụ: 192.168.1.100).", detail)

    class InvalidPort(detail: String? = null) :
        AdbError("Cổng kết nối không hợp lệ. Giá trị phải nằm trong khoảng 1 – 65535.", detail)

    class InvalidPairingCode(detail: String? = null) :
        AdbError("Mã ghép đôi phải gồm đúng 6 chữ số do thiết bị đích cung cấp.", detail)

    class DeviceNotFound(detail: String? = null) :
        AdbError("Không tìm thấy thiết bị tại địa chỉ này. Kiểm tra lại Wi-Fi/LAN và cổng Wireless Debugging.", detail)

    class ConnectionTimeout(detail: String? = null) :
        AdbError("Hết thời gian chờ kết nối (Timeout). Thiết bị đích không phản hồi.", detail)

    class AuthRejected(detail: String? = null) :
        AdbError("Thiết bị đích đã từ chối xác thực khóa RSA hoặc hết thời gian xác nhận.", detail)

    class NotPaired(detail: String? = null) :
        AdbError("Thiết bị chưa được ghép đôi Wireless Debugging hoặc cần ghép đôi lại bằng Pairing Code.", detail)

    class PairingFailed(message: String, detail: String? = null) :
        AdbError(message, detail)

    class Disconnected(detail: String? = null) :
        AdbError("Kết nối ADB đã bị ngắt. Vui lòng kết nối lại thiết bị.", detail)

    class AppListFailed(detail: String? = null) :
        AdbError("Không thể lấy danh sách ứng dụng từ thiết bị đích.", detail)

    class UninstallPermissionDenied(detail: String? = null) :
        AdbError("Thiết bị đích từ chối quyền gỡ cài đặt ứng dụng này (ứng dụng hệ thống được bảo vệ hoặc Quản trị viên thiết bị).", detail)

    class UninstallFailed(message: String, detail: String? = null) :
        AdbError(message, detail)

    class InvalidApk(detail: String? = null) :
        AdbError("Tệp APK không hợp lệ hoặc bị hỏng (không tìm thấy cấu trúc APK/AndroidManifest).", detail)

    class IncompatibleApk(detail: String? = null) :
        AdbError("APK không tương thích với phiên bản Android hoặc kiến trúc CPU của thiết bị đích.", detail)

    class SignatureMismatch(detail: String? = null) :
        AdbError("Lỗi chữ ký APK không khớp với ứng dụng đã cài đặt trước đó. Hãy gỡ phiên bản cũ trước khi cài.", detail)

    class InsufficientStorage(detail: String? = null) :
        AdbError("Thiết bị đích không đủ dung lượng bộ nhớ trống để cài đặt APK.", detail)

    class InstallFailed(message: String, detail: String? = null) :
        AdbError(message, detail)

    class Cancelled(detail: String? = null) :
        AdbError("Tác vụ đã bị hủy bởi người dùng.", detail)

    class Unknown(message: String, detail: String? = null) :
        AdbError(message, detail)
}
