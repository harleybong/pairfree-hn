package io.github.omegadestroyer.pairfree.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.omegadestroyer.pairfree.Languages
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.GameExitAction
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.ProfileResult
import io.github.omegadestroyer.pairfree.bluetooth.ProfileSettings
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.bluetooth.resolveGameExit
import io.github.omegadestroyer.pairfree.hub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Applies an automation rule's profile with PairFree closed, as the widget service applies a
 * tap: opens the channel only where the earbuds are connected for sound, applies the profile
 * (its restart waits are the connection's own), and lets the channel go again unless the
 * screens or the status notification hold it. The QCY channel is never held waiting.
 */
class AutomationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Rule id to what to do: apply its profile, or a game entering or leaving. */
    private val queue = Channel<Pair<Long, String>>(Channel.UNLIMITED)

    /** What is already waiting, so the same moment queued twice applies once. Main thread only. */
    private val queued = mutableSetOf<Pair<Long, String>>()
    private var worker = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        val ruleId = intent?.getLongExtra(Automation.EXTRA_RULE, -1) ?: -1
        if (ruleId >= 0) {
            val job = ruleId to (intent?.getStringExtra(EXTRA_ACTION) ?: ACTION_APPLY)
            if (queued.add(job)) queue.trySend(job)
        }
        if (!worker) {
            worker = true
            scope.launch { work() }
        }
        return START_NOT_STICKY
    }

    private suspend fun work() {
        while (true) {
            val (ruleId, action) = queue.tryReceive().getOrNull() ?: break
            queued.remove(ruleId to action)
            try {
                apply(ruleId, action)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // A rule that failed leaves the earbuds as they were; its notice says so.
                Automation.store(this).rule(ruleId)?.let { Automation.notifyFailed(this, it) }
            }
        }
        hub.automation(holds = false)
        worker = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun apply(ruleId: Long, action: String) {
        val hub = hub
        val rule = Automation.store(this).rule(ruleId)?.takeIf { it.enabled } ?: return
        if (!hub.hasPermission()) return Automation.notifyFailed(this, rule)
        val device = hub.pairedEarbuds().firstOrNull { it.address == rule.address }
            ?: return Automation.notifyFailed(this, rule)
        val connection = hub.connection
        val onIt = (connection.status.value as? LinkStatus.Connected)?.device?.address == device.address
        // Not here for sound after all: back to the pending window instead of opening a
        // channel to earbuds that are on the other device. A game rule has no window:
        // the moment passed, so it is skipped and said, never applied hours later.
        if (!onIt && !connectedForSound(device.address)) {
            if (action == ACTION_APPLY && rule.usesPendingWindow) {
                val pending = PendingAutomation(rule.id, System.currentTimeMillis() + AutomationStore.PENDING_WINDOW_MS)
                Automation.store(this).addPending(pending)
                Automation.rescheduleAll(this)
            } else {
                Automation.notifySkipped(
                    this, rule,
                    getString(R.string.automation_game_skipped_body, rule.deviceName),
                )
            }
            return
        }
        hub.automation(holds = true)
        if (!onIt) {
            connection.connect(device)
            withTimeoutOrNull(CONNECT_MS) {
                connection.status.first { it is LinkStatus.Connected && it.device.address == device.address }
            } ?: return Automation.notifyFailed(this, rule)
        }
        // The profile is planned from what the earbuds report; give their first answers a
        // moment to land so a restart the profile does not need is not asked for.
        withTimeoutOrNull(STATE_MS) { connection.settings.first { it.isNotEmpty() } }
        // Entering a game: remember the profile the earbuds are in now, where it can be
        // read exactly, so leaving can go back to it. Unread stays null and the exit
        // falls back to Music.
        if (action == ACTION_GAME_ENTER) {
            val store = connection.profileStore(device.address)
            val previous = store?.let {
                Profiles.activeProfile(connection.state.value, connection.settings.value, it)
            }
            Automation.store(this).setPreviousProfile(rule.id, previous)
        }
        val (profile, settings) = when (action) {
            ACTION_GAME_ENTER -> UseProfile.GAME to null
            ACTION_GAME_EXIT -> when (val exit = resolveGameExit(
                rule.gameExit, Automation.store(this).previousProfile(rule.id),
            )) {
                is GameExitAction.Profile -> exit.profile to null
                GameExitAction.GameModeOff -> UseProfile.GAME to ProfileSettings(gameMode = false)
            }
            else -> rule.profile to null
        }
        val result = withTimeoutOrNull(APPLY_MS) {
            suspendCancellableCoroutine<ProfileResult> { continuation ->
                val done = { outcome: ProfileResult ->
                    if (continuation.isActive) continuation.resume(outcome)
                }
                // Bound to this rule's earbuds: if the connection moved to
                // another pair meanwhile, nothing is written to that pair.
                if (settings == null) connection.applyProfile(profile, device.address, done)
                else connection.applyProfileSettings(profile, settings, device.address, done)
            }
        }
        // The read-back of the last write lands about three seconds after it; closing sooner
        // would drop the answer and, on QCY, the multipoint restore that rides it.
        delay(LET_GO_MS)
        if (result != null && (result.applied > 0 || result.failed == 0)) {
            Automation.recordRun(this, rule)
            val appliedName = if (settings != null) getString(R.string.automation_game_off_applied)
            else Automation.profileName(this, profile)
            Automation.notifyApplied(this, rule, appliedName)
        } else {
            Automation.notifyFailed(this, rule)
        }
    }

    private suspend fun connectedForSound(address: String): Boolean {
        var waited = 0L
        var step = AUDIO_STEP_MS
        while (true) {
            when (hub.audio.connected(address)) {
                true -> return true
                false -> return false
                null -> {
                    if (waited >= AUDIO_MS) return false
                    val pause = minOf(step, AUDIO_MS - waited)
                    delay(pause)
                    waited += pause
                    step = minOf(step * 2, AUDIO_MAX_STEP_MS)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        hub.automation(holds = false)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "automation_work"
        private const val NOTIFICATION_ID = 4
        private const val CONNECT_MS = 45_000L
        private const val STATE_MS = 5_000L
        private const val APPLY_MS = 120_000L
        private const val LET_GO_MS = 6_500L
        private const val AUDIO_MS = 2_000L
        private const val AUDIO_STEP_MS = 250L
        private const val AUDIO_MAX_STEP_MS = 2_000L

        const val ACTION_APPLY = "apply"
        const val ACTION_GAME_ENTER = "game_enter"
        const val ACTION_GAME_EXIT = "game_exit"
        private const val EXTRA_ACTION = "action"

        /** Starts the service for [ruleId]; false where Android refuses a background start. */
        fun apply(context: Context, ruleId: Long): Boolean = start(context, ruleId, ACTION_APPLY)

        /** A game opened or closed under [ruleId]: apply the Game profile, or the exit choice. */
        fun applyGame(context: Context, ruleId: Long, entering: Boolean): Boolean =
            start(context, ruleId, if (entering) ACTION_GAME_ENTER else ACTION_GAME_EXIT)

        private fun start(context: Context, ruleId: Long, action: String): Boolean {
            val intent = Intent(context, AutomationService::class.java)
                .putExtra(Automation.EXTRA_RULE, ruleId)
                .putExtra(EXTRA_ACTION, action)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: IllegalStateException) {
                val rule = Automation.store(context).rule(ruleId)
                if (action == ACTION_APPLY && rule?.usesPendingWindow == true) {
                    // Android refused: the rule waits in its pending window for the next connection.
                    val pending = PendingAutomation(ruleId, System.currentTimeMillis() + AutomationStore.PENDING_WINDOW_MS)
                    Automation.store(context).addPending(pending)
                    Automation.rescheduleAll(context)
                } else {
                    // A game moment refused is skipped and said, not queued for later.
                    rule?.let { rule ->
                        Automation.notifySkipped(
                            context, rule,
                            context.getString(R.string.automation_game_skipped_body, rule.deviceName),
                        )
                    }
                }
                false
            }
        }

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.automation_channel), NotificationManager.IMPORTANCE_MIN)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        private fun notification(context: Context): Notification =
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle(context.getString(R.string.automation_working, context.getString(R.string.app_name)))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
    }
}
