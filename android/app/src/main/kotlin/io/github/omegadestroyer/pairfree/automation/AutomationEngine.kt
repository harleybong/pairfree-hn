package io.github.omegadestroyer.pairfree.automation

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.os.Process
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.omegadestroyer.pairfree.Languages
import io.github.omegadestroyer.pairfree.MainActivity
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.hub

/**
 * Automation by time, place and opening a game (the approved preview, section 5). Time
 * and place stay on Android, which has the phone's permissions and sensors; the game
 * rule also exists on Windows, watching the foreground window there. A rule applies a
 * use profile; creating the rule is the restart confirmation, so applying asks nothing.
 * The QCY channel is opened only to apply and let go after, never held in the
 * background waiting. The game watcher ([GameWatcherService]) runs only while a game
 * rule is on and its earbuds are connected for sound or control.
 */
object Automation {
    const val ACTION_FIRE = "io.github.omegadestroyer.pairfree.automation.FIRE"
    const val ACTION_EXPIRE = "io.github.omegadestroyer.pairfree.automation.EXPIRE"
    const val ACTION_LOCATION = "io.github.omegadestroyer.pairfree.automation.LOCATION"
    const val EXTRA_RULE = "rule"
    private const val CHANNEL = "automation"
    private const val LOCATION_REQUEST = 71_001

    fun store(context: Context): AutomationStore = AutomationStore(context.hub.prefs)

    /** Schedules every enabled rule again: time alarms, place updates, pending deadlines and the game watcher. */
    fun rescheduleAll(context: Context) {
        val store = store(context)
        val rules = store.rules()
        for (rule in rules) scheduleRule(context, rule)
        scheduleLocation(context, rules)
        // A pending entry left by an earlier trigger, or by an older build, must not
        // turn a game rule into a timed one: purge it instead of arming its expiry.
        val kept = pendingToKeep(rules, store.pending())
        if (kept.size != store.pending().size) store.replacePending(kept)
        for (pending in kept) scheduleExpiry(context, pending)
        GameWatcherService.refresh(context)
    }

