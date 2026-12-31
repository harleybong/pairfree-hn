@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_BackSpace
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Delete
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_End
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Escape
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Home
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Left
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Return
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_KEY_Right
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_keyval_to_unicode
import io.github.omegadestroyer.pairfree.linux.gtk.G_APPLICATION_HANDLES_COMMAND_LINE
import io.github.omegadestroyer.pairfree.linux.gtk.GApplicationCommandLine
import io.github.omegadestroyer.pairfree.linux.gtk.GdkToplevel
import io.github.omegadestroyer.pairfree.linux.gtk.GDK_TOPLEVEL_STATE_MINIMIZED
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_activate
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_get_is_remote
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_register
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_command_line_get_arguments
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_toplevel_get_state
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_native_get_surface
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_minimize
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_unminimize
import io.github.omegadestroyer.pairfree.linux.gtk.GtkApplication
import io.github.omegadestroyer.pairfree.linux.gtk.GtkDrawingArea
import io.github.omegadestroyer.pairfree.linux.gtk.GtkEventControllerKey
import io.github.omegadestroyer.pairfree.linux.gtk.GtkEventControllerMotion
import io.github.omegadestroyer.pairfree.linux.gtk.GtkEventControllerScroll
import io.github.omegadestroyer.pairfree.linux.gtk.GtkGestureClick
import io.github.omegadestroyer.pairfree.linux.gtk.GtkWidget
import io.github.omegadestroyer.pairfree.linux.gtk.cairo_t
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_run
import io.github.omegadestroyer.pairfree.linux.gtk.g_idle_add
import io.github.omegadestroyer.pairfree.linux.gtk.g_source_remove
import io.github.omegadestroyer.pairfree.linux.gtk.g_timeout_add
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_device_get_surface_at_position
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_display_get_default_seat
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_seat_get_pointer
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_get_visible
import io.github.omegadestroyer.pairfree.linux.gtk.g_object_unref
import io.github.omegadestroyer.pairfree.linux.gtk.g_signal_connect_data
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_application_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_application_window_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_drawing_area_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_drawing_area_set_draw_func
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_event_controller_key_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_event_controller_motion_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_event_controller_scroll_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_gesture_click_new
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_add_controller
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_queue_draw
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_set_focusable
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_set_hexpand
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_set_vexpand
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_present
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_set_child
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_set_default_size
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_set_icon_name
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_set_title
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_set_resizable
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_is_maximized
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_unmaximize
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_is_fullscreen
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_window_unfullscreen
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_get_display
import io.github.omegadestroyer.pairfree.linux.gtk.gtk_widget_set_visible
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_display_get_clipboard
import io.github.omegadestroyer.pairfree.linux.gtk.gdk_clipboard_set_text
import io.github.omegadestroyer.pairfree.linux.gtk.g_application_hold
import io.github.omegadestroyer.pairfree.shell.CloseAction
import io.github.omegadestroyer.pairfree.shell.DesktopSettings
import io.github.omegadestroyer.pairfree.ui.DesktopApp
import io.github.omegadestroyer.pairfree.ui.Host
import io.github.omegadestroyer.pairfree.ui.Key
import io.github.omegadestroyer.pairfree.ui.SystemColors
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.posix.getenv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicReference

/** Work other threads ask the GTK thread to run. */
private val pendingRuns = AtomicReference<List<() -> Unit>>(emptyList())

private object State {
    var app: DesktopApp? = null
    var gtkApp: CPointer<GtkApplication>? = null
    var window: CPointer<GtkWidget>? = null
    var area: CPointer<GtkWidget>? = null
    var settings: DesktopSettings? = null
    var settingsPath: String = ""
    var tray: LinuxTray? = null
    var host: LinuxHost? = null

    /** Whether something shows the tray icon, asked once at the start. */
    var trayHost: Boolean = false

    /** The section a start asked for, kept until the app exists to open it. */
    var pendingSection: String? = null

    /** Minimised to the taskbar, as the surface last said; restoring tells the app it is on view again. */
    var minimized: Boolean = false

    /** The animation timer's source and interval (0 when off), as on Windows. */
    var timerId: UInt = 0u
    var timerInterval: Int = 0
}

private fun invalidate() {
    State.area?.let { gtk_widget_queue_draw(it) }
    State.tray?.update()
}

