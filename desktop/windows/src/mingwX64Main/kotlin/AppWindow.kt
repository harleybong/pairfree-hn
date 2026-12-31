@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.shell.CloseAction
import io.github.omegadestroyer.pairfree.shell.DesktopSettings
import io.github.omegadestroyer.pairfree.ui.DesktopApp
import io.github.omegadestroyer.pairfree.ui.Key
import io.github.omegadestroyer.pairfree.ui.SystemColors
import io.github.omegadestroyer.pairfree.ui.TrayBatteryIcon
import io.github.omegadestroyer.pairfree.ui.TrayItem
import kotlinx.cinterop.CFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.get
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import platform.gdiplus.GdipCreateFromHDC
import platform.gdiplus.GdipDeleteGraphics
import platform.gdiplus.GdipScaleWorldTransform
import platform.gdiplus.GdiplusShutdown
import platform.gdiplus.GdiplusStartup
import platform.gdiplus.GdiplusStartupInput
import platform.gdiplus.MatrixOrderPrepend
import platform.windows.*

/** A message another thread posts to ask the window for a new frame. */
private const val WM_REDRAW: UInt = 0x8001u

/** The tray icon's callback message. */
private const val WM_TRAY: UInt = 0x8002u

/** Asks the window to end the program; a second instance asks the first to show itself. */
private const val WM_QUIT_APP: UInt = 0x8003u
private const val WM_SHOW_APP: UInt = 0x8004u

private const val CLASS_NAME = "PairFreeWindow"

/** Functions other threads ask the window's thread to run, and the message that tells it to. */
private const val WM_RUN: UInt = 0x8005u
private val pendingRuns = kotlin.concurrent.AtomicReference<List<() -> Unit>>(emptyList())

/** 1 while a redraw message is waiting, so a burst of state changes asks for one frame. */
private val redrawPending = kotlin.concurrent.AtomicInt(0)

/** The animation timer, and the interval it is armed with (0 when it is off). */
private const val TIMER_ID: ULong = 1uL
private const val TRAY_TIMER_ID: ULong = 2uL
private const val CLEANUP_TIMER_ID: ULong = 3uL

/** EVENT_MODIFY_STATE, spelled out: the toolchain headers do not name it here. */
private const val EVENT_MODIFY_STATE: UInt = 0x0002u

private fun runOnUi(block: () -> Unit) {
    while (true) {
        val old = pendingRuns.value
        if (pendingRuns.compareAndSet(old, old + block)) break
    }
    PostMessageW(State.window, WM_RUN, 0u, 0)
}

private fun requestRedraw() {
    if (!redrawPending.compareAndSet(0, 1)) return
    PostMessageW(State.window, WM_REDRAW, 0u, 0)
}

/** The window's state: Windows calls back into plain functions, so what they need is kept here. */
private object State {
    var app: DesktopApp? = null
    var window: HWND? = null
    var settings: DesktopSettings? = null
    var tracking = false
    var width = 0
    var height = 0
    var scale = 1f
    var smallIcon: HICON? = null
    var bigIcon: HICON? = null

    /** Icons replaced while the tray would not take the new one; destroyed at the end, never leaked. */
    val retiredIcons = mutableListOf<HICON?>()
    var trayTip = ""

    /** False until the first show/hide decision is on screen; a second start before then is remembered, not acted on early. */
    var startupComplete = false
    var pendingShow = false
    var pendingSection: String? = null

    /** What `--show` / `--tray` / `--minimized` asked for (an update restart keeps the user's place); null follows the settings. */
    var launchVisibility: DesiredVisibility? = null

    /** One auto-reset event per `--tab=` code, so a second start during this copy's start-up is not lost. */
    var showEvents: List<HANDLE?> = emptyList()

    /** Set once window and tray are really ready; the copy that restarted this one waits for it. */
    var readyEvent: HANDLE? = null
    var readySignalled = false

    /** The battery parts' tray icons by part id, beside the main icon. */
    val batteryIcons = LinkedHashMap<String, BatteryTrayIcon>()

    var cleanupAttempts = 0
    var updateInProgress = false

    /** The program file's stamp when this copy started, to notice an install that replaced it while it sat in the tray. */
    var programStamp: String? = null

    /** The frame is drawn here first, then copied over at once; kept between paints, remade when the window changes size. */
    var buffer: HDC? = null
    var bufferBitmap: HBITMAP? = null
    var bufferWidth = 0
    var bufferHeight = 0

    /** The system's colours, kept between frames: reading them means two registry lookups. */
    var colors: SystemColors? = null
    var colorsAsked: TimeMark? = null

    /** The interval the animation timer is armed with; 0 when it is off. */
    var timerInterval = 0

    /**
     * Where the user left the window: on view, minimised to the taskbar, or
     * hidden in the tray. Display, device, theme and session changes restore
     * exactly this, so a window hidden in the tray never resurrects when the
     * screen changes (the GPUI lesson, applied here too). Only a real request
     * changes it: showing, hiding, minimising, restoring, a second start.
     */
    var desired: DesiredVisibility = DesiredVisibility.VISIBLE

    /** The single-instance mutex, held for the program's whole life once taken. */
    var mutex: HANDLE? = null
    var mutexTaken = false

    /** Explorer's TaskbarCreated message, registered once; its number is the system's to choose. */
    var taskbarCreated: UInt = 0u

    /** True while the tray icon is really in the tray; NIM_ADD's answer decides, never assumed. */
    var trayAdded = false
    var trayAttempts = 0
}

private enum class DesiredVisibility { VISIBLE, MINIMIZED, HIDDEN }

/** One battery part's tray icon as it stands: its slot beside the main icon, its handle and what it shows. */
private class BatteryTrayIcon(
    val slot: UInt,
    var icon: HICON?,
    var tip: String,
    var percent: Int,
    var charging: Boolean,
    var label: String,
    var size: Int,
    var added: Boolean,
)

/**
 * The battery icons that get a tray slot: the ones the shared app rendered from live readings
 * ([DesktopApp.trayBatteryIcons], the same pixels Linux composites into its one icon), one per
 * part, at most three (left, right and case).
 */
internal fun selectTrayBatteryIcons(icons: List<TrayBatteryIcon>): List<TrayBatteryIcon> =
    icons.distinctBy { it.part }.take(3)

/** What a command line asks for: "visible", "hidden" or "minimized", null when it says none of them. */
internal fun launchVisibilityFromCommandLine(commandLine: String): String? {
    val words = commandLine.split(' ', '\t', '"').filter { it.isNotEmpty() }
    return when {
        "--show" in words -> "visible"
        "--tray" in words -> "hidden"
        "--minimized" in words -> "minimized"
        else -> null
    }
}

/** True when the window's normal size is the fixed size at this scale, allowing a pixel of frame rounding. */
internal fun windowSizeReady(actualWidth: Int, actualHeight: Int, expectedWidth: Int, expectedHeight: Int): Boolean =
    kotlin.math.abs(actualWidth - expectedWidth) <= 1 && kotlin.math.abs(actualHeight - expectedHeight) <= 1

/**
 * Lets the process [pid] take the foreground: a second start has the foreground right and the copy already
 * running does not, so without this the window it asks for opens behind whatever the user is looking at.
 * ASFW_ANY (-1) is the fallback when the pid could not be read.
 */
internal fun allowSetForegroundWindow(pid: UInt) {
    val allow = GetProcAddress(GetModuleHandleW("user32.dll"), "AllowSetForegroundWindow")
        ?.reinterpret<CFunction<(UInt) -> Int>>() ?: return
    if (pid == 0u || allow(pid) == 0) allow(UInt.MAX_VALUE)
}

