package io.github.omegadestroyer.pairfree.automation

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Calendar
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What starts an automation rule (the approved preview, section 5). Android only. */
enum class AutomationTrigger { SCHEDULE, PLACE, GAME }

/** Day masks for a schedule rule: bit 0 is Monday and bit 6 is Sunday. */
const val DAYS_MASK_ALL = 127
const val DAYS_MASK_WEEKDAYS = 31
const val DAYS_MASK_WEEKENDS = 96

/** For a place rule: arriving at the place, or leaving it. */
enum class PlaceMoment { ARRIVE, LEAVE }

/**
 * One automation rule: apply [profile] to the earbuds at [address] at a time or at a place.
 * [daysMask] bit 0 is Monday and bit 6 is Sunday; zero means every day. A place is kept only
 * on this phone: [latitude] and [longitude] never leave it.
 */
data class AutomationRule(
    val id: Long,
    val name: String,
    val address: String,
    val deviceName: String,
    val profile: UseProfile,
    val enabled: Boolean = true,
    val trigger: AutomationTrigger = AutomationTrigger.SCHEDULE,
    val hour: Int = 8,
    val minute: Int = 0,
    val daysMask: Int = 0,
    val placeName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Int = 200,
    val moment: PlaceMoment = PlaceMoment.ARRIVE,
    val lastRunMs: Long? = null,
    /** The user chose the approximate time instead of the exact alarm permission. */
    val approximate: Boolean = false,
    /** For a game rule: the packages the user picked by hand (emulators included). */
    val gamePackages: Set<String> = emptySet(),
    /** For a game rule: also count every app Android classes as a game. */
    val gameCategory: Boolean = false,
    /** For a game rule: what happens when the game closes. */
    val gameExit: GameExitChoice = GameExitChoice.MUSIC,
) {
    val hasPlace: Boolean get() = latitude != null && longitude != null

    /**
     * The rule as it is saved: the name the user typed, trimmed, or [defaultName] (already
     * localized for this rule's trigger and profile) when the field was left blank, so the
     * list and the notifications always show a name. The place name is trimmed too.
     */
    fun savedCopy(defaultName: String): AutomationRule = copy(
        name = name.trim().ifBlank { defaultName.trim() },
        placeName = placeName.trim(),
        gamePackages = gamePackages.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    )

    /** A game rule with nothing to watch for never fires, so it cannot be saved that way. */
    val hasGameApps: Boolean get() = gamePackages.isNotEmpty() || gameCategory

    /**
     * Only time and place rules wait in the pending window. A game rule is a moment:
     * the foreground app opened or closed, so it never waits, never expires and never
     * applies hours later when the earbuds happen to connect.
     */
    val usesPendingWindow: Boolean get() = trigger != AutomationTrigger.GAME
}

/** Pending entries that may stay: only time and place rules, never a game rule. */
internal fun pendingToKeep(rules: List<AutomationRule>, pending: List<PendingAutomation>): List<PendingAutomation> =
    pending.filter { entry -> rules.firstOrNull { it.id == entry.ruleId }?.usesPendingWindow == true }

/** A rule that fired while its earbuds were not connected, waiting up to [deadlineMs] for them. */
data class PendingAutomation(val ruleId: Long, val deadlineMs: Long)

/** The rules, the pending window and the last known inside-or-outside of each place, on this phone only. */
class AutomationStore(private val prefs: SharedPreferences) {
    fun rules(): List<AutomationRule> =
        prefs.getString(KEY_RULES, "").orEmpty().lineSequence().mapNotNull(::decodeRule).toList()

    fun rule(id: Long): AutomationRule? = rules().firstOrNull { it.id == id }

    fun save(rule: AutomationRule) {
        val all = rules().filter { it.id != rule.id } + rule
        prefs.edit { putString(KEY_RULES, all.joinToString("\n") { encodeRule(it) }) }
    }

    fun remove(id: Long) {
        prefs.edit {
            putString(KEY_RULES, rules().filter { it.id != id }.joinToString("\n") { encodeRule(it) })
            remove(insideKey(id))
            remove(previousKey(id))
            remove(inGameKey(id))
            remove(noAccessKey(id))
        }
        clearPending(id)
    }

