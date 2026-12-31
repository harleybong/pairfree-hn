@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.shell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.invoke
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.INVALID_SOCKET
import platform.posix.SOCK_STREAM
import platform.posix.WSADATA
import platform.posix.WSAStartup
import platform.posix.accept
import platform.posix.bind
import platform.posix.closesocket
import platform.posix.connect
import platform.posix.gethostname
import platform.posix.listen
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.socket
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW
import platform.windows.Sleep
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/**
 * The handoff listening socket on Windows, over Winsock as the Bluetooth links already are: one
 * thread accepting, one line read and answered per connection. The peer check itself is
 * [HandoffProtocol.isLanAddress] in the common code. Listening may raise Windows' firewall prompt
 * the first time the user turns the server on; refusing it leaves the server unreachable, which
 * Settings says by showing no paired phone until a pairing lands.
 */
actual class LanHandoffServer actual constructor(
    private val port: Int,
    private val handler: (peerIp: String, line: String) -> String,
) {
    @kotlin.concurrent.Volatile
    private var listening: ULong = INVALID_SOCKET

    actual fun start(): Boolean {
        ensureWinsock()
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd == INVALID_SOCKET) return false
        val address = sockaddrIn(port, byteArrayOf(0, 0, 0, 0))
        val bound = address.usePinned { bind(fd, it.addressOf(0).reinterpret(), address.size) }
        if (bound != 0 || listen(fd, 4) != 0) {
            closesocket(fd)
            return false
        }
        listening = fd
        Worker.start().execute(TransferMode.SAFE, { this to fd }) { (server, socket) -> server.acceptLoop(socket) }
        return true
    }

    actual fun stop() {
        val fd = listening
        listening = INVALID_SOCKET
        if (fd != INVALID_SOCKET) {
            closesocket(fd)
            // Closing does not wake a blocking accept; knocking on ourselves does.
            val knock = socket(AF_INET, SOCK_STREAM, 0)
            if (knock != INVALID_SOCKET) {
                val address = sockaddrIn(port, byteArrayOf(127, 0, 0, 1))
                address.usePinned { connect(knock, it.addressOf(0).reinterpret(), address.size) }
                closesocket(knock)
            }
        }
    }

    private fun acceptLoop(fd: ULong) {
        while (listening == fd) {
            val peer = memScoped {
                val address = allocArray<ByteVar>(16)
                val length = alloc<IntVar>()
                length.value = 16
                val client = accept(fd, address.reinterpret(), length.ptr)
                if (client == INVALID_SOCKET) return@memScoped null
                val ip = (4..7).joinToString(".") { (address[it].toInt() and 0xFF).toString() }
                client to ip
            } ?: break
            serve(peer.first, peer.second)
        }
    }

    private fun serve(client: ULong, peerIp: String) {
        try {
            memScoped {
                val timeout = alloc<IntVar>()
                timeout.value = 5_000
                setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, timeout.ptr.reinterpret(), 4)
            }
            val buffer = ByteArray(HandoffProtocol.MAX_LINE + 2)
            var read = 0
            while (read < buffer.size) {
                val n = buffer.usePinned { recv(client, it.addressOf(read).reinterpret(), buffer.size - read, 0) }
                if (n <= 0) break
                read += n
                if (buffer.copyOf(read).contains('\n'.code.toByte())) break
            }
            val line = buffer.copyOf(read).decodeToString().substringBefore('\n').trim()
            val answer = (handler(peerIp, line) + "\n").encodeToByteArray()
            var sent = 0
            while (sent < answer.size) {
                val n = answer.usePinned { send(client, it.addressOf(sent).reinterpret(), answer.size - sent, 0) }
                if (n <= 0) break
                sent += n
            }
        } catch (_: Exception) {
            // One bad knock never takes the server down with it.
        } finally {
            closesocket(client)
        }
    }

    private companion object {
        const val SOL_SOCKET = 0xFFFF
        const val SO_RCVTIMEO = 0x1006

        /** Winsock's sockaddr_in laid out by hand: family, port and address in network order. */
        fun sockaddrIn(port: Int, ip: ByteArray): ByteArray {
            val out = ByteArray(16)
            out[0] = AF_INET.toByte()
            out[2] = (port shr 8).toByte()
            out[3] = port.toByte()
            ip.copyInto(out, 4)
            return out
        }
    }
}