/** Puts the window back where the user left it after a system change tried to move it. */
private fun setFrameRendering(window: HWND?, enabled: Boolean) {
    val dwm = LoadLibraryW("dwmapi.dll") ?: return
    val set = GetProcAddress(dwm, "DwmSetWindowAttribute")?.reinterpret<CFunction<(HWND?, UInt, COpaquePointer?, UInt) -> Int>>() ?: return
    memScoped {
        val policy = alloc<UIntVar>()
        policy.value = if (enabled) 0u else 1u // DWMNCRP_USEWINDOWSTYLE / DWMNCRP_DISABLED
        set(window, 2u /* DWMWA_NCRENDERING_POLICY */, policy.ptr, 4u)
    }
}

private fun restoreDesired(window: HWND?) {
    when (State.desired) {
        DesiredVisibility.HIDDEN -> {
            if (IsWindowVisible(window) != 0) ShowWindow(window, SW_HIDE)
            setFrameRendering(window, false)
            SetWindowPos(window, null, 0, 0, 0, 0, (SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED).convert())
        }
        DesiredVisibility.MINIMIZED -> if (IsWindowVisible(window) != 0 && IsIconic(window) == 0) ShowWindow(window, SW_SHOWMINNOACTIVE)
        DesiredVisibility.VISIBLE -> setFrameRendering(window, true)
    }
    syncTimer()
}

/** Runs the animation timer only while a page moves and the window is really on screen. */
private fun syncTimer() {
    val window = State.window ?: return
    val app = State.app
    val wanted = if (app != null && app.animating && IsWindowVisible(window) != 0 && IsIconic(window) == 0) {
        app.frameDelayMs.coerceAtLeast(16)
    } else {
        0
    }
    if (wanted == State.timerInterval) return
    if (wanted == 0) {
        if (State.timerInterval != 0) KillTimer(window, TIMER_ID)
    } else {
        SetTimer(window, TIMER_ID, wanted.toUInt(), null)
    }
    State.timerInterval = wanted
}

private inline fun <reified F : Function<*>> user32(name: String): CPointer<CFunction<F>>? =
    GetProcAddress(GetModuleHandleW("user32.dll"), name)?.reinterpret()

/** The system's accent colour and its dark or light mode, read from the registry where Windows keeps them. */
fun windowsColors(): SystemColors {
    val cached = State.colors
    val asked = State.colorsAsked
    if (cached != null && asked != null && asked.elapsedNow().inWholeMilliseconds < 2000) return cached
    fun dword(subKey: String, name: String): UInt? = memScoped {
        val data = alloc<UIntVar>()
        val size = alloc<UIntVar>()
        size.value = 4u
        val r = RegGetValueW(HKEY_CURRENT_USER, subKey.wcstr.ptr, name.wcstr.ptr, RRF_RT_DWORD.convert(), null, data.ptr, size.ptr)
        if (r == 0) data.value else null
    }
    val accent = dword("Software\\Microsoft\\Windows\\DWM", "ColorizationColor") ?: 0xFF0078D4u
    val light = dword("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") ?: 0u
    return SystemColors((accent or 0xFF000000u).toInt(), night = light == 0u).also {
        State.colors = it
        State.colorsAsked = TimeSource.Monotonic.markNow()
    }
}

private fun releaseBuffer() {
    State.bufferBitmap?.let { DeleteObject(it) }
    State.buffer?.let { DeleteDC(it) }
    State.bufferBitmap = null
    State.buffer = null
    State.bufferWidth = 0
    State.bufferHeight = 0
}

/** The off-screen frame for [w] by [h], remade only when the window changes size. */
private fun bufferFor(dc: HDC?, w: Int, h: Int): HDC? {
    if (State.buffer != null && State.bufferWidth == w && State.bufferHeight == h) return State.buffer
    releaseBuffer()
    State.buffer = CreateCompatibleDC(dc)
    State.bufferBitmap = CreateCompatibleBitmap(dc, w, h)
    State.bufferWidth = w
    State.bufferHeight = h
    return State.buffer
}

private fun paint(window: HWND?) = memScoped {
    val ps = alloc<PAINTSTRUCT>()
    val dc = BeginPaint(window, ps.ptr)
    val app = State.app
    if (app == null) {
        FillRect(dc, ps.rcPaint.ptr, GetSysColorBrush(COLOR_WINDOW))
        EndPaint(window, ps.ptr)
        return@memScoped
    }
    val w = State.width
    val h = State.height
    // Draw into a bitmap and copy it over at once, so the window never shows a half-drawn frame.
    val memory = bufferFor(dc, w, h)
    val old = SelectObject(memory, State.bufferBitmap)
    val g = alloc<COpaquePointerVar>()
    GdipCreateFromHDC(memory, g.ptr)
    GdipScaleWorldTransform(g.value, State.scale, State.scale, MatrixOrderPrepend)
    app.render(GdiCanvas(g.value, State.scale), w / State.scale, h / State.scale)
    GdipDeleteGraphics(g.value)
    BitBlt(dc, 0, 0, w, h, memory, 0, 0, SRCCOPY.convert())
    SelectObject(memory, old)
    EndPaint(window, ps.ptr)
}

private fun x(l: LPARAM) = (l.toInt() and 0xFFFF).toShort().toFloat() / State.scale

private fun y(l: LPARAM) = ((l.toInt() shr 16) and 0xFFFF).toShort().toFloat() / State.scale

// ---- the tray ----

private const val TRAY_ID = 1u

private fun trayCall(action: UInt, tip: String? = null, id: UInt = TRAY_ID, icon: HICON? = State.smallIcon): Boolean = memScoped {
    val data = alloc<NOTIFYICONDATAW>()
    data.cbSize = sizeOf<NOTIFYICONDATAW>().convert()
    data.hWnd = State.window
    data.uID = id
    data.uFlags = (NIF_MESSAGE or NIF_ICON or NIF_TIP).convert()
    data.uCallbackMessage = WM_TRAY
    data.hIcon = icon
    val text = (tip ?: "Sonin").take(127)
    for ((i, c) in text.withIndex()) data.szTip[i] = c.code.toUShort()
    data.szTip[text.length] = 0u
    Shell_NotifyIconW(action, data.ptr) != 0
}

/** The tray icon's pixel size at the current scale: Windows' own small-icon metric for this display's dpi. */
private fun trayIconSize(): Int {
    val dpi = (State.scale * 96).toInt().coerceAtLeast(96)
    val metric = user32<(Int, UInt) -> Int>("GetSystemMetricsForDpi")?.invoke(49 /* SM_CXSMICON */, dpi.toUInt())
    return (metric ?: (16 * State.scale).toInt()).coerceAtLeast(16)
}

/**
 * Brings the battery parts' tray icons in line with what the app reports now: a part that appears gets its
 * own icon beside the main one, a part that goes away loses it (NIM_DELETE and DestroyIcon, never a ghost),
 * and a changed percentage, charge state or display scale redraws it, destroying the old handle only once
 * the tray has taken the new one. A tray that refuses arms the same retry as the main icon.
 */
