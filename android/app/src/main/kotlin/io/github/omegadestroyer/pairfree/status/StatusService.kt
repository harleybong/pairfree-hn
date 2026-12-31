package io.github.omegadestroyer.pairfree.status

import io.github.omegadestroyer.pairfree.Languages
import io.github.omegadestroyer.pairfree.look.LookSpec
import io.github.omegadestroyer.pairfree.look.InterfaceChoice
import io.github.omegadestroyer.pairfree.look.InterfaceChoices
import io.github.omegadestroyer.pairfree.look.Looks
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import io.github.omegadestroyer.pairfree.Hub
import io.github.omegadestroyer.pairfree.MainActivity
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.BatteryEstimates
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.BatteryParts
import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.handoff.HandoffClient
import io.github.omegadestroyer.pairfree.handoff.HandoffProtocol
import io.github.omegadestroyer.pairfree.handoff.HandoffSettings
import io.github.omegadestroyer.pairfree.hub
import io.github.omegadestroyer.pairfree.protocol.BatteryLevel
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.widget.WidgetOptions
import io.github.omegadestroyer.pairfree.widget.WidgetService
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.Value
import io.github.omegadestroyer.pairfree.protocol.widget.ToggleKeys
import io.github.omegadestroyer.pairfree.widget.WidgetLabels
import io.github.omegadestroyer.pairfree.ui.DeviceFormat
import io.github.omegadestroyer.pairfree.ui.deviceFormat
import io.github.omegadestroyer.pairfree.ui.deviceFormatBitmap
import io.github.omegadestroyer.pairfree.ui.numberOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * PairFree's status notification (docs/DESIGN.md, Notification). While earbuds whose choice is
 * PairFree's ([StatusChoice]) are connected, it shows their battery and noise mode, with a
 * button for the next noise mode and one for game mode, each where the earbuds have it. For
 * QCY earbuds it stays after their control channel is let go in the background, showing the
 * last reading without holding that channel. It ends when the earbuds disconnect or when the
 * user picks another choice or other earbuds. That the earbuds are
 * gone it learns from Android's disconnect broadcast and from Bluetooth turning off, and, should
 * a broadcast not arrive, from their sound profiles ([io.github.omegadestroyer.pairfree.bluetooth.AudioLinks]).
 */
