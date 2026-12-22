package io.github.omegadestroyer.pairfree.brands

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The QCY firmware check, as QCY Audio does it (read from the official package, 2026-12-22): a POST to
 * `earphoneoOta/findEarphoneoOta` on QCY's server with the model (the vendor id) and the current firmware
 * version. The official app also sends the earbuds' MAC addresses; Sonin sends them empty, which the server
 * answers the same, so no device address leaves the phone or computer, and no account is needed. The answer
 * names a newer version or is empty when the current one is the latest. Sonin only ever shows the result:
 * updating stays in QCY Audio, and the firmware file the answer also names is never downloaded.
 */
public object QcyFirmware {
    public const val URL: String = "https://qcyaudio.qcy.com/earphoneoOta/findEarphoneoOta"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The request body for [vendorId] running [current], with no device address in it. */
    public fun requestBody(vendorId: Int, current: String): String =
        """{"firmwareVersion":"$current","modelId":"$vendorId","classMac":"","otherMac":""}"""

    /** What the server answered: a newer version, none, or an answer Sonin could not read. */
    public sealed interface Result {
        public data class Newer(val version: String) : Result
        public data object UpToDate : Result
        public data object Failed : Result
    }

    /** Reads the server's answer for a check made with [current] as the running version. */
    public fun parse(text: String?, current: String): Result {
        val root = try {
            text?.let { json.parseToJsonElement(it) as? JsonObject }
        } catch (_: Exception) {
            null
        } ?: return Result.Failed
        if ((root["code"] as? JsonPrimitive)?.contentOrNull != "200") return Result.Failed
        val data = root["data"] as? JsonObject ?: return Result.UpToDate
        val latest = (data["currentVersion"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return Result.Failed
        return if (isNewer(latest, current)) Result.Newer(latest) else Result.UpToDate
    }

    /** True when version [latest] is newer than [current], both dotted numbers. */
    public fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
