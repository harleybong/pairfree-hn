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
 * Persistent monthly pace for one part. The seven day samples stay the short history;
 * this summary survives their pruning so wear can be checked month by month. Points are
 * observed percentage points and seconds are only the observed intervals between kept
 * readings, never time the app did not see.
 */
data class BatteryMonthlySummary(
    val month: Int,
    val part: BatteryPart,
    val drainPoints: Int = 0,
    val drainSeconds: Long = 0,
    val chargePoints: Int = 0,
    val chargeSeconds: Long = 0,
) {
    val drainPerHour: Double? get() = pace(drainPoints, drainSeconds)
    val chargePerHour: Double? get() = pace(chargePoints, chargeSeconds)

    private fun pace(points: Int, seconds: Long): Double? =
        if (points >= 5 && seconds >= 30L * 60) points / (seconds / 3600.0) else null
}

/** Current month against the month before it, only where both paces were really observed. */
data class BatteryMonthlyTrend(
    val current: BatteryMonthlySummary?,
    val previous: BatteryMonthlySummary?,
    val drainChangePercent: Int? = null,
    val chargeChangePercent: Int? = null,
)

/** Month keys as year times twelve plus month minus one, so December and January compare cleanly. */
object BatteryMonths {
    fun key(year: Int, month: Int): Int = year * 12 + (month - 1)

    /** The UTC month of [epochSeconds], only as a fallback where local time is not available. */
    fun utcKey(epochSeconds: Long): Int {
        val days = floorDiv(epochSeconds, 86_400L)
        val z = days + 719_468L
        val era = floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val year = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val month = if (mp < 10) mp + 3 else mp - 9
        val adjustedYear = if (month <= 2) year + 1 else year
        return key(adjustedYear.toInt(), month.toInt())
    }

    private fun floorDiv(value: Long, divisor: Long): Long {
        val quotient = value / divisor
        return if (value % divisor != 0L && (value < 0) != (divisor < 0)) quotient - 1 else quotient
    }
}

/**
 * Battery history for one device in the app's own settings text. Android and desktop
 * each keep the readings they received; nothing is merged or sent anywhere. Samples are
 * kept for seven days, at most one a minute unless a value changes, and a steady reading
 * is repeated every fifteen minutes so the graph can tell a watched stretch from a gap.
 */
class BatteryHistoryStore(private val store: TextStore, private val address: String) {
    fun samples(nowSeconds: Long): List<BatterySample> =
        compact(decode(store.get(historyKey)).filter { it.epochSeconds >= nowSeconds - KEEP_SECONDS }, nowSeconds)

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
    fun record(
        received: EarbudState,
        nowSeconds: Long,
        month: Int? = null,
        repeatSeconds: Long = REPEAT_SECONDS,
    ): Int? {
        // A seeded battery (the last reading shown while the channel opens) is
        // not a reading received now: recording it would move the last reading
        // to now and could fire the low case alert for an old percent. Only
        // the parts this connection actually received are recorded or alerted.
        val state = received.withoutSeededBattery()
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
        val due = last == null || nowSeconds - last.epochSeconds >= repeatSeconds.coerceAtLeast(MIN_SECONDS)
        val tooSoon = last != null && nowSeconds - last.epochSeconds < MIN_SECONDS
        if ((changed && !tooSoon) || due) {
            val replacing = last != null && nowSeconds <= last.epochSeconds
            if (replacing) kept.removeAt(kept.lastIndex)
            kept += sample
            store.put(historyKey, encode(compact(kept, nowSeconds).takeLast(MAX_SAMPLES)))
            if (!replacing && last != null) {
                recordMonthly(last, sample, month ?: BatteryMonths.utcKey(nowSeconds), kept)
            } else {
                ensureMonthlyBackfill(kept)
            }
        }
        return alertFor(sample.case)
    }

    /** Every persistent monthly summary kept for this device, oldest first. */
    fun monthlySummaries(): List<BatteryMonthlySummary> = decodeMonthly(store.get(monthlyKey))

    fun monthlySummary(part: BatteryPart, month: Int): BatteryMonthlySummary? =
        monthlySummaries().firstOrNull { it.part == part && it.month == month }

    /** This month against last month for [part]; change is null until both paces are observed enough. */
    fun monthlyTrend(part: BatteryPart, currentMonth: Int): BatteryMonthlyTrend {
        val current = monthlySummary(part, currentMonth)
        val previous = monthlySummary(part, currentMonth - 1)
        fun change(now: Double?, before: Double?): Int? =
            if (now != null && before != null && before > 0) ((now / before - 1.0) * 100).roundToInt() else null
        return BatteryMonthlyTrend(
            current = current,
            previous = previous,
            drainChangePercent = change(current?.drainPerHour, previous?.drainPerHour),
            chargeChangePercent = change(current?.chargePerHour, previous?.chargePerHour),
        )
    }