class StatusService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var device: Paired? = null
    private var shown: String? = null

    /** The last reading of [device], kept for a QCY notification whose channel was let go. */
    private var lastState = EarbudState()
    private var lastGroups: List<SettingGroup> = emptyList()
    private var channelReleased = false
    private var audioSeenConnected = false
    private var lastReadingAt = 0L

    /**
     * When the QCY channel was let go, wall clock, kept in preferences: the
     * released notification's deadline and its reading's age are measured
     * from here and from [lastReadingAt], so a service restart, a task
     * removal or a process death does not reset either clock and keep a
     * stale notification alive for ever.
     */
    private var releasedAtMs = 0L
    private var rereadJob: Job? = null

    /** The next periodic re-read may not start before this, wall clock, kept across restarts. */
    private var nextRereadAtMs = 0L

    /** When the notification started, so earbuds that are still connecting get a moment. */
    private var since = 0L
    private var startedAtMs = 0L
    private var listening = false

    /** The earbuds disconnecting, or Bluetooth turning off, while the notification shows. */
    private val links = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val gone = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    if (gone != null && gone.address == device?.address && !hub.qcyReleaseWasIntentional(gone.address)) stop()
                }
                BluetoothAdapter.ACTION_STATE_CHANGED ->
                    if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_ON) != BluetoothAdapter.STATE_ON) stop()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            // A sticky restart after the system killed the process carries no
            // intent: show the notification again for the earbuds it was for.
            null -> show(device?.address ?: hub.prefs.getString(KEY_LAST_ADDRESS, null))
            ACTION_SHOW -> show(intent.getStringExtra(EXTRA_ADDRESS))
            ACTION_NEXT_NOISE -> runButton(1)
            ACTION_GAME_MODE -> runButton(2)
            ACTION_DISMISSED -> putBack()
            ACTION_STOP -> {
                val address = intent.getStringExtra(EXTRA_ADDRESS)
                val fromDisconnect = intent.getBooleanExtra(EXTRA_FROM_DISCONNECT, false)
                // The disconnect receiver also fires for PairFree's own QCY release;
                // that stop is ignored, a stop the user asked for never is.
                val ownRelease = fromDisconnect && address != null && hub.qcyReleaseWasIntentional(address)
                if (!ownRelease && (address == null || address == device?.address || device == null)) stop()
            }
            else -> stop()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission") // checked first
    private fun show(address: String?) {
        // Hold first: going Home before this ran used to let the screens drop
        // the QCY channel under a notification that was still starting.
        if (address != null) {
            hub.notification(holds = true)
            hub.prefs.edit { putString(KEY_LAST_ADDRESS, address) }
        }
        createChannel(this)
        val hub = hub
        val target = if (hub.hasPermission()) hub.pairedEarbuds().firstOrNull { it.address == address } else null
        val status = hub.connection.status.value
        // Connecting counts too: an opening already under way for these earbuds is this
        // notification's opening as much as the screens', and starting another one would
        // cancel it (EarbudsConnection.connect also refuses a second opening now).
        val onIt = target != null && when (status) {
            is LinkStatus.Connected -> status.device.address == target.address
            is LinkStatus.Reconnecting -> status.device.address == target.address
            is LinkStatus.Connecting -> status.device.address == target.address
            else -> false
        }
        // Android wants the notification at once, on every start: the earbuds as they stand when
        // the channel is open already, else connecting. A placeholder here would stay until the
        // earbuds next change something.
        val released = target?.brand == Brand.QCY && !onIt
        // A sticky restart, a task removal and a background start all reach here with
        // no reading in memory. The last reading PairFree actually received is kept
        // per earbuds, so the notification shows battery, modes and its buttons
        // again without opening or holding the QCY channel to learn them.
        if (target != null && (device?.address != target.address || lastState.values.isEmpty())) {
            val restored = restoreReading(target.address)
            lastState = restored.first
            lastGroups = restored.second
            lastReadingAt = restored.third
        }
        val liveState = hub.connection.state.value
        val firstState = when {
            onIt && liveState.values.isNotEmpty() -> mergeReading(lastState, liveState)
            onIt -> lastState
            released -> lastState
            else -> EarbudState()
        }
        val liveGroups = hub.connection.settings.value
        val firstGroups = when {
            onIt && liveGroups.isNotEmpty() -> liveGroups
            onIt || released -> lastGroups
            else -> emptyList()
        }
        val first = StatusNotification.build(this, target, firstState, if (onIt) status else LinkStatus.Idle, firstGroups, channelReleased = released, lastReadingAt = if (released) lastReadingAt else 0L)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        shown = key(first)
        if (target == null) return stop()
        // QCY earbuds are opened by the screens, never by this notification on its own: an
        // opening started in the background when the earbuds connect for sound holds their LE
        // channel, they stop advertising, and the next open cannot find them again, which is
        // what turning the notification off used to fix by hand (MeloBuds A30, 2026-12-15).
        // The notification itself still starts and stays, with the last reading when there
        // is one, and opening PairFree is what opens the channel again.
        if (device?.address != target.address) {
            since = SystemClock.elapsedRealtime()
            startedAtMs = System.currentTimeMillis()
            // A restart resumes the released state as it was, deadline and
            // all, instead of starting a fresh eternal notification.
            channelReleased = released
            audioSeenConnected = hub.prefs.getBoolean(KEY_AUDIO_SEEN + target.address, false)
            releasedAtMs = hub.prefs.getLong(KEY_RELEASED_AT + target.address, 0L)
                .takeIf { it > 0 }
                ?: hub.prefs.getLong(KEY_QCY_RELEASED + target.address, 0L)
            nextRereadAtMs = hub.prefs.getLong(KEY_REREAD_AT + target.address, 0L)
        }
        device = target
        hub.audio.start()
        listen()
        hub.notification(holds = true)
        if (!onIt && QcyNotificationPolicy.openChannelOnShow(target.brand, hub.screensAreVisible)) hub.connection.connect(target)
        if (watching == null) {
            watching = scope.launch {
                launch { watchLink() }
                watch()
            }
        }
    }

    /** The last reading kept for [address]: the saved snapshot, with the battery history filling any part it lacks. */
    private fun restoreReading(address: String): Triple<EarbudState, List<SettingGroup>, Long> {
        val now = System.currentTimeMillis() / 1000
        val saved = StatusSnapshot.decode(hub.prefs.getString(KEY_READING + address, null), now)
        var state = saved?.first ?: EarbudState()
        var at = saved?.third ?: 0L
        val sample = hub.connection.batteryHistory(address)?.samples(now)
            ?.lastOrNull { now - it.epochSeconds <= READING_KEEP_SECONDS }
        if (sample != null && sample.epochSeconds >= at) {
            val values = state.values.toMutableMap()
            sample.left?.let { values[Command.BATTERY_LEFT] = Value.Number(it) }
            sample.right?.let { values[Command.BATTERY_RIGHT] = Value.Number(it) }
            sample.case?.let { values[Command.BATTERY_CASE] = Value.Number(it) }
            val charging = state.batteryCharging.toMutableMap()
            sample.leftCharging?.let { charging[Command.BATTERY_LEFT] = it }
            sample.rightCharging?.let { charging[Command.BATTERY_RIGHT] = it }
            sample.caseCharging?.let { charging[Command.BATTERY_CASE] = it }
            state = state.copy(
                values = values, batteryCharging = charging,
                seededBattery = values.keys.filter {
                    it == Command.BATTERY_LEFT || it == Command.BATTERY_RIGHT || it == Command.BATTERY_CASE
                }.toSet(),
            )
            at = sample.epochSeconds
        }
        return Triple(state, saved?.second ?: emptyList(), at)
    }

    /** Keeps the reading the notification shows, only when what it shows changed. */
    private fun saveReading(address: String, state: EarbudState, groups: List<SettingGroup>) {
        // A battery that is only seeded (the kept reading shown while the
        // channel opens) does not move the reading's time to now: the
        // snapshot keeps the time the reading was actually received, so its
        // age, and the history it seeds, stay honest.
        val batteryCommands = listOf(Command.BATTERY_LEFT, Command.BATTERY_RIGHT, Command.BATTERY_CASE)
        val freshBattery = batteryCommands.any { it in state.values && it !in state.seededBattery }
        val at = if (freshBattery || lastReadingAt <= 0) System.currentTimeMillis() / 1000 else lastReadingAt
        val encoded = StatusSnapshot.encode(state, groups, at) ?: return
        val key = KEY_READING + address
        val old = hub.prefs.getString(key, null)
        if (old != null && StatusSnapshot.sameReading(old, encoded)) return
        hub.prefs.edit { putString(key, encoded) }
        if (freshBattery) lastReadingAt = at
    }

    /**
     * [live] over [kept]: a fresh reply replaces the kept value, a silent
     * command keeps showing its last one. A battery value is seeded in the
     * merge only where neither side received it on this connection, so a
     * kept reading is never passed off as a fresh one.
     */
    private fun mergeReading(kept: EarbudState, live: EarbudState): EarbudState {
        val values = kept.values + live.values
        val seeded = values.keys.filter { command ->
            command in live.seededBattery ||
                (command !in live.values && command in kept.seededBattery)
        }.toSet()
        return kept.copy(
            values = values,
            batteryCharging = kept.batteryCharging + live.batteryCharging,
            seededBattery = seeded,
        )
    }

    private fun listen() {
        if (listening) return
        listening = true
        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED).apply { addAction(BluetoothAdapter.ACTION_STATE_CHANGED) }
        ContextCompat.registerReceiver(this, links, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /**
     * While the channel is not open, checks every few seconds that the earbuds are still connected to the
     * phone for sound, and ends the notification once they are not: a missed disconnect broadcast otherwise
     * left it on Connecting while PairFree kept trying earbuds that were in their case. While the channel is
     * open the connection itself says when it drops, so this waits for that instead of waking on a timer
     * (docs/DESIGN.md, Notification).
     */
    /** The released state began: noted once, in memory and in preferences, so its deadline survives restarts. */
    private fun markReleased(address: String) {
        if (channelReleased && releasedAtMs > 0) return
        channelReleased = true
        releasedAtMs = System.currentTimeMillis()
        hub.prefs.edit { putLong(KEY_RELEASED_AT + address, releasedAtMs) }
    }

    /** Sound was here on this phone: noted once, so sound leaving later ends the notification as before. */
    private fun markAudioSeen(address: String) {
        if (audioSeenConnected) return
        audioSeenConnected = true
        hub.prefs.edit { putBoolean(KEY_AUDIO_SEEN + address, true) }
    }

    /**
     * How long the earbuds have been unconfirmed here: since the channel was
     * let go, or since the last reading, whichever is later. This is the age
     * the deadline and the re-read timer both measure, across restarts.
     */
    private fun unconfirmedAgeMs(): Long {
        val anchor = maxOf(releasedAtMs, lastReadingAt * 1000).takeIf { it > 0 } ?: startedAtMs
        return if (anchor <= 0) 0 else (System.currentTimeMillis() - anchor).coerceAtLeast(0)
    }

    private fun multipointOn(): Boolean? = lastState.switch(Command.MULTIPOINT)

    private suspend fun watchLink() {
        while (true) {
            if (hub.connection.status.value is LinkStatus.Connected) {
                hub.connection.status.first { it !is LinkStatus.Connected }
                continue
            }
            delay(LINK_CHECK_MS)
            val current = device ?: return
            if (hub.connection.status.value is LinkStatus.Connected) continue
            if (SystemClock.elapsedRealtime() - since < LINK_GRACE_MS) continue
            val audio = hub.audio.connected(current.address)
            if (audio == true) markAudioSeen(current.address)
            if (hub.qcyReleaseWasIntentional(current.address)) markReleased(current.address)
            if (!QcyNotificationPolicy.keepAfterLinkCheck(
                    current.brand, audio, channelReleased, audioSeenConnected,
                    multipointOn = multipointOn(), unconfirmedAgeMs = unconfirmedAgeMs(),
                )
            ) return stop()
            maybeReread(current, audio)
        }
    }

    /**
     * The kept reading grows old while the QCY channel is let go. Every
     * fifteen minutes of reading age, and only while the sound is on this
     * phone, the channel opens, reads and lets go again, so the notification
     * and the watch stop showing a battery from an hour ago. Sound on the
     * other device is never disturbed: no sound here, no re-read, and where
     * the paired computer says it holds the channel the re-read waits too,
     * multipoint or not. The timer is the reading's age and the persisted
     * next attempt, so a restart neither re-reads at once nor forgets.
     */
    private fun maybeReread(current: Paired, audio: Boolean?) {
        if (rereadJob?.isActive == true) return
        if (!QcyNotificationPolicy.rereadDue(
                current.brand, audio, channelReleased, hub.screensAreVisible,
                lastReadingAt, System.currentTimeMillis(), nextRereadAtMs,
            )
        ) return
        rereadJob = scope.launch {
            val settings = HandoffSettings(hub.prefs)
            val host = settings.host
            val token = settings.token
            if (host != null && token != null) {
                val answer = kotlinx.coroutines.withContext(Dispatchers.IO) { HandoffClient().ping(host, token) }
                val pong = answer as? HandoffProtocol.Answer.Pong
                if (pong?.held == true && (pong.address == null || pong.address.equals(current.address, ignoreCase = true))) {
                    scheduleReread(current, REREAD_RETRY_MS)
                    return@launch
                }
            }
            if (device?.address != current.address || hub.screensAreVisible) return@launch
            if (hub.audio.connected(current.address) != true) return@launch
            hub.connection.connect(current)
            val connected = kotlinx.coroutines.withTimeoutOrNull(REREAD_CONNECT_MS) {
                hub.connection.status.first { it is LinkStatus.Connected && it.device.address == current.address }
            }
            if (connected == null) {
                hub.connection.disconnect()
                scheduleReread(current, REREAD_RETRY_MS)
                return@launch
            }
            // Read: a fresh battery, not the seeded kept one, then let go.
            kotlinx.coroutines.withTimeoutOrNull(REREAD_READ_MS) {
                hub.connection.state.first { state ->
                    listOf(Command.BATTERY_LEFT, Command.BATTERY_RIGHT, Command.BATTERY_CASE)
                        .any { state.supports(it) && it !in state.seededBattery }
                }
            }
            if (device?.address == current.address && !hub.screensAreVisible) {
                hub.releaseQcyChannelNow()
                markReleased(current.address)
                scheduleReread(current, REREAD_MS)
            }
        }
    }

    private fun scheduleReread(current: Paired, delayMs: Long) {
        nextRereadAtMs = System.currentTimeMillis() + delayMs
        hub.prefs.edit { putLong(KEY_REREAD_AT + current.address, nextRereadAtMs) }
    }

    /** What a notification shows, its buttons included, to post it again only when that changes. */
    private fun key(notification: Notification): String? = notification.extras.getString(StatusNotification.SHOWS)

    /** Follows the connection: updates the notification, opens the channel again a few times while the earbuds finish connecting, and ends when it is gone. */
    @SuppressLint("MissingPermission") // the permission was there when the notification started
    private suspend fun watch() {
        val hub = hub
        var retries = 0
        combine(hub.connection.status, hub.connection.state, hub.connection.settings) { s, st, groups -> Triple(s, st, groups) }.distinctUntilChanged().collect { (status, state, groups) ->
            val current = device ?: return@collect
            when (status) {
                is LinkStatus.Idle -> {
                    // The QCY channel being let go behind the screens is not the earbuds
                    // going away: the notification stays with the last reading while they
                    // are connected for sound, and watchLink ends it when they are not.
                    // An Idle on the screens is the user switching earbuds, and ends it.
                    if (hub.qcyReleaseWasIntentional(current.address)) markReleased(current.address)
                    val audio = hub.audio.connected(current.address)
                    if (audio == true) markAudioSeen(current.address)
                    if (!QcyNotificationPolicy.keepAfterChannelLoss(current.brand, hub.screensAreVisible, audio, SystemClock.elapsedRealtime() - since < LINK_GRACE_MS, channelReleased, audioSeenConnected, multipointOn(), unconfirmedAgeMs())) {
                        return@collect stop()
                    }
                }
                is LinkStatus.Connected -> {
                    retries = 0
                    channelReleased = false
                    releasedAtMs = 0L
                    if (status.device.address != current.address) {
                        // The screens switched earbuds: follow them if the user wants this notification for them.
                        if (wanted(this, status.device)) {
                            device = status.device
                            val restored = restoreReading(status.device.address)
                            lastState = restored.first
                            lastGroups = restored.second
                            lastReadingAt = restored.third
                            audioSeenConnected = hub.prefs.getBoolean(KEY_AUDIO_SEEN + status.device.address, false)
                            releasedAtMs = hub.prefs.getLong(KEY_RELEASED_AT + status.device.address, 0L)
                            nextRereadAtMs = hub.prefs.getLong(KEY_REREAD_AT + status.device.address, 0L)
                        } else return@collect stop()
                    }
                    if (device?.address == status.device.address) {
                        lastState = mergeReading(lastState, state)
                        if (groups.isNotEmpty()) lastGroups = groups
                        saveReading(status.device.address, lastState, lastGroups)
                    }
                }
                is LinkStatus.Failed -> {
                    if (status.device.address != current.address) return@collect stop()
                    // No retry while the screens are showing the failure: each retry put the
                    // notification back on Connecting and took the error, and its copyable
                    // report, off the screen (MeloBuds A30, 2026-12-15).
                    if (status.reason == LinkStatus.Reason.COULD_NOT_OPEN && current.brand != Brand.QCY && retries < MAX_RETRIES && !hub.screensAreVisible && hub.hasPermission() &&
                        hub.audio.connected(current.address) != false
                    ) {
                        retries++
                        delay(RETRY_MS)
                        hub.connection.connect(current)
                    } else if (!QcyNotificationPolicy.keepAfterFailure(current.brand, hub.audio.connected(current.address), SystemClock.elapsedRealtime() - since < LINK_GRACE_MS, channelReleased || hub.qcyReleaseWasIntentional(current.address), audioSeenConnected, multipointOn(), unconfirmedAgeMs())) {
                        return@collect stop()
                    }
                }
                else -> Unit
            }
            // Building the notification (two RemoteViews and its PendingIntents) only pays when what it
            // shows changes: state and settings arrive in bursts that often leave it as it was.
            val released = device?.brand == Brand.QCY && status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
            val shownState = if (released || status is LinkStatus.Connected) lastState else mergeReading(lastState, state)
            val shownGroups = if (groups.isNotEmpty() && !released) groups else lastGroups
            val key = StatusNotification.showsKey(this, device, shownState, status, shownGroups, channelReleased = released, lastReadingAt = if (released) lastReadingAt else 0L)
            if (key != shown) {
                shown = key
                if (canNotify(this)) {
                    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, StatusNotification.build(this, device, shownState, status, shownGroups, channelReleased = released, lastReadingAt = if (released) lastReadingAt else 0L))
                }
            }
        }
    }

    /**
     * Android 14 and later let the user swipe away even a foreground service's notification
     * while the phone is unlocked; the earbuds are still connected, so it comes straight back
     * (owner, 2026-10-14). Choosing None on the Device tab is how to be rid of it.
     */
    @SuppressLint("MissingPermission") // canNotify checks the notification permission
    private fun putBack() {
        val earbuds = device ?: return
        scope.launch {
            delay(PUT_BACK_MS)
            if (device != earbuds || !canNotify(this@StatusService)) return@launch
            val hub = hub
            val status = hub.connection.status.value
            val released = earbuds.brand == Brand.QCY && status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
            val notification = StatusNotification.build(
                this@StatusService, earbuds,
                if (released) lastState else mergeReading(lastState, hub.connection.state.value), status,
                if (released || hub.connection.settings.value.isEmpty()) lastGroups else hub.connection.settings.value,
                channelReleased = released, lastReadingAt = if (released) lastReadingAt else 0L,
            )
            shown = key(notification)
            NotificationManagerCompat.from(this@StatusService).notify(NOTIFICATION_ID, notification)
        }
    }

    /** What button [n] is set to for these earbuds: the noise modes, a profile, a switch, or nothing. */
    private fun runButton(n: Int) {
        val earbuds = device ?: return
        val action = StatusSettings(hub.prefs).button(earbuds.address, n)
        val profile = StatusSettings.profileOf(action)
        when {
            profile != null -> runProfile(profile, earbuds)
            action == StatusSettings.NOISE -> nextNoise(earbuds)
            action == StatusSettings.NONE -> Unit
            else -> flip(action, earbuds)
        }
    }

    /**
     * A profile from a notification button, with the restart guard redone at the tap
     * from the live state: the notification was built from an older reading, and a
     * switch changed since then can turn a direct apply into a restart. With the
     * channel open to these earbuds and no restart in the way it applies at once.
     *
     * A profile that would restart the earbuds, and a tap with no channel open (the
     * QCY case in the background, where PairFree does not hold that channel just for
     * this), normally never reaches here: the button itself is an activity
     * PendingIntent with its own action and extras, so Android opens PairFree on the
     * confirmation without a service trampoline in between. This path is only the
     * race where the state changed after the notification was built. It does not
     * start an activity from the service; it keeps the request pending for the
     * screen, which redoes the guard again, and rebuilds the notification so the
     * next tap is the activity button.
     */
    @SuppressLint("MissingPermission") // canNotify checks the notification permission
    private fun runProfile(profile: UseProfile, earbuds: Paired) {
        val connection = hub.connection
        val status = connection.status.value
        if (status is LinkStatus.Connected && status.device.address == earbuds.address) {
            val settings = connection.profileStore(earbuds.address)?.load(profile) ?: Profiles.defaults(profile)
            if (!Profiles.needsRestart(settings, connection.state.value, connection.settings.value)) {
                connection.applyProfile(profile, earbuds.address)
                return
            }
        }
        hub.askProfile(earbuds.address, profile)
        if (canNotify(this)) {
            val released = earbuds.brand == Brand.QCY && status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
            val notification = StatusNotification.build(
                this, earbuds,
                if (released) lastState else mergeReading(lastState, connection.state.value), status,
                if (released || connection.settings.value.isEmpty()) lastGroups else connection.settings.value,
                channelReleased = released, lastReadingAt = if (released) lastReadingAt else 0L,
            )
            shown = key(notification)
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    /** Off, cancelling, transparency, and round again, in the order the Home tab shows them; only the modes the model has (issue 66: the Dime Evo has no noise cancelling). */
    private fun nextNoise(earbuds: Paired) {
        val connection = hub.connection
        // The same choices the widget and the tile cycle: the brand's table or the last connected state; null is unknown.
        val offered = WidgetOptions.noiseChoicesOrNull(this, earbuds)?.map { it.mode }?.distinct()
        val order = (offered ?: listOf("off", "anc", "transparency")).map { numberOf(Command.ANC_MODE, it) }
        if (order.size < 2) return
        val status = connection.status.value
        if (status is LinkStatus.Connected && status.device.address == earbuds.address) {
            val now = order.indexOf(connection.state.value.number(Command.ANC_MODE))
            connection.set(Command.ANC_MODE, order[(now + 1) % order.size])
            return
        }
        // Channel let go in the background (QCY): act at once through the widget's short
        // channel, never by opening the app, and show the next mode optimistically.
        val now = order.indexOf(lastState.number(Command.ANC_MODE))
        val next = order[(now + 1) % order.size]
        optimistic(earbuds, lastState.expect(Command.ANC_MODE, next))
        WidgetService.cycleNoise(this, earbuds.address)
    }

    /** Shows [state] on the notification at once; the earbuds' answer replaces it, and a tap that never lands reverts. */
    @SuppressLint("MissingPermission") // canNotify checks the notification permission
    private fun optimistic(earbuds: Paired, state: EarbudState) {
        val before = lastState
        lastState = state
        if (canNotify(this)) {
            val notification = StatusNotification.build(
                this, earbuds, state, hub.connection.status.value, lastGroups,
                channelReleased = true, lastReadingAt = lastReadingAt,
            )
            shown = key(notification)
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
        scope.launch {
            delay(OPTIMISTIC_MS)
            if (device == earbuds && hub.connection.status.value !is LinkStatus.Connected && lastState == state) {
                lastState = before
                shown = null
                if (canNotify(this@StatusService)) {
                    val notification = StatusNotification.build(
                        this@StatusService, earbuds, before, hub.connection.status.value, lastGroups,
                        channelReleased = true, lastReadingAt = lastReadingAt,
                    )
                    shown = key(notification)
                    NotificationManagerCompat.from(this@StatusService).notify(NOTIFICATION_ID, notification)
                }
            }
        }
    }

    /** Turns the switch [key] ([ToggleKeys]) the other way: a shared one by its command, a brand's by its row. */
    private fun flip(key: String, earbuds: Paired) {
        val connection = hub.connection
        val status = connection.status.value
        if (status !is LinkStatus.Connected || status.device.address != earbuds.address) {
            // Same short channel as a widget tap, with the switch shown flipped at once.
            val command = ToggleKeys.commandOf(key)
            val on = command?.let { lastState.switch(it) }
            if (command != null && on != null) optimistic(earbuds, lastState.expect(command, if (on) 0 else 1))
            WidgetService.flipToggle(this, earbuds.address, key)
            return
        }
        val state = connection.state.value
        val command = ToggleKeys.commandOf(key)
        if (command != null) {
            val on = state.switch(command) ?: return
            // The official app offers game mode on some models only with LDAC off; nor does PairFree. Off always works.
            if (!on && state.blockedByLdac(command, modelOf(earbuds, state))) return
            connection.set(command, if (on) 0 else 1)
            return
        }
        val row = connection.settings.value.flatMap { it.settings }.firstOrNull { it.key == key } as? Setting.Toggle ?: return
        if (row.enabled) connection.changeSetting(SettingChange.Toggle(key, !row.on))
    }

    private fun stop() {
        watching?.cancel()
        watching = null
        rereadJob?.cancel()
        rereadJob = null
        device?.address?.let { address ->
            hub.prefs.edit {
                remove(KEY_RELEASED_AT + address)
                remove(KEY_AUDIO_SEEN + address)
                remove(KEY_REREAD_AT + address)
            }
        }
        releasedAtMs = 0L
        nextRereadAtMs = 0L
        device = null
        channelReleased = false
        audioSeenConnected = false
        shown = null
        lastState = EarbudState()
        lastGroups = emptyList()
        lastReadingAt = 0L
        if (listening) {
            listening = false
            unregisterReceiver(links)
        }
        hub.prefs.edit { remove(KEY_LAST_ADDRESS) }
        hub.notification(holds = false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Removing the task is not choosing to end the notification: post it
        // again so a maker that stops the service with the task cannot take
        // the configured notification with it.
        device?.address?.let { address ->
            val intent = Intent(this, StatusService::class.java).setAction(ACTION_SHOW).putExtra(EXTRA_ADDRESS, address)
            try {
                ContextCompat.startForegroundService(this, intent)
            } catch (_: IllegalStateException) {
                // The sticky restart and the next open bring it back.
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        if (listening) {
            listening = false
            unregisterReceiver(links)
        }
        hub.notification(holds = false)
        super.onDestroy()
    }

    companion object {
        internal const val CHANNEL = "status"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_SHOW = "io.github.omegadestroyer.pairfree.status.SHOW"
        private const val ACTION_STOP = "io.github.omegadestroyer.pairfree.status.STOP"
        internal const val ACTION_NEXT_NOISE = "io.github.omegadestroyer.pairfree.status.NEXT_NOISE"
        internal const val ACTION_GAME_MODE = "io.github.omegadestroyer.pairfree.status.GAME_MODE"
        internal const val ACTION_DISMISSED = "io.github.omegadestroyer.pairfree.status.DISMISSED"

        /** Long enough for the swipe to finish before the notification comes back. */
        private const val PUT_BACK_MS = 600L
        private const val OPTIMISTIC_MS = 20_000L
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_FROM_DISCONNECT = "fromDisconnect"
        private const val KEY_LAST_ADDRESS = "status_last_address"
        private const val KEY_READING = "status_reading_"
        private const val KEY_RELEASED_AT = "status_released_at_"
        private const val KEY_AUDIO_SEEN = "status_audio_seen_"
        private const val KEY_REREAD_AT = "status_reread_at_"
        /** The Hub's own QCY release note, read as the deadline's anchor after a restart. */
        private const val KEY_QCY_RELEASED = "qcy_control_released_"

        /** A kept reading is re-read once it is this old, while the sound is on this phone. */
        private const val REREAD_MS = 15L * 60 * 1000
        private const val REREAD_RETRY_MS = 2L * 60 * 1000
        private const val REREAD_CONNECT_MS = 45_000L
        private const val REREAD_READ_MS = 20_000L
        private const val READING_KEEP_SECONDS = 7L * 24 * 60 * 60

        /**
         * Earbuds can take a few seconds after connecting before their control channel opens. One
         * retry only: a QCY opening already scans, tries the remembered side and nudges for about
         * a minute, and five of those left the notification on Connecting for over ten minutes.
         */
        private const val MAX_RETRIES = 1
        private const val RETRY_MS = 3_000L

        /** How often the earbuds' sound connection is checked while the channel is not open, and how long after the start it is not. */
        private const val LINK_CHECK_MS = 2_000L
        private const val LINK_GRACE_MS = 10_000L

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.status_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.status_channel_description)
                setShowBadge(false)
            }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        /** True when the user wants PairFree's notification for [device], and Android lets PairFree show it. */
        fun wanted(context: Context, device: Paired): Boolean {
            val settings = StatusSettings(context.hub.prefs)
            // The firmware the earbuds reported names a SOUNDPEATS model better than its Bluetooth name.
            val connection = context.hub.connection
            val connectedTo = (connection.status.value as? LinkStatus.Connected)?.device?.address
            val model = modelOf(device, if (connectedTo == device.address) connection.state.value else EarbudState())
            return settings.choice(device, settings.fastPair(device, model)) == StatusChoice.PAIRFREE && canNotify(context)
        }

        /**
         * Starts the notification for the earbuds at [address] if the user wants it. From the
         * screens it can always start; when the earbuds connect with PairFree closed, Android
         * allows it only once the user has linked PairFree to them ([CompanionLink]).
         */
        fun startIfWanted(context: Context, address: String, fromBackground: Boolean) {
            val hub = context.hub
            if (!hub.hasPermission()) return
            val device = hub.pairedEarbuds().firstOrNull { it.address == address } ?: return
            if (!wanted(context, device)) return
            if (fromBackground && !CompanionLink.isAssociated(context, address)) return
            val intent = Intent(context, StatusService::class.java).setAction(ACTION_SHOW).putExtra(EXTRA_ADDRESS, address)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: IllegalStateException) {
                // Android refused a start from the background; the notification shows next time PairFree is open.
            }
        }

        /** Ends the notification, for the earbuds at [address] only when one is given. */
        fun stop(context: Context, address: String? = null, fromDisconnect: Boolean = false) {
            val intent = Intent(context, StatusService::class.java).setAction(ACTION_STOP)
                .putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_FROM_DISCONNECT, fromDisconnect)
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                // Not running, and not allowed to start from the background: nothing to stop.
            }
        }
    }
}

