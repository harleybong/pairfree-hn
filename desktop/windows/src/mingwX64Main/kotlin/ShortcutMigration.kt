@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.windows.CoCreateInstance
import platform.windows.CoInitializeEx
import platform.windows.DeleteFileW
import platform.windows.GetEnvironmentVariableW
import platform.windows.WCHARVar

/**
 * Shortcut migration from the pre-rename name. An in-app update only swaps the exe, so a desktop or Start Menu
 * shortcut still called PairFree-HN or PairFree, with the old icon, survives it. On start, when such a shortcut
 * exists, a Sonin shortcut pointing at this program with its own icon replaces it in the same folder. No old
 * shortcut, nothing is created, so a user who never wanted one does not get one.
 */
internal object ShortcutMigration {
    private const val CLSID_SHELL_LINK = "00021401-0000-0000-C000-000000000046"
    private const val IID_SHELL_LINK_W = "000214F9-0000-0000-C000-000000000046"
    private const val IID_PERSIST_FILE = "0000010B-0000-0000-C000-000000000046"
    private const val CLSCTX_INPROC_SERVER = 1

    private fun env(name: String): String? = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        val n = GetEnvironmentVariableW(name, buffer, 1024u)
        if (n == 0u || n >= 1024u) null else buffer.toKString()
    }

    private fun createShortcut(linkPath: String, target: String): Boolean = memScoped {
        CoInitializeEx(null, 2u /* COINIT_APARTMENTTHREADED */)
        val created = alloc<COpaquePointerVar>()
        val hr = comGuid(CLSID_SHELL_LINK).usePinned { clsid ->
            comGuid(IID_SHELL_LINK_W).usePinned { iid ->
                CoCreateInstance(clsid.addressOf(0).reinterpret(), null, CLSCTX_INPROC_SERVER.toUInt(), iid.addressOf(0).reinterpret(), created.ptr)
            }
        }
        val link = created.value
        if (hr != 0 || link == null) return@memScoped false
        try {
            val folder = target.substringBeforeLast('\\', ".")
            // IShellLinkW: SetPath 20, SetWorkingDirectory 9, SetDescription 7, SetIconLocation 17.
            comSlot(link, 20).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?) -> Int>>()(link, target.wcstr.ptr)
            comSlot(link, 9).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?) -> Int>>()(link, folder.wcstr.ptr)
            comSlot(link, 7).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?) -> Int>>()(link, "Sonin".wcstr.ptr)
            comSlot(link, 17).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?, Int) -> Int>>()(link, target.wcstr.ptr, 0)
            val file = comQuery(link, IID_PERSIST_FILE) ?: return@memScoped false
            try {
                // IPersistFile Save is slot 6.
                comSlot(file, 6).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?, Int) -> Int>>()(file, linkPath.wcstr.ptr, 1) == 0
            } finally {
                comRelease(file)
            }
        } finally {
            comRelease(link)
        }
    }

    fun migrate(programPath: String) {
        val folders = listOfNotNull(
            env("USERPROFILE")?.let { "$it\\Desktop" },
            env("APPDATA")?.let { "$it\\Microsoft\\Windows\\Start Menu\\Programs" },
            env("APPDATA")?.let { "$it\\Microsoft\\Windows\\Start Menu\\Programs\\PairFree-HN" },
            env("APPDATA")?.let { "$it\\Microsoft\\Windows\\Start Menu\\Programs\\PairFree" },
        )
        for (folder in folders) {
            val old = listOf("PairFree-HN.lnk", "PairFree.lnk").map { "$folder\\$it" }.filter { SystemFileSystem.exists(Path(it)) }
            if (old.isEmpty()) continue
            val sonin = "$folder\\Sonin.lnk"
            if (SystemFileSystem.exists(Path(sonin)) || createShortcut(sonin, programPath)) {
                old.forEach { DeleteFileW(it) }
            }
        }
    }
}

/** Replaces pre-rename desktop and Start Menu shortcuts with a Sonin shortcut. Called when the program starts. */
fun migrateShortcuts() = ShortcutMigration.migrate(SelfUpdate.programPath())
