@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.linux.gio.G_BUS_TYPE_SYSTEM
import io.github.omegadestroyer.pairfree.linux.gio.G_DBUS_CALL_FLAGS_NONE
import io.github.omegadestroyer.pairfree.linux.gio.GError
import io.github.omegadestroyer.pairfree.linux.gio.GVariant
import io.github.omegadestroyer.pairfree.linux.gio.g_bus_get_sync
import io.github.omegadestroyer.pairfree.linux.gio.g_dbus_connection_call_sync
import io.github.omegadestroyer.pairfree.linux.gio.g_error_free
import io.github.omegadestroyer.pairfree.linux.gio.g_object_unref
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_boolean
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_child_value
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_string
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_iter_free
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_iter_new
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_iter_next_value
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_lookup_value
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_object_path
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_new_tuple
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_n_children
import io.github.omegadestroyer.pairfree.linux.gio.g_variant_unref
import io.github.omegadestroyer.pairfree.protocol.Identify
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.set
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.io.IOException

internal data class BluezDeviceRecord(
    val address: String,
    val name: String,
    val paired: Boolean,
    val icon: String?,
    val uuids: List<String>,
    /** BlueZ's Connected property: this computer has the device connected, for sound where it is an audio device. */
    val connected: Boolean = false,
    /** The device's BlueZ object path, for Adapter1.RemoveDevice when the user forgets it. */
    val path: String = "",
)

/** What one BlueZ ObjectManager reply says: the devices it knows, whether an adapter is powered on, and the adapters' paths. */
internal data class BluezSnapshot(val devices: List<BluezDeviceRecord>, val powered: Boolean, val adapters: List<String> = emptyList())

internal fun BluezDeviceRecord.toPaired(): Paired? {
    if (!paired) return null
    val audio = icon?.startsWith("audio-") == true || uuids.any { it.lowercase() in audioServiceUuids }
    if (!audio) return null
    val maker = Identify.maker(name, uuids) ?: return null
    return Brands[maker].paired(address, name, uuids)
}

class LinuxBluetooth {
    fun pairedEarbuds(): List<Paired> = pairedEarbudsAndSound().first

    companion object {
        /** The last identified earbuds and the BlueZ list they came from, so unchanged pairings are not identified again every refresh. */
        @kotlin.concurrent.Volatile
        private var cache: Pair<List<String>, List<Paired>>? = null
    }

    /**
     * The paired earbuds PairFree can control and, beside them, the addresses BlueZ has connected. One read
     * answers both, so the app can show a known pair connected for sound with its control released without
     * opening or holding any channel to find out.
     */
    fun pairedEarbudsAndSound(): Pair<List<Paired>, Set<String>> {
        val records = readBluez().devices
        // Connected is left out on purpose: sound is read fresh below, only the identification is cached.
        val fingerprint = records.map {
            listOf(it.address, it.name, it.paired.toString(), it.icon.orEmpty(), it.uuids.joinToString(",")).joinToString("|")
        }
        val earbuds = cache?.takeIf { it.first == fingerprint }?.second
            ?: records.mapNotNull(BluezDeviceRecord::toPaired).sortedBy { it.name }.also { cache = fingerprint to it }
        val known = earbuds.map { it.address.lowercase() }.toSet()
        val sound = records.filter { it.connected && it.address.lowercase() in known }.map { it.address }.toSet()
        return earbuds to sound
    }

    /**
     * Forgets the pairing at [address] through BlueZ's Adapter1.RemoveDevice, so the earbuds leave
     * the paired list and must be paired again to come back. False where BlueZ does not know them
     * or refuses.
     */
    fun forget(address: String): Boolean {
        val snapshot = try {
            readBluez()
        } catch (_: IOException) {
            return false
        }
        val device = snapshot.devices.firstOrNull { it.address.equals(address, ignoreCase = true) } ?: return false
        if (device.path.isEmpty()) return false
        // The adapter that owns the device: its path is the device path's parent.
        val adapter = snapshot.adapters.firstOrNull { device.path.startsWith("$it/") }
            ?: snapshot.adapters.firstOrNull() ?: return false
        return memScoped {
            val error = alloc<CPointerVar<GError>>()
            error.value = null
            val connection = g_bus_get_sync(G_BUS_TYPE_SYSTEM, null, error.ptr)
                ?: run { error.value?.let { g_error_free(it) }; return@memScoped false }
            val arguments = allocArray<CPointerVar<GVariant>>(1)
            arguments[0] = g_variant_new_object_path(device.path)
            val reply = g_dbus_connection_call_sync(
                connection,
                "org.bluez".cstr,
                adapter.cstr,
                "org.bluez.Adapter1".cstr,
                "RemoveDevice".cstr,
                g_variant_new_tuple(arguments, 1u),
                null,
                G_DBUS_CALL_FLAGS_NONE,
                10_000,
                null,
                error.ptr,
            )
            g_object_unref(connection)
            if (reply == null) {
                error.value?.let { g_error_free(it) }
                false
            } else {
                g_variant_unref(reply)
                cache = null
                true
            }
        }
    }
}