/**
 * The last reading the status notification shows, kept per earbuds in the app's own
 * preferences: battery by part with charging, the noise mode, game mode, multipoint
 * and LDAC where reported, and the switch rows a notification button can be set to.
 * It is what lets a restarted service, or one started in the background with the QCY
 * channel released, show a useful notification instead of a name and Connected,
 * without opening that channel to ask again.
 */
internal object StatusSnapshot {
    private const val KEEP_SECONDS = 7L * 24 * 60 * 60

    fun encode(state: EarbudState, groups: List<SettingGroup>, atSeconds: Long): String? {
        val fields = mutableListOf("at=$atSeconds")
        fun number(name: String, command: Command) {
            (state.values[command] as? Value.Number)?.let { fields += "$name=${it.value}" }
            (state.values[command] as? Value.Steps)?.value?.let { fields += "$name=$it/${(state.values[command] as Value.Steps).steps}" }
        }
        fun switch(name: String, command: Command) {
            state.switch(command)?.let { fields += "$name=${if (it) 1 else 0}" }
        }
        number("bl", Command.BATTERY_LEFT)
        number("br", Command.BATTERY_RIGHT)
        number("bc", Command.BATTERY_CASE)
        state.batteryCharging[Command.BATTERY_LEFT]?.let { fields += "chl=${if (it) 1 else 0}" }
        state.batteryCharging[Command.BATTERY_RIGHT]?.let { fields += "chr=${if (it) 1 else 0}" }
        state.batteryCharging[Command.BATTERY_CASE]?.let { fields += "chc=${if (it) 1 else 0}" }
        number("anc", Command.ANC_MODE)
        switch("game", Command.GAME_MODE)
        switch("multi", Command.MULTIPOINT)
        switch("ldac", Command.LDAC)
        val toggles = groups.flatMap { it.settings }.filterIsInstance<Setting.Toggle>()
            .filter { it.key.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } }
            .joinToString(",") { "${it.key}:${if (it.on) 1 else 0}:${if (it.enabled) 1 else 0}" }
        if (toggles.isNotEmpty()) fields += "tog=$toggles"
        return fields.takeIf { it.size > 1 }?.joinToString(";")
    }

    fun decode(text: String?, nowSeconds: Long): Triple<EarbudState, List<SettingGroup>, Long>? {
        val fields = text?.split(';')?.mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0) null else part.substring(0, at) to part.substring(at + 1)
        }?.toMap() ?: return null
        val at = fields["at"]?.toLongOrNull() ?: return null
        if (at <= 0 || nowSeconds - at > KEEP_SECONDS) return null
        val values = mutableMapOf<Command, Value>()
        fun number(name: String, command: Command) {
            val raw = fields[name] ?: return
            val steps = raw.split('/')
            if (steps.size == 2) {
                val value = steps[0].toIntOrNull() ?: return
                val total = steps[1].toIntOrNull()?.takeIf { it > 0 } ?: return
                values[command] = Value.Steps(value, total)
            } else {
                raw.toIntOrNull()?.let { values[command] = Value.Number(it) }
            }
        }
        fun switch(name: String, command: Command) {
            fields[name]?.let { if (it == "0" || it == "1") values[command] = Value.Switch(it == "1") }
        }
        number("bl", Command.BATTERY_LEFT)
        number("br", Command.BATTERY_RIGHT)
        number("bc", Command.BATTERY_CASE)
        number("anc", Command.ANC_MODE)
        switch("game", Command.GAME_MODE)
        switch("multi", Command.MULTIPOINT)
        switch("ldac", Command.LDAC)
        if (values.isEmpty()) return null
        val charging = mutableMapOf<Command, Boolean>()
        fields["chl"]?.let { charging[Command.BATTERY_LEFT] = it == "1" }
        fields["chr"]?.let { charging[Command.BATTERY_RIGHT] = it == "1" }
        fields["chc"]?.let { charging[Command.BATTERY_CASE] = it == "1" }
        val toggles = fields["tog"]?.split(',')?.mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 3 || parts[0].isEmpty()) null
            else Setting.Toggle(parts[0], on = parts[1] == "1", enabled = parts[2] == "1")
        }.orEmpty()
        val groups = if (toggles.isEmpty()) emptyList() else listOf(SettingGroup("status_snapshot", SettingTab.DEVICE, toggles))
        return Triple(
            EarbudState(
                values = values, batteryCharging = charging,
                seededBattery = values.keys.filter {
                    it == Command.BATTERY_LEFT || it == Command.BATTERY_RIGHT || it == Command.BATTERY_CASE
                }.toSet(),
            ),
            groups, at,
        )
    }

    /** True when two encoded readings show the same thing, whatever their times. */
    fun sameReading(a: String, b: String): Boolean =
        a.substringAfter(';', "") == b.substringAfter(';', "")
}

