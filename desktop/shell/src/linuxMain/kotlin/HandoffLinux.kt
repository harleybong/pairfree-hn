@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.shell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.convert
import kotlinx.cinterop.pointed
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.INADDR_ANY
import platform.posix.MSG_NOSIGNAL
import platform.posix.SOCK_STREAM
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_REUSEADDR
import platform.posix.SOL_SOCKET
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.freeifaddrs
import platform.posix.getifaddrs
import platform.posix.htons
import platform.posix.ifaddrs
import platform.posix.listen
import platform.posix.open
import platform.posix.read
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.timeval
import platform.posix.usleep
import kotlin.concurrent.thread

/**
 * The handoff listening socket on Linux: one thread accepting, one line read and answered per
 * connection. The peer check itself is [HandoffProtocol.isLanAddress] in the common code; here the
 * socket only has to hand over who knocked.
 */
actual class LanHandoffServer actual constructor(
    private val port: Int,
    private val handler: (peerIp: String, line: String) -> String,
) {
    @kotlin.concurrent.Volatile
    private var listening = -1

    actual fun start(): Boolean {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return false
        memScoped {
            val yes = alloc<IntVar>()
            yes.value = 1
            setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, yes.ptr, 4u)
            val address = alloc<sockaddr_in>()
            address.sin_family = AF_INET.convert()
            address.sin_port = htons(port.convert())
            address.sin_addr.s_addr = INADDR_ANY.convert()
            if (bind(fd, address.ptr.reinterpret(), sizeOfSockaddrIn()) != 0 || listen(fd, 4) != 0) {
                close(fd)
                return false
            }
        }
        listening = fd
        thread(name = "sonin-handoff") { acceptLoop(fd) }
        return true
    }

    actual fun stop() {
        val fd = listening
        listening = -1
        if (fd >= 0) {
            // Closing a socket another thread accepts on does not wake it on Linux; knocking on
            // ourselves does, and the loop then sees it should end.
            close(fd)
            val knock = socket(AF_INET, SOCK_STREAM, 0)
            if (knock >= 0) {
                memScoped {
                    val address = alloc<sockaddr_in>()
                    address.sin_family = AF_INET.convert()
                    address.sin_port = htons(port.convert())
                    address.sin_addr.s_addr = 0x0100007Fu // 127.0.0.1, network order
                    platform.posix.connect(knock, address.ptr.reinterpret(), sizeOfSockaddrIn())
                }
                close(knock)
            }
        }
    }

    private fun acceptLoop(fd: Int) {
        while (listening == fd) {
            val peer = memScoped {
                val address = alloc<sockaddr_in>()
                val length = alloc<UIntVar>()
                length.value = sizeOfSockaddrIn()
                val client = accept(fd, address.ptr.reinterpret(), length.ptr)
                if (client < 0) return@memScoped null
                val bytes = address.ptr.reinterpret<ByteVar>()
                val ip = (4..7).joinToString(".") { (bytes[it].toInt() and 0xFF).toString() }
                client to ip
            } ?: break
            serve(peer.first, peer.second)
        }
    }

    private fun serve(client: Int, peerIp: String) {
        try {
            memScoped {
                val timeout = alloc<timeval>()
                timeout.tv_sec = 5
                timeout.tv_usec = 0
                setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, timeout.ptr, 16u)
            }
            val buffer = ByteArray(HandoffProtocol.MAX_LINE + 2)
            var read = 0
            while (read < buffer.size) {
                val n = buffer.usePinned { recv(client, it.addressOf(read), (buffer.size - read).convert(), 0) }
                if (n <= 0) break
                read += n.toInt()
                if (buffer.copyOf(read).contains('\n'.code.toByte())) break
            }
            val line = buffer.copyOf(read).decodeToString().substringBefore('\n').trim()
            val answer = (handler(peerIp, line) + "\n").encodeToByteArray()
            var sent = 0
            while (sent < answer.size) {
                val n = answer.usePinned { send(client, it.addressOf(sent), (answer.size - sent).convert(), MSG_NOSIGNAL) }
                if (n <= 0) break
                sent += n.toInt()
            }
        } catch (_: Exception) {
            // One bad knock never takes the server down with it.
        } finally {
            close(client)
        }
    }

    private fun sizeOfSockaddrIn(): UInt = 16u
}

actual fun secureRandomBytes(count: Int): ByteArray {
    val out = ByteArray(count)
    val fd = open("/dev/urandom", 0)
    check(fd >= 0) { "no /dev/urandom" }
    try {
        var read = 0
        while (read < count) {
            val n = out.usePinned { read(fd, it.addressOf(read), (count - read).convert()) }
            check(n > 0) { "/dev/urandom stopped" }
            read += n.toInt()
        }
    } finally {
        close(fd)
    }
    return out
}

actual fun handoffSleepMs(ms: Int) {
    usleep((ms * 1000).convert())
}

actual fun localLanAddresses(): List<String> = memScoped {
    val head = alloc<CPointerVar<ifaddrs>>()
    if (getifaddrs(head.ptr) != 0) return@memScoped emptyList()
    try {
        val found = mutableListOf<String>()
        var current = head.value
        while (current != null) {
            val entry = current.pointed
            val address = entry.ifa_addr
            if (address != null && address.pointed.sa_family.toInt() == AF_INET) {
                val bytes = address.reinterpret<ByteVar>()
                val ip = (4..7).joinToString(".") { (bytes[it].toInt() and 0xFF).toString() }
                if (HandoffProtocol.isLanAddress(ip) && !ip.startsWith("127.") && !ip.startsWith("169.254.")) {
                    if (ip !in found) found += ip
                }
            }
            current = entry.ifa_next
        }
        found
    } finally {
        freeifaddrs(head.value)
    }
}
