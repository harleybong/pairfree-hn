package io.github.omegadestroyer.pairfree.status

import io.github.omegadestroyer.pairfree.Languages
import io.github.omegadestroyer.pairfree.look.LookSpec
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
import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.hub
import io.github.omegadestroyer.pairfree.protocol.BatteryLevel
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.widget.WidgetOptions
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.widget.ToggleKeys
import io.github.omegadestroyer.pairfree.widget.WidgetLabels
import io.github.omegadestroyer.pairfree.ui.numberOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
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

    /** When the notification started, so earbuds that are still connecting get a moment. */
    private var since = 0L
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
        val firstState = when {
            onIt -> hub.connection.state.value
            released && device?.address == target?.address -> lastState
            else -> EarbudState()
        }
        val firstGroups = when {
            onIt -> hub.connection.settings.value
            released && device?.address == target?.address -> lastGroups
            else -> emptyList()
        }
        val first = StatusNotification.build(this, target, firstState, if (onIt) status else LinkStatus.Idle, firstGroups, channelReleased = released)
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
            lastState = EarbudState()
            lastGroups = emptyList()
            channelReleased = false
            audioSeenConnected = false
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
            if (audio == true) audioSeenConnected = true
            if (hub.qcyReleaseWasIntentional(current.address)) channelReleased = true
            if (!QcyNotificationPolicy.keepAfterLinkCheck(current.brand, audio, channelReleased, audioSeenConnected)) return stop()
        }
    }

    /** What a notification shows, its buttons included, to post it again only when that changes. */
    private fun key(notification: Notification): String? = notification.extras.getString(StatusNotification.SHOWS)

    /** Follows the connection: updates the notification, opens the channel again a few times while the earbuds finish connecting, and ends when it is gone. */
    @SuppressLint("MissingPermission") // the permission was there when the notification started
    private suspend fun watch() {
        val hub = hub
        var retries = 0
        combine(hub.connection.status, hub.connection.state, hub.connection.settings) { s, st, groups -> Triple(s, st, groups) }.collect { (status, state, groups) ->
            val current = device ?: return@collect
            when (status) {
                is LinkStatus.Idle -> {
                    // The QCY channel being let go behind the screens is not the earbuds
                    // going away: the notification stays with the last reading while they
                    // are connected for sound, and watchLink ends it when they are not.
                    // An Idle on the screens is the user switching earbuds, and ends it.
                    if (hub.qcyReleaseWasIntentional(current.address)) channelReleased = true
                    val audio = hub.audio.connected(current.address)
                    if (audio == true) audioSeenConnected = true
                    if (!QcyNotificationPolicy.keepAfterChannelLoss(current.brand, hub.screensAreVisible, audio, SystemClock.elapsedRealtime() - since < LINK_GRACE_MS, channelReleased, audioSeenConnected)) {
                        return@collect stop()
                    }
                }
                is LinkStatus.Connected -> {
                    retries = 0
                    channelReleased = false
                    if (status.device.address != current.address) {
                        // The screens switched earbuds: follow them if the user wants this notification for them.
                        if (wanted(this, status.device)) {
                            device = status.device
                            lastState = EarbudState()
                            lastGroups = emptyList()
                            audioSeenConnected = false
                        } else return@collect stop()
                    }
                    if (device?.address == status.device.address) {
                        lastState = state
                        lastGroups = groups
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
                    } else if (!QcyNotificationPolicy.keepAfterFailure(current.brand, hub.audio.connected(current.address), SystemClock.elapsedRealtime() - since < LINK_GRACE_MS, channelReleased || hub.qcyReleaseWasIntentional(current.address), audioSeenConnected)) {
                        return@collect stop()
                    }
                }
                else -> Unit
            }
            // Building the notification (two RemoteViews and its PendingIntents) only pays when what it
            // shows changes: state and settings arrive in bursts that often leave it as it was.
            val released = device?.brand == Brand.QCY && status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
            val shownState = if (released) lastState else state
            val shownGroups = if (released) lastGroups else groups
            val key = StatusNotification.showsKey(this, device, shownState, status, shownGroups, channelReleased = released)
            if (key != shown) {
                shown = key
                if (canNotify(this)) {
                    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, StatusNotification.build(this, device, shownState, status, shownGroups, channelReleased = released))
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
                if (released) lastState else hub.connection.state.value, status,
                if (released) lastGroups else hub.connection.settings.value,
                channelReleased = released,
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
                connection.applyProfile(profile)
                return
            }
        }
        hub.askProfile(earbuds.address, profile)
        if (canNotify(this)) {
            val released = earbuds.brand == Brand.QCY && status !is LinkStatus.Connected && status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
            val notification = StatusNotification.build(
                this, earbuds,
                if (released) lastState else connection.state.value, status,
                if (released) lastGroups else connection.settings.value,
                channelReleased = released,
            )
            shown = key(notification)
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    /** Off, cancelling, transparency, and round again, in the order the Home tab shows them; only the modes the model has (issue 66: the Dime Evo has no noise cancelling). */
    private fun nextNoise(earbuds: Paired) {
        val connection = hub.connection
        if (connection.status.value !is LinkStatus.Connected) return
        // The same choices the widget and the tile cycle: the brand's table or the last connected state; null is unknown.
        val offered = WidgetOptions.noiseChoicesOrNull(this, earbuds)?.map { it.mode }?.distinct()
        val order = (offered ?: listOf("off", "anc", "transparency")).map { numberOf(Command.ANC_MODE, it) }
        if (order.size < 2) return
        val now = order.indexOf(connection.state.value.number(Command.ANC_MODE))
        connection.set(Command.ANC_MODE, order[(now + 1) % order.size])
    }

    /** Turns the switch [key] ([ToggleKeys]) the other way: a shared one by its command, a brand's by its row. */
    private fun flip(key: String, earbuds: Paired) {
        val connection = hub.connection
        if (connection.status.value !is LinkStatus.Connected) return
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
        device = null
        channelReleased = false
        audioSeenConnected = false
        shown = null
        lastState = EarbudState()
        lastGroups = emptyList()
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
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_FROM_DISCONNECT = "fromDisconnect"
        private const val KEY_LAST_ADDRESS = "status_last_address"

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
 * When a QCY status notification stays without its control channel. The channel is let go
 * behind the screens so the earbuds advertise again and the other device can take the
 * control, but the notification the user configured is about the earbuds being connected
 * for sound, so it stays with the last reading until they disconnect. It never opens the
 * QCY channel on its own in the background.
 */
internal object QcyNotificationPolicy {
    fun keepAfterChannelLoss(
        brand: Brand, screensVisible: Boolean, audioConnected: Boolean?, withinGrace: Boolean,
        channelReleased: Boolean = false, audioSeenConnected: Boolean = false,
    ): Boolean = brand == Brand.QCY && !screensVisible &&
        (audioConnected != false || withinGrace || (channelReleased && !audioSeenConnected))

    fun keepAfterFailure(
        brand: Brand, audioConnected: Boolean?, withinGrace: Boolean,
        channelReleased: Boolean = false, audioSeenConnected: Boolean = false,
    ): Boolean = brand == Brand.QCY &&
        (audioConnected != false || withinGrace || (channelReleased && !audioSeenConnected))

    /**
     * The periodic sound check. With multipoint the sound can be on the other
     * device, so this phone reporting no sound after PairFree let the channel
     * go on purpose is not the earbuds leaving, unless sound was here and went.
     */
    fun keepAfterLinkCheck(
        brand: Brand, audioConnected: Boolean?, channelReleased: Boolean, audioSeenConnected: Boolean,
    ): Boolean = audioConnected != false || (brand == Brand.QCY && channelReleased && !audioSeenConnected)

    fun openChannelOnShow(brand: Brand, screensVisible: Boolean): Boolean =
        brand != Brand.QCY || screensVisible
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

/** The status notification's look: the earbuds' name, their battery and noise mode, and the buttons they have. */
internal object StatusNotification {
    /**
     * The notification for [device] in [state]. Its own layout puts the noise mode on a real
     * button even while the notification is collapsed, where Android hides action buttons:
     * tapping it steps to the next mode. Expanded, game mode has a button too. Tapping
     * elsewhere opens PairFree.
     */
    /** Everything a notification shows, worked out without building it, so an unchanged one is not built again. */
    private data class Shows(
        val title: String,
        val line: String,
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
    ) {
        // The button kind and the address are part of what shows: a state change
        // that turns a direct profile apply into a restart, or another pair of
        // earbuds with the same name, must rebuild the PendingIntents too.
        val key: String get() = listOf(
            title, line, noise, game, gameBlocked, look.id, first, second,
            firstOpensProfile, secondOpensProfile, firstOpensApp, secondOpensApp, address, channelReleased,
        ).joinToString("|")
    }

    /** What a notification for [device] in [state] would show, as the key [StatusService] compares. */
    fun showsKey(
        context: Context, device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
    ): String = with(context) { shows(device, state, status, groups, channelReleased).key }

    private fun Context.shows(
        device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
    ): Shows {
        val title = device?.shownName ?: getString(R.string.app_name)
        // A released QCY channel still shows the last reading of earbuds connected for
        // sound. The buttons that need the channel open PairFree instead, through
        // opensProfile below and the service refusing a write with no channel open.
        val connected = status is LinkStatus.Connected || channelReleased
        val line = when {
            channelReleased -> batteryLine(state) ?: getString(R.string.status_connected)
            status is LinkStatus.Connected -> batteryLine(state) ?: getString(R.string.status_connected)
            status is LinkStatus.Reconnecting -> getString(R.string.status_reconnecting)
            else -> getString(R.string.status_connecting)
        }
        // What the two buttons do for these earbuds (issue 72): the noise modes, a switch the earbuds offer, or nothing.
        val settings = StatusSettings(hub.prefs)
        val first = device?.let { settings.button(it.address, 1) } ?: StatusSettings.NOISE
        val second = device?.let { settings.button(it.address, 2) } ?: ToggleKeys.keyOf(Command.GAME_MODE)
        val switches = if (connected) ToggleKeys.offered(state, groups) { true }.toMap() else emptyMap()
        fun switchLabel(key: String): String? = switches[key]?.let { on -> getString(if (on) R.string.status_toggle_on else R.string.status_toggle_off, WidgetLabels.toggle(this, key)) }
        fun profileLabel(action: String): String? = StatusSettings.profileOf(action)?.let { profile ->
            getString(when (profile) {
                UseProfile.GAME -> R.string.profile_game
                UseProfile.MUSIC -> R.string.profile_music
                UseProfile.STREET -> R.string.profile_street
            })
        }
        val noiseName = noiseName(state)?.takeIf { connected && state.supports(Command.ANC_MODE) }
        val noise = when (first) {
            StatusSettings.NOISE -> noiseName
            StatusSettings.NONE -> null
            else -> profileLabel(first) ?: switchLabel(first)
        }
        // The second button is game mode by default, as it was: some models offer game mode only with LDAC off (ldac_excludes); turning it off stays possible.
        val game = when (second) {
            StatusSettings.NOISE -> noiseName
            StatusSettings.NONE -> null
            else -> profileLabel(second) ?: if (second == ToggleKeys.keyOf(Command.GAME_MODE)) state.switch(Command.GAME_MODE)?.takeIf { connected }?.let { if (it) getString(R.string.status_game_is_on) else getString(R.string.status_game_is_off) } else switchLabel(second)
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
        return Shows(
            title, line, noise, game, gameBlocked, Looks.chosen(this), first, second,
            opensProfile(first), opensProfile(second),
            channelReleased && first != StatusSettings.NONE && StatusSettings.profileOf(first) == null,
            channelReleased && second != StatusSettings.NONE && StatusSettings.profileOf(second) == null,
            device?.address, channelReleased,
        )
    }

    fun build(
        context: Context, device: Paired?, state: EarbudState, status: LinkStatus,
        groups: List<io.github.omegadestroyer.pairfree.protocol.SettingGroup>,
        channelReleased: Boolean = false,
    ): Notification = with(context) {
        val shows = shows(device, state, status, groups, channelReleased)
        val (title, line, noise, game, gameBlocked, look, first) = shows
        val openApp = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val nextNoise = when {
            shows.firstOpensProfile && device != null -> profileActivity(context, device, StatusSettings.profileOf(first)!!, 1)
            shows.firstOpensApp -> openApp
            else -> action(context, StatusService.ACTION_NEXT_NOISE)
        }
        val toggleGame = when {
            shows.secondOpensProfile && device != null -> profileActivity(context, device, StatusSettings.profileOf(shows.second)!!, 2)
            shows.secondOpensApp -> openApp
            else -> action(context, StatusService.ACTION_GAME_MODE)
        }

        val small = RemoteViews(packageName, R.layout.status_notification).apply {
            setTextViewText(R.id.status_title, title)
            setTextViewText(R.id.status_battery, line)
            noiseButton(this, noise, nextNoise, noise ?: "")
        }
        val big = RemoteViews(packageName, R.layout.status_notification_big).apply {
            setTextViewText(R.id.status_title, title)
            setTextViewText(R.id.status_battery, line)
            noiseButton(this, noise, nextNoise, if (first == StatusSettings.NOISE) getString(R.string.status_noise_button, noise ?: "") else noise ?: "")
            if (game == null) {
                setViewVisibility(R.id.status_game, View.GONE)
            } else if (gameBlocked) {
                // Shown dimmed, with no action of its own: a tap opens PairFree, where LDAC is.
                setViewVisibility(R.id.status_game, View.VISIBLE)
                setTextViewText(R.id.status_game, getString(R.string.status_game_needs_ldac_off))
                setFloat(R.id.status_game, "setAlpha", DIMMED)
            } else {
                setViewVisibility(R.id.status_game, View.VISIBLE)
                setTextViewText(R.id.status_game, game)
                setOnClickPendingIntent(R.id.status_game, toggleGame)
            }
            setViewVisibility(R.id.status_buttons, if (noise == null && game == null) View.GONE else View.VISIBLE)
        }

        val open = openApp
        NotificationCompat.Builder(context, StatusService.CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            // The look's accent on the icon. The rest stays in the system's own notification styles, which every look sits on.
            .setColor(look.palette(Looks.night(context)).accent.resolve(context))
            // The plain title and text stay for screen readers, the lock screen and the status bar's summaries.
            .setContentTitle(title)
            .setContentText(listOfNotNull(line, noise).joinToString("  ·  "))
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
            .build()
    }

    /** The extra that holds everything the notification shows, for [StatusService] to compare. */
    const val SHOWS = "io.github.omegadestroyer.pairfree.status.SHOWS"

    private const val DIMMED = 0.45f

    /** The noise mode as a button that steps to the next mode, or nothing on earbuds without noise control. */
    private fun Context.noiseButton(views: RemoteViews, noise: String?, next: PendingIntent, label: String) {
        if (noise == null) {
            views.setViewVisibility(R.id.status_noise, View.GONE)
            return
        }
        views.setViewVisibility(R.id.status_noise, View.VISIBLE)
        views.setTextViewText(R.id.status_noise, label)
        views.setContentDescription(R.id.status_noise, getString(R.string.status_noise_description, noise))
        views.setOnClickPendingIntent(R.id.status_noise, next)
    }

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

    /** Left, case and right, as the earbuds report them: percent, or steps such as 3/5. One battery shows alone. */
    private fun Context.batteryLine(state: EarbudState): String? {
        fun text(level: BatteryLevel?): String? {
            val l = level?.level ?: return null
            val base = if (level.isPercent) "$l%" else "$l/${level.levels}"
            return if (level.charging == true) "$base ${getString(R.string.battery_charging)}" else base
        }
        val left = text(state.battery(Command.BATTERY_LEFT))
        val case = text(state.battery(Command.BATTERY_CASE))
        val right = text(state.battery(Command.BATTERY_RIGHT))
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