/**
 * When a QCY status notification stays without its control channel. The channel is let go
 * behind the screens so the earbuds advertise again and the other device can take the
 * control, but the notification the user configured is about the earbuds being connected
 * for sound, so it stays with the last reading until they disconnect. It never opens the
 * QCY channel on its own in the background.
 */
internal object QcyNotificationPolicy {
    /**
     * How long a released or unconfirmed notification may stay without proof
     * the earbuds are still here. Sound confirmed on this phone keeps it
     * without a deadline, and so does known multipoint with the channel let
     * go and sound never seen here: the sound may be on the other device,
     * which is the state the released notification exists for. Everything
     * else, an unknown sound answer included, ends at the deadline instead
     * of staying for ever when a disconnect broadcast was missed.
     */
    const val UNCONFIRMED_TIMEOUT_MS = 30L * 60 * 1000

    private fun withinDeadline(
        channelReleased: Boolean, audioSeenConnected: Boolean,
        multipointOn: Boolean?, unconfirmedAgeMs: Long,
    ): Boolean = unconfirmedAgeMs < UNCONFIRMED_TIMEOUT_MS

    fun keepAfterChannelLoss(
        brand: Brand, screensVisible: Boolean, audioConnected: Boolean?, withinGrace: Boolean,
        channelReleased: Boolean = false, audioSeenConnected: Boolean = false,
        multipointOn: Boolean? = null, unconfirmedAgeMs: Long = 0,
    ): Boolean = brand == Brand.QCY && !screensVisible &&
        (audioConnected == true || withinGrace ||
            ((audioConnected == null || (channelReleased && !audioSeenConnected)) &&
                withinDeadline(channelReleased, audioSeenConnected, multipointOn, unconfirmedAgeMs)))