/**
 * Runs the animation timer only while a page moves and the window is really on
 * screen: a running test, a profile applying, the battery page's clock tick.
 * Called on the GTK thread (after a draw, and when visibility changes).
 */
private fun syncTimer() {
    val app = State.app
    val visible = State.window?.let { gtk_widget_get_visible(it) != 0 } == true && !State.minimized
    val wanted = if (app != null && app.animating && visible) app.frameDelayMs.coerceAtLeast(16) else 0
    if (wanted == State.timerInterval) return
    if (State.timerId != 0u) {
        g_source_remove(State.timerId)
        State.timerId = 0u
    }
    State.timerInterval = wanted
    if (wanted > 0) {
        State.timerId = g_timeout_add(wanted.toUInt(), staticCFunction { _: COpaquePointer? ->
            State.timerId = 0u
            State.timerInterval = 0
            invalidate()
            syncTimer()
            0 /* G_SOURCE_REMOVE */
        }.reinterpret(), null)
    }
}

/** Brings the window back and tells the app, which reconnects a QCY control channel released on hiding. */
private fun presentWindow() {
    State.minimized = false
    State.window?.let {
        gtk_widget_set_visible(it, 1)
        gtk_window_unminimize(it.reinterpret())
        gtk_window_present(it.reinterpret())
    }
    State.app?.windowShown()
    syncTimer()
}

/** Hides the window to the tray and tells the app, which releases what hiding releases. */
private fun hideToTray() {
    State.minimized = false
    State.window?.let { gtk_widget_set_visible(it, 0) }
    State.app?.windowHidden()
    syncTimer()
}

/** True when the window should start hidden in the tray: asked for, and something shows the tray icon. */
private fun startsInTray(): Boolean =
    State.settings?.startMinimized == true && State.settings?.minimizeToTray == true && State.trayHost

private fun runOnUi(block: () -> Unit) {
    while (true) {
        val old = pendingRuns.value
        if (pendingRuns.compareAndSet(old, old + block)) break
    }
    scheduleIdle()
}

/** 1 while a callback is waiting on the GTK thread; shared by every thread that asks for one. */
private val idleScheduled = AtomicInt(0)

private fun scheduleIdle() {
    if (!idleScheduled.compareAndSet(0, 1)) return
    g_idle_add(staticCFunction { _: COpaquePointer? ->
        // Cleared before the work is taken, so work added from now on schedules another callback.
        idleScheduled.value = 0
        val runs = pendingRuns.getAndSet(emptyList())
        runs.forEach { it() }
        0 /* G_SOURCE_REMOVE */
    }.reinterpret(), null)
}

/** Connects a GObject signal by name, a small wrapper over g_signal_connect_data. */
private fun connect(instance: COpaquePointer?, signal: String, handler: CPointer<out CFunction<*>>, data: COpaquePointer? = null) {
    g_signal_connect_data(instance?.reinterpret(), signal, handler.reinterpret(), data, null, 0u)
}

private val drawFunc = staticCFunction { _: CPointer<GtkDrawingArea>?, cr: CPointer<cairo_t>?, width: Int, height: Int, _: COpaquePointer? ->
    val app = State.app ?: return@staticCFunction
    if (cr == null) return@staticCFunction
    app.render(LinuxCanvas(cr), width.toFloat(), height.toFloat())
    syncTimer()
}

