package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import kotlin.math.roundToInt

/** One battery reading PairFree actually received, kept on this device only. */
data class BatterySample(
    val epochSeconds: Long,
    val left: Int? = null,
    val right: Int? = null,
    val case: Int? = null,
    val leftCharging: Boolean? = null,
    val rightCharging: Boolean? = null,
    val caseCharging: Boolean? = null,
) {
    fun percent(part: BatteryPart): Int? = when (part) {
        BatteryPart.LEFT -> left
        BatteryPart.RIGHT -> right
        BatteryPart.CASE -> case
    }

    fun charging(part: BatteryPart): Boolean? = when (part) {
        BatteryPart.LEFT -> leftCharging
        BatteryPart.RIGHT -> rightCharging
        BatteryPart.CASE -> caseCharging
    }
}

enum class BatteryPart { LEFT, RIGHT, CASE }

/**
 * Which battery parts a product has, by what it is ([Form], from the brand's model table
 * or protocol): earbuds are three parts, the left bud, the right bud and the case, while
 * headphones and speakers are one whole product with a single battery, kept in the left
 * slot the shared state uses for a whole product. No part is invented for a product that
 * does not have it, and a part a protocol reports for the wrong kind of product, such as
 * a case level for headphones, is not shown. Where the form is not known yet, only the
 * parts the earbuds themselves reported are shown.
 */
object BatteryParts {
    /** The parts of a product of [form], in the order the screens list them. */
    fun of(form: Form): List<BatteryPart> = when (form) {
        Form.EARBUDS -> listOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE)
        Form.HEADPHONES, Form.SPEAKER -> listOf(BatteryPart.LEFT)
    }

    /**
     * The parts to show for a product of [form] (null while its model is not known) that
     * reported [reported]: the form decides where it is known, the reports where it is not.
     */
    fun shown(form: Form?, reported: Set<BatteryPart>): List<BatteryPart> =
        if (form != null) of(form) else BatteryPart.entries.filter { it in reported }
}

/** The low case alert choice for one device. The preview's default limit is 20 percent. */
data class BatteryAlertSettings(val enabled: Boolean = false, val threshold: Int = 20)

/** A low case reading that should be announced once. */
data class BatteryAlert(val device: Paired, val percent: Int, val threshold: Int)

/**
 * What the case history can honestly estimate. [chargesRemaining] is only present when
 * the history holds observed earbud charges and the case drop that went with them.
 * [daysToEmpty] comes from the observed case drain, never from a guessed capacity.
 */
data class BatteryEstimate(val chargesRemaining: Double? = null, val daysToEmpty: Double? = null)

/**
 * Learned time forecast for one part, from this device's own reading history: how long
 * the current level lasts at the observed drain pace, and how long charging to full
 * takes at the observed charge pace. Either side is null until the history holds enough
 * observed movement in that direction. No fixed factor is ever guessed.
 */
data class BatteryForecast(val minutesToEmpty: Int? = null, val minutesToFull: Int? = null)

/**
 * Battery history for one device in the app's own settings text. Android and desktop
 * each keep the readings they received; nothing is merged or sent anywhere. Samples are
 * kept for seven days, at most one a minute unless a value changes, and a steady reading
 * is repeated every fifteen minutes so the graph can tell a watched stretch from a gap.
 */
class BatteryHistoryStore(private val store: TextStore, private val address: String) {
    fun samples(nowSeconds: Long): List<BatterySample> =
        decode(store.get(historyKey)).filter { it.epochSeconds >= nowSeconds - KEEP_SECONDS }

    fun lastReading(part: BatteryPart, nowSeconds: Long): BatterySample? =
        samples(nowSeconds).lastOrNull { it.percent(part) != null }

    fun settings(): BatteryAlertSettings {
        val fields = fields(store.get(settingsKey))
        return BatteryAlertSettings(
            enabled = fields["enabled"] == "1",
            threshold = fields["threshold"]?.toIntOrNull()?.takeIf { it in THRESHOLDS } ?: 20,
        )
    }