    fun keepAfterFailure(
        brand: Brand, audioConnected: Boolean?, withinGrace: Boolean,
        channelReleased: Boolean = false, audioSeenConnected: Boolean = false,
        multipointOn: Boolean? = null, unconfirmedAgeMs: Long = 0,
    ): Boolean = brand == Brand.QCY &&
        (audioConnected == true || withinGrace ||
            ((audioConnected == null || (channelReleased && !audioSeenConnected)) &&
                withinDeadline(channelReleased, audioSeenConnected, multipointOn, unconfirmedAgeMs)))

    /**
     * The periodic sound check. With multipoint the sound can be on the other
     * device, so this phone reporting no sound after PairFree let the channel
     * go on purpose is not the earbuds leaving, unless sound was here and went.
     * An unknown answer keeps it only until the deadline.
     */
    fun keepAfterLinkCheck(
        brand: Brand, audioConnected: Boolean?, channelReleased: Boolean, audioSeenConnected: Boolean,
        multipointOn: Boolean? = null, unconfirmedAgeMs: Long = 0,
    ): Boolean = audioConnected == true ||
        (audioConnected == null && unconfirmedAgeMs < UNCONFIRMED_TIMEOUT_MS) ||
        (brand == Brand.QCY && channelReleased && !audioSeenConnected &&
            withinDeadline(channelReleased, audioSeenConnected, multipointOn, unconfirmedAgeMs))

