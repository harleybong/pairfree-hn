@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package io.github.omegadestroyer.pairfree.app

import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.eq.EqOpener
import io.github.omegadestroyer.pairfree.eq.Equalizer
import io.github.omegadestroyer.pairfree.linux.LinuxTransport
import io.github.omegadestroyer.pairfree.linux.linuxSystemColors
import io.github.omegadestroyer.pairfree.linux.runAppWindow
import io.github.omegadestroyer.pairfree.shell.DesktopSettings
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.ui.DesktopApp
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
import platform.posix.getenv

/** The folder settings live in: XDG_CONFIG_HOME/sonin or ~/.config/sonin (pairfree before the rename). */
private fun settingsFolder(name: String = "sonin"): String {
    val home = getenv("XDG_CONFIG_HOME")?.toKString()?.takeIf(String::isNotBlank)
        ?: getenv("HOME")?.toKString()?.takeIf(String::isNotBlank)?.let { "$it/.config" }
        ?: "."
    return "$home/$name"
}

/** The settings file, migrating a pre-rename copy (pairfree/PairFree.toml) to sonin/Sonin.toml on first start. */
private fun settingsFilePath(): Path {
    val folder = settingsFolder()
    platform.posix.mkdir(folder, 0x1C0u /* 0700 */)
    val target = Path(folder, DesktopSettings.FILE_NAME)
    if (SystemFileSystem.exists(target)) return target
    val legacy = Path(settingsFolder("pairfree"), DesktopSettings.LEGACY_FILE_NAME)
    if (SystemFileSystem.exists(legacy)) {
        val moved = try { SystemFileSystem.atomicMove(legacy, target); true } catch (_: Exception) { false }
        if (!moved) try {
            val bytes = SystemFileSystem.source(legacy).buffered().use { it.readByteArray() }
            SystemFileSystem.sink(target).buffered().use { it.write(bytes) }
        } catch (_: Exception) { return legacy }
    }
    return target
}

fun main(args: Array<String>) {
    // The settings are only read (and migrated) by the copy that actually runs; a second start
    // forwards its --tab= section to that copy and ends. The same for the update clean-up.
    lateinit var settings: DesktopSettings
    runAppWindow(
        settingsProvider = {
            val settingsPath = settingsFilePath()
            settings = DesktopSettings(settingsPath)
            settings to settingsPath.toString()
        },
        args = args,
        onPrimaryStart = { io.github.omegadestroyer.pairfree.linux.afterUpdateCleanUp("--restarted" in args) },
    ) { host, invalidate ->
        // One thread for the connection, as on Android where it is the main thread's: EarbudsConnection and Equalizer are not thread safe.
        val scope = CoroutineScope(newSingleThreadContext("pairfree") + SupervisorJob())
        val transport = LinuxTransport()
        val connection = EarbudsConnection(scope, transport, LinuxTransport.platform, textStore = settings)
        io.github.omegadestroyer.pairfree.brands.WmKeys.store = settings
        val equalizer = Equalizer(settings, scope, { frames -> connection.sendEq(frames) }, { DesktopStrings(io.github.omegadestroyer.pairfree.linux.effectiveLanguageTag(settings.language)).text("eq_imported_name") })
        io.github.omegadestroyer.pairfree.brands.WalkersPresets.store = settings
        val opener = EqOpener(connection, equalizer, scope)
        val app = DesktopApp(connection, equalizer, settings, host, ::linuxSystemColors, invalidate) { block -> scope.launch { block() } }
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
        // Refresh Bluetooth pairings while Sonin runs, at the pace the app asks for its state
        // (fast on view before connecting, slow hidden in the tray).
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            while (true) {
                app.setDevices(transport.devices(), transport.soundConnectedAddresses)
                delay(app.deviceRefreshDelayMs())
            }
        }
        app
    }
    if (io.github.omegadestroyer.pairfree.linux.takeRestartAfterUpdate()) {
        io.github.omegadestroyer.pairfree.linux.restartUpdatedProgram()
    }
}