    private fun recordMonthly(before: BatterySample, after: BatterySample, month: Int, kept: List<BatterySample>) {
        ensureMonthlyBackfill(kept.dropLast(1))
        val summaries = monthlySummaries().toMutableList()
        addMonthlyInterval(summaries, before, after, month)
        saveMonthly(summaries)
    }

    /**
     * First use after this feature arrives: seed the monthly summary from the seven day
     * history already on the device, so the current month does not start from zero.
     * The short history itself is left untouched.
     */
    private fun ensureMonthlyBackfill(samples: List<BatterySample>) {
        if (store.get(monthlyKey) != null) return
        val summaries = mutableListOf<BatteryMonthlySummary>()
        for ((a, b) in samples.zipWithNext()) {
            addMonthlyInterval(summaries, a, b, BatteryMonths.utcKey(b.epochSeconds))
        }
        saveMonthly(summaries)
    }

    private fun addMonthlyInterval(
        summaries: MutableList<BatteryMonthlySummary>,
        before: BatterySample,
        after: BatterySample,
        month: Int,
    ) {
        val gap = after.epochSeconds - before.epochSeconds
        if (gap <= 0 || gap > 2L * 60 * 60) return
        for (part in BatteryPart.entries) {
            val from = before.percent(part) ?: continue
            val to = after.percent(part) ?: continue
            val index = summaries.indexOfFirst { it.month == month && it.part == part }
            val old = if (index >= 0) summaries[index] else BatteryMonthlySummary(month, part)
            val next = when (batteryInterval(from, to, before.charging(part), after.charging(part))) {
                BatteryInterval.CHARGE ->
                    old.copy(chargePoints = old.chargePoints + maxOf(0, to - from), chargeSeconds = old.chargeSeconds + gap)
                BatteryInterval.DRAIN ->
                    old.copy(drainPoints = old.drainPoints + maxOf(0, from - to), drainSeconds = old.drainSeconds + gap)
                null -> old
            }
            if (next == old && index < 0) continue
            if (index >= 0) summaries[index] = next else summaries += next
        }
    }

