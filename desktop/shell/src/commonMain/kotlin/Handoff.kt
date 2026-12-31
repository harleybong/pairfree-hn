package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.eq.TextStore
import kotlin.time.Clock

/**
 * The local control handoff: the phone asks this computer, over the home network only, to let go of a QCY
 * pair's control channel so the phone can take it, and this computer confirms once the channel is free.
 * The Android side is a client of the protocol documented here; nothing else speaks it.
 *
 * Protocol `SONIN-HANDOFF/1`, one request per TCP connection to [HandoffProtocol.PORT], one UTF-8 line
 * each way, at most 512 bytes, answered within a few seconds and then closed:
 *
 *     SONIN-HANDOFF/1 PAIR <code> <phone-name>      -> OK PAIRED <token>
 *     SONIN-HANDOFF/1 RELEASE <token> <address|->   -> OK RELEASED <address>
 *     SONIN-HANDOFF/1 PING <token>                  -> OK PONG <address|-> <held|free>
 *
 * Errors are one line: `ERR BAD_REQUEST`, `ERR NOT_LAN`, `ERR BAD_CODE`, `ERR LOCKED`,
 * `ERR BAD_TOKEN`, `ERR NOT_QCY`, `ERR UNKNOWN_DEVICE` or `ERR BUSY`. RELEASE of a channel this
 * computer is not holding answers `OK ALREADY_FREE <address>`; it never opens a channel to answer.
 * The address is the earbuds' Bluetooth address (`AA:BB:CC:DD:EE:FF`); `-` means the pair this
 * computer is showing. The phone name is the rest of the PAIR line, spaces kept, shown in Settings.
 *
 * Pairing: the user turns the server on in Settings, which shows a six-digit code kept in the
 * settings file (regenerating it is a button there). PAIR with that code mints a 32-byte token, shown
 * once in the reply; only its SHA-256 is kept here, beside the phone's name, and revoking in Settings
 * forgets it. Five wrong codes lock pairing for five minutes. The code alone never releases anything:
 * RELEASE and PING take the token.
 *
 * LAN only: the server binds every IPv4 interface (the phone must reach it without the user typing an
 * interface), but a peer outside the private ranges (10/8, 172.16/12, 192.168/16), loopback and
 * link-local (169.254/16) is answered `ERR NOT_LAN` and nothing else happens. IPv6 is not spoken in
 * version 1; a phone on an IPv6-only network cannot pair yet.
 */
object HandoffProtocol {
    const val PORT = 47831
    const val MAX_LINE = 512
    const val MAX_BAD_CODES = 5
    const val LOCK_MS = 5 * 60_000L
    const val RELEASE_WAIT_MS = 3_000L

    sealed interface Request {
        data class Pair(val code: String, val phoneName: String) : Request
        data class Release(val token: String, val address: String?) : Request
        data class Ping(val token: String) : Request
    }

    /** One request line, or null when it is not a well-formed version 1 request. */
    fun parse(line: String): Request? {
        val trimmed = line.trim()
        if (trimmed.length > MAX_LINE) return null
        val parts = trimmed.split(' ', limit = 5)
        if (parts.size < 3 || parts[0] != "SONIN-HANDOFF/1") return null
        return when (parts[1]) {
            "PAIR" -> {
                val code = parts.getOrNull(2)?.takeIf { it.length == 6 && it.all(Char::isDigit) } ?: return null
                val name = parts.getOrNull(3)?.trim().orEmpty().take(40)
                Request.Pair(code, name)
            }
            "RELEASE" -> {
                val token = parts.getOrNull(2)?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } ?: return null
                val raw = parts.getOrNull(3) ?: return null
                val address = if (raw == "-") null else raw.uppercase().takeIf { isBluetoothAddress(it) } ?: return null
                Request.Release(token, address)
            }
            "PING" -> {
                val token = parts.getOrNull(2)?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } ?: return null
                Request.Ping(token)
            }
            else -> null
        }
    }

    fun isBluetoothAddress(text: String): Boolean =
        text.length == 17 && text.withIndex().all { (i, c) ->
            if (i % 3 == 2) c == ':' else c in '0'..'9' || c in 'A'..'F'
        }

    /** A peer this server will talk to: private, loopback or link-local IPv4, never a public address. */
    fun isLanAddress(ip: String): Boolean {
        val octets = ip.split('.').map { it.toIntOrNull() ?: return false }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }

    /** SHA-256 of [text] as lowercase hex, so the settings file never holds the token itself. */
    fun sha256Hex(text: String): String = Sha256.hex(text.encodeToByteArray())

    /** Equal in time however much of the two matches, for codes and token hashes. */
    fun constantTimeEquals(a: String, b: String): Boolean {
        var diff = a.length xor b.length
        for (i in 0 until maxOf(a.length, b.length)) {
            diff = diff or ((a.getOrNull(i)?.code ?: 0) xor (b.getOrNull(i)?.code ?: 0))
        }
        return diff == 0
    }
}