    fun openChannelOnShow(brand: Brand, screensVisible: Boolean): Boolean =
        brand != Brand.QCY || screensVisible

    /**
     * The periodic re-read is due: QCY, channel let go, sound on this phone
     * (never the other device's), screens hidden, the kept reading at least
     * fifteen minutes old (or never taken) and the persisted next attempt
     * reached, so restarts keep the schedule instead of restarting it.
     */
    fun rereadDue(
        brand: Brand, audioConnected: Boolean?, channelReleased: Boolean, screensVisible: Boolean,
        lastReadingAtSeconds: Long, nowMs: Long, nextAttemptAtMs: Long,
    ): Boolean = brand == Brand.QCY && audioConnected == true && channelReleased && !screensVisible &&
        nowMs >= nextAttemptAtMs &&
        (lastReadingAtSeconds <= 0 || nowMs - lastReadingAtSeconds * 1000 >= REREAD_AGE_MS)

    const val REREAD_AGE_MS = 15L * 60 * 1000
}

/** Starts the status notification when supported earbuds connect, and ends it when they disconnect. */
class ConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        // The home screen widget shows the buttons of whichever earbuds are connected.
        io.github.omegadestroyer.pairfree.widget.PairFreeWidget.requestRefresh(context)
        io.github.omegadestroyer.pairfree.widget.PairFreeWidget.refreshSoon(context)
        if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) io.github.omegadestroyer.pairfree.widget.WidgetService.syncIfWanted(context, device.address)
        if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) io.github.omegadestroyer.pairfree.automation.Automation.onEarbudsConnected(context, device.address)
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> StatusService.startIfWanted(context, device.address, fromBackground = true)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> StatusService.stop(context, device.address, fromDisconnect = true)
        }
    }
}

/** The clean notification's text rules, kept pure so the no-duplication shape is tested. */
internal object StatusNotificationText {
    /** Active modes only, in one line: off states are the absence of a mention, not more text. */
    fun modes(
        noise: String?, gameOn: Boolean, multipointOn: Boolean, ldacOn: Boolean,
        gameLabel: String, multipointLabel: String, ldacLabel: String, age: String?,
    ): String = listOfNotNull(
        noise,
        gameLabel.takeIf { gameOn },
        multipointLabel.takeIf { multipointOn },
        ldacLabel.takeIf { ldacOn },
        age,
    ).joinToString("  ·  ")

    /** The kept reading's age is shown only once it is old enough to matter. */
    fun showAge(channelReleased: Boolean, ageMinutes: Long): Boolean = channelReleased && ageMinutes >= 15
}

/** The status notification's look: the earbuds' name, their battery and noise mode, and the buttons they have. */
internal object StatusNotification {
    /**
     * The notification for [device] in [state]: the earbuds' name, one battery line, one
     * modes line and the configured buttons once, as system actions. The custom layout
     * carries no buttons of its own and there is no subtext, so Samsung surfaces do not
     * repeat the reading in the header, the body, chips and actions. Tapping elsewhere
     * opens PairFree.
     */
    /** Everything a notification shows, worked out without building it, so an unchanged one is not built again. */
    private data class Shows(
        val title: String,
        val line: String,
        val details: String,
        val noise: String?,
        val game: String?,
        val gameBlocked: Boolean,
        val look: LookSpec,
        val first: String,
        val second: String,
        /** Whether each button is a profile that must open the app instead of applying from the service. */
        val firstOpensProfile: Boolean,
        val secondOpensProfile: Boolean,
        /** Whether each button opens PairFree because the QCY channel was let go. */
        val firstOpensApp: Boolean,
        val secondOpensApp: Boolean,
        val address: String?,
        val channelReleased: Boolean,
        val lastReadingAt: Long,
        /** The drawing of the connected format, and whether the new interface draws it. */
        val format: DeviceFormat = DeviceFormat.NEUTRAL,
        val newInterface: Boolean = false,
        /** The learned forecast line of the expanded notification, when history allows one. */
        val forecast: String? = null,
    ) {
        // The button kind and the address are part of what shows: a state change
        // that turns a direct profile apply into a restart, or another pair of
        // earbuds with the same name, must rebuild the PendingIntents too.
        val key: String get() = listOf(
            title, line, details, noise, game, gameBlocked, look.id, first, second,
            firstOpensProfile, secondOpensProfile, firstOpensApp, secondOpensApp, address, channelReleased, lastReadingAt,
            format, newInterface, forecast,
        ).joinToString("|")
    }

    /** What a notification for [device] in [state] would show, as the key [StatusService] compares. */
    fun showsKey(
        context: Context, device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
        lastReadingAt: Long = 0L,
    ): String = with(context) { shows(device, state, status, groups, channelReleased, lastReadingAt).key }

