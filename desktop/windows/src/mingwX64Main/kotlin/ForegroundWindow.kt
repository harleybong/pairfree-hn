@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.EnumWindows
import platform.windows.GetForegroundWindow
import platform.windows.GetWindowTextLengthW
import platform.windows.GetWindowThreadProcessId
import platform.windows.HWND
import platform.windows.IsWindowVisible
import platform.windows.LPARAM
import platform.windows.OpenProcess
import platform.windows.QueryFullProcessImageNameW
import platform.windows.WCHARVar

/**
 * Which program is in front on Windows, for the "when a game opens" rule: the
 * foreground window's process executable, by file name. Only the name is read, only
 * while the rule is on and the earbuds' control is connected on this PC, and it never
 * leaves the computer.
 */
internal object ForegroundWindow {
    /** PROCESS_QUERY_LIMITED_INFORMATION: enough for the image name, no more. */
    private const val QUERY_LIMITED = 0x1000u

    /** The foreground window's executable file name, or null where it cannot be read. */
    fun executable(): String? = executableOf(GetForegroundWindow())

    /** Executables with a visible, titled window now, for picking a running game. */
    fun runningWindowExecutables(): List<String> {
        collectedWindows.clear()
        EnumWindows(staticCFunction(::collectWindow), 0)
        return collectedWindows.toList()
    }

    internal fun executableOf(window: HWND?): String? {
        if (window == null) return null
        return memScoped {
            val pid = alloc<UIntVar>()
            GetWindowThreadProcessId(window, pid.ptr)
            if (pid.value == 0u) return@memScoped null
            val process = OpenProcess(QUERY_LIMITED, 0, pid.value) ?: return@memScoped null
            try {
                val buffer = allocArray<WCHARVar>(1024)
                val size = alloc<UIntVar>().apply { value = 1024u }
                if (QueryFullProcessImageNameW(process, 0u, buffer, size.ptr) == 0) {
                    null
                } else {
                    buffer.toKString().substringAfterLast('\\').substringAfterLast('/')
                        .takeIf { it.isNotEmpty() }
                }
            } finally {
                CloseHandle(process)
            }
        }
    }
}

/** What [ForegroundWindow.runningWindowExecutables] collected; the callback cannot capture. */
private val collectedWindows = mutableListOf<String>()

private fun collectWindow(window: HWND?, @Suppress("UNUSED_PARAMETER") extra: LPARAM): Int {
    if (window != null && IsWindowVisible(window) != 0 && GetWindowTextLengthW(window) > 0) {
        ForegroundWindow.executableOf(window)?.let { collectedWindows += it }
    }
    return 1
}