    fun saveSettings(settings: BatteryAlertSettings) {
        val threshold = settings.threshold.takeIf { it in THRESHOLDS } ?: 20
        val next = BatteryAlertSettings(settings.enabled, threshold)
        if (next == settings()) return
        val old = fields(store.get(settingsKey))
        store.put(
            settingsKey,
            "enabled=${if (next.enabled) 1 else 0};threshold=$threshold" +
                ";alerted=${old["alerted"] ?: "-"};armed=${old["armed"] ?: "1"}",
        )
    }

    /**
     * Records [state] at [nowSeconds] when it carries a battery reading worth keeping.
     * Returns the case percent to announce when the low alert fires, else null.
     */
    fun record(state: EarbudState, nowSeconds: Long): Int? {
        val sample = BatterySample(
            epochSeconds = nowSeconds,
            left = state.batteryLeft,
            right = state.batteryRight,
            case = state.batteryCase,
            leftCharging = state.battery(Command.BATTERY_LEFT)?.charging,
            rightCharging = state.battery(Command.BATTERY_RIGHT)?.charging,
            caseCharging = state.battery(Command.BATTERY_CASE)?.charging,
        )
        if (sample.left == null && sample.right == null && sample.case == null) return null
        val kept = samples(nowSeconds).toMutableList()
        val last = kept.lastOrNull()
        val changed = last == null || last.copy(epochSeconds = nowSeconds) != sample
        val due = last == null || nowSeconds - last.epochSeconds >= REPEAT_SECONDS
        val tooSoon = last != null && nowSeconds - last.epochSeconds < MIN_SECONDS
        if ((changed && !tooSoon) || due) {
            if (last != null && nowSeconds <= last.epochSeconds) kept.removeAt(kept.lastIndex)
            kept += sample
            store.put(historyKey, encode(kept.takeLast(MAX_SAMPLES)))
        }
        return alertFor(sample.case)
    }

    private fun alertFor(case: Int?): Int? {
        if (case == null) return null
        val settings = settings()
        val fields = fields(store.get(settingsKey)).toMutableMap()
        val oldAlerted = fields["alerted"]?.toIntOrNull()
        val oldArmed = fields["armed"] != "0"
        var alerted = oldAlerted
        var armed = oldArmed
        var fire: Int? = null
        if (case > settings.threshold) {
            armed = true
            alerted = null
        } else if (settings.enabled && (armed || (alerted != null && case <= alerted - REALERT_DROP))) {
            fire = case
            armed = false
            alerted = case
        }
        // Readings arrive far more often than the alert state changes. Writing the
        // same fields back on every one only churns the settings text on both
        // Android and desktop, which share this store, so write on a real change.
        if (alerted != oldAlerted || armed != oldArmed) {
            fields["enabled"] = if (settings.enabled) "1" else "0"
            fields["threshold"] = settings.threshold.toString()
            fields["alerted"] = alerted?.toString() ?: "-"
            fields["armed"] = if (armed) "1" else "0"
            store.put(settingsKey, fields.entries.joinToString(";") { "${it.key}=${it.value}" })
        }
        return fire
    }

    private val historyKey: String get() = "battery_history_$address"
    private val settingsKey: String get() = "battery_alert_$address"

    companion object {
        val THRESHOLDS: List<Int> = listOf(10, 15, 20, 25, 30)
        private const val KEEP_SECONDS = 7L * 24 * 60 * 60
        private const val REPEAT_SECONDS = 15L * 60
        private const val MIN_SECONDS = 60L
        private const val MAX_SAMPLES = 2_500
        private const val REALERT_DROP = 10

        private fun fields(text: String?): Map<String, String> = text.orEmpty().split(';').mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0) null else part.substring(0, at) to part.substring(at + 1)
        }.toMap()

        private fun encode(samples: List<BatterySample>): String = samples.joinToString(";") { s ->
            fun level(v: Int?) = v?.toString() ?: "-"
            fun flag(v: Boolean?) = when (v) { true -> "1"; false -> "0"; null -> "-" }
            "${s.epochSeconds},${level(s.left)},${level(s.right)},${level(s.case)}," +
                "${flag(s.leftCharging)},${flag(s.rightCharging)},${flag(s.caseCharging)}"
        }

        private fun decode(text: String?): List<BatterySample> = text.orEmpty().split(';').mapNotNull { part ->
            val f = part.split(',')
            if (f.size != 7) return@mapNotNull null
            fun level(v: String) = v.toIntOrNull()?.takeIf { it in 0..100 }
            fun flag(v: String) = when (v) { "1" -> true; "0" -> false; else -> null }
            BatterySample(
                epochSeconds = f[0].toLongOrNull() ?: return@mapNotNull null,
                left = level(f[1]), right = level(f[2]), case = level(f[3]),
                leftCharging = flag(f[4]), rightCharging = flag(f[5]), caseCharging = flag(f[6]),
            )
        }.sortedBy { it.epochSeconds }
    }
}