private val onActivate = staticCFunction { gapp: CPointer<GtkApplication>?, _: COpaquePointer? ->
    if (gapp == null) return@staticCFunction
    // Starting Sonin again activates this process: show the window there is, in the section asked for.
    if (State.window != null) {
        State.pendingSection?.let { State.app?.openSection(it) }
        State.pendingSection = null
        presentWindow()
        return@staticCFunction
    }
    val window = gtk_application_window_new(gapp) ?: return@staticCFunction
    State.window = window
    // Keep the application alive when the window is hidden to the tray. Here and not before the application runs: a second
    // start only passes its activation to this process and must then end, which a hold of its own would prevent.
    g_application_hold(gapp.reinterpret())
    gtk_window_set_title(window.reinterpret(), "Sonin")
    gtk_window_set_icon_name(window.reinterpret(), "audio-headphones")
    gtk_window_set_default_size(window.reinterpret(), 860, 720)
    // Fixed size, the preview's window: 860 x 720, no resizing by the edges, no maximize
    // and no fullscreen. Minimizing and closing to the tray stay. GTK leaves the buttons to the window
    // manager, so a maximize or fullscreen that slips through is undone at once.
    gtk_window_set_resizable(window.reinterpret(), 0)
    connect(window, "notify::maximized", staticCFunction<CPointer<GtkWidget>?, COpaquePointer?, COpaquePointer?, Unit> { win, _, _ ->
        if (win != null && gtk_window_is_maximized(win.reinterpret()) != 0) gtk_window_unmaximize(win.reinterpret())
    })
    connect(window, "notify::fullscreened", staticCFunction<CPointer<GtkWidget>?, COpaquePointer?, COpaquePointer?, Unit> { win, _, _ ->
        if (win != null && gtk_window_is_fullscreen(win.reinterpret()) != 0) gtk_window_unfullscreen(win.reinterpret())
    })

    val area = gtk_drawing_area_new() ?: return@staticCFunction
    State.area = area
    gtk_widget_set_hexpand(area, 1)
    gtk_widget_set_vexpand(area, 1)
    gtk_widget_set_focusable(area, 1)
    gtk_drawing_area_set_draw_func(area.reinterpret(), drawFunc, null, null)
    gtk_window_set_child(window.reinterpret(), area)

    val host = LinuxHost(State.settingsPath)
    State.host = host
    val create = pendingCreate
    if (create != null) {
        val app = create(host) { runOnUi { invalidate() } }
        State.app = app
        val tray = LinuxTray(
            onActivate = { runOnUi { presentWindow() } },
            itemsProvider = { app.trayItems() },
            tipProvider = { app.trayTip() },
            iconsProvider = { app.trayBatteryIcons() },
        )
        tray.show()
        State.tray = tray
        State.pendingSection?.let { app.openSection(it) }
        State.pendingSection = null
    }

    // Mouse motion
    val motion = gtk_event_controller_motion_new()
    connect(motion, "motion", staticCFunction<CPointer<GtkEventControllerMotion>?, Double, Double, COpaquePointer?, Unit> { _, x, y, _ ->
        State.app?.pointerMoved(x.toFloat(), y.toFloat())
    })
    connect(motion, "leave", staticCFunction<CPointer<GtkEventControllerMotion>?, COpaquePointer?, Unit> { _, _ ->
        State.app?.pointerLeft()
    })
    gtk_widget_add_controller(area, motion!!.reinterpret())

    // Click
    val click = gtk_gesture_click_new()
    connect(click, "pressed", staticCFunction<CPointer<GtkGestureClick>?, Int, Double, Double, COpaquePointer?, Unit> { _, _, x, y, _ ->
        State.app?.pointerDown(x.toFloat(), y.toFloat())
    })
    connect(click, "released", staticCFunction<CPointer<GtkGestureClick>?, Int, Double, Double, COpaquePointer?, Unit> { _, _, x, y, _ ->
        State.app?.pointerUp(x.toFloat(), y.toFloat())
    })
    gtk_widget_add_controller(area, click!!.reinterpret())

    // Scroll
    val scroll = gtk_event_controller_scroll_new(3u /* GTK_EVENT_CONTROLLER_SCROLL_BOTH_AXES */)
    connect(scroll, "scroll", staticCFunction<CPointer<GtkEventControllerScroll>?, Double, Double, COpaquePointer?, Int> { _, _, dy, _ ->
        State.app?.wheel(dy.toFloat())
        1 /* TRUE */
    })
    gtk_widget_add_controller(area, scroll!!.reinterpret())

    // Keyboard
    val keys = gtk_event_controller_key_new()
    connect(keys, "key-pressed", staticCFunction<CPointer<GtkEventControllerKey>?, UInt, UInt, UInt, COpaquePointer?, Int> { _, keyval, _, _, _ ->
        val key = when (keyval.toInt()) {
            GDK_KEY_BackSpace -> Key.BACKSPACE
            GDK_KEY_Delete -> Key.DELETE
            GDK_KEY_Left -> Key.LEFT
            GDK_KEY_Right -> Key.RIGHT
            GDK_KEY_Home -> Key.HOME
            GDK_KEY_End -> Key.END
            GDK_KEY_Return -> Key.ENTER
            GDK_KEY_Escape -> Key.ESCAPE
            else -> null
        }
        if (key != null) {
            State.app?.keyDown(key)
            return@staticCFunction 1
        }
        val codepoint = gdk_keyval_to_unicode(keyval)
        if (codepoint > 0u) {
            State.app?.keyChar(codepoint.toInt().toChar())
            return@staticCFunction 1
        }
        0
    })
    gtk_widget_add_controller(area, keys!!.reinterpret())

    // The close button: to the tray where something shows the tray icon, unless the settings say to close the app.
    connect(window, "close-request", staticCFunction<CPointer<GtkWidget>?, COpaquePointer?, Int> { win, _ ->
        onCloseRequest(win)
        1 /* TRUE - we handle it */
    })

    // Minimising goes to the tray where the user asked for that and something shows the tray icon:
    // the surface's state says when the window manager minimised the window.
    connect(window, "realize", staticCFunction<CPointer<GtkWidget>?, COpaquePointer?, Unit> { win, _ ->
        val surface = win?.let { gtk_native_get_surface(it.reinterpret()) }
        if (surface != null) {
            connect(surface, "notify::state", staticCFunction<CPointer<GdkToplevel>?, COpaquePointer?, COpaquePointer?, Unit> { top, _, _ ->
                val minimized = top != null && (gdk_toplevel_get_state(top).toInt() and GDK_TOPLEVEL_STATE_MINIMIZED.toInt()) != 0
                if (minimized && State.settings?.minimizeToTray == true && State.trayHost) {
                    hideToTray()
                } else if (minimized && !State.minimized) {
                    State.minimized = true
                    State.app?.windowMinimized()
                    syncTimer()
                } else if (!minimized && State.minimized) {
                    // Restored from the taskbar: back on view, foreground polling again.
                    State.minimized = false
                    if (State.window?.let { gtk_widget_get_visible(it) != 0 } == true) {
                        State.app?.windowShown()
                    }
                    syncTimer()
                }
            })
        }
    })

    // The start the user asked for: hidden in the tray, minimised, or shown.
    when {
        startsInTray() -> {
            gtk_widget_set_visible(window, 0)
            State.app?.windowHidden()
        }
        State.settings?.startMinimized == true -> {
            gtk_window_present(window.reinterpret())
            gtk_window_minimize(window.reinterpret())
            State.minimized = true
            State.app?.windowMinimized()
        }
        else -> gtk_window_present(window.reinterpret())
    }
    State.app?.started()
}