private var winsockStarted = false

private fun ensureWinsock() {
    if (winsockStarted) return
    memScoped {
        val data = alloc<WSADATA>()
        check(WSAStartup(0x0202u, data.ptr) == 0) { "Windows' sockets did not start" }
    }
    winsockStarted = true
}

actual fun secureRandomBytes(count: Int): ByteArray {
    // BCryptGenRandom with the system-preferred RNG, reached the way SelfUpdate reaches BCrypt:
    // no new link dependency for one call.
    val bcrypt = LoadLibraryW("bcrypt.dll") ?: error("bcrypt.dll did not load")
    val genRandom = GetProcAddress(bcrypt, "BCryptGenRandom")!!
        .reinterpret<CFunction<(COpaquePointer?, CPointer<ByteVar>?, UInt, UInt) -> Int>>()
    val out = ByteArray(count)
    val status = out.usePinned { genRandom(null, it.addressOf(0), count.toUInt(), 0x2u) }
    check(status == 0) { "BCryptGenRandom failed ($status)" }
    return out
}

actual fun handoffSleepMs(ms: Int) {
    Sleep(ms.toUInt())
}

actual fun localLanAddresses(): List<String> {
    ensureWinsock()
    return memScoped {
        val name = allocArray<ByteVar>(256)
        if (gethostname(name, 256) != 0) return@memScoped emptyList()
        val host = name.toKString()
        // getaddrinfo through ws2_32 by hand: the addrinfo layout on x64 Windows is flags, family,
        // socktype, protocol, addrlen, then canonname, addr and next pointers at 24, 32 and 40.
        val ws2 = LoadLibraryW("ws2_32.dll") ?: return@memScoped emptyList()
        val getAddrInfo = GetProcAddress(ws2, "getaddrinfo")!!
            .reinterpret<CFunction<(CPointer<ByteVar>?, CPointer<ByteVar>?, COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>>()
        val freeAddrInfo = GetProcAddress(ws2, "freeaddrinfo")!!
            .reinterpret<CFunction<(COpaquePointer?) -> Unit>>()
        val hints = allocArray<ByteVar>(48)
        for (i in 0 until 48) hints[i] = 0
        hints[4] = AF_INET.toByte() // ai_family
        hints[8] = SOCK_STREAM.toByte() // ai_socktype
        val result = alloc<COpaquePointerVar>()
        val hostBytes = host.encodeToByteArray() + byteArrayOf(0)
        val status = hostBytes.usePinned {
            getAddrInfo(it.addressOf(0), null, hints.reinterpret(), result.ptr)
        }
        if (status != 0) return@memScoped emptyList()
        try {
            val found = mutableListOf<String>()
            var current: COpaquePointer? = result.value
            var guard = 0
            while (current != null && guard++ < 64) {
                val entry = current.reinterpret<ByteVar>()
                val addr = readPointer(entry, 32)
                if (addr != null) {
                    val bytes = addr.reinterpret<ByteVar>()
                    val ip = (4..7).joinToString(".") { (bytes[it].toInt() and 0xFF).toString() }
                    if (HandoffProtocol.isLanAddress(ip) && !ip.startsWith("127.") && !ip.startsWith("169.254.")) {
                        if (ip !in found) found += ip
                    }
                }
                current = readPointer(entry, 40)
            }
            found
        } finally {
            freeAddrInfo(result.value)
        }
    }
}

private fun readPointer(base: CPointer<ByteVar>, offset: Int): COpaquePointer? =
    base.plus(offset)!!.reinterpret<COpaquePointerVar>().pointed.value