/** The shared estimate rules, so Android and desktop say the same thing from the same history. */
object BatteryEstimates {
    fun estimate(samples: List<BatterySample>, nowSeconds: Long): BatteryEstimate {
        val recent = samples.filter { it.epochSeconds >= nowSeconds - 7L * 24 * 60 * 60 && it.case != null }
        if (recent.size < 4) return BatteryEstimate()
        val spanDays = (recent.last().epochSeconds - recent.first().epochSeconds) / 86_400.0
        if (spanDays < 1.0) return BatteryEstimate()

        var drain = 0
        var observedSeconds = 0L
        val chargeDrops = mutableListOf<Int>()
        for ((a, b) in recent.zipWithNext()) {
            val gap = b.epochSeconds - a.epochSeconds
            if (gap <= 0 || gap > 12L * 60 * 60) continue
            observedSeconds += gap
            val drop = (a.case ?: continue) - (b.case ?: continue)
            if (drop > 0 && b.caseCharging != true) drain += drop
            val earbudsRose = listOf(a.left to b.left, a.right to b.right)
                .any { (before, after) -> before != null && after != null && after > before }
            if (drop > 0 && earbudsRose) chargeDrops += drop
        }
        val days = if (drain > 0 && observedSeconds > 0) {
            val perDay = drain / (observedSeconds / 86_400.0)
            val left = recent.last().case ?: 0
            if (perDay > 0) left / perDay else null
        } else null
        val charges = if (chargeDrops.size >= 2) {
            val typical = chargeDrops.sorted()[chargeDrops.size / 2].coerceAtLeast(1)
            (recent.last().case ?: 0).toDouble() / typical
        } else null
        return BatteryEstimate(chargesRemaining = charges, daysToEmpty = days)
    }

    /**
     * The learned forecast for [part] at its latest level. Drain pace comes from
     * intervals where the part was not charging and its level fell; charge pace from
     * intervals where it was charging and its level rose. Gaps over two hours are not
     * observed use and do not count. A direction needs at least 30 observed minutes and
     * 5 points of movement, so a quantized percentage cannot invent a pace.
     */
    fun forecast(samples: List<BatterySample>, part: BatteryPart, nowSeconds: Long): BatteryForecast {
        val recent = samples.filter { it.epochSeconds >= nowSeconds - 7L * 24 * 60 * 60 && it.percent(part) != null }
        val level = recent.lastOrNull()?.percent(part) ?: return BatteryForecast()
        var drainPoints = 0; var drainSeconds = 0L
        var chargePoints = 0; var chargeSeconds = 0L
        for ((a, b) in recent.zipWithNext()) {
            val gap = b.epochSeconds - a.epochSeconds
            if (gap <= 0 || gap > 2L * 60 * 60) continue
            val before = a.percent(part) ?: continue
            val after = b.percent(part) ?: continue
            when {
                b.charging(part) == true && after > before -> { chargePoints += after - before; chargeSeconds += gap }
                b.charging(part) != true && after < before -> { drainPoints += before - after; drainSeconds += gap }
            }
        }
        fun minutes(points: Int, seconds: Long, remaining: Int): Int? {
            if (points < 5 || seconds < 30L * 60 || remaining <= 0) return null
            val perHour = points / (seconds / 3600.0)
            return if (perHour > 0) (remaining / perHour * 60).roundToInt().coerceAtLeast(1) else null
        }
        return BatteryForecast(
            minutesToEmpty = minutes(drainPoints, drainSeconds, level),
            minutesToFull = minutes(chargePoints, chargeSeconds, 100 - level),
        )
    }

    /** One decimal, without pretending the history knows more than it does. */
    fun rounded(value: Double): String {
        val tenths = (value * 10).roundToInt()
        return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
    }
}
