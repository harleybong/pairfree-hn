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
import platform.windows.RemoveDirectoryW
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

    /** Where a shortcut points, or null when it cannot be read. */
    private fun shortcutTarget(linkPath: String): String? = memScoped {
        CoInitializeEx(null, 2u /* COINIT_APARTMENTTHREADED */)
        val created = alloc<COpaquePointerVar>()
        val hr = comGuid(CLSID_SHELL_LINK).usePinned { clsid ->
            comGuid(IID_SHELL_LINK_W).usePinned { iid ->
                CoCreateInstance(clsid.addressOf(0).reinterpret(), null, CLSCTX_INPROC_SERVER.toUInt(), iid.addressOf(0).reinterpret(), created.ptr)
            }
        }
        val link = created.value
        if (hr != 0 || link == null) return@memScoped null
        try {
            val file = comQuery(link, IID_PERSIST_FILE) ?: return@memScoped null
            try {
                // IPersistFile Load is slot 5.
                if (comSlot(file, 5).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?, UInt) -> Int>>()(file, linkPath.wcstr.ptr, 0u) != 0) {
                    return@memScoped null
                }
            } finally {
                comRelease(file)
            }
            // IShellLinkW GetPath is slot 3.
            val buffer = allocArray<WCHARVar>(1024)
            val ok = comSlot(link, 3).reinterpret<CFunction<(Com?, kotlinx.cinterop.CPointer<WCHARVar>?, Int, COpaquePointerVar?, UInt) -> Int>>()(
                link, buffer, 1024, null, 0u,
            ) == 0
            if (ok) buffer.toKString().takeIf(String::isNotEmpty) else null
        } finally {
            comRelease(link)
        }
    }

    /** True when [linkPath] is this copy's shortcut: it points at this program, under either name, in this folder. */
    private fun isOurs(linkPath: String, programPath: String): Boolean {
        val target = shortcutTarget(linkPath) ?: return false
        val folder = programPath.substringBeforeLast('\\', "")
        return target.equals(programPath, ignoreCase = true) ||
            target.equals("$folder\\PairFree.exe", ignoreCase = true)
    }

    fun migrate(programPath: String) {
        val programs = env("APPDATA")?.let { "$it\\Microsoft\\Windows\\Start Menu\\Programs" }
        val desktop = env("USERPROFILE")?.let { "$it\\Desktop" }
        // Desktop and the Start Menu root: an old shortcut of this copy becomes Sonin.lnk beside it.
        for (folder in listOfNotNull(desktop, programs)) {
            val old = listOf("PairFree-HN.lnk", "PairFree.lnk").map { "$folder\\$it" }
                .filter { SystemFileSystem.exists(Path(it)) && isOurs(it, programPath) }
            if (old.isEmpty()) continue
            val sonin = "$folder\\Sonin.lnk"
            if (SystemFileSystem.exists(Path(sonin)) || createShortcut(sonin, programPath)) {
                old.forEach { DeleteFileW(it) }
            }
        }
        // The pre-rename Start Menu group moves to the Sonin group: its shortcuts of this copy are
        // recreated there under the Sonin name and the old group goes when it is empty. Another
        // copy's shortcuts in the old group are left where they are.
        if (programs != null) {
            val soninGroup = "$programs\\Sonin"
            for (legacy in listOf("PairFree-HN", "PairFree")) {
                val group = "$programs\\$legacy"
                if (!SystemFileSystem.exists(Path(group))) continue
                val links = try {
                    SystemFileSystem.list(Path(group)).filter { it.name.endsWith(".lnk", ignoreCase = true) }
                } catch (_: Exception) {
                    emptyList()
                }
                var moved = false
                for (link in links) {
                    if (!isOurs(link.toString(), programPath)) continue
                    val name = link.name.replace("PairFree-HN", "Sonin").replace("PairFree", "Sonin")
                    val target = "$soninGroup\\$name"
                    try { SystemFileSystem.createDirectories(Path(soninGroup)) } catch (_: Exception) { }
                    if (SystemFileSystem.exists(Path(target)) || createShortcut(target, programPath)) {
                        DeleteFileW(link.toString())
                        moved = true
                    }
                }
                if (moved) RemoveDirectoryW(group)
            }
        }
    }
}

/** Replaces pre-rename desktop and Start Menu shortcuts with a Sonin shortcut. Called when the program starts. */
fun migrateShortcuts() = ShortcutMigration.migrate(SelfUpdate.programPath())
