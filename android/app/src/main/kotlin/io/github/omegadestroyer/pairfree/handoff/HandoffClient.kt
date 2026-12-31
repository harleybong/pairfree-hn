package io.github.omegadestroyer.pairfree.handoff

import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The phone side of the local control handoff (desktop `Handoff.kt`, protocol
 * `SONIN-HANDOFF/1`): over the home network only, the phone asks the paired
 * computer to let go of a QCY pair's control channel so the phone can take it.
 *
 * One request per TCP connection to [PORT], one UTF-8 line each way:
 *
 *     SONIN-HANDOFF/1 PAIR <code> <phone-name>      -> OK PAIRED <token>
 *     SONIN-HANDOFF/1 RELEASE <token> <address|->   -> OK RELEASED <address>
 *     SONIN-HANDOFF/1 PING <token>                  -> OK PONG <address|-> <held|free>
 *
 * Errors are one line: `ERR BAD_REQUEST`, `ERR NOT_LAN`, `ERR BAD_CODE`,
 * `ERR LOCKED`, `ERR BAD_TOKEN`, `ERR NOT_QCY`, `ERR UNKNOWN_DEVICE` or
 * `ERR BUSY`; a channel the computer is not holding answers
 * `OK ALREADY_FREE <address>`. The host is a private IPv4 literal the user
 * typed from the computer's Settings: no DNS, no discovery, nothing leaves
 * the home network, and a public address is refused before any socket opens.
 */
object HandoffProtocol {
    const val PORT = 47831
    const val MAX_LINE = 512

    /** A private, loopback or link-local IPv4 literal, the same ranges the desktop accepts peers from. */
    fun isLanAddress(ip: String): Boolean {
        val octets = ip.trim().split('.').map { it.toIntOrNull() ?: return false }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
            (a == 169 && b == 254)
    }

    fun isBluetoothAddress(text: String): Boolean =
        text.length == 17 && text.withIndex().all { (i, c) ->
            if (i % 3 == 2) c == ':' else c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f'
        }

    fun pairLine(code: String, phoneName: String): String =
        "SONIN-HANDOFF/1 PAIR $code ${phoneName.replace(Regex("\\s+"), " ").trim().take(40)}".trim()

    fun pingLine(token: String): String = "SONIN-HANDOFF/1 PING $token"

    fun releaseLine(token: String, address: String?): String =
        "SONIN-HANDOFF/1 RELEASE $token ${address?.uppercase()?.takeIf(::isBluetoothAddress) ?: "-"}"

    /** What one answer line came to. [Error.code] is the desktop's word after `ERR`. */
    sealed interface Answer {
        data class Paired(val token: String) : Answer
        data class Pong(val address: String?, val held: Boolean) : Answer
        data class Released(val address: String?, val alreadyFree: Boolean) : Answer
        data class Error(val code: String) : Answer
    }

    /** One answer line, or null when it is not a well-formed version 1 answer. */
    fun parseAnswer(line: String?): Answer? {
        val trimmed = line?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_LINE) return null
        val parts = trimmed.split(' ')
        return when {
            parts.size == 2 && parts[0] == "ERR" -> Answer.Error(parts[1])
            parts.size == 3 && parts[0] == "OK" && parts[1] == "PAIRED" ->
                parts[2].takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                    ?.let(Answer::Paired)
            parts.size == 4 && parts[0] == "OK" && parts[1] == "PONG" && (parts[3] == "held" || parts[3] == "free") ->
                Answer.Pong(parts[2].takeIf { it != "-" }, held = parts[3] == "held")
            parts.size == 3 && parts[0] == "OK" && (parts[1] == "RELEASED" || parts[1] == "ALREADY_FREE") ->
                Answer.Released(parts[2].takeIf { it != "-" }, alreadyFree = parts[1] == "ALREADY_FREE")
            else -> null
        }
    }
}

/** What opening Sonin does when the paired computer holds the QCY control channel. */
enum class HandoffMode { ASK, AUTO, NEVER }

/**
 * The kept handoff state: the computer's home-network address, the token it
 * minted at pairing and the opening choice. The token lives only in the app's
 * private preferences (no backup, no export); the computer keeps just its
 * hash and can revoke it in its own Settings.
 */
class HandoffSettings(private val prefs: SharedPreferences) {
    var mode: HandoffMode
        get() = HandoffMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: HandoffMode.ASK
        set(value) = prefs.edit { putString(KEY_MODE, value.name) }

    val host: String? get() = prefs.getString(KEY_HOST, null)?.takeIf { HandoffProtocol.isLanAddress(it) }
    val token: String? get() = prefs.getString(KEY_TOKEN, null)?.takeIf { it.length == 64 }
    val paired: Boolean get() = host != null && token != null

    fun pairedWith(host: String, token: String) = prefs.edit {
        putString(KEY_HOST, host.trim())
        putString(KEY_TOKEN, token)
    }

    fun unpair() = prefs.edit {
        remove(KEY_HOST)
        remove(KEY_TOKEN)
    }

    private companion object {
        const val KEY_MODE = "handoff_mode"
        const val KEY_HOST = "handoff_host"
        const val KEY_TOKEN = "handoff_token"
    }
}

/**
 * One handoff request over a short-lived socket. Every call blocks, so callers
 * run it off the main thread; timeouts keep a computer that is off or has moved
 * address from holding the opening up. A null answer is unreachable, refused,
 * timed out or not speaking the protocol: the caller treats all four alike and
 * never retries in a loop.
 */
class HandoffClient(
    private val connectTimeoutMs: Int = 2_000,
    private val readTimeoutMs: Int = 6_000,
) {
    fun pair(host: String, code: String, phoneName: String): HandoffProtocol.Answer? =
        request(host, HandoffProtocol.pairLine(code, phoneName))

    fun ping(host: String, token: String): HandoffProtocol.Answer? =
        request(host, HandoffProtocol.pingLine(token))

    fun release(host: String, token: String, address: String?): HandoffProtocol.Answer? =
        request(host, HandoffProtocol.releaseLine(token, address))

    private fun request(host: String, line: String): HandoffProtocol.Answer? {
        val target = host.trim()
        // The computer is on the home network or the request does not happen:
        // a public address typed by mistake never gets a socket.
        if (!HandoffProtocol.isLanAddress(target)) return HandoffProtocol.Answer.Error("NOT_LAN")
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(target, HandoffProtocol.PORT), connectTimeoutMs)
                socket.soTimeout = readTimeoutMs
                socket.getOutputStream().write((line + "\n").toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                HandoffProtocol.parseAnswer(reader.readLine())
            }
        } catch (_: Exception) {
            null
        }
    }
}


/** What a manual "Resume control" press does next. Manual always asks the computer, even where
 * sound is on the computer (not this phone) or the opening mode is NEVER: the press is the word.
 * Without a paired computer it must say so, never silently try a channel the computer holds. */
enum class HandoffResumeAction { ASK_COMPUTER, NOT_PAIRED, BUSY }

object HandoffResume {
    fun decide(pairedComputer: Boolean, busy: Boolean): HandoffResumeAction = when {
        busy -> HandoffResumeAction.BUSY
        !pairedComputer -> HandoffResumeAction.NOT_PAIRED
        else -> HandoffResumeAction.ASK_COMPUTER
    }
}