private fun onCloseRequest(window: CPointer<GtkWidget>?) {
    val settings = State.settings
    var action = settings?.closeAction
    if (settings != null && action == null) {
        // The first close asks, as on Windows, in the language in use; no answer keeps the window.
        action = askCloseAction() ?: return
        settings.closeAction = action
    }
    // Without a tray host a hidden window could not be reached from the screen, so Sonin ends.
    if (action != CloseAction.EXIT && State.trayHost) {
        hideToTray()
    } else {
        State.gtkApp?.let { io.github.omegadestroyer.pairfree.linux.gtk.g_application_quit(it.reinterpret()) }
    }
}

/** The first close's question through the desktop's dialog program; null when it was not answered. */
private fun askCloseAction(): CloseAction? {
    val question = State.app?.closeQuestion ?: return null
    val language = effectiveLanguageTag(State.settings?.language)
    val (tray, exit) = when {
        language.startsWith("pt") -> "Minimizar para a bandeja" to "Fechar o app"
        language.startsWith("es") -> "Minimizar a la bandeja" to "Cerrar la aplicación"
        else -> "Minimise to the tray" to "Close the app"
    }
    if (hasProgram("zenity")) {
        val (printed, code) = captureWithCode(
            listOf(
                "zenity", "--question", "--title=Sonin", "--text=$question",
                "--ok-label=$tray", "--cancel-label=$exit", "--extra-button=Cancel",
            ),
        ) ?: return null
        // The extra button prints its label; the exit button prints nothing.
        return when {
            code == 0 -> CloseAction.TRAY
            printed.isNotBlank() -> null
            else -> CloseAction.EXIT
        }
    }
    if (hasProgram("kdialog")) {
        val (_, code) = captureWithCode(
            listOf("kdialog", "--title", "Sonin", "--yes-label", tray, "--no-label", exit, "--yesnocancel", question),
        ) ?: return null
        return when (code) {
            0 -> CloseAction.TRAY
            1 -> CloseAction.EXIT
            else -> null
        }
    }
    return null
}

