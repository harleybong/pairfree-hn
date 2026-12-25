package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.BatteryAlertSettings
import io.github.omegadestroyer.pairfree.bluetooth.BatteryEstimates
import io.github.omegadestroyer.pairfree.bluetooth.BatteryHistoryStore
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.BatteryParts
import io.github.omegadestroyer.pairfree.bluetooth.BatterySample
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.brands.LocalTime
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import kotlin.math.abs
import kotlin.time.Clock

/**
 * The one line parts for the sidebar and the tray, from the shared classification ([BatteryParts.of], the same
 * the Android screens use): the left, right and case name keys for earbuds (the tray reads them in full, in
 * this language), and no name for the single battery of headphones and speakers.
 */
internal fun batteryLineParts(form: Form): List<Pair<String?, Command>> =
    BatteryParts.of(form).map { part ->
        when (part) {
            BatteryPart.LEFT -> (if (form == Form.EARBUDS) "left" else null) to Command.BATTERY_LEFT
            BatteryPart.RIGHT -> "right" to Command.BATTERY_RIGHT
            BatteryPart.CASE -> "case_label" to Command.BATTERY_CASE
        }
    }

/**
 * The desktop battery page behind the Home battery card (the approved preview, section 3):
 * the current reading with charging and last reading, the 24 hour and 7 day history graph
 * with honest gaps, the case estimate and the low case alert. The history is the one this
 * computer read; Android keeps its own, with no merging between them.
 */
