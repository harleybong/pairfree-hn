package io.github.omegadestroyer.pairfree.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.SharedPreferences
import androidx.annotation.RequiresPermission
import androidx.core.content.edit
import io.github.omegadestroyer.pairfree.brands.QcyScanTiming
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvert
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/**
 * Finds the Bluetooth LE side of paired QCY earbuds (docs/qcy/PROTOCOL.md section 2): QCY's app scans for
 * adverts under QCY's company id, reads each one's classic addresses, and connects over LE to the device
 * whose advert carries the paired address. The advert also names the model (its vendor id). The scan lasts
 * at most [SCAN_MS] a cycle; the LE address of an advert with batteries is remembered per pair ([QcyLeMemory])
 * so a pair that stops advertising can still be reached directly. It needs BLUETOOTH_SCAN, which PairFree asks for only when the user
 * opens QCY earbuds, and declares it is never used for location.
 */
class QcyFinder(
    private val adapter: BluetoothAdapter,
    private val log: ((String) -> Unit)? = null,
    private val company: Int = QcyWire.COMPANY,
    private val memory: QcyLeMemory? = null,
) {
    /** The earbuds' LE side and their advert; [remembered] when no advert came and the LE side is the remembered one. */
    data class Found(val device: BluetoothDevice, val advert: QcyAdvert, val remembered: Boolean = false)

    /**
     * Finds the earbuds by advert, repeating the scan once when nothing answers, as QCY's app restarts
     * its scan about every 20 s. When no advert comes at all, which happens after the earbuds restart
     * for game mode while audio and QCY's app still work, the LE address remembered from the last advert
     * of this same pair is tried directly, as QCY's app reconnects to the address it knows.
     */
    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT])
    suspend fun find(address: String, maxCycles: Int = SCAN_CYCLES, includeRemembered: Boolean = true): Found? {
        val remembered = if (includeRemembered) memory?.load(address) else null
        val cycles = if (includeRemembered && remembered == null) maxCycles.coerceAtLeast(1) else 1
        repeat(cycles) { cycle ->
            // With a remembered side the scan is short: an advertising pair is seen well
            // inside it, and the remembered side is tried right after (QcyScanTiming).
            scanOnce(address, if (includeRemembered && remembered == null) SCAN_MS else QcyScanTiming.REMEMBERED_SCAN_MS)?.let { found ->
                if (found.advert.hasBattery) memory?.save(address, found.device.address, found.advert.vendorId)
                return found
            }
            if (cycle + 1 < cycles) log?.invoke("no advert yet, scanning again")
        }
        if (remembered != null) {
            log?.invoke("no advert, trying the remembered LE address of this pair")
            val advert = QcyAdvert(remembered.vendorId, address, address, null, null, null)
            return Found(adapter.getRemoteDevice(remembered.leAddress), advert, remembered = true)
        }
        return null
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT])
    private suspend fun scanOnce(address: String, timeoutMs: Long): Found? {
        val scanner = adapter.bluetoothLeScanner ?: return null
        val result = CompletableDeferred<Found?>()
        // An advert without batteries is kept only in case no other comes (QcyAdvert.hasBattery); the senders are counted for the report.
        var withoutBattery: Found? = null
        var withoutBatteryAt: kotlin.time.TimeMark? = null
        val senders = HashSet<String>()
        // What the scan saw besides the matching adverts, for the report: a "found nothing" cannot otherwise tell no adverts at all from adverts of another address (issue #131).
        val seenSenders = HashSet<String>()
        val sizes = sortedSetOf<Int>()
        val vendors = sortedSetOf<Int>()
        var adverts = 0
        var unreadable = 0
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, scan: ScanResult) {
                val data = scan.scanRecord?.getManufacturerSpecificData(company) ?: return
                val advert = QcyAdvert.parse(data)
                synchronized(senders) {
                    adverts++
                    seenSenders.add(scan.device.address)
                    sizes.add(data.size)
                    if (advert == null) unreadable++ else vendors.add(advert.vendorId)
                }
                if (advert == null || !advert.matches(address)) return
                synchronized(senders) {
                    if (senders.add(scan.device.address) && !advert.hasBattery) log?.invoke("advert without batteries (earbuds in their case?), looking for another")
                    if (advert.hasBattery) result.complete(Found(scan.device, advert))
                    else if (withoutBattery == null) {
                        withoutBattery = Found(scan.device, advert)
                        withoutBatteryAt = TimeSource.Monotonic.markNow()
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                log?.invoke("scan failed: $errorCode")
                result.complete(null)
            }
        }
        val filters = listOf(ScanFilter.Builder().setManufacturerData(company, ByteArray(0), ByteArray(0)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        log?.invoke("scanning for QCY earbuds")
        scanner.startScan(filters, settings, callback)
        return try {
            // The full cycle, cut short once an advert without batteries has had its
            // grace for a better one (QcyScanTiming).
            val started = TimeSource.Monotonic.markNow()
            var found: Found? = null
            while (found == null) {
                val elapsed = started.elapsedNow().inWholeMilliseconds
                if (elapsed >= timeoutMs) break
                val graceLeft = synchronized(senders) {
                    withoutBatteryAt?.let { QcyScanTiming.WITHOUT_BATTERY_GRACE_MS - it.elapsedNow().inWholeMilliseconds }
                }
                if (graceLeft != null && graceLeft <= 0) break
                val slice = minOf(timeoutMs - elapsed, graceLeft ?: Long.MAX_VALUE)
                found = withTimeoutOrNull(slice) { result.await() }
                if (result.isCompleted) break
                if (found == null && graceLeft == null && started.elapsedNow().inWholeMilliseconds < timeoutMs) {
                    // The slice was the whole remaining cycle; nothing more to wait for.
                    break
                }
            }
            found ?: synchronized(senders) { withoutBattery }
        } finally {
            try {
                scanner.stopScan(callback)
            } catch (_: IllegalStateException) {
                // Bluetooth went off meanwhile.
            }
        }.also {
            val from = synchronized(senders) { senders.size }
            log?.invoke(
                if (it == null) synchronized(senders) {
                    if (adverts == 0) "scan found nothing: no advert under QCY's company id at all"
                    else "scan found nothing for this pair: $adverts adverts under QCY's company id from ${seenSenders.size} sender${if (seenSenders.size == 1) "" else "s"}, sizes $sizes, vendor ids $vendors, $unreadable unreadable, none with the paired address"
                }
                else "scan found vendor id ${it.advert.vendorId}, ${if (it.advert.hasBattery) "with" else "without"} batteries ($from sender${if (from == 1) "" else "s"} of its adverts)",
            )
        }
    }

    companion object {
        /** QCY's app scans without a break and restarts its scan about every 20 s; ours ends as soon as the paired earbuds are found. */
        const val SCAN_MS = QcyScanTiming.CYCLE_MS

        /** Scan cycles before giving up when no LE address is remembered yet; bounded, and only while the screen is open. */
        const val SCAN_CYCLES = 2
    }
}

/** The LE side remembered from the last advert of one paired classic address, with the model it named. */
data class QcyRememberedLe(val leAddress: String, val vendorId: Int)

/**
 * Remembers, per paired classic address, the LE address and vendor id of the last advert with
 * batteries, in the app's settings file. After a restart for game mode the earbuds may stop
 * advertising while audio keeps working; QCY's app then reconnects to the LE address it knows,
 * and [QcyFinder] does the same with what is kept here. A remembered entry is only ever read
 * back for the classic address it was saved under.
 */
class QcyLeMemory(private val prefs: SharedPreferences) {
    fun load(classicAddress: String): QcyRememberedLe? =
        QcyLeMemoryCodec.decode(prefs.getString(QcyLeMemoryCodec.key(classicAddress), null), classicAddress)

    fun save(classicAddress: String, leAddress: String, vendorId: Int) {
        val value = QcyLeMemoryCodec.encode(classicAddress, leAddress, vendorId) ?: return
        prefs.edit { putString(QcyLeMemoryCodec.key(classicAddress), value) }
    }

    /** Drops the entry for [classicAddress] after the remembered LE side did not answer, so it is not tried again. */
    fun forget(classicAddress: String) {
        prefs.edit { remove(QcyLeMemoryCodec.key(classicAddress)) }
    }
}

/** The remembered entry as text: classic address, LE address and vendor id, checked on the way back. */
object QcyLeMemoryCodec {
    private val MAC = Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")

    fun key(classicAddress: String): String = "qcy_le_" + classicAddress.uppercase().replace(':', '_')

    fun encode(classicAddress: String, leAddress: String, vendorId: Int): String? {
        if (!MAC.matches(classicAddress) || !MAC.matches(leAddress) || vendorId !in 0..0xFFFF) return null
        return classicAddress.uppercase() + "|" + leAddress.uppercase() + "|" + vendorId.toString(16)
    }

    /** The entry for [classicAddress], or null when it is missing, malformed, or saved for another pair. */
    fun decode(value: String?, classicAddress: String): QcyRememberedLe? {
        val parts = value?.split('|') ?: return null
        if (parts.size != 3) return null
        if (!parts[0].equals(classicAddress, ignoreCase = true)) return null
        if (!MAC.matches(parts[1])) return null
        val vendorId = parts[2].toIntOrNull(16)?.takeIf { it in 0..0xFFFF } ?: return null
        return QcyRememberedLe(parts[1].uppercase(), vendorId)
    }
}