private fun syncBatteryTrayIcons() {
    if (State.window == null) return
    val parts = selectTrayBatteryIcons(State.app?.trayBatteryIcons().orEmpty())
    val wanted = parts.map { it.part.name }.toSet()
    for (id in State.batteryIcons.keys.filter { it !in wanted }) {
        val gone = State.batteryIcons.remove(id) ?: continue
        if (gone.added) trayCall(NIM_DELETE.convert(), gone.tip, gone.slot, gone.icon)
        gone.icon?.let { DestroyIcon(it) }
    }
    val size = trayIconSize()
    for (part in parts) {
        val percent = part.percent.coerceIn(0, 100)
        val tip = "Sonin · ${part.label} $percent%" + if (part.charging) " ⚡" else ""
        val existing = State.batteryIcons[part.part.name]
        if (existing != null && existing.percent == percent && existing.charging == part.charging && existing.label == part.label && existing.size == size) {
            if (!existing.added) {
                existing.added = trayCall(NIM_MODIFY.convert(), tip, existing.slot, existing.icon) ||
                    trayCall(NIM_ADD.convert(), tip, existing.slot, existing.icon)
                if (existing.added) existing.tip = tip else armTrayRetry()
            } else if (tip != existing.tip) {
                if (trayCall(NIM_MODIFY.convert(), tip, existing.slot, existing.icon)) existing.tip = tip else {
                    existing.added = false
                    armTrayRetry()
                }
            }
            continue
        }
        val slot = existing?.slot ?: (2u..4u).firstOrNull { candidate -> State.batteryIcons.values.none { it.slot == candidate } } ?: continue
        val icon = batteryTrayIcon(size, part)
        val added = trayCall(NIM_MODIFY.convert(), tip, slot, icon) || trayCall(NIM_ADD.convert(), tip, slot, icon)
        if (added) {
            existing?.icon?.let { DestroyIcon(it) }
            State.batteryIcons[part.part.name] = BatteryTrayIcon(slot, icon, tip, percent, part.charging, part.label, size, added = true)
        } else if (existing == null) {
            // Kept for the retry: the icon is drawn, only the tray would not take it yet.
            State.batteryIcons[part.part.name] = BatteryTrayIcon(slot, icon, tip, percent, part.charging, part.label, size, added = false)
            armTrayRetry()
        } else {
            // The old icon stays on show rather than none; the new handle goes and the retry redraws.
            icon?.let { DestroyIcon(it) }
            existing.added = false
            armTrayRetry()
        }
    }
}

/** Takes every tray icon away (the window is about to be replaced or to end); handles stay for a restore. */
private fun removeTrayIcons() {
    if (State.trayAdded) trayCall(NIM_DELETE.convert(), State.trayTip)
    State.trayAdded = false
    for (battery in State.batteryIcons.values) {
        if (battery.added) trayCall(NIM_DELETE.convert(), battery.tip, battery.slot, battery.icon)
        battery.added = false
    }
}

private fun armTrayRetry() {
    val window = State.window ?: return
    if (State.trayAttempts < 20) {
        State.trayAttempts++
        SetTimer(window, TRAY_TIMER_ID, 500u, null)
    }
}

/**
 * Puts the tray icon there and checks it went: NIM_MODIFY first (it may already be there), NIM_ADD when it
 * is not, which is also how the icon comes back after Explorer restarts and broadcasts TaskbarCreated.
 * A failure arms a short retry instead of leaving Sonin running with no way back from the tray.
 */
private fun ensureTray() {
    if (State.window == null) return
    val tip = State.app?.trayTip() ?: State.trayTip.ifEmpty { "Sonin" }
    State.trayAdded = trayCall(NIM_MODIFY.convert(), tip) || trayCall(NIM_ADD.convert(), tip)
    if (State.trayAdded) {
        State.trayTip = tip
        State.trayAttempts = 0
    } else {
        armTrayRetry()
    }
    // The parts' icons follow the main one, including back after Explorer restarts.
    syncBatteryTrayIcons()
    maybeSignalReady()
}

private fun updateTray() {
    val tip = State.app?.trayTip() ?: return
    if (!State.trayAdded) {
        ensureTray()
        return
    }
    if (tip != State.trayTip) {
        if (trayCall(NIM_MODIFY.convert(), tip)) State.trayTip = tip else ensureTray()
    }
    syncBatteryTrayIcons()
}

/** The window's normal-state size, from its placement: right even minimised or hidden in the tray. */
private fun windowNormalSize(window: HWND?): Pair<Int, Int>? {
    if (window == null) return null
    return memScoped {
        val placement = allocArray<IntVar>(11)
        placement[0] = 44
        val get = user32<(HWND?, CPointer<IntVar>?) -> Int>("GetWindowPlacement") ?: return@memScoped null
        if (get(window, placement) == 0) return@memScoped null
        (placement[9] - placement[7]) to (placement[10] - placement[8])
    }
}

/**
 * Says this copy is really up, once: the window exists at its fixed size for this scale, it is where it
 * should be (on view, minimised, or hidden in the tray) and the main tray icon is in the tray. The copy an
 * update replaced waits for this signal before it ends, and puts itself back if it never comes.
 */
private fun maybeSignalReady() {
    if (State.readySignalled || !State.startupComplete) return
    val window = State.window ?: return
    if (!State.trayAdded) return
    val (expectedWidth, expectedHeight) = outerSize(State.scale)
    val (width, height) = windowNormalSize(window) ?: return
    if (!windowSizeReady(width, height, expectedWidth, expectedHeight)) return
    val placed = when (State.desired) {
        DesiredVisibility.VISIBLE -> IsWindowVisible(window) != 0 && IsIconic(window) == 0
        DesiredVisibility.MINIMIZED -> IsIconic(window) != 0 || IsWindowVisible(window) == 0
        DesiredVisibility.HIDDEN -> IsWindowVisible(window) == 0
    }
    if (!placed) return
    val event = CreateEventW(null, 1, 0, "Local\\PairFree-ready-${GetCurrentProcessId()}")
    if (event != null) {
        SetEvent(event)
        State.readyEvent = event
    }
    State.readySignalled = true
}

/** A balloon from the tray icon; Windows keeps the title to 63 characters and the text to 255. */
private fun trayBalloon(title: String, body: String) = memScoped {
    val data = alloc<NOTIFYICONDATAW>()
    data.cbSize = sizeOf<NOTIFYICONDATAW>().convert()
    data.hWnd = State.window
    data.uID = TRAY_ID
    data.uFlags = NIF_INFO.convert()
    val text = body.take(255)
    for ((i, c) in text.withIndex()) data.szInfo[i] = c.code.toUShort()
    data.szInfo[text.length] = 0u
    val heading = title.take(63)
    for ((i, c) in heading.withIndex()) data.szInfoTitle[i] = c.code.toUShort()
    data.szInfoTitle[heading.length] = 0u
    data.dwInfoFlags = NIIF_INFO.convert()
    if (Shell_NotifyIconW(NIM_MODIFY.convert(), data.ptr) == 0) {
        // The icon was gone (Explorer restarted): put it back, then tell the news once.
        ensureTray()
        Shell_NotifyIconW(NIM_MODIFY.convert(), data.ptr)
    }
    Unit
}

/** Fills [menu] from [items]; a submenu becomes a popup that opens beside its entry. Each action gets a number, kept in [actions]. */
/** A menu entry's text as Windows reads it: a lone & would underline the next letter and vanish, so a name holding one doubles it. */
private fun menuText(text: String): String = text.replace("&", "&&")

private fun fillMenu(menu: HMENU?, items: List<TrayItem>, actions: HashMap<Int, () -> Unit>) {
    for (item in items) when (item) {
        is TrayItem.Action -> {
            var flags = MF_STRING
            if (item.checked) flags = flags or MF_CHECKED
            if (!item.enabled) flags = flags or MF_GRAYED
            val id = actions.size + 1
            actions[id] = item.run
            AppendMenuW(menu, flags.convert(), id.convert(), menuText(item.text))
        }
        is TrayItem.Submenu -> {
            val sub = CreatePopupMenu()
            fillMenu(sub, item.items, actions)
            AppendMenuW(menu, (MF_STRING or MF_POPUP).convert(), sub.toLong().toULong(), menuText(item.text))
        }
        is TrayItem.Info -> { AppendMenuW(menu, (MF_STRING or MF_GRAYED).convert(), 0u, menuText(item.text)) }
        TrayItem.Separator -> { AppendMenuW(menu, MF_SEPARATOR.convert(), 0u, null) }
    }
}