    private fun Context.shows(
        device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
        lastReadingAt: Long = 0L,
    ): Shows {
        val title = device?.shownName ?: getString(R.string.app_name)
        // A released QCY channel still shows the last reading of earbuds connected for
        // sound. The buttons that need the channel open PairFree instead, through
        // opensProfile below and the service refusing a write with no channel open.
        val connected = status is LinkStatus.Connected || channelReleased
        val line = when {
            channelReleased -> batteryLine(device, state) ?: getString(R.string.status_connected)
            status is LinkStatus.Connected -> batteryLine(device, state) ?: getString(R.string.status_connected)
            status is LinkStatus.Reconnecting -> getString(R.string.status_reconnecting)
            else -> getString(R.string.status_connecting)
        }
        // What the two buttons do for these earbuds (issue 72): the noise modes, a switch the earbuds offer, or nothing.
        val settings = StatusSettings(hub.prefs)
        val first = device?.let { settings.button(it.address, 1) } ?: StatusSettings.NOISE
        val second = device?.let { settings.button(it.address, 2) } ?: ToggleKeys.keyOf(Command.GAME_MODE)
        val switches = if (connected) ToggleKeys.offered(state, groups) { true }.toMap() else emptyMap()
        fun switchLabel(key: String): String? = switches[key]?.let { WidgetLabels.toggle(this, key) }
        fun profileLabel(action: String): String? = StatusSettings.profileOf(action)?.let { profile ->
            getString(when (profile) {
                UseProfile.GAME -> R.string.profile_game
                UseProfile.MUSIC -> R.string.profile_music
                UseProfile.STREET -> R.string.profile_street
            })
        }
        val noiseName = noiseName(state)?.takeIf { state.supports(Command.ANC_MODE) }
        val noise = when (first) {
            StatusSettings.NOISE -> if (state.supports(Command.ANC_MODE)) getString(R.string.status_button_noise) else null
            StatusSettings.NONE -> null
            else -> profileLabel(first) ?: switchLabel(first)
        }
        // The second button is game mode by default, as it was: some models offer game mode only with LDAC off (ldac_excludes); turning it off stays possible.
        val game = when (second) {
            StatusSettings.NOISE -> if (state.supports(Command.ANC_MODE)) getString(R.string.status_button_noise) else null
            StatusSettings.NONE -> null
            else -> profileLabel(second) ?: if (second == ToggleKeys.keyOf(Command.GAME_MODE)) if (connected && (state.supports(Command.GAME_MODE) || channelReleased || switches.keys.any { it.contains("game", ignoreCase = true) })) getString(R.string.game_mode) else null else switchLabel(second)
        }
        val gameBlocked = second == ToggleKeys.keyOf(Command.GAME_MODE) && state.switch(Command.GAME_MODE) == false && connected && device != null && state.blockedByLdac(Command.GAME_MODE, modelOf(device, state))
        // A profile button opens the app when applying it would restart the
        // earbuds, and when no channel is open to these earbuds at all. Only a
        // profile that applies with no restart goes through the service.
        fun opensProfile(action: String): Boolean {
            val profile = StatusSettings.profileOf(action) ?: return false
            val earbuds = device ?: return false
            val channelOpen = status is LinkStatus.Connected && status.device.address == earbuds.address
            if (!channelOpen) return true
            val profileSettings = hub.connection.profileStore(earbuds.address)?.load(profile)
                ?: Profiles.defaults(profile)
            return Profiles.needsRestart(profileSettings, state, groups)
        }
        // One modes line, active modes only: the buttons below are named for what
        // they change, without repeating the state this line already shows. The
        // age joins only once the kept reading is old enough to matter.
        val ageMinutes = if (channelReleased && lastReadingAt > 0) ((System.currentTimeMillis() / 1000 - lastReadingAt) / 60).coerceAtLeast(0) else 0
        val details = StatusNotificationText.modes(
            noise = noiseName,
            gameOn = connected && state.switch(Command.GAME_MODE) == true,
            multipointOn = connected && state.switch(Command.MULTIPOINT) == true,
            ldacOn = connected && state.switch(Command.LDAC) == true,
            gameLabel = getString(R.string.status_game_is_on),
            multipointLabel = getString(R.string.status_toggle_on, getString(R.string.profile_multipoint)),
            ldacLabel = getString(R.string.status_toggle_on, getString(R.string.ldac)),
            age = if (StatusNotificationText.showAge(channelReleased, ageMinutes)) lastReadingLine(lastReadingAt) else null,
        )
        val format = deviceFormat(device?.let { modelOf(it, state)?.form }, device?.name ?: "")
        val newInterface = InterfaceChoices.chosen(this) == InterfaceChoice.NEW
        // The learned forecast of the part that runs out first, from this
        // phone's own readings; null while the history is still learning.
        val forecast = if (newInterface && device != null && connected) {
            val now = System.currentTimeMillis() / 1000
            val today = java.time.LocalDate.now()
            val history = hub.connection.batteryHistory(device.address)
            // The buds only, never the case (its pace is days, told on the
            // battery screen), and charge and drain apart: a charging bud
            // forecasts time to full, a draining one time to empty, and the
            // line names which. The soonest of the two buds wins.
            val soonest = history?.let { store ->
                val samples = store.samples(now)
                listOf(
                    BatteryPart.LEFT to Command.BATTERY_LEFT,
                    BatteryPart.RIGHT to Command.BATTERY_RIGHT,
                ).mapNotNull { (part, command) ->
                    val f = BatteryEstimates.forecast(
                        samples, part, now, store.monthlySummaries(),
                        BatteryMonths.key(today.year, today.monthValue),
                    )
                    val charging = state.battery(command)?.charging == true
                    (if (charging) f.minutesToFull else f.minutesToEmpty)?.let { it to charging }
                }.minByOrNull { it.first }
            }
            soonest?.let { (minutes, charging) ->
                getString(
                    if (charging) R.string.battery_forecast_full else R.string.notification_forecast,
                    forecastText(minutes),
                )
            }
        } else {
            null
        }
        return Shows(
            title, line, details, noise, game, gameBlocked, Looks.chosen(this), first, second,
            opensProfile(first), opensProfile(second),
            channelReleased && first != StatusSettings.NONE && StatusSettings.profileOf(first) == null,
            channelReleased && second != StatusSettings.NONE && StatusSettings.profileOf(second) == null,
            device?.address, channelReleased, lastReadingAt,
            format, newInterface, forecast,
        )
    }

    /** A learned duration in the battery screen's words. */
    private fun Context.forecastText(minutes: Int): String = when {
        minutes < 60 -> getString(R.string.battery_forecast_minutes, minutes)
        minutes % 60 == 0 -> getString(R.string.battery_forecast_hours, minutes / 60)
        else -> getString(R.string.battery_forecast_hours_minutes, minutes / 60, minutes % 60)
    }