    /**
     * True where the user allowed usage access, the Android permission that lets Sonin
     * see which app is in front for a game rule. It is not a runtime permission: the
     * user grants it on Android's usage access screen, after the explanation in Sonin.
     */
    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = try {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } catch (_: RuntimeException) {
            return false
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** True where [rule]'s earbuds are here: connected for sound, or the control channel is open to them. */
    fun earbudsHere(context: Context, rule: AutomationRule): Boolean {
        val hub = context.hub
        val channelHere = (hub.connection.status.value as? LinkStatus.Connected)?.device?.address == rule.address
        return channelHere || hub.audio.connected(rule.address) == true
    }

    /** Schedules or cancels one rule's time alarm; place rules ride the shared location updates. */
    fun scheduleRule(context: Context, rule: AutomationRule) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = fireIntent(context, rule.id)
        val at = nextOccurrence(rule, System.currentTimeMillis())
        if (at == null) {
            alarms.cancel(pending)
            return
        }
        // Exact only where the user allowed it and did not choose the approximate time;
        // otherwise Android may delay the rule by some minutes to save battery.
        if (!rule.approximate && canExact(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // The permission went away between the check and the call: fall through.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    fun canExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        return alarms.canScheduleExactAlarms()
    }

    fun hasBackgroundLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * One shared stream of location updates for every place rule, five minutes and fifty
     * metres apart at most, delivered by PendingIntent so it works with PairFree closed.
     * Without background location the updates are removed and the rules stay inactive, as
     * their screen says.
     */
    @SuppressLint("MissingPermission") // checked first
    fun scheduleLocation(context: Context, rules: List<AutomationRule> = store(context).rules()) {
        val locations = context.getSystemService(LocationManager::class.java) ?: return
        val pending = locationIntent(context)
        val wanted = rules.any { it.enabled && it.trigger == AutomationTrigger.PLACE && it.hasPlace }
        if (!wanted || !hasBackgroundLocation(context)) {
            locations.removeUpdates(pending)
            return
        }
        val provider = when {
            locations.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> LocationManager.PASSIVE_PROVIDER
        }
        try {
            locations.requestLocationUpdates(provider, LOCATION_MIN_MS, LOCATION_MIN_METERS, pending)
        } catch (_: IllegalArgumentException) {
            // The provider vanished between the check and the call; the next reschedule retries.
        } catch (_: SecurityException) {
            // Location was revoked; the rule screen shows the warning.
        }
    }

    /** A rule fired: apply now where its earbuds are here, else wait in the pending window. */
    fun fire(context: Context, rule: AutomationRule) {
        // Time and place only. A stale alarm for a rule since edited into a game rule
        // lands here and must do nothing: games fire from the foreground watcher alone.
        if (!rule.enabled || !rule.usesPendingWindow) return
        scheduleRule(context, rule)
        if (earbudsHere(context, rule)) {
            store(context).clearPending(rule.id)
            AutomationService.apply(context, rule.id)
        } else {
            val pending = PendingAutomation(rule.id, System.currentTimeMillis() + AutomationStore.PENDING_WINDOW_MS)
            store(context).addPending(pending)
            scheduleExpiry(context, pending)
        }
    }

    /** Earbuds connected: the game watcher may start, and a pending rule for them applies. */
    fun onEarbudsConnected(context: Context, address: String) {
        GameWatcherService.refresh(context)
        val store = store(context)
        val now = System.currentTimeMillis()
        for (pending in store.pending()) {
            val rule = store.rule(pending.ruleId) ?: continue
            if (rule.address != address) continue
            store.clearPending(rule.id)
            if (!rule.enabled || !rule.usesPendingWindow) continue
            if (now <= pending.deadlineMs) AutomationService.apply(context, rule.id)
            else notifySkipped(context, rule)
        }
    }

    /** The pending window ran out before the earbuds connected: the rule is skipped, with a notice. */
    fun expire(context: Context, ruleId: Long) {
        val store = store(context)
        val pending = store.pending().firstOrNull { it.ruleId == ruleId } ?: return
        if (System.currentTimeMillis() < pending.deadlineMs) return
        store.clearPending(ruleId)
        store.rule(ruleId)?.takeIf { it.enabled && it.usesPendingWindow }?.let { notifySkipped(context, it) }
    }

    /** A fresh location: each place rule checks its edge and fires on its moment. */
    fun onLocation(context: Context, location: Location) {
        val store = store(context)
        for (rule in store.rules()) {
            if (!rule.enabled || rule.trigger != AutomationTrigger.PLACE || !rule.hasPlace) continue
            val distance = distanceMeters(location.latitude, location.longitude, rule.latitude!!, rule.longitude!!)
            val (inside, fires) = placeReading(rule, store.inside(rule.id), distance)
            store.setInside(rule.id, inside)
            if (fires) fire(context, rule)
        }
    }

    fun recordRun(context: Context, rule: AutomationRule) {
        store(context).save(rule.copy(lastRunMs = System.currentTimeMillis()))
    }

    fun notifyApplied(context: Context, rule: AutomationRule) =
        notifyApplied(context, rule, profileName(context, rule.profile))

    /** Applied, naming what was applied: a profile, or game mode off alone on a game exit. */
    fun notifyApplied(context: Context, rule: AutomationRule, appliedName: String) {
        notify(
            context, rule,
            context.getString(R.string.automation_applied_title, rule.name.ifBlank { rule.deviceName }),
            context.getString(R.string.automation_applied_body, appliedName, rule.deviceName),
        )
    }

    fun notifyFailed(context: Context, rule: AutomationRule) {
        notify(
            context, rule,
            context.getString(R.string.automation_failed_title, rule.name.ifBlank { rule.deviceName }),
            context.getString(R.string.automation_failed_body, rule.deviceName),
        )
    }

    fun notifySkipped(context: Context, rule: AutomationRule) {
        // The window wording belongs to time and place. A game rule reaching here by
        // any path gets the game reason, never a period it never had.
        val body = if (rule.usesPendingWindow) R.string.automation_skipped_body
        else R.string.automation_game_skipped_body
        notify(
            context, rule,
            context.getString(R.string.automation_skipped_title, rule.name.ifBlank { rule.deviceName }),
            context.getString(body, rule.deviceName),
        )
    }

    /** Skipped with its reason said: a game rule whose earbuds or usage access went away. */
    fun notifySkipped(context: Context, rule: AutomationRule, reason: String) {
        notify(
            context, rule,
            context.getString(R.string.automation_skipped_title, rule.name.ifBlank { rule.deviceName }),
            reason,
        )
    }

    private fun notify(context: Context, rule: AutomationRule, title: String, body: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.automation_channel), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.automation_channel_description) },
        )
        val open = PendingIntent.getActivity(
            context, rule.id.toInt(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_BASE + (rule.id % 1000).toInt(), notification)
        } catch (_: SecurityException) {
            // Notifications are off; the rule list still shows the last run.
        }
    }

    fun profileName(context: Context, profile: UseProfile): String = context.getString(
        when (profile) {
            UseProfile.GAME -> R.string.profile_game
            UseProfile.MUSIC -> R.string.profile_music
            UseProfile.STREET -> R.string.profile_street
        },
    )

    private fun fireIntent(context: Context, ruleId: Long): PendingIntent = PendingIntent.getBroadcast(
        context, ruleId.toInt(),
        Intent(context, AutomationReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_RULE, ruleId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleExpiry(context: Context, pending: PendingAutomation) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context, EXPIRE_BASE + (pending.ruleId % 100_000).toInt(),
            Intent(context, AutomationReceiver::class.java).setAction(ACTION_EXPIRE).putExtra(EXTRA_RULE, pending.ruleId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, pending.deadlineMs, intent)
    }

    private fun locationIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, LOCATION_REQUEST,
        Intent(context, AutomationReceiver::class.java).setAction(ACTION_LOCATION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private const val LOCATION_MIN_MS = 5L * 60 * 1000
    private const val LOCATION_MIN_METERS = 50f
    private const val EXPIRE_BASE = 720_000
    private const val NOTIFICATION_BASE = 730_000
}

/** Alarms, location, boot and clock changes for automation. Nothing here holds a channel. */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wrapped = Languages.wrap(context)
        when (intent.action) {
            Automation.ACTION_FIRE -> {
                val rule = Automation.store(wrapped).rule(intent.getLongExtra(Automation.EXTRA_RULE, -1)) ?: return
                Automation.fire(wrapped, rule)
            }
            Automation.ACTION_EXPIRE -> Automation.expire(wrapped, intent.getLongExtra(Automation.EXTRA_RULE, -1))
            Automation.ACTION_LOCATION -> {
                val location = IntentCompat.getParcelableExtra(intent, LocationManager.KEY_LOCATION_CHANGED, Location::class.java)
                    ?: return
                Automation.onLocation(wrapped, location)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                Automation.rescheduleAll(wrapped)
        }
    }
}