/** What letting go of the control channel came to, as the app reports it to the handoff service. */
enum class HandoffRelease { RELEASED, ALREADY_FREE, NOT_QCY, UNKNOWN_DEVICE, BUSY }

/**
 * The app's side of a handoff, called on the server's thread: [release] starts letting go of the QCY
 * channel for [address] (null: the pair shown) and says what that means; [isFree] is asked until the
 * channel is really free, so the confirmation is never sent early; [status] is the PING answer's tail.
 */
interface HandoffControl {
    fun release(address: String?): Pair<HandoffRelease, String?>
    fun isFree(address: String?): Boolean
    fun status(): Pair<String?, Boolean>
}

/**
 * The handoff server and its kept state (code, token hash, paired phone) in the settings store.
 * Off until the user turns it on; [start] is also called at launch where it was left on.
 */
class HandoffService(
    private val store: TextStore,
    private val control: HandoffControl,
    private val onReleased: (String) -> Unit = {},
) {
    private val lock = PlatformLock()
    private var server: LanHandoffServer? = null
    private var badCodes = 0
    private var lockedUntilMs = 0L

    val running: Boolean get() = lock.withLock { server != null }

    /** The pairing code shown in Settings, minted and kept the first time it is asked for. */
    fun code(): String = lock.withLock {
        store.get(KEY_CODE)?.takeIf { it.length == 6 && it.all(Char::isDigit) } ?: mintCode().also { store.put(KEY_CODE, it) }
    }

    /** A new pairing code; the paired phone's token keeps working until it is revoked. */
    fun regenerateCode(): String = lock.withLock { mintCode().also { store.put(KEY_CODE, it) } }

    private fun mintCode(): String =
        (secureRandomBytes(4).fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) } and Int.MAX_VALUE)
            .rem(1_000_000).toString().padStart(6, '0')

    /** The paired phone's name, or null where no phone is paired (or it was revoked). */
    val pairedName: String? get() = store.get(KEY_NAME)?.takeIf { it.isNotBlank() && store.get(KEY_TOKEN).isNullOrBlank().not() }

    /** Forgets the paired phone: its token stops working at once. The code stays for a new pairing. */
    fun revoke() = lock.withLock {
        store.put(KEY_TOKEN, "")
        store.put(KEY_NAME, "")
    }

    /** Starts listening; false where the port could not be taken (another copy, a firewall prompt refused). */
    fun start(): Boolean = lock.withLock {
        if (server != null) return true
        code()
        val next = LanHandoffServer(HandoffProtocol.PORT) { peer, line -> handle(peer, line) }
        if (!next.start()) return false
        server = next
        true
    }

    fun stop() = lock.withLock {
        server?.stop()
        server = null
    }

    /** One request from [peerIp], answered as one line. Called on the server's thread. */
    internal fun handle(peerIp: String, line: String): String {
        if (!HandoffProtocol.isLanAddress(peerIp)) return "ERR NOT_LAN"
        return when (val request = HandoffProtocol.parse(line)) {
            null -> "ERR BAD_REQUEST"
            is HandoffProtocol.Request.Pair -> pair(request)
            is HandoffProtocol.Request.Ping ->
                if (!tokenOk(request.token)) "ERR BAD_TOKEN" else {
                    val (address, held) = control.status()
                    "OK PONG ${address ?: "-"} ${if (held) "held" else "free"}"
                }
            is HandoffProtocol.Request.Release -> release(request)
        }
    }

    private fun pair(request: HandoffProtocol.Request.Pair): String = lock.withLock {
        val now = Clock.System.now().toEpochMilliseconds()
        if (now < lockedUntilMs) return "ERR LOCKED"
        if (!HandoffProtocol.constantTimeEquals(request.code, code())) {
            if (++badCodes >= HandoffProtocol.MAX_BAD_CODES) {
                badCodes = 0
                lockedUntilMs = now + HandoffProtocol.LOCK_MS
                return "ERR LOCKED"
            }
            return "ERR BAD_CODE"
        }
        badCodes = 0
        val token = secureRandomBytes(32).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        store.put(KEY_TOKEN, HandoffProtocol.sha256Hex(token))
        store.put(KEY_NAME, request.phoneName.ifBlank { "Android" })
        "OK PAIRED $token"
    }

    private fun release(request: HandoffProtocol.Request.Release): String {
        if (!tokenOk(request.token)) return "ERR BAD_TOKEN"
        val (outcome, address) = control.release(request.address)
        return when (outcome) {
            HandoffRelease.NOT_QCY -> "ERR NOT_QCY"
            HandoffRelease.UNKNOWN_DEVICE -> "ERR UNKNOWN_DEVICE"
            HandoffRelease.BUSY -> "ERR BUSY"
            HandoffRelease.ALREADY_FREE -> "OK ALREADY_FREE ${address ?: "-"}"
            HandoffRelease.RELEASED -> {
                // Confirm only once the channel is really free, so the phone does not race the
                // earbuds still advertising for this computer; a channel that never frees is BUSY,
                // and the phone may ask again.
                val deadline = Clock.System.now().toEpochMilliseconds() + HandoffProtocol.RELEASE_WAIT_MS
                while (!control.isFree(address)) {
                    if (Clock.System.now().toEpochMilliseconds() >= deadline) return "ERR BUSY"
                    handoffSleepMs(100)
                }
                address?.let(onReleased)
                "OK RELEASED ${address ?: "-"}"
            }
        }
    }

    private fun tokenOk(token: String): Boolean {
        val kept = store.get(KEY_TOKEN)?.takeIf { it.isNotBlank() } ?: return false
        return HandoffProtocol.constantTimeEquals(HandoffProtocol.sha256Hex(token), kept)
    }

    private companion object {
        const val KEY_CODE = "handoff_code"
        const val KEY_TOKEN = "handoff_token_sha256"
        const val KEY_NAME = "handoff_phone_name"
    }
}