    fun pending(): List<PendingAutomation> =
        prefs.getString(KEY_PENDING, "").orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split("|")
            val id = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val deadline = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            PendingAutomation(id, deadline)
        }.toList()

    fun addPending(pending: PendingAutomation) {
        val all = pending().filter { it.ruleId != pending.ruleId } + pending
        prefs.edit { putString(KEY_PENDING, all.joinToString("\n") { "${it.ruleId}|${it.deadlineMs}" }) }
    }

    fun replacePending(pending: List<PendingAutomation>) {
        prefs.edit { putString(KEY_PENDING, pending.joinToString("\n") { "${it.ruleId}|${it.deadlineMs}" }) }
    }

    fun clearPending(ruleId: Long) {
        prefs.edit {
            putString(KEY_PENDING, pending().filter { it.ruleId != ruleId }.joinToString("\n") { "${it.ruleId}|${it.deadlineMs}" })
        }
    }

    /** Whether the phone was last seen inside the rule's place; null while never seen. */
    fun inside(ruleId: Long): Boolean? = when (prefs.getString(insideKey(ruleId), null)) {
        "1" -> true
        "0" -> false
        else -> null
    }

    fun setInside(ruleId: Long, inside: Boolean) {
        prefs.edit { putString(insideKey(ruleId), if (inside) "1" else "0") }
    }

    /**
     * The profile a game rule's earbuds were in before the game opened, captured as the
     * Game profile was applied; null where it could not be read (the exit then falls
     * back to Music). Kept on the phone so leaving the game still knows it after
     * Sonin's process was restarted mid-game.
     */
    fun previousProfile(ruleId: Long): UseProfile? =
        prefs.getString(previousKey(ruleId), null)?.let { name ->
            UseProfile.entries.firstOrNull { it.name == name }
        }

    fun setPreviousProfile(ruleId: Long, profile: UseProfile?) {
        prefs.edit {
            if (profile == null) remove(previousKey(ruleId)) else putString(previousKey(ruleId), profile.name)
        }
    }

    /** Whether a game rule is inside a game right now, kept across process restarts. */
    fun inGame(ruleId: Long): Boolean = prefs.getBoolean(inGameKey(ruleId), false)

    fun setInGame(ruleId: Long, inGame: Boolean) {
        prefs.edit { putBoolean(inGameKey(ruleId), inGame) }
    }

    /**
     * Whether this rule's usage-access notice was already shown for the
     * earbuds it names, kept across process restarts: dismissing it once is
     * enough for that rule and device, and pointing the rule at another
     * pair (a different address) earns the notice again.
     */
    fun noAccessTold(rule: AutomationRule): Boolean =
        prefs.getString(noAccessKey(rule.id), null) == rule.address

    fun setNoAccessTold(rule: AutomationRule, told: Boolean) {
        prefs.edit {
            if (told) putString(noAccessKey(rule.id), rule.address) else remove(noAccessKey(rule.id))
        }
    }

    private fun insideKey(id: Long) = "automation_inside_$id"
    private fun previousKey(id: Long) = "automation_previous_$id"
    private fun inGameKey(id: Long) = "automation_ingame_$id"
    private fun noAccessKey(id: Long) = "automation_no_access_$id"

    companion object {
        private const val KEY_RULES = "automation_rules_v1"
        private const val KEY_PENDING = "automation_pending_v1"

        /** How long a fired rule waits for its earbuds to connect (the approved preview). */
        const val PENDING_WINDOW_MS = 2L * 60 * 60 * 1000
    }
}

private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")
private fun dec(text: String): String = URLDecoder.decode(text, "UTF-8")

internal fun encodeRule(rule: AutomationRule): String = listOf(
    rule.id.toString(), enc(rule.name), enc(rule.address), enc(rule.deviceName), rule.profile.name,
    if (rule.enabled) "1" else "0", rule.trigger.name, rule.hour.toString(), rule.minute.toString(),
    rule.daysMask.toString(), enc(rule.placeName), rule.latitude?.toString() ?: "-",
    rule.longitude?.toString() ?: "-", rule.radiusMeters.toString(), rule.moment.name,
    rule.lastRunMs?.toString() ?: "-", if (rule.approximate) "1" else "0",
    // The game fields came later and sit at the end, so a rule written before them
    // still decodes with the defaults. Packages are sorted and comma-joined; a package
    // name holds neither a comma nor a separator once encoded.
    rule.gamePackages.sorted().joinToString(",") { enc(it) },
    if (rule.gameCategory) "1" else "0", rule.gameExit.name,
).joinToString("|")

