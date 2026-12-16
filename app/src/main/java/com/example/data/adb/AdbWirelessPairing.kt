package com.example.data.adb

import com.example.domain.model.AdbError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.conscrypt.Conscrypt
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLSocket

/**
 * Native Android 11+ Wireless Debugging pairing client (`adb pair <host>:<port>`).
 *
 * Protocol flow (AOSP `pairing_connection.cpp`):
 * 1. Connect TCP to pairing port and establish TLS 1.3 handshake with client X.509 cert.
 * 2. Export 64 bytes of TLS keying material with RFC 5705 label "adb-label\0".
 * 3. Derive SPAKE2 password = pairingCodeBytes + exportedKeyingMaterial.
 * 4. Exchange PairingPacketHeader (version=1, type=SPAKE2_MSG=0) messages over TLS.
 * 5. Derive AES-128-GCM key via HKDF-SHA256 from SPAKE2 shared secret.
 * 6. Exchange encrypted PeerInfo (8192 bytes) carrying our ADB RSA public key.
 */
@Singleton
class AdbWirelessPairing @Inject constructor(
    private val adbAuth: AdbAuthentication
) {
    suspend fun pair(
        host: String,
        port: Int,
        pairingCode: String,
        onStageUpdate: (String) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var rawSocket: Socket? = null
        var tlsSocket: SSLSocket? = null
        try {
            onStageUpdate("Đang mở kết nối TLS 1.3 tới $host:$port…")
            rawSocket = Socket().apply {
                tcpNoDelay = true
                soTimeout = PAIRING_TIMEOUT_MS
                connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            }

            val sslContext = adbAuth.createAdbTlsContext()
            tlsSocket = (sslContext.socketFactory.createSocket(rawSocket, host, port, true) as SSLSocket).apply {
                enabledProtocols = arrayOf("TLSv1.3")
                soTimeout = PAIRING_TIMEOUT_MS
                startHandshake()
            }

            onStageUpdate("Đang trích xuất khóa phiên TLS và khởi tạo SPAKE2…")
            val exportedKeyMaterial = Conscrypt.exportKeyingMaterial(
                tlsSocket,
                EXPORT_KEY_LABEL,
                null,
                EXPORT_KEY_LENGTH
            ) ?: return@withContext Result.failure(
                AdbException(
                    AdbError.PairingFailed("Không thể trích xuất TLS keying material (TLS 1.3) từ thiết bị đích.")
                )
            )

            val codeBytes = pairingCode.toByteArray(Charsets.UTF_8)
            val password = ByteArray(codeBytes.size + exportedKeyMaterial.size)
            System.arraycopy(codeBytes, 0, password, 0, codeBytes.size)
            System.arraycopy(exportedKeyMaterial, 0, password, codeBytes.size, exportedKeyMaterial.size)

            val input = DataInputStream(tlsSocket.inputStream)
            val output = DataOutputStream(tlsSocket.outputStream)

            // Step 4: SPAKE2 message exchange
            onStageUpdate("Đang xác thực mã ghép đôi SPAKE2…")
            val spake2 = Spake2AliceContext()
            val ourSpakeMsg = spake2.generateMessage(password)
            writePairingPacket(output, PACKET_TYPE_SPAKE2_MSG, ourSpakeMsg)

            val (peerType, peerSpakeMsg) = readPairingPacket(input)
            if (peerType != PACKET_TYPE_SPAKE2_MSG) {
                return@withContext Result.failure(
                    AdbException(AdbError.PairingFailed("Phản hồi SPAKE2 không hợp lệ từ thiết bị đích."))
                )
            }

            val sharedKey = spake2.processPeerMessage(peerSpakeMsg)
                ?: return@withContext Result.failure(
                    AdbException(AdbError.PairingFailed("Mã ghép đôi không chính xác hoặc phiên ghép đôi đã hết hạn."))
                )

            val aesKey = Spake2AliceContext.deriveAes128GcmKey(sharedKey)

            // Step 6: Encrypted PeerInfo exchange (8192 bytes)
            onStageUpdate("Đang trao đổi khóa công khai ADB RSA…")
            val ourPeerInfo = buildOurPeerInfo()
            val encryptedOurPeerInfo = Spake2AliceContext.encryptAesGcm(aesKey, 0L, ourPeerInfo)
            writePairingPacket(output, PACKET_TYPE_PEER_INFO, encryptedOurPeerInfo)

            val (peerInfoType, encryptedServerPeerInfo) = readPairingPacket(input)
            if (peerInfoType != PACKET_TYPE_PEER_INFO) {
                return@withContext Result.failure(
                    AdbException(AdbError.PairingFailed("Thiết bị đích từ chối bước trao đổi PeerInfo."))
                )
            }

            // Decrypting verifies GCM auth tag (proving both sides derived the exact same pairing key)
            runCatching {
                Spake2AliceContext.decryptAesGcm(aesKey, 0L, encryptedServerPeerInfo)
            }.onFailure {
                return@withContext Result.failure(
                    AdbException(AdbError.PairingFailed("Xác thực mã ghép đôi thất bại. Vui lòng kiểm tra lại mã 6 số trên thiết bị đích."))
                )
            }

            Result.success(Unit)
        } catch (e: SocketTimeoutException) {
            Result.failure(AdbException(AdbError.ConnectionTimeout(e.message)))
        } catch (e: IOException) {
            Result.failure(
                AdbException(
                    AdbError.PairingFailed(
                        "Không thể ghép đôi với $host:$port. Hãy đảm bảo hộp thoại 'Ghép đôi bằng mã' vẫn đang mở trên thiết bị đích.",
                        e.message
                    )
                )
            )
        } catch (e: Exception) {
            Result.failure(
                AdbException(
                    AdbError.PairingFailed("Lỗi ghép đôi Wireless Debugging: ${e.message ?: "Không xác định"}", e.message)
                )
            )
        } finally {
            runCatching { tlsSocket?.close() }
            runCatching { rawSocket?.close() }
        }
    }

    private fun buildOurPeerInfo(): ByteArray {
        val peerInfo = ByteArray(PEER_INFO_SIZE)
        peerInfo[0] = PEER_INFO_TYPE_ADB_RSA_PUB_KEY.toByte()
        val pubKeyPayload = adbAuth.getAdbPublicKeyPayload()
        val copyLen = minOf(pubKeyPayload.size, PEER_INFO_SIZE - 1)
        System.arraycopy(pubKeyPayload, 0, peerInfo, 1, copyLen)
        return peerInfo
    }

    private fun writePairingPacket(output: DataOutputStream, type: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(PAIRING_HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        header.put(PAIRING_VERSION.toByte())
        header.put(type.toByte())
        header.putInt(payload.size)
        output.write(header.array())
        output.write(payload)
        output.flush()
    }

    private fun readPairingPacket(input: DataInputStream): Pair<Int, ByteArray> {
        val headerBytes = ByteArray(PAIRING_HEADER_SIZE)
        input.readFully(headerBytes)
        val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.BIG_ENDIAN)
        val version = buf.get().toInt() and 0xFF
        val type = buf.get().toInt() and 0xFF
        val payloadSize = buf.int
        if (version != PAIRING_VERSION || payloadSize < 0 || payloadSize > MAX_PAIRING_PAYLOAD) {
            throw IOException("Unexpected pairing packet header (v=$version, type=$type, len=$payloadSize)")
        }
        val payload = ByteArray(payloadSize)
        input.readFully(payload)
        return type to payload
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val PAIRING_TIMEOUT_MS = 15_000
        private const val PAIRING_HEADER_SIZE = 6
        private const val PAIRING_VERSION = 1
        private const val PACKET_TYPE_SPAKE2_MSG = 0
        private const val PACKET_TYPE_PEER_INFO = 1
        private const val PEER_INFO_SIZE = 8192
        private const val PEER_INFO_TYPE_ADB_RSA_PUB_KEY = 0
        private const val MAX_PAIRING_PAYLOAD = 16 * 1024
        private const val EXPORT_KEY_LABEL = "adb-label\u0000"
        private const val EXPORT_KEY_LENGTH = 64
    }
}

class AdbException(val adbError: AdbError, cause: Throwable? = null) : Exception(adbError.userMessage, cause)
