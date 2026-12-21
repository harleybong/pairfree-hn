@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)

package io.github.omegadestroyer.pairfree.app

import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.eq.EqOpener
import io.github.omegadestroyer.pairfree.eq.Equalizer
import io.github.omegadestroyer.pairfree.shell.DesktopSettings
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.ui.DesktopApp
import io.github.omegadestroyer.pairfree.windows.WindowsTransport
import io.github.omegadestroyer.pairfree.windows.runAppWindow
import io.github.omegadestroyer.pairfree.windows.windowsColors
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.write
import kotlinx.io.writeString
import platform.windows.GetEnvironmentVariableW
import platform.windows.GetModuleFileNameW
import platform.windows.WCHARVar

/** The folder the program is in: the developer probe writes beside it. */
private fun programFolder(): String = memScoped {
    val buffer = allocArray<WCHARVar>(1024)
    GetModuleFileNameW(null, buffer, 1024u)
    buffer.toKString().substringBeforeLast('\\', ".")
}

/** Creates [dir] (and any missing parents), or false when it could not be made. */
private fun ensureDirectory(dir: String): Boolean = try {
    SystemFileSystem.createDirectories(Path(dir))
    true
} catch (_: Exception) {
    false
}

/**
 * Where the settings file lives: `%APPDATA%\PairFree`, never beside the program. An installed copy sits in Program Files, which a
 * normal user cannot write, so settings beside the program would silently fail to persist — including the remembered settings the
 * shared code keeps through the TextStore. A `PairFree.toml` from a portable copy beside the program moves (or is copied, when the
 * move cannot, as across volumes) to AppData on the first run, so no settings are lost.
 */
private fun settingsFilePath(): Path {
    val legacy = Path(programFolder(), DesktopSettings.FILE_NAME)
    val appData = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        val n = GetEnvironmentVariableW("APPDATA", buffer, 1024u)
        if (n == 0u) null else buffer.toKString()
    } ?: return legacy
    val dir = "$appData\\PairFree"
    val target = Path(dir, DesktopSettings.FILE_NAME)
    if (!SystemFileSystem.exists(target) && SystemFileSystem.exists(legacy)) {
        if (!ensureDirectory(dir)) return legacy
        val moved = try {
            SystemFileSystem.atomicMove(legacy, target)
            true
        } catch (_: Exception) {
            false
        }
        if (!moved) {
            // Another volume, or the old folder cannot be changed: copy the settings over and leave the old file where it is.
            try {
                val bytes = SystemFileSystem.source(legacy).buffered().use { it.readByteArray() }
                SystemFileSystem.sink(target).buffered().use { it.write(bytes) }
            } catch (_: Exception) {
                return legacy
            }
        }
        return target
    }
    ensureDirectory(dir)
    return target
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--le-probe") {
        // A developer's check of Windows' Bluetooth LE side; writes le-probe.txt beside the program.
        val text = try {
            kotlinx.coroutines.runBlocking { io.github.omegadestroyer.pairfree.windows.leProbe(args.getOrNull(1)?.replace(":", "")?.chunked(2)?.joinToString(":") ?: "") { step ->
                val f = platform.posix.fopen(programFolder() + "\\le-probe-steps.txt", "a")
                if (f != null) { platform.posix.fputs(step + "\n", f); platform.posix.fclose(f) }
            } }
        } catch (e: Throwable) {
            "failed: $e"
        }
        SystemFileSystem.sink(Path(programFolder(), "le-probe.txt")).buffered().use { it.writeString(text) }
        return
    }
    io.github.omegadestroyer.pairfree.windows.afterUpdateCleanUp("--restarted" in args)
    val settingsPath = settingsFilePath()
    val settings = DesktopSettings(settingsPath)
    runAppWindow(settings, settingsPath.toString()) { host, invalidate ->
        // One thread for the connection, as on Android where it is the main thread's: EarbudsConnection and Equalizer are not thread safe.
        val scope = CoroutineScope(newSingleThreadContext("pairfree") + SupervisorJob())
        val transport = WindowsTransport(settings)
        val connection = EarbudsConnection(scope, transport, WindowsTransport.platform, textStore = settings)
        io.github.omegadestroyer.pairfree.brands.WmKeys.store = settings
        val equalizer = Equalizer(settings, scope, { frames -> connection.sendEq(frames) }, { DesktopStrings(settings.language).text("eq_imported_name") })
        val opener = EqOpener(connection, equalizer, scope)
        val app = DesktopApp(connection, equalizer, settings, host, ::windowsColors, invalidate) { block -> scope.launch { block() } }
        app.openSection(args.firstOrNull { it.startsWith("--tab=") }?.removePrefix("--tab="))
        scope.launch {
            combine(connection.status, connection.state) { s, e -> s to e }.collect { (status, state) ->
                // The equalizer opens for the connected earbuds as Android's screens open it, and a new channel gets the curve this computer last set.
                val device = (status as? LinkStatus.Connected)?.device
                if (device != null) opener.open(device, modelOf(device, state))
                // Also settles the QCY channel released on hiding to the tray: reconnect, release again, or the
                // one failure notice from the tray menu's Connect control.
                app.changed()
            }
        }
        scope.launch { connection.status.collect { if (it is LinkStatus.Connected) equalizer.channelOpened(it.device.address) } }
        scope.launch { connection.batteryAlerts.collect { app.batteryAlert(it) } }
        scope.launch { equalizer.state.collect { invalidate() } }
        // Refresh Bluetooth pairings and connected USB headsets while PairFree runs.
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            while (true) {
                app.setDevices(transport.devices(), transport.soundConnectedAddresses)
                delay(10_000)
            }
        }
        app
    }
}