internal fun decodeRule(line: String): AutomationRule? {
    if (line.isBlank()) return null
    val p = line.split("|")
    if (p.size < 17) return null
    return try {
        AutomationRule(
            id = p[0].toLong(), name = dec(p[1]), address = dec(p[2]), deviceName = dec(p[3]),
            profile = UseProfile.valueOf(p[4]), enabled = p[5] == "1",
            trigger = if (p[6] == "TIME") AutomationTrigger.SCHEDULE else AutomationTrigger.valueOf(p[6]), hour = p[7].toInt().coerceIn(0, 23),
            minute = p[8].toInt().coerceIn(0, 59), daysMask = p[9].toInt() and 0x7F,
            placeName = dec(p[10]), latitude = p[11].toDoubleOrNull(), longitude = p[12].toDoubleOrNull(),
            radiusMeters = p[13].toInt().takeIf { it in listOf(100, 200, 500) } ?: 200,
            moment = PlaceMoment.valueOf(p[14]), lastRunMs = p[15].toLongOrNull(),
            approximate = p[16] == "1",
            gamePackages = p.getOrNull(17)?.takeIf { it.isNotEmpty() }
                ?.split(",")?.map { dec(it) }?.filter { it.isNotBlank() }?.toSet().orEmpty(),
            gameCategory = p.getOrNull(18) == "1",
            gameExit = p.getOrNull(19)?.let { name ->
                GameExitChoice.entries.firstOrNull { it.name == name }
            } ?: GameExitChoice.MUSIC,
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Monday is bit 0 and Sunday bit 6, as the editor's day chips read. */
internal fun dayBit(calendar: Calendar): Int = when (calendar.get(Calendar.DAY_OF_WEEK)) {
    Calendar.MONDAY -> 0
    Calendar.TUESDAY -> 1
    Calendar.WEDNESDAY -> 2
    Calendar.THURSDAY -> 3
    Calendar.FRIDAY -> 4
    Calendar.SATURDAY -> 5
    else -> 6
}

/** The next time [rule] fires after [nowMs], or null for a place rule or a disabled one. */
internal fun nextOccurrence(rule: AutomationRule, nowMs: Long): Long? {
    if (!rule.enabled || rule.trigger != AutomationTrigger.SCHEDULE) return null
    val at = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, rule.hour)
        set(Calendar.MINUTE, rule.minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    repeat(8) {
        val dayOk = rule.daysMask == 0 || rule.daysMask and (1 shl dayBit(at)) != 0
        if (dayOk && at.timeInMillis > nowMs) return at.timeInMillis
        at.add(Calendar.DAY_OF_YEAR, 1)
    }
    return null
}

/** Great-circle distance in metres, for the place check. */
internal fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earth = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * earth * asin(sqrt(a).coerceAtMost(1.0))
}

/**
 * What a fresh location means for a place rule: the new inside state, and whether the rule
 * fires. Leaving needs the phone clearly out, past the radius with a fifth to spare, so a
 * reading wobbling on the edge does not fire arrive and leave in turn. A first reading inside
 * counts as arriving; a first reading outside fires nothing.
 */
internal fun placeReading(rule: AutomationRule, wasInside: Boolean?, distance: Double): Pair<Boolean, Boolean> {
    val inside = when {
        distance <= rule.radiusMeters -> true
        distance > rule.radiusMeters * 1.2 -> false
        else -> wasInside ?: false
    }
    val fires = when (rule.moment) {
        PlaceMoment.ARRIVE -> inside && wasInside != true
        PlaceMoment.LEAVE -> !inside && wasInside == true
    }
    return inside to fires
}

/** True when [packageName] is one of the rule's games: picked by hand, or classed a game by Android where the rule allows the category. */
internal fun isGameApp(rule: AutomationRule, packageName: String, androidClassesItGame: Boolean): Boolean =
    packageName in rule.gamePackages || (rule.gameCategory && androidClassesItGame)
