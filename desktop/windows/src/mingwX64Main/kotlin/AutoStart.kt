@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.get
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
import platform.windows.RRF_RT_REG_BINARY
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
 * still starts. There is one source of truth per scope: an all-users copy's entry is the installer's in HKLM and this
 * toggle neither writes nor claims it, and Windows' own StartupApproved state (the Task Manager switch) is honoured
 * and cleared when the entry is turned on here, so "on" in Sonin never means "disabled by Windows".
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

    private const val APPROVED_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run"

    /** True when Windows' StartupApproved switch has [name] turned off in [root] (first byte 3; 2 or absent is on). */
    private fun approvedOff(name: String, root: platform.windows.HKEY?): Boolean = memScoped {
        val buffer = allocArray<ByteVar>(64)
        val size = alloc<UIntVar>()
        size.value = 64u
        val r = RegGetValueW(root, APPROVED_KEY.wcstr.ptr, name.wcstr.ptr, RRF_RT_REG_BINARY.convert(), null, buffer, size.ptr)
        r == 0 && size.value > 0u && buffer[0].toInt() == 3
    }

    private fun deleteApproved(name: String) = memScoped {
        val key = alloc<platform.windows.HKEYVar>()
        if (RegOpenKeyExW(HKEY_CURRENT_USER, APPROVED_KEY.wcstr.ptr, 0u, KEY_SET_VALUE.convert(), key.ptr) == 0) {
            try { RegDeleteValueW(key.value, name.wcstr.ptr) } finally { RegCloseKey(key.value) }
        }
    }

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

    /**
     * True when the Run key starts this program and Windows has not switched it off: the value names
     * [programPath] and its StartupApproved state is not off. An entry left by an install elsewhere
     * does not count, and an all-users entry counts only for the all-users copy it starts.
     */
    fun isEnabled(programPath: String): Boolean {
        fun on(root: platform.windows.HKEY?): Boolean =
            (startsThis(readValue(VALUE_NAME, root), programPath) && !approvedOff(VALUE_NAME, root)) ||
                (startsThis(readValue(LEGACY_VALUE_NAME, root), programPath) && !approvedOff(LEGACY_VALUE_NAME, root))
        return on(HKEY_CURRENT_USER) || on(HKEY_LOCAL_MACHINE)
    }

    /**
     * Writes the Run entry for [programPath], or removes it. Removing an entry that is not there is not an error. Returns false
     * when the registry could not be changed, so the settings screen shows the entry's real state again.
     */
    fun setEnabled(enabled: Boolean, programPath: String): Boolean {
        if (InstallChannelWindows.isPackaged) return false
        // An all-users Run entry belongs to the installer and needs administrator approval to change.
        // The toggle is hidden for that copy; never pretend a per-user entry turned it on or off.
        if (InstallChannelWindows.channel == io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_ALL_USERS) return false
        if (!enabled && startsThisIn(HKEY_LOCAL_MACHINE, programPath)) return false
        return memScoped {
        val key = alloc<platform.windows.HKEYVar>()
        if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY.wcstr.ptr, 0u, KEY_SET_VALUE.convert(), key.ptr) != 0) return@memScoped false
        try {
            if (!enabled) {
                // Only this copy's entries go: another copy's Run value is not ours to remove.
                if (startsThis(readValue(VALUE_NAME), programPath)) RegDeleteValueW(key.value, VALUE_NAME.wcstr.ptr)
                if (startsThis(readValue(LEGACY_VALUE_NAME), programPath)) RegDeleteValueW(key.value, LEGACY_VALUE_NAME.wcstr.ptr)
                deleteApproved(VALUE_NAME)
                deleteApproved(LEGACY_VALUE_NAME)
                return@memScoped !startsThisIn(HKEY_CURRENT_USER, programPath)
            }
            val text = "\"$programPath\""
            val ok = RegSetValueExW(key.value, VALUE_NAME.wcstr.ptr, 0u, REG_SZ.convert(), text.wcstr.ptr.reinterpret(), ((text.length + 1) * 2).convert()) == 0
            if (ok) {
                RegDeleteValueW(key.value, LEGACY_VALUE_NAME.wcstr.ptr)
                // Turning it on here also turns Windows' own switch back on.
                deleteApproved(VALUE_NAME)
                deleteApproved(LEGACY_VALUE_NAME)
            }
            // Read back: a write Windows refused must not be reported as done.
            ok && startsThis(readValue(VALUE_NAME), programPath) && !approvedOff(VALUE_NAME, HKEY_CURRENT_USER)
        } finally {
            RegCloseKey(key.value)
        }
        }
    }
}