/**
 * The listening socket, one thread accepting and answering one line per connection. [handler] gets the
 * peer's IPv4 address and the request line and returns the answer line.
 */
expect class LanHandoffServer(port: Int, handler: (peerIp: String, line: String) -> String) {
    fun start(): Boolean
    fun stop()
}

/** Bytes from the system's own randomness, for the code and the token. */
expect fun secureRandomBytes(count: Int): ByteArray

/** Sleeps the calling (server) thread; the common code has no sleep of its own. */
expect fun handoffSleepMs(ms: Int)

/** This computer's private IPv4 addresses, for Settings to show where the phone should ask. */
expect fun localLanAddresses(): List<String>

/** SHA-256, written out: the common code has no digest of its own and the token must not be kept plain. */
internal object Sha256 {
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    fun hex(input: ByteArray): String {
        val h = intArrayOf(
            0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19,
        )
        val bitLength = input.size.toLong() * 8
        val padded = ByteArray(((input.size + 9 + 63) / 64) * 64)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bitLength shr (8 * i)).toByte()
        val w = IntArray(64)
        for (block in padded.indices step 64) {
            for (i in 0 until 16) {
                val j = block + i * 4
                w[i] = ((padded[j].toInt() and 0xFF) shl 24) or ((padded[j + 1].toInt() and 0xFF) shl 16) or
                    ((padded[j + 2].toInt() and 0xFF) shl 8) or (padded[j + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]
            var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = hh + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        return h.joinToString("") { it.toUInt().toString(16).padStart(8, '0') }
    }
}
