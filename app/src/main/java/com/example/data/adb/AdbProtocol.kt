package com.example.data.adb

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-level ADB transport wire protocol constants and packet framing (little-endian 24-byte header).
 *
 * Packet Header Format (24 bytes):
 *   u32 command   // A_CNXN, A_AUTH, A_STLS, A_OPEN, A_OKAY, A_WRTE, A_CLSE
 *   u32 arg0      // First argument (e.g., local-id / version / auth-type)
 *   u32 arg1      // Second argument (e.g., remote-id / max-payload)
 *   u32 data_len  // Length of payload following header
 *   u32 data_crc  // Sum of unsigned bytes of payload (for protocol v0x01000000; 0 allowed in v1)
 *   u32 magic     // command xor 0xFFFFFFFF
 */
object AdbProtocol {
    const val HEADER_LENGTH = 24

    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_AUTH = 0x48545541
    const val A_STLS = 0x534c5453

    // Protocol version 0x01000001 supports larger payloads (up to 1MB) and TLS upgrade
    const val A_VERSION = 0x01000001
    const val A_STLS_VERSION = 0x01000000
    const val MAX_PAYLOAD_DEFAULT = 256 * 1024

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    val CNXN_BANNER_BYTES: ByteArray =
        "host::features=shell_v2,cmd,stat_v2,ls_v2,fixed_push_mkdir,apex,abb,fixed_push_symlink_timestamp,abb_exec,remount_shell,track_app,sendrecv_v2,sendrecv_v2_brotli,sendrecv_v2_lz4,sendrecv_v2_zstd,sendrecv_v2_dry_run_send\u0000"
            .toByteArray(Charsets.UTF_8)

    fun computeChecksum(payload: ByteArray, length: Int = payload.size): Int {
        var sum = 0
        for (i in 0 until length) {
            sum += payload[i].toInt() and 0xFF
        }
        return sum
    }

    fun buildPacket(
        command: Int,
        arg0: Int,
        arg1: Int,
        payload: ByteArray = ByteArray(0),
        payloadLength: Int = payload.size
    ): ByteArray {
        val packet = ByteBuffer.allocate(HEADER_LENGTH + payloadLength)
            .order(ByteOrder.LITTLE_ENDIAN)
        packet.putInt(command)
        packet.putInt(arg0)
        packet.putInt(arg1)
        packet.putInt(payloadLength)
        packet.putInt(computeChecksum(payload, payloadLength))
        packet.putInt(command xor -1)
        if (payloadLength > 0) {
            packet.put(payload, 0, payloadLength)
        }
        return packet.array()
    }

    @Throws(IOException::class)
    fun writeMessage(
        output: OutputStream,
        command: Int,
        arg0: Int,
        arg1: Int,
        payload: ByteArray = ByteArray(0),
        payloadLength: Int = payload.size
    ) {
        val bytes = buildPacket(command, arg0, arg1, payload, payloadLength)
        output.write(bytes)
        output.flush()
    }

    @Throws(IOException::class)
    fun readMessage(input: InputStream): AdbMessage {
        val headerBytes = readFully(input, HEADER_LENGTH)
        val buffer = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val dataLength = buffer.int
        val checksum = buffer.int
        val magic = buffer.int

        if (magic != (command xor -1)) {
            throw IOException("Invalid ADB packet magic for command 0x${command.toString(16)}")
        }
        if (dataLength < 0 || dataLength > 4 * 1024 * 1024) {
            throw IOException("Invalid ADB payload size: $dataLength")
        }

        val payload = if (dataLength > 0) readFully(input, dataLength) else ByteArray(0)
        return AdbMessage(
            command = command,
            arg0 = arg0,
            arg1 = arg1,
            dataLength = dataLength,
            checksum = checksum,
            magic = magic,
            payload = payload
        )
    }

