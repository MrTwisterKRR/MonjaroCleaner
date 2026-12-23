package com.monjaro.accelerator.shell

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class LocalAdbClient(
    private val crypto: AdbCrypto,
    @Volatile var host: String = DEFAULT_HOST,
    @Volatile var port: Int = DEFAULT_PORT,
) : ShellExecutor {

    override val backendType: ShellBackendType = ShellBackendType.LOCAL_ADB

    private val mutex = Mutex()
    private val nextLocalId = AtomicInteger(1)

    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null
    private var connectedHost: String? = null
    private var connectedPort: Int = -1
    private var maxPayload: Int = MAX_PAYLOAD_BYTES

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val result = exec("id", timeoutMs = 8_000L)
            result.output.contains("uid=")
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            mutex.withLock {
                try {
                    execLocked(command, timeoutMs, start)
                } catch (e: SocketTimeoutException) {
                    closeLocked()
                    throw e
                } catch (e: IOException) {
                    closeLocked()
                    // The remote command may have executed before the disconnect. Never replay it blindly.
                    throw e
                }
            }
        }

    suspend fun testConnection(timeoutMs: Long = 10_000L): Result<String> = runCatching {
        val result = exec("id", timeoutMs = timeoutMs)
        if (!result.output.contains("uid=")) {
            error(result.output.ifBlank { "ADB не вернул идентификатор пользователя" })
        }
        result.output.lineSequence().firstOrNull { it.contains("uid=") }?.trim() ?: result.output.trim()
    }

    fun updateEndpoint(newHost: String, newPort: Int) {
        val normalized = newHost.trim().ifBlank { DEFAULT_HOST }
        if (normalized != host || newPort != port) {
            host = normalized
            port = newPort
            close()
        }
    }

    override fun close() {
        closeLocked()
    }

    private fun execLocked(command: String, timeoutMs: Long, startMs: Long): ShellResult {
        ensureConnectedLocked(connectTimeoutMs = 4_000)
        val sock = socket ?: throw IOException("ADB socket not connected")
        sock.soTimeout = timeoutMs.coerceIn(1_000L, 120_000L).toInt()

        val localId = nextLocalId.getAndIncrement()
        val wrapped = "$command; rc=\$?; echo \"\"; echo \"$EXIT_MARKER\$rc\""
        val openPayload = "shell:$wrapped\u0000".toByteArray(Charsets.UTF_8)
        sendPacketLocked(A_OPEN, localId, 0, openPayload)

        var remoteId = 0
        val outBuffer = StringBuilder()
        var markerComplete = false

        while (true) {
            val packet = try {
                readPacketLocked()
            } catch (e: SocketTimeoutException) {
                if (markerComplete) {
                    if (remoteId != 0) {
                        runCatching {
                            sendPacketLocked(A_CLSE, localId, remoteId, EMPTY_BYTES)
                        }
                    }
                    break
                }
                throw e
            }
            when (packet.command) {
                A_OKAY -> {
                    if (packet.arg1 == localId && remoteId == 0) {
                        remoteId = packet.arg0
                    }
                }

                A_WRTE -> {
                    if (packet.arg1 == localId) {
                        if (remoteId == 0) {
                            remoteId = packet.arg0
                        }
                        if (packet.payload.isNotEmpty()) {
                            outBuffer.append(String(packet.payload, Charsets.UTF_8))
                            if (!markerComplete && COMPLETE_EXIT_MARKER_REGEX.containsMatchIn(outBuffer)) {
                                markerComplete = true
                                sock.soTimeout = POST_MARKER_CLOSE_WAIT_MS
                            }
                        }
                        // Mandatory ADB flow control ACK after every WRTE
                        sendPacketLocked(A_OKAY, localId, remoteId, EMPTY_BYTES)
                    } else {
                        // Close orphaned/stale streams so adbd does not linger waiting for ACK
                        runCatching {
                            sendPacketLocked(A_CLSE, packet.arg1, packet.arg0, EMPTY_BYTES)
                        }
                    }
                }

                A_CLSE -> {
                    if (packet.arg1 == localId || (remoteId != 0 && packet.arg0 == remoteId)) {
                        if (remoteId != 0) {
                            runCatching {
                                sendPacketLocked(A_CLSE, localId, remoteId, EMPTY_BYTES)
                            }
                        }
                        break
                    }
                }

                else -> {
                    // Ignore unrelated packets
                }
            }
        }

        val (exitCode, cleanedOutput) = extractMarkedExit(outBuffer.toString())
        return ShellResult(
            exitCode = exitCode,
            output = cleanedOutput,
            backend = ShellBackendType.LOCAL_ADB,
            durationMs = System.currentTimeMillis() - startMs,
        )
    }

    private fun ensureConnectedLocked(connectTimeoutMs: Int) {
        val current = socket
        if (current != null &&
            current.isConnected &&
            !current.isClosed &&
            connectedHost == host &&
            connectedPort == port
        ) {
            return
        }

        closeLocked()

        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), connectTimeoutMs)
            sock.soTimeout = AUTH_WAIT_TIMEOUT_MS

            socket = sock
            input = BufferedInputStream(sock.getInputStream())
            output = BufferedOutputStream(sock.getOutputStream())
            connectedHost = host
            connectedPort = port

            val banner = "host::\u0000".toByteArray(Charsets.US_ASCII)
            sendPacketLocked(A_CNXN, ADB_VERSION, MAX_PAYLOAD_BYTES, banner)

            var triedSignature = false
            var triedPublicKey = false

            while (true) {
                val packet = try {
                    readPacketLocked()
                } catch (e: SocketTimeoutException) {
                    if (triedPublicKey) {
                        throw IOException("Не подтверждено разрешение отладки ADB на экране ГУ (таймаут 30с)", e)
                    }
                    throw IOException("Таймаут ответа adbd на $host:$port", e)
                }

                when (packet.command) {
                    A_CNXN -> {
                        if (packet.arg1 in 4096..1_048_576) {
                            maxPayload = packet.arg1
                        }
                        return
                    }

                    A_AUTH -> {
                        if (packet.arg0 != AUTH_TOKEN) {
                            throw IOException("Неожиданный тип A_AUTH: ${packet.arg0}")
                        }
                        if (!triedSignature) {
                            triedSignature = true
                            val signed = crypto.signToken(packet.payload)
                            sendPacketLocked(A_AUTH, AUTH_SIGNATURE, 0, signed)
                        } else if (!triedPublicKey) {
                            triedPublicKey = true
                            sock.soTimeout = AUTH_WAIT_TIMEOUT_MS
                            val pubKey = crypto.getAdbPublicKeyBytes()
                            sendPacketLocked(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKey)
                        } else {
                            throw IOException("Ключ ADB отклонён системой ГУ")
                        }
                    }

                    else -> throw IOException("Неожиданный ответ ADB при подключении: 0x${packet.command.toString(16)}")
                }
            }
        } catch (e: Exception) {
            closeLocked()
            throw if (e is IOException) e else IOException("Ошибка подключения ADB к $host:$port: ${e.message}", e)
        }
    }

    private fun sendPacketLocked(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val out = output ?: throw IOException("ADB output stream closed")
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(payload.size)
        header.putInt(computeChecksum(payload))
        header.putInt(command xor -0x1)

        out.write(header.array())
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    private fun readPacketLocked(): AdbPacket {
        val inp = input ?: throw IOException("ADB input stream closed")
        val headerBytes = readFully(inp, HEADER_SIZE)
        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = header.int
        val arg0 = header.int
        val arg1 = header.int
        val dataLen = header.int
        val checksum = header.int
        val magic = header.int

        if (magic != (command xor -0x1)) {
            throw IOException("Повреждённый заголовок ADB пакета (magic mismatch)")
        }
        if (dataLen < 0 || dataLen > MAX_ALLOWED_PACKET_SIZE) {
            throw IOException("Некорректная длина ADB пакета: $dataLen")
        }

        val payload = if (dataLen > 0) readFully(inp, dataLen) else EMPTY_BYTES
        return AdbPacket(command, arg0, arg1, checksum, payload)
    }

    private fun readFully(stream: BufferedInputStream, length: Int): ByteArray {
        val data = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = stream.read(data, offset, length - offset)
            if (read < 0) throw EOFException("Соединение ADB закрыто")
            offset += read
        }
        return data
    }

    private fun computeChecksum(data: ByteArray): Int {
        var sum = 0
        for (b in data) {
            sum += (b.toInt() and 0xFF)
        }
        return sum
    }

    private fun closeLocked() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
        connectedHost = null
        connectedPort = -1
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val checksum: Int,
        val payload: ByteArray,
    )

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 5555

        private const val HEADER_SIZE = 24
        private const val ADB_VERSION = 0x01000000
        private const val MAX_PAYLOAD_BYTES = 65_536
        private const val MAX_ALLOWED_PACKET_SIZE = 16 * 1024 * 1024
        private const val AUTH_WAIT_TIMEOUT_MS = 30_000
        private const val POST_MARKER_CLOSE_WAIT_MS = 350

        internal val COMPLETE_EXIT_MARKER_REGEX = Regex("${Regex.escape(EXIT_MARKER)}-?\\d+\\r?\\n")

        private const val A_CNXN = 0x4E584E43 // "CNXN"
        private const val A_AUTH = 0x48545541 // "AUTH"
        private const val A_OPEN = 0x4E45504F // "OPEN"
        private const val A_OKAY = 0x59414B4F // "OKAY"
        private const val A_CLSE = 0x45534C43 // "CLSE"
        private const val A_WRTE = 0x45545257 // "WRTE"

        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3

        private val EMPTY_BYTES = ByteArray(0)
    }
}
