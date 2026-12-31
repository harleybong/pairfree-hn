package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.BatteryAlert
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.ReapplyResult
import io.github.omegadestroyer.pairfree.bluetooth.ReapplySettings
import io.github.omegadestroyer.pairfree.bluetooth.GameExitAction
import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.GameTransition
import io.github.omegadestroyer.pairfree.bluetooth.GameWatchState
import io.github.omegadestroyer.pairfree.bluetooth.ProfileSettings
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.bluetooth.executableKey
import io.github.omegadestroyer.pairfree.bluetooth.gameReading
import io.github.omegadestroyer.pairfree.bluetooth.isGameExecutable
import io.github.omegadestroyer.pairfree.bluetooth.resolveGameExit
import io.github.omegadestroyer.pairfree.bluetooth.windowsGameSettings
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.brands.QcyFirmware
import io.github.omegadestroyer.pairfree.eq.EqActions
import io.github.omegadestroyer.pairfree.eq.EqProfile
import io.github.omegadestroyer.pairfree.eq.Equalizer
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.ConnectionReport
import io.github.omegadestroyer.pairfree.protocol.Maker
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Value
import io.github.omegadestroyer.pairfree.brands.ReportInfo
import io.github.omegadestroyer.pairfree.brands.SoundcoreDriver
import io.github.omegadestroyer.pairfree.brands.SoundpeatsDriver
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.soundcore.SoundcoreState
import io.github.omegadestroyer.pairfree.protocol.soundcore.SoundcoreTouch
import io.github.omegadestroyer.pairfree.shell.Side
import io.github.omegadestroyer.pairfree.eq.BandEqTarget
import io.github.omegadestroyer.pairfree.protocol.SoundpeatsBandEq
import io.github.omegadestroyer.pairfree.protocol.hearing.HearingTable
import io.github.omegadestroyer.pairfree.protocol.hearing.HearingTables
import io.github.omegadestroyer.pairfree.eq.EqState
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.shell.SettingWords
import io.github.omegadestroyer.pairfree.shell.APP_VERSION
import io.github.omegadestroyer.pairfree.shell.ReleaseInfo
import io.github.omegadestroyer.pairfree.shell.InstallChannel
import io.github.omegadestroyer.pairfree.shell.InstallChannels
import io.github.omegadestroyer.pairfree.shell.Updates
import io.github.omegadestroyer.pairfree.shell.BUILT_IN_LOOKS
import io.github.omegadestroyer.pairfree.shell.CloseAction
import io.github.omegadestroyer.pairfree.shell.DesktopLook
import io.github.omegadestroyer.pairfree.shell.DesktopSettings
import io.github.omegadestroyer.pairfree.shell.GameRule
import io.github.omegadestroyer.pairfree.shell.GameRuleStore
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.shell.SystemTones
import io.github.omegadestroyer.pairfree.shell.HandoffControl
import io.github.omegadestroyer.pairfree.shell.HandoffProtocol
import io.github.omegadestroyer.pairfree.shell.HandoffRelease
import io.github.omegadestroyer.pairfree.shell.HandoffService
import io.github.omegadestroyer.pairfree.shell.localLanAddresses
import kotlin.math.max
import kotlin.math.min

/** What the system says about its colours: its accent colour (opaque ARGB) and whether it is in dark mode. */
data class SystemColors(val accent: Int, val night: Boolean)

/** The project's Ko-fi page, the same one the owner's other apps open. */
const val KOFI_URL = "https://ko-fi.com/harleynascimento"

enum class Tab(val titleKey: String) { HOME("tab_home"), SOUND("tab_sound"), CONTROLS("tab_controls"), DEVICE("tab_device"), SETTINGS("desktop_settings") }

/** The fixed side menu of the PC interface, as approved in the preview: home, profiles, automation, settings. */
enum class Section(val titleKey: String, val subtitleKey: String) {
    HOME("tab_earbuds", "desktop_home_subtitle"),
    PROFILES("tab_profiles", "desktop_profiles_subtitle"),
    DEVICES("tab_devices", "desktop_devices_subtitle"),
    AUTOMATION("tab_automation", "desktop_automation_subtitle"),
    SETTINGS("tab_settings", "desktop_settings_subtitle"),
}

/** What only the system can do for the app. */
interface Host {
    fun openBluetoothSettings()

    /** Brings the window back from the tray or the taskbar. */
    fun showWindow()

    /** Ends the program. */
    fun exit()

    /** True when the window starts hidden in the tray, so no QCY channel is opened before it is first shown. */
    val startsHidden: Boolean get() = false

    /**
     * True when this system can open QCY's control channel (Windows can; Linux cannot yet, because its Bluetooth LE
     * side cannot open a service read one characteristic at a time). Where it cannot, hiding to the tray releases
     * nothing and the tray never claims the control was released.
     */
    val qcyControlSupported: Boolean get() = true

    /** A short notice from the tray icon (a balloon on Windows); shown while the window is hidden. */
    fun notifyTray(title: String, body: String) {}

    /**
     * A notice with the preview's actions (change profile, open Sonin): a real
     * toast under Sonin's own name and icon where the system has one (Windows),
     * the tray notice elsewhere, where the actions simply do not show.
     */
    fun notify(title: String, body: String, actions: List<NotifyAction> = emptyList()) {
        notifyTray(title, body)
    }

    /** Where the settings file is, for the settings screen to say. */
    val settingsPath: String

    /** Lets the user pick a text file and returns its text, or null when none was picked or it cannot be read. */
    fun openTextFile(): String?

    /** Lets the user pick a file of the [pattern] kind (such as "*.mp3") and returns its name and bytes, or null when none was picked or it cannot be read. */
    fun openFile(pattern: String): Pair<String, ByteArray>?

    /** Lets the user choose where to save [text], suggesting [name]; false when none was chosen or it could not be written. */
    fun saveTextFile(name: String, text: String): Boolean

    /** True where this system can forget a paired device itself (BlueZ RemoveDevice, Windows' pairing store). */
    val canForgetDevice: Boolean get() = false

    /**
     * Forgets the pairing at [address] in the system, so the earbuds leave the paired list and must
     * be paired again to come back. Blocks: call from [background]. False where it could not.
     */
    fun forgetDevice(address: String): Boolean = false

    /** Opens a web page in the user's browser. */
    fun openUrl(url: String)

    /** Puts [text] on the clipboard. */
    fun copyText(text: String)

    /** Plays the tests' tones. */
    val tones: TonePlayer

    /** Runs [work] off the window's thread; it hands its result back through [runOnUi]. */
    fun background(work: () -> Unit)

    /** Runs [work] on the window's thread. */
    fun runOnUi(work: () -> Unit)

    /** True when this system can start the program with the system (Windows: the Run key). False where it cannot, so the settings screen hides the choice. */
    val supportsAutoStart: Boolean get() = false

    /**
     * True where the "when a game opens" automation can watch the foreground window
     * (Windows). False where it cannot yet (Linux), so the automation section declares
     * that instead of showing a broken rule.
     */
    val supportsGameAutomation: Boolean get() = false

    /** The executable of the window in front, by file name, or null where it cannot be read. */
    fun foregroundExecutable(): String? = null

    /** Executables with a visible window now, for picking a game that is running. */
    fun runningWindowExecutables(): List<String> = emptyList()

    /** Lets the user pick a game executable and returns its file name, or null. */
    fun pickExecutable(): String? = null

    /** True when the program is set to start with the system: the entry the installer offers, read as it stands now. */
    fun isAutoStartEnabled(): Boolean = false

    /** Sets whether the program starts with the system; false when it could not be changed, so the settings screen shows the entry's real state again. */
    fun setAutoStart(enabled: Boolean): Boolean = false

    /** How this copy was installed; Store and all-users copies never swap the exe themselves. */
    val updateChannel: InstallChannel get() = InstallChannel.GITHUB_PER_USER

    /** True when this copy has a key to check a downloaded update with, so it may install one. */
    val canInstallUpdates: Boolean

    /** False for a Microsoft Store copy, whose updates come from the Store, never from GitHub. */
    val canCheckUpdates: Boolean get() = InstallChannels.canCheckGitHub(updateChannel)

    /** Asks GitHub for the latest release ([Updates.LATEST_URL]); null when it could not be read. Blocks: call from [background]. */
    fun fetchLatestRelease(): ReleaseInfo?

    /** Asks QCY's server whether a newer firmware exists for [vendorId] running [current]; the answer text, or null. Blocks: call from [background]. */
    fun fetchQcyFirmware(vendorId: Int, current: String): String? = null

    /** The computer's own language tag, for the "same as the computer" choice; null where it cannot be read. */
    fun systemLanguageTag(): String? = null

    /**
     * Where the pointer is in the window, in the same logical pixels the pointer
     * events carry, or null where it cannot be read. The wheel asks only when no
     * motion has told the app where the pointer is yet.
     */
    fun pointerPosition(): Pair<Float, Float>? = null

    /**
     * Downloads, checks and installs [release] and restarts the program; returns why not (a short
     * detail the screen localizes), or null when it is restarting. Blocks: call from [background].
     * [onProgress] reports the download as a percentage and [isCancelled] is asked while it runs.
     */
    fun installUpdate(release: ReleaseInfo, onProgress: (Int) -> Unit = {}, isCancelled: () -> Boolean = { false }): String?
}

/** One action button of a notice; [run] is called on the window's thread. */
class NotifyAction(val label: String, val run: () -> Unit)

/**
 * Where the update check is. A release already found is carried through a
 * recheck and through a failure, so the Install button never vanishes just
 * because a later check or the download itself failed.
 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data class Checking(val release: ReleaseInfo? = null) : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Installing(val release: ReleaseInfo, val percent: Int = 0) : UpdateState
    data class Failed(val why: String, val release: ReleaseInfo? = null) : UpdateState

    /** The release the Install button offers in this state, if any. */
    val knownRelease: ReleaseInfo?
        get() = when (this) {
            is Checking -> release
            is Available -> release
            is Installing -> release
            is Failed -> release
            else -> null
        }
}

/** Keys the app acts on besides characters. */
enum class Key { BACKSPACE, DELETE, LEFT, RIGHT, HOME, END, ENTER, ESCAPE }

/** An entry of the tray icon's menu, which the system draws. */
sealed interface TrayItem {
    class Action(val text: String, val checked: Boolean = false, val enabled: Boolean = true, val run: () -> Unit) : TrayItem

    /** An entry that opens another menu beside it. */
    class Submenu(val text: String, val items: List<Action>) : TrayItem

    /** A line that only shows something (the earbuds' battery). */
    class Info(val text: String) : TrayItem

    data object Separator : TrayItem
}

/**
 * How long the platform waits before listing the paired devices and the sound connections again.
 * Fast while the window is on view and nothing is connected yet, so a pair arriving for sound is
 * recognised and its control reconnected within about a second; slower once connected, and slowest
 * hidden in the tray with nothing released to watch. A released QCY pair is watched at the middle
 * pace, so its leaving the sound (into the case, to the phone alone) expires the release promptly.
 * The platform loops ask this after every listing instead of sleeping a fixed ten seconds.
 */
fun adaptiveDeviceRefreshMs(windowVisible: Boolean, windowShown: Boolean, connected: Boolean, released: Boolean, hasDevice: Boolean): Long = when {
    windowVisible && !connected -> 1_000
    windowVisible -> 3_000
    released -> 4_000
    windowShown && !hasDevice -> 2_000
    windowShown -> 5_000
    connected -> 10_000
    else -> 8_000
}

/**
 * The desktop app's window content, the same on every system: the sidebar (the earbuds, the tabs, the look and the version) and the
 * current tab at its right. The system's window code feeds it the pointer and asks it to draw ([render]); [invalidate] is how it asks
 * for another frame. Everything it shows comes from the shared connection, strings, looks and settings.
 */