internal class BatteryPage(
    private val device: Paired,
    private val connection: EarbudsConnection,
    private val initialForm: Form = Form.EARBUDS,
    s: DesktopStrings,
    theme: Theme,
    private val changed: () -> Unit,
    onClose: () -> Unit,
) : Page(s, theme, onClose) {
    // The clock on the page (last reading, the graph's edge) keeps up while it
    // is open: a slow tick, not a frame rate.
    override val animating: Boolean get() = true
    override val frameDelayMs: Int get() = 30_000

    private var rangeDays = 1
    private var alert: BatteryAlertSettings = connection.batteryAlertSettings(device.address)
    private var picked: Pair<BatteryPart, BatterySample>? = null

    private fun saveAlert(next: BatteryAlertSettings) {
        alert = next
        connection.setBatteryAlert(device.address, next)
        changed()
    }

    override fun build(state: EarbudState): Widget {
        // The model as it reads now, not as it read when the page opened: the
        // firmware answer that names a headphone or a speaker can land after
        // the page is already showing earbuds and a case.
        val model = modelOf(device, state)
        val form = model?.form ?: initialForm
        val now = Clock.System.now().epochSeconds
        val local = connection.localTime()
        val store = connection.batteryHistory(device.address)
        val samples = store?.samples(now).orEmpty()
        val parts = mutableListOf<Widget>(
            Split(
                Column(
                    listOf(
                        Label(s.text("battery"), theme.title),
                        Label(
                            model?.names?.firstOrNull()?.takeIf { it != device.shownName }
                                ?.let { device.shownName + " · " + it } ?: device.shownName,
                            theme.small, theme.secondaryText,
                        ),
                    ),
                    2f,
                ),
                Button("✕", "battery_close") { close() },
                44f,
            ),
        )

        val current = mutableListOf<Widget>(Label(s.text("battery"), theme.labelFont, theme.label, caps = true))
        for (part in BatteryParts.of(form)) current += partRow(form, part, state, store, now, local)
        parts += Panel(Column(current, 12f))

        val shown = samples.filter { it.epochSeconds >= now - rangeDays * 86_400L }
        val history = mutableListOf<Widget>(
            Label(s.text("battery_history_title"), theme.labelFont, theme.label, caps = true),
            segmented(
                "battery_range",
                listOf(s.text("battery_history_24h"), s.text("battery_history_7d")),
                if (rangeDays == 1) 0 else 1,
                primary = false,
                perRow = 2,
            ) {
                rangeDays = if (it == 0) 1 else 7
                picked = null
                changed()
            },
        )
        if (shown.count { it.left != null || it.right != null || it.case != null } < 2) {
            history += Label(s.text("battery_history_empty_title"), theme.heading)
            history += note(s.text("battery_history_empty"))
        } else {
            history += BatteryGraph(shown, now, rangeDays, theme, BatteryParts.of(form)) { part, sample ->
                picked = part to sample
                changed()
            }
            history += Row(
                BatteryParts.of(form).map { part ->
                    Row(
                        listOf(
                            LegendDot(partColor(part, theme)),
                            Label(s.text(partTitleKey(form, part)), theme.small),
                        ),
                        6f,
                        weights = listOf(0.18f, 1f),
                    ) as Widget
                },
                16f,
            )
            history += note("0% · 25% · 50% · 75% · 100%")
            history += note(axisLabel(s, now, rangeDays, local))
            picked?.let { (part, sample) ->
                val percent = sample.percent(part)
                if (percent != null) {
                    history += Label(
                        s.text("battery_graph_point", s.text(partTitleKey(form, part)), s.text("percent", percent)),
                        theme.body,
                        partColor(part, theme),
                    )
                    history += note(pointTimeText(s, sample.epochSeconds, now, local))
                }
            }
        }
        parts += Panel(Column(history, 12f))

        val currentMonth = local?.let { BatteryMonths.key(it.year, it.month) } ?: BatteryMonths.utcKey(now)
        val monthlyRows = mutableListOf<Widget>(
            Label(s.text("battery_monthly_title"), theme.labelFont, theme.label, caps = true),
        )
        var anyTrend = false
        for (part in BatteryParts.of(form)) {
            val trend = store?.monthlyTrend(part, currentMonth)
            val partName = s.text(partTitleKey(form, part))
            trend?.current?.drainPerHour?.let {
                monthlyRows += note(s.text("battery_monthly_drain", partName, BatteryEstimates.rounded(it)))
            }
            trend?.current?.chargePerHour?.let {
                monthlyRows += note(s.text("battery_monthly_charge", partName, BatteryEstimates.rounded(it)))
            }
            val change = trend?.drainChangePercent
            if (change != null) {
                anyTrend = true
                monthlyRows += note(when {
                    change > 2 -> s.text("battery_monthly_trend_faster", change)
                    change < -2 -> s.text("battery_monthly_trend_slower", -change)
                    else -> s.text("battery_monthly_trend_same")
                })
            }
        }
        if (!anyTrend) monthlyRows += note(s.text("battery_monthly_learning"))
        parts += Panel(Column(monthlyRows, 10f))

        // The estimate and the low alert are about the case, so they only show for earbuds, which have one.
        if (form != Form.EARBUDS) return Column(parts, 16f)
        val estimate = BatteryEstimates.estimate(samples, now)
        val estimateRows = mutableListOf<Widget>(
            Label(s.text("battery_estimate_title"), theme.labelFont, theme.label, caps = true),
        )
        if (estimate.chargesRemaining == null && estimate.daysToEmpty == null) {
            estimateRows += Label(s.text("battery_estimate_none"))
            estimateRows += note(s.text("battery_estimate_none_note"))
        } else {
            estimate.chargesRemaining?.let {
                estimateRows += Label(s.text("battery_estimate_charges", BatteryEstimates.rounded(it)))
            }
            estimate.daysToEmpty?.let {
                estimateRows += Label(s.text("battery_estimate_days", BatteryEstimates.rounded(it)))
            }
            estimateRows += note(s.text("battery_estimate_honest"))
        }
        parts += Panel(Column(estimateRows, 10f))

        val alertRows = mutableListOf<Widget>(
            Label(s.text("battery_alert_title"), theme.labelFont, theme.label, caps = true),
            switchRow(
                "battery_alert",
                Column(
                    listOf(
                        Label(s.text("battery_alert_switch")),
                        Label(s.text("battery_alert_note"), theme.small, theme.secondaryText),
                    ),
                    2f,
                ),
                alert.enabled,
            ) { saveAlert(alert.copy(enabled = it)) },
        )
        if (alert.enabled) {
            alertRows += Label(s.text("battery_alert_at"), theme.labelFont, theme.label, caps = true)
            alertRows += segmented(
                "battery_threshold",
                BatteryHistoryStore.THRESHOLDS.map { s.text("percent", it) },
                BatteryHistoryStore.THRESHOLDS.indexOf(alert.threshold).takeIf { it >= 0 },
                primary = false,
                perRow = BatteryHistoryStore.THRESHOLDS.size,
            ) { saveAlert(alert.copy(threshold = BatteryHistoryStore.THRESHOLDS[it])) }
        }
        alertRows += note(s.text("battery_alert_limit"))
        parts += Panel(Column(alertRows, 10f))

        return Column(parts, 16f)
    }

    private fun partRow(
        form: Form,
        part: BatteryPart,
        state: EarbudState,
        store: BatteryHistoryStore?,
        now: Long,
        local: LocalTime?,
    ): Widget {
        val command = when (part) {
            BatteryPart.LEFT -> Command.BATTERY_LEFT
            BatteryPart.RIGHT -> Command.BATTERY_RIGHT
            BatteryPart.CASE -> Command.BATTERY_CASE
        }
        val reading = state.battery(command)
        val percent = reading?.percent
        val last = store?.lastReading(part, now)
        val shownPercent = percent ?: last?.percent(part)
        val charging = if (percent != null) reading?.charging else last?.charging(part)
        val name = s.text(partTitleKey(form, part))
        val title = if (charging == true) name + "  ⚡ " + s.text("battery_charging") else name
        return Column(
            listOf(
                Split(
                    Label(title, color = if (charging == true) theme.accent else theme.text),
                    Label(
                        shownPercent?.let { s.text("percent", it) } ?: s.text("battery_no_reading"),
                        theme.heading,
                        align = Align.END,
                    ),
                    120f,
                ),
                LevelBar(shownPercent?.let { it / 100f }, warnWhenLow = true),
                forecastNote(part, store, now, charging, local),
                note(lastReadingText(s, last?.epochSeconds, now, local)),
            ),
            6f,
        )
    }
    private fun forecastNote(part: BatteryPart, store: BatteryHistoryStore?, now: Long, charging: Boolean?, local: LocalTime?): Widget {
        val month = local?.let { BatteryMonths.key(it.year, it.month) } ?: BatteryMonths.utcKey(now)
        val forecast = store?.let { BatteryEstimates.forecast(it.samples(now), part, now, it.monthlySummaries(), month) }
        val minutes = if (charging == true) forecast?.minutesToFull else forecast?.minutesToEmpty
        if (minutes == null) return note(s.text("battery_forecast_learning"))
        val duration = when {
            minutes < 60 -> s.text("battery_forecast_minutes", minutes)
            minutes % 60 == 0 -> s.text("battery_forecast_hours", minutes / 60)
            else -> s.text("battery_forecast_hours_minutes", minutes / 60, minutes % 60)
        }
        return note(s.text(if (charging == true) "battery_forecast_full" else "battery_forecast_empty", duration))
    }
}