private fun showMenu(window: HWND?) = memScoped {
    val items = State.app?.trayItems() ?: return@memScoped
    val menu = CreatePopupMenu()
    val actions = HashMap<Int, () -> Unit>()
    fillMenu(menu, items, actions)
    val at = alloc<POINT>()
    GetCursorPos(at.ptr)
    // The menu closes when it loses the focus, which a program that is not in front never has: take it first (Microsoft's documented way).
    SetForegroundWindow(window)
    val chosen = TrackPopupMenu(menu, (TPM_RETURNCMD or TPM_RIGHTBUTTON).convert(), at.x, at.y, 0, window, null)
    PostMessageW(window, WM_NULL.convert(), 0u, 0)
    DestroyMenu(menu)
    actions[chosen]?.invoke()
    Unit
}

/**
 * Puts the window in front with the keyboard focus, and checks it really is the foreground window: a
 * second start hands its foreground right over (AllowSetForegroundWindow), a tray click is a user gesture,
 * and a first start has the right from the shortcut or installer that launched it. When Windows still
 * refuses, the taskbar button flashes instead of the window opening silently behind something else.
 */
private fun bringToFront(window: HWND?) {
    user32<(HWND?) -> Int>("BringWindowToTop")?.invoke(window)
    SetForegroundWindow(window)
    SetActiveWindow(window)
    SetFocus(window)
    if (window != null && GetForegroundWindow() != window) {
        user32<(HWND?, Int) -> Int>("FlashWindow")?.invoke(window, 1)
    }
}

private fun showWindow(window: HWND?) {
    State.desired = DesiredVisibility.VISIBLE
    setFrameRendering(window, true)
    ShowWindow(window, SW_SHOW)
    if (IsIconic(window) != 0) ShowWindow(window, SW_RESTORE)
    // A tray click (or a second start) brings Sonin to the front, it does not toggle it away.
    bringToFront(window)
    // Back on view: the QCY control released on hiding reconnects.
    State.app?.windowShown()
    syncTimer()
    maybeSignalReady()
}

/** Hides the window to the tray and tells the app, which releases a QCY control channel. */
private fun hideToTray(window: HWND?) {
    saveBounds(window)
    State.desired = DesiredVisibility.HIDDEN
    ShowWindow(window, SW_HIDE)
    setFrameRendering(window, false)
    SetWindowPos(window, null, 0, 0, 0, 0, (SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED).convert())
    State.app?.windowHidden()
    syncTimer()
}

private fun saveBounds(window: HWND?) {
    // Remember where the window was in its normal state. GetWindowPlacement reports that place even
    // while minimised or hidden in the tray, where GetWindowRect would report the far-off parking spot,
    // so hiding, minimising and quitting all keep the place the user left the window.
    if (window == null) return
    memScoped {
        // WINDOWPLACEMENT: length, flags, showCmd, ptMinPosition, ptMaxPosition, rcNormalPosition.
        val placement = allocArray<IntVar>(11)
        placement[0] = 44
        val get = user32<(HWND?, CPointer<IntVar>?) -> Int>("GetWindowPlacement") ?: return@memScoped
        if (get(window, placement) == 0) return@memScoped
        val left = placement[7]
        val top = placement[8]
        val width = placement[9] - left
        val height = placement[10] - top
        if (width > 0 && height > 0) State.settings?.windowBounds = listOf(left, top, width, height)
    }
}

/**
 * Redraws the window and tray icons at the current scale after a dpi change: the small icon at the tray's
 * own metric, the big one for Alt-Tab, and each battery part's through [syncBatteryTrayIcons]. Replaced
 * handles are destroyed once the tray and window have taken the new ones; one the tray refused is retired
 * and destroyed at the end instead of leaking.
 */
private fun refreshIconsForScale(window: HWND?) {
    val newSmall = appIcon(trayIconSize())
    val newBig = appIcon((32 * State.scale).toInt().coerceAtLeast(32))
    val oldSmall = State.smallIcon
    val oldBig = State.bigIcon
    State.smallIcon = newSmall
    State.bigIcon = newBig
    if (window != null) {
        SendMessageW(window, 0x0080u /* WM_SETICON */, 0u /* ICON_SMALL */, newSmall?.rawValue?.toLong() ?: 0)
        SendMessageW(window, 0x0080u /* WM_SETICON */, 1u /* ICON_BIG */, newBig?.rawValue?.toLong() ?: 0)
    }
    val trayTook = State.trayAdded && trayCall(NIM_MODIFY.convert(), State.trayTip)
    if (trayTook || !State.trayAdded) {
        oldSmall?.let { DestroyIcon(it) }
        oldBig?.let { DestroyIcon(it) }
    } else {
        State.retiredIcons += oldSmall
        State.retiredIcons += oldBig
        State.trayAdded = false
        armTrayRetry()
    }
    syncBatteryTrayIcons()
}

/** The close button: what the user chose, or the question on the first close. */
private fun onClose(window: HWND?) {
    val settings = State.settings
    var action = settings?.closeAction ?: CloseAction.EXIT
    if (settings != null && settings.closeAction == null) {
        val answer = MessageBoxW(window, State.app?.closeQuestion ?: "", "Sonin", (MB_YESNOCANCEL or MB_ICONQUESTION or MB_SETFOREGROUND).convert())
        when (answer) {
            IDYES -> { action = CloseAction.TRAY; settings.closeAction = CloseAction.TRAY }
            IDNO -> { action = CloseAction.EXIT; settings.closeAction = CloseAction.EXIT }
            else -> return
        }
    }
    saveBounds(window)
    if (action == CloseAction.TRAY) hideToTray(window) else DestroyWindow(window)
}

/** The section a `--tab=` name asks for, as the number a second start passes in WM_SHOW_APP's wParam (0 = just show). */
internal fun sectionCode(name: String?): Int = when (name) {
    "earbuds", "home" -> 1
    "profiles" -> 2
    "automation" -> 3
    "settings" -> 4
    "devices" -> 5
    else -> 0
}

internal fun sectionName(code: Int): String? = when (code) {
    1 -> "earbuds"
    2 -> "profiles"
    3 -> "automation"
    4 -> "settings"
    5 -> "devices"
    else -> null
}