class DesktopApp(
    private val connection: EarbudsConnection,
    private val equalizer: Equalizer,
    val settings: DesktopSettings,
    private val host: Host,
    private val system: () -> SystemColors,
    private val requestFrame: () -> Unit,
    /** Runs a call on the connection where it lives: its own thread, since the connection is not thread safe. */
    private val onConnection: (() -> Unit) -> Unit,
) {
    private fun act(block: EarbudsConnection.() -> Unit) = onConnection { connection.block() }

    /** Bursts of changes ask for one frame, not one per change: the flag clears when that frame is drawn. */
    private var frameAsked = false

    private fun invalidate() {
        if (frameAsked) return
        frameAsked = true
        requestFrame()
    }

    private var tab = Tab.HOME
    private var section = Section.HOME

    /**
     * Opens a section by name, for a Start menu function shortcut (`--tab=profiles` and the like).
     * The classic layout reads the same section and its tab is mapped with it, so a shortcut to
     * Ajustes or Perfis lands there in either layout instead of staying on the classic home.
     */
    fun openSection(name: String?) {
        val next = when (name) {
            "profiles" -> Section.PROFILES
            "automation" -> Section.AUTOMATION
            "devices" -> Section.DEVICES
            "settings" -> Section.SETTINGS
            else -> Section.HOME
        }
        goSection(next)
    }

    /** The classic tab a section shows as; profiles, automation and devices keep their own section body. */
    private fun tabFor(sec: Section): Tab = if (sec == Section.SETTINGS) Tab.SETTINGS else Tab.HOME

    /** Goes to [sec], stopping a page opened in another section so it never haunts the new one. */
    private fun goSection(sec: Section) {
        if (sec != section) leavePage()
        section = sec
        tab = tabFor(sec)
        scroll = 0f
        profileNotice = null
        eqMessage = null
        invalidate()
    }

    /** Goes to a detail or classic tab; the section follows it, and a page of the old tab stops. */
    private fun goTab(next: Tab) {
        if (next != tab) leavePage()
        tab = next
        section = if (next == Tab.SETTINGS) Section.SETTINGS else Section.HOME
        scroll = 0f
        profileNotice = null
        eqMessage = null
        invalidate()
    }
    private var scroll = 0f
    /** The classic sidebar's own scroll, for a long paired list; the new menu never scrolls. */
    private var sidebarScroll = 0f
    private var sidebarHeight = 0f
    private var sidebarWidth = 216f
    private var pointerX = -1f
    private var contentHeight = 0f
    private var viewHeight = 0f
    private var hover: String? = null
    private var pressed: String? = null
    private var hits: List<Clickable> = emptyList()

    @kotlin.concurrent.Volatile
    private var devices: List<Paired> = emptyList()

    @kotlin.concurrent.Volatile
    private var device: Paired? = null

    @kotlin.concurrent.Volatile
    private var scanned = false

    /** The earbuds shown, for the code that opens their equalizer. */
    val currentDevice: Paired? get() = device

    /** Whether the window is out of the tray; it starts hidden only where the system starts it in the tray. */
    @kotlin.concurrent.Volatile
    private var windowShown = !host.startsHidden

    /** Minimised to the taskbar: not on view, so the connection polls as background, but nothing was released. */
    @kotlin.concurrent.Volatile
    private var windowMinimized = false

    /** Really on view: out of the tray and not minimised. */
    private val windowVisible: Boolean get() = windowShown && !windowMinimized

    init {
        connection.setForeground(windowShown)
    }

    /** How long the platform should wait before listing devices again; see [adaptiveDeviceRefreshMs]. */
    fun deviceRefreshDelayMs(): Long = adaptiveDeviceRefreshMs(
        windowVisible = windowVisible,
        windowShown = windowShown,
        connected = connection.status.value is LinkStatus.Connected,
        released = releasedQcy != null,
        hasDevice = device != null,
    )

    private fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    /** True while the phone's handoff hold keeps this computer from retaking [address]'s control. */
    private fun handoffHeld(address: String): Boolean =
        handoffHoldAddress == address && nowMs() < handoffHoldUntilMs

    private fun clearHandoffHold() {
        handoffHoldAddress = null
        handoffHoldUntilMs = 0
    }

    /** Keeps [d] as the released pair, stamping when, so its kept reading can expire. */
    private fun markReleased(d: Paired) {
        releasedQcy = d
        releasedAtMs = nowMs()
    }

    /** A kept reading is shown only while it is recent; past that the tray says disconnected instead. */
    private fun releasedReadingFresh(): Boolean = releasedAtMs > 0 && nowMs() - releasedAtMs < RELEASED_READING_TTL_MS

    /**
     * The QCY earbuds whose control channel was let go when the window hid to the tray, kept so showing the window
     * reconnects them and the tray menu can offer to connect the control without opening the window. QCY earbuds
     * stop advertising while PairFree holds their LE channel, so holding it in the tray would keep the phone from
     * reaching them, as on Android, where closing the screens releases the channel. Null when nothing was released:
     * another brand, a manual disconnect, a connection that succeeded, or earbuds no longer paired.
     */
    @kotlin.concurrent.Volatile
    private var releasedQcy: Paired? = null
    private var manuallyDisconnected = false

    /** The last reading before the QCY channel was let go, for the tray menu and tip. */
    @kotlin.concurrent.Volatile
    private var releasedState: EarbudState = EarbudState()

    /** When the QCY channel was let go, so a reading kept past its welcome is not shown as current. */
    @kotlin.concurrent.Volatile
    private var releasedAtMs: Long = 0

    /**
     * The pair whose control the phone asked for through the local handoff, and until when this
     * computer must not take it back on its own: showing the window or the sound arriving here does
     * not reconnect it while the hold stands. Pressing Connect control by hand, the sound leaving
     * and returning, or the hold running out ends it.
     */
    @kotlin.concurrent.Volatile
    private var handoffHoldAddress: String? = null

    @kotlin.concurrent.Volatile
    private var handoffHoldUntilMs: Long = 0

    /** Why the handoff server could not start, for Settings; null where it runs or is off. */
    @kotlin.concurrent.Volatile
    private var handoffFailed: Boolean = false

    /** The local handoff server, where the user turned it on; see Handoff.kt for the protocol. */
    private val handoff = HandoffService(settings, object : HandoffControl {
        override fun release(address: String?) = releaseControlForHandoff(address)
        override fun isFree(address: String?): Boolean {
            val status = connection.status.value
            return status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting ||
                (address != null && when (status) {
                    is LinkStatus.Connected -> status.device.address != address
                    is LinkStatus.Connecting -> status.device.address != address
                    is LinkStatus.Reconnecting -> status.device.address != address
                    else -> true
                })
        }
        override fun status(): Pair<String?, Boolean> {
            val status = connection.status.value
            val held = status is LinkStatus.Connected || status is LinkStatus.Connecting || status is LinkStatus.Reconnecting
            val address = when (status) {
                is LinkStatus.Connected -> status.device.address
                is LinkStatus.Connecting -> status.device.address
                is LinkStatus.Reconnecting -> status.device.address
                else -> device?.address
            }
            return address to held
        }
    }) { address ->
        host.notify(
            strings.text("desktop_handoff_released_title"),
            strings.text("desktop_handoff_released_body", devices.firstOrNull { it.address == address }?.shownName ?: address),
            listOf(openAction()),
        )
        invalidate()
    }

    /**
     * The addresses this computer has connected for sound, as the system last listed them (the paired list is
     * refreshed while the app runs). A known QCY pair in here whose control channel is not open is shown as
     * connected for sound with the control released, instead of as plain disconnected: with multipoint the
     * sound can be here while the phone holds the control. Nothing is opened or held to know this.
     */
    @kotlin.concurrent.Volatile
    private var soundConnected: Set<String> = emptySet()

    /** True while the tray menu's Connect control is opening the channel; its failure is told once, with no retry. */
    @kotlin.concurrent.Volatile
    private var connectingControl = false

    /** The use profile applying now, if any; the cards do not take presses meanwhile. */
    @kotlin.concurrent.Volatile
    private var applyingProfile: UseProfile? = null

    /** The short outcome of the last profile application or reapply, under the profile cards. */
    @kotlin.concurrent.Volatile
    private var profileNotice: String? = null

    /** The game rule of each pair, kept in the settings; the watcher's debounce per address. */
    private val gameRules = GameRuleStore(settings)
    private val gameWatch = mutableMapOf<String, GameWatchState>()

    /**
     * The eligible game rules as last read, keyed by the paired addresses and the settings revision:
     * the poll runs every couple of seconds and re-reading and re-parsing every rule each time was
     * the whole cost where no rule is on. Any settings write moves the revision and rereads.
     */
    private var gameEligibleCache: Pair<Pair<List<String>, Int>, List<Pair<String, GameRule>>>? = null

    /** The last foreground executable and whether each rule's list matches it, for the same reason. */
    private var gameForegroundCache: Pair<String, Map<Set<String>, Boolean>>? = null

    /** Executables with a window, as last listed for the automation section. */
    @kotlin.concurrent.Volatile
    private var runningExecutables: List<String> = emptyList()

    /** The short outcome of the last game rule application, in the automation section. */
    @kotlin.concurrent.Volatile
    private var gameNotice: String? = null

    /** The pair [gameNotice] is about, and whether it is the skipped notice the user can dismiss for its rule. */
    @kotlin.concurrent.Volatile
    private var gameNoticeAddress: String? = null

    @kotlin.concurrent.Volatile
    private var gameNoticeDismissible = false

    /**
     * A game application waiting for a control channel opened only for it (the
     * QCY pair released to the tray, or minimised): when the channel opens it
     * applies, and [releaseAfter] lets the channel go again where the window
     * is still out of view, so the phone keeps the control the rest of the time.
     */
    private class PendingGameApply(
        val device: Paired,
        val profile: UseProfile,
        val values: ProfileSettings,
        val appliedName: String,
        var releaseAfter: Boolean,
        val capturePrevious: Boolean,
    )

    @kotlin.concurrent.Volatile
    private var pendingGameApply: PendingGameApply? = null

    /** The reapply outcome already announced, so one connection announces it once. */
    private var seenReapply: ReapplyResult? = null

    /** The device whose connection toast already went out, so one connection announces once. */
    private var announcedConnection: String? = null

    /** The reapply choice just made on screen, shown at once while its write goes to the connection. */
    private var reapplyChoice: Pair<String, ReapplySettings>? = null

    private var eqBand = 0
    private var eqAboutQ = false

    @kotlin.concurrent.Volatile
    private var update: UpdateState = UpdateState.Idle

    /** Set by the settings screen's Cancel while an update downloads; the host asks it as it goes. */
    @kotlin.concurrent.Volatile
    private var updateCancelled = false

    /** Looks for a newer release on GitHub, in the background. Only when the user allowed it or pressed Check now. */
    fun checkForUpdate() {
        if (!host.canCheckUpdates) return
        if (update is UpdateState.Checking || update is UpdateState.Installing) return
        // A recheck after a failure keeps the release already found, so its
        // Install button stays through the check and through another failure.
        val known = update.knownRelease
        update = UpdateState.Checking(known)
        invalidate()
        host.background {
            val release = host.fetchLatestRelease()
            host.runOnUi {
                update = when {
                    release == null -> UpdateState.Failed("GitHub", known)
                    Updates.isNewer(release.version, APP_VERSION) -> UpdateState.Available(release)
                    else -> UpdateState.UpToDate
                }
                invalidate()
            }
        }
    }

    private fun installUpdate(release: ReleaseInfo) {
        if (update is UpdateState.Installing) return
        updateCancelled = false
        update = UpdateState.Installing(release, 0)
        invalidate()
        host.background {
            val why = host.installUpdate(
                release,
                onProgress = { percent ->
                    host.runOnUi {
                        val now = update
                        if (now is UpdateState.Installing && now.release == release && now.percent != percent) {
                            update = now.copy(percent = percent.coerceIn(0, 100))
                            invalidate()
                        }
                    }
                },
                isCancelled = { updateCancelled },
            )
            host.runOnUi {
                // A failure keeps the release, so Install can be pressed again
                // without checking first; success means this copy is ending.
                if (why != null) update = UpdateState.Failed(why, release)
                invalidate()
            }
        }
    }

    /** The settings screen's Cancel for a downloading update; past the download it no longer applies. */
    private fun cancelUpdate() {
        val now = update
        if (now is UpdateState.Installing && now.percent < 90) updateCancelled = true
    }

    /** Called once when the window is up: asks the question on the first run, else checks if the user said so. */
    fun started() {
        // Left on in Settings, the handoff server listens from the start, tray or window: the phone
        // asks for the control precisely while nobody is looking at this computer.
        if (settings.handoffEnabled && !handoff.running) handoffFailed = !handoff.start()
        if (!host.canCheckUpdates) return
        when (settings.checkForUpdates) {
            null -> {
                dialog = Dialog(
                    strings.text("desktop_update_question_title"), strings.text("desktop_update_question"), strings.text("desktop_update_yes"), false, "",
                    cancel = strings.text("desktop_update_no"), onCancel = { settings.checkForUpdates = false },
                ) {
                    settings.checkForUpdates = true
                    checkForUpdate()
                }
                invalidate()
            }
            true -> checkForUpdate()
            false -> Unit
        }
    }
    private var page: Page? = null

    /** The section the open page belongs to; it draws only there, and leaving the section stops it. */
    private var pageSection: Section? = null

    /** True while a screen shows something that moves with time: a test, or a profile applying. */
    val animating: Boolean get() = page?.animating == true || applyingProfile != null

    /** How often the platform should ask for a frame while [animating]. */
    val frameDelayMs: Int get() = page?.frameDelayMs ?: 50

    /**
     * The window was minimised without going to the tray: stop a tone or a test that would otherwise run
     * unseen, and the connection polls as background until it is restored ([windowShown]). The control
     * channel stays, as it did before; hiding to the tray is [windowHidden].
     */
    fun windowMinimized() {
        windowMinimized = true
        connection.setForeground(false)
        page?.windowHidden()
        invalidate()
    }

    private fun openPage(p: Page) {
        page?.stop()
        page = p
        pageSection = section
        scroll = 0f
        invalidate()
    }

    private fun closePage() {
        page = null
        pageSection = null
        // What the page changed (edited profiles, a curve) is read again, not
        // served from the tree kept before it opened.
        contentCache = null
        contentKey = null
        rowsCache = null
        rowsKey = null
        scroll = 0f
        invalidate()
    }

    /** Stops and drops the open page without drawing its section again (navigation, a device switch). */
    private fun leavePage() {
        page?.stop()
        page = null
        pageSection = null
    }

    /** The hearing test PairFree runs for [d], where its brand's app has one that becomes an EQ (SOUNDPEATS'), or any custom curve of three bands or more. */
    private fun hearingTable(d: Paired, eq: EqState?): HearingTable? = when {
        eq == null -> null
        d.brand == io.github.omegadestroyer.pairfree.protocol.Maker.SOUNDPEATS && (eq.target as? BandEqTarget)?.source is SoundpeatsBandEq -> HearingTables.SOUNDPEATS
        eq.target.hasCustom && eq.layout.bands.size >= 3 -> HearingTables.SOUNDPEATS
        else -> null
    }
    private var controlsSide = Side.LEFT
    private var reportCopied = false
    private var connectionReportCopied = false

    private companion object {
        const val ISSUES = "https://github.com/harleybong/pairfree-hn/issues"

        /** How long a released pair's last reading may stand in the tray before it counts as stale. */
        const val RELEASED_READING_TTL_MS = 30 * 60_000L

        /** How long a phone handoff keeps this computer from retaking the control on its own. */
        const val HANDOFF_HOLD_MS = 30 * 60_000L
    }
    private val rowState = RowState()
    private val rowCallbacks = RowCallbacks(
        change = { change -> act { changeSetting(change) } },
        confirm = { title, body, confirm, onConfirm ->
            dialog = Dialog(title, body, confirm, false, "") { onConfirm() }
            invalidate()
        },
        notice = { title, body ->
            dialog = Dialog(title, body, strings.text("close"), false, "", single = true) { }
            invalidate()
        },
        askText = { title, hint, max, confirm, onDone ->
            dialog = Dialog(title, null, confirm, true, "", hint, max) { onDone(it) }
            invalidate()
        },
        openUrl = { host.openUrl(it) },
        pickFile = { pattern -> host.openFile(pattern) },
        changed = { invalidate() },
    )

    private data class RowsKey(
        val tab: SettingTab,
        val groups: List<SettingGroup>,
        val theme: Theme,
        val strings: DesktopStrings,
        val expanded: String?,
        val pending: Map<String, Int>,
        val openGroups: Set<String>,
        val excludeKeys: Set<String>,
    )

    private var rowsCache: List<Widget>? = null
    private var rowsKey: RowsKey? = null

    /** The brand's own settings for [tab], as panels, rebuilt only when what they show changes. */
    /** The multipoint peer list, only where the protocol exposes it; no list, no Devices section. */
    private fun peerGroups() = connection.settings.value.filter { it.key.contains("peers") && it.settings.isNotEmpty() }

    /**
     * Rows the home already shows natively, so its HOME groups never duplicate them: the noise modes
     * and the quick switches the earbuds report as commands, and the scene or strength a command
     * level already carries. A brand that reports those only as rows (QCY) keeps its rows.
     */
    private fun homeExcludeKeys(state: EarbudState): Set<String> {
        val out = mutableSetOf<String>()
        if (state.supports(Command.ANC_MODE)) out += setOf("anc", "ambient_sound")
        if (state.supports(Command.GAME_MODE)) out += "game_mode"
        if (state.supports(Command.MULTIPOINT)) out += "multipoint"
        if (state.supports(Command.IN_EAR_DETECTION)) out += "in_ear_detection"
        if (state.supports(Command.LDAC)) out += "ldac"
        if (state.levels(Command.ANC_LEVEL).isNotEmpty()) out += setOf("anc_scene", "anc_scene_level", "anc_level", "noise_strength")
        if (state.levels(Command.TRANSPARENCY_LEVEL).isNotEmpty()) out += setOf("transparency_strength", "transparency_mode")
        return out
    }

    private fun rows(tab: SettingTab, theme: Theme, peers: Boolean = false): List<Widget> {
        val groups = if (peers) peerGroups() else connection.settings.value.filterNot { it.key.contains("peers") }
        val exclude = if (tab == SettingTab.HOME && !peers) homeExcludeKeys(connection.state.value) else emptySet()
        val key = RowsKey(if (peers) SettingTab.HOME else tab, groups, theme, strings, rowState.expanded, rowState.pending.toMap(), rowState.openGroups.toSet(), exclude)
        val cached = rowsCache
        if (cached != null && key == rowsKey) return cached
        return SettingRows(groups, tab, SettingWords(strings), strings, theme, rowState, rowCallbacks, exclude).panels().also {
            rowsCache = it
            rowsKey = key
        }
    }
    private var eqMessage: String? = null
    private var dialog: Dialog? = null

    /** A question over the window: a name to type, or a confirmation; [single] shows only the confirm button. */
    private class Dialog(val title: String, val body: String?, val confirm: String, val field: Boolean, var text: String, val hint: String = "", val max: Int = 24, val cancel: String? = null, val onCancel: () -> Unit = {}, val single: Boolean = false, val onConfirm: (String) -> Unit) {
        var caret = text.length
    }

    /** The equalizer's actions, run where the connection lives. */
    private val eqActions = object : EqActions {
        override fun select(profile: EqProfile) = onConnection { equalizer.select(profile) }
        override fun startNew() = onConnection { equalizer.startNew() }
        override fun setGain(band: Int, db: Double) = onConnection { equalizer.setGain(band, db) }
        override fun setPreamp(db: Int) = onConnection { equalizer.setPreamp(db) }
        override fun setBand(band: Int, hz: Int, q: Double) = onConnection { equalizer.setBand(band, hz, q) }
        override fun resetBands() = onConnection { equalizer.resetBands() }
        override fun save(name: String) = onConnection { equalizer.save(name) }
        override fun applyCurve(name: String, gains: List<Int>) = onConnection { equalizer.applyCurve(name, gains) }
        override fun preview(gains: List<Int>) = onConnection { equalizer.preview(gains) }
        override fun previewDb(gains: List<Double>, tune: List<io.github.omegadestroyer.pairfree.protocol.EqBandTune>?) = onConnection { equalizer.previewDb(gains, tune) }
        override fun delete(profile: EqProfile) = onConnection { equalizer.delete(profile) }
        override fun exportJson(): String = equalizer.exportJson()
        override fun importJson(text: String): Boolean = false
    }

    /** Strings follow the settings; "same as the computer" reads the computer's own tag, never English by default. */
    private var strings = DesktopStrings(settings.language ?: host.systemLanguageTag())

    private var themeCache: Theme? = null
    private var themeLook: String? = null
    private var themeNight = false
    private var themeAccent = 0
    private var themeClassic = false

    private fun theme(): Theme {
        val sys = system()
        val night = settings.nightOverride ?: sys.night
        val cached = themeCache
        if (cached != null && themeLook == settings.look && themeNight == night && themeAccent == sys.accent && themeClassic == settings.layoutClassic) return cached
        val base = DesktopLook.byId(settings.look)
        // The new interface always draws in the preview's own graphite
        // palette, whatever look is chosen (OLED included): the preview's
        // light graphite by day, its dark graphite at night. Only the
        // classic layout keeps the chosen look's colours.
        val look = if (!settings.layoutClassic) previewLook(base) else base
        return Theme(look, night, SystemTones(sys.accent)).also {
            themeCache = it
            themeLook = settings.look
            themeNight = night
            themeAccent = sys.accent
            themeClassic = settings.layoutClassic
        }
    }

    /** Whether the window is drawing dark now, forced or from the computer. */
    private fun nightNow(): Boolean = settings.nightOverride ?: system().night

    /**
     * The earbuds Windows has paired, as the system last listed them. The earbuds shown stay while they are in the list; with none shown,
     * the ones used last are opened, else the first. Called from any thread.
     */
    fun setDevices(list: List<Paired>, soundConnectedAddresses: Set<String> = emptySet()) {
        val sound = soundConnectedAddresses.map { it.lowercase() }.toSet()
        val previousSound = soundConnected
        // The refresh runs every few seconds: an unchanged list redraws nothing.
        if (scanned && devices == list && soundConnected == sound) return
        devices = list
        soundConnected = sound
        scanned = true
        // Earbuds that are no longer paired are not reconnected when the window comes back.
        if (releasedQcy != null && list.none { it.address == releasedQcy?.address }) {
            releasedQcy = null
            releasedState = EarbudState()
            connectingControl = false
        }
        // The released pair left the sound here (into the case, or to the phone alone): the release
        // expires with it, so the tray stops showing its last battery and modes as if they were
        // current and the window does not reconnect a pair that is no longer here. The handoff hold
        // expires the same way, so the next arrival is a fresh one.
        val released = releasedQcy
        val statusNow = connection.status.value
        if (released != null && released.address.lowercase() !in sound &&
            (statusNow is LinkStatus.Idle || statusNow is LinkStatus.Failed)
        ) {
            releasedQcy = null
            releasedState = EarbudState()
            connectingControl = false
        }
        if (handoffHoldAddress != null && handoffHoldAddress!!.lowercase() !in sound) clearHandoffHold()
        val current = device
        val stillThere = current?.let { shown -> list.firstOrNull { it.address == shown.address } }
        if (stillThere != null) {
            // The same pair with fresher facts (name, model): show those, not the stale copy.
            device = stillThere
            // The pair just arrived for sound while the window is on view: take its control back at
            // once instead of waiting for a press, unless the phone holds it through the handoff.
            // An arrival after leaving also ends a manual disconnect: reconnecting the sound was
            // the user's own doing.
            val arrived = stillThere.address.lowercase() in sound && stillThere.address.lowercase() !in previousSound
            if (arrived && windowVisible && !handoffHeld(stillThere.address)) {
                val status = connection.status.value
                if (status is LinkStatus.Idle || status is LinkStatus.Failed) {
                    manuallyDisconnected = false
                    if (stillThere.brand == Maker.QCY && host.qcyControlSupported) markReleased(stillThere)
                    act { connect(stillThere) }
                }
            }
        } else {
            val next = list.firstOrNull { it.address.equals(settings.lastDevice, ignoreCase = true) } ?: list.firstOrNull()
            // A real automatic switch (the shown pair went away) clears the page,
            // dialog and notices of the old pair and remembers the new one's
            // address; the first pick at start clears and remembers nothing, so
            // a remembered pair that is only absent for now is not forgotten.
            if (current != null) {
                clearForDeviceSwitch()
                if (next != null) settings.lastDevice = next.address
            }
            device = next
            when {
                next == null -> {
                    releasedQcy = null
                    releasedState = EarbudState()
                    connectingControl = false
                    act { disconnect() }
                }
                // Hidden in the tray from the start, or the shown earbuds went away while hidden: a QCY channel is
                // not opened behind the user's back. It is kept as released, so the tray menu says the control is
                // free and showing the window connects it. Only where the sound is really here, though:
                // a pair merely paired is disconnected, not released, and shows no kept reading.
                !windowShown && next.brand == Maker.QCY && host.qcyControlSupported &&
                    next.address.lowercase() in sound -> {
                    markReleased(next)
                }
                !windowShown && next.brand == Maker.QCY && host.qcyControlSupported -> Unit
                handoffHeld(next.address) -> markReleased(next)
                else -> act { connect(next) }
            }
        }
        invalidate()
    }

    /**
     * Everything that belonged to the pair being left: its page, dialog, notices,
     * row state and kept trees. Nothing of the old pair is shown for the new one.
     */
    private fun clearForDeviceSwitch() {
        leavePage()
        dialog = null
        profileNotice = null
        gameNotice = null
        gameNoticeAddress = null
        gameNoticeDismissible = false
        eqMessage = null
        reportCopied = false
        connectionReportCopied = false
        reapplyChoice = null
        eqBand = 0
        eqAboutQ = false
        controlsSide = Side.LEFT
        rowState.expanded = null
        rowState.pending.clear()
        rowState.senders.clear()
        rowState.openGroups.clear()
        hover = null
        pressed = null
        if (pendingGameApply != null) {
            pendingGameApply = null
            applyingProfile = null
        }
        seenReapply = connection.lastReapply.value
        announcedConnection = null
        clearCaches()
    }

    private fun select(d: Paired) {
        if (d.address == device?.address) return
        clearHandoffHold()
        clearForDeviceSwitch()
        releasedQcy = null
        manuallyDisconnected = false
        connectingControl = false
        device = d
        settings.lastDevice = d.address
        tab = Tab.HOME
        section = Section.HOME
        scroll = 0f
        act { connect(d) }
        invalidate()
    }

    /** True when this computer has [d] connected for sound, as the system last listed it. */
    private fun isSoundConnected(d: Paired): Boolean = d.address.lowercase() in soundConnected

    /**
     * True when [d] is known here and connected for sound, or was released to the tray, but its QCY control
     * channel is not open: the control is free for the phone, and the last reading and a way back are shown
     * instead of the pair vanishing into a plain disconnected. No channel is held to show this.
     */
    private fun soundOnly(d: Paired, status: LinkStatus): Boolean =
        d.brand == Maker.QCY && host.qcyControlSupported &&
            (status is LinkStatus.Idle || status is LinkStatus.Failed) &&
            (isSoundConnected(d) || releasedQcy?.address == d.address)

    /** The scale the kept widgets were measured at: they are measured again when the window moves to a display of another one. */
    private var measuredAtScale = 1f

    fun render(canvas: Canvas, width: Float, height: Float) {
        frameAsked = false
        try {
            draw(canvas, width, height)
        } finally {
            canvas.close()
        }
    }

    /** Every kept tree and wrapping goes: scale, language, layout or theme changed under them. */
    private fun clearCaches() {
        sidebarCache = null
        rowsCache = null
        contentCache = null
        contentKey = null
        settingsCache = null
        settingsKey = null
        clearLabelWrapCache()
    }

    private fun draw(canvas: Canvas, width: Float, height: Float) {
        if (canvas.scale != measuredAtScale) {
            // Another display scale: every kept tree was measured at the old one, labels included.
            measuredAtScale = canvas.scale
            clearCaches()
        }
        val theme = theme()
        val ctx = Ctx(canvas, theme, hover, pressed)
        canvas.fillRoundRect(0f, 0f, width, height, 0f, theme.background)
        val sideWidth = if (settings.layoutClassic) min(216f, width * 0.3f) else 216f
        val clickables = mutableListOf<Clickable>()

        sidebarWidth = sideWidth
        val side = sidebar(theme, height)
        // The preview's side menu: 216 wide, padding 20 by 14, on the window's
        // own background with a hairline at its edge. Classic keeps its panel,
        // and its long device list scrolls inside it instead of cutting off.
        if (settings.layoutClassic) {
            side.place(ctx, 16f, 16f, sideWidth - 32f)
            sidebarHeight = side.h + 32f
            sidebarScroll = sidebarScroll.coerceIn(0f, max(0f, sidebarHeight - height))
            if (sidebarScroll > 0f) side.shift(-sidebarScroll)
            canvas.fillRoundRect(0f, 0f, sideWidth, height, 0f, theme.panel)
        } else {
            sidebarScroll = 0f
            side.place(ctx, 14f, 20f, sideWidth - 28f)
            canvas.fillRoundRect(0f, 0f, sideWidth, height, 0f, theme.background)
        }
        canvas.line(sideWidth - 0.5f, 0f, sideWidth - 0.5f, height, theme.hairline, 1f)
        canvas.pushClip(0f, 0f, sideWidth, height)
        side.draw(ctx)
        canvas.popClip()
        side.collect(clickables)
        if (settings.layoutClassic && sidebarHeight > height) {
            val track = height - 8f
            val thumb = max(30f, track * height / sidebarHeight)
            val top = 4f + (track - thumb) * (sidebarScroll / (sidebarHeight - height))
            canvas.fillRoundRect(sideWidth - 8f, top, 4f, thumb, 2f, theme.withAlpha(theme.label, 0.5f))
        }

        val contentX = sideWidth + 24f
        val contentW = max(200f, width - contentX - 24f)
        viewHeight = height
        val content = content(theme, contentW >= 640f)
        content.place(ctx, contentX, 24f - scroll, contentW)
        contentHeight = content.h + 48f
        scroll = scroll.coerceIn(0f, max(0f, contentHeight - viewHeight))
        canvas.pushClip(sideWidth, 0f, width - sideWidth, height)
        content.draw(ctx)
        canvas.popClip()
        content.collect(clickables)
        clickables.removeAll { !it.enabled }
        hits = clickables
        if (contentHeight > viewHeight) scrollbar(canvas, theme, width, height)
        dialog?.let { hits = drawDialog(ctx, it, width, height) }
    }

    /** The open dialog over a dimmed window; returns what can be pressed while it is open. */
    private fun drawDialog(ctx: Ctx, d: Dialog, width: Float, height: Float): List<Clickable> {
        val t = ctx.theme
        val s = strings
        ctx.canvas.fillRoundRect(0f, 0f, width, height, 0f, t.withAlpha(t.background, 0.75f))
        // Every overlay carries a visible X, never only Escape or the cancel button.
        val parts = mutableListOf<Widget>(
            Split(
                Label(d.title, t.heading),
                Button("✕", "dialog_close") { d.onCancel(); closeDialog() },
                44f,
            ),
        )
        d.body?.let { parts += Label(it, t.body, t.secondaryText) }
        if (d.field) parts += TextField(d.text, d.caret, d.hint, true, "dialog_field") {}
        parts += if (d.single) {
            Row(listOf(Button(d.confirm, "dialog_ok", primary = true) { confirmDialog() }), 8f)
        } else {
            Row(listOf(Button(d.cancel ?: s.text("cancel"), "dialog_cancel") { d.onCancel(); closeDialog() }, Button(d.confirm, "dialog_ok", primary = true) { confirmDialog() }), 8f)
        }
        val box = Panel(Column(parts, 14f), 20f)
        val w = min(420f, width - 48f)
        box.place(ctx, (width - w) / 2f, 0f, w)
        box.shift(max(24f, (height - box.h) / 2f))
        box.draw(ctx)
        val clickables = mutableListOf<Clickable>()
        box.collect(clickables)
        return clickables
    }

    private fun closeDialog() {
        dialog = null
        invalidate()
    }

    private fun confirmDialog() {
        val d = dialog ?: return
        dialog = null
        d.onConfirm(d.text)
        invalidate()
    }

    // ---- the keyboard ----

    /** A typed character; only a dialog's text box takes them. */
    fun keyChar(c: Char) {
        val d = dialog ?: return
        if (!d.field || c.code < 32 || c.code == 127 || d.text.length >= d.max) return
        d.text = d.text.substring(0, d.caret) + c + d.text.substring(d.caret)
        d.caret++
        invalidate()
    }

    fun keyDown(key: Key) {
        val d = dialog ?: return
        when (key) {
            Key.ESCAPE -> { d.onCancel(); closeDialog(); return }
            Key.ENTER -> { confirmDialog(); return }
            Key.BACKSPACE -> if (d.caret > 0) { d.text = d.text.removeRange(d.caret - 1, d.caret); d.caret-- }
            Key.DELETE -> if (d.caret < d.text.length) d.text = d.text.removeRange(d.caret, d.caret + 1)
            Key.LEFT -> d.caret = max(0, d.caret - 1)
            Key.RIGHT -> d.caret = min(d.text.length, d.caret + 1)
            Key.HOME -> d.caret = 0
            Key.END -> d.caret = d.text.length
        }
        invalidate()
    }

    private fun scrollbar(canvas: Canvas, theme: Theme, width: Float, height: Float) {
        val track = height - 8f
        val thumb = max(30f, track * viewHeight / contentHeight)
        val top = 4f + (track - thumb) * (scroll / (contentHeight - viewHeight))
        canvas.fillRoundRect(width - 8f, top, 4f, thumb, 2f, theme.withAlpha(theme.label, 0.5f))
    }

    private fun linkLine(status: LinkStatus): String = when (status) {
        is LinkStatus.Connected -> strings.text("connected")
        is LinkStatus.Reconnecting -> strings.text("reconnecting")
        is LinkStatus.Idle -> strings.text("disconnected")
        is LinkStatus.Failed -> strings.text("failed_lost", status.device.name)
        else -> strings.text("connecting")
    }

    private data class SidebarKey(
        val theme: Theme,
        val strings: DesktopStrings,
        val devices: List<Paired>,
        val current: Paired?,
        val battery: String?,
        val status: LinkStatus,
        val tab: Tab,
        val section: Section,
        val classic: Boolean,
        val update: UpdateState,
        val soundConnected: Set<String>,
        val released: String?,
        val peers: Int,
        val windowHeight: Float,
    )

    private var sidebarCache: Widget? = null
    private var sidebarKey: SidebarKey? = null

    private data class SettingsKey(
        val theme: Theme,
        val strings: DesktopStrings,
        val language: String?,
        val look: String,
        val closeAction: CloseAction?,
        val minimizeToTray: Boolean,
        val startMinimized: Boolean,
        val checkForUpdates: Boolean?,
        val update: UpdateState,
        val settingsPath: String,
        val canInstallUpdates: Boolean,
        val layoutClassic: Boolean,
        val autoStart: Boolean?,
        val updateChannel: InstallChannel,
        val writeError: String?,
        val notes: List<String>,
        val trayCaseIcon: Boolean,
        val handoffEnabled: Boolean,
        val handoffFailed: Boolean,
        val handoffCode: String?,
        val handoffPaired: String?,
    )

    private var settingsCache: Widget? = null
    private var settingsKey: SettingsKey? = null

    private fun sidebar(theme: Theme, windowHeight: Float): Widget {
        val s = strings
        val state = connection.state.value
        val status = connection.status.value
        val current = device
        val shown = current?.let { if (soundOnly(it, status)) lastReadingState(it) else state }
        // No kept battery in the sidebar once the pair is disconnected: the last reading belongs to
        // the released state, where it is labelled as such, not to a plain disconnected pair.
        val battery = if (current != null && (trayLive(current) || soundOnly(current, status))) {
            shown?.let { batteryLine(it, modelOf(current, it)?.form ?: Form.EARBUDS) }
        } else {
            null
        }
        val key = SidebarKey(theme, s, devices, current, battery, status, tab, section, settings.layoutClassic, update, soundConnected, releasedQcy?.address, peerGroups().size, windowHeight)
        val cached = sidebarCache
        if (cached != null && key == sidebarKey) return cached
        if (settings.layoutClassic) return classicSidebar(theme, current, state, status).also {
            sidebarCache = it
            sidebarKey = key
        }
        // The preview's side menu: the orange mark and Sonin, the connected
        // device under it with its green dot, then only Fones, Perfis e som
        // and Ajustes as nav entries, the footer line and the version.
        // Automation and the paired devices stay one press away inside
        // Perfis e som and Ajustes, never as menu entries of their own. The
        // new/classic choice lives in Settings, as asked.
        val icons = mapOf(
            Section.HOME to "earbuds", Section.PROFILES to "profiles", Section.SETTINGS to "settings",
        )
        val menu = listOf(Section.HOME, Section.PROFILES, Section.SETTINGS).map { sec ->
            NavItem(s.text(sec.titleKey), icons.getValue(sec), "section_${sec.name}", sec == section) {
                goSection(sec)
            } as Widget
        }
        val present = current != null && (status is LinkStatus.Connected || isSoundConnected(current))
        val presence: Widget = if (present) {
            LeadRow(
                PresenceDot(),
                Label(s.text("desktop_present", current!!.shownName), Font(12.5f), theme.secondaryText),
                leadWidth = 16f,
                gap = 0f,
            )
        } else {
            Label(s.text("desktop_no_device_present"), Font(12.5f), theme.secondaryText)
        }
        return StretchColumn(
            listOf(
                Inset(
                    LeadRow(
                        LogoMark(40f),
                        Column(listOf(Label("Sonin", Font(18f, bold = true)), presence), 2f),
                        leadWidth = 40f,
                        gap = 12f,
                    ),
                    left = 6f,
                    right = 6f,
                ),
                Spacer(14f),
                Column(menu, 4f),
                Inset(
                    Column(
                        listOf(
                            Label(s.text("desktop_sidebar_footer"), Font(12f), theme.secondaryText),
                            Spacer(2f),
                            Label("v$APP_VERSION", Font(12f), theme.secondaryText),
                        ) + (if (update.knownRelease != null && update !is UpdateState.Installing) listOf<Widget>(Spacer(8f), Button(s.text("desktop_update_sidebar"), "sidebar_update", primary = true) { goSection(Section.SETTINGS) }) else emptyList()),
                        6f,
                    ),
                    left = 12f,
                    right = 12f,
                ),
            ),
            gap = 4f,
            // Padding 20 above and below the menu, the footer at the bottom.
            totalHeight = max(0f, windowHeight - 40f),
            flexIndex = 3,
        ).also {
            sidebarCache = it
            sidebarKey = key
        }
    }

    /** Switches the PC layout at once, without restarting, and keeps the choice for the next start. */
    private fun setLayout(classic: Boolean) {
        if (settings.layoutClassic == classic) return
        settings.layoutClassic = classic
        leavePage()
        if (!classic) {
            section = Section.HOME
            tab = Tab.HOME
        } else {
            tab = tabFor(section)
        }
        scroll = 0f
        profileNotice = null
        eqMessage = null
        sidebarScroll = 0f
        clearCaches()
        invalidate()
    }

    /** The visible new or classic choice, shown in both layouts so the way back is always on screen. */
    private fun layoutSelector(theme: Theme): Widget {
        val s = strings
        val classic = settings.layoutClassic
        return Column(
            listOf(
                Label(s.text("desktop_layout"), theme.labelFont, theme.label, caps = true),
                Row(
                    listOf(
                        Button(s.text("desktop_layout_new"), "layout_new", primary = !classic) { setLayout(false) },
                        Button(s.text("desktop_layout_classic"), "layout_classic", primary = classic) { setLayout(true) },
                    ),
                    6f,
                    weights = listOf(1f, 1f),
                ),
            ),
            6f,
        )
    }

    /** The sidebar as it was before the new PC interface: the earbuds, then the tabs. */
    private fun classicSidebar(theme: Theme, current: Paired?, state: EarbudState, status: LinkStatus): Widget {
        val s = strings
        val cards = devices.map { d ->
            val selected = d.address == current?.address
            val lines = mutableListOf<Widget>(Label(d.shownName, theme.heading))
            if (selected) {
                val released = soundOnly(d, status)
                lines += Label(
                    if (released) s.text("desktop_qcy_sound_only") else linkLine(status),
                    theme.labelFont, if (status is LinkStatus.Connected) theme.label else theme.accent, caps = true,
                )
                if (released || trayLive(d)) {
                    val shown = if (released) lastReadingState(d) else state
                    batteryLine(shown, modelOf(d, shown)?.form ?: Form.EARBUDS)?.let { lines += Label(it, theme.small, theme.secondaryText) }
                }
            }
            Card(Column(lines, 4f), "device_${d.address}", selected) { select(d) } as Widget
        }
        val tabs = Tab.entries.map { t ->
            Button(s.text(t.titleKey), "tab_${t.name}", primary = t == tab && section == if (t == Tab.SETTINGS) Section.SETTINGS else Section.HOME, enabled = current != null || t == Tab.SETTINGS) { goTab(t) } as Widget
        }
        return Column(
            listOf(Label("Sonin.", theme.title), Spacer(8f)) +
                (if (cards.isEmpty()) listOf<Widget>(Label(s.text("no_paired"), theme.small, theme.secondaryText)) else listOf<Widget>(Column(cards, 8f))) +
                listOf<Widget>(Spacer(8f), Column(tabs, 6f), Spacer(8f), layoutSelector(theme), Spacer(8f), Label("v$APP_VERSION", theme.labelFont, theme.label)) +
                (if (update.knownRelease != null && update !is UpdateState.Installing) listOf<Widget>(Button(s.text("desktop_update_sidebar"), "sidebar_update", primary = true) { goSection(Section.SETTINGS) }) else emptyList()),
            6f,
        )
    }

    /**
     * The batteries in one line, by side and case with their full names in this
     * language (the tray tooltip and menu, the sidebar): left, right and case
     * for earbuds, the single battery alone for headphones and speakers.
     */
    private fun batteryLine(state: EarbudState, form: Form): String? {
        fun part(nameKey: String?, command: Command): String? {
            val reading = state.battery(command) ?: return null
            val level = reading.level ?: return null
            val charging = if (reading.charging == true) " ⚡" else ""
            // Steps stay steps in the line too, never an invented percentage.
            val shown = (if (reading.isPercent) strings.text("percent", level) else "$level/${reading.levels}") + charging
            return if (nameKey == null) shown else "${strings.text(nameKey)} $shown"
        }
        return batteryLineParts(form).mapNotNull { (nameKey, command) -> part(nameKey, command) }
            .takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private data class ContentKey(
        val theme: Theme,
        val strings: DesktopStrings,
        val wide: Boolean,
        val tab: Tab,
        val device: Paired?,
        val state: EarbudState,
        val status: LinkStatus,
        val extra: Any?,
        val eq: EqState?,
        val eqBand: Int,
        val eqMessage: String?,
        val eqAboutQ: Boolean,
        val controlsSide: Side,
        val reportCopied: Boolean,
        val rows: List<Widget>,
        val homeReading: String?,
        val currentMonth: Int,
        val applyingProfile: UseProfile?,
        val activeProfile: UseProfile?,
        /** The brand rows as they stand: a new revision rebuilds the home even when nothing else moved. */
        val settingsGroups: List<SettingGroup>,
    )

    private var contentCache: Widget? = null
    private var contentKey: ContentKey? = null

    /** The main area: the section title and subtitle, the light and dark theme button, then the section itself. */
    /**
     * The remembered-devices section: every pair this computer has paired, with its state, a press to
     * open it and, where the system can, Forget, which removes the pairing itself after a
     * confirmation. The multipoint peer rows the protocol exposes stay under them.
     */
    private fun devicesSection(theme: Theme): Widget {
        val s = strings
        val status = connection.status.value
        val parts = mutableListOf<Widget>()
        if (devices.isEmpty()) {
            parts += Panel(Label(s.text("no_paired"), theme.body))
        } else {
            val cards = devices.map { d ->
                val selected = d.address == device?.address
                val lines = mutableListOf<Widget>(
                    Label(d.shownName, theme.heading),
                    Label(
                        when {
                            selected && soundOnly(d, status) -> s.text("desktop_qcy_sound_only")
                            selected -> linkLine(status)
                            isSoundConnected(d) -> s.text("desktop_status_sound")
                            else -> s.text("disconnected")
                        },
                        theme.labelFont, theme.accent, caps = true,
                    ),
                )
                if (host.canForgetDevice) {
                    lines += Button(s.text("desktop_forget_device"), "forget_${d.address}") { askForget(d) }
                }
                Card(Column(lines, 6f), "device_${d.address}", selected) { select(d) } as Widget
            }
            val rows = cards.chunked(2).map { row ->
                Row(row + if (row.size == 1) listOf(Spacer(0f)) else emptyList(), 12f, weights = listOf(1f, 1f))
            }
            parts += Column(listOf(Label(s.text("desktop_devices"), theme.labelFont, theme.label, caps = true)) + rows, 10f)
        }
        parts += rows(SettingTab.DEVICE, theme, peers = true)
        parts += automationDevicesButtons()
        return Column(parts, 16f)
    }

    /** Forget [d]: the confirmation names what goes, then the system removes the pairing. */
    private fun askForget(d: Paired) {
        dialog = Dialog(
            strings.text("desktop_forget_title", d.shownName),
            strings.text("desktop_forget_body", d.shownName),
            strings.text("desktop_forget_device"),
            false, "",
        ) { forget(d) }
        invalidate()
    }

    private fun forget(d: Paired) {
        // Let go of the channel first where it is this pair's, so nothing reconnects a pairing that
        // is being removed; the list refresh then drops it and the next pair, if any, opens.
        if (device?.address == d.address || releasedQcy?.address == d.address) {
            clearHandoffHold()
            releasedQcy = null
            releasedState = EarbudState()
            manuallyDisconnected = true
            act { disconnect() }
        }
        if (settings.lastDevice.equals(d.address, ignoreCase = true)) settings.lastDevice = null
        host.background {
            val forgotten = host.forgetDevice(d.address)
            host.runOnUi {
                if (forgotten) {
                    // Out of the list at once, without waiting for the next listing.
                    setDevices(devices.filterNot { it.address == d.address }, soundConnected - d.address.lowercase())
                } else {
                    dialog = Dialog(
                        strings.text("desktop_forget_title", d.shownName),
                        strings.text("desktop_forget_failed", d.shownName),
                        strings.text("close"),
                        false, "", single = true,
                    ) {}
                    invalidate()
                }
            }
        }
        invalidate()
    }

    private fun content(theme: Theme, wide: Boolean): Widget {
        val s = strings
        // A page draws in the section it was opened in, in either layout: editing
        // profiles in Perfis, the battery on the home. (The classic home keeps its
        // connection guards in contentBody before its page.)
        val openPage = page?.takeIf { pageSection == section }
        if (settings.layoutClassic) {
            return when {
                openPage != null && section != Section.HOME -> openPage.build(connection.state.value)
                section == Section.PROFILES -> profilesSection(theme)
                section == Section.AUTOMATION -> automationSection(theme)
                section == Section.DEVICES -> devicesSection(theme)
                tab == Tab.SETTINGS -> settingsScreen(theme)
                else -> contentBody(theme, wide)
            }
        }
        val night = nightNow()
        val header = Row(
            listOf(
                Column(listOf(Label(s.text(section.titleKey), theme.title), Label(s.text(section.subtitleKey), theme.small, theme.secondaryText)), 4f),
                Button(s.text(if (night) "desktop_theme_light" else "desktop_theme_dark"), "theme_toggle", primary = false) {
                    settings.nightOverride = !night; clearCaches(); invalidate()
                },
            ),
            16f,
            weights = listOf(3f, 1f),
        )
        val body = openPage?.build(connection.state.value) ?: when (section) {
            // The preview's home starts at the hero card; the detail tabs and,
            // with more than one pair, the device grid stay below it.
            Section.HOME -> Column(
                listOfNotNull(
                    contentBody(theme, wide),
                    detailTabs(theme),
                    deviceGrid(theme).takeIf { devices.size > 1 },
                ),
                16f,
            )
            Section.PROFILES -> profilesSection(theme)
            Section.DEVICES -> devicesSection(theme)
            Section.AUTOMATION -> automationSection(theme)
            Section.SETTINGS -> settingsScreen(theme)
        }
        return if (section == Section.HOME) body else Column(listOf(header, body), 16f)
    }

    /**
     * The automation section: the game rule for the earbuds shown, where this system can
     * watch the foreground window. Time and place stay on Android and are declared as
     * such; where the game rule cannot run yet, that is declared too instead of a
     * broken rule. The rule only runs with the earbuds' control connected on this PC,
     * and LDAC is Android's: both said plainly, with the A30 restart warning.
     */
    private fun automationSection(theme: Theme): Widget {
        val s = strings
        val parts = mutableListOf<Widget>(
            Label(s.text("automation_note"), theme.body),
            Label(s.text("automation_desktop_note"), theme.small, theme.secondaryText),
        )
        val current = device
        when {
            !host.supportsGameAutomation ->
                parts += Label(s.text("automation_game_windows_only"), theme.small, theme.secondaryText)
            current == null ->
                parts += Label(s.text("no_paired"), theme.body)
            else -> {
                val rule = gameRules.load(current.address)
                val status = connection.status.value
                val controlHere = status is LinkStatus.Connected && status.device.address == current.address
                fun save(next: GameRule) {
                    // One locked step against the rule as it stands now: the poll
                    // may have moved inGame, the captured profile or the dismissed
                    // notice since this screen read it, and an edit here must not
                    // undo that. Turning the rule back on clears the dismissal.
                    gameRules.update(current.address) { now ->
                        next.copy(
                            inGame = now.inGame,
                            previous = now.previous,
                            noticeDismissed = if (next.enabled && !now.enabled) false else now.noticeDismissed,
                        )
                    }
                    gameWatch.remove(current.address)
                    invalidate()
                }
                parts += Panel(
                    Column(
                        buildList {
                            add(
                                Row(
                                    listOf(
                                        Column(
                                            listOf(
                                                Label(s.text("automation_rule_name"), theme.labelFont, theme.label, caps = true),
                                                Label(
                                                    rule.name.ifBlank { s.text("automation_default_name_game", s.text(profileNameKey(UseProfile.GAME))) },
                                                    theme.heading,
                                                ),
                                                Label(current.name, theme.small, theme.secondaryText),
                                            ),
                                            2f,
                                        ),
                                        Button(s.text("automation_edit_name"), "game_edit_name") {
                                            dialog = Dialog(
                                                s.text("automation_edit_name"), null,
                                                s.text("automation_save"), true, rule.name,
                                                s.text("automation_default_name_game", s.text(profileNameKey(UseProfile.GAME))), 60,
                                            ) { typed ->
                                                save(rule.copy(name = typed.trim().take(60)))
                                            }
                                            invalidate()
                                        },
                                    ),
                                    12f,
                                    weights = listOf(3f, 1f),
                                ),
                            )
                            add(
                                Row(
                                    listOf(
                                        Label(s.text("automation_rule_on"), theme.body),
                                        SwitchMark(rule.enabled),
                                    ),
                                    12f,
                                    weights = listOf(3f, 1f),
                                ),
                            )
                            add(
                                Button(
                                    s.text("automation_rule_on"), "game_rule_on",
                                    primary = rule.enabled,
                                ) { save(rule.copy(enabled = !rule.enabled)) },
                            )
                            add(
                                Label(
                                    s.text(if (controlHere) "connected" else "disconnected"),
                                    theme.small,
                                    if (controlHere) theme.secondaryText else theme.accent,
                                ),
                            )
                            add(Label(s.text("automation_game_control_pc"), theme.small, theme.secondaryText))
                            add(Label(s.text("automation_game_executables"), theme.labelFont, theme.label, caps = true))
                            if (rule.executables.isEmpty()) {
                                add(Label(s.text("automation_game_no_exe"), theme.small, theme.secondaryText))
                            }
                            for (exe in rule.executables.sorted()) {
                                add(
                                    Row(
                                        listOf(
                                            Label(exe, theme.body),
                                            Button(s.text("automation_game_remove"), "game_remove_$exe") {
                                                save(rule.copy(executables = rule.executables - exe))
                                            },
                                        ),
                                        12f,
                                        weights = listOf(3f, 1f),
                                    ),
                                )
                            }
                            add(
                                Row(
                                    listOf(
                                        Button(s.text("automation_game_add_exe"), "game_add_exe") {
                                            host.pickExecutable()?.let { picked ->
                                                save(rule.copy(executables = rule.executables + picked))
                                            }
                                        },
                                        Button(s.text("automation_game_add_name"), "game_add_name") {
                                            dialog = Dialog(
                                                s.text("automation_game_add_name"), null,
                                                s.text("automation_save"), true, "", "game.exe", 80,
                                            ) { typed ->
                                                val name = typed.trim()
                                                if (name.isNotEmpty()) {
                                                    save(rule.copy(executables = rule.executables + name))
                                                }
                                            }
                                            invalidate()
                                        },
                                    ),
                                    12f,
                                    weights = listOf(1f, 1f),
                                ),
                            )
                            add(Label(s.text("automation_game_running"), theme.labelFont, theme.label, caps = true))
                            add(
                                Button(s.text("automation_game_refresh"), "game_refresh") {
                                    runningExecutables = host.runningWindowExecutables()
                                        .filter { executableKey(it) !in setOf("sonin", "pairfree") }
                                        .distinctBy { executableKey(it) }
                                        .sortedBy { it.lowercase() }
                                    invalidate()
                                },
                            )
                            for (exe in runningExecutables) {
                                val chosen = isGameExecutable(rule.executables, exe)
                                add(
                                    Row(
                                        listOf(
                                            Label(exe, theme.body),
                                            SwitchMark(chosen),
                                            Button(
                                                s.text(if (chosen) "automation_game_remove" else "automation_game_add_name"),
                                                "game_running_$exe",
                                            ) {
                                                save(
                                                    rule.copy(
                                                        executables = if (chosen) {
                                                            rule.executables.filterNot { executableKey(it) == executableKey(exe) }.toSet()
                                                        } else {
                                                            rule.executables + exe
                                                        },
                                                    ),
                                                )
                                            },
                                        ),
                                        12f,
                                        weights = listOf(3f, 1f, 1f),
                                    ),
                                )
                            }
                            add(Label(s.text("automation_game_exit"), theme.labelFont, theme.label, caps = true))
                            add(
                                segmented(
                                    "game_exit_",
                                    GameExitChoice.entries.map { choice ->
                                        s.text(
                                            when (choice) {
                                                GameExitChoice.GAME -> "profile_game"
                                                GameExitChoice.MUSIC -> "profile_music"
                                                GameExitChoice.STREET -> "profile_street"
                                                GameExitChoice.PREVIOUS -> "automation_exit_previous"
                                                GameExitChoice.GAME_OFF -> "automation_exit_game_off"
                                            },
                                        )
                                    },
                                    selected = rule.exit.ordinal,
                                    perRow = 3,
                                ) { index -> save(rule.copy(exit = GameExitChoice.entries[index])) },
                            )
                            add(Label(s.text("automation_game_exit_note"), theme.small, theme.secondaryText))
                            add(Label(s.text("automation_game_ldac_windows"), theme.small, theme.secondaryText))
                            add(Label(s.text("automation_game_a30_warning"), theme.small, theme.secondaryText))
                            if (gameNoticeAddress == current.address) {
                                gameNotice?.let { add(Label(it, theme.small, theme.accent)) }
                                if (gameNoticeDismissible && !rule.noticeDismissed) {
                                    add(
                                        Button(s.text("automation_notice_dismiss"), "game_notice_dismiss") {
                                            gameRules.update(current.address) { it.copy(noticeDismissed = true) }
                                            gameNotice = null
                                            gameNoticeDismissible = false
                                            invalidate()
                                        },
                                    )
                                }
                            }
                        },
                        12f,
                    ),
                )
            }
        }
        return Column(parts, 16f)
    }

    /** The paired devices as a grid of cards: name, state, battery by type. Pressing one opens it below. */
    private fun deviceGrid(theme: Theme): Widget {
        val s = strings
        if (devices.isEmpty()) return Panel(Label(s.text("no_paired"), theme.body))
        val status = connection.status.value
        val state = connection.state.value
        val cards = devices.map { d ->
            val selected = d.address == device?.address
            val lines = mutableListOf<Widget>(Label(d.name, theme.heading))
            lines += Label(
                when {
                    selected && soundOnly(d, status) -> s.text("desktop_qcy_sound_only")
                    selected -> linkLine(status)
                    isSoundConnected(d) -> s.text("desktop_status_sound")
                    else -> s.text("disconnected")
                },
                theme.labelFont, if (selected && status is LinkStatus.Connected) theme.label else theme.accent, caps = true,
            )
            if (selected && (soundOnly(d, status) || trayLive(d))) {
                val shown = if (soundOnly(d, status)) lastReadingState(d) else state
                batteryLine(shown, modelOf(d, shown)?.form ?: Form.EARBUDS)?.let { lines += Label(it, theme.small, theme.secondaryText) }
            }
            Card(Column(lines, 4f), "device_${d.address}", selected) { select(d) } as Widget
        }
        val rows = cards.chunked(2).map { row ->
            Row(row + if (row.size == 1) listOf(Spacer(0f)) else emptyList(), 12f, weights = listOf(1f, 1f))
        }
        return Column(listOf(Label(s.text("desktop_devices"), theme.labelFont, theme.label, caps = true)) + rows, 10f)
    }

    /** Sound, controls and device stay one press away inside home, so no setting of the old tabs is lost. */
    private fun detailTabs(theme: Theme): Widget {
        val s = strings
        val tabs = listOf(Tab.HOME, Tab.SOUND, Tab.CONTROLS, Tab.DEVICE).map { t ->
            Button(s.text(t.titleKey), "tab_${t.name}", primary = t == tab, enabled = device != null) { goTab(t) } as Widget
        }
        return Row(tabs, 8f, weights = listOf(1f, 1f, 1f, 1f))
    }

    /**
     * Automation and the paired devices, reached by button from Perfis e som
     * and from Ajustes: the preview's menu carries neither as an entry.
     */
    private fun automationDevicesButtons(includeProfiles: Boolean = false): Widget {
        val s = strings
        val buttons = buildList {
            // The classic layout has no Perfis entry of its own, so its settings carry the way in.
            if (includeProfiles) add(Button(s.text(Section.PROFILES.titleKey), "open_profiles") { goSection(Section.PROFILES) })
            add(Button(s.text(Section.AUTOMATION.titleKey), "open_automation") { goSection(Section.AUTOMATION) })
            add(Button(s.text(Section.DEVICES.titleKey), "open_devices") { goSection(Section.DEVICES) })
        }
        return Row(buttons, 12f, weights = List(buttons.size) { 1f })
    }

    /** The profiles section: the cards and reapply choice, only here, for the device in control. */
    private fun profilesSection(theme: Theme): Widget {
        val s = strings
        val current = device ?: return Column(
            listOf(Panel(Label(s.text("no_paired"), theme.body)), automationDevicesButtons()),
            16f,
        )
        val state = connection.state.value
        val status = connection.status.value
        return Column(
            listOf(
                Label(current.name, theme.heading),
                profilesPanel(
                    s, theme,
                    active = connection.profileStore(current.address)?.let { Profiles.activeProfile(state, connection.settings.value, it) },
                    applying = applyingProfile,
                    live = status is LinkStatus.Connected,
                    notice = profileNotice,
                    onProfile = { profile -> askProfile(current, profile) },
                    onEdit = { openEditProfiles(current, state, theme) },
                ),
                reapplyPanel(
                    s, theme,
                    settings = reapplyChoice?.takeIf { it.first == current.address }?.second ?: connection.reapplySettings(current.address),
                ) { next ->
                    reapplyChoice = current.address to next
                    act { setReapply(current.address, next) }
                    invalidate()
                },
                // The full equalizer in Profiles and sound, as on Android:
                // every preset the model offers plus bands and custom
                // curves, never dynamic EQ alone. Its own title is the one
                // "Som" here; a second heading above it said the same word twice.
                soundScreen(current, theme),
                Label(s.text("automation_desktop_note"), theme.small, theme.secondaryText),
                automationDevicesButtons(),
            ),
            16f,
        )
    }

    private fun contentBody(theme: Theme, wide: Boolean): Widget {
        val s = strings
        val current = device
        if (current == null) {
            if (!scanned) return Label(s.text("connecting"), theme.heading)
            return Panel(
                Column(listOf(Label(s.text("no_paired"), theme.body), Button(s.text("bluetooth_settings"), "bt_settings", true) { host.openBluetoothSettings() }), 12f),
            )
        }
        val status = connection.status.value
        val state = connection.state.value
        if (soundOnly(current, status)) return soundOnlyPanel(current, status, theme)
        if (status is LinkStatus.Failed) {
            // The failed pair names the message and its official app, not the pair
            // selected in the sidebar: a QCY failure beside an Edifier selection used
            // to say to close Edifier Connect (2026-12-16). Android does the same.
            val failed = status.device
            val reason = when (status.reason) {
                LinkStatus.Reason.BLUETOOTH_OFF -> s.text("failed_bluetooth_off")
                LinkStatus.Reason.LOST -> s.text("failed_lost", failed.name)
                else -> s.text("failed_could_not_open", failed.name, Brands[failed.soldAs ?: failed.brand].officialApp)
            }
            val rows = mutableListOf<Widget>(Label(reason, theme.body))
            // The one place the desktop cannot match Android and Windows: QCY has no control channel on Linux yet.
            if (failed.brand == Maker.QCY && !host.qcyControlSupported) rows += Label(s.text("desktop_qcy_linux_note"), theme.small, theme.secondaryText)
            connectionReport()?.let { report ->
                rows += Button(s.text("copy_connection_report"), "copy_connection_report") {
                    host.copyText(report)
                    connectionReportCopied = true
                    invalidate()
                }
                if (connectionReportCopied) rows += Label(s.text("connection_report_copied"), theme.small, theme.secondaryText)
            }
            rows += Button(s.text("try_again"), "retry", true) { act { connect(current) } }
            return Panel(Column(rows, 12f))
        }
        if (status is LinkStatus.Idle) {
            val rows = mutableListOf<Widget>(Label(s.text("disconnected"), theme.body))
            if (current.brand == Maker.QCY && !host.qcyControlSupported) rows += Label(s.text("desktop_qcy_linux_note"), theme.small, theme.secondaryText)
            rows += Button(s.text("connect"), "connect_again", true) { act { connect(current) } }
            return Panel(Column(rows, 12f))
        }
        if (status !is LinkStatus.Connected && status !is LinkStatus.Reconnecting && status !is LinkStatus.Connecting) return Label(s.text("connecting"), theme.heading)
        page?.let { return it.build(state) }
        val tabRows = when (tab) {
            Tab.HOME -> rows(SettingTab.HOME, theme)
            Tab.SOUND -> rows(SettingTab.SOUND, theme)
            Tab.CONTROLS -> rows(SettingTab.CONTROLS, theme)
            Tab.DEVICE -> rows(SettingTab.DEVICE, theme)
            else -> emptyList()
        }
        val nowSeconds = kotlin.time.Clock.System.now().epochSeconds
        val homeReading = if (tab == Tab.HOME) {
            val part = if ((modelOf(current, state)?.form ?: Form.EARBUDS) == Form.EARBUDS) BatteryPart.CASE else BatteryPart.LEFT
            val last = connection.batteryHistory(current.address)?.lastReading(part, nowSeconds)
            lastReadingText(s, last?.epochSeconds, nowSeconds, connection.localTime())
        } else {
            null
        }
        val currentMonth = connection.localTime()?.let { BatteryMonths.key(it.year, it.month) } ?: 0
        val activeProfile = connection.profileStore(current.address)?.let { Profiles.activeProfile(state, connection.settings.value, it) }
        val key = ContentKey(
            theme,
            s,
            wide,
            tab,
            current,
            state,
            status,
            connection.extra.value,
            equalizer.state.value,
            eqBand,
            eqMessage,
            eqAboutQ,
            controlsSide,
            reportCopied,
            tabRows,
            homeReading,
            currentMonth,
            applyingProfile,
            activeProfile,
            connection.settings.value,
        )
        contentCache?.takeIf { key == contentKey }?.let { return it }
        return when (tab) {
            Tab.HOME -> HomeScreen(
                ::act, current, state, status is LinkStatus.Connected, s, theme,
                lastReading = homeReading,
                onBattery = { openBattery(current, theme) },
                batteryHistory = connection.batteryHistory(current.address),
                nowSeconds = nowSeconds,
                currentMonth = currentMonth,
                preview = !settings.layoutClassic,
                activeProfile = activeProfile,
                applyingProfile = applyingProfile,
                onProfile = { profile -> askProfile(current, profile) },
                notice = rowCallbacks.notice,
            ).build(
                wide,
                // The brand's HOME rows belong on the home: scene and level, transparency
                // strength, the AI matrix and the rest, minus what is already shown natively.
                tabRows,
            )
            Tab.SOUND -> Column(listOf(soundScreen(current, theme)) + tabRows, 16f)
            Tab.CONTROLS -> ControlsTab(
                current, state, (connection.extra.value as? SoundcoreState)?.let(SoundcoreTouch::of), tabRows, controlsSide, rowState, s, theme,
                ControlsCallbacks(
                    set = { command, payload -> act { set(command, *payload) } },
                    changeTouch = { make -> act { (driver as? SoundcoreDriver)?.changeTouch(make) } },
                    resetTouch = { act { (driver as? SoundcoreDriver)?.resetTouch() } },
                    confirm = rowCallbacks.confirm,
                    selectSide = { controlsSide = it; invalidate() },
                    changed = { invalidate() },
                ),
            ).build()
            Tab.DEVICE -> DeviceTab(
                current, state, modelOf(current, state), tabRows, reportCopied, rowState, s, theme,
                DeviceCallbacks(
                    set = { command, payload -> act { set(command, *payload) } },
                    confirm = rowCallbacks.confirm,
                    notice = rowCallbacks.notice,
                    copyReport = { host.copyText(deviceReport()); reportCopied = true; invalidate() },
                    factoryReset = { act { factoryResetConfirmedByUser() } },
                    openFit = { openPage(FitTestPage(current, strings, theme(), host.tones, { keep -> act { startFitTest(keep) } }, { invalidate() }, { closePage() })) },
                    openSeal = { openPage(SealCheckPage(strings, theme(), host.tones, { invalidate() }, { closePage() })) },
                    changed = { invalidate() },
                    checkFirmware = {
                        val vendorId = modelOf(current, state)?.code?.toIntOrNull(16)
                        val firmware = state.firmware?.version
                        if (vendorId != null && firmware != null) {
                            host.background {
                                val body = when (val result = QcyFirmware.parse(host.fetchQcyFirmware(vendorId, firmware), firmware)) {
                                    is QcyFirmware.Result.Newer -> strings.text("firmware_newer", result.version, firmware)
                                    QcyFirmware.Result.UpToDate -> strings.text("firmware_up_to_date", firmware)
                                    QcyFirmware.Result.Failed -> strings.text("firmware_check_failed")
                                }
                                host.runOnUi {
                                    dialog = Dialog(strings.text("firmware_check_title"), body, strings.text("close"), false, "") {}
                                    invalidate()
                                }
                            }
                        }
                    },
                ),
            ).build()
            else -> Label(s.text(tab.titleKey), theme.title)
        }.also {
            contentCache = it
            contentKey = key
        }
    }

    /**
     * One look at the window in front for the game rules, called on a slow timer by the
     * system entry point. Every eligible pair is considered, not only the one shown:
     * the pair whose control is connected here applies at once, and a present pair
     * whose control was released (the QCY pair in the tray, or minimised) has its
     * channel opened only to apply and let go again. A pair that is not present here
     * gets the skipped notice, once per rule until dismissed. Entering and leaving
     * are debounced by [gameReading], so a glance at the taskbar never restarts the
     * earbuds. Sonin's own window in front holds the state instead of reading as
     * leaving the game. One transition is handled per look; the rest keep their
     * readings for the next.
     */
    fun pollGameAutomation() {
        if (!host.supportsGameAutomation) return
        if (applyingProfile != null || pendingGameApply != null) return
        // Out early where no rule can fire: no foreground read, no rule parsing, nothing.
        val addresses = devices.map { it.address }
        val cacheKey = addresses to settings.storeRevision
        val eligibleRules = gameEligibleCache?.takeIf { it.first == cacheKey }?.second
            ?: gameRules.eligible(addresses).also { gameEligibleCache = cacheKey to it }
        if (eligibleRules.isEmpty()) return
        val foreground = host.foregroundExecutable()
        // Sonin's own window, or none readable, holds every watch as it is: nothing to decide.
        if (foreground == null || executableKey(foreground) in setOf("sonin", "pairfree")) return
        val status = connection.status.value
        val connectedAddress = (status as? LinkStatus.Connected)?.device?.address
        val eligible = eligibleRules.sortedBy { (address, _) ->
            when {
                address == connectedAddress -> 0
                address == device?.address -> 1
                address == releasedQcy?.address || address.lowercase() in soundConnected -> 2
                else -> 3
            }
        }
        for ((address, rule) in eligible) {
            val d = devices.firstOrNull { it.address == address } ?: continue
            val matches = gameForegroundCache?.takeIf { it.first == foreground }?.second
                ?: emptyMap<Set<String>, Boolean>().also { gameForegroundCache = foreground to it }
            val reading = matches[rule.executables] ?: isGameExecutable(rule.executables, foreground).also {
                gameForegroundCache = foreground to (matches + (rule.executables to it))
            }
            val watch = gameWatch.getOrPut(address) { GameWatchState(inGame = rule.inGame) }
            val (next, transition) = gameReading(watch, reading)
            gameWatch[address] = next
            if (transition == GameTransition.NONE) continue
            handleGameTransition(d, rule, transition, status)
            return
        }
    }

    /** A confirmed entering or leaving for [d]'s rule: apply here, open only to apply, or tell it was skipped. */
    private fun handleGameTransition(d: Paired, rule: GameRule, transition: GameTransition, status: LinkStatus) {
        val entering = transition == GameTransition.ENTER
        val exit = if (entering) null else resolveGameExit(rule.exit, rule.previous)
        val profile = if (entering) UseProfile.GAME else (exit as? GameExitAction.Profile)?.profile ?: UseProfile.GAME
        val connectedHere = status is LinkStatus.Connected && status.device.address == d.address
        val values = if (exit is GameExitAction.GameModeOff) {
            ProfileSettings(gameMode = false)
        } else {
            val edited = connection.profileStore(d.address)?.load(profile) ?: Profiles.defaults(profile)
            val fitted = if (connectedHere) {
                Profiles.forModel(edited, connection.state.value, connection.settings.value)
            } else {
                edited
            }
            windowsGameSettings(profile, fitted)
        }
        val appliedName = if (exit is GameExitAction.GameModeOff) {
            strings.text("automation_game_off_applied")
        } else {
            strings.text(profileNameKey(profile))
        }
        // Capture the profile the earbuds are in now, where it reads exactly, so
        // leaving can go back to it; unread falls back to Music on exit. Where the
        // channel still has to open, the capture waits for it in changed().
        val previous = if (entering && connectedHere) {
            connection.profileStore(d.address)?.let {
                Profiles.activeProfile(connection.state.value, connection.settings.value, it)
            }
        } else {
            null
        }
        gameRules.update(d.address) {
            it.copy(inGame = entering, previous = if (entering && connectedHere) previous else it.previous)
        }
        when {
            connectedHere -> applyGameSettings(d, profile, values, appliedName)
            canOpenForGame(d, status) -> {
                applyingProfile = profile
                pendingGameApply = PendingGameApply(
                    device = d,
                    profile = profile,
                    values = values,
                    appliedName = appliedName,
                    // Opened only to apply: let go again while the window is still
                    // out of view, unless the user asked for the channel by hand.
                    releaseAfter = !windowVisible && !connectingControl,
                    capturePrevious = entering,
                )
                if (d.brand == Maker.QCY && host.qcyControlSupported) markReleased(d)
                connectingControl = false
                val opening = (status is LinkStatus.Connecting && status.device.address == d.address) ||
                    (status is LinkStatus.Reconnecting && status.device.address == d.address)
                if (!opening) act { connect(d) }
                invalidate()
            }
            else -> skippedGameNotice(d, rule)
        }
    }

    /**
     * True where [d] is present here (connected for sound, or released to the tray)
     * and its control can be opened for the rule without stealing another pair's
     * channel or contradicting a disconnect by hand. On view, only the shown pair
     * is opened, so the screen never shows one pair while writing to another.
     */
    private fun canOpenForGame(d: Paired, status: LinkStatus): Boolean {
        if (handoffHeld(d.address)) return false
        if (manuallyDisconnected && d.address == device?.address) return false
        if (!isSoundConnected(d) && releasedQcy?.address != d.address) return false
        if (windowVisible && d.address != device?.address) return false
        return when (status) {
            is LinkStatus.Idle, is LinkStatus.Failed -> true
            is LinkStatus.Connecting -> status.device.address == d.address
            is LinkStatus.Reconnecting -> status.device.address == d.address
            else -> false
        }
    }

    /** The skipped notice for [d]'s rule, unless the user dismissed it for this rule and pair. */
    private fun skippedGameNotice(d: Paired, rule: GameRule) {
        if (rule.noticeDismissed) return
        val shownName = rule.name.ifBlank { d.name }
        val body = strings.text("automation_game_skipped_body", shownName)
        gameNotice = body
        gameNoticeAddress = d.address
        gameNoticeDismissible = true
        host.notify(
            strings.text("automation_skipped_title", shownName),
            body,
            listOf(dismissGameNoticeAction(d), openAction()),
        )
        invalidate()
    }

    /** The notice's "do not show again": remembered for this rule and pair alone. */
    private fun dismissGameNoticeAction(d: Paired) = NotifyAction(strings.text("automation_notice_dismiss")) {
        gameRules.update(d.address) { it.copy(noticeDismissed = true) }
        if (gameNoticeAddress == d.address) {
            gameNotice = null
            gameNoticeDismissible = false
        }
        invalidate()
    }

    /**
     * Applies the game rule's [values] to [d], bound to its address so a switch
     * meanwhile writes nothing to the wrong earbuds. The outcome is told in the
     * section and by the tray: applied, skipped where the model has none of it, or
     * failed. [releaseAfter] lets a channel opened only for this go again.
     */
    private fun applyGameSettings(
        d: Paired,
        profile: UseProfile,
        values: ProfileSettings,
        appliedName: String,
        releaseAfter: Boolean = false,
    ) {
        applyingProfile = profile
        invalidate()
        act {
            applyProfileSettings(profile, values, d.address) { result ->
                applyingProfile = null
                // The notice names the rule the user named, falling back to
                // the earbuds when the rule still has its default name.
                val shownName = gameRules.load(d.address).name.ifBlank { d.name }
                val title: String
                val body: String
                val skipped = result.applied == 0 && result.skipped > 0
                when {
                    result.failed > 0 -> {
                        title = strings.text("automation_failed_title", shownName)
                        body = strings.text("automation_failed_body", shownName)
                    }
                    skipped -> {
                        title = strings.text("automation_skipped_title", shownName)
                        body = strings.text("automation_game_skipped_body", shownName)
                    }
                    else -> {
                        title = strings.text("automation_applied_title", shownName)
                        body = strings.text("automation_applied_body", appliedName, shownName)
                        // It fired cleanly: a dismissed skipped notice may be told again next time.
                        gameRules.update(d.address) { it.copy(noticeDismissed = false) }
                    }
                }
                gameNotice = body
                gameNoticeAddress = d.address
                gameNoticeDismissible = skipped
                if (device?.address == d.address) profileNotice = body
                host.notify(
                    title,
                    body,
                    if (skipped) listOf(dismissGameNoticeAction(d), openAction()) else toastActions(),
                )
                if (releaseAfter && !windowVisible) {
                    if (d.brand == Maker.QCY && host.qcyControlSupported) {
                        markReleased(d)
                        releasedState = connection.state.value
                    }
                    act { disconnect() }
                }
                invalidate()
            }
        }
    }

    /**
     * A profile card was pressed: where applying it would change a setting that restarts the
     * earbuds, the confirmation comes first and nothing is written before it; otherwise it
     * applies at once.
     */
    private fun askProfile(d: Paired, profile: UseProfile) {
        if (applyingProfile != null) return
        val kept = connection.profileStore(d.address)?.load(profile) ?: Profiles.defaults(profile)
        val settings = Profiles.forModel(kept, connection.state.value, connection.settings.value)
        if (Profiles.needsRestart(settings, connection.state.value, connection.settings.value)) {
            dialog = Dialog(
                strings.text("profile_restart_title", strings.text(profileNameKey(profile))),
                strings.text("profile_restart_body"),
                strings.text("profile_apply_button"),
                false, "",
            ) { startProfile(d, profile) }
            invalidate()
        } else {
            startProfile(d, profile)
        }
    }

    /** Applies [profile] on the connection; its outcome is the short notice under the cards. */
    private fun startProfile(d: Paired, profile: UseProfile) {
        applyingProfile = profile
        profileNotice = null
        invalidate()
        act {
            applyProfile(profile, d.address) { result ->
                applyingProfile = null
                if (device?.address == d.address) {
                    val name = strings.text(profileNameKey(profile))
                    profileNotice = when {
                        result.failed > 0 -> strings.text("profile_failed")
                        result.skipped > 0 -> strings.plural("profile_applied_skipped", result.skipped, name, result.skipped)
                        else -> strings.text("profile_applied", name)
                    }
                }
                invalidate()
            }
        }
    }

    /** The battery page for [d]: this computer's own history, estimate and low case alert. */
    private fun openBattery(d: Paired, theme: Theme) {
        openPage(
            BatteryPage(
                device = d,
                connection = connection,
                initialForm = modelOf(d, connection.state.value)?.form ?: Form.EARBUDS,
                s = strings,
                theme = theme,
                changed = { invalidate() },
                onClose = { closePage() },
            ),
        )
    }

    /**
     * A low case reading this computer received: the tray balloon on Windows, the tray
     * notice where the system has one. It never opens or holds a channel by itself.
     */
    fun batteryAlert(alert: BatteryAlert) {
        host.notify(
            strings.text("battery_alert_notification_title", alert.device.shownName, alert.percent),
            strings.text("battery_alert_notification_body"),
            listOf(openAction()),
        )
        invalidate()
    }

    /** The preview's toast actions: change profile and open Sonin. */
    private fun toastActions(): List<NotifyAction> = listOf(
        NotifyAction(strings.text("desktop_toast_change_profile")) { cycleProfile() },
        openAction(),
    )

    private fun openAction() = NotifyAction(strings.text("desktop_toast_open")) { host.showWindow() }

    /** The toast's change profile: the next use profile on the connected device. */
    private fun cycleProfile() {
        val current = device ?: run { host.showWindow(); return }
        val status = connection.status.value
        if (status !is LinkStatus.Connected || status.device.address != current.address) {
            host.showWindow()
            return
        }
        val active = connection.profileStore(current.address)?.let {
            Profiles.activeProfile(connection.state.value, connection.settings.value, it)
        }
        val next = UseProfile.entries[((active?.ordinal ?: -1) + 1) % UseProfile.entries.size]
        askProfile(current, next)
    }

    /**
     * The edit page for [d]'s profiles, in the Perfis section: a profile kept for
     * it as this model can take it, and a never-edited one seeded from the
     * settings in force now ([Profiles.currentSettings]), not another model's
     * defaults. Only tabs the user changes are saved back.
     */
    private fun openEditProfiles(d: Paired, state: EarbudState, theme: Theme) {
        val store = connection.profileStore(d.address)
        val groups = connection.settings.value
        val current = Profiles.currentSettings(state, groups)
        if (section != Section.PROFILES) goSection(Section.PROFILES)
        openPage(
            EditProfilesPage(
                openedState = state,
                groups = groups,
                initial = UseProfile.entries.associateWith { profile ->
                    val seed = if (store?.has(profile) == true) store.load(profile) else current
                    Profiles.forModel(seed, state, groups)
                },
                s = strings,
                theme = theme,
                words = SettingWords(strings),
                confirm = rowCallbacks.confirm,
                changed = { invalidate() },
                onSave = { drafts ->
                    act {
                        val kept = profileStore(d.address)
                        for ((profile, settings) in drafts) kept?.save(profile, settings)
                        invalidate()
                    }
                },
                onRestore = { profile ->
                    act {
                        profileStore(d.address)?.reset(profile)
                        invalidate()
                    }
                },
                onClose = { closePage() },
            ),
        )
    }

    /**
     * The Sound screen for [d]: the finder where a custom curve exists, the hearing test where this
     * computer can run one, and plain declarations where Android has a capture or a brand hearing
     * test the computer cannot run, instead of pretending they are here.
     */
    private fun soundScreen(d: Paired, theme: Theme): Widget {
        val eq = equalizer.state.value
        val hearing = hearingOpener(d)
        return SoundScreen(
            eq, eqActions, eqBand, eqMessage, strings, theme, soundCallbacks, hearing, eqAboutQ,
            officialApp = when (d.soldAs ?: d.brand) {
                // The brand table names both of SOUNDPEATS' apps; the note names the one whose
                // behaviour it describes, and every other brand its own, never PeatsAudio for all.
                Maker.SOUNDPEATS -> "PeatsAudio"
                else -> Brands[d.soldAs ?: d.brand].officialApp
            },
            onFinder = eq?.takeIf { it.target.hasCustom }?.let { state ->
                { openPage(FinderPage(state, eqActions, strings, theme(), { invalidate() }, { closePage() })) }
            },
            captureUnavailable = Brands[d.soldAs ?: d.brand].offersRecording,
            hearingUnavailable = hearing == null && Brands[d.soldAs ?: d.brand].ownHearingTest(d) != null,
        ).build()
    }

    private fun hearingOpener(d: Paired): (() -> Unit)? {
        val eq = equalizer.state.value ?: return null
        val table = hearingTable(d, eq) ?: return null
        return {
            openPage(
                HearingTestPage(
                    eq, table, (eq.target as? BandEqTarget)?.source is SoundpeatsBandEq, strings, theme(), host.tones,
                    apply = { name, gains -> eqActions.applyCurve(name, gains) }, invalidate = { invalidate() }, onClose = { closePage() },
                ),
            )
        }
    }

    private val soundCallbacks = SoundCallbacks(
        selectBand = { eqBand = it; invalidate() },
        aboutQ = { eqAboutQ = !eqAboutQ; invalidate() },
        askHz = { band, now, range ->
            val title = strings.text("eq_frequency")
            dialog = Dialog(title, strings.text("eq_frequency_range", range.first, range.last), strings.text("save"), true, "$now", "", 5) { typed ->
                // The equalizer holds it between the neighbouring bands; Q stays as it is.
                typed.trim().toIntOrNull()?.let { hz -> equalizer.state.value?.bands?.getOrNull(band)?.let { eqActions.setBand(band, hz, it.q) } }
            }
            invalidate()
        },
        askSave = { suggested ->
            dialog = Dialog(strings.text("eq_save"), null, strings.text("save"), true, suggested, strings.text("eq_name_hint")) { name -> if (name.isNotBlank()) eqActions.save(name.trim().take(24)) }
            invalidate()
        },
        askDelete = { p ->
            dialog = Dialog(strings.text("eq_delete_title", p.name), strings.text("eq_delete_body"), strings.text("delete"), false, "") { eqActions.delete(p) }
            invalidate()
        },
        importFile = {
            val text = host.openTextFile()
            if (text != null) onConnection {
                eqMessage = strings.text(if (equalizer.importJson(text)) "eq_imported" else "eq_import_wrong")
                invalidate()
            }
        },
        exportFile = { name ->
            eqMessage = strings.text(if (host.saveTextFile(name, equalizer.exportJson())) "eq_exported" else "eq_export_failed")
            invalidate()
        },
    )

    /**
     * The phone handoff in Settings: the switch, where the phone should ask, the pairing code and
     * the paired phone, with a new code and revoke beside them. Off by default; nothing listens
     * until the user turns it on.
     */
    private fun handoffPanel(theme: Theme): Widget {
        val s = strings
        fun label(text: String) = Label(text, theme.labelFont, theme.label, caps = true)
        val rows = mutableListOf<Widget>(
            label(s.text("desktop_handoff_title")),
            Label(s.text("desktop_handoff_note"), theme.small, theme.secondaryText),
            Button(
                s.text("desktop_on_off", s.text("desktop_handoff_toggle"), s.text(if (settings.handoffEnabled) "on" else "off")),
                "handoff_toggle",
                primary = settings.handoffEnabled,
            ) {
                val next = !settings.handoffEnabled
                settings.handoffEnabled = next
                handoffFailed = if (next) !handoff.start() else {
                    handoff.stop()
                    false
                }
                invalidate()
            },
        )
        if (settings.handoffEnabled) {
            if (handoffFailed) {
                rows += Label(s.text("desktop_handoff_failed", HandoffProtocol.PORT), theme.small, theme.destructive)
            } else {
                val addresses = localLanAddresses()
                rows += Label(
                    if (addresses.isEmpty()) {
                        s.text("desktop_handoff_address_unknown", HandoffProtocol.PORT)
                    } else {
                        s.text("desktop_handoff_address", addresses.joinToString(", "), HandoffProtocol.PORT)
                    },
                    theme.small, theme.secondaryText,
                )
                rows += Label(s.text("desktop_handoff_code", handoff.code()), theme.heading)
                rows += Label(
                    handoff.pairedName?.let { s.text("desktop_handoff_paired", it) } ?: s.text("desktop_handoff_unpaired"),
                    theme.small, theme.secondaryText,
                )
                rows += Row(
                    listOfNotNull(
                        Button(s.text("desktop_handoff_new_code"), "handoff_new_code") {
                            handoff.regenerateCode()
                            invalidate()
                        },
                        if (handoff.pairedName != null) {
                            Button(s.text("desktop_handoff_revoke"), "handoff_revoke") {
                                handoff.revoke()
                                invalidate()
                            }
                        } else {
                            null
                        },
                    ),
                    8f,
                )
            }
        }
        return Panel(Column(rows, 10f))
    }

    private fun settingsScreen(theme: Theme): Widget {
        val s = strings
        val key = SettingsKey(
            theme,
            s,
            settings.language,
            settings.look,
            settings.closeAction,
            settings.minimizeToTray,
            settings.startMinimized,
            settings.checkForUpdates,
            update,
            host.settingsPath,
            host.canInstallUpdates,
            settings.layoutClassic,
            if (host.supportsAutoStart || host.updateChannel == InstallChannel.GITHUB_ALL_USERS) {
                host.isAutoStartEnabled()
            } else {
                null
            },
            host.updateChannel,
            settings.writeError,
            settings.notes,
            settings.trayCaseIcon,
            settings.handoffEnabled,
            handoffFailed,
            if (settings.handoffEnabled) handoff.code() else null,
            handoff.pairedName,
        )
        settingsCache?.takeIf { key == settingsKey }?.let { return it }
        fun label(text: String) = Label(text, theme.labelFont, theme.label, caps = true)
        val tags = DesktopStrings.languages
        val languageNames = tags.map { s.text("language_" + it.replace('-', '_')) }
        val currentTag = settings.language?.let { DesktopStrings.resolve(it) }
        val looks = BUILT_IN_LOOKS
        val closeChoices = listOf(CloseAction.TRAY to "desktop_close_tray", CloseAction.EXIT to "desktop_close_exit")
        fun toggle(key: String, titleKey: String, on: Boolean, set: (Boolean) -> Unit) =
            Button(s.text("desktop_on_off", s.text(titleKey), s.text(if (on) "on" else "off")), key, primary = on) { set(!on); invalidate() }
        return Column(
            listOfNotNull(
                Label(s.text("desktop_settings"), theme.title),
                Panel(
                    Column(
                        listOf(
                            label(s.text("app_language_title")),
                            segmented("lang", listOf(s.text("app_language_system")) + languageNames, if (currentTag == null) 0 else tags.indexOf(currentTag) + 1, primary = false, perRow = 3) {
                                settings.language = if (it == 0) null else tags[it - 1]
                                // "Same as the computer" reads the computer's tag again,
                                // so reselecting it never falls back to English.
                                strings = DesktopStrings(settings.language ?: host.systemLanguageTag())
                                clearCaches()
                                invalidate()
                            },
                            label(s.text("app_look_title")),
                            segmented("look", looks.map { s.text(it.nameKey) }, looks.indexOfFirst { it.id == settings.look }.takeIf { it >= 0 }, primary = false, perRow = 2) {
                                settings.look = looks[it].id
                                clearCaches()
                                invalidate()
                            },
                            label(s.text("desktop_layout")),
                            segmented("layout", listOf(s.text("desktop_layout_new"), s.text("desktop_layout_classic")), if (settings.layoutClassic) 1 else 0, primary = false, perRow = 2) {
                                setLayout(it == 1)
                            },
                        ),
                        10f,
                    ),
                ),
                Panel(
                    Column(
                        listOf(
                            label(s.text("desktop_close_title")),
                            segmented("close", closeChoices.map { s.text(it.second) }, closeChoices.indexOfFirst { it.first == settings.closeAction }.takeIf { it >= 0 }, primary = false, perRow = 2) {
                                settings.closeAction = closeChoices[it].first
                                invalidate()
                            },
                            label(s.text("desktop_minimize_title")),
                            segmented("minimize", listOf(s.text("desktop_minimize_tray"), s.text("desktop_minimize_taskbar")), if (settings.minimizeToTray) 0 else 1, primary = false, perRow = 2) {
                                settings.minimizeToTray = it == 0
                                invalidate()
                            },
                            toggle("start_min", "desktop_start_minimized", settings.startMinimized) { settings.startMinimized = it },
                            // The entry the installer offers, read as it stands now: on where it starts this program, off elsewhere.
                            // An all-users copy's entry is the installer's: its state shows, with why it cannot change here,
                            // instead of the choice silently vanishing.
                            when {
                                host.supportsAutoStart ->
                                    toggle("autostart", "desktop_autostart", host.isAutoStartEnabled()) { host.setAutoStart(it) }
                                host.updateChannel == InstallChannel.GITHUB_ALL_USERS -> Column(
                                    listOf(
                                        Button(
                                            s.text(
                                                "desktop_on_off",
                                                s.text("desktop_autostart"),
                                                s.text(if (host.isAutoStartEnabled()) "on" else "off"),
                                            ),
                                            "autostart",
                                            primary = host.isAutoStartEnabled(),
                                            enabled = false,
                                        ) {},
                                        Label(s.text("desktop_autostart_all_users"), theme.small, theme.secondaryText),
                                    ),
                                    6f,
                                )
                                else -> Spacer(0f)
                            },
                        ),
                        10f,
                    ),
                ),
                Panel(
                    Column(
                        listOf(
                            label(s.text("desktop_tray_title")),
                            Label(s.text("desktop_tray_battery_note"), theme.small, theme.secondaryText),
                            toggle("tray_case", "desktop_tray_case_icon", settings.trayCaseIcon) { settings.trayCaseIcon = it },
                        ),
                        10f,
                    ),
                ),
                handoffPanel(theme),
                Panel(automationDevicesButtons(includeProfiles = settings.layoutClassic)),
                updatesPanel(theme),
                // Support on Ko-fi: the browser opens only on the click; nothing is fetched or sent before.
                Panel(
                    Column(
                        listOf(
                            label(s.text("kofi_title")),
                            Label(s.text("kofi_body"), theme.small, theme.secondaryText),
                            Button(s.text("kofi_open"), "kofi_open") { host.openUrl(KOFI_URL) },
                        ),
                        10f,
                    ),
                ),
                Label(s.text("desktop_settings_file", host.settingsPath), theme.small, theme.secondaryText),
                // A settings file that could not be written, or lines not understood, said here where the user can act on it.
                settings.writeError?.let { Label(s.text("desktop_settings_write_error", it), theme.small, theme.destructive) },
                settings.notes.takeIf { it.isNotEmpty() }?.let {
                    Label(s.text("desktop_settings_notes", it.joinToString("; ")), theme.small, theme.destructive)
                },
            ),
            16f,
        ).also {
            settingsCache = it
            settingsKey = key
        }
    }

    /** The connection report for the last failed attempt, as Android offers it; null when nothing failed. */
    private fun connectionReport(): String? {
        val attempt = (connection.status.value as? LinkStatus.Failed)?.attempt ?: return null
        return ConnectionReport.text(
            ConnectionReport.Attempt(attempt.name, listOf("App" to "Sonin $APP_VERSION") + attempt.facts, attempt.steps),
            ISSUES,
        )
    }

    /** The report to paste into an issue: what the earbuds answered, as their brand's driver writes it. */
    private fun deviceReport(): String {
        val now = kotlin.time.Clock.System.now().toString()
        val date = now.take(16).replace('T', ' ') + " UTC"
        val d = (connection.status.value as? LinkStatus.Connected)?.device
        val info = ReportInfo(d, APP_VERSION, date, ISSUES, connection.platform)
        return connection.driver?.report(info) ?: SoundpeatsDriver.plainReport(info, connection.lastReplies, connection.state.value)
    }

    private fun updatesPanel(theme: Theme): Widget {
        val s = strings
        if (host.updateChannel == InstallChannel.MICROSOFT_STORE) {
            return Panel(Column(listOf(
                Label(s.text("desktop_update_title"), theme.labelFont, theme.label, caps = true),
                Label(s.text("desktop_update_store"), theme.small, theme.secondaryText),
                Button(s.text("desktop_update_open_store"), "open_store_updates", primary = true) {
                    host.openUrl("ms-windows-store://downloadsandupdates")
                },
            ), 10f))
        }
        val busy = update is UpdateState.Checking || update is UpdateState.Installing
        val rows = mutableListOf<Widget>(
            Label(s.text("desktop_update_title"), theme.labelFont, theme.label, caps = true),
            Button(s.text("desktop_on_off", s.text("desktop_update_toggle"), s.text(if (settings.checkForUpdates == true) "on" else "off")), "check_updates", primary = settings.checkForUpdates == true) {
                settings.checkForUpdates = settings.checkForUpdates != true
                if (settings.checkForUpdates == true) checkForUpdate() else invalidate()
            },
            Button(s.text("desktop_update_check_now"), "check_now", enabled = !busy) { checkForUpdate() },
        )
        // The release found, with its Install button: shown while available, kept
        // through a recheck (disabled meanwhile) and after a failure, so installing
        // again never needs a successful check first.
        fun installRows(release: ReleaseInfo, installEnabled: Boolean) {
            rows += Label(s.text("desktop_update_available", release.version), theme.body, theme.accent)
            if (host.updateChannel == InstallChannel.GITHUB_ALL_USERS) {
                rows += Label(s.text("desktop_update_all_users"), theme.small, theme.secondaryText)
                if (host.canInstallUpdates && release.setupUrl != null && release.setupSignatureUrl != null) {
                    rows += Button(s.text("desktop_update_install"), "install_update", primary = true, enabled = installEnabled) { installUpdate(release) }
                }
            } else if (host.canInstallUpdates && release.programUrl != null && release.signatureUrl != null) {
                rows += Button(s.text("desktop_update_install"), "install_update", primary = true, enabled = installEnabled) { installUpdate(release) }
            } else if (!host.canInstallUpdates) {
                rows += Label(s.text("desktop_update_no_key"), theme.small, theme.secondaryText)
            }
            rows += Button(s.text("desktop_update_open_page"), "update_page") { host.openUrl(release.pageUrl) }
        }
        when (val u = update) {
            UpdateState.Idle -> Unit
            is UpdateState.Checking -> {
                rows += Label(s.text("desktop_update_checking"), theme.small, theme.secondaryText)
                u.release?.let { installRows(it, installEnabled = false) }
            }
            UpdateState.UpToDate -> rows += Label(s.text("desktop_update_latest"), theme.small, theme.secondaryText)
            is UpdateState.Installing -> {
                rows += Label(s.text("app_update_downloading_percent", u.percent), theme.small, theme.secondaryText)
                rows += LevelBar(u.percent / 100f)
                // Past the download the swap itself cannot be called off, so no Cancel then.
                if (u.percent < 90) {
                    rows += Button(s.text("cancel"), "cancel_update") { cancelUpdate() }
                }
            }
            is UpdateState.Failed -> {
                rows += Label(s.updateFailure(u.why), theme.small, theme.destructive)
                u.release?.let { installRows(it, installEnabled = true) }
            }
            is UpdateState.Available -> installRows(u.release, installEnabled = true)
        }
        return Panel(Column(rows, 10f))
    }

    // ---- the tray ----

    /**
     * The known pair connected for sound here with its QCY control released: its name, that state, the last
     * battery this computer received and when, and Connect control to take the channel back by hand. A failed
     * opening keeps its reason and report under it. Nothing here opens or holds the channel by itself, so the
     * phone keeps the control until the button is pressed.
     */
    private fun soundOnlyPanel(d: Paired, status: LinkStatus, theme: Theme): Widget {
        val s = strings
        val reading = lastReadingState(d)
        val now = kotlin.time.Clock.System.now().epochSeconds
        val last = connection.batteryHistory(d.address)?.lastReading(BatteryPart.CASE, now)
            ?: connection.batteryHistory(d.address)?.lastReading(BatteryPart.LEFT, now)
        val rows = mutableListOf<Widget>(
            Label(d.name, theme.title),
            Label(s.text("desktop_qcy_sound_only"), theme.labelFont, theme.accent, caps = true),
            Label(s.text("desktop_qcy_sound_only_body"), theme.body, theme.secondaryText),
        )
        batteryLine(reading, modelOf(d, reading)?.form ?: Form.EARBUDS)?.let {
            rows += Label(s.text("battery") + ": " + it, theme.heading)
        }
        releasedDetails(reading)?.let { rows += Label(it, theme.small, theme.secondaryText) }
        rows += Label(lastReadingText(s, last?.epochSeconds, now, connection.localTime()), theme.small, theme.secondaryText)
        rows += Button(s.text("desktop_tray_qcy_connect"), "connect_control", true) { resumeControl(d) }
        if (status is LinkStatus.Failed) {
            rows += Label(s.text("failed_could_not_open", d.name, Brands[d.soldAs ?: d.brand].officialApp), theme.small, theme.secondaryText)
            connectionReport()?.let { report ->
                rows += Button(s.text("copy_connection_report"), "copy_connection_report") {
                    host.copyText(report)
                    connectionReportCopied = true
                    invalidate()
                }
                if (connectionReportCopied) rows += Label(s.text("connection_report_copied"), theme.small, theme.secondaryText)
            }
        }
        return Panel(Column(rows, 12f))
    }

    /** Connect control from the window: opens the released QCY channel by hand, once, and keeps it as the released pair until it opens. */
    private fun resumeControl(d: Paired) {
        clearHandoffHold()
        when (connection.status.value) {
            is LinkStatus.Connecting, is LinkStatus.Reconnecting, is LinkStatus.Connected -> return
            else -> Unit
        }
        markReleased(d)
        manuallyDisconnected = false
        connectingControl = false
        act { connect(d) }
        invalidate()
    }

    /**
     * The window hid to the tray. A QCY channel, open or still opening, is let go and the earbuds kept in
     * [releasedQcy], as Android lets it go when its screens close; other brands keep their channel and their live
     * tray menu. A QCY connection that already failed is left failed, with its report, unless it was the released
     * earbuds failing to come back, which stays released so the tray menu can offer another try by hand. The first
     * time a connected QCY channel is released, a tray notice says why, once.
     */
    fun windowHidden() {
        page?.windowHidden()
        windowShown = false
        windowMinimized = false
        connection.setForeground(false)
        // A game channel still opening now applies and lets go, like one opened from the tray.
        pendingGameApply?.releaseAfter = true
        if (!host.qcyControlSupported) {
            invalidate()
            return
        }
        val status = connection.status.value
        val held = when (status) {
            is LinkStatus.Connected -> status.device
            is LinkStatus.Connecting -> status.device
            is LinkStatus.Reconnecting -> status.device
            else -> null
        }
        when {
            held?.brand == Maker.QCY -> {
                markReleased(held)
                releasedState = connection.state.value
                connectingControl = false
                act { disconnect() }
                // Once per pair: telling the user about one QCY pair does not
                // silence the notice for another they own.
                if (status is LinkStatus.Connected && !settings.qcyTrayNoticeShownFor(held.address)) {
                    settings.markQcyTrayNoticeShown(held.address)
                    host.notify(strings.text("desktop_qcy_released_title"), strings.text("desktop_qcy_released_body"), listOf(openAction()))
                }
            }
            status is LinkStatus.Failed && releasedQcy?.address == status.device.address -> act { disconnect(keepFailure = true) }
        }
        invalidate()
    }

    /**
     * The window is on view again. The QCY earbuds released on hiding reconnect, once; a manual disconnect clears
     * [releasedQcy] first, so showing the window after one connects nothing. A failure here is the window's own
     * failure screen, with its report and Try again, and nothing retries on its own.
     */
    fun windowShown() {
        windowShown = true
        windowMinimized = false
        connection.setForeground(true)
        // Showing the window resumes control automatically, including a QCY pair
        // connected for sound after a restart. A manual disconnect wins, and the
        // tray never opens the channel on its own.
        val released = if (manuallyDisconnected) null else (releasedQcy
            ?: device?.takeIf { soundOnly(it, connection.status.value) })
            ?.takeUnless { handoffHeld(it.address) }
        if (released != null) {
            markReleased(released)
            when (connection.status.value) {
                is LinkStatus.Idle, is LinkStatus.Failed -> act { connect(released) }
                else -> Unit
            }
        }
        invalidate()
    }

    /** The tray menu's Connect control: opens the released QCY channel without showing the window, once. */
    private fun connectControl() {
        clearHandoffHold()
        val released = trayReleased() ?: return
        markReleased(released)
        manuallyDisconnected = false
        if (connectingControl) return
        when (connection.status.value) {
            is LinkStatus.Connecting, is LinkStatus.Reconnecting, is LinkStatus.Connected -> return
            else -> Unit
        }
        connectingControl = true
        act { connect(released) }
        invalidate()
    }

    /**
     * The phone asked through the local handoff for [address]'s control (null: the pair shown): let
     * go of the QCY channel and hold this computer off retaking it on its own, so the phone can take
     * it. Called on the handoff server's thread; the disconnect itself runs where the connection
     * lives, and the service confirms only once the channel is free. A channel already free is
     * answered as such, never opened to answer.
     */
    private fun releaseControlForHandoff(address: String?): Pair<HandoffRelease, String?> {
        val target = if (address == null) device else devices.firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?: return HandoffRelease.UNKNOWN_DEVICE to address
        if (target == null) return HandoffRelease.UNKNOWN_DEVICE to address
        if (target.brand != Maker.QCY || !host.qcyControlSupported) return HandoffRelease.NOT_QCY to target.address
        val status = connection.status.value
        val heldHere = when (status) {
            is LinkStatus.Connected -> status.device.address == target.address
            is LinkStatus.Connecting -> status.device.address == target.address
            is LinkStatus.Reconnecting -> status.device.address == target.address
            else -> false
        }
        val heldOther = (status is LinkStatus.Connected || status is LinkStatus.Connecting || status is LinkStatus.Reconnecting) && !heldHere
        if (heldOther) return HandoffRelease.BUSY to target.address
        handoffHoldAddress = target.address
        handoffHoldUntilMs = nowMs() + HANDOFF_HOLD_MS
        manuallyDisconnected = false
        connectingControl = false
        if (pendingGameApply?.device?.address == target.address) {
            pendingGameApply = null
            applyingProfile = null
        }
        markReleased(target)
        if (!heldHere) return HandoffRelease.ALREADY_FREE to target.address
        releasedState = connection.state.value
        act { disconnect() }
        invalidate()
        return HandoffRelease.RELEASED to target.address
    }

    /** A disconnect the user asked for: nothing reconnects on its own afterwards. */
    private fun disconnectByHand() {
        clearHandoffHold()
        releasedQcy = null
        manuallyDisconnected = true
        connectingControl = false
        if (pendingGameApply != null) {
            pendingGameApply = null
            applyingProfile = null
        }
        act { disconnect() }
        invalidate()
    }

    /**
     * The last reading for a pair whose control is released: what this session saw before letting go, else the
     * battery history this computer kept (seven days of samples, written while a channel was open, so the last
     * known battery survives a restart without holding any channel to refresh it).
     */
    private fun lastReadingState(d: Paired): EarbudState {
        if (releasedQcy?.address == d.address && releasedState.values.isNotEmpty()) return releasedState
        val seeded = connection.lastBatteryState(d.address)
        if (seeded.values.isNotEmpty()) return seeded
        val store = connection.batteryHistory(d.address) ?: return seeded
        val now = kotlin.time.Clock.System.now().epochSeconds
        val values = mutableMapOf<Command, Value>()
        val charging = mutableMapOf<Command, Boolean>()
        for ((part, command) in listOf(
            BatteryPart.LEFT to Command.BATTERY_LEFT,
            BatteryPart.RIGHT to Command.BATTERY_RIGHT,
            BatteryPart.CASE to Command.BATTERY_CASE,
        )) {
            val sample = store.lastReading(part, now) ?: continue
            sample.percent(part)?.let { values[command] = Value.Number(it) }
            sample.charging(part)?.let { charging[command] = it }
        }
        return EarbudState(values = values, batteryCharging = charging)
    }

    /** One modes line from a kept reading: the noise mode and the modes that are on, nothing repeated. */
    private fun releasedDetails(state: EarbudState): String? {
        val noise = when (state.number(Command.ANC_MODE)) {
            Command.ANC_MODE.labels.entries.firstOrNull { it.value == "off" }?.key -> strings.text("anc_off")
            Command.ANC_MODE.labels.entries.firstOrNull { it.value == "anc" }?.key -> strings.text("anc_cancelling")
            Command.ANC_MODE.labels.entries.firstOrNull { it.value == "transparency" }?.key -> strings.text("anc_transparency")
            else -> null
        }
        return listOfNotNull(
            noise,
            strings.text("status_game_is_on").takeIf { state.switch(Command.GAME_MODE) == true },
            strings.text("status_toggle_on", strings.text("profile_multipoint")).takeIf { state.switch(Command.MULTIPOINT) == true },
            strings.text("status_toggle_on", strings.text("ldac")).takeIf { state.switch(Command.LDAC) == true },
        ).joinToString(" · ").ifEmpty { null }
    }

    /** The pair the tray speaks for while hidden: the released QCY pair, or a known QCY pair connected for sound with no control open. */
    private fun trayReleased(): Paired? =
        releasedQcy ?: device?.takeIf { it.brand == Maker.QCY && host.qcyControlSupported && isSoundConnected(it) }

    /** True where the tray may show live readings: the control channel is open on [d] now. */
    private fun trayLive(d: Paired): Boolean {
        val status = connection.status.value
        return status is LinkStatus.Connected && status.device.address == d.address
    }

    /**
     * The tray tooltip. Battery and modes appear only where they are live, or as the released pair's
     * recent last reading beside the word that the control is free; a disconnected pair's old
     * readings never stand in the tray as if they were current.
     */
    fun trayTip(): String {
        val released = trayReleased()
        val status = connection.status.value
        if (released != null && !windowShown && status !is LinkStatus.Connected && isSoundConnected(released)) {
            val state = lastReadingState(released)
            val fresh = releasedQcy?.address == released.address && releasedReadingFresh()
            return listOfNotNull(
                released.name,
                if (fresh) batteryLine(state, modelOf(released, state)?.form ?: Form.EARBUDS) else null,
                if (fresh) releasedDetails(state) else null,
                strings.text("desktop_tray_qcy_released"),
            ).joinToString(" · ")
        }
        val d = device ?: return "Sonin · " + strings.text("desktop_no_device_present")
        if (!trayLive(d)) {
            val word = when (status) {
                is LinkStatus.Connecting, is LinkStatus.Reconnecting -> strings.text("connecting")
                else -> strings.text("disconnected")
            }
            return "${d.shownName} · $word"
        }
        val state = connection.state.value
        return listOfNotNull(d.name, batteryLine(state, modelOf(d, state)?.form ?: Form.EARBUDS)).joinToString(" · ")
    }

    /**
     * The tray battery icons, one per part: left and right by default, the case only where Settings
     * asks for it, the single battery for headphones and a speaker. Live readings only: disconnected,
     * released or still connecting, there are no icons, so no old percentage stands in the tray.
     * Windows makes one tray icon of each; Linux composites them into its one StatusNotifier icon.
     */
    fun trayBatteryIcons(): List<TrayBatteryIcon> {
        val d = device ?: return emptyList()
        if (!trayLive(d)) return emptyList()
        val state = connection.state.value
        val form = modelOf(d, state)?.form ?: Form.EARBUDS
        val parts = when (form) {
            Form.EARBUDS -> listOf(
                Triple(TrayBatteryPart.LEFT, Command.BATTERY_LEFT, "left"),
                Triple(TrayBatteryPart.RIGHT, Command.BATTERY_RIGHT, "right"),
            ) + if (settings.trayCaseIcon) {
                listOf(Triple(TrayBatteryPart.CASE, Command.BATTERY_CASE, "case_label"))
            } else {
                emptyList()
            }
            else -> listOf(Triple(TrayBatteryPart.SINGLE, Command.BATTERY_LEFT, "battery"))
        }
        return parts.mapNotNull { (part, command, nameKey) ->
            val reading = state.battery(command) ?: return@mapNotNull null
            // Steps stay steps: an icon percentage is never invented from a fifths reading.
            if (!reading.isPercent) return@mapNotNull null
            val percent = reading.level ?: return@mapNotNull null
            val label = strings.text(nameKey)
            renderTrayBatteryIcon(
                part = part,
                label = label,
                percent = percent,
                charging = reading.charging == true,
                letter = if (part == TrayBatteryPart.SINGLE) null else label.firstOrNull()?.uppercaseChar(),
            )
        }
    }

    /**
     * The tray icon's menu. Live battery, noise modes and the sound profile appear only while the
     * control channel is open; the released pair shows its recent last reading as such, with Connect
     * control; anything else is plainly disconnected, with Connect and nothing stale.
     */
    fun trayItems(): List<TrayItem> {
        val s = strings
        val status = connection.status.value
        val released = trayReleased()
        if (released != null && !windowShown && status !is LinkStatus.Connected && isSoundConnected(released)) {
            // No channel is open, so nothing here is live: the menu shows the last
            // reading this computer received, says the control is free for the phone
            // and offers to take it back without opening the window.
            val opening = connectingControl || status is LinkStatus.Connecting || status is LinkStatus.Reconnecting
            val reading = lastReadingState(released)
            val fresh = releasedQcy?.address == released.address && releasedReadingFresh()
            return listOfNotNull(
                TrayItem.Info(released.shownName),
                if (fresh) batteryLine(reading, modelOf(released, reading)?.form ?: Form.EARBUDS)?.let { TrayItem.Info(it) } else null,
                if (fresh) releasedDetails(reading)?.let { TrayItem.Info(it) } else null,
                TrayItem.Info(s.text("desktop_tray_qcy_released")),
                TrayItem.Separator,
                TrayItem.Action(
                    s.text(if (opening) "desktop_tray_qcy_connecting" else "desktop_tray_qcy_connect"),
                    enabled = !opening,
                ) { connectControl() },
                TrayItem.Action(s.text("desktop_tray_open")) { host.showWindow() },
                TrayItem.Separator,
                TrayItem.Action(s.text("desktop_tray_exit")) { host.exit() },
            )
        }
        val items = mutableListOf<TrayItem>()
        val d = device
        val state = connection.state.value
        if (d != null && trayLive(d)) {
            items += TrayItem.Info(d.shownName)
            batteryLine(state, modelOf(d, state)?.form ?: Form.EARBUDS)?.let { items += TrayItem.Info(it) }
            if (state.supports(Command.ANC_MODE)) {
                items += TrayItem.Separator
                items += TrayItem.Info(s.text("desktop_tray_noise"))
                val current = state.number(Command.ANC_MODE)
                for ((name, key) in listOf("off" to "anc_off", "anc" to "anc_cancelling", "transparency" to "anc_transparency")) {
                    val value = Command.ANC_MODE.labels.entries.first { it.value == name }.key
                    if (state.noiseModeValues?.contains(value) == false) continue
                    items += TrayItem.Action(s.text(key), checked = current == value) { act { set(Command.ANC_MODE, value) } }
                }
            }
            equalizer.state.value?.let { eq ->
                if (eq.profiles.isNotEmpty()) {
                    items += TrayItem.Separator
                    items += TrayItem.Submenu(s.text("desktop_tray_sound"), eq.profiles.map { p -> TrayItem.Action(profileLabel(p), checked = eq.selected == p) { eqActions.select(p) } })
                }
            }
            items += TrayItem.Separator
            items += TrayItem.Action(s.text("desktop_tray_disconnect")) { disconnectByHand() }
            items += TrayItem.Separator
        } else if (d != null) {
            // Disconnected, failed or still connecting: no battery, noise or EQ from an old reading.
            items += TrayItem.Info(d.shownName)
            items += TrayItem.Info(
                s.text(
                    when (status) {
                        is LinkStatus.Connecting, is LinkStatus.Reconnecting -> "connecting"
                        else -> "disconnected"
                    },
                ),
            )
            items += TrayItem.Separator
            val opening = status is LinkStatus.Connecting || status is LinkStatus.Reconnecting
            items += TrayItem.Action(s.text("connect"), enabled = !opening) {
                clearHandoffHold()
                manuallyDisconnected = false
                act { connect(d) }
            }
            items += TrayItem.Separator
        }
        if (d == null) {
            items += TrayItem.Info(s.text("desktop_no_device_present"))
            items += TrayItem.Separator
        }
        items += TrayItem.Action(s.text("desktop_tray_open")) { host.showWindow() }
        items += TrayItem.Action(s.text("desktop_tray_exit")) { host.exit() }
        return items
    }

    /** An equalizer profile's name in this language. */
    private fun profileLabel(p: EqProfile): String = when {
        p.id == EqProfile.STOCK -> strings.text("eq_stock")
        p.preset != null -> strings.presetLabel(p.name)
        else -> p.name
    }

    /** The question asked the first time the window is closed (settings.closeAction is null until then). */
    val closeQuestion: String get() = strings.text("desktop_close_question")

    // ---- the pointer ----

    private fun hitAt(x: Float, y: Float): String? = hits.lastOrNull { it.contains(x, y) }?.key

    fun pointerMoved(x: Float, y: Float) {
        pointerX = x
        pressed?.let { k ->
            hits.lastOrNull { it.key == k }?.drag(x, y)
            invalidate()
            return
        }
        val h = hitAt(x, y)
        if (h != hover) {
            hover = h
            invalidate()
        }
    }

    fun pointerLeft() {
        pointerX = -1f
        if (hover != null || pressed != null) {
            hover = null
            pressed = null
            invalidate()
        }
    }

    fun pointerDown(x: Float, y: Float) {
        pointerX = x
        val hit = hits.lastOrNull { it.contains(x, y) }
        pressed = hit?.key
        hit?.press(x, y)
        invalidate()
    }

    fun pointerUp(x: Float, y: Float) {
        pointerX = x
        val k = pressed
        pressed = null
        if (k != null && hitAt(x, y) == k) hits.lastOrNull { it.key == k }?.onClick?.invoke()
        // A level dragged with the pointer goes to the earbuds once it is let go.
        if (rowState.pending.isNotEmpty()) {
            val sent = rowState.pending.toMap()
            rowState.pending.clear()
            for ((key, value) in sent) rowState.senders[key]?.invoke(value)
        }
        invalidate()
    }

    /**
     * The wheel: [lines] positive scrolls up (the way down the page). It scrolls only what is under
     * it: the classic sidebar's list over the sidebar, the content over the content, and nothing
     * while a dialog is open or over the new menu.
     */
    fun wheel(lines: Float) {
        if (dialog != null) return
        // No motion yet (a scroll straight after the window opens, or after the
        // pointer left and came back): ask the system where the pointer is, so
        // the wheel still scrolls what is under it instead of guessing content.
        if (pointerX < 0f) host.pointerPosition()?.let { pointerX = it.first }
        if (pointerX in 0f..<sidebarWidth) {
            if (!settings.layoutClassic) return
            val old = sidebarScroll
            sidebarScroll = (sidebarScroll + lines * 48f).coerceIn(0f, max(0f, sidebarHeight - viewHeight))
            if (sidebarScroll != old) invalidate()
            return
        }
        val old = scroll
        scroll = (scroll + lines * 48f).coerceIn(0f, max(0f, contentHeight - viewHeight))
        if (scroll != old) invalidate()
    }

    /**
     * The connection or its state changed. This is also where the released QCY channel settles: a connection that
     * opened clears the release, unless it opened after the window hid again, in which case it is let go again; a
     * tray Connect control that failed is told once and never retried on its own; and the disconnect from hiding
     * landing after the window already came back reconnects the released earbuds instead of leaving them idle in
     * front of the user.
     */
    /**
     * The preview's connected toast, while the window is in the tray: the device
     * name, the battery by side and case, the active profile or game mode, and
     * the change profile and open actions. Once per connection, and only once
     * a battery reading exists, so it never invents a number.
     */
    private fun announceConnection(d: Paired) {
        if (windowVisible || announcedConnection == d.address) return
        if (releasedQcy?.address == d.address) return
        val state = connection.state.value
        val form = modelOf(d, state)?.form ?: Form.EARBUDS
        val battery = batteryLine(state, form) ?: return
        announcedConnection = d.address
        val profile = connection.profileStore(d.address)?.let {
            Profiles.activeProfile(state, connection.settings.value, it)
        }
        val badge = when {
            state.switch(Command.GAME_MODE) == true -> strings.text("desktop_toast_game_mode", strings.text("on"))
            profile != null -> strings.text(profileNameKey(profile))
            else -> null
        }
        host.notify(d.name, listOfNotNull(battery, badge).joinToString("\n"), toastActions())
    }

    fun changed() {
        // What the reapply on this connection did, announced once as the short notice under the
        // profile cards; nothing reapplied is the silent case and announces nothing.
        val reapplied = connection.lastReapply.value
        if (reapplied == null) {
            seenReapply = null
        } else if (reapplied !== seenReapply) {
            seenReapply = reapplied
            profileNotice = strings.text(if (reapplied.failed > 0) "reapply_failed" else "reapply_done")
        }
        val released = releasedQcy
        when (val status = connection.status.value) {
            is LinkStatus.Connected -> {
                // A channel opened only for the game rule applies now, then lets
                // go again where the window is still out of view.
                val pending = pendingGameApply?.takeIf { it.device.address == status.device.address }
                if (released != null && released.address == status.device.address) {
                    if (!windowShown && !connectingControl && pending == null) {
                        act { disconnect() }
                    } else if (windowShown) {
                        releasedQcy = null
                        connectingControl = false
                    }
                }
                if (pending != null) {
                    pendingGameApply = null
                    if (pending.capturePrevious) {
                        val previous = connection.profileStore(pending.device.address)?.let {
                            Profiles.activeProfile(connection.state.value, connection.settings.value, it)
                        }
                        gameRules.update(pending.device.address) { it.copy(previous = previous) }
                    }
                    applyGameSettings(
                        pending.device,
                        pending.profile,
                        Profiles.forModel(pending.values, connection.state.value, connection.settings.value),
                        pending.appliedName,
                        releaseAfter = pending.releaseAfter,
                    )
                } else {
                    announceConnection(status.device)
                }
            }
            is LinkStatus.Failed -> {
                val pending = pendingGameApply?.takeIf { it.device.address == status.device.address }
                if (pending != null) {
                    // The channel opened for the rule never came up: the skipped
                    // notice, dismissible for this rule, and no retry on its own.
                    pendingGameApply = null
                    applyingProfile = null
                    skippedGameNotice(pending.device, gameRules.load(pending.device.address))
                } else if (connectingControl) {
                    connectingControl = false
                    if (!windowShown) {
                        host.notify(strings.text("desktop_qcy_connect_failed_title"), strings.text("desktop_qcy_connect_failed_body"), listOf(openAction()))
                    }
                }
            }
            is LinkStatus.Idle -> {
                announcedConnection = null
                if (windowVisible && released != null && pendingGameApply == null && !handoffHeld(released.address)) {
                    act { connect(released) }
                }
            }
            else -> Unit
        }
        invalidate()
    }
}
