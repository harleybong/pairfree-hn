package io.github.omegadestroyer.pairfree.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.omegadestroyer.pairfree.Languages
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.GameTransition
import io.github.omegadestroyer.pairfree.bluetooth.GameWatchState
import io.github.omegadestroyer.pairfree.bluetooth.gameReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One app the user can pick for a game rule: launchable, named as the launcher names it. */
data class LaunchableApp(val packageName: String, val label: String, val androidClassesItGame: Boolean)

/**
 * Every app with a launcher entry, games and emulators alike, sorted by name. Sonin
 * itself is left out. Needs the launcher `<queries>` in the manifest, not a broad
 * package permission.
 */
fun launchableApps(context: Context): List<LaunchableApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = try {
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
    } catch (_: RuntimeException) {
        return emptyList()
    }
    return resolved
        .mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val appInfo = info.activityInfo.applicationInfo
            LaunchableApp(
                packageName = pkg,
                label = info.loadLabel(pm).toString().ifBlank { pkg },
                androidClassesItGame = appInfo?.category == ApplicationInfo.CATEGORY_GAME,
            )
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/** True where Android classes [packageName] as a game, for a rule that allows the category. */
private fun androidClassesItGame(context: Context, packageName: String): Boolean = try {
    context.packageManager.getApplicationInfo(packageName, 0).category == ApplicationInfo.CATEGORY_GAME
} catch (_: PackageManager.NameNotFoundException) {
    false
} catch (_: RuntimeException) {
    false
}

/**
 * The package in front right now, from usage events: the last activity resumed in the
 * window, where nothing resumed after it paused. Null where usage access is missing,
 * the screen is off, or a system overlay (the shade, a permission dialog) is in front,
 * so a glance at notifications never reads as leaving the game.
 */
internal fun foregroundPackage(context: Context, nowMs: Long, lookbackMs: Long = LOOKBACK_MS): String? =
    (foregroundReading(context, nowMs, lookbackMs) as? ForegroundReading.App)?.packageName

/**
 * What one usage-events read could tell: the app in front, that nothing
 * could be read (screen off, no usage access, Sonin or a system overlay in
 * front, which holds the game state), or that no app resumed inside the
 * window (a game open for hours, where the last package seen stands).
 * Telling the last two apart is what stops a reconnect, with Sonin itself
 * in front, from reading as leaving the game.
 */
internal sealed interface ForegroundReading {
    data class App(val packageName: String) : ForegroundReading
    data object Unreadable : ForegroundReading
    data object NothingResumed : ForegroundReading
}

internal fun foregroundReading(context: Context, nowMs: Long, lookbackMs: Long = LOOKBACK_MS): ForegroundReading {
    if (!Automation.hasUsageAccess(context)) return ForegroundReading.Unreadable
    val power = context.getSystemService(PowerManager::class.java)
    if (power != null && !power.isInteractive) return ForegroundReading.Unreadable
    val usage = context.getSystemService(UsageStatsManager::class.java) ?: return ForegroundReading.Unreadable
    val events = try {
        usage.queryEvents(nowMs - lookbackMs, nowMs)
    } catch (_: RuntimeException) {
        return ForegroundReading.Unreadable
    }
    val event = UsageEvents.Event()
    var resumed: String? = null
    var resumedAt = 0L
    while (events.hasNextEvent()) {
        events.getNextEvent(event)
        when (event.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> {
                resumed = event.packageName
                resumedAt = event.timeStamp
            }
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                if (event.packageName == resumed && event.timeStamp >= resumedAt) resumed = null
            }
        }
    }
    val pkg = resumed ?: return ForegroundReading.NothingResumed
    if (pkg == context.packageName || pkg in SYSTEM_OVERLAYS) return ForegroundReading.Unreadable
    return ForegroundReading.App(pkg)
}

private val SYSTEM_OVERLAYS = setOf(
    "com.android.systemui",
    "com.android.permissioncontroller",
    "com.google.android.permissioncontroller",
    "android",
)

/** How far back usage events are read for the app in front; a game open for hours still resumed inside it only if it came forward again, so the watcher keeps the last package it saw. */
private const val LOOKBACK_MS = 10L * 60 * 1000
private const val FIRST_LOOKBACK_MS = 12L * 60 * 60 * 1000

/**
 * Watches the app in front for game rules, and only while one is on, usage access is
 * allowed and its earbuds are connected for sound or control: no rule, no earbuds or
 * no permission, no watcher and no poll. The poll is one usage-events read every
 * [POLL_MS], debounced by [gameReading], so entering and leaving both take two
 * readings in a row. Applying is [AutomationService]'s work; this only notices.
 */