private val onCommandLine = staticCFunction<CPointer<GtkApplication>?, CPointer<GApplicationCommandLine>?, COpaquePointer?, Int> { gapp, commandLine, _ ->
    // A second start's arguments reach this copy: its --tab= opens that section here, in whichever
    // layout is showing, instead of a second window or a lost request.
    if (commandLine != null) {
        memScoped {
            val argc = alloc<IntVar>()
            val argv = g_application_command_line_get_arguments(commandLine, argc.ptr)
            if (argv != null) {
                for (i in 0 until argc.value) {
                    val arg = argv[i]?.toKString() ?: continue
                    if (arg.startsWith("--tab=")) State.pendingSection = arg.removePrefix("--tab=")
                }
            }
        }
    }
    if (gapp != null) g_application_activate(gapp.reinterpret())
    0
}

/**
 * Opens Sonin's GTK window and runs it until the program ends. [create] makes the app once the window
 * exists. [args] are this start's arguments, so a second start can ask for a section.
 */
fun runAppWindow(
    settingsProvider: () -> Pair<DesktopSettings, String>,
    args: Array<String> = emptyArray(),
    onPrimaryStart: () -> Unit = {},
    create: (Host, invalidate: () -> Unit) -> DesktopApp,
) {
    State.pendingSection = args.firstOrNull { it.startsWith("--tab=") }?.removePrefix("--tab=")
    val gtkApp = gtk_application_new("io.github.omegadestroyer.PairFree", G_APPLICATION_HANDLES_COMMAND_LINE) ?: return
    State.gtkApp = gtkApp
    // Single instance before anything is migrated or cleaned: a second start only forwards its
    // arguments (its --tab= section) to the copy running and ends.
    g_application_register(gtkApp.reinterpret(), null, null)
    if (g_application_get_is_remote(gtkApp.reinterpret()) != 0) {
        memScoped {
            val argv = allocArray<kotlinx.cinterop.CPointerVar<kotlinx.cinterop.ByteVar>>(args.size + 2)
            argv[0] = "Sonin".cstr.getPointer(this)
            args.forEachIndexed { i, arg -> argv[i + 1] = arg.cstr.getPointer(this) }
            argv[args.size + 1] = null
            g_application_run(gtkApp.reinterpret(), args.size + 1, argv)
        }
        g_object_unref(gtkApp)
        return
    }
    onPrimaryStart()
    val (settings, settingsPath) = settingsProvider()
    State.settings = settings
    State.settingsPath = settingsPath
    State.trayHost = trayHostRegistered()
    pendingCreate = create
    connect(gtkApp, "activate", onActivate)
    connect(gtkApp, "command-line", onCommandLine)
    memScoped {
        val argv = allocArray<kotlinx.cinterop.CPointerVar<kotlinx.cinterop.ByteVar>>(args.size + 2)
        argv[0] = "Sonin".let { it.cstr.getPointer(this) }
        args.forEachIndexed { i, arg -> argv[i + 1] = arg.cstr.getPointer(this) }
        argv[args.size + 1] = null
        g_application_run(gtkApp.reinterpret(), args.size + 1, argv)
    }
    // A hearing test still open turned the volume up: put it back.
    State.host?.tones?.end()
    State.host?.close()
    pendingCreate = null
    g_object_unref(gtkApp)
}

@kotlin.native.concurrent.ThreadLocal
private var pendingCreate: ((Host, invalidate: () -> Unit) -> DesktopApp)? = null