/** A part's name: the single battery of headphones or a speaker is named for the product, not for a side. */
private fun partTitleKey(form: Form, part: BatteryPart): String = when (form) {
    Form.HEADPHONES -> "headphones"
    Form.SPEAKER -> "speaker"
    Form.EARBUDS -> partNameKey(part)
}

private fun partNameKey(part: BatteryPart): String = when (part) {
    BatteryPart.LEFT -> "left"
    BatteryPart.RIGHT -> "right"
    BatteryPart.CASE -> "case_label"
}

private fun partColor(part: BatteryPart, theme: Theme): Int = when (part) {
    BatteryPart.LEFT -> theme.accent
    BatteryPart.RIGHT -> theme.label
    BatteryPart.CASE -> theme.secondaryText
}

private class LegendDot(private val color: Int) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 12f

    override fun draw(ctx: Ctx) {
        ctx.canvas.fillCircle(x + 5f, y + h / 2f, 5f, color)
    }
}

/**
 * One line per battery part over the chosen range. A stretch with no reading stays empty: segments
 * break where the gap passes two hours in the day view and twelve in the week view, so
 * the graph never joins distant points as if the reading had been continuous. Pressing
 * near a point picks it, and the page names it under the graph.
 */
private class BatteryGraph(
    private val samples: List<BatterySample>,
    private val now: Long,
    private val rangeDays: Int,
    private val theme: Theme,
    private val parts: List<BatteryPart>,
    private val onPick: (BatteryPart, BatterySample) -> Unit,
) : Clickable("battery_graph", true, {}) {
    override fun measure(ctx: Ctx, width: Float) = 180f

    override fun press(px: Float, py: Float) {
        val start = now - rangeDays * 86_400L
        val span = (rangeDays * 86_400L).toFloat()
        var best: Pair<BatteryPart, BatterySample>? = null
        var bestDistance = Float.MAX_VALUE
        for (part in parts) {
            for (sample in samples) {
                val percent = sample.percent(part) ?: continue
                val gx = x + (sample.epochSeconds - start) / span * w
                val gy = y + h * (1f - percent / 100f)
                val distance = abs(px - gx) + abs(py - gy)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = part to sample
                }
            }
        }
        best?.let { onPick(it.first, it.second) }
    }

    override fun draw(ctx: Ctx) {
        val c = ctx.canvas
        val start = now - rangeDays * 86_400L
        val span = (rangeDays * 86_400L).toFloat()
        for (grid in 0..4) {
            val gy = y + h * grid / 4f
            c.line(x, gy, x + w, gy, theme.hairline, 1f)
        }
        val maxGap = if (rangeDays == 1) 2L * 3600 else 12L * 3600
        for (part in parts) {
            val points = samples.mapNotNull { sample ->
                sample.percent(part)?.let { sample.epochSeconds to it }
            }
            fun gx(epoch: Long) = x + (epoch - start) / span * w
            fun gy(percent: Int) = y + h * (1f - percent / 100f)
            for ((a, b) in points.zipWithNext()) {
                if (b.first - a.first > maxGap) continue
                c.line(gx(a.first), gy(a.second), gx(b.first), gy(b.second), partColor(part, theme), 2.5f)
            }
            for (point in points) {
                c.fillCircle(gx(point.first), gy(point.second), 3f, partColor(part, theme))
            }
        }
    }
}