private fun windowProc(window: HWND?, message: UInt, w: WPARAM, l: LPARAM): LRESULT {
    val app = State.app
    if (State.taskbarCreated != 0u && message == State.taskbarCreated) {
        // Explorer restarted: every tray icon went with it, so Sonin's go back, the battery parts' too.
        State.trayAdded = false
        State.trayAttempts = 0
        for (battery in State.batteryIcons.values) battery.added = false
        ensureTray()
        restoreDesired(window)
        return 0
    }
    // The installer (Restart Manager), Windows shutting down or signing out: end for real. The close
    // button's tray choice must never turn an installer's close into hiding, leaving the old copy in
    // the tray holding the program file and the single-instance mutex.
    if (message == 0x0011u /* WM_QUERYENDSESSION */) return 1
    if (message == 0x0016u /* WM_ENDSESSION */) {
        if (w.toInt() != 0) {
            saveBounds(window)
            DestroyWindow(window)
        }
        return 0
    }
    when (message) {
        WM_PAINT.toUInt() -> { paint(window); return 0 }
        WM_ERASEBKGND.toUInt() -> return 1
        WM_SETTINGCHANGE.toUInt(), WM_THEMECHANGED.toUInt() -> {
            State.colorsAsked = null
            val result = DefWindowProcW(window, message, w, l)
            restoreDesired(window)
            InvalidateRect(window, null, 0)
            return result
        }
        // Display, device, power and session changes: Windows may show or
        // restore the window on its own; the desired visibility wins.
        0x007Eu, 0x0219u, 0x0218u, 0x02B1u -> {
            val result = DefWindowProcW(window, message, w, l)
            restoreDesired(window)
            return result
        }
        WM_REDRAW -> {
            redrawPending.value = 0
            updateTray()
            InvalidateRect(window, null, 0)
            syncTimer()
            return 0
        }
        // Fixed size: no maximize, no fullscreen and no resizing. The style below drops the thick frame
        // and the maximize box; this also refuses the system commands behind double click on the title
        // bar, shortcuts and the system menu's size entry. Minimizing and closing to the tray stay.
        WM_SYSCOMMAND.toUInt() -> {
            val command = w.toInt() and 0xFFF0
            if (command == SC_MAXIMIZE || command == SC_SIZE) return 0
            if (command == SC_RESTORE) State.desired = DesiredVisibility.VISIBLE
            if (command == SC_MINIMIZE) saveBounds(window)
            return DefWindowProcW(window, message, w, l)
        }
        0x0232u /* WM_EXITSIZEMOVE */ -> { saveBounds(window); return 0 }
        WM_SIZE.toUInt() -> {
            if (w.toInt() == SIZE_MINIMIZED && State.settings?.minimizeToTray == true) { hideToTray(window); return 0 }
            // Minimised without a tray: nobody sees a running test or tone either, but the
            // control channel stays open, as it did before the timer work.
            if (w.toInt() == SIZE_MINIMIZED) {
                State.desired = DesiredVisibility.MINIMIZED
                State.app?.windowMinimized()
            }
            // Restored from the taskbar: back on view, so the connection polls
            // in the foreground again and a released QCY control reconnects.
            if (w.toInt() == 0 /* SIZE_RESTORED */ && State.desired == DesiredVisibility.MINIMIZED) {
                State.desired = DesiredVisibility.VISIBLE
                State.app?.windowShown()
            }
            State.width = (l.toInt() and 0xFFFF)
            State.height = ((l.toInt() shr 16) and 0xFFFF)
            InvalidateRect(window, null, 0)
            syncTimer()
            maybeSignalReady()
            return 0
        }
        WM_MOUSEMOVE.toUInt() -> {
            if (!State.tracking) {
                memScoped {
                    val t = alloc<TRACKMOUSEEVENT>()
                    t.cbSize = sizeOf<TRACKMOUSEEVENT>().convert()
                    t.dwFlags = TME_LEAVE.convert()
                    t.hwndTrack = window
                    TrackMouseEvent(t.ptr)
                }
                State.tracking = true
            }
            app?.pointerMoved(x(l), y(l))
            return 0
        }
        WM_MOUSELEAVE.toUInt() -> { State.tracking = false; app?.pointerLeft(); return 0 }
        WM_LBUTTONDOWN.toUInt() -> { SetCapture(window); app?.pointerDown(x(l), y(l)); return 0 }
        WM_LBUTTONUP.toUInt() -> { ReleaseCapture(); app?.pointerUp(x(l), y(l)); return 0 }
        WM_MOUSEWHEEL.toUInt() -> {
            val delta = ((w.toLong() shr 16) and 0xFFFF).toShort().toInt()
            app?.wheel(-delta / 120f)
            return 0
        }
        WM_DPICHANGED.toUInt() -> {
            State.scale = (w.toInt() and 0xFFFF) / 96f
            val r = l.toCPointer<RECT>()?.pointed
            // The client area stays 860 x 720 logical pixels at the new scale; only the place follows
            // Windows' suggestion, clamped to the work area it lands in.
            val (outerW, outerH) = outerSize(State.scale)
            val (x, y) = clampedPosition(r?.left ?: 0, r?.top ?: 0, outerW, outerH)
            SetWindowPos(window, null, x, y, outerW, outerH, (SWP_NOZORDER or SWP_NOACTIVATE).convert())
            refreshIconsForScale(window)
            restoreDesired(window)
            InvalidateRect(window, null, 0)
            maybeSignalReady()
            return 0
        }
        WM_TRAY -> {
            when ((l.toInt() and 0xFFFF).toUInt()) {
                WM_LBUTTONUP.toUInt(), WM_LBUTTONDBLCLK.toUInt() -> showWindow(window)
                WM_RBUTTONUP.toUInt() -> showMenu(window)
            }
            return 0
        }
        WM_CHAR.toUInt() -> { app?.keyChar(w.toInt().toChar()); return 0 }
        WM_KEYDOWN.toUInt() -> {
            val key = when (w.toInt()) {
                VK_BACK -> Key.BACKSPACE
                VK_DELETE -> Key.DELETE
                VK_LEFT -> Key.LEFT
                VK_RIGHT -> Key.RIGHT
                VK_HOME -> Key.HOME
                VK_END -> Key.END
                VK_RETURN -> Key.ENTER
                VK_ESCAPE -> Key.ESCAPE
                else -> null
            }
            if (key != null) { app?.keyDown(key); return 0 }
        }
        WM_RUN -> {
            val runs = pendingRuns.getAndSet(emptyList())
            runs.forEach { it() }
            return 0
        }
        WM_TIMER.toUInt() -> {
            if (w.toLong() == TRAY_TIMER_ID.toLong()) {
                KillTimer(window, TRAY_TIMER_ID)
                if (!State.trayAdded || State.batteryIcons.values.any { !it.added }) ensureTray()
                return 0
            }
            if (w.toLong() == CLEANUP_TIMER_ID.toLong()) {
                // The update's leftovers, retried without blocking the start: the old copy may still
                // be ending, and its file only goes once it has. Never while an update is downloading
                // into the very file this would remove.
                if (State.updateInProgress || SelfUpdate.cleanUp() || ++State.cleanupAttempts >= 40) {
                    KillTimer(window, CLEANUP_TIMER_ID)
                }
                return 0
            }
            if (app?.animating == true && IsWindowVisible(window) != 0 && IsIconic(window) == 0) {
                InvalidateRect(window, null, 0)
            } else {
                syncTimer()
            }
            return 0
        }
        WM_SHOW_APP -> {
            if (!State.startupComplete) {
                // Still starting: remember the request. Acting now would be undone by the start-up
                // show/hide decision a moment later, and the section would be lost with the app not
                // made yet. The end of start-up honours it.
                State.pendingShow = true
                sectionName(w.toInt())?.let { State.pendingSection = it }
            } else if (!restartIfProgramReplaced(window, w.toInt())) {
                // A second start's --tab= reaches the copy already running, in whichever layout it shows.
                sectionName(w.toInt())?.let { app?.openSection(it) }
                showWindow(window)
            }
            return 0
        }
        WM_QUIT_APP -> { saveBounds(window); DestroyWindow(window); return 0 }
        WM_CLOSE.toUInt() -> { onClose(window); return 0 }
        WM_DESTROY.toUInt() -> {
            saveBounds(window)
            removeTrayIcons()
            for (battery in State.batteryIcons.values) battery.icon?.let { DestroyIcon(it) }
            State.batteryIcons.clear()
            State.smallIcon?.let { DestroyIcon(it) }
            State.bigIcon?.let { DestroyIcon(it) }
            State.smallIcon = null
            State.bigIcon = null
            for (retired in State.retiredIcons) retired?.let { DestroyIcon(it) }
            State.retiredIcons.clear()
            State.readyEvent?.let { CloseHandle(it) }
            State.readyEvent = null
            for (event in State.showEvents) event?.let { CloseHandle(it) }
            State.showEvents = emptyList()
            releaseBuffer()
            PostQuitMessage(0)
            return 0
        }
    }
    return DefWindowProcW(window, message, w, l)
}

/** The program file's write time and size, as one stamp; null when the file cannot be read. */
private fun programStamp(): String? = memScoped {
    val exe = SelfUpdate.programPath()
    val handle = CreateFileW(
        exe.wcstr.ptr, GENERIC_READ.toUInt(), FILE_SHARE_READ.toUInt() or FILE_SHARE_WRITE.toUInt() or FILE_SHARE_DELETE.toUInt(),
        null, OPEN_EXISTING.toUInt(), FILE_ATTRIBUTE_NORMAL.toUInt(), null,
    )
    if (handle == null || handle == INVALID_HANDLE_VALUE) return@memScoped null
    try {
        val written = alloc<FILETIME>()
        val size = alloc<LARGE_INTEGER>()
        if (GetFileTime(handle, null, null, written.ptr) == 0) return@memScoped null
        if (GetFileSizeEx(handle, size.ptr) == 0) return@memScoped null
        "${written.dwHighDateTime}-${written.dwLowDateTime}-${size.QuadPart}"
    } finally {
        CloseHandle(handle)
    }
}

