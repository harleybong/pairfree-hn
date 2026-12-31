package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.brands.BrandDriver
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.brands.DriverHost
import io.github.omegadestroyer.pairfree.brands.LocalTime
import io.github.omegadestroyer.pairfree.brands.EqEvent
import io.github.omegadestroyer.pairfree.brands.NeedsNewerAndroid
import io.github.omegadestroyer.pairfree.brands.NotFound
import io.github.omegadestroyer.pairfree.brands.OpenEnv
import io.github.omegadestroyer.pairfree.brands.PlatformInfo
import io.github.omegadestroyer.pairfree.brands.ScanNotAllowed
import io.github.omegadestroyer.pairfree.brands.SoundpeatsDriver
import io.github.omegadestroyer.pairfree.brands.Transport
import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.ConnectionLog
import io.github.omegadestroyer.pairfree.protocol.ConnectionReport
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Maker
import io.github.omegadestroyer.pairfree.protocol.ReportDetail
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.Value
import kotlin.time.Clock
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.coroutines.launch

/**
 * A brand PairFree can control: the one list [io.github.omegadestroyer.pairfree.protocol.Identify] tells the paired
 * devices apart by. Each has its own protocol (docs/<brand>/PROTOCOL.md) and its own file in `brands`.
 */
typealias Brand = Maker

/**
 * A pair of earbuds the phone is paired with, as its brand's [io.github.omegadestroyer.pairfree.brands.BrandSpec] made
 * it. [service] is the RFCOMM service UUID to open: null for the standard serial port, which SoundPEATS earbuds use.
 * [model] is what the brand knows the model by before the channel opens: the Soundcore model number, the Galaxy Buds
 * model number, the Sony or JBL model's name, the Nothing model's product id, the Pixel Buds model's device type (for
 * Pixel Buds [service] also picks the transport), the 1MORE or EarFun model's name.
 */
data class Paired(
    val address: String,
    val name: String,
    val brand: Brand = Brand.SOUNDPEATS,
    val service: String? = null,
    val model: String? = null,
    /** The model id Galaxy Buds2 and later publish in their service list, when it was there (for the device report). */
    val modelId: Int? = null,
    /** The brand the earbuds are sold as, when another brand's protocol runs them (SOUNDPEATS' QCY-built Capsule3 Pro). */
    val soldAs: Brand? = null,
    /** The control channel is on a USB cable. [address] is then an opaque local device key. */
    val wired: Boolean = false,
    /** The name the user gave the device in Android's Bluetooth settings, when it differs from [name] (issue #95). */
    val alias: String? = null,
) {
    /** What the screens call the device. Identification and reports keep [name], the device's own. */
    val shownName: String get() = alias ?: name
}

sealed interface LinkStatus {
    data object Idle : LinkStatus
    data class Connecting(val device: Paired) : LinkStatus
    data class Connected(val device: Paired) : LinkStatus

    /** The channel closed after being open; trying again, with the last state kept. */
    data class Reconnecting(val device: Paired) : LinkStatus
    /** [attempt] is what PairFree tried, for the connection report the user can copy (issue #3). */
    data class Failed(val device: Paired, val reason: Reason, val attempt: ConnectionReport.Attempt? = null) : LinkStatus

    /**
     * [NO_SCAN_PERMISSION]: JBL earbuds that did not answer on their classic address, or QCY earbuds, which
     * PairFree may not scan for. [NEEDS_NEWER_ANDROID]: AirPods whose channel this phone's Bluetooth stack
     * refuses ([AppleSupport]). [NOT_FOUND]: QCY earbuds whose advert a scan did not find.
     */
    enum class Reason { BLUETOOTH_OFF, COULD_NOT_OPEN, LOST, NO_PERMISSION, NO_SCAN_PERMISSION, NEEDS_NEWER_ANDROID, HIDDEN_BY_ANDROID, NOT_FOUND }
}

/**
 * One control connection to one pair of earbuds, of any brand. It opens the channel the way the brand's
 * [io.github.omegadestroyer.pairfree.brands.BrandSpec] says, keeps it open (a drop is followed by a few retries, with the
 * last state kept on screen), and hands it to the brand's [BrandDriver], which speaks the brand's protocol and turns
 * what the earbuds say into [state] and [settings]. Nothing here knows any one brand: the brands are in the `brands`
 * package. Nor any one system: [transport] is its Bluetooth and [platform] what the reports say about it. [log], when
 * set, gets a line for every frame and for the channel opening and closing.
 */
