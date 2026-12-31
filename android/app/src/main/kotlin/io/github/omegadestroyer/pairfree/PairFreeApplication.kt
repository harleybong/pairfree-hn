package io.github.omegadestroyer.pairfree


import io.github.omegadestroyer.pairfree.protocol.UnlistedReport
import android.bluetooth.BluetoothDevice
import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.omegadestroyer.pairfree.bluetooth.AudioLinks
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.bluetooth.AndroidTransport
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.androidPlatform
import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Bond
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.bluetooth.isLeSide
import io.github.omegadestroyer.pairfree.bluetooth.withoutLeTwins
import io.github.omegadestroyer.pairfree.bluetooth.SpeakerDevice
import io.github.omegadestroyer.pairfree.bluetooth.speakerDeviceOf
import io.github.omegadestroyer.pairfree.eq.EqOpener
import io.github.omegadestroyer.pairfree.eq.PhoneEqController
import io.github.omegadestroyer.pairfree.eq.PhoneEqStore
import io.github.omegadestroyer.pairfree.eq.PrefsTextStore
import io.github.omegadestroyer.pairfree.eq.Equalizer
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Identify
import io.github.omegadestroyer.pairfree.protocol.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.github.omegadestroyer.pairfree.widget.PairFreeWidget
import io.github.omegadestroyer.pairfree.widget.WidgetCache
import io.github.omegadestroyer.pairfree.widget.WidgetNoise
import io.github.omegadestroyer.pairfree.widget.WidgetToggles
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.offers
import io.github.omegadestroyer.pairfree.look.InterfaceChoice
import io.github.omegadestroyer.pairfree.look.InterfaceChoices
import io.github.omegadestroyer.pairfree.look.Looks
import io.github.omegadestroyer.pairfree.status.StatusSnapshot
import io.github.omegadestroyer.pairfree.ui.deviceFormat
import io.github.omegadestroyer.pairfree.ui.deviceFormatBitmap
import io.github.omegadestroyer.pairfree.protocol.widget.ToggleKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import io.github.omegadestroyer.pairfree.bluetooth.AdvertScanner
import io.github.omegadestroyer.pairfree.protocol.AdvertPlacement
import io.github.omegadestroyer.pairfree.protocol.AdvertScanSummary
import io.github.omegadestroyer.pairfree.protocol.Maker
import java.util.TimeZone

/** The app process; it holds the [Hub] the screens and the status notification share. */
class PairFreeApplication : Application() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Languages.wrap(base))

    override fun onCreate() {
        super.onCreate()
        // The Hub is lazy in fact, not only in declaration: nothing here
        // touches it, so a process started for anything else does not build
        // the connection, the EQ and their collectors. The watch bridge
        // starts from the Hub itself, and a watch command creates the Hub
        // through WearListenerService, so tile commands keep working.
        // Search shortcuts are published from MainActivity in the foreground only:
        // background publishes burn the ShortcutManager rate limit.
    }

    @Volatile private var hubOrNull: Hub? = null

    val hub: Hub
        get() = hubOrNull ?: synchronized(this) { hubOrNull ?: Hub(this).also { hubOrNull = it } }

    /** The Hub only where it already exists; background widget work must not create it. */
    val hubIfCreated: Hub? get() = hubOrNull

    /** Dark mode or the wallpaper changed: a look that follows the phone's colours gets its widgets drawn again (widget/WidgetLook.kt). */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        io.github.omegadestroyer.pairfree.widget.PairFreeWidget.refreshAll(this)
    }
}

/** What the home screen widget follows: the channel, the earbuds' state and rows, and the EQ. */
private data class WidgetInputs(
    val status: LinkStatus,
    val state: EarbudState,
    val groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
    val eq: io.github.omegadestroyer.pairfree.eq.EqState?,
)

/** The state values the widget cache and its switches read; battery and other updates must not redraw it. */
private val WIDGET_COMMANDS: Set<Command> = buildSet {
    add(Command.FIRMWARE_VERSION)
    add(Command.BATTERY_RIGHT)
    add(Command.ANC_MODE)
    add(Command.ANC_LEVEL)
    add(Command.TRANSPARENCY_LEVEL)
    addAll(Command.entries.filter { it.kind == Kind.SWITCH })
}

