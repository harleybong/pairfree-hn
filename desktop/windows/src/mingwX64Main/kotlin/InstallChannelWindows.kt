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
 * installer writes its chosen scope under Software\Sonin in HKCU (only me) or HKLM (all users).
 * The marker is read from the hive that matches the program path first, then the other hive, so an
 * explicit second install in the other scope cannot silently change this copy's update route.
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

    private fun readScope(root: platform.windows.HKEY?): String? = memScoped {
        val buffer = allocArray<WCHARVar>(64)
        val size = alloc<UIntVar>()
        size.value = (64u * 2u)
        val result = RegGetValueW(
            root,
            "Software\\Sonin".wcstr.ptr,
            "InstallScope".wcstr.ptr,
            RRF_RT_REG_SZ.convert(),
            null,
            buffer,
            size.ptr,
        )
        if (result == 0) buffer.toKString() else null
    }

    private fun installerScope(programPath: String): String? {
        val programFiles = listOf("C:\\Program Files\\", "C:\\Program Files (x86)\\")
        val looksAllUsers = programFiles.any { programPath.startsWith(it, ignoreCase = true) } &&
            !programPath.contains("\\WindowsApps\\", ignoreCase = true)
        return if (looksAllUsers) readScope(HKEY_LOCAL_MACHINE) ?: readScope(HKEY_CURRENT_USER)
        else readScope(HKEY_CURRENT_USER) ?: readScope(HKEY_LOCAL_MACHINE)
    }
}

/** True for a Microsoft Store/MSIX copy, whose program folder and update route belong to Windows. */
fun isMicrosoftStoreInstall(): Boolean = InstallChannelWindows.isPackaged