    private fun saveMonthly(summaries: List<BatteryMonthlySummary>) {
        val newest = summaries.maxOfOrNull { it.month }
        val kept = summaries
            .filter { newest == null || it.month >= newest - 12 }
            .sortedWith(compareBy({ it.month }, { it.part.ordinal }))
        store.put(monthlyKey, encodeMonthly(kept))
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
    private val monthlyKey: String get() = "battery_monthly_$address"

    companion object {
        val THRESHOLDS: List<Int> = listOf(10, 15, 20, 25, 30)
        private const val KEEP_SECONDS = 7L * 24 * 60 * 60
        private const val REPEAT_SECONDS = 15L * 60
        private const val MIN_SECONDS = 60L
        private const val MAX_SAMPLES = 2_500

        /** The last day stays at the recorded cadence; older samples thin to one a quarter hour, so seven days fit. */
        private const val DENSE_SECONDS = 24L * 60 * 60
        private const val OLD_BUCKET_SECONDS = 15L * 60

        /**
         * Seven days at a steady foreground minute would be over ten thousand
         * samples and the cap would quietly keep only the last day or two.
         * Older than a day, one sample a quarter hour (the last of each
         * bucket, plus the very first) still draws the week and feeds the
         * forecast, and the whole week fits under [MAX_SAMPLES].
         */
        private fun compact(samples: List<BatterySample>, nowSeconds: Long): List<BatterySample> {
            val denseFrom = nowSeconds - DENSE_SECONDS
            val old = samples.filter { it.epochSeconds < denseFrom }
            if (old.size <= 2) return samples
            val kept = mutableListOf(old.first())
            var bucket = Long.MIN_VALUE
            for (sample in old) {
                val at = sample.epochSeconds / OLD_BUCKET_SECONDS
                if (at != bucket) {
                    kept += sample
                    bucket = at
                } else {
                    kept[kept.lastIndex] = sample
                }
            }
            return (kept + samples.filter { it.epochSeconds >= denseFrom })
                .distinctBy { it.epochSeconds }
                .sortedBy { it.epochSeconds }
        }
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

        private fun encodeMonthly(summaries: List<BatteryMonthlySummary>): String =
            summaries.joinToString(";") {
                "${it.month},${it.part.ordinal},${it.drainPoints},${it.drainSeconds},${it.chargePoints},${it.chargeSeconds}"
            }

        private fun decodeMonthly(text: String?): List<BatteryMonthlySummary> = text.orEmpty().split(';').mapNotNull { row ->
            val f = row.split(',')
            if (f.size != 6) return@mapNotNull null
            val part = BatteryPart.entries.getOrNull(f[1].toIntOrNull() ?: return@mapNotNull null)
                ?: return@mapNotNull null
            BatteryMonthlySummary(
                month = f[0].toIntOrNull() ?: return@mapNotNull null,
                part = part,
                drainPoints = f[2].toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null,
                drainSeconds = f[3].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null,
                chargePoints = f[4].toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null,
                chargeSeconds = f[5].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null,
            )
        }.sortedWith(compareBy({ it.month }, { it.part.ordinal }))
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
            .sortedBy { it.epochSeconds }
        val last = recent.lastOrNull() ?: return BatteryForecast()
        // A level last seen long ago is not the level now: no forecast is
        // presented as current from a stale reading.
        if (nowSeconds - last.epochSeconds > MAX_FORECAST_AGE_SECONDS) return BatteryForecast()
        val level = last.percent(part) ?: return BatteryForecast()
        var drainPoints = 0; var drainSeconds = 0L
        var chargePoints = 0; var chargeSeconds = 0L
        for ((a, b) in recent.zipWithNext()) {
            val gap = b.epochSeconds - a.epochSeconds
            if (gap <= 0 || gap > 2L * 60 * 60) continue
            val before = a.percent(part) ?: continue
            val after = b.percent(part) ?: continue
            when (batteryInterval(before, after, a.charging(part), b.charging(part))) {
                BatteryInterval.CHARGE -> { chargePoints += maxOf(0, after - before); chargeSeconds += gap }
                BatteryInterval.DRAIN -> { drainPoints += maxOf(0, before - after); drainSeconds += gap }
                null -> Unit
            }
        }
        fun minutes(points: Int, seconds: Long, remaining: Int): Int? {
            if (remaining <= 0) return 0
            if (points < 5 || seconds < 30L * 60) return null
            val perHour = points / (seconds / 3600.0)
            return if (perHour > 0) (remaining / perHour * 60).roundToInt().coerceAtLeast(1) else null
        }
        return BatteryForecast(
            minutesToEmpty = minutes(drainPoints, drainSeconds, level),
            minutesToFull = minutes(chargePoints, chargeSeconds, 100 - level),
        )
    }

    /**
     * The seven day forecast, recalibrated by the persistent monthly pace where the
     * short history is still thin: this month first, then last month, so a new month
     * does not blank the forecast while it learns again. The short history is not erased.
     */
    fun forecast(
        samples: List<BatterySample>,
        part: BatteryPart,
        nowSeconds: Long,
        monthly: List<BatteryMonthlySummary>,
        currentMonth: Int,
    ): BatteryForecast {
        val short = forecast(samples, part, nowSeconds)
        val last = samples.filter { it.percent(part) != null }.maxByOrNull { it.epochSeconds }
            ?: return short
        if (nowSeconds - last.epochSeconds > MAX_FORECAST_AGE_SECONDS) return short
        val level = last.percent(part) ?: return short
        fun monthlyPace(charge: Boolean): Double? {
            for (month in listOf(currentMonth, currentMonth - 1)) {
                val summary = monthly.firstOrNull { it.part == part && it.month == month } ?: continue
                val pace = if (charge) summary.chargePerHour else summary.drainPerHour
                if (pace != null && pace > 0) return pace
            }
            return null
        }
        fun minutes(pace: Double?, remaining: Int): Int? = when {
            remaining <= 0 -> 0
            pace != null && pace > 0 -> (remaining / pace * 60).roundToInt().coerceAtLeast(1)
            else -> null
        }
        return BatteryForecast(
            minutesToEmpty = short.minutesToEmpty ?: minutes(monthlyPace(false), level),
            minutesToFull = short.minutesToFull ?: minutes(monthlyPace(true), 100 - level),
        )
    }

    private const val MAX_FORECAST_AGE_SECONDS = 24L * 60 * 60

    /** One decimal, without pretending the history knows more than it does. */
    fun rounded(value: Double): String {
        val tenths = (value * 10).roundToInt()
        return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
    }
}

/** Which pace an interval between two readings belongs to, or null where it belongs to neither. */
internal enum class BatteryInterval { CHARGE, DRAIN }

/**
 * Charge and drain are kept apart. A rise is charging and a fall is draining,
 * including where the earbuds report no charging flag (many brands do not);
 * a fall while flagged charging, or a rise while flagged not charging, is a
 * transition or a recalibration and counts for neither. A steady interval
 * still counts its seconds toward the pace its flag names, so the pace is
 * points over all the observed time in that state, not only over the
 * intervals where the quantized percent happened to move. With no flag and
 * no movement, nothing is claimed.
 */
internal fun batteryInterval(before: Int, after: Int, chargingBefore: Boolean?, chargingAfter: Boolean?): BatteryInterval? = when {
    after > before -> if (chargingAfter != false) BatteryInterval.CHARGE else null
    after < before -> if (chargingAfter != true) BatteryInterval.DRAIN else null
    chargingAfter == true || chargingBefore == true -> BatteryInterval.CHARGE
    chargingAfter == false || chargingBefore == false -> BatteryInterval.DRAIN
    else -> null
}