class GameWatcherService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    /** Per rule, where its debounce stands; seeded from the kept in-game state. */
    private val states = mutableMapOf<Long, GameWatchState>()

    /** The last package read in front, held while usage events have nothing newer. */
    private var lastForeground: String? = null

    /** The first poll reads further back, so a game already open for a while is found. */
    private var firstPoll = true

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Languages.wrap(newBase))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(this),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        if (!watching) {
            watching = true
            // A fresh watch (the earbuds reconnected, the process restarted)
            // starts from what can be read now: a package remembered from
            // before the disconnect must not decide the first readings.
            lastForeground = null
            firstPoll = true
            states.clear()
            scope.launch { watch() }
        }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        while (true) {
            if (!pollOnce()) break
            delay(POLL_MS)
        }
        watching = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** One poll. False where the watcher has nothing left to watch and should stop. */
    private fun pollOnce(): Boolean {
        val store = Automation.store(this)
        val rules = store.rules().filter { it.enabled && it.trigger == AutomationTrigger.GAME && it.hasGameApps }
        if (rules.isEmpty()) return false
        if (!Automation.hasUsageAccess(this)) {
            // The permission went away under a live rule: say so once per
            // rule and device, remembered across restarts, then stop.
            for (rule in rules) {
                if (!store.noAccessTold(rule)) {
                    store.setNoAccessTold(rule, true)
                    Automation.notifySkipped(this, rule, getString(R.string.automation_game_no_access_body, rule.deviceName))
                }
            }
            return false
        }
        for (rule in rules) store.setNoAccessTold(rule, false)
        val here = rules.filter { Automation.earbudsHere(this, it) }
        if (here.isEmpty()) {
            lastForeground = null
            // Earbuds gone: a game left meanwhile is settled when they return, because
            // the kept in-game state survives and the first readings after reconnect
            // read the app in front then. Nothing polls meanwhile.
            return false
        }
        val foreground = foregroundReading(
            this, System.currentTimeMillis(),
            if (firstPoll) FIRST_LOOKBACK_MS else LOOKBACK_MS,
        )
        firstPoll = false
        if (foreground is ForegroundReading.App) lastForeground = foreground.packageName
        for (rule in here) {
            val state = states.getOrPut(rule.id) { GameWatchState(inGame = store.inGame(rule.id)) }
            val reading = when (foreground) {
                is ForegroundReading.App -> isGameApp(
                    rule, foreground.packageName,
                    androidClassesItGame(this, foreground.packageName),
                )
                // Sonin, the shade or a dark screen in front holds the state:
                // reconnecting through Sonin's own screens never leaves a game.
                ForegroundReading.Unreadable -> null
                ForegroundReading.NothingResumed -> lastForeground?.let { pkg ->
                    isGameApp(rule, pkg, androidClassesItGame(this, pkg))
                }
            }
            val (next, transition) = gameReading(state, reading)
            states[rule.id] = next
            when (transition) {
                GameTransition.ENTER -> {
                    store.setInGame(rule.id, true)
                    AutomationService.applyGame(this, rule.id, entering = true)
                }
                GameTransition.EXIT -> {
                    store.setInGame(rule.id, false)
                    AutomationService.applyGame(this, rule.id, entering = false)
                }
                GameTransition.NONE -> Unit
            }
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "automation_work"
        private const val NOTIFICATION_ID = 5

        /** One usage read this often while a game rule and its earbuds are here; two readings confirm, so a change lands in about two polls. */
        private const val POLL_MS = 2_500L

        /**
         * Starts the watcher where a game rule is on, usage access is allowed and its
         * earbuds are connected for sound or control; does nothing otherwise, and the
         * watcher stops itself when that stops being true. A background start Android
         * refuses is retried at the next connection or rule change.
         */
        fun refresh(context: Context) {
            val rules = Automation.store(context).rules()
                .filter { it.enabled && it.trigger == AutomationTrigger.GAME && it.hasGameApps }
            if (rules.isEmpty() || !Automation.hasUsageAccess(context)) return
            if (rules.none { Automation.earbudsHere(context, it) }) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, GameWatcherService::class.java))
            } catch (_: IllegalStateException) {
                // Android refused a background start; the next connection retries.
            }
        }

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL, context.getString(R.string.automation_channel),
                NotificationManager.IMPORTANCE_MIN,
            )
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        private fun notification(context: Context): Notification =
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle(context.getString(R.string.automation_game_watching, context.getString(R.string.app_name)))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
    }
}