private fun EarbudState.forWidgets(): EarbudState =
    if (values.keys.all { it in WIDGET_COMMANDS }) this else copy(values = values.filterKeys { it in WIDGET_COMMANDS })

/** The process's [Hub]. */
val Context.hub: Hub get() = (applicationContext as PairFreeApplication).hub

/** The Hub only where it already exists. */
val Context.hubIfCreated: Hub? get() = (applicationContext as PairFreeApplication).hubIfCreated

/**
 * What outlives the screens: the connection to the earbuds, the EQ this phone keeps for them,
 * and the notes of when PairFree's own channel was open. The screens and the status
 * notification share them. The channel stays open while either needs it and closes when
 * neither does (docs/DESIGN.md, Notification).
 */
class Hub(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val prefs: SharedPreferences = app.getSharedPreferences("pairfree", Context.MODE_PRIVATE)
    val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    /** Debug builds log every frame to Logcat under the tag `PairFree`; release builds log nothing. */
    val connection = EarbudsConnection(
        scope,
        AndroidTransport(app, adapter, prefs),
        androidPlatform(),
        log = if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { line -> Log.d(LOG_TAG, line) } else null,
        assistantIsGoogle = ::assistantIsGoogle,
        textStore = PrefsTextStore(prefs),
    )

    /**
     * Whether the phone's digital assistant is Google's, as Samsung's plugin decides it for the Buds4
     * family's touch-and-hold option. Android may not let an app read the setting; Google is then assumed.
     */
    private fun assistantIsGoogle(): Boolean = try {
        val assistant = Settings.Secure.getString(app.contentResolver, "assistant").orEmpty()
        assistant.isEmpty() || assistant.substringBefore('/') == GOOGLE_ASSISTANT
    } catch (_: SecurityException) {
        true
    }

    /** Whether paired earbuds are connected to the phone for sound, for the status notification. */
    val audio = AudioLinks(app, adapter)

    /** EQ profiles and the current EQ, kept on the phone; changes go out over [connection]. */
    init { io.github.omegadestroyer.pairfree.brands.WmKeys.store = PrefsTextStore(prefs) }
    init { io.github.omegadestroyer.pairfree.brands.WalkersPresets.store = PrefsTextStore(prefs) }
    val equalizer = Equalizer(PrefsTextStore(prefs), scope, { frames -> connection.sendEq(frames) }, { app.getString(R.string.eq_imported_name) })

    /** Opens [equalizer] for the connected earbuds of any brand; the Sound tab and the home screen widget share it. */
    val eqOpener = EqOpener(connection, equalizer, scope)

    /**
     * The phone-side equalizer for recognised speakers and soundbars (Sonin 3.0): each device's
     * curve kept on the phone, applied through Android's effect only while that device is the
     * phone's active Bluetooth output. The audio route changing is what re-reads it, not a poll.
     */
    val phoneEq = PhoneEqController(PhoneEqStore(PrefsTextStore(prefs)), audio, ::speakerDevices)

    init {
        val audioManager = app.getSystemService(android.media.AudioManager::class.java)
        audioManager?.registerAudioDeviceCallback(
            object : android.media.AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<android.media.AudioDeviceInfo>) = refreshPhoneEq()
                override fun onAudioDevicesRemoved(removedDevices: Array<android.media.AudioDeviceInfo>) = refreshPhoneEq()
            },
            android.os.Handler(android.os.Looper.getMainLooper()),
        )
        refreshPhoneEq()
    }

    /**
     * The route now, and once more shortly after: the Bluetooth profile proxies the route is read
     * through arrive a moment after they are asked for, and a first reading of "not known" must
     * not leave an enabled curve off until the next route change.
     */
    private fun refreshPhoneEq() {
        phoneEq.refresh()
        scope.launch {
            delay(1_500L)
            phoneEq.refresh()
        }
    }

    /**
     * Paired speakers and soundbars Sonin recognises but does not control (the JBL Bar and LG
     * XBOOM Go catalogue): listed beside the earbuds with their own screen, never opened as a
     * control channel. Empty without the permission or with Bluetooth off.
     */
    @SuppressLint("MissingPermission") // checked first
    fun speakerDevices(): List<SpeakerDevice> {
        if (!hasPermission() || adapter?.isEnabled != true) return emptyList()
        return adapter.bondedDevices
            .mapNotNull { d -> speakerDeviceOf(d.address, d.name, d.alias) }
            .sortedBy { it.shownName }
    }

    /** A profile a notification button asked for, waiting for its screen and, where needed, its restart confirmation. */
    data class PendingProfile(val address: String, val profile: UseProfile)

    private val _pendingProfile = MutableStateFlow<PendingProfile?>(null)
    val pendingProfile: StateFlow<PendingProfile?> = _pendingProfile.asStateFlow()

    fun askProfile(address: String, profile: UseProfile) { _pendingProfile.value = PendingProfile(address, profile) }
    fun clearPendingProfile() { _pendingProfile.value = null }

    /** The device whose battery screen a low case alert asked to open, if any. */
    private val _openBatteryFor = MutableStateFlow<String?>(null)
    val openBatteryFor: StateFlow<String?> = _openBatteryFor.asStateFlow()

    fun askBattery(address: String) { _openBatteryFor.value = address }
    fun clearOpenBattery() { _openBatteryFor.value = null }

    private var screensVisible = false
    private var notificationHolds = false
    private var widgetHolds = false
    private var automationHolds = false
    private var qcyRelease: Job? = null
    private var qcyReleasedAddress: String? = null
    private var qcyReleasedAt = 0L

    /** Whether the screens are on view: the status notification does not retry over a failure they are showing. */
    val screensAreVisible: Boolean get() = screensVisible

    /** The screens are on view, or not: they need the channel only while they are. */
    fun screens(visible: Boolean) {
        screensVisible = visible
        connection.setForeground(visible)
        if (visible) {
            qcyRelease?.cancel()
            qcyRelease = null
            qcyReleasedAddress = null
        } else {
            scheduleQcyRelease()
            // The grace must protect the channel even when the notification has
            // not marked its hold yet, or could not start: releaseIfUnused here
            // disconnected QCY earbuds the moment the user went Home, before
            // the grace ever ran (MeloBuds A30, 2026-12-16).
            if (currentDeviceBrand() == Brand.QCY) return
        }
        releaseIfUnused()
    }

    /**
     * Leaving PairFree for a moment, to answer something or check another app, is not closing
     * it: the QCY channel stays for [QCY_RELEASE_GRACE_MS], so coming straight back does not
     * reconnect. Once the grace passes with the screens still hidden, the channel is let go
     * as before and the earbuds advertise again for the next open or for the other device.
     */
    private fun scheduleQcyRelease() {
        qcyRelease?.cancel()
        qcyRelease = scope.launch {
            delay(QCY_RELEASE_GRACE_MS)
            qcyRelease = null
            if (!screensVisible) {
                releaseQcyChannel()
                releaseIfUnused()
            }
        }
    }

    /**
     * QCY earbuds are found by their advert, and they stop advertising while PairFree holds
     * their LE channel. Holding that channel for the status notification after the screens
     * close left the MeloBuds A30 unreachable on the next open: no advert, the remembered LE
     * side gone and the classic serial channel refused, while turning the notification off,
     * which dropped the channel cleanly, made it connect again (owner, 2026-12-15). So the
     * notification does not hold a QCY channel past the screens for good: after the grace in
     * [scheduleQcyRelease] it is closed cleanly here, the earbuds advertise again, and the
     * next open finds them. The notification itself stays while the earbuds are connected
     * for sound, showing the last reading, without holding this channel. Other brands keep
     * the held channel as before.
     */
    private fun currentDevice(): Paired? = when (val status = connection.status.value) {
        is LinkStatus.Connecting -> status.device
        is LinkStatus.Reconnecting -> status.device
        is LinkStatus.Connected -> status.device
        is LinkStatus.Failed -> status.device
        else -> null
    }

    private fun currentDeviceBrand(): Brand? = currentDevice()?.brand

    private fun releaseQcyChannel() {
        if (widgetHolds || automationHolds) return
        val device = currentDevice()
        if (device?.brand == Brand.QCY) {
            // Recorded before disconnecting: Android answers this deliberate release
            // with the same ACL disconnect broadcast as earbuds going into their case,
            // and the status notification must not treat its own release as the
            // earbuds leaving (MeloBuds A30, 2026-12-16, still on v1.3.1).
            qcyReleasedAddress = device.address
            qcyReleasedAt = SystemClock.elapsedRealtime()
            // Kept across process death too, so the connected for sound state is
            // honest until the app is opened again. Foreground opening resumes
            // control automatically and clears it in AppViewModel.connect.
            prefs.edit { putLong(KEY_QCY_RELEASED + device.address, System.currentTimeMillis()) }
            connection.disconnect(keepFailure = true)
        }
    }

    /**
     * Lets go of the QCY channel now, for the status notification's periodic
     * re-read: it opened the channel only to read, and holding it would stop
     * the earbuds advertising for the other device again. Screens, widget and
     * automation holds still win, exactly as in [releaseQcyChannel].
     */
    fun releaseQcyChannelNow() {
        if (screensVisible) return
        releaseQcyChannel()
        releaseIfUnused()
    }

    /** Whether PairFree itself let go of the QCY channel at [address] just now. */
    fun qcyReleaseWasIntentional(address: String): Boolean =
        qcyReleasedAddress == address && SystemClock.elapsedRealtime() - qcyReleasedAt < QCY_RELEASE_MARK_MS

    /** Whether PairFree let go of the QCY channel at [address] and has not taken it back since. */
    fun qcyControlReleased(address: String): Boolean = prefs.contains(KEY_QCY_RELEASED + address)

    /** The user asked for the channel at [address] again: the release is over. */
    fun clearQcyControlReleased(address: String) {
        prefs.edit { remove(KEY_QCY_RELEASED + address) }
    }

    /** The status notification holds the channel, or lets it go. */
    fun notification(holds: Boolean) {
        notificationHolds = holds
        releaseIfUnused()
    }

    /** The home screen widget holds the channel while it applies a tap, or lets it go. */
    fun widget(holds: Boolean) {
        widgetHolds = holds
        if (!holds && !screensVisible && qcyRelease == null) releaseQcyChannel()
        releaseIfUnused()
    }

    /** An automation rule holds the channel while it applies its profile, or lets it go. */
    fun automation(holds: Boolean) {
        automationHolds = holds
        if (!holds && !screensVisible && qcyRelease == null) releaseQcyChannel()
        releaseIfUnused()
    }

    private fun releaseIfUnused() {
        if (!screensVisible && !notificationHolds && !widgetHolds && !automationHolds) connection.disconnect(keepFailure = true)
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /**
     * Paired earbuds PairFree can control, of every brand. Only earbuds the app can control, not every
     * bonded audio device; the AUDIO_VIDEO class also drops watches. The brand comes from [Identify]
     * (a brand's own service, else a brand word in the name, else an exact model name; data/identify.json),
     * then that brand's code picks the model and service (each brand's PROTOCOL.md). Empty without the
     * permission or with Bluetooth off.
     */
    /** The last [pairedEarbuds] answer and the bonded list it was read from, so unchanged pairings are not identified again. */
    private var pairedCache: Pair<List<String>, List<Paired>>? = null

    @SuppressLint("MissingPermission") // checked first
    fun pairedEarbuds(): List<Paired> {
        if (!hasPermission() || adapter?.isEnabled != true) {
            pairedCache = null
            return emptyList()
        }
        val bonded = adapter.bondedDevices.toList()
        // Everything listing() reads, per device, plus the placements a scan stored: any change misses the cache.
        val fingerprint = bonded.map { d ->
            listOf(
                d.address, d.name.orEmpty(), d.alias.orEmpty(), d.type.toString(),
                d.bluetoothClass?.majorDeviceClass.toString(),
                d.uuids.orEmpty().joinToString(",") { it.uuid.toString() },
            ).joinToString("|")
        } + prefs.getString(KEY_PLACED, "{}").orEmpty()
        pairedCache?.takeIf { it.first == fingerprint }?.let { return it.second }
        val paired = bonded
            .mapNotNull { d -> listing(d).first?.let { Bond(it, isLeSide(d.type == BluetoothDevice.DEVICE_TYPE_LE, d.uuids.orEmpty().map { u -> u.uuid.toString() })) } }
            .withoutLeTwins()
            .sortedBy { it.shownName }
        pairedCache = fingerprint to paired
        return paired
    }

    /**
     * Devices a scan placed (docs/DESIGN.md, Finding the earbuds, "Renamed earbuds"): per address the brand and the model's name, kept
     * so later launches list them without scanning. Only a placement the user asked for is stored.
     */
    private fun placedOf(address: String): AdvertPlacement? = try {
        JSONObject(prefs.getString(KEY_PLACED, "{}")).optJSONObject(address.uppercase())
            ?.let { o -> Maker.entries.firstOrNull { it.name == o.getString("maker") }?.let { AdvertPlacement(it, o.getString("name")) } }
    } catch (_: JSONException) {
        null
    }

    private fun storePlaced(placed: Map<String, AdvertPlacement>) {
        val all = try {
            JSONObject(prefs.getString(KEY_PLACED, "{}"))
        } catch (_: JSONException) {
            JSONObject()
        }
        for ((address, p) in placed) all.put(address.uppercase(), JSONObject().put("maker", p.maker.name).put("name", p.name))
        prefs.edit { putString(KEY_PLACED, all.toString()) }
    }

    /** The last scan for renamed earbuds, summarised without addresses for the report; null before one ran. */
    var lastScan: AdvertScanSummary? = null
        private set

    /**
     * Scans for the adverts of the unlisted paired devices' brands and places each device an advert names; the result is stored. Needs
     * BLUETOOTH_SCAN, which the caller asked for. Returns how many devices were placed, or null when the scan could not run.
     */
    @SuppressLint("MissingPermission") // the caller checked both
    suspend fun scanForRenamed(): Int? {
        if (!hasPermission() || adapter?.isEnabled != true) return null
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return null
        val unplaced = unlistedDevices().filter { it.verdict == NO_BRAND }.map { it.device.address }
        if (unplaced.isEmpty()) return 0
        val rules = Brands.ALL.mapNotNull { it.placeByAdvert }
        val log = if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { line: String -> Log.d(LOG_TAG, line); Unit } else null
        val outcome = AdvertScanner(adapter, log).scan(rules, unplaced) ?: return null
        lastScan = outcome.summary
        storePlaced(outcome.placed)
        return outcome.placed.size
    }

    /** A paired device PairFree does not list, as the connect screen offers it and as Android describes it (issues #95 and #103). */
    data class Unlisted(val shownName: String, val device: UnlistedReport.Device, val verdict: String)

    @SuppressLint("MissingPermission") // checked first
    fun unlistedDevices(): List<Unlisted> {
        if (!hasPermission() || adapter?.isEnabled != true) return emptyList()
        return adapter.bondedDevices
            .mapNotNull { d ->
                val (paired, verdict) = listing(d)
                if (paired != null) return@mapNotNull null
                // A recognised speaker is listed with its own screen, not missing.
                if (speakerDeviceOf(d.address, d.name, d.alias) != null) return@mapNotNull null
                val type = when (d.type) {
                    BluetoothDevice.DEVICE_TYPE_CLASSIC -> "classic"
                    BluetoothDevice.DEVICE_TYPE_LE -> "LE"
                    BluetoothDevice.DEVICE_TYPE_DUAL -> "classic and LE"
                    else -> "unknown"
                }
                Unlisted(
                    d.alias?.takeIf { it.isNotBlank() } ?: d.name ?: d.address,
                    UnlistedReport.Device(
                        d.name, d.address, d.bluetoothClass?.majorDeviceClass, d.bluetoothClass?.deviceClass, type,
                        d.uuids.orEmpty().map { it.uuid.toString() },
                    ),
                    verdict,
                )
            }
            .sortedBy { it.shownName }
    }

    /** Android's major device class as a word, for the report of an unlisted device. */
    private fun classWord(major: Int?): String = when (major) {
        0x0100 -> "computer"
        0x0200 -> "phone"
        0x0300 -> "networking device"
        0x0500 -> "peripheral"
        0x0600 -> "imaging device"
        0x0700 -> "wearable"
        0x0800 -> "toy"
        0x0900 -> "health device"
        else -> "another kind of device"
    }

    /** [d] as earbuds PairFree can control, or else why it is not one (in English, for the report). */
    @SuppressLint("MissingPermission") // the callers checked
    private fun listing(d: BluetoothDevice): Pair<Paired?, String> {
        val name = d.name ?: d.address
        val uuids = d.uuids.orEmpty().map { it.uuid.toString() }
        // The brand first (Identify, data/identify.json), then that brand's own code picks the model and the
        // service to open ([io.github.omegadestroyer.pairfree.brands.BrandSpec.paired]); a brand's earbuds it cannot
        // control (Sony's LE side, 1MORE's Tuya models, EarFun's on other chips) drop out there.
        val spec = Identify.maker(name, uuids)?.let { Brands[it] } ?: return listPlaced(d, uuids)
        val major = d.bluetoothClass?.majorDeviceClass
        val brand = spec.brand.name.lowercase()
        if (!spec.listedForClass(major)) return null to "taken for $brand, but Android classes it as 0x%04x (${classWord(major)}), not as audio".format(major ?: 0)
        val paired = spec.paired(d.address, name, uuids) ?: return null to "taken for $brand, but PairFree cannot control this one"
        return paired.copy(alias = d.alias?.takeIf { it.isNotBlank() && it != name }) to ""
    }

    /**
     * A device its name and services do not place, placed earlier by a scan of the brands' adverts: its own name is replaced by the model's, which
     * the brand's code reads, and what Android shows for it (the name the user gave) is kept as the alias. Else it is not listed.
     */
    @SuppressLint("MissingPermission") // the callers checked
    private fun listPlaced(d: BluetoothDevice, uuids: List<String>): Pair<Paired?, String> {
        val placed = placedOf(d.address) ?: return null to NO_BRAND
        val spec = Brands[placed.maker]
        val major = d.bluetoothClass?.majorDeviceClass
        if (!spec.listedForClass(major)) return null to "placed as ${placed.maker.name.lowercase()} by a scan, but Android classes it as 0x%04x, not as audio".format(major ?: 0)
        val paired = spec.paired(d.address, placed.name, uuids) ?: return null to "placed as ${placed.maker.name.lowercase()} by a scan, but PairFree cannot control this one"
        return paired.copy(alias = (d.alias ?: d.name)?.takeIf { it.isNotBlank() && it != placed.name }) to ""
    }

    /** When the current channel opened, on [snoopClockMs]; null while none is open. */
    private var openSince: Long? = null

    /** Now, as a snoop log counts it: local wall-clock time read as UTC (SnoopScanner.Found). */
    fun snoopClockMs(): Long {
        val now = System.currentTimeMillis()
        return now + TimeZone.getDefault().getOffset(now)
    }

    /** PairFree's own channel sessions of the last days, the open one included, widened by [OWN_MARGIN_MS]. */
    fun ownSessions(): List<LongRange> {
        val open = openSince?.let { listOf(it..snoopClockMs()) }.orEmpty()
        return (storedSessions() + open).map { (it.first - OWN_MARGIN_MS)..(it.last + OWN_MARGIN_MS) }
    }

    private fun storedSessions(): List<LongRange> = try {
        val a = JSONArray(prefs.getString(KEY_OWN_SESSIONS, "[]"))
        List(a.length()) { a.getJSONArray(it).let { s -> s.getLong(0)..s.getLong(1) } }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun storeOwnSession(start: Long, end: Long) {
        val keep = storedSessions().filter { it.last > end - OWN_SESSIONS_KEPT_MS } + listOf(start..end)
        val a = JSONArray()
        for (s in keep.takeLast(MAX_OWN_SESSIONS)) a.put(JSONArray().put(s.first).put(s.last))
        prefs.edit { putString(KEY_OWN_SESSIONS, a.toString()) }
    }

    init {
        // SoundPEATS earbuds cannot report their EQ, so each newly opened channel gets this phone's back.
        // It also notes when its channel is open, so a recording can leave out what it sent itself.
        scope.launch {
            connection.status.collect {
                if (it is LinkStatus.Connected) {
                    equalizer.channelOpened(it.device.address)
                    if (openSince == null) openSince = snoopClockMs()
                } else {
                    openSince?.let { start -> storeOwnSession(start, snoopClockMs()) }
                    openSince = null
                }
            }
        }
    }

    init {
        // The low-battery card's Got it button dismisses its notification.
        app.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    NotificationManagerCompat.from(context).cancel(BATTERY_NOTIFICATION_ID)
                }
            },
            IntentFilter(ACTION_DISMISS_BATTERY),
            Context.RECEIVER_NOT_EXPORTED,
        )
    }

    init {
        // The low case alert: it only follows readings of a channel already open, so it
        // never holds the QCY channel in the background just to watch the closed case.
        scope.launch {
            connection.batteryAlerts.collect { alert ->
                val channel = NotificationChannel(
                    BATTERY_CHANNEL,
                    app.getString(R.string.battery_alert_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = app.getString(R.string.battery_alert_channel_description) }
                app.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
                val open = PendingIntent.getActivity(
                    app, alert.device.address.hashCode(),
                    Intent(app, MainActivity::class.java)
                        .putExtra(EXTRA_OPEN_BATTERY, alert.device.address)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val title = app.getString(R.string.battery_alert_notification_title, alert.device.shownName, alert.percent)
                val body = app.getString(R.string.battery_alert_notification_body)
                val builder = NotificationCompat.Builder(app, BATTERY_CHANNEL)
                    .setSmallIcon(R.drawable.ic_status)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                if (InterfaceChoices.chosen(app) == InterfaceChoice.NEW) {
                    // The preview's low-battery card: the drawing of the
                    // connected format, and Got it beside Open Sonin. The
                    // plain title and text stay for compact surfaces.
                    // The preview's graphite by the phone's dark mode, as
                    // on the screens; the chosen look does not carry in.
                    val night = Looks.night(app)
                    val dark = night
                    val inkAccent = 0xFFFF7A1A.toInt()
                    val inkText = (if (night) 0xFFF2F3F5 else 0xFF17191D).toInt()
                    val inkSecondary = (if (night) 0xFFA7ADB8 else 0xFF5C626D).toInt()
                    val inkRaised = (if (night) 0xFF242830 else 0xFFECEEF2).toInt()
                    val inkOutline = (if (night) 0xFF31363F else 0xFFDDE0E6).toInt()
                    val views = android.widget.RemoteViews(app.packageName, R.layout.status_notification_low_new).apply {
                        setInt(
                            R.id.status_root, "setBackgroundResource",
                            if (dark) R.drawable.status_notification_bg_new else R.drawable.status_notification_bg_new_light,
                        )
                        setInt(
                            R.id.status_drawing, "setBackgroundResource",
                            if (dark) R.drawable.status_notification_cell_new else R.drawable.status_notification_cell_new_light,
                        )
                        setImageViewBitmap(
                            R.id.status_drawing,
                            deviceFormatBitmap(
                                deviceFormat(modelOf(alert.device, connection.state.value)?.form, alert.device.name),
                                172, 144,
                                inkRaised, inkOutline,
                                inkAccent,
                            ),
                        )
                        setTextViewText(
                            R.id.status_header,
                            app.getString(R.string.app_name).uppercase() + "  ·  " + app.getString(R.string.notification_low_battery).uppercase(),
                        )
                        setTextColor(R.id.status_header, inkAccent)
                        setTextViewText(R.id.status_title, alert.device.shownName)
                        setTextColor(R.id.status_title, inkText)
                        setTextViewText(R.id.status_battery, title + ". " + body)
                        setTextColor(R.id.status_battery, inkSecondary)
                    }
                    val dismiss = PendingIntent.getBroadcast(
                        app, BATTERY_NOTIFICATION_ID,
                        Intent(ACTION_DISMISS_BATTERY).setPackage(app.packageName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    builder
                        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                        .setCustomContentView(views)
                        .setCustomBigContentView(views)
                        .setColor(inkAccent)
                        .addAction(0, app.getString(R.string.notification_understood), dismiss)
                        .addAction(0, app.getString(R.string.notification_open_sonin), open)
                }
                val notification = builder.build()
                try {
                    NotificationManagerCompat.from(app).notify(BATTERY_NOTIFICATION_ID, notification)
                } catch (_: SecurityException) {
                    // Notifications are off; the battery screen still shows the reading.
                }
            }
        }
    }

    init {
        // The home screen widget follows the earbuds and their state, and remembers what connected earbuds show that the tables
        // do not give (docs/DESIGN.md, Widget).
        scope.launch {
            combine(connection.status, connection.state, connection.settings, equalizer.state) { status, state, groups, eq ->
                WidgetInputs(status, state.forWidgets(), groups, eq)
            }.distinctUntilChanged().collect { (status, state, groups, eq) ->
                if (status is LinkStatus.Connected) {
                    val device = status.device
                    WidgetCache.record(prefs, device, state, eq.takeIf { equalizer.openFor == device.address })
                    WidgetNoise.record(prefs, device.address, state, groups)
                    val model = modelOf(device, state)
                    WidgetToggles.record(prefs, device.address, ToggleKeys.offered(state, groups) { state.offers(it, model) })
                }
                PairFreeWidget.requestRefresh(app, scope)
            }
        }
    }

    init {
        // The last reading of QCY earbuds, kept whether or not the status notification
        // is on: after the channel is let go, the connected for sound state and the
        // notification show this battery instead of holding the channel to ask again.
        // Only readings with a battery in them replace the kept one.
        scope.launch {
            combine(connection.status, connection.state, connection.settings) { status, state, groups ->
                Triple(status, state, groups)
            }.collect { (status, state, groups) ->
                val device = (status as? LinkStatus.Connected)?.device ?: return@collect
                if (device.brand != Brand.QCY) return@collect
                // A seeded battery is the kept reading itself, shown while
                // the channel opens: saving it again would move its time to
                // now and pass an old reading off as a fresh one.
                if (listOf(Command.BATTERY_LEFT, Command.BATTERY_RIGHT, Command.BATTERY_CASE)
                        .none { state.supports(it) && it !in state.seededBattery }
                ) return@collect
                val encoded = StatusSnapshot.encode(state, groups, System.currentTimeMillis() / 1000) ?: return@collect
                val key = KEY_READING + device.address
                val old = prefs.getString(key, null)
                if (old == null || !StatusSnapshot.sameReading(old, encoded)) {
                    prefs.edit { putString(key, encoded) }
                }
            }
        }
    }

    init {
        // Last, once every field the bridge reads exists: publishing the
        // watch state starts with the Hub, whenever and by whoever it was
        // first needed (screens, notification, widget or a watch command).
        io.github.omegadestroyer.pairfree.wear.WearBridge.start(app, this)
    }

    companion object {
        const val LOG_TAG = "PairFree"
        const val EXTRA_OPEN_BATTERY = "io.github.omegadestroyer.pairfree.OPEN_BATTERY"
        /** The distinct action of a notification profile button that opens the app for its restart confirmation. */
        const val ACTION_PENDING_PROFILE = "io.github.omegadestroyer.pairfree.action.PENDING_PROFILE"
        const val EXTRA_PENDING_PROFILE = "io.github.omegadestroyer.pairfree.PENDING_PROFILE"
        const val EXTRA_PROFILE_ADDRESS = "io.github.omegadestroyer.pairfree.PROFILE_ADDRESS"
        private const val BATTERY_CHANNEL = "battery"
        private const val BATTERY_NOTIFICATION_ID = 2
        private const val ACTION_DISMISS_BATTERY = "io.github.omegadestroyer.pairfree.action.DISMISS_BATTERY"
        private const val GOOGLE_ASSISTANT = "com.google.android.googlequicksearchbox"
        private const val KEY_OWN_SESSIONS = "own_sessions"
        private const val KEY_QCY_RELEASED = "qcy_control_released_"
        /** The status notification's kept reading, written there and in the init above. */
        private const val KEY_READING = "status_reading_"
        private const val KEY_PLACED = "placed_by_advert"
        private const val NO_BRAND = "no brand recognised from its name or services"

        /** Frames this close to PairFree's own session count as its own. */
        /** How long a QCY channel survives the screens hiding, so a quick return does not reconnect. */
        private const val QCY_RELEASE_GRACE_MS = 120_000L
        private const val QCY_RELEASE_MARK_MS = 30_000L
        private const val OWN_MARGIN_MS = 1_500L
        private const val OWN_SESSIONS_KEPT_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_OWN_SESSIONS = 200
    }
}