/** The last reading line the card and the page share, in the preview's words. */
internal fun lastReadingText(s: DesktopStrings, epochSeconds: Long?, now: Long, local: LocalTime?): String {
    if (epochSeconds == null) return s.text("battery_last_reading_none")
    val age = (now - epochSeconds).coerceAtLeast(0)
    val offset = localOffsetSeconds(local, now)
    return when {
        offset != null && localDay(epochSeconds + offset) == localDay(now + offset) ->
            s.text("battery_last_reading_today", clockText(epochSeconds + offset))
        age >= 3600 -> s.text("battery_last_reading_hours", (age / 3600).toInt())
        else -> s.text("battery_last_reading_minutes", (age / 60).toInt().coerceAtLeast(1))
    }
}

private fun pointTimeText(s: DesktopStrings, epochSeconds: Long, now: Long, local: LocalTime?): String {
    val offset = localOffsetSeconds(local, now)
    if (offset != null && localDay(epochSeconds + offset) == localDay(now + offset)) {
        return s.text("battery_graph_point_today", clockText(epochSeconds + offset))
    }
    val age = (now - epochSeconds).coerceAtLeast(0)
    return if (age >= 3600) {
        s.text("battery_last_reading_hours", (age / 3600).toInt())
    } else {
        s.text("battery_last_reading_minutes", (age / 60).toInt().coerceAtLeast(1))
    }
}

private fun axisLabel(s: DesktopStrings, now: Long, rangeDays: Int, local: LocalTime?): String {
    val offset = localOffsetSeconds(local, now) ?: 0L
    val start = now - rangeDays * 86_400L + offset
    val end = now + offset
    return if (rangeDays == 1) {
        clockText(start) + " · " + clockText(end)
    } else {
        weekdayText(s, start) + " · " + weekdayText(s, end)
    }
}

private fun weekdayText(s: DesktopStrings, localEpochSeconds: Long): String {
    val keys = listOf(
        "setting_baseus_alarm_sunday",
        "setting_baseus_alarm_monday",
        "setting_baseus_alarm_tuesday",
        "setting_baseus_alarm_wednesday",
        "setting_baseus_alarm_thursday",
        "setting_baseus_alarm_friday",
        "setting_baseus_alarm_saturday",
    )
    val day = localDay(localEpochSeconds)
    val weekday = ((day + 4) % 7 + 7) % 7
    return s.text(keys[weekday.toInt()]).take(3)
}

private fun localDay(localEpochSeconds: Long): Long = floorDiv(localEpochSeconds, 86_400L)

private fun clockText(localEpochSeconds: Long): String {
    val daySeconds = floorMod(localEpochSeconds, 86_400L)
    val hour = daySeconds / 3600
    val minute = daySeconds % 3600 / 60
    return hour.toString().padStart(2, '0') + ":" + minute.toString().padStart(2, '0')
}

/**
 * The system's offset from UTC in seconds, from its local clock against [now]. Rounded
 * to the minute, since the two readings are taken a moment apart.
 */
private fun localOffsetSeconds(local: LocalTime?, now: Long): Long? {
    if (local == null) return null
    val naive = daysFromCivil(local.year, local.month, local.day) * 86_400L +
        local.hour * 3600L + local.minute * 60L + local.second
    val raw = naive - now
    return (raw + if (raw >= 0) 30 else -30) / 60 * 60
}

/** Days since 1970-01-01 for a civil date (Howard Hinnant's algorithm). */
private fun daysFromCivil(yearIn: Int, month: Int, day: Int): Long {
    val year = if (month <= 2) yearIn - 1 else yearIn
    val era = floorDiv(year.toLong(), 400L).toInt()
    val yearOfEra = year - era * 400
    val monthPrime = if (month > 2) month - 3 else month + 9
    val dayOfYear = (153 * monthPrime + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097L + dayOfEra - 719468L
}

private fun floorDiv(a: Long, b: Long): Long {
    val q = a / b
    return if (a % b != 0L && (a < 0) != (b < 0)) q - 1 else q
}

private fun floorMod(a: Long, b: Long): Long {
    val r = a % b
    return if (r != 0L && (r < 0) != (b < 0)) r + b else r
}