class EarbudsConnection(
    private val scope: CoroutineScope,
    private val transport: Transport,
    /** The system PairFree runs on, for the brands and the reports. */
    val platform: PlatformInfo,
    private val log: ((String) -> Unit)? = null,
    private val assistantIsGoogle: () -> Boolean = { true },
    /** The app's settings, for a brand that remembers something of a device (Edifier's name and button modes). */
    private val textStore: TextStore? = null,
) {
    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    val status: StateFlow<LinkStatus> = _status.asStateFlow()

    private val _state = MutableStateFlow(EarbudState())
    val state: StateFlow<EarbudState> = _state.asStateFlow()

    private val _settings = MutableStateFlow<List<SettingGroup>>(emptyList())

    /** Settings beyond the shared ones, as generic rows for the screens; empty for brands without them. */
    val settings: StateFlow<List<SettingGroup>> = _settings.asStateFlow()

    private val _extra = MutableStateFlow<Any?>(null)

    /** Something of the brand's own for a screen of its own: Soundcore earbuds' last state, which their touch controls are read from. */
    val extra: StateFlow<Any?> = _extra.asStateFlow()

    private val _eqEvents = MutableSharedFlow<EqEvent>(extraBufferCapacity = 64)

    /** What the earbuds said about their EQ, as it changes; the Sound tab's opener follows it. */
    val eqEvents: SharedFlow<EqEvent> = _eqEvents.asSharedFlow()

    private val _lastReapply = MutableStateFlow<ReapplyResult?>(null)

    /**
     * What the reapply on this connection did ([ReapplySettings]), set once it ran and
     * only when it wrote or failed to write something; null while nothing was reapplied,
     * which is also the silent case the screens show no message for. Reset on [connect].
     */
    val lastReapply: StateFlow<ReapplyResult?> = _lastReapply.asStateFlow()

    private val _batteryAlerts = MutableSharedFlow<BatteryAlert>(extraBufferCapacity = 8)

    /** Low case readings to announce, from readings this connection actually received. */
    val batteryAlerts: SharedFlow<BatteryAlert> = _batteryAlerts.asSharedFlow()

    // All of this is touched only from the scope's (main) thread.
    private var session: CoroutineScope? = null   // everything one connection runs; cancelled on disconnect
    private var link: ControlLink? = null
    private var attempt: Any? = null      // the current connection attempt; null after disconnect()

    /** The brand's side of the current connection; null while there is none. */
    var driver: BrandDriver? = null
        private set

    /**
     * Whether the screens (Android) or the window (desktop) are on view. On view,
     * the battery is polled every few seconds and a steady reading is recorded
     * every minute, so the last reading on screen keeps up with the earbuds.
     * Hidden, the poll returns to each brand's pacing and a steady reading is
     * recorded every quarter hour: no fast polling in the background, and this
     * never opens or holds a channel by itself, so the QCY advert stays free.
     */
    @kotlin.concurrent.Volatile
    private var foreground = false

    fun setForeground(visible: Boolean) {
        foreground = visible
    }

    /**
     * The profile application (or reapply) under way, by token. One at a
     * time: a manual profile, an automation profile and the reapply after
     * connecting never write interleaved; later profile calls queue in
     * [profileQueue] and run in order, replanned against the state then.
     */
    private var applyingProfile: Any? = null
    private val profileQueue = ArrayDeque<ProfileJob>()

    /** One queued profile application; [settings] null loads the profile's kept values when it runs. */
    private class ProfileJob(
        val profile: UseProfile,
        val settings: ProfileSettings?,
        val expectedAddress: String?,
        val onDone: ((ProfileResult) -> Unit)?,
        /** The channel generation when the job queued; a later one means a fresh read is owed before planning. */
        val enqueuedGeneration: Int,
    ) {
        /** Set once the outcome was reported, so no path reports it twice. */
        var finished = false
    }

    /** The profile job writing now, so a disconnect can conclude it even before its coroutine ran. */
    private var activeProfileJob: ProfileJob? = null

    /** The bounded-rounds guard of the reapply; a fresh one on every [connect]. */
    private var reapplyGate = BoundedGate(REAPPLY_MAX_ROUNDS)

    /**
     * How many times a channel has opened on this connection. A profile or reapply
     * step compares it across its write: a change means the channel dropped and came
     * back (a restart), so what the earbuds report is a fresh read to settle and
     * replan against, not the optimistic value the write left behind.
     */
    private var channelGeneration = 0

    // What the current attempt tried, for the connection report: the steps from [note], timed from [startedAt],
    // and the device it is for. The links' own lines count only while a channel is opening ([opening]).
    // The links add their lines from their own threads, so the list is replaced whole each time.
    private val steps = MutableStateFlow<List<String>>(emptyList())
    private var startedAt: TimeMark = TimeSource.Monotonic.markNow()
    private var opening = false

    // What the links and the conversation said, kept after opening so a device report can show why a channel stayed
    // silent (a release build has no logcat). Messages are kept as their direction and time only ([ConnectionLog]).
    // The links write from their own threads, so the log is replaced whole each time.
    private val diagnostics = MutableStateFlow(ConnectionLog())

    private fun record(line: String) {
        log?.invoke(line)
        val ms = startedAt.elapsedNow().inWholeMilliseconds
        diagnostics.update { it.add(ms, line) }
    }

    private fun note(step: String) {
        val line = "+${startedAt.elapsedNow().inWholeMilliseconds} $step"
        steps.update { it + line }
    }

    /** The last lines of the link and conversation for a device report, as [detail] allows; empty before a connection. */
    fun diagnosticsReport(detail: ReportDetail): String {
        val lines = diagnostics.value.lines(detail, MAX_REPORT_LINES)
        if (lines.isEmpty()) return ""
        return buildString {
            appendLine()
            appendLine("Connection log (last ${lines.size} lines, milliseconds since the attempt began; no message contents):")
            lines.forEach { appendLine("  $it") }
        }
    }

    /** What a driver may use of this connection. */
    private val host = object : DriverHost {
        override val log: ((String) -> Unit)? get() = this@EarbudsConnection::record
        override val state: MutableStateFlow<EarbudState> get() = _state
        override val settings: MutableStateFlow<List<SettingGroup>> get() = _settings
        override val extra: MutableStateFlow<Any?> get() = _extra
        override val connected: Boolean get() = _status.value is LinkStatus.Connected
        override val link: ControlLink? get() = this@EarbudsConnection.link
        override fun launch(block: suspend CoroutineScope.() -> Unit): Job? = session?.launch(block = block)
        override fun eq(event: EqEvent) {
            _eqEvents.tryEmit(event)
        }
        override fun assistantIsGoogle(): Boolean = this@EarbudsConnection.assistantIsGoogle()
        override fun localTime(): LocalTime? = transport.localTime()
        override val platform: PlatformInfo get() = this@EarbudsConnection.platform
        override val textStore: TextStore? get() = this@EarbudsConnection.textStore
        override fun pollCapMs(): Long = if (foreground) FOREGROUND_POLL_MS else BACKGROUND_POLL_MS
    }

    /** What opening a channel may use of this connection. */
    private val env = object : OpenEnv {
        override val transport: Transport get() = this@EarbudsConnection.transport
        override val log: ((String) -> Unit)? get() = this@EarbudsConnection::record

        /** [record], and while a channel opens, the links' lines as steps of the failure report too. */
        override val linkLog: (String) -> Unit = { line ->
            this@EarbudsConnection.record(line)
            if (opening) this@EarbudsConnection.note(line)
        }
        override fun note(step: String) = this@EarbudsConnection.note(step)
        override fun <L : ControlLink> hold(link: L): L = link.also { this@EarbudsConnection.link = it }
    }

    /** The last raw reply to each of SOUNDPEATS' GETs, for the device report and a recording's own reads. Empty for other brands. */
    val lastReplies: Map<Command, ByteArray> get() = (driver as? SoundpeatsDriver)?.replies ?: emptyMap()

    /**
     * Opens the control channel to [device]. On Android the caller holds the Bluetooth permission.
     * One opening at a time for the same earbuds: the screens and the status notification share
     * this connection, and a second call while it is connecting, reconnecting or connected used
     * to cancel the opening already under way and start over, so the two could keep cancelling
     * each other and the earbuds never finished connecting (MeloBuds A30, 2026-12-15). A failed
     * attempt is not in the way: connecting again after one starts a fresh opening.
     */
    fun connect(device: Paired) {
        val current = _status.value
        val currentDevice = when (current) {
            is LinkStatus.Connecting -> current.device
            is LinkStatus.Reconnecting -> current.device
            is LinkStatus.Connected -> current.device
            else -> null
        }
        if (currentDevice?.address == device.address) return
        disconnect()
        _state.value = lastBatteryState(device.address)
        _settings.value = emptyList()
        _extra.value = null
        _lastReapply.value = null
        reapplyGate = BoundedGate(REAPPLY_MAX_ROUNDS)
        if (!transport.isOn) {
            _status.value = LinkStatus.Failed(device, LinkStatus.Reason.BLUETOOTH_OFF)
            return
        }
        val token = Any()
        attempt = token
        steps.value = emptyList()
        diagnostics.value = ConnectionLog()
        startedAt = TimeSource.Monotonic.markNow()
        val spec = Brands[device.brand]
        val driver = spec.driver(device, host)
        this.driver = driver
        _status.value = LinkStatus.Connecting(device)
        val s = CoroutineScope(scope.coroutineContext + Job(scope.coroutineContext[Job]))
        session = s
        // Reapplying the user's adjustments runs beside the channel loop, in the same
        // session, so a disconnect ends it and a channel that drops and opens again
        // inside this connection does not start it over.
        s.launch { reapplyAfterFirstRead(device, token) }
        s.launch { recordBattery(device, token) }
        s.launch {
            // Once the channel has been open, a drop is followed by a few retries: the H3
            // restarts its Bluetooth link after an LDAC or two-devices change
            // (docs/soundpeats/PROTOCOL.md section 11). The last state stays on screen meanwhile.
            var everOpen = false
            var retries = 0
            while (true) {
                opening = true
                val opened = try {
                    // Each link is [link] while it opens, so [disconnect] can abort it.
                    spec.open(env, device, driver)
                } catch (_: ScanNotAllowed) {
                    note("stopped: no permission to scan for it")
                    fail(token, device, LinkStatus.Reason.NO_SCAN_PERMISSION)
                    return@launch
                } catch (_: NotFound) {
                    note("stopped: the scan did not find its advert")
                    fail(token, device, LinkStatus.Reason.NOT_FOUND)
                    return@launch
                } catch (e: IOException) {
                    log?.invoke("could not open: ${e.message}")
                    note("failed: ${ConnectionReport.describe(e)}")
                    if (transport.hiddenBySystem(e) && !everOpen) {
                        fail(token, device, LinkStatus.Reason.HIDDEN_BY_ANDROID)
                        return@launch
                    }
                    if (e is NeedsNewerAndroid && !everOpen) {
                        fail(token, device, LinkStatus.Reason.NEEDS_NEWER_ANDROID)
                        return@launch
                    }
                    if (everOpen && retries < RECONNECT_DELAYS_MS.size) {
                        delay(RECONNECT_DELAYS_MS[retries++])
                        continue
                    }
                    fail(token, device, if (everOpen) LinkStatus.Reason.LOST else LinkStatus.Reason.COULD_NOT_OPEN)
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RuntimeException) {
                    if (transport.notPermitted(e)) {
                        note("failed: ${ConnectionReport.describe(e)}")
                        fail(token, device, LinkStatus.Reason.NO_PERMISSION)
                        return@launch
                    }
                    // A fault in one brand's opening is a channel that did not open, not a crash.
                    log?.invoke("could not open: $e")
                    note("failed: ${ConnectionReport.describe(e)}")
                    fail(token, device, if (everOpen) LinkStatus.Reason.LOST else LinkStatus.Reason.COULD_NOT_OPEN)
                    return@launch
                } finally {
                    opening = false
                }
                everOpen = true
                channelGeneration++
                _status.value = LinkStatus.Connected(device)
                log?.invoke("open")
                note("open")
                val openedAt = TimeSource.Monotonic.markNow()
                try {
                    driver.serve(opened)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RuntimeException) {
                    // A fault in one brand's driver ends this channel, which is then opened again; it never ends the app.
                    log?.invoke("stopped: $e")
                    note("stopped: ${ConnectionReport.describe(e)}")
                }
                log?.invoke("closed")
                note("closed after ${openedAt.elapsedNow().inWholeSeconds} s" + (opened.traffic?.let { " ($it)" } ?: ""))
                opened.close()
                // A channel that keeps closing straight away does not earn fresh retries.
                if (openedAt.elapsedNow().inWholeMilliseconds >= STABLE_MS) retries = 0
                if (attempt !== token) return@launch
                if (retries >= RECONNECT_DELAYS_MS.size) {
                    fail(token, device, LinkStatus.Reason.LOST)
                    return@launch
                }
                _status.value = LinkStatus.Reconnecting(device)
                delay(RECONNECT_DELAYS_MS[retries++])
            }
        }
    }

    /**
     * The last battery reading this side actually received for [address], shown while a
     * fresh channel opens so reopening does not blank a known pair. Only a recent sample
     * is seeded, and only battery values: settings and switches wait for the earbuds to
     * answer again. Real replies replace each seeded value as they arrive.
     */
    fun lastBatteryState(address: String): EarbudState {
        val history = batteryHistory(address) ?: return EarbudState()
        val now = Clock.System.now().epochSeconds
        val sample = history.samples(now).lastOrNull { now - it.epochSeconds <= LAST_BATTERY_SEED_SECONDS } ?: return EarbudState()
        val values = buildMap {
            sample.left?.let { put(Command.BATTERY_LEFT, Value.Number(it)) }
            sample.right?.let { put(Command.BATTERY_RIGHT, Value.Number(it)) }
            sample.case?.let { put(Command.BATTERY_CASE, Value.Number(it)) }
        }
        val charging = buildMap {
            sample.leftCharging?.let { put(Command.BATTERY_LEFT, it) }
            sample.rightCharging?.let { put(Command.BATTERY_RIGHT, it) }
            sample.caseCharging?.let { put(Command.BATTERY_CASE, it) }
        }
        return EarbudState(values = values, batteryCharging = charging, seededBattery = values.keys)
    }

    /** Changes one of the [settings]: it shows at once, and the earbuds' acknowledgement or next state confirms it. */
    fun changeSetting(change: SettingChange) {
        captureDesired { desired -> captureRow(desired, change, _settings.value) }
        driver?.changeSetting(change)
    }

    /**
     * Sets one of the shared settings. The change shows at once, and the earbuds' answer or a read-back
     * [READ_BACK_MS] later replaces the guess (docs/DESIGN.md); how it goes out is the brand's driver's.
     */
    fun set(command: Command, vararg payload: Int) {
        payload.singleOrNull()?.let { value -> captureDesired { desired -> captureCommand(desired, command, value) } }
        driver?.set(command, payload)
    }

    /** The battery history kept on this side for the device at [address]. */
    fun batteryHistory(address: String): BatteryHistoryStore? = textStore?.let { BatteryHistoryStore(it, address) }

    /** The system's local date and time, for the screens' last reading lines. */
    fun localTime(): LocalTime? = transport.localTime()

    fun batteryAlertSettings(address: String): BatteryAlertSettings =
        batteryHistory(address)?.settings() ?: BatteryAlertSettings()

    fun setBatteryAlert(address: String, settings: BatteryAlertSettings) {
        batteryHistory(address)?.saveSettings(settings)
    }

    /**
     * Records battery readings while the channel is open, for the history, the last
     * reading and the low case alert. It never opens or holds a channel by itself: it
     * only follows the state of a connection the screens or the status already opened,
     * which is what keeps the QCY advert free in the background.
     */
    private suspend fun recordBattery(device: Paired, token: Any) {
        val history = batteryHistory(device.address) ?: return
        // A poll answer with the same percent leaves the state flow unchanged, so
        // without this tick a steady reading was never recorded again and the last
        // reading froze at the connect, however often the earbuds answered. The
        // tick only follows a connection already open; it opens nothing.
        val tick = flow {
            while (true) {
                emit(Unit)
                // Minimised or hidden, the steady-reading tick slows to the
                // background rhythm; a changed reading still records at once
                // through the state flow, so no alert waits for the tick.
                delay(if (foreground) RECORD_TICK_MS else BACKGROUND_RECORD_TICK_MS)
            }
        }
        combine(_state, _status, tick) { state, status, _ -> state to status }.collect { (state, status) ->
            if (attempt !== token) return@collect
            if (status !is LinkStatus.Connected) return@collect
            val now = Clock.System.now().epochSeconds
            val repeat = if (foreground) FOREGROUND_REPEAT_SECONDS else BACKGROUND_REPEAT_SECONDS
            history.record(state, now, localTime()?.let { BatteryMonths.key(it.year, it.month) }, repeat)?.let { percent ->
                _batteryAlerts.tryEmit(BatteryAlert(device, percent, history.settings().threshold))
            }
        }
    }

    /** The profiles of the device at [address], or null where the app keeps no settings text. */
    fun profileStore(address: String): ProfileStore? = textStore?.let { ProfileStore(it, address) }

    /** The reapply choice kept for the device at [address]; off where none was kept. */
    fun reapplySettings(address: String): ReapplySettings =
        textStore?.let { ReapplyStore(it, address).loadSettings() } ?: ReapplySettings()

    /**
     * Keeps the reapply choice for the device at [address]. Turning it on while that
     * device is connected also remembers its adjustments as they stand, so the next
     * connection reapplies those.
     */
    fun setReapply(address: String, settings: ReapplySettings) {
        val store = textStore ?: return
        val reapply = ReapplyStore(store, address)
        reapply.saveSettings(settings)
        if (settings.enabled && currentDevice()?.address == address) {
            reapply.saveDesired(snapshotDesired(reapply.loadDesired(), _state.value, _settings.value))
        }
    }

    /**
     * Applies [profile] to the connected earbuds: the values kept for this device, or the
     * preview's defaults where none were kept. The writes go out in the safe order
     * [planProfile] gives, in the session's scope, so leaving the screen does not stop
     * a profile halfway and a disconnect does. Each step is confirmed for real before
     * the next ([runSteps]): its wanted value still standing after the read-back
     * window, or in the fresh settled read of the channel that came back after a
     * restart, with the rest replanned against that read and a refused step retried
     * once. Game mode goes through the normal [set], which is what brings multipoint
     * back on the QCY models after their restart.
     *
     * The returned result is the plan; [onDone] receives what actually went out, on the
     * session's thread, exactly once. While a profile or the reapply is writing,
     * another call queues behind it instead of interleaving or failing; a call
     * with no channel open reports its asked settings as failed. The screens
     * warn about a restart before calling this, from [Profiles.needsRestart].
     */
    fun applyProfile(profile: UseProfile, onDone: ((ProfileResult) -> Unit)? = null): ProfileResult =
        enqueueProfile(ProfileJob(profile, null, null, onDone, channelGeneration))

    /**
     * [applyProfile] bound to the earbuds at [expectedAddress]: where the
     * connection has moved to another pair since the user or the rule chose
     * these, nothing is written to the wrong earbuds and the result reports
     * the asked settings as failed.
     */
    fun applyProfile(
        profile: UseProfile,
        expectedAddress: String,
        onDone: ((ProfileResult) -> Unit)? = null,
    ): ProfileResult = enqueueProfile(ProfileJob(profile, null, expectedAddress, onDone, channelGeneration))

    /**
     * [applyProfile] with the values given instead of the profile's kept ones, for an
     * automation that asks for part of a profile (leaving a game turning only game mode
     * off). [profile] still names the result. The same one-at-a-time queue, write order
     * and restart waits apply.
     */
    fun applyProfileSettings(
        profile: UseProfile,
        settings: ProfileSettings,
        onDone: ((ProfileResult) -> Unit)? = null,
    ): ProfileResult = enqueueProfile(ProfileJob(profile, settings, null, onDone, channelGeneration))

    /** [applyProfileSettings] bound to the earbuds at [expectedAddress], as [applyProfile] with an address. */
    fun applyProfileSettings(
        profile: UseProfile,
        settings: ProfileSettings,
        expectedAddress: String,
        onDone: ((ProfileResult) -> Unit)? = null,
    ): ProfileResult = enqueueProfile(ProfileJob(profile, settings, expectedAddress, onDone, channelGeneration))

    /**
     * Queues [job] behind any profile or reapply already writing, or starts
     * it now. The returned result is the plan as it stands at the call;
     * [ProfileJob.onDone] always receives the outcome exactly once, also
     * where a write throws, the channel never comes back, the device changed
     * or the connection ends while the job waits.
     */
    private fun enqueueProfile(job: ProfileJob): ProfileResult {
        val settings = job.settings ?: settingsFor(job)
        val planned = plannedResult(job.profile, settings)
        if (!profileJobCanRun(job)) {
            finishProfile(job, ProfileResult(job.profile, applied = 0, skipped = 0, failed = settings.asked))
            return planned.copy(applied = 0, failed = settings.asked)
        }
        if (applyingProfile != null) {
            profileQueue.addLast(job)
            return planned
        }
        startProfile(job)
        return planned
    }

    private fun settingsFor(job: ProfileJob): ProfileSettings {
        val address = job.expectedAddress ?: currentDevice()?.address
        return address?.let { profileStore(it)?.load(job.profile) } ?: Profiles.defaults(job.profile)
    }

    private fun plannedResult(profile: UseProfile, settings: ProfileSettings): ProfileResult =
        try {
            val plan = planProfile(settings, _state.value, _settings.value)
            ProfileResult(
                profile, applied = plan.steps.size, skipped = plan.skippedFields.size,
                unchanged = plan.unchanged, skippedFields = plan.skippedFields,
            )
        } catch (e: Exception) {
            log?.invoke("profile plan failed: $e")
            ProfileResult(profile, applied = 0, skipped = 0, failed = settings.asked)
        }

    private fun profileJobCanRun(job: ProfileJob): Boolean {
        val device = currentDevice() ?: return false
        if (job.expectedAddress != null && job.expectedAddress != device.address) return false
        // Connecting and reconnecting count: the writes wait for the channel
        // in awaitChannel, which is what a queued profile behind a restart
        // that dropped the channel needs.
        return session?.coroutineContext?.get(Job)?.isActive == true &&
            _status.value !is LinkStatus.Idle && _status.value !is LinkStatus.Failed
    }

    private fun finishProfile(job: ProfileJob, result: ProfileResult) {
        if (job.finished) return
        job.finished = true
        if (activeProfileJob === job) activeProfileJob = null
        try {
            job.onDone?.invoke(result)
        } catch (e: Exception) {
            // A screen's callback failing must not strand the queue behind it.
            log?.invoke("profile result callback failed: $e")
        }
    }

    private fun startProfile(job: ProfileJob) {
        val applying = Any()
        applyingProfile = applying
        activeProfileJob = job
        val launched = session?.launch {
            var applied = 0
            var failed = 0
            var planned = ProfileResult(job.profile, applied = 0, skipped = 0, failed = 0)
            var steps = 0
            try {
                // Replanned when it actually runs: queued behind another
                // profile or the reapply, the state it meets is the fresh one.
                // Where the channel dropped and came back while it queued, the
                // plan waits for that channel's full read to settle first, so
                // it is not made against the stale state of the old channel.
                if (job.enqueuedGeneration != channelGeneration || _status.value !is LinkStatus.Connected) {
                    awaitFreshRead(job.enqueuedGeneration)
                }
                val settings = job.settings ?: settingsFor(job)
                if (!profileJobCanRun(job)) {
                    failed = settings.asked
                } else {
                    val plan = planProfile(settings, _state.value, _settings.value)
                    steps = plan.steps.size
                    planned = ProfileResult(
                        job.profile, applied = steps, skipped = plan.skippedFields.size,
                        unchanged = plan.unchanged, skippedFields = plan.skippedFields,
                    )
                    val outcome = runSteps(
                        initial = plan.steps,
                        expectedAddress = job.expectedAddress,
                        replan = { planProfile(settings, _state.value, _settings.value).steps },
                        onProgress = { done, owed -> applied = done; failed = owed },
                    )
                    applied = outcome.applied
                    failed = outcome.failed
                    // A replan after a restart can owe a step the first plan
                    // counted unchanged (multipoint reverted by game mode), so
                    // the owed total is what was actually confirmed or failed.
                    steps = maxOf(steps, applied + failed)
                }
            } catch (e: CancellationException) {
                // A disconnect mid-profile: the writes still owed are failed, and the
                // screens still hear the outcome before the cancellation goes on.
                if (applyingProfile === applying) applyingProfile = null
                finishProfile(job, planned.copy(applied = applied, failed = maxOf(failed, steps - applied)))
                drainProfileQueue()
                throw e
            } catch (e: Exception) {
                // A driver write throwing ends this profile, never the queue:
                // the outcome is reported and the next job still runs.
                log?.invoke("profile apply failed: $e")
                failed = maxOf(failed, steps - applied)
            }
            if (applyingProfile === applying) applyingProfile = null
            finishProfile(job, planned.copy(applied = applied, failed = failed))
            drainProfileQueue()
        }
        if (launched == null) {
            if (applyingProfile === applying) applyingProfile = null
            val settings = job.settings ?: settingsFor(job)
            finishProfile(job, ProfileResult(job.profile, applied = 0, skipped = 0, failed = settings.asked))
            drainProfileQueue()
        }
    }

    /** Starts the next queued profile, failing the ones that can no longer run. */
    private fun drainProfileQueue() {
        while (applyingProfile == null && profileQueue.isNotEmpty()) {
            val next = profileQueue.removeFirst()
            if (profileJobCanRun(next)) {
                startProfile(next)
            } else {
                val settings = next.settings ?: settingsFor(next)
                finishProfile(next, ProfileResult(next.profile, applied = 0, skipped = 0, failed = settings.asked))
            }
        }
    }

    /** Every queued profile concludes as failed; used when the connection ends. */
    private fun failQueuedProfiles() {
        while (profileQueue.isNotEmpty()) {
            val job = profileQueue.removeFirst()
            val settings = job.settings ?: settingsFor(job)
            finishProfile(job, ProfileResult(job.profile, applied = 0, skipped = 0, failed = settings.asked))
        }
    }

    /** The device of the current attempt, connecting, connected or reconnecting; null otherwise. */
    private fun currentDevice(): Paired? = when (val current = _status.value) {
        is LinkStatus.Connecting -> current.device
        is LinkStatus.Reconnecting -> current.device
        is LinkStatus.Connected -> current.device
        else -> null
    }

    /**
     * Remembers a change the user just made as the wanted value, where reapplying is on
     * for the connected device. Profile and reapply writes pass through [set] and
     * [changeSetting] too, so what they set is what the next connection reapplies; the
     * brands' own writes inside their drivers do not pass here and are not remembered.
     */
    private fun captureDesired(change: (ReapplyDesired) -> ReapplyDesired) {
        val store = textStore ?: return
        val address = currentDevice()?.address ?: return
        val reapply = ReapplyStore(store, address)
        if (!reapply.loadSettings().enabled) return
        val desired = reapply.loadDesired()
        val next = change(desired)
        if (next != desired) reapply.saveDesired(next)
    }

    /** One profile or reapply write, through the same paths a manual change takes. */
    private fun writeStep(step: SettingStep) {
        when (step) {
            is SettingStep.CommandStep -> set(step.command, step.value)
            is SettingStep.ToggleStep -> changeSetting(SettingChange.Toggle(step.key, step.on))
            is SettingStep.ChoiceStep -> changeSetting(SettingChange.Choice(step.key, step.option))
        }
    }

    /**
     * True when the channel is open, waiting for it where a restart dropped it and the
     * connection is bringing it back. False when the attempt failed, was disconnected, or
     * the channel did not come back within [CHANNEL_WAIT_MS].
     */
    private suspend fun awaitChannel(): Boolean {
        if (_status.value is LinkStatus.Connected) return true
        if (_status.value !is LinkStatus.Reconnecting && _status.value !is LinkStatus.Connecting) return false
        val back = withTimeoutOrNull(CHANNEL_WAIT_MS) {
            _status.first { it is LinkStatus.Connected || it is LinkStatus.Failed || it is LinkStatus.Idle }
        }
        return back is LinkStatus.Connected
    }

    /** What one confirmed-steps run came to: steps the earbuds confirmed, and steps they did not. */
    private data class StepsOutcome(val applied: Int, val failed: Int)

    private enum class StepOutcome { CONFIRMED, REFUSED, DROPPED, LOST }

    /**
     * Waits for a channel newer than [seenGeneration] to give its full read: the
     * channel back, then the opening burst settled (quiet for [REAPPLY_SETTLE_MS], at
     * most [REAPPLY_SETTLE_MAX_MS]), so a plan or a confirmation reads the whole state
     * the earbuds reported on this channel and not its first frame or the stale state
     * of the channel before. Returns the generation settled, [seenGeneration] itself
     * where the channel never dropped, or null where no channel came back.
     */
    private suspend fun awaitFreshRead(seenGeneration: Int): Int? {
        if (_status.value is LinkStatus.Connected && channelGeneration == seenGeneration) return seenGeneration
        val stale = _state.value to _settings.value
        if (!awaitChannel()) return null
        settleRead(stale)
        return if (_status.value is LinkStatus.Connected) channelGeneration else null
    }

    /**
     * The opening reads arrive in a burst; wait for them to stand still, briefly.
     * Where [stale] is the previous channel's read, quiet alone is not a fresh read:
     * the burst gets at least [FRESH_READ_MIN_MS] to replace it, so a slow opening
     * is not planned against the old channel's state.
     */
    private suspend fun settleRead(stale: Pair<EarbudState, List<SettingGroup>>? = null) {
        var seen = _state.value to _settings.value
        var settledFor = 0L
        var waited = 0L
        while (waited < REAPPLY_SETTLE_MAX_MS &&
            (settledFor < REAPPLY_SETTLE_MS || (stale != null && seen == stale && waited < FRESH_READ_MIN_MS))
        ) {
            delay(REAPPLY_SETTLE_STEP_MS)
            waited += REAPPLY_SETTLE_STEP_MS
            val now = _state.value to _settings.value
            settledFor = if (now == seen) settledFor + REAPPLY_SETTLE_STEP_MS else 0L
            seen = now
        }
    }

    /**
     * One step's real confirmation. The optimistic value a driver shows at once is not
     * it: the step is confirmed only where the wanted value still stands after the
     * read-back window ([PROFILE_CONFIRM_MS], past the [READ_BACK_MS] read-back every
     * driver schedules), so a write the earbuds refused, whose read-back reverts the
     * value, is seen as refused. A channel that drops under the write (a restart) is
     * [StepOutcome.DROPPED]: the caller then takes the fresh settled read of the new
     * channel as the confirmation, or replans what the restart reverted.
     */
    private suspend fun confirmStep(step: SettingStep, seenGeneration: Int): StepOutcome {
        val window = if (step.mayRestart) PROFILE_RESTART_CONFIRM_MS else PROFILE_CONFIRM_MS
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < window) {
            when (_status.value) {
                is LinkStatus.Failed, is LinkStatus.Idle -> return StepOutcome.LOST
                is LinkStatus.Connecting, is LinkStatus.Reconnecting -> return StepOutcome.DROPPED
                is LinkStatus.Connected -> if (channelGeneration != seenGeneration) return StepOutcome.DROPPED
            }
            delay(REAPPLY_SETTLE_STEP_MS)
        }
        return if (stepMatches(step, _state.value, _settings.value) == true) {
            StepOutcome.CONFIRMED
        } else {
            StepOutcome.REFUSED
        }
    }

    /**
     * The restoration queue a profile and a reapply share: [initial] steps written one
     * at a time, each confirmed for real ([confirmStep]), a refused step retried once,
     * and where a restart drops the channel the rest replanned ([replan], at most
     * [MAX_REPLANS] times) against the fresh settled read of the new channel, so a
     * step the restart reverted is written again and a step that landed while the
     * channel was down is not. Nothing loops: retries and replans are both bounded,
     * and a field whose retries are spent never comes back through a replan.
     */
    private suspend fun runSteps(
        initial: List<SettingStep>,
        expectedAddress: String?,
        replan: () -> List<SettingStep>,
        onProgress: (applied: Int, failed: Int) -> Unit = { _, _ -> },
    ): StepsOutcome {
        val queue = ArrayDeque(initial)
        val attempts = mutableMapOf<String, Int>()
        val confirmed = mutableSetOf<String>()
        val failedFields = mutableSetOf<String>()
        var replans = 0
        var seenGeneration = channelGeneration

        fun progress() = onProgress(confirmed.size, failedFields.count { it !in confirmed })
        fun failRemaining() {
            for (step in queue) if (step.field !in confirmed) failedFields += step.field
            queue.clear()
            progress()
        }

        while (queue.isNotEmpty()) {
            val step = queue.first()
            val fresh = awaitFreshRead(seenGeneration)
            if (fresh == null) {
                failRemaining()
                break
            }
            if (fresh != seenGeneration) {
                seenGeneration = fresh
                if (expectedAddress != null && currentDevice()?.address != expectedAddress) {
                    failRemaining()
                    break
                }
                if (stepMatches(step, _state.value, _settings.value) == true) {
                    // It landed while the channel was down: the fresh read confirms it.
                    confirmed += step.field
                    failedFields -= step.field
                    queue.removeFirst()
                    progress()
                    continue
                }
                if ((attempts[step.field] ?: 0) >= MAX_STEP_ATTEMPTS) {
                    failedFields += step.field
                    queue.removeFirst()
                    progress()
                    continue
                }
                if (replans < MAX_REPLANS) {
                    replans++
                    val next = remainingSteps(replan(), failedFields)
                    // A field the fresh plan owes again was reverted by the
                    // restart: it has to be confirmed again to count.
                    confirmed.removeAll(next.map { it.field }.toSet())
                    queue.clear()
                    queue.addAll(next)
                    progress()
                    continue
                }
            }
            if (expectedAddress != null && currentDevice()?.address != expectedAddress) {
                failRemaining()
                break
            }
            attempts[step.field] = (attempts[step.field] ?: 0) + 1
            val outcome = try {
                writeStep(step)
                confirmStep(step, seenGeneration)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log?.invoke("step ${step.field} failed: $e")
                StepOutcome.REFUSED
            }
            when (outcome) {
                StepOutcome.CONFIRMED -> {
                    confirmed += step.field
                    failedFields -= step.field
                    queue.removeFirst()
                    progress()
                    if (queue.isNotEmpty()) delay(PROFILE_STEP_DELAY_MS)
                }
                StepOutcome.REFUSED -> {
                    if ((attempts[step.field] ?: 0) < MAX_STEP_ATTEMPTS) {
                        delay(PROFILE_STEP_DELAY_MS)
                    } else {
                        failedFields += step.field
                        queue.removeFirst()
                        progress()
                    }
                }
                // The loop's fresh-read wait settles the new channel, confirms
                // what landed and replans what the restart reverted.
                StepOutcome.DROPPED -> Unit
                StepOutcome.LOST -> failRemaining()
            }
        }
        progress()
        return StepsOutcome(confirmed.size, failedFields.count { it !in confirmed })
    }

    /**
     * Reapplying on this connection: after the first state read has settled, only the
     * adjustments that differ are written, each confirmed for real like a profile step
     * ([runSteps]), and the outcome lands in [lastReapply] where anything was written.
     * Where a restart the reapply itself caused drops the channel with steps still
     * owed, one more bounded round ([REAPPLY_MAX_ROUNDS] in all) runs after the new
     * channel's full read settles, replanned against it; a refused write on a channel
     * that never dropped starts no second round, and nothing loops.
     */
    private suspend fun reapplyAfterFirstRead(device: Paired, token: Any) {
        val store = textStore ?: return
        // The first read: something the earbuds reported, not the empty state connect starts from.
        combine(_state, _settings, _status) { state, groups, status -> Triple(state, groups, status) }
            .first { (state, groups, status) ->
                // Seeded battery alone is not a first read: the comparison
                // waits for something the earbuds actually reported.
                state.withoutSeededBattery().values.isNotEmpty() || groups.any { it.settings.isNotEmpty() } ||
                    status is LinkStatus.Failed || status is LinkStatus.Idle
            }
        if (attempt !== token) return
        // The opening reads arrive in a burst; wait for them to settle, briefly, so the
        // comparison reads the whole state and not its first frame.
        settleRead()
        var totalApplied = 0
        while (attempt === token && reapplyGate.left > 0) {
            // The reapply writes through the same one-at-a-time gate as a manual
            // or automation profile: it waits for the one under way, claims the
            // gate before planning (so the comparison is against the state it
            // will write to), and queued profiles run after it, never interleaved.
            while (applyingProfile != null) {
                delay(REAPPLY_SETTLE_STEP_MS)
                if (attempt !== token) return
            }
            if (attempt !== token) return
            val applying = Any()
            applyingProfile = applying
            val generationBefore = channelGeneration
            var outcome: StepsOutcome? = null
            try {
                val reapply = ReapplyStore(store, device.address)
                fun plan() = planReapply(
                    reapply.loadSettings(), reapply.loadDesired(), _state.value, _settings.value,
                )
                val steps = plan()
                if (steps.isEmpty() || !reapplyGate.claim()) return
                outcome = runSteps(
                    initial = steps,
                    expectedAddress = device.address,
                    replan = ::plan,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log?.invoke("reapply failed: $e")
            } finally {
                if (applyingProfile === applying) applyingProfile = null
                drainProfileQueue()
            }
            val done = outcome ?: return
            totalApplied += done.applied
            if (totalApplied > 0 || done.failed > 0) {
                _lastReapply.value = ReapplyResult(totalApplied, done.failed)
            }
            // Another round only where the channel actually dropped and came
            // back with steps still owed, after its full read settles; the
            // bounded gate caps the rounds on this connection either way.
            if (done.failed == 0 || reapplyGate.left == 0) return
            if (channelGeneration == generationBefore && _status.value is LinkStatus.Connected) return
            if (awaitFreshRead(generationBefore) == null) return
        }
    }

    /** Sends one EQ write, built by the Sound tab's target for these earbuds, as their brand sends it. */
    fun sendEq(frames: List<ByteArray>) {
        driver?.sendEq(frames)
    }

    /** Starts the ear tip fit test where the earbuds have one; the result arrives in [state]. */
    fun startFitTest(keepAnc: Boolean) {
        driver?.startFitTest(keepAnc)
    }

    /** Factory reset. Call only from a confirmation the user has just accepted on screen. */
    fun factoryResetConfirmedByUser() {
        driver?.factoryResetConfirmedByUser()
    }

    /**
     * Closes the channel. Safe to call at any time, including while connecting. With
     * [keepFailure] the last failure stays on show instead of turning into Idle: releasing the
     * channel because nobody needs it any more must not take the error, and its copyable
     * report, away before the user has seen it.
     */
    fun disconnect(keepFailure: Boolean = false) {
        attempt = null
        applyingProfile = null
        // Queued profiles and the one under way conclude as failed here;
        // the active one's cancellation reports nothing twice. None is
        // left waiting forever, even where its coroutine never ran.
        activeProfileJob?.let { job ->
            val settings = job.settings ?: settingsFor(job)
            finishProfile(job, ProfileResult(job.profile, applied = 0, skipped = 0, failed = settings.asked))
        }
        failQueuedProfiles()
        link?.close()             // unblocks a pending connect or read
        link = null
        driver = null
        session?.cancel()
        session = null
        if (!keepFailure || _status.value !is LinkStatus.Failed) _status.value = LinkStatus.Idle
    }

    /** Reports a failure of [token]'s attempt, unless [disconnect] or a newer attempt replaced it. */
    private fun fail(token: Any, device: Paired, reason: LinkStatus.Reason) {
        if (attempt !== token) return
        attempt = null
        link?.close()
        link = null
        _status.value = LinkStatus.Failed(device, reason, attemptReport(device, reason))
    }

    /** What the failed attempt tried, with the facts that tell one phone and device from another (no serial, no full address). */
    private fun attemptReport(device: Paired, reason: LinkStatus.Reason): ConnectionReport.Attempt {
        val facts = listOf(
            "Brand" to device.brand.name.lowercase(),
            "Model" to (device.model ?: "not known before the channel opens"),
            "Service" to (device.service ?: "the brand's default"),
            "Failure" to reason.name.lowercase().replace('_', ' '),
        ) + transport.deviceFacts(device.address) + (platform.hostLabel to platform.host)
        return ConnectionReport.Attempt(device.name, facts, steps.value)
    }

    companion object {
        /** The H3 sends the new state about 2 s after a SET (docs/soundpeats/PROTOCOL.md section 11). */
        const val READ_BACK_MS = 3_000L

        /** Waits before each try to reopen a channel that closed. The H3 took about 2 s to take one again. */
        val RECONNECT_DELAYS_MS = longArrayOf(1_000, 2_000, 3_000)

        /** A channel open this long counts as working, so the retries start over when it closes. */
        const val STABLE_MS = 10_000L
        const val LAST_BATTERY_SEED_SECONDS = 24L * 60 * 60

        /** The H3 confirms ANC off about 1.7 s after the SET; wait at most this long. */
        const val ANC_CONFIRM_MS = 5_000L

        /** Then this long before the fit test: started 0.3 s after, it failed; the official app waits about 1 s. */
        const val ANC_SETTLE_MS = 1_500L

        /** How long turning ANC off usually takes before the test starts, for the progress bar. */
        const val ANC_OFF_TYPICAL_MS = 3_200L

        /** Longest wait for a fit result before noise control goes back on regardless. */
        const val FIT_WAIT_MS = 20_000L

        /** The pause between two profile or reapply writes, so each lands before the next. */
        const val PROFILE_STEP_DELAY_MS = 350L

        /**
         * How long a profile or reapply step waits for its real confirmation: past the
         * [READ_BACK_MS] read-back, so a refused write has reverted by then. A step
         * that may restart the earbuds gets longer where the channel stays up; where
         * it drops, the fresh settled read of the new channel confirms instead.
         */
        const val PROFILE_CONFIRM_MS = 4_000L
        const val PROFILE_RESTART_CONFIRM_MS = 6_000L

        /** Writes of one step in all, and replans after a reconnection in all, per run. */
        const val MAX_STEP_ATTEMPTS = 2
        const val MAX_REPLANS = 3

        /** Reapply rounds on one connection in all, the post-restart round included. */
        const val REAPPLY_MAX_ROUNDS = 2

        /** How long a profile or reapply waits for a dropped channel to come back before giving up. */
        const val CHANNEL_WAIT_MS = 30_000L

        /** How long the first state read must stand still before a reapply compares against it. */
        const val REAPPLY_SETTLE_MS = 700L

        /** The longest a reapply waits for that settling, however busy the opening reads are. */
        const val REAPPLY_SETTLE_MAX_MS = 6_000L

        /** How often the settling is checked. */
        const val REAPPLY_SETTLE_STEP_MS = 100L

        /** The least a reconnected channel's opening burst gets to replace the stale read. */
        const val FRESH_READ_MIN_MS = 2_000L
        /** How many lines of the connection log a device report shows. */
        const val MAX_REPORT_LINES = 150

        /** Battery poll cap with the screens or window on view, and hidden. */
        const val FOREGROUND_POLL_MS = 10_000L
        const val BACKGROUND_POLL_MS = 30_000L

        /** How often [recordBattery] re-checks a steady reading. */
        const val RECORD_TICK_MS = 30_000L
        const val BACKGROUND_RECORD_TICK_MS = 5L * 60_000

        /** A steady reading recorded again this often, on view and hidden. */
        const val FOREGROUND_REPEAT_SECONDS = 60L
        const val BACKGROUND_REPEAT_SECONDS = 15L * 60
    }
}