private val audioServiceUuids = setOf(
    "0000110a-0000-1000-8000-00805f9b34fb",
    "0000110b-0000-1000-8000-00805f9b34fb",
    "00001108-0000-1000-8000-00805f9b34fb",
    "0000111e-0000-1000-8000-00805f9b34fb",
)

private fun readBluez(): BluezSnapshot = memScoped {
    val error = alloc<CPointerVar<GError>>()
    error.value = null

    val connection = g_bus_get_sync(G_BUS_TYPE_SYSTEM, null, error.ptr)
        ?: throw dbusFailure(error.value, "could not connect to the system D-Bus")

    val objects = g_dbus_connection_call_sync(
        connection,
        "org.bluez".cstr,
        "/".cstr,
        "org.freedesktop.DBus.ObjectManager".cstr,
        "GetManagedObjects".cstr,
        g_variant_new("()".cstr),
        null,
        G_DBUS_CALL_FLAGS_NONE,
        5_000,
        null,
        error.ptr,
    ) ?: run {
        val failure = dbusFailure(error.value, "could not enumerate BlueZ objects")
        g_object_unref(connection)
        throw failure
    }

    try {
        val managedObjects = g_variant_get_child_value(objects, 0uL)
            ?: throw IOException("BlueZ returned an invalid ObjectManager reply")
        try {
            val iterator = g_variant_iter_new(managedObjects)
                ?: throw IOException("BlueZ returned an invalid object list")
            try {
                val devices = mutableListOf<BluezDeviceRecord>()
                val adapters = mutableListOf<String>()
                var powered = false
                while (true) {
                    val entry = g_variant_iter_next_value(iterator) ?: break
                    try {
                        val objectPath = g_variant_get_child_value(entry, 0uL)
                        val path = objectPath?.let {
                            io.github.omegadestroyer.pairfree.linux.gio.g_variant_get_string(it, null)?.toKString()
                        }.orEmpty()
                        objectPath?.let { g_variant_unref(it) }
                        val interfaces = g_variant_get_child_value(entry, 1uL)
                        try {
                            g_variant_lookup_value(interfaces, "org.bluez.Device1".cstr, null)?.let { properties ->
                                try {
                                    deviceRecord(properties)?.copy(path = path)?.let(devices::add)
                                } finally {
                                    g_variant_unref(properties)
                                }
                            }
                            g_variant_lookup_value(interfaces, "org.bluez.Adapter1".cstr, null)?.let { adapter ->
                                try {
                                    if (path.isNotEmpty()) adapters += path
                                    if (booleanProperty(adapter, "Powered")) powered = true
                                } finally {
                                    g_variant_unref(adapter)
                                }
                            }
                        } finally {
                            g_variant_unref(interfaces)
                        }
                    } finally {
                        g_variant_unref(entry)
                    }
                }
                BluezSnapshot(devices, powered, adapters)
            } finally {
                g_variant_iter_free(iterator)
            }
        } finally {
            g_variant_unref(managedObjects)
        }
    } finally {
        g_variant_unref(objects)
        g_object_unref(connection)
    }
}

/** True when a Bluetooth adapter is present and switched on; no adapter or an unreachable BlueZ reads as off. */
internal fun bluezPowered(): Boolean = try {
    readBluez().powered
} catch (_: IOException) {
    false
}

private fun deviceRecord(properties: CPointer<GVariant>): BluezDeviceRecord? {
    val address = stringProperty(properties, "Address") ?: return null
    val name = stringProperty(properties, "Name")?.takeIf(String::isNotBlank)
        ?: stringProperty(properties, "Alias")?.takeIf(String::isNotBlank)
        ?: address
    return BluezDeviceRecord(
        address = address,
        name = name,
        paired = booleanProperty(properties, "Paired"),
        connected = booleanProperty(properties, "Connected"),
        icon = stringProperty(properties, "Icon"),
        uuids = stringArrayProperty(properties, "UUIDs"),
    )
}

internal fun stringProperty(properties: CPointer<GVariant>, name: String): String? {
    val value = g_variant_lookup_value(properties, name.cstr, null) ?: return null
    return try {
        g_variant_get_string(value, null)?.toKString()
    } finally {
        g_variant_unref(value)
    }
}

internal fun booleanProperty(properties: CPointer<GVariant>, name: String): Boolean {
    val value = g_variant_lookup_value(properties, name.cstr, null) ?: return false
    return try {
        g_variant_get_boolean(value) != 0
    } finally {
        g_variant_unref(value)
    }
}

private fun stringArrayProperty(properties: CPointer<GVariant>, name: String): List<String> {
    val value = g_variant_lookup_value(properties, name.cstr, null) ?: return emptyList()
    try {
        return buildList {
            var index = 0uL
            val count = g_variant_n_children(value)
            while (index < count) {
                val child = g_variant_get_child_value(value, index)
                try {
                    g_variant_get_string(child, null)?.toKString()?.let(::add)
                } finally {
                    g_variant_unref(child)
                }
                index++
            }
        }
    } finally {
        g_variant_unref(value)
    }
}

internal fun dbusFailure(error: CPointer<GError>?, fallback: String): IOException {
    val message = error?.pointed?.message?.toKString() ?: fallback
    error?.let(::g_error_free)
    return IOException(message)
}
