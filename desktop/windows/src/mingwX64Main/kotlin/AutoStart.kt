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
 * Starting PairFree with Windows: the Run key of the current user (`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`,
 * value `PairFree`), the same entry the installer offers (`desktop/installer/pairfree.iss`). A per-user install needs no
 * administrator, so the entry lives under HKCU, never HKLM. The value is the program's path in quotes, so a path with spaces
 * still starts.
 */
internal object AutoStart {
    private const val RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE_NAME = "PairFree"

    /** The value now in the Run key, or null when there is none (or it could not be read). */
    private fun readValue(): String? = memScoped {
        val buffer = allocArray<WCHARVar>(4096)
        val size = alloc<UIntVar>()
        size.value = (4096u * 2u)
        val r = RegGetValueW(HKEY_CURRENT_USER, RUN_KEY.wcstr.ptr, VALUE_NAME.wcstr.ptr, RRF_RT_REG_SZ.convert(), null, buffer, size.ptr)
        if (r == 0) buffer.toKString() else null
    }

    /** True when the Run key starts this program: the value names [programPath]. An entry left by an older install elsewhere does not count. */
    fun isEnabled(programPath: String): Boolean {
        val current = readValue() ?: return false
        return current.trim().removeSurrounding("\"").equals(programPath, ignoreCase = true)
    }

    /**
     * Writes the Run entry for [programPath], or removes it. Removing an entry that is not there is not an error. Returns false
     * when the registry could not be changed, so the settings screen shows the entry's real state again.
     */
    fun setEnabled(enabled: Boolean, programPath: String): Boolean = memScoped {
        val key = alloc<platform.windows.HKEYVar>()
        if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY.wcstr.ptr, 0u, KEY_SET_VALUE.convert(), key.ptr) != 0) return@memScoped false
        try {
            if (!enabled) {
                RegDeleteValueW(key.value, VALUE_NAME.wcstr.ptr)
                return@memScoped true
            }
            val text = "\"$programPath\""
            RegSetValueExW(key.value, VALUE_NAME.wcstr.ptr, 0u, REG_SZ.convert(), text.wcstr.ptr.reinterpret(), ((text.length + 1) * 2).convert()) == 0
        } finally {
            RegCloseKey(key.value)
        }
    }
}
