package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore

/** The LE side remembered from the last advert of one paired classic address, with the model it named. */
internal data class QcyRememberedLe(val leAddress: String, val vendorId: Int)

/**
 * The remembered QCY LE side in the app's settings, the desktop twin of Android's
 * QcyLeMemory: same key and same text, so a pair that stops advertising after a restart
 * is reached directly on either platform. An entry is only read back for the classic
 * address it was saved under, and forgetting writes an empty text, which reads as absent.
 */
internal class QcyLeMemoryStore(private val store: TextStore?) {
    fun load(classicAddress: String): QcyRememberedLe? {
        val parts = store?.get(key(classicAddress))?.split('|') ?: return null
        if (parts.size != 3) return null
        if (!parts[0].equals(classicAddress, ignoreCase = true)) return null
        if (!MAC.matches(parts[1])) return null
        val vendorId = parts[2].toIntOrNull(16)?.takeIf { it in 0..0xFFFF } ?: return null
        return QcyRememberedLe(parts[1].uppercase(), vendorId)
    }

    fun save(classicAddress: String, leAddress: String, vendorId: Int) {
        if (!MAC.matches(classicAddress) || !MAC.matches(leAddress) || vendorId !in 0..0xFFFF) return
        store?.put(key(classicAddress), classicAddress.uppercase() + "|" + leAddress.uppercase() + "|" + vendorId.toString(16))
    }

    fun forget(classicAddress: String) {
        store?.put(key(classicAddress), "")
    }

    private companion object {
        private val MAC = Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")
        fun key(classicAddress: String): String = "qcy_le_" + classicAddress.uppercase().replace(':', '_')
    }
}
