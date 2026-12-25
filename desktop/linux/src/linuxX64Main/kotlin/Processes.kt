@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.linux.gio.G_SPAWN_SEARCH_PATH
import io.github.omegadestroyer.pairfree.linux.gio.GError
import io.github.omegadestroyer.pairfree.linux.gio.g_error_free
import io.github.omegadestroyer.pairfree.linux.gio.g_find_program_in_path
import io.github.omegadestroyer.pairfree.linux.gio.g_free
import io.github.omegadestroyer.pairfree.linux.gio.g_spawn_async
import io.github.omegadestroyer.pairfree.linux.gio.g_spawn_sync
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value

// Other programs are always started from an argument list, never through a shell: some arguments (a profile's name, a link)
// come from files and servers, and a shell would run what they hold.

/** [command] as the null-terminated array the C calls take. */
internal fun MemScope.argv(command: List<String>): CPointer<CPointerVar<ByteVar>> {
    val array = allocArray<CPointerVar<ByteVar>>(command.size + 1)
    command.forEachIndexed { i, argument -> array[i] = argument.cstr.getPointer(this) }
    array[command.size] = null
    return array
}

/** True when [program] is on the PATH. */
internal fun hasProgram(program: String): Boolean {
    val path = g_find_program_in_path(program) ?: return false
    g_free(path)
    return true
}

/** What [command] printed, or null when it could not be started or did not succeed. Waits for it to end. */
internal fun capture(command: List<String>): String? = memScoped {
    val out = alloc<CPointerVar<ByteVar>>()
    out.value = null
    val status = alloc<IntVar>()
    val error = alloc<CPointerVar<GError>>()
    error.value = null
    val started = g_spawn_sync(null, argv(command), null, G_SPAWN_SEARCH_PATH, null, null, out.ptr, null, status.ptr, error.ptr)
    error.value?.let { g_error_free(it) }
    val text = out.value?.toKString()
    out.value?.let { g_free(it) }
    if (started == 0 || status.value != 0) null else text.orEmpty()
}

/** Starts [command] and does not wait; GLib reaps it. False when it could not be started. */
internal fun launchProgram(command: List<String>): Boolean = memScoped {
    val error = alloc<CPointerVar<GError>>()
    error.value = null
    val started = g_spawn_async(null, argv(command), null, G_SPAWN_SEARCH_PATH, null, null, null, error.ptr)
    error.value?.let { g_error_free(it) }
    started != 0
}

/** The desktop's own Bluetooth settings, in the order to try them; [desktop] is XDG_CURRENT_DESKTOP. */
internal fun bluetoothSettingsCommands(desktop: String): List<List<String>> {
    val gnome = listOf("gnome-control-center", "bluetooth")
    val kde = listOf("systemsettings", "kcm_bluetooth")
    val first = if (desktop.contains("KDE", ignoreCase = true)) listOf(kde, gnome) else listOf(gnome, kde)
    return first + listOf(listOf("blueman-manager"))
}

/**
 * Runs [command] and waits, calling [onTick] while it runs and killing it when [isCancelled] says so.
 * True only when it ended well. For the update download, which is long enough to need progress and a
 * way out; the output is not read, so this is for commands that write to a file.
 */
internal fun runCancellable(command: List<String>, isCancelled: () -> Boolean, onTick: () -> Unit): Boolean {
    val pid = platform.posix.fork()
    if (pid < 0) return false
    if (pid == 0) {
        // The child: replace itself with the command, searching the PATH as capture() does.
        memScoped {
            val args = argv(command)
            platform.posix.execvp(command.first(), args)
        }
        platform.posix._exit(127)
    }
    while (true) {
        if (isCancelled()) {
            platform.posix.kill(pid, platform.posix.SIGTERM)
            platform.posix.waitpid(pid, null, 0)
            return false
        }
        val status = memScoped {
            val value = alloc<IntVar>()
            val done = platform.posix.waitpid(pid, value.ptr, platform.posix.WNOHANG)
            if (done == pid) value.value else null
        }
        if (status != null) return (status and 0x7f) == 0 && ((status shr 8) and 0xff) == 0
        onTick()
        platform.posix.usleep(100_000u)
    }
}

/** What [command] printed and the code it ended with, or null when it could not be started. */
internal fun captureWithCode(command: List<String>): Pair<String, Int>? = memScoped {
    val out = alloc<CPointerVar<ByteVar>>()
    out.value = null
    val status = alloc<IntVar>()
    val error = alloc<CPointerVar<GError>>()
    error.value = null
    val started = g_spawn_sync(null, argv(command), null, G_SPAWN_SEARCH_PATH, null, null, out.ptr, null, status.ptr, error.ptr)
    error.value?.let { g_error_free(it) }
    val text = out.value?.toKString().orEmpty()
    out.value?.let { g_free(it) }
    if (started == 0) null else text to ((status.value shr 8) and 0xff)
}
