@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.shell.InstallChannel
import io.github.omegadestroyer.pairfree.shell.InstallChannels
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.HKEY_CURRENT_USER
import platform.windows.HKEY_LOCAL_MACHINE
import platform.windows.LoadLibraryW
import platform.windows.GetProcAddress
import platform.windows.RRF_RT_REG_SZ
import platform.windows.RegGetValueW
import platform.windows.WCHARVar

/**
 * Proves how this Windows copy was installed. A Store/MSIX copy has package identity; the GitHub
 * installer writes its chosen scope under Software\Sonin in HKCU (only me) or HKLM (all users),
 * together with the folder it installed into. The marker only counts for the copy in that folder:
 * a portable copy elsewhere, or a second install in the other scope, never inherits another copy's
 * scope or update route.
 */
internal object InstallChannelWindows {
    private const val APPMODEL_ERROR_NO_PACKAGE = 15700
    private const val ERROR_INSUFFICIENT_BUFFER = 122

    val channel: InstallChannel by lazy {
        InstallChannels.classify(hasPackageIdentity(), installerScope(SelfUpdate.programPath()), SelfUpdate.programPath())
    }

    val isPackaged: Boolean get() = channel == InstallChannel.MICROSOFT_STORE

    private fun hasPackageIdentity(): Boolean {
        val kernel32 = LoadLibraryW("kernel32.dll") ?: return false
        val proc = GetProcAddress(kernel32, "GetCurrentPackageFullName") ?: return false
        val getName: CPointer<CFunction<(CPointer<UIntVar>?, CPointer<WCHARVar>?) -> Int>> = proc.reinterpret()
        return memScoped {
            val length = alloc<UIntVar>()
            length.value = 0u
            val result = getName(length.ptr, null)
            result == ERROR_INSUFFICIENT_BUFFER && length.value > 0u && result != APPMODEL_ERROR_NO_PACKAGE
        }
    }

    private fun readMarker(root: platform.windows.HKEY?, name: String): String? = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        val size = alloc<UIntVar>()
        size.value = (1024u * 2u)
        val result = RegGetValueW(
            root,
            "Software\\Sonin".wcstr.ptr,
            name.wcstr.ptr,
            RRF_RT_REG_SZ.convert(),
            null,
            buffer,
            size.ptr,
        )
        if (result == 0) buffer.toKString() else null
    }

    /** The scope a hive's marker claims for the copy in [programPath]'s folder, or null when it is another copy's. */
    private fun scopeIn(root: platform.windows.HKEY?, programPath: String): String? {
        val scope = readMarker(root, "InstallScope") ?: return null
        val dir = readMarker(root, "InstallDir") ?: return null
        return if (sameFolder(dir, programPath.substringBeforeLast('\\', ""))) scope else null
    }

    private fun installerScope(programPath: String): String? {
        val programFiles = listOf("C:\\Program Files\\", "C:\\Program Files (x86)\\")
        val looksAllUsers = programFiles.any { programPath.startsWith(it, ignoreCase = true) } &&
            !programPath.contains("\\WindowsApps\\", ignoreCase = true)
        // Both markers are tied to their folder, so trying the likelier hive first can no longer pick
        // up the other install's scope: only this folder's marker answers.
        return if (looksAllUsers) scopeIn(HKEY_LOCAL_MACHINE, programPath) ?: scopeIn(HKEY_CURRENT_USER, programPath)
        else scopeIn(HKEY_CURRENT_USER, programPath) ?: scopeIn(HKEY_LOCAL_MACHINE, programPath)
    }
}

/** True when two folder paths name the same folder, however they are written. */
internal fun sameFolder(a: String, b: String): Boolean {
    fun normalize(path: String) = path.trim().trim('"').replace('/', '\\').trimEnd('\\')
    val left = normalize(a)
    val right = normalize(b)
    return left.isNotEmpty() && left.equals(right, ignoreCase = true)
}

/** True for a Microsoft Store/MSIX copy, whose program folder and update route belong to Windows. */
fun isMicrosoftStoreInstall(): Boolean = InstallChannelWindows.isPackaged
