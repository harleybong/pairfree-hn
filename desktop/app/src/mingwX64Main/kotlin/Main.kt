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
 * Where the settings file lives: `%APPDATA%\Sonin\Sonin.toml`, never beside the program. An installed copy sits in
 * Program Files, which a normal user cannot write, so settings beside the program would silently fail to persist,
 * including the remembered settings the shared code keeps through the TextStore. Settings from before the rename
 * (`%APPDATA%\PairFree\PairFree.toml`, or a portable copy's file beside the program under either name) move, or
 * are copied when the move cannot, as across volumes, to the new place on the first run, so nothing is lost.
 */
private fun settingsFilePath(): Path {
    val packaged = io.github.omegadestroyer.pairfree.windows.isMicrosoftStoreInstall()
    // A Store package folder is read-only; never look for or move settings beside Sonin.exe there.
    val beside = if (packaged) emptyList() else listOf(DesktopSettings.FILE_NAME, DesktopSettings.LEGACY_FILE_NAME).map { Path(programFolder(), it) }
    val appData = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        val n = GetEnvironmentVariableW("APPDATA", buffer, 1024u)
        if (n == 0u) null else buffer.toKString()
    } ?: return beside.firstOrNull { SystemFileSystem.exists(it) } ?: beside.first()
    val dir = "$appData\\Sonin"
    val target = Path(dir, DesktopSettings.FILE_NAME)
    if (SystemFileSystem.exists(target)) return target
    val sources = listOf(Path("$appData\\PairFree", DesktopSettings.LEGACY_FILE_NAME)) + beside
    val source = sources.firstOrNull { SystemFileSystem.exists(it) }
    if (source == null) {
        ensureDirectory(dir)
        return target
    }
    if (!ensureDirectory(dir)) return source
    val moved = try {
        SystemFileSystem.atomicMove(source, target)
        true
    } catch (_: Exception) {
        false
    }
    if (!moved) {
        // Another volume, or the old folder cannot be changed: copy the settings over and leave the old file where it is.
        try {
            val bytes = SystemFileSystem.source(source).buffered().use { it.readByteArray() }
            SystemFileSystem.sink(target).buffered().use { it.write(bytes) }
        } catch (_: Exception) {
            return source
        }
    }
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
    // Single instance first, before any migration or update clean-up: a second start only asks the
    // running copy to show itself, in the section its --tab= named, and ends without touching anything.
    val section = args.firstOrNull { it.startsWith("--tab=") }?.removePrefix("--tab=")
    if (!io.github.omegadestroyer.pairfree.windows.acquireSingleInstance(section, "--restarted" in args)) return
    if (!io.github.omegadestroyer.pairfree.windows.isMicrosoftStoreInstall()) {
        if (io.github.omegadestroyer.pairfree.windows.migrateProgramName()) return
        io.github.omegadestroyer.pairfree.windows.afterUpdateCleanUp("--restarted" in args)
        io.github.omegadestroyer.pairfree.windows.migrateAutoStart()
        io.github.omegadestroyer.pairfree.windows.migrateShortcuts()
    }
    val settingsPath = settingsFilePath()
    val settings = DesktopSettings(settingsPath)
    runAppWindow(settings, settingsPath.toString()) { host, invalidate ->
        // One thread for the connection, as on Android where it is the main thread's: EarbudsConnection and Equalizer are not thread safe.
        val scope = CoroutineScope(newSingleThreadContext("pairfree") + SupervisorJob())
        val transport = WindowsTransport(settings)
        val connection = EarbudsConnection(scope, transport, WindowsTransport.platform, textStore = settings)
        io.github.omegadestroyer.pairfree.brands.WmKeys.store = settings
        val equalizer = Equalizer(settings, scope, { frames -> connection.sendEq(frames) }, { DesktopStrings(io.github.omegadestroyer.pairfree.windows.effectiveLanguageTag(settings.language)).text("eq_imported_name") })
        io.github.omegadestroyer.pairfree.brands.WalkersPresets.store = settings
        val opener = EqOpener(connection, equalizer, scope)
        val app = DesktopApp(connection, equalizer, settings, host, ::windowsColors, invalidate) { block -> scope.launch { block() } }
        app.openSection(section)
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
        // The game rule's slow look at the window in front; it does nothing unless the
        // rule is on and the earbuds' control is connected on this PC.
        scope.launch {
            while (true) {
                delay(2_500)
                app.pollGameAutomation()
            }
        }
        scope.launch { equalizer.state.collect { invalidate() } }
        // Refresh Bluetooth pairings and connected USB headsets while Sonin runs, at the pace the
        // app asks for its state (fast on view before connecting, slow hidden in the tray).
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            while (true) {
                app.setDevices(transport.devices(), transport.soundConnectedAddresses)
                delay(app.deviceRefreshDelayMs())
            }
        }
        app
    }
}
