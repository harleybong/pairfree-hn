@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.HKEY_CURRENT_USER
import platform.windows.HKEY_LOCAL_MACHINE
import platform.windows.KEY_SET_VALUE
import platform.windows.REG_SZ
import platform.windows.RRF_RT_REG_SZ
import platform.windows.RegCloseKey
import platform.windows.RegDeleteValueW
import platform.windows.RegGetValueW
import platform.windows.RegOpenKeyExW
import platform.windows.RegSetValueExW
import platform.windows.WCHARVar

/**
 * Starting Sonin with Windows: the Run key of the current user (`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`,
 * value `Sonin`; `PairFree` before the rename, migrated on first start), the same entry the installer offers (`desktop/installer/pairfree.iss`). A per-user install needs no
 * administrator, so the entry lives under HKCU, never HKLM. The value is the program's path in quotes, so a path with spaces
 * still starts.
 */
internal object AutoStart {
    private const val RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE_NAME = "Sonin"
    private const val LEGACY_VALUE_NAME = "PairFree"

    /** The value now in the Run key under [name], or null when there is none (or it could not be read). */
    private fun readValue(name: String = VALUE_NAME, root: platform.windows.HKEY? = HKEY_CURRENT_USER): String? = memScoped {
        val buffer = allocArray<WCHARVar>(4096)
        val size = alloc<UIntVar>()
        size.value = (4096u * 2u)
        val r = RegGetValueW(root, RUN_KEY.wcstr.ptr, name.wcstr.ptr, RRF_RT_REG_SZ.convert(), null, buffer, size.ptr)
        if (r == 0) buffer.toKString() else null
    }

    private fun startsThisIn(root: platform.windows.HKEY?, programPath: String): Boolean =
        startsThis(readValue(VALUE_NAME, root), programPath) || startsThis(readValue(LEGACY_VALUE_NAME, root), programPath)

    /** True when [value] starts this program, under its current or pre-rename file name, from [programPath]'s folder. */
    private fun startsThis(value: String?, programPath: String): Boolean {
        val path = value?.trim()?.removeSurrounding("\"") ?: return false
        if (path.equals(programPath, ignoreCase = true)) return true
        val folder = programPath.substringBeforeLast('\\', "")
        return folder.isNotEmpty() && path.equals("$folder\\PairFree.exe", ignoreCase = true)
    }

    /**
     * Moves a pre-rename Run entry to the Sonin name and file: when the legacy value starts this program, the
     * Sonin value takes over pointing at [programPath] and the legacy value goes. Called on every start; a
     * legacy entry pointing elsewhere (another install) is left alone.
     */
    fun migrate(programPath: String) {
        if (InstallChannelWindows.isPackaged) return
        if (!startsThis(readValue(LEGACY_VALUE_NAME), programPath)) return
        if (setEnabled(true, programPath)) deleteValue(LEGACY_VALUE_NAME)
    }

    private fun deleteValue(name: String) = memScoped {
        val key = alloc<platform.windows.HKEYVar>()
        if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY.wcstr.ptr, 0u, KEY_SET_VALUE.convert(), key.ptr) == 0) {
            try { RegDeleteValueW(key.value, name.wcstr.ptr) } finally { RegCloseKey(key.value) }
        }
    }

    /** True when the Run key starts this program: the value names [programPath]. An entry left by an older install elsewhere does not count. */
    fun isEnabled(programPath: String): Boolean =
        startsThisIn(HKEY_CURRENT_USER, programPath) || startsThisIn(HKEY_LOCAL_MACHINE, programPath)

    /**
     * Writes the Run entry for [programPath], or removes it. Removing an entry that is not there is not an error. Returns false
     * when the registry could not be changed, so the settings screen shows the entry's real state again.
     */
    fun setEnabled(enabled: Boolean, programPath: String): Boolean {
        if (InstallChannelWindows.isPackaged) return false
        // An all-users Run entry belongs to the installer and needs administrator approval to remove.
        // Do not pretend the per-user toggle turned it off.
        if (!enabled && startsThisIn(HKEY_LOCAL_MACHINE, programPath) && !startsThisIn(HKEY_CURRENT_USER, programPath)) return false
        return memScoped {
        val key = alloc<platform.windows.HKEYVar>()
        if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY.wcstr.ptr, 0u, KEY_SET_VALUE.convert(), key.ptr) != 0) return@memScoped false
        try {
            if (!enabled) {
                RegDeleteValueW(key.value, VALUE_NAME.wcstr.ptr)
                RegDeleteValueW(key.value, LEGACY_VALUE_NAME.wcstr.ptr)
                return@memScoped true
            }
            val text = "\"$programPath\""
            val ok = RegSetValueExW(key.value, VALUE_NAME.wcstr.ptr, 0u, REG_SZ.convert(), text.wcstr.ptr.reinterpret(), ((text.length + 1) * 2).convert()) == 0
            if (ok) RegDeleteValueW(key.value, LEGACY_VALUE_NAME.wcstr.ptr)
            ok
        } finally {
            RegCloseKey(key.value)
        }
        }
    }
}