    @Throws(IOException::class)
    fun readFully(input: InputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) {
                throw EOFException("ADB stream closed unexpectedly (read $offset/$length bytes)")
            }
            offset += read
        }
        return buffer
    }
}

data class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val dataLength: Int,
    val checksum: Int,
    val magic: Int,
    val payload: ByteArray
)

/**
 * Represents a single multiplexed ADB logical stream opened via A_OPEN.
 * Handles flow-controlled writes (waiting for A_OKAY) and buffered reads of A_WRTE payloads.
 */
class AdbStream(
    val localId: Int,
    private val sendPacket: suspend (command: Int, arg0: Int, arg1: Int, payload: ByteArray) -> Unit,
    private val onLocalClose: (Int) -> Unit
) {
    @Volatile
    var remoteId: Int = 0
        private set

    private val openDeferred = CompletableDeferred<Boolean>()
    private val incomingChunks = Channel<ByteArray>(capacity = Channel.UNLIMITED)
    private val writePermits = Channel<Unit>(capacity = Channel.UNLIMITED)
    private val writeMutex = Mutex()
    private val closed = AtomicBoolean(false)

    val isClosed: Boolean get() = closed.get()

    internal fun onRemoteOkay(remoteStreamId: Int) {
        if (remoteId == 0) {
            remoteId = remoteStreamId
            openDeferred.complete(true)
        } else {
            writePermits.trySend(Unit)
        }
    }

    internal suspend fun onRemoteWrite(payload: ByteArray) {
        if (!closed.get()) {
            incomingChunks.trySend(payload)
            sendPacket(AdbProtocol.A_OKAY, localId, remoteId, ByteArray(0))
        }
    }

    internal fun onRemoteClose() {
        if (!openDeferred.isCompleted) {
            openDeferred.complete(false)
        }
        closed.set(true)
        incomingChunks.close()
        writePermits.close()
    }

    internal fun onTransportError(cause: Throwable) {
        if (!openDeferred.isCompleted) {
            openDeferred.completeExceptionally(cause)
        }
        closed.set(true)
        incomingChunks.close(cause)
        writePermits.close(cause)
    }

    suspend fun awaitOpened(): Boolean = openDeferred.await()

    suspend fun readChunk(): ByteArray? {
        return try {
            incomingChunks.receiveCatching().getOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun readAllBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        while (true) {
            val chunk = incomingChunks.receiveCatching()
            val data = chunk.getOrNull() ?: break
            output.write(data)
        }
        return output.toByteArray()
    }

    suspend fun readAllText(): String {
        return readAllBytes().toString(Charsets.UTF_8)
    }

    /**
     * Writes data to the remote stream in chunks respecting ADB's flow-control (1 WRTE -> 1 OKAY).
     */
    suspend fun write(data: ByteArray, offset: Int = 0, length: Int = data.size, maxChunkSize: Int = 32 * 1024) {
        if (closed.get()) throw IOException("ADB stream $localId is closed")
        writeMutex.withLock {
            var pos = offset
            val end = offset + length
            while (pos < end) {
                if (closed.get()) throw IOException("ADB stream $localId closed while writing")
                val chunkLen = minOf(maxChunkSize, end - pos)
                val slice = if (pos == 0 && chunkLen == data.size) {
                    data
                } else {
                    data.copyOfRange(pos, pos + chunkLen)
                }
                sendPacket(AdbProtocol.A_WRTE, localId, remoteId, slice)
                // Wait for remote OKAY before transmitting next WRTE frame
                val permit = writePermits.receiveCatching()
                if (permit.isClosed) {
                    throw IOException("ADB stream closed while awaiting flow-control OKAY")
                }
                pos += chunkLen
            }
        }
    }

    suspend fun close() {
        if (closed.compareAndSet(false, true)) {
            incomingChunks.close()
            writePermits.close()
            onLocalClose(localId)
            if (remoteId != 0) {
                runCatching {
                    sendPacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0))
                }
            }
        }
    }
}