/**
 * True when this copy restarted itself because the program file changed under it: an install over a copy left in the tray used to
 * keep showing the old interface, because a second start only brings the first window to the front. The new copy waits a moment
 * (--restarted) so this one has ended and let go of the single-instance mutex before it asks for it.
 */
private fun restartIfProgramReplaced(window: HWND?, section: Int = 0): Boolean {
    val started = State.programStamp ?: return false
    val now = programStamp() ?: return false
    if (now == started) return false
    val exe = SelfUpdate.programPath()
    // The user just launched Sonin again: the new copy shows itself, in the section asked for, whatever
    // the start-minimised setting says, and it gets this copy's foreground right to do it with.
    val tab = sectionName(section)?.let { " --tab=$it" } ?: ""
    val startedNew = memScoped {
        val startup = alloc<STARTUPINFOW>()
        startup.cb = sizeOf<STARTUPINFOW>().convert()
        val info = alloc<PROCESS_INFORMATION>()
        val ok = CreateProcessW(exe, "\"$exe\" --restarted --show$tab".wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, info.ptr) != 0
        if (ok) {
            allowSetForegroundWindow(info.dwProcessId)
            CloseHandle(info.hProcess)
            CloseHandle(info.hThread)
        }
        ok
    }
    if (!startedNew) return false
    saveBounds(window)
    DestroyWindow(window)
    return true
}


/** The window style: caption, system menu and minimise, no thick frame and no maximise box. */
private val WINDOW_STYLE: UInt = (WS_OVERLAPPED or WS_CAPTION or WS_SYSMENU or WS_MINIMIZEBOX).toUInt()

/**
 * The whole window's size for a client area of 860 x 720 logical pixels at [scale]: the frame and caption
 * are added on top, so what Sonin draws is exactly the preview's size instead of that minus the frame.
 */
private fun outerSize(scale: Float): Pair<Int, Int> = memScoped {
    val rect = alloc<RECT>()
    rect.left = 0
    rect.top = 0
    rect.right = (860 * scale).toInt()
    rect.bottom = (720 * scale).toInt()
    val dpi = (scale * 96).toInt().coerceAtLeast(96)
    val adjusted = user32<(CPointer<RECT>?, UInt, Int, UInt, UInt) -> Int>("AdjustWindowRectExForDpi")
        ?.invoke(rect.ptr, WINDOW_STYLE, 0, 0u, dpi.toUInt())
    if (adjusted == null || adjusted == 0) {
        // Older Windows: the same adjustment without the display's dpi.
        user32<(CPointer<RECT>?, UInt, Int) -> Int>("AdjustWindowRect")?.invoke(rect.ptr, WINDOW_STYLE, 0)
    }
    (rect.right - rect.left) to (rect.bottom - rect.top)
}

/** The work area of the monitor nearest the rectangle at [x],[y] of [w] by [h], or null when it cannot be read. */
private fun workArea(x: Int, y: Int, w: Int, h: Int): IntArray? = memScoped {
    val rect = alloc<RECT>()
    rect.left = x; rect.top = y; rect.right = x + w; rect.bottom = y + h
    val monitorFromRect = user32<(CPointer<RECT>?, UInt) -> COpaquePointer?>("MonitorFromRect") ?: return@memScoped null
    val monitor = monitorFromRect(rect.ptr, 2u /* MONITOR_DEFAULTTONEAREST */) ?: return@memScoped null
    // MONITORINFO: cbSize, rcMonitor, rcWork, dwFlags.
    val info = allocArray<IntVar>(10)
    info[0] = 40
    val getInfo = user32<(COpaquePointer?, CPointer<IntVar>?) -> Int>("GetMonitorInfoW") ?: return@memScoped null
    if (getInfo(monitor, info) == 0) return@memScoped null
    intArrayOf(info[5], info[6], info[7], info[8])
}

/**
 * [x],[y] moved so a window of [w] by [h] lies inside the nearest monitor's work area: a place remembered
 * from a monitor that is gone, or from before the taskbar moved, comes back on screen instead of off it.
 * A window larger than the work area is pinned to its top-left.
 */
internal fun clampedPosition(x: Int, y: Int, w: Int, h: Int, work: IntArray? = workArea(x, y, w, h)): Pair<Int, Int> {
    if (work == null || work.size < 4) return x to y
    val maxX = maxOf(work[0], work[2] - w)
    val maxY = maxOf(work[1], work[3] - h)
    return x.coerceIn(work[0], maxX) to y.coerceIn(work[1], maxY)
}

/**
 * Takes the single-instance mutex, before anything is migrated, cleaned or written: a second start must
 * only ask the copy already running to show itself (in the section its `--tab=` named) and end, never race
 * the first copy's migration or update clean-up. A copy started with `--restarted` is the replacement for
 * one that is ending (an update, the rename), so it waits for the mutex instead of giving up. True when
 * this copy is the one that runs.
 */
fun acquireSingleInstance(section: String?, restarted: Boolean): Boolean {
    if (State.mutexTaken) return true
    State.launchVisibility = when (launchVisibilityFromCommandLine(GetCommandLineW()?.toKString() ?: "")) {
        "visible" -> DesiredVisibility.VISIBLE
        "hidden" -> DesiredVisibility.HIDDEN
        "minimized" -> DesiredVisibility.MINIMIZED
        else -> null
    }
    // A restarted copy waits for the copy it replaces; a plain second start asks the running copy to
    // show itself. Either way the request must survive the other copy still starting: it goes into a
    // named event the owner reads at the end of its start-up, and to its window when that exists, with
    // this start's foreground right handed over so the window really comes to the front.
    val attempts = if (restarted) 80 else 60
    var asked = false
    repeat(attempts) { attempt ->
        SetLastError(0u)
        val mutex = CreateMutexW(null, 1, "Local\\PairFree-single-instance")
        if (GetLastError() != ERROR_ALREADY_EXISTS.toUInt()) {
            State.mutex = mutex
            State.mutexTaken = true
            createShowEvents()
            return true
        }
        if (mutex != null) CloseHandle(mutex)
        if (!restarted) {
            if (!asked) asked = signalShowEvent(sectionCode(section))
            val other = FindWindowW(CLASS_NAME, null)
            if (other != null) {
                val pid = memScoped {
                    val value = alloc<UIntVar>()
                    GetWindowThreadProcessId(other, value.ptr)
                    value.value
                }
                allowSetForegroundWindow(pid)
                PostMessageW(other, WM_SHOW_APP, sectionCode(section).toULong(), 0)
                return false
            }
            // No window yet: keep waiting, retrying the mutex each round. The event covers an owner
            // whose start-up outlasts this wait; retrying the mutex covers an owner that ends during
            // it (the rename migration), where this start becomes the copy that runs instead of the
            // request dying with the old owner.
        }
        if (attempt + 1 < attempts) Sleep(250u)
    }
    return false
}

/** The owner's show-request events, one per section code; a stale signal from a dead copy is cleared. */
private fun createShowEvents() {
    if (State.showEvents.isNotEmpty()) return
    State.showEvents = (0..5).map { code ->
        SetLastError(0u)
        val event = CreateEventW(null, 0, 0, "Local\\PairFree-show-$code")
        if (event != null && GetLastError() == ERROR_ALREADY_EXISTS.toUInt()) ResetEvent(event)
        event
    }
}

