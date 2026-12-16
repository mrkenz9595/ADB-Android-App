package com.example.data.adb

import com.example.domain.model.AdbError
import com.example.domain.model.ConnectionState
import com.example.domain.model.Device
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket

/**
 * Manages the active ADB TCP/IP or Wireless Debugging (TLS 1.3 STLS) connection lifecycle.
 *
 * Responsibilities:
 * - Establishes raw TCP socket to target IP:Port with timeout protection.
 * - Executes real ADB handshake: CNXN -> STLS (if Android 11+ TLS) or AUTH (RSA signature / pubkey).
 * - Runs a dedicated IO packet reader loop multiplexing OKAY/WRTE/CLSE packets across concurrent AdbStreams.
 * - Monitors connection health via periodic lightweight heartbeat to detect silent network drops.
 * - Releases all socket and stream resources cleanly upon disconnect or error.
 */
@Singleton
class AdbConnectionManager @Inject constructor(
    private val adbAuth: AdbAuthentication
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionMutex = Mutex()
    private val writeMutex = Mutex()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _lastCommandStatus = MutableStateFlow("Sẵn sàng kết nối")
    val lastCommandStatus: StateFlow<String> = _lastCommandStatus.asStateFlow()

    private val localIdCounter = AtomicInteger(1)
    private val activeStreams = ConcurrentHashMap<Int, AdbStream>()

    @Volatile
    private var activeSocket: Socket? = null

    @Volatile
    private var activeInput: InputStream? = null

    @Volatile
    private var activeOutput: OutputStream? = null

    @Volatile
    var maxPayloadSize: Int = AdbProtocol.MAX_PAYLOAD_DEFAULT
        private set

    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null

    fun isConnected(): Boolean = _connectionState.value is ConnectionState.Connected

    fun updateCommandStatus(status: String) {
        _lastCommandStatus.value = status
    }

    suspend fun connect(
        host: String,
        port: Int,
        devicePropertyFetcher: suspend () -> Device?
    ): Result<Device> = connectionMutex.withLock {
        closeInternal(resetState = false)

        _connectionState.value = ConnectionState.Connecting(host, port, "Đang mở kết nối TCP tới $host:$port…")
        updateCommandStatus("TCP connect $host:$port")

        return withContext(Dispatchers.IO) {
            var socket: Socket? = null
            try {
                socket = Socket().apply {
                    tcpNoDelay = true
                    keepAlive = true
                    connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                    soTimeout = HANDSHAKE_TIMEOUT_MS
                }

                var input: InputStream = socket.getInputStream()
                var output: OutputStream = socket.getOutputStream()
                var usedTls = false
                var sentSignature = false
                var sentPublicKey = false

                _connectionState.value = ConnectionState.Connecting(host, port, "Đang gửi gói ADB CNXN…")
                AdbProtocol.writeMessage(
                    output = output,
                    command = AdbProtocol.A_CNXN,
                    arg0 = AdbProtocol.A_VERSION,
                    arg1 = AdbProtocol.MAX_PAYLOAD_DEFAULT,
                    payload = AdbProtocol.CNXN_BANNER_BYTES
                )

                var connectedBanner = ""
                var negotiatedMaxPayload = AdbProtocol.MAX_PAYLOAD_DEFAULT

                // Handshake state machine: handles CNXN, STLS (Wireless Debugging TLS 1.3), and AUTH (RSA)
                while (true) {
                    val msg = AdbProtocol.readMessage(input)
                    when (msg.command) {
                        AdbProtocol.A_CNXN -> {
                            negotiatedMaxPayload = msg.arg1.coerceIn(4096, 1024 * 1024)
                            connectedBanner = msg.payload.toString(Charsets.UTF_8)
                            break
                        }

                        AdbProtocol.A_STLS -> {
                            // Android 11+ Wireless Debugging requests TLS 1.3 upgrade
                            _connectionState.value = ConnectionState.Connecting(
                                host,
                                port,
                                "Đang nâng cấp phiên bảo mật TLS 1.3 (Wireless Debugging)…"
                            )
                            AdbProtocol.writeMessage(
                                output = output,
                                command = AdbProtocol.A_STLS,
                                arg0 = AdbProtocol.A_STLS_VERSION,
                                arg1 = 0
                            )
                            val sslContext = adbAuth.createAdbTlsContext()
                            val tlsSocket = (sslContext.socketFactory.createSocket(
                                socket,
                                host,
                                port,
                                true
                            ) as SSLSocket).apply {
                                enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                                soTimeout = HANDSHAKE_TIMEOUT_MS
                                startHandshake()
                            }
                            socket = tlsSocket
                            input = tlsSocket.inputStream
                            output = tlsSocket.outputStream
                            usedTls = true
                        }

                        AdbProtocol.A_AUTH -> {
                            if (msg.arg0 != AdbProtocol.AUTH_TOKEN) {
                                throw AdbException(AdbError.AuthRejected("Unexpected AUTH arg0=${msg.arg0}"))
                            }
                            if (!sentSignature) {
                                _connectionState.value = ConnectionState.Connecting(
                                    host,
                                    port,
                                    "Đang xác thực bằng khóa RSA…"
                                )
                                val signature = adbAuth.signAuthToken(msg.payload)
                                AdbProtocol.writeMessage(
                                    output = output,
                                    command = AdbProtocol.A_AUTH,
                                    arg0 = AdbProtocol.AUTH_SIGNATURE,
                                    arg1 = 0,
                                    payload = signature
                                )
                                sentSignature = true
                            } else if (!sentPublicKey) {
                                // Target device does not recognize our key yet -> send RSA pubkey & wait for user approval
                                _connectionState.value = ConnectionState.AwaitingAuthorization(host, port)
                                updateCommandStatus("Chờ xác nhận khóa RSA trên thiết bị đích…")
                                socket?.soTimeout = AUTH_PROMPT_TIMEOUT_MS
                                val pubKeyPayload = adbAuth.getAdbPublicKeyPayload()
                                AdbProtocol.writeMessage(
                                    output = output,
                                    command = AdbProtocol.A_AUTH,
                                    arg0 = AdbProtocol.AUTH_RSAPUBLICKEY,
                                    arg1 = 0,
                                    payload = pubKeyPayload
                                )
                                sentPublicKey = true
                            } else {
                                throw AdbException(AdbError.AuthRejected("Device rejected RSA public key"))
                            }
                        }

                        else -> {
                            throw AdbException(
                                AdbError.Unknown(
                                    "Phản hồi giao thức ADB không mong đợi (0x${msg.command.toString(16)})."
                                )
                            )
                        }
                    }
                }

                // Handshake succeeded! Disable blocking read timeout for multiplexed background reader.
                socket?.soTimeout = 0
                activeSocket = socket
                activeInput = input
                activeOutput = output
                maxPayloadSize = negotiatedMaxPayload

                startPacketReaderLoop(input, host, port)

                val initialDevice = parseBannerToDevice(host, port, connectedBanner, usedTls)
                _connectionState.value = ConnectionState.Connected(initialDevice)
                updateCommandStatus("Đã kết nối tới $host:$port")

                // Enrich device properties via ADB shell (model, Android version, ABI)
                val enrichedDevice = runCatching { devicePropertyFetcher() }.getOrNull() ?: initialDevice
                if (_connectionState.value is ConnectionState.Connected) {
                    _connectionState.value = ConnectionState.Connected(enrichedDevice)
                }

                startHeartbeatMonitor(host, port)
                Result.success(enrichedDevice)
            } catch (e: CancellationException) {
                runCatching { socket?.close() }
                _connectionState.value = ConnectionState.Disconnected
                updateCommandStatus("Đã hủy kết nối")
                throw e
            } catch (e: Throwable) {
                runCatching { socket?.close() }
                val adbError = mapExceptionToError(e, wasAwaitingAuth = _connectionState.value is ConnectionState.AwaitingAuthorization)
                _connectionState.value = ConnectionState.Error(adbError, host, port)
                updateCommandStatus("Lỗi: ${adbError.userMessage}")
                Result.failure(AdbException(adbError, e))
            }
        }
    }

    /**
     * Opens a new logical ADB stream (e.g., "shell:pm list packages", "exec:cmd package install...", "sync:").
     */
    suspend fun openStream(destination: String, timeoutMs: Long = STREAM_OPEN_TIMEOUT_MS): AdbStream {
        if (!isConnected() || activeOutput == null) {
            throw AdbException(AdbError.Disconnected())
        }

        val localId = localIdCounter.getAndIncrement()
        val stream = AdbStream(
            localId = localId,
            sendPacket = { cmd, arg0, arg1, payload ->
                sendPacketSafe(cmd, arg0, arg1, payload)
            },
            onLocalClose = { id -> activeStreams.remove(id) }
        )
        activeStreams[localId] = stream

        try {
            val destBytes = "$destination\u0000".toByteArray(Charsets.UTF_8)
            sendPacketSafe(AdbProtocol.A_OPEN, localId, 0, destBytes)

            val opened = withTimeout(timeoutMs) {
                stream.awaitOpened()
            }
            if (!opened) {
                activeStreams.remove(localId)
                throw AdbException(AdbError.Unknown("Thiết bị đích từ chối mở luồng ADB ($destination)."))
            }
            return stream
        } catch (e: Throwable) {
            activeStreams.remove(localId)
            runCatching { stream.close() }
            if (e is AdbException) throw e
            if (e is kotlinx.coroutines.TimeoutCancellationException) {
                throw AdbException(AdbError.ConnectionTimeout("Timeout opening stream $destination"), e)
            }
            throw AdbException(mapExceptionToError(e, false), e)
        }
    }

    suspend fun disconnect() {
        connectionMutex.withLock {
            closeInternal(resetState = true)
            updateCommandStatus("Đã ngắt kết nối")
        }
    }

    private suspend fun sendPacketSafe(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val output = activeOutput ?: throw AdbException(AdbError.Disconnected())
        writeMutex.withLock {
            try {
                AdbProtocol.writeMessage(output, command, arg0, arg1, payload)
            } catch (e: IOException) {
                handleUnexpectedDisconnect(e)
                throw AdbException(AdbError.Disconnected(e.message), e)
            }
        }
    }

    private fun startPacketReaderLoop(input: InputStream, host: String, port: Int) {
        readerJob?.cancel()
        readerJob = scope.launch {
            try {
                while (isActive) {
                    val msg = AdbProtocol.readMessage(input)
                    when (msg.command) {
                        AdbProtocol.A_OKAY -> {
                            activeStreams[msg.arg1]?.onRemoteOkay(msg.arg0)
                        }

                        AdbProtocol.A_WRTE -> {
                            val stream = activeStreams[msg.arg1]
                            if (stream != null) {
                                stream.onRemoteWrite(msg.payload)
                            } else {
                                // Unknown stream -> close it cleanly on remote side
                                runCatching {
                                    sendPacketSafe(AdbProtocol.A_CLSE, msg.arg1, msg.arg0, ByteArray(0))
                                }
                            }
                        }

                        AdbProtocol.A_CLSE -> {
                            val stream = activeStreams.remove(msg.arg1)
                            stream?.onRemoteClose()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                handleUnexpectedDisconnect(e, host, port)
            }
        }
    }

    private fun startHeartbeatMonitor(host: String, port: Int) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && isConnected()) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (!isConnected()) break
                val alive = runCatching {
                    val stream = openStream("shell:true", timeoutMs = 5_000L)
                    try {
                        withTimeout(5_000L) { stream.readAllBytes() }
                        true
                    } finally {
                        stream.close()
                    }
                }.getOrDefault(false)

                if (!alive && isConnected()) {
                    handleUnexpectedDisconnect(IOException("Heartbeat probe failed"), host, port)
                    break
                }
            }
        }
    }

    private fun handleUnexpectedDisconnect(cause: Throwable, host: String? = null, port: Int? = null) {
        val wasConnected = _connectionState.value is ConnectionState.Connected
        val currentDevice = (_connectionState.value as? ConnectionState.Connected)?.device
        closeResourcesOnly(cause)
        if (wasConnected) {
            _connectionState.value = ConnectionState.Error(
                error = AdbError.Disconnected(cause.message),
                host = host ?: currentDevice?.host,
                port = port ?: currentDevice?.port
            )
            updateCommandStatus("Mất kết nối tới thiết bị đích")
        }
    }

    private fun closeInternal(resetState: Boolean) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        readerJob?.cancel()
        readerJob = null
        closeResourcesOnly(IOException("Disconnected"))
        if (resetState) {
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    private fun closeResourcesOnly(cause: Throwable) {
        activeStreams.values.forEach { it.onTransportError(cause) }
        activeStreams.clear()
        runCatching { activeOutput?.close() }
        runCatching { activeInput?.close() }
        runCatching { activeSocket?.close() }
        activeOutput = null
        activeInput = null
        activeSocket = null
    }

    private fun parseBannerToDevice(host: String, port: Int, banner: String, isTls: Boolean): Device {
        // Banner format: "device::ro.product.name=...;ro.product.model=...;ro.product.device=...;features=..."
        var model = ""
        banner.substringAfter("::", "").split(';').forEach { part ->
            when {
                part.startsWith("ro.product.model=") -> model = part.removePrefix("ro.product.model=").trim()
                part.startsWith("ro.product.device=") && model.isBlank() ->
                    model = part.removePrefix("ro.product.device=").trim()
            }
        }
        return Device(
            host = host,
            port = port,
            model = model,
            isTlsConnection = isTls
        )
    }

    fun mapExceptionToError(e: Throwable, wasAwaitingAuth: Boolean): AdbError {
        if (e is AdbException) return e.adbError
        return when (e) {
            is SocketTimeoutException -> {
                if (wasAwaitingAuth) AdbError.AuthRejected("Authorization prompt timed out")
                else AdbError.ConnectionTimeout(e.message)
            }
            is SSLHandshakeException -> AdbError.NotPaired(e.message)
            is ConnectException, is NoRouteToHostException, is UnknownHostException ->
                AdbError.DeviceNotFound(e.message)
            is IOException -> {
                val msg = e.message.orEmpty()
                when {
                    wasAwaitingAuth || msg.contains("closed unexpectedly", ignoreCase = true) ->
                        AdbError.AuthRejected(msg)
                    msg.contains("tls", ignoreCase = true) || msg.contains("ssl", ignoreCase = true) ->
                        AdbError.NotPaired(msg)
                    else -> AdbError.Disconnected(msg)
                }
            }
            else -> AdbError.Unknown(e.message ?: "Lỗi ADB không xác định", e.javaClass.simpleName)
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val HANDSHAKE_TIMEOUT_MS = 12_000
        private const val AUTH_PROMPT_TIMEOUT_MS = 60_000
        private const val STREAM_OPEN_TIMEOUT_MS = 10_000L
        private const val HEARTBEAT_INTERVAL_MS = 12_000L
    }
}