/** The Host implementation for GTK/Linux. */
private class LinuxHost(
    override val settingsPath: String,
) : Host {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val systemColors: () -> SystemColors = ::linuxSystemColors

    override val canForgetDevice: Boolean = true

    override fun forgetDevice(address: String): Boolean = LinuxBluetooth().forget(address)

    override fun openBluetoothSettings() {
        val desktop = getenv("XDG_CURRENT_DESKTOP")?.toKString().orEmpty()
        val command = bluetoothSettingsCommands(desktop).firstOrNull { hasProgram(it.first()) }
        launchProgram(command ?: listOf("xdg-open", "bluetooth:"))
    }

    override fun showWindow() {
        runOnUi { presentWindow() }
    }

    // Starting hidden in the tray: no control channel is taken until the window first shows.
    override val startsHidden: Boolean get() = startsInTray()

    // QCY has no control channel on Linux yet (LinuxTransport.findQcy), so hiding to the tray releases nothing
    // here and the tray menu never claims the control was released. The window says so on the QCY screen.
    override val qcyControlSupported: Boolean = false

    override fun notifyTray(title: String, body: String) {
        if (hasProgram("notify-send")) launchProgram(listOf("notify-send", title, body))
    }

    override fun exit() {
        runOnUi { State.gtkApp?.let { io.github.omegadestroyer.pairfree.linux.gtk.g_application_quit(it.reinterpret()) } }
    }

    override fun openTextFile(): String? = FileDialogs.openText()

    override fun openFile(pattern: String): Pair<String, ByteArray>? = FileDialogs.openBytes()

    override fun saveTextFile(name: String, text: String): Boolean = FileDialogs.saveText(name, text)

    override fun openUrl(url: String) {
        launchProgram(listOf("xdg-open", url))
    }

    override fun copyText(text: String) {
        runOnUi {
            val window = State.window ?: return@runOnUi
            val display = gtk_widget_get_display(window) ?: return@runOnUi
            val clipboard = gdk_display_get_clipboard(display) ?: return@runOnUi
            gdk_clipboard_set_text(clipboard, text)
        }
    }

    override val tones: io.github.omegadestroyer.pairfree.ui.TonePlayer = LinuxTonePlayer(scope) { run -> runOnUi(run) }

    override fun background(work: () -> Unit) {
        scope.launch { work() }
    }

    /** Ends the work this host started; called when the window's application quits. */
    fun close() {
        scope.cancel()
    }

    override fun runOnUi(work: () -> Unit) = io.github.omegadestroyer.pairfree.linux.runOnUi(work)

    override val canInstallUpdates: Boolean get() = io.github.omegadestroyer.pairfree.shell.UpdateKey.present

    override val canCheckUpdates: Boolean get() = true

    override fun fetchLatestRelease(): io.github.omegadestroyer.pairfree.shell.ReleaseInfo? = SelfUpdate.fetchLatestRelease()

    override fun fetchQcyFirmware(vendorId: Int, current: String): String? = SelfUpdate.fetchQcyFirmware(vendorId, current)

    override fun systemLanguageTag(): String? = io.github.omegadestroyer.pairfree.linux.systemLanguageTag()

    override fun pointerPosition(): Pair<Float, Float>? {
        val window = State.window ?: return null
        val display = gtk_widget_get_display(window) ?: return null
        val seat = gdk_display_get_default_seat(display) ?: return null
        val pointer = gdk_seat_get_pointer(seat) ?: return null
        return memScoped {
            val x = alloc<DoubleVar>()
            val y = alloc<DoubleVar>()
            // The surface under the pointer and where on it: only this window's
            // own surface gives coordinates the app can scroll by.
            val surface = gdk_device_get_surface_at_position(pointer, x.ptr, y.ptr)
            if (surface == null || surface != gtk_native_get_surface(window.reinterpret())) {
                null
            } else {
                x.value.toFloat() to y.value.toFloat()
            }
        }
    }

    override fun installUpdate(
        release: io.github.omegadestroyer.pairfree.shell.ReleaseInfo,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): String? {
        var lastShown = -25
        val why = SelfUpdate.install(
            release,
            language = effectiveLanguageTag(State.settings?.language),
            onProgress = { percent ->
                // The settings screen's bar, and a notice at each quarter where
                // the user can see it with the window hidden.
                onProgress(percent)
                if (percent >= lastShown + 25) {
                    lastShown = percent
                    notifyTray("Sonin", "$percent%")
                }
            },
            isCancelled = isCancelled,
        )
        if (why == null) {
            requestRestartAfterUpdate()
            runOnUi { State.gtkApp?.let { io.github.omegadestroyer.pairfree.linux.gtk.g_application_quit(it.reinterpret()) } }
        }
        return why
    }
}