/** Sets the owner's show-request event for [code]; false while the owner has not created it yet. */
private fun signalShowEvent(code: Int): Boolean {
    val event = OpenEventW(EVENT_MODIFY_STATE, 0, "Local\\PairFree-show-$code") ?: return false
    val set = SetEvent(event) != 0
    CloseHandle(event)
    return set
}

/** Reads and clears the show requests left during start-up: whether to show, and in which section. */
private fun consumeShowEvents(): Pair<Boolean, String?> {
    var show = State.pendingShow
    var section = State.pendingSection
    for ((code, event) in State.showEvents.withIndex()) {
        if (event != null && WaitForSingleObject(event, 0u) == 0u) {
            show = true
            sectionName(code)?.let { section = it }
        }
    }
    State.pendingShow = false
    State.pendingSection = null
    return show to section
}

/**
 * Opens Sonin's window and runs it until the program ends. A second start brings the first one to the front instead. [create] makes
 * the app once the window exists, given what only Windows can do for it and the function that asks the window for a new frame (safe to
 * call from any thread).
 */
fun runAppWindow(settings: DesktopSettings, settingsPath: String, create: (io.github.omegadestroyer.pairfree.ui.Host, invalidate: () -> Unit) -> DesktopApp) = memScoped {
    // Normally taken in main(), before any migration; taking it here keeps a direct caller single too.
    if (!acquireSingleInstance(null, restarted = false)) return@memScoped
    State.taskbarCreated = user32<(CPointer<WCHARVar>?) -> UInt>("RegisterWindowMessageW")
        ?.invoke("TaskbarCreated".wcstr.ptr) ?: 0u
    State.programStamp = programStamp()
    // Windows 10 1607's calls, looked up by name: the headers the toolchain ships do not declare them.
    user32<(COpaquePointer?) -> Int>("SetProcessDpiAwarenessContext")?.invoke((-4L).toCPointer<CPointed>())
    val token = alloc<ULONG_PTRVar>()
    val input = alloc<GdiplusStartupInput>()
    input.GdiplusVersion = 1u
    GdiplusStartup(token.ptr, input.ptr, null)
    val instance = GetModuleHandleW(null)
    val name = CLASS_NAME.wcstr.ptr
    val dpi = (user32<() -> UInt>("GetDpiForSystem")?.invoke()?.toInt() ?: 96).coerceAtLeast(96)
    State.scale = dpi / 96f
    State.bigIcon = appIcon((32 * State.scale).toInt().coerceAtLeast(32))
    State.smallIcon = appIcon(trayIconSize())
    val bigIcon = State.bigIcon
    val wc = alloc<WNDCLASSEXW>()
    wc.cbSize = sizeOf<WNDCLASSEXW>().convert()
    wc.lpfnWndProc = staticCFunction(::windowProc)
    wc.hInstance = instance
    wc.lpszClassName = name
    wc.hCursor = LoadCursorW(null, IDC_ARROW)
    wc.hbrBackground = GetSysColorBrush(COLOR_WINDOW)
    wc.hIcon = bigIcon
    wc.hIconSm = State.smallIcon
    RegisterClassExW(wc.ptr)
    // Fixed size, the preview's window: a client area of 860 x 720 logical pixels at this display's
    // scale, always, with the frame added on top. Only the place is remembered, never the size, and the
    // remembered place is clamped into a work area that exists now. No thick frame means no resizing by
    // the edges and no snap resize; no maximize box and no fullscreen path. Minimizing and closing to
    // the tray stay.
    val (ww, wh) = outerSize(State.scale)
    val saved = settings.windowBounds
    val (wx, wy) = if (saved != null && saved.size >= 2) {
        clampedPosition(saved[0], saved[1], ww, wh)
    } else {
        // No remembered place: centred in the primary work area.
        val work = workArea(0, 0, ww, wh)
        if (work != null) clampedPosition(work[0] + (work[2] - work[0] - ww) / 2, work[1] + (work[3] - work[1] - wh) / 2, ww, wh, work)
        else CW_USEDEFAULT to CW_USEDEFAULT
    }
    val window = CreateWindowExW(0u, name, "Sonin".wcstr.ptr, WINDOW_STYLE, wx, wy, ww, wh, null, null, instance, null)
    State.window = window
    State.settings = settings
    // The display the window actually landed on decides the scale, not the system's: on a second
    // monitor at another dpi the fixed size and the icons are redone for it before anything shows.
    val windowDpi = user32<(HWND?) -> UInt>("GetDpiForWindow")?.invoke(window)?.toInt()?.coerceAtLeast(96)
    if (windowDpi != null && windowDpi != dpi) {
        State.scale = windowDpi / 96f
        val (outerW, outerH) = outerSize(State.scale)
        val (x, y) = clampedPosition(wx, wy, outerW, outerH)
        SetWindowPos(window, null, x, y, outerW, outerH, (SWP_NOZORDER or SWP_NOACTIVATE).convert())
        refreshIconsForScale(window)
    }
    ensureTray()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val host = object : io.github.omegadestroyer.pairfree.ui.Host {
        override fun openBluetoothSettings() {
            ShellExecuteW(null, "open", "ms-settings:bluetooth", null, null, SW_SHOWNORMAL)
        }

        override fun showWindow() {
            PostMessageW(window, WM_SHOW_APP, 0u, 0)
        }

        override fun exit() {
            PostMessageW(window, WM_QUIT_APP, 0u, 0)
        }

        // Starting minimised to the tray is starting hidden: the QCY control is not taken until the window shows.
        override val startsHidden: Boolean get() = settings.startMinimized && settings.minimizeToTray

        override fun notifyTray(title: String, body: String) {
            io.github.omegadestroyer.pairfree.windows.runOnUi { trayBalloon(title, body) }
        }

        // The preview's toast under Sonin's own name and icon, with its action
        // buttons; the tray balloon only where the toast could not be made.
        override fun notify(title: String, body: String, actions: List<io.github.omegadestroyer.pairfree.ui.NotifyAction>) {
            io.github.omegadestroyer.pairfree.windows.runOnUi {
                val shown = SoninToast.show(title, body, actions, onOpen = { showWindow(window) }) { run ->
                    io.github.omegadestroyer.pairfree.windows.runOnUi(run)
                }
                if (!shown) trayBalloon(title, body)
            }
        }

        override val settingsPath: String = settingsPath

        // Windows' own pairing store forgets the device (BluetoothRemoveDevice, PairedDevices).
        override val canForgetDevice: Boolean = true

        override fun forgetDevice(address: String): Boolean = PairedDevices.forget(address)

        override fun openTextFile(): String? = FileDialogs.openText(window)

        override fun openFile(pattern: String): Pair<String, ByteArray>? = FileDialogs.openBytes(window, pattern)

        override fun saveTextFile(name: String, text: String): Boolean = FileDialogs.saveText(window, name, text)

        override fun copyText(text: String) {
            if (OpenClipboard(window) == 0) return
            EmptyClipboard()
            val bytes = (text.length + 1) * 2
            val memory = GlobalAlloc(GMEM_MOVEABLE.convert(), bytes.convert())
            val target = GlobalLock(memory)?.reinterpret<UShortVar>()
            if (target != null) {
                for ((i, c) in text.withIndex()) target[i] = c.code.toUShort()
                target[text.length] = 0u
                GlobalUnlock(memory)
                SetClipboardData(13u /* CF_UNICODETEXT */, memory)
            }
            CloseClipboard()
        }

        override val tones = WaveOutPlayer(scope) { run -> runOnUi(run) }

        override fun background(work: () -> Unit) {
            scope.launch { work() }
        }

        override fun runOnUi(work: () -> Unit) = io.github.omegadestroyer.pairfree.windows.runOnUi(work)

        // GitHub per-user copies use the Run key. A Store copy uses the manifest StartupTask, controlled
        // in Windows Settings, and an all-users copy's Run entry belongs to the installer in HKLM: in
        // both the in-app toggle is hidden rather than pretending a per-user entry decides it.
        override val supportsAutoStart: Boolean
            get() = InstallChannelWindows.channel == io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_PER_USER

        override val updateChannel get() = InstallChannelWindows.channel

        // The game rule watches the foreground window's process (ForegroundWindow).
        override val supportsGameAutomation: Boolean = true

        override fun foregroundExecutable(): String? = ForegroundWindow.executable()

        override fun runningWindowExecutables(): List<String> = ForegroundWindow.runningWindowExecutables()

        override fun pickExecutable(): String? = FileDialogs.pickExecutable(window)

        override fun isAutoStartEnabled(): Boolean = AutoStart.isEnabled(SelfUpdate.programPath())

        override fun setAutoStart(enabled: Boolean): Boolean = AutoStart.setEnabled(enabled, SelfUpdate.programPath())

        override val canInstallUpdates: Boolean
            get() = io.github.omegadestroyer.pairfree.shell.UpdateKey.present &&
                InstallChannelWindows.channel != io.github.omegadestroyer.pairfree.shell.InstallChannel.MICROSOFT_STORE

        override fun fetchLatestRelease() =
            SelfUpdate.get(io.github.omegadestroyer.pairfree.shell.Updates.LATEST_URL, "application/vnd.github+json")?.decodeToString()?.let { io.github.omegadestroyer.pairfree.shell.Updates.parseLatest(it) }

        override fun fetchQcyFirmware(vendorId: Int, current: String): String? =
            SelfUpdate.postJson(
                io.github.omegadestroyer.pairfree.brands.QcyFirmware.URL,
                io.github.omegadestroyer.pairfree.brands.QcyFirmware.requestBody(vendorId, current),
            )?.decodeToString()

        override fun systemLanguageTag(): String? = io.github.omegadestroyer.pairfree.windows.systemLanguageTag()

        override fun pointerPosition(): Pair<Float, Float>? = memScoped {
            val at = alloc<POINT>()
            if (GetCursorPos(at.ptr) == 0) return@memScoped null
            if (ScreenToClient(window, at.ptr) == 0) return@memScoped null
            (at.x / State.scale) to (at.y / State.scale)
        }

        override fun installUpdate(
            release: io.github.omegadestroyer.pairfree.shell.ReleaseInfo,
            onProgress: (Int) -> Unit,
            isCancelled: () -> Boolean,
        ): String? {
            var lastShown = -1
            // Where the user left the window is where the new copy opens: an update started from the
            // tray returns to the tray, one started on view comes back on view with the focus, whatever
            // the start-minimised setting says.
            val previousDesired = State.desired
            var prepared = false
            State.updateInProgress = true
            val why = try {
                SelfUpdate.install(
                    release,
                    effectiveLanguageTag(settings.language),
                    onProgress = { percent ->
                        // The settings screen's bar, and the tray tip where the user
                        // can see it even with the window hidden.
                        onProgress(percent)
                        if (percent != lastShown) {
                            lastShown = percent
                            runOnUi {
                                State.trayTip = "Sonin $percent%"
                                if (State.trayAdded) trayCall(NIM_MODIFY.convert(), State.trayTip)
                            }
                        }
                    },
                    isCancelled = isCancelled,
                    restartVisibility = when (previousDesired) {
                        DesiredVisibility.VISIBLE -> "visible"
                        DesiredVisibility.MINIMIZED -> "minimized"
                        DesiredVisibility.HIDDEN -> "hidden"
                    },
                    prepareRestart = {
                        // The new copy can only open once this one lets go of the single-instance
                        // mutex, the window and the tray; it then has to prove it is up (window at
                        // its size, tray icon in) before this copy ends. Until then this copy stays
                        // alive to put itself back if the new one never becomes ready.
                        val done = kotlin.concurrent.AtomicInt(0)
                        runOnUi {
                            saveBounds(window)
                            removeTrayIcons()
                            ShowWindow(window, SW_HIDE)
                            State.mutex?.let { ReleaseMutex(it); CloseHandle(it) }
                            State.mutex = null
                            State.mutexTaken = false
                            done.value = 1
                        }
                        while (done.value == 0) Sleep(10u)
                        prepared = true
                    },
                )
            } finally {
                State.updateInProgress = false
            }
            if (why == null) {
                // Installed and the new copy proved itself ready: this copy ends.
                PostMessageW(window, WM_QUIT_APP, 0u, 0)
            } else if (prepared) {
                // The new copy did not become ready and was stopped; this copy takes everything back.
                runOnUi {
                    if (!acquireSingleInstance(null, restarted = false)) {
                        // Another copy took over meanwhile; this one must not stay as a second.
                        PostMessageW(window, WM_QUIT_APP, 0u, 0)
                        return@runOnUi
                    }
                    State.desired = previousDesired
                    ensureTray()
                    when (previousDesired) {
                        DesiredVisibility.VISIBLE -> showWindow(window)
                        DesiredVisibility.MINIMIZED -> {
                            ShowWindow(window, SW_SHOWMINNOACTIVE)
                            State.app?.windowMinimized()
                        }
                        DesiredVisibility.HIDDEN -> hideToTray(window)
                    }
                    updateTray()
                }
            } else {
                runOnUi { ensureTray() }
            }
            return why
        }

        override fun openUrl(url: String) {
            ShellExecuteW(null, "open", url, null, null, SW_SHOWNORMAL)
        }
    }
    State.app = create(host) { requestRedraw() }
    ensureTray()
    State.app?.started()
    // Sonin's toast identity, declared once; failure only means the balloon. A Store package already
    // has its own identity, so no Start Menu shortcut is created or rewritten for it.
    if (InstallChannelWindows.isPackaged) SoninToast.usePackageIdentity() else SoninToast.ensureIdentity(SelfUpdate.programPath())
    State.desired = State.launchVisibility ?: when {
        settings.startMinimized && settings.minimizeToTray -> DesiredVisibility.HIDDEN
        settings.startMinimized -> DesiredVisibility.MINIMIZED
        else -> DesiredVisibility.VISIBLE
    }
    when (State.desired) {
        // A first start on view takes the focus too, not just a second start or a tray click.
        DesiredVisibility.VISIBLE -> showWindow(window)
        DesiredVisibility.MINIMIZED -> {
            ShowWindow(window, SW_SHOWMINNOACTIVE)
            // Starting minimised to the taskbar is background from the first moment,
            // whether or not the size message has been dispatched yet.
            State.app?.windowMinimized()
        }
        DesiredVisibility.HIDDEN -> {
            ShowWindow(window, SW_HIDE)
            setFrameRendering(window, false)
            State.app?.windowHidden()
        }
    }
    UpdateWindow(window)
    State.startupComplete = true
    // A second start that arrived while this copy was still starting asked to be shown: honour it now,
    // over the start-minimised setting, in the section it named.
    val (showAsked, sectionAsked) = consumeShowEvents()
    if (showAsked) {
        sectionAsked?.let { State.app?.openSection(it) }
        showWindow(window)
        UpdateWindow(window)
    }
    ensureTray()
    updateTray()
    maybeSignalReady()
    // An update's leftovers go without holding the start up: one try now, then a short retry timer
    // while the copy that was replaced finishes ending.
    if (!SelfUpdate.cleanUp()) {
        State.cleanupAttempts = 0
        SetTimer(window, CLEANUP_TIMER_ID, 500u, null)
    }
    syncTimer()
    val msg = alloc<MSG>()
    while (GetMessageW(msg.ptr, null, 0u, 0u) > 0) {
        TranslateMessage(msg.ptr)
        DispatchMessageW(msg.ptr)
    }
    host.tones.end()
    scope.cancel()
    GdiplusShutdown(token.value)
    State.mutex?.let { ReleaseMutex(it); CloseHandle(it) }
    State.mutex = null
    State.mutexTaken = false
}