    fun build(
        context: Context, device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
        lastReadingAt: Long = 0L,
    ): Notification = with(context) {
        val shows = shows(device, state, status, groups, channelReleased, lastReadingAt)
        val (title, line, details, noise, game, gameBlocked, look) = shows
        val openApp = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val nextNoise = when {
            shows.firstOpensProfile && device != null -> profileActivity(context, device, StatusSettings.profileOf(shows.first)!!, 1)
            else -> action(context, StatusService.ACTION_NEXT_NOISE)
        }
        val toggleGame = when {
            shows.secondOpensProfile && device != null -> profileActivity(context, device, StatusSettings.profileOf(shows.second)!!, 2)
            else -> action(context, StatusService.ACTION_GAME_MODE)
        }

        fun RemoteViews.fill(bars: Boolean) {
            // The layouts hold no colours. The current interface takes the
            // chosen look's; the new one forces the preview's graphite (or
            // its light form) by the phone's dark mode, OLED black included
            // in what it does not inherit.
            val night = Looks.night(context)
            val palette = look.palette(night)
            val preview = shows.newInterface
            val inkAccent = if (preview) 0xFFFF7A1A.toInt() else palette.accent.resolve(context)
            val inkText = if (preview) (if (night) 0xFFF2F3F5 else 0xFF17191D).toInt() else palette.text.resolve(context)
            val inkSecondary = if (preview) (if (night) 0xFFA7ADB8 else 0xFF5C626D).toInt() else palette.secondaryText.resolve(context)
            val inkRaised = if (preview) (if (night) 0xFF242830 else 0xFFECEEF2).toInt() else palette.raised.resolve(context)
            val inkOutline = if (preview) (if (night) 0xFF31363F else 0xFFDDE0E6).toInt() else palette.outline.resolve(context)
            setTextColor(R.id.status_header, inkAccent)
            setTextColor(R.id.status_title, inkText)
            setTextColor(R.id.status_battery, inkSecondary)
            setTextColor(R.id.status_battery_left, inkText)
            setTextColor(R.id.status_battery_case, inkText)
            setTextColor(R.id.status_battery_right, inkText)
            setTextColor(R.id.status_modes, if (shows.newInterface) inkSecondary else palette.destructive.resolve(context))
            setTextViewText(R.id.status_title, title)
            setTextViewText(R.id.status_battery, line)
            if (shows.newInterface) {
                // The preview surface: graphite at night, its light form by day.
                val dark = night
                setInt(
                    R.id.status_root, "setBackgroundResource",
                    if (dark) R.drawable.status_notification_bg_new else R.drawable.status_notification_bg_new_light,
                )
                val cell = if (dark) R.drawable.status_notification_cell_new else R.drawable.status_notification_cell_new_light
                for (id in listOf(R.id.status_drawing, R.id.status_row_left, R.id.status_row_case, R.id.status_row_right)) {
                    setInt(id, "setBackgroundResource", cell)
                }
                setImageViewBitmap(
                    R.id.status_drawing,
                    deviceFormatBitmap(
                        shows.format, 172, 144,
                        inkRaised, inkOutline,
                        inkAccent,
                    ),
                )
                // The pill carries the active modes, the preview's profile line.
                setTextViewText(R.id.status_pill, details)
                setTextColor(R.id.status_pill, inkAccent)
                setViewVisibility(R.id.status_pill, if (details.isEmpty()) View.GONE else View.VISIBLE)
                setTextViewText(R.id.status_forecast, shows.forecast ?: "")
                setTextColor(R.id.status_forecast, inkSecondary)
                setViewVisibility(R.id.status_forecast, if (shows.forecast == null) View.GONE else View.VISIBLE)
            }
            fun part(row: Int, label: Int, bar: Int, command: Command, text: Int, value: Int = 0, name: Int = 0, nameText: Int = 0) {
                val level = state.battery(command)
                val percent = level?.takeIf { it.isPercent }?.level
                setViewVisibility(row, if (percent == null) View.GONE else View.VISIBLE)
                if (percent != null) {
                    setTextViewText(label, getString(text, "$percent%"))
                    if (value != 0) {
                        setTextViewText(value, "$percent%")
                        setTextColor(value, inkText)
                    }
                    if (name != 0) {
                        setTextViewText(name, getString(nameText))
                        setTextColor(name, inkSecondary)
                    }
                    setProgressBar(bar, 100, percent.coerceIn(0, 100), false)
                }
            }
            // The compact layout has no bars: the collapsed shade cut the earbuds name with them.
            if (bars) {
                if (shows.newInterface) {
                    part(R.id.status_row_left, R.id.status_value_left, R.id.status_bar_left, Command.BATTERY_LEFT, R.string.status_battery_left, R.id.status_value_left, R.id.status_label_left, R.string.left)
                    part(R.id.status_row_case, R.id.status_value_case, R.id.status_bar_case, Command.BATTERY_CASE, R.string.status_battery_case, R.id.status_value_case, R.id.status_label_case, R.string.case_label)
                    part(R.id.status_row_right, R.id.status_value_right, R.id.status_bar_right, Command.BATTERY_RIGHT, R.string.status_battery_right, R.id.status_value_right, R.id.status_label_right, R.string.right)
                } else {
                    part(R.id.status_row_left, R.id.status_battery_left, R.id.status_bar_left, Command.BATTERY_LEFT, R.string.status_battery_left)
                    part(R.id.status_row_case, R.id.status_battery_case, R.id.status_bar_case, Command.BATTERY_CASE, R.string.status_battery_case)
                    part(R.id.status_row_right, R.id.status_battery_right, R.id.status_bar_right, Command.BATTERY_RIGHT, R.string.status_battery_right)
                }
            }
        }
        val small = RemoteViews(
            packageName,
            if (shows.newInterface) R.layout.status_notification_new else R.layout.status_notification,
        ).apply { fill(bars = false) }
        val big = RemoteViews(
            packageName,
            if (shows.newInterface) R.layout.status_notification_big_new else R.layout.status_notification_big,
        ).apply {
            fill(bars = true)
            setTextViewText(R.id.status_modes, details)
            // In the new interface the modes already ride the pill.
            setViewVisibility(R.id.status_modes, if (details.isEmpty() || shows.newInterface) View.GONE else View.VISIBLE)
        }

        val open = openApp
        NotificationCompat.Builder(context, StatusService.CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            // The look's accent on the icon. The rest stays in the system's own notification styles, which every look sits on.
            .setColor(if (shows.newInterface) 0xFFFF7A1A.toInt() else look.palette(Looks.night(context)).accent.resolve(context))
            // The plain title and text stay for screen readers and compact lock
            // surfaces that do not draw the custom view: battery and modes once,
            // in one line. No subtext, which Samsung repeated in the header.
            .setContentTitle(title)
            .setContentText(listOf(line, details).filter { it.isNotEmpty() }.joinToString("  ·  "))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setContentIntent(open)
            .setDeleteIntent(action(context, StatusService.ACTION_DISMISSED))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addExtras(Bundle().apply { putString(SHOWS, shows.key) })
            .apply {
                // The configured buttons once, as system actions. A game mode
                // blocked by LDAC opens PairFree, where LDAC is, instead of
                // pretending the tap would turn it on.
                if (noise != null) addAction(0, noise, nextNoise)
                if (game != null) addAction(0, game, toggleGame)
            }
            .build()
    }

    /** The extra that holds everything the notification shows, for [StatusService] to compare. */
    const val SHOWS = "io.github.omegadestroyer.pairfree.status.SHOWS"

    private fun action(context: Context, action: String): PendingIntent =
        PendingIntent.getService(context, action.hashCode(), Intent(context, StatusService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    /**
     * The activity button for a profile that needs the app open: its own action,
     * distinct from an ordinary open, with the profile and the earbuds in extras
     * and a request code of its own per earbuds, button and profile. Extras are
     * not part of a PendingIntent's identity, so the action and request code are
     * what keep this tap from colliding with the open and battery intents.
     */
    private fun profileActivity(context: Context, device: Paired, profile: UseProfile, button: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Hub.ACTION_PENDING_PROFILE)
            .putExtra(Hub.EXTRA_PENDING_PROFILE, profile.name)
            .putExtra(Hub.EXTRA_PROFILE_ADDRESS, device.address)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val requestCode = "profile:${device.address}:$button:${profile.name}".hashCode()
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** How old the kept reading is, in the battery screen's words. */
    private fun Context.lastReadingLine(atSeconds: Long): String {
        val ageMinutes = ((System.currentTimeMillis() / 1000 - atSeconds) / 60).coerceAtLeast(0)
        return when {
            ageMinutes < 60 -> getString(R.string.battery_last_reading_minutes, ageMinutes.toInt())
            ageMinutes < 24 * 60 -> getString(R.string.battery_last_reading_hours, (ageMinutes / 60).toInt())
            else -> getString(
                R.string.battery_last_reading_today,
                android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(atSeconds * 1000)),
            )
        }
    }

    /**
     * The battery by part, as the product has them (BatteryParts): earbuds left, case
     * and right, headphones and speakers their one battery alone, with no case or sides
     * invented. Percent, or steps such as 3/5.
     */
    private fun Context.batteryLine(device: Paired?, state: EarbudState): String? {
        fun text(level: BatteryLevel?): String? {
            val l = level?.level ?: return null
            val base = if (level.isPercent) "$l%" else "$l/${level.levels}"
            return if (level.charging == true) "$base ${getString(R.string.battery_charging)}" else base
        }
        val reported = buildSet {
            if (state.supports(Command.BATTERY_LEFT)) add(BatteryPart.LEFT)
            if (state.supports(Command.BATTERY_RIGHT)) add(BatteryPart.RIGHT)
            if (state.supports(Command.BATTERY_CASE)) add(BatteryPart.CASE)
        }
        val parts = BatteryParts.shown(device?.let { modelOf(it, state)?.form }, reported)
        val left = text(state.battery(Command.BATTERY_LEFT)).takeIf { BatteryPart.LEFT in parts }
        val case = text(state.battery(Command.BATTERY_CASE)).takeIf { BatteryPart.CASE in parts }
        val right = text(state.battery(Command.BATTERY_RIGHT)).takeIf { BatteryPart.RIGHT in parts }
        if (right == null && case == null) return left?.let { getString(R.string.status_battery_one, it) }
        return listOfNotNull(
            left?.let { getString(R.string.status_battery_left, it) },
            case?.let { getString(R.string.status_battery_case, it) },
            right?.let { getString(R.string.status_battery_right, it) },
        ).joinToString("  ").ifEmpty { null }
    }

    private fun Context.noiseName(state: EarbudState): String? = when (state.number(Command.ANC_MODE)) {
        numberOf(Command.ANC_MODE, "off") -> getString(R.string.anc_off)
        numberOf(Command.ANC_MODE, "anc") -> getString(R.string.anc_cancelling)
        numberOf(Command.ANC_MODE, "transparency") -> getString(R.string.anc_transparency)
        else -> null
    }
}
