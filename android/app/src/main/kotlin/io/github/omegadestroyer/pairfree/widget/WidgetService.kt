package io.github.omegadestroyer.pairfree.widget

import io.github.omegadestroyer.pairfree.Languages
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.hub
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.widget.NoiseChoice
import io.github.omegadestroyer.pairfree.protocol.widget.Sub
import io.github.omegadestroyer.pairfree.protocol.widget.ToggleKeys
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.protocol.widget.WidgetCycle
import io.github.omegadestroyer.pairfree.protocol.widget.WidgetSlot
import io.github.omegadestroyer.pairfree.brands.modelOf
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies a tap on the home screen widget (docs/DESIGN.md, Widget). The channel to the earbuds is closed when PairFree is
 * not open, so the service opens it, sets the noise choice or EQ profile, waits for the write and its read-back, and lets the
 * channel go again unless the screens or the status notification hold it. Taps are handled one after another.
 */
class WidgetService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val taps = Channel<Tap>(Channel.UNLIMITED)
    private var worker: Job? = null
    private val queuedSyncs = mutableSetOf<String>()

    private data class Tap(val widgetId: Int, val slot: Int, val address: String, val key: String? = null)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants the notification at once.
        createChannel(this)
        val syncing = intent?.action == ACTION_SYNC
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, syncing), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        val tap = when (intent?.action) {
            ACTION_TAP -> Tap(intent.getIntExtra(EXTRA_WIDGET, -1), intent.getIntExtra(EXTRA_SLOT, -1), intent.getStringExtra(EXTRA_ADDRESS).orEmpty())
            ACTION_SYNC -> Tap(-1, SYNC, intent.getStringExtra(EXTRA_ADDRESS).orEmpty())
            ACTION_CYCLE_NOISE -> Tap(-1, CYCLE_NOISE, intent.getStringExtra(EXTRA_ADDRESS).orEmpty())
            ACTION_FLIP -> Tap(-1, FLIP, intent.getStringExtra(EXTRA_ADDRESS).orEmpty(), intent.getStringExtra(EXTRA_KEY))
            ACTION_SET_NOISE -> Tap(-1, SET_NOISE, intent.getStringExtra(EXTRA_ADDRESS).orEmpty(), intent.getStringExtra(EXTRA_KEY))
            else -> null
        }
        if (tap == null) {
            // A start with nothing to do must not leave the foreground
            // notification behind when no work is running.
            if (worker?.isActive != true) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        // ACL_CONNECTED can repeat while earbuds settle or reconnect. One queued
        // or running sync per earbuds is enough; repeats used to queue behind
        // each other and keep the reading notification up.
        if (tap.slot == SYNC && !queuedSyncs.add(tap.address)) return START_NOT_STICKY
        taps.trySend(tap)
        if (worker?.isActive != true) worker = scope.launch { work() }
        return START_NOT_STICKY
    }

    private suspend fun work() {
        try {
            while (true) {
                // A tap arriving during the idle wait is handled at once, not after it:
                // the wait only holds the channel open for the read-back.
                val tap = taps.tryReceive().getOrNull() ?: withTimeoutOrNull(LET_GO_MS) { taps.receive() } ?: break
                try {
                    // Hard ceiling: no single read or tap may keep the foreground
                    // notification up indefinitely, whatever the channel does.
                    withTimeoutOrNull(APPLY_MS) { apply(tap) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A tap that failed leaves the earbuds as they were.
                } finally {
                    if (tap.slot == SYNC) queuedSyncs.remove(tap.address)
                }
            }
        } finally {
            hub.widget(holds = false)
            worker = null
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    @SuppressLint("MissingPermission") // checked first
    private suspend fun apply(tap: Tap) {
        val hub = hub
        if (!hub.hasPermission()) return
        val device = hub.pairedEarbuds().firstOrNull { it.address == tap.address } ?: return
        if (tap.slot == SYNC) return sync(device)
        if (tap.slot == CYCLE_NOISE) {
            bareNoiseChoices(device)?.let { change(device, WidgetSlot.NoiseCycle(it)) }
            return PairFreeWidget.requestRefresh(this)
        }
        if (tap.slot == SET_NOISE) {
            val choice = bareNoiseChoices(device)?.firstOrNull { it.mode == tap.key }
            if (choice != null) change(device, WidgetSlot.Noise(choice))
            return PairFreeWidget.requestRefresh(this)
        }
        if (tap.slot == FLIP) {
            // A notification button: same short channel as a widget tap, never the app.
            tap.key?.let { change(device, WidgetSlot.Toggle(it)) }
            return PairFreeWidget.requestRefresh(this)
        }
        val slot = WidgetStore.load(hub.prefs, tap.widgetId)?.devices?.get(tap.address)?.let(WidgetStore::padded)?.getOrNull(tap.slot) ?: return
        if (slot == WidgetSlot.Empty) return
        // Use for sound asks Android alone (the same request its Bluetooth settings make); it is for earbuds that are paired but not playing,
        // so it does not wait for the sound link or open a channel.
        if (slot == WidgetSlot.UseForSound) {
            hub.audio.useForSound(tap.address)
            return PairFreeWidget.requestRefresh(this)
        }
        // Optimistic redraw first, then the write; the refresh after it carries
        // the earbuds' answer, and a failure redraws the real state again.
        PairFreeWidget.requestRefresh(this)
        change(device, slot)
        PairFreeWidget.requestRefresh(this)
    }

    /** The bare noise modes the model has, or null when its replies are still unknown or it has fewer than two. */
    private fun bareNoiseChoices(device: Paired): List<NoiseChoice>? =
        WidgetOptions.noiseChoicesOrNull(this, device)?.filter { it.sub == null }?.takeIf { it.size >= 2 }

    /** Opens the channel if needed and applies [slot], the same way a widget button and the tile do. */
    private suspend fun change(device: Paired, slot: WidgetSlot) {
        val connection = hub.connection
        val onIt = (connection.status.value as? LinkStatus.Connected)?.device?.address == device.address
        // Earbuds that are not connected to the phone: nothing to change, and nothing to open a channel to.
        if (!onIt && !connectedForSound(device.address)) return
        hub.widget(holds = true)
        if (!onIt) {
            connection.connect(device)
            withTimeoutOrNull(CONNECT_MS) {
                connection.status.first { it is LinkStatus.Connected && it.device.address == device.address }
            } ?: return
        }
        when (slot) {
            is WidgetSlot.Noise -> setNoise(slot.choice)
            is WidgetSlot.NoiseCycle -> {
                // Which choice is next depends on where the earbuds are now, and they say so a moment after the channel
                // opens: choosing before that finds no choice active and starts the cycle over every time.
                withTimeoutOrNull(STATE_MS) { connection.state.first { it.supports(Command.ANC_MODE) } } ?: return
                awaitSubModes(slot.choices)
                val rows = connection.settings.value.flatMap { it.settings }
                setNoise(WidgetCycle.nextNoise(slot.choices, connection.state.value, rows))
            }
            is WidgetSlot.Eq -> selectEq(device, slot.profileId, null)
            is WidgetSlot.EqCycle -> selectEq(device, null, slot.profileIds)
            is WidgetSlot.Toggle -> flip(slot.key, device)
            WidgetSlot.Empty, WidgetSlot.UseForSound -> Unit
        }
    }

    /**
     * When some choice fixes a sub-mode of the mode the earbuds are in, waits for them to report it (SOUNDPEATS' scene list,
     * or the brand's row), so a choice with a sub-mode is told from a bare mode.
     */
    private suspend fun awaitSubModes(choices: List<NoiseChoice>) {
        val connection = hub.connection
        val mode = connection.state.value.number(Command.ANC_MODE)
        val relevant = choices.filter { it.sub != null && it.modeValue == mode }
        if (relevant.isEmpty()) return
        withTimeoutOrNull(SUB_MS) {
            combine(connection.state, connection.settings) { state, groups -> state to groups }.first { (state, groups) ->
                relevant.any { c ->
                    when (val sub = c.sub) {
                        is Sub.Level -> state.levels(sub.command).isNotEmpty()
                        is Sub.Row -> groups.any { g -> g.settings.any { it.key == sub.key } }
                        is Sub.Step -> groups.any { g -> g.settings.any { it.key == sub.key } }
                        null -> true
                    }
                }
            }
        }
    }

    /**
     * The earbuds have just connected: opens the channel as the app does, so what they report (the noise mode and scene) reaches
     * the widget, and opens the EQ so the one this phone last set goes back on them (docs/DESIGN.md, Widget). The channel
     * then stays open for the idle wait, long enough for the earbuds to answer.
     */
    @SuppressLint("MissingPermission") // checked first
    private suspend fun sync(device: Paired) {
        val hub = hub
        val connection = hub.connection
        val onIt = (connection.status.value as? LinkStatus.Connected)?.device?.address == device.address
        // Android's sound profiles come up a moment after the Bluetooth connection.
        if (!onIt && !connectedForSound(device.address, SYNC_AUDIO_MS)) return
        hub.widget(holds = true)
        if (!onIt) {
            connection.connect(device)
            withTimeoutOrNull(CONNECT_MS) {
                connection.status.first { it is LinkStatus.Connected && it.device.address == device.address }
            } ?: return
        }
        withTimeoutOrNull(STATE_MS) { connection.state.first { it.supports(Command.ANC_MODE) } }
        hub.eqOpener.open(device, modelOf(device, connection.state.value))
        PairFreeWidget.requestRefresh(this)
    }

    /** True when the phone has the earbuds at [address] connected for sound; Android's profiles may need a moment to answer. */
    private suspend fun connectedForSound(address: String, budgetMs: Long = AUDIO_MS): Boolean {
        var waited = 0L
        var step = AUDIO_STEP_MS
        while (true) {
            when (hub.audio.connected(address)) {
                true -> return true
                false -> return false
                null -> {
                    if (waited >= budgetMs) return false
                    // Android's profiles answer when they answer: asking less often as the wait grows
                    // keeps the same overall patience with far fewer wake-ups.
                    val pause = minOf(step, budgetMs - waited)
                    delay(pause)
                    waited += pause
                    step = minOf(step * 2, AUDIO_MAX_STEP_MS)
                }
            }
        }
    }

    private suspend fun setNoise(choice: NoiseChoice) {
        val connection = hub.connection
        withTimeoutOrNull(STATE_MS) { connection.state.first { it.supports(Command.ANC_MODE) } } ?: return
        if (connection.state.value.number(Command.ANC_MODE) != choice.modeValue) {
            connection.set(Command.ANC_MODE, choice.modeValue)
            withTimeoutOrNull(STATE_MS) { connection.state.first { it.number(Command.ANC_MODE) == choice.modeValue } }
            delay(STEP_MS)
        }
        when (val sub = choice.sub) {
            null -> Unit
            is Sub.Level -> {
                val active = connection.state.value.levels(sub.command).any { it.code == sub.code && it.active }
                if (!active) connection.set(sub.command, sub.code)
            }
            is Sub.Row -> {
                // The row shows only in its own mode, so wait for the earbuds to report it.
                val rows = withTimeoutOrNull(STATE_MS) { connection.settings.first { groups -> groups.any { g -> g.settings.any { it.key == sub.key } } } }
                    ?: return
                // A key can name several rows (EarFun's cancelling modes and their sub-modes): is the option the value of one?
                val now = rows.flatMap { it.settings }.any { it.key == sub.key && (it as? Setting.Choice)?.value == sub.option }
                if (!now) connection.changeSetting(SettingChange.Choice(sub.key, sub.option))
            }
            is Sub.Step -> {
                val rows = withTimeoutOrNull(STATE_MS) { connection.settings.first { groups -> groups.any { g -> g.settings.any { it.key == sub.key } } } }
                    ?: return
                val now = rows.flatMap { it.settings }.any { it.key == sub.key && (it as? Setting.Level)?.value == sub.value }
                if (!now) connection.changeSetting(SettingChange.Level(sub.key, sub.value))
            }
        }
    }

    /**
     * Turns a switch the other way (issue 72): a shared switch by its command, a brand's by its row. The earbuds say where it is a moment after the channel
     * opens, so it waits for that; a switch that does not show (its model lacks it, or another setting rules it out) is left alone.
     */
    private suspend fun flip(key: String, device: Paired) {
        val connection = hub.connection
        val command = ToggleKeys.commandOf(key)
        if (command != null) {
            val now = withTimeoutOrNull(STATE_MS) { connection.state.first { it.switch(command) != null } }?.switch(command) ?: return
            val model = modelOf(device, connection.state.value)
            // As the Home tab: game mode is not offered with LDAC on on some models, and turning it off stays possible.
            if (!now && connection.state.value.blockedByLdac(command, model)) return
            connection.set(command, if (now) 0 else 1)
            return
        }
        val groups = withTimeoutOrNull(STATE_MS) { connection.settings.first { g -> g.any { it.settings.any { s -> s.key == key && s is Setting.Toggle } } } } ?: return
        val row = groups.flatMap { it.settings }.firstOrNull { it.key == key } as? Setting.Toggle ?: return
        if (row.enabled) connection.changeSetting(SettingChange.Toggle(key, !row.on))
    }

    /** Opens the EQ for [device] without a screen, then selects [profileId] or the profile after the selected one in [ids]. */
    private suspend fun selectEq(device: Paired, profileId: String?, ids: List<String>?) {
        val hub = hub
        val wanted = profileId ?: ids?.firstOrNull() ?: return
        var state: io.github.omegadestroyer.pairfree.eq.EqState? = null
        var step = EQ_STEP_MS
        var waited = 0L
        while (true) {
            hub.eqOpener.open(device, modelOf(device, hub.connection.state.value))
            state = hub.equalizer.state.value?.takeIf { hub.equalizer.openFor == device.address && it.profiles.any { p -> p.id == wanted } }
            if (state != null || waited >= EQ_MS) break
            val pause = minOf(step, EQ_MS - waited)
            delay(pause)
            waited += pause
            step = minOf(step * 2, EQ_MAX_STEP_MS)
        }
        val open = state ?: hub.equalizer.state.value?.takeIf { hub.equalizer.openFor == device.address } ?: return
        val target = profileId ?: WidgetCycle.nextEq(ids.orEmpty(), open.selected?.id)
        open.profiles.firstOrNull { it.id == target }?.let(hub.equalizer::select)
    }

    override fun onDestroy() {
        scope.cancel()
        hub.widget(holds = false)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "widget"
        private const val NOTIFICATION_ID = 2
        private const val ACTION_TAP = "io.github.omegadestroyer.pairfree.widget.TAP"
        private const val ACTION_SYNC = "io.github.omegadestroyer.pairfree.widget.SYNC"
        private const val ACTION_CYCLE_NOISE = "io.github.omegadestroyer.pairfree.widget.CYCLE_NOISE"
        private const val ACTION_FLIP = "io.github.omegadestroyer.pairfree.widget.FLIP"
        private const val ACTION_SET_NOISE = "io.github.omegadestroyer.pairfree.widget.SET_NOISE"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_WIDGET = "widget"
        private const val EXTRA_SLOT = "slot"
        private const val EXTRA_ADDRESS = "address"

        /** How long to wait for the channel to open, for the earbuds' state, and between a mode and its sub-mode. */
        private const val CONNECT_MS = 15_000L
        private const val STATE_MS = 5_000L
        private const val STEP_MS = 400L

        /** How long to wait for the earbuds to report a sub-mode they are in. */
        private const val SUB_MS = 2_500L
        private const val AUDIO_MS = 2_000L
        private const val SYNC_AUDIO_MS = 9_000L
        private const val AUDIO_MAX_STEP_MS = 2_000L
        private const val SYNC = -2
        private const val CYCLE_NOISE = -3
        private const val FLIP = -4
        private const val SET_NOISE = -5
        private const val AUDIO_STEP_MS = 250L
        private const val EQ_MS = 10_000L
        private const val EQ_STEP_MS = 500L
        private const val EQ_MAX_STEP_MS = 3_000L

        /**
         * After the last write, the channel stays open this long. The connection reads a setting back 3 s after writing it
         * (EarbudsConnection.READ_BACK_MS) and the earbuds answer after that: closing at 3 s left the widget with the state
         * it had guessed, or with a late answer to an older question.
         */
        private const val LET_GO_MS = 6_500L
        private const val APPLY_MS = 45_000L
        private const val SYNC_COOLDOWN_MS = 60_000L
        private val lastSyncAt = mutableMapOf<String, Long>()

        /** The tap on button [slot] of widget [widgetId] for the earbuds at [address]. */
        fun tapIntent(context: Context, widgetId: Int, slot: Int, address: String): PendingIntent {
            val intent = Intent(context, WidgetService::class.java).setAction(ACTION_TAP)
                .putExtra(EXTRA_WIDGET, widgetId).putExtra(EXTRA_SLOT, slot).putExtra(EXTRA_ADDRESS, address)
            return PendingIntent.getForegroundService(context, widgetId * 8 + slot, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /**
         * The earbuds at [address] connected: if a widget has buttons for them, reads their state and puts their EQ back, as the
         * app does. From the background Android allows the service only for earbuds PairFree is linked to (the companion link the
         * status notification asks for), so without it nothing starts.
         */
        fun syncIfWanted(context: Context, address: String) {
            if (!PairFreeWidget.hasButtonsFor(context, address)) return
            val now = SystemClock.elapsedRealtime()
            synchronized(lastSyncAt) {
                if (now - (lastSyncAt[address] ?: 0L) < SYNC_COOLDOWN_MS) return
                lastSyncAt[address] = now
            }
            val intent = Intent(context, WidgetService::class.java).setAction(ACTION_SYNC).putExtra(EXTRA_ADDRESS, address)
            try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            } catch (_: IllegalStateException) {
                // Not allowed from the background: the widget shows what it last knew until the next tap or visit.
            }
        }

        /**
         * Cycles the connected earbuds' noise mode for the quick settings tile (docs/DESIGN.md, Quick settings tile).
         * Returns false when Android refuses the foreground start, so the tile can open the app instead.
         */
        fun cycleNoise(context: Context, address: String): Boolean {
            val intent = Intent(context, WidgetService::class.java).setAction(ACTION_CYCLE_NOISE).putExtra(EXTRA_ADDRESS, address)
            return try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: IllegalStateException) {
                false
            }
        }

        /** Sets noise mode [mode] (off, anc, transparency) for the watch companion. */
        fun setNoise(context: Context, address: String, mode: String): Boolean {
            val intent = Intent(context, WidgetService::class.java).setAction(ACTION_SET_NOISE)
                .putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_KEY, mode)
            return try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: IllegalStateException) {
                false
            }
        }

        /** Flips switch [key] on the earbuds at [address] through the short channel, for a notification button. */
        fun flipToggle(context: Context, address: String, key: String): Boolean {
            val intent = Intent(context, WidgetService::class.java).setAction(ACTION_FLIP)
                .putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_KEY, key)
            return try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: IllegalStateException) {
                false
            }
        }

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.widget_channel), NotificationManager.IMPORTANCE_MIN)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        private fun notification(context: Context, syncing: Boolean): Notification =
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle(if (syncing) context.getString(R.string.widget_syncing) else context.getString(R.string.widget_working, context.getString(R.string.app_name)))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
    }
}
