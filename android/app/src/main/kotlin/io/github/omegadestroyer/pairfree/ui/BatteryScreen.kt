package io.github.omegadestroyer.pairfree.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.BatteryAlertSettings
import io.github.omegadestroyer.pairfree.bluetooth.BatteryEstimates
import io.github.omegadestroyer.pairfree.bluetooth.BatteryHistoryStore
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.BatteryParts
import io.github.omegadestroyer.pairfree.bluetooth.BatterySample
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.ui.theme.Look
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * The battery screen behind the battery card (the approved preview, section 3): the
 * current reading with charging and last reading, the 24 hour and 7 day history graph
 * with honest gaps, the case estimate and the low case alert. The history is the one
 * this phone read; the desktop keeps its own.
 */
@Composable
internal fun BatteryScreen(
    device: Paired,
    state: EarbudState,
    connection: EarbudsConnection,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    // The last reading must keep up while this screen is open, even when the
    // percent does not change and the state flow stays quiet.
    var now by remember(device.address) { mutableStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(device.address) {
        while (true) {
            delay(30_000L)
            now = System.currentTimeMillis() / 1000
        }
    }
    val store = remember(device.address) { connection.batteryHistory(device.address) }
    val samples = remember(device.address, state, now) { store?.samples(now).orEmpty() }
    var rangeDays by remember(device.address) { mutableStateOf(1) }
    var picked by remember(device.address) { mutableStateOf<Pair<BatteryPart, BatterySample>?>(null) }
    var alert by remember(device.address) { mutableStateOf(connection.batteryAlertSettings(device.address)) }
    val context = LocalContext.current
    // Turning the alert on asks for notification permission first, as the preview
    // has it. The choice is only saved once Android grants it, so the switch never
    // sits on with no way to announce. It starts off, with a 20 percent limit,
    // from BatteryAlertSettings until the user turns it on here.
    val pendingAlert = remember(device.address) { mutableStateOf<BatteryAlertSettings?>(null) }
    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingAlert.value
        pendingAlert.value = null
        if (granted && pending != null) {
            alert = pending
            connection.setBatteryAlert(device.address, pending)
        }
    }
    var askNotifyPermission by remember(device.address) { mutableStateOf(false) }
    // Earbuds have left, right and case; headphones and speakers have one battery and
    // no case estimate or low case alert (BatteryParts, by the model's form).
    val form = remember(device, state.firmware?.code, state.firmware?.text) { modelOf(device, state)?.form }
    val reported = buildSet {
        if (state.supports(Command.BATTERY_LEFT)) add(BatteryPart.LEFT)
        if (state.supports(Command.BATTERY_RIGHT)) add(BatteryPart.RIGHT)
        if (state.supports(Command.BATTERY_CASE)) add(BatteryPart.CASE)
        for (sample in samples) for (part in BatteryPart.entries) if (sample.percent(part) != null) add(part)
    }
    val parts = BatteryParts.shown(form, reported).ifEmpty { listOf(BatteryPart.LEFT) }

    fun saveAlert(next: BatteryAlertSettings) {
        if (
            next.enabled && !alert.enabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingAlert.value = next
            askNotifyPermission = true
            return
        }
        alert = next
        connection.setBatteryAlert(device.address, next)
    }

    if (askNotifyPermission) {
        AppDialog(
            stringResource(R.string.battery_alert_permission_title),
            onDismiss = {
                askNotifyPermission = false
                pendingAlert.value = null
            },
        ) {
            Text(
                stringResource(R.string.battery_alert_permission_body),
                color = Look.colors.secondaryText,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(
                    stringResource(R.string.battery_alert_permission_not_now),
                    {
                        askNotifyPermission = false
                        pendingAlert.value = null
                    },
                    Modifier.weight(1f),
                )
                AppButton(
                    stringResource(R.string.battery_alert_permission_continue),
                    {
                        askNotifyPermission = false
                        notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }

    TabContent {
        SoninHeader()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.battery), style = Look.type.title)
                Label(device.shownName)
            }
            AppButton(stringResource(R.string.close), onClose)
        }

        Panel {
            Label(stringResource(R.string.battery))
            for (part in parts) {
                BatteryPartRow(part, state, store, now, form)
            }
        }

        Panel {
            Label(stringResource(R.string.battery_history_title))
            Segmented(
                listOf(1, 7),
                rangeDays,
                { stringResource(if (it == 1) R.string.battery_history_24h else R.string.battery_history_7d) },
                {
                    rangeDays = it
                    picked = null
                },
                primary = false,
            )
            val shown = samples.filter { it.epochSeconds >= now - rangeDays * 86_400L }
            if (shown.count { sample -> parts.any { sample.percent(it) != null } } < 2) {
                Text(stringResource(R.string.battery_history_empty_title), style = Look.type.heading)
                Text(stringResource(R.string.battery_history_empty), style = Look.type.small, color = Look.colors.secondaryText)
            } else {
                BatteryGraph(shown, now, rangeDays, parts) { part, sample -> picked = part to sample }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (part in parts) {
                        LegendDot(
                            partColor(part),
                            stringResource(when (part) {
                                BatteryPart.LEFT -> when (form) {
                                    Form.HEADPHONES -> R.string.headphones
                                    Form.SPEAKER -> R.string.speaker
                                    else -> R.string.left
                                }
                                BatteryPart.RIGHT -> R.string.right
                                BatteryPart.CASE -> R.string.case_label
                            }),
                        )
                    }
                }
                Text("0% · 25% · 50% · 75% · 100%", style = Look.type.small, color = Look.colors.secondaryText)
                Text(axisLabel(now, rangeDays), style = Look.type.small, color = Look.colors.secondaryText)
                picked?.let { (part, sample) ->
                    val percent = sample.percent(part)
                    if (percent != null) {
                        Text(
                            stringResource(
                                R.string.battery_graph_point,
                                stringResource(
                                    when (part) {
                                        BatteryPart.LEFT -> when (form) {
                                            Form.HEADPHONES -> R.string.headphones
                                            Form.SPEAKER -> R.string.speaker
                                            else -> R.string.left
                                        }
                                        BatteryPart.RIGHT -> R.string.right
                                        BatteryPart.CASE -> R.string.case_label
                                    },
                                ),
                                stringResource(R.string.percent, percent),
                            ),
                            color = partColor(part),
                        )
                        Text(
                            pointTimeText(sample.epochSeconds, now),
                            style = Look.type.small,
                            color = Look.colors.secondaryText,
                        )
                    }
                }
            }
        }

        Panel {
            Label(stringResource(R.string.battery_monthly_title))
            val today = LocalDate.now()
            val currentMonth = BatteryMonths.key(today.year, today.monthValue)
            var anyTrend = false
            for (part in parts) {
                val trend = store?.monthlyTrend(part, currentMonth)
                val partName = stringResource(when (part) {
                    BatteryPart.LEFT -> when (form) {
                        Form.HEADPHONES -> R.string.headphones
                        Form.SPEAKER -> R.string.speaker
                        else -> R.string.left
                    }
                    BatteryPart.RIGHT -> R.string.right
                    BatteryPart.CASE -> R.string.case_label
                })
                trend?.current?.drainPerHour?.let {
                    Text(stringResource(R.string.battery_monthly_drain, partName, BatteryEstimates.rounded(it)), style = Look.type.small, color = Look.colors.secondaryText)
                }
                trend?.current?.chargePerHour?.let {
                    Text(stringResource(R.string.battery_monthly_charge, partName, BatteryEstimates.rounded(it)), style = Look.type.small, color = Look.colors.secondaryText)
                }
                val change = trend?.drainChangePercent
                if (change != null) {
                    anyTrend = true
                    Text(
                        when {
                            change > 2 -> stringResource(R.string.battery_monthly_trend_faster, change)
                            change < -2 -> stringResource(R.string.battery_monthly_trend_slower, -change)
                            else -> stringResource(R.string.battery_monthly_trend_same)
                        },
                        style = Look.type.small,
                        color = Look.colors.secondaryText,
                    )
                }
            }
            if (!anyTrend) {
                Text(stringResource(R.string.battery_monthly_learning), style = Look.type.small, color = Look.colors.secondaryText)
            }
        }

        // The estimate and the low alert are about the case: only earbuds have one.
        if (BatteryPart.CASE in parts) {
            Panel {
                Label(stringResource(R.string.battery_estimate_title))
                val estimate = remember(samples, now) { BatteryEstimates.estimate(samples, now) }
                if (estimate.chargesRemaining == null && estimate.daysToEmpty == null) {
                    Text(stringResource(R.string.battery_estimate_none))
                    Text(stringResource(R.string.battery_estimate_none_note), style = Look.type.small, color = Look.colors.secondaryText)
                } else {
                    estimate.chargesRemaining?.let {
                        Text(stringResource(R.string.battery_estimate_charges, BatteryEstimates.rounded(it)))
                    }
                    estimate.daysToEmpty?.let {
                        Text(stringResource(R.string.battery_estimate_days, BatteryEstimates.rounded(it)))
                    }
                    Text(stringResource(R.string.battery_estimate_honest), style = Look.type.small, color = Look.colors.secondaryText)
                }
            }

            Panel {
                Label(stringResource(R.string.battery_alert_title))
                SwitchRow(
                    title = stringResource(R.string.battery_alert_switch),
                    on = alert.enabled,
                    onChange = { saveAlert(alert.copy(enabled = it)) },
                )
                Text(stringResource(R.string.battery_alert_note), style = Look.type.small, color = Look.colors.secondaryText)
                if (alert.enabled) {
                    Label(stringResource(R.string.battery_alert_at))
                    Segmented(
                        BatteryHistoryStore.THRESHOLDS,
                        alert.threshold,
                        { stringResource(R.string.percent, it) },
                        { saveAlert(alert.copy(threshold = it)) },
                        primary = false,
                    )
                }
                Text(stringResource(R.string.battery_alert_limit), style = Look.type.small, color = Look.colors.secondaryText)
            }
        }
    }
}

@Composable
private fun BatteryPartRow(part: BatteryPart, state: EarbudState, store: BatteryHistoryStore?, now: Long, form: Form? = null) {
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(when (part) {
                    BatteryPart.LEFT -> when (form) {
                        Form.HEADPHONES -> R.string.headphones
                        Form.SPEAKER -> R.string.speaker
                        else -> R.string.left
                    }
                    BatteryPart.RIGHT -> R.string.right
                    BatteryPart.CASE -> R.string.case_label
                }),
                Modifier.weight(1f),
            )
            if (charging == true) {
                Text("⚡ " + stringResource(R.string.battery_charging), style = Look.type.small, color = Look.colors.accent)
            }
            Text(
                shownPercent?.let { stringResource(R.string.percent, it) } ?: stringResource(R.string.battery_no_reading),
                style = Look.type.heading,
            )
        }
        LevelBar(shownPercent)
        val forecast = remember(store, part, now, shownPercent, charging) {
            store?.let {
                val today = LocalDate.now()
                BatteryEstimates.forecast(
                    it.samples(now), part, now, it.monthlySummaries(),
                    BatteryMonths.key(today.year, today.monthValue),
                )
            }
        }
        val forecastMinutes = if (charging == true) forecast?.minutesToFull else forecast?.minutesToEmpty
        Text(
            if (forecastMinutes != null) {
                stringResource(
                    if (charging == true) R.string.battery_forecast_full else R.string.battery_forecast_empty,
                    forecastDuration(forecastMinutes),
                )
            } else {
                stringResource(R.string.battery_forecast_learning)
            },
            style = Look.type.small,
            color = Look.colors.secondaryText,
        )
        Text(lastReadingText(last?.epochSeconds, now), style = Look.type.small, color = Look.colors.secondaryText)
    }
}

@Composable
internal fun lastReadingText(epochSeconds: Long?, now: Long): String {
    if (epochSeconds == null) return stringResource(R.string.battery_last_reading_none)
    val resources = LocalResources.current
    val age = (now - epochSeconds).coerceAtLeast(0)
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate()
    return when {
        date == LocalDate.now(zone) -> {
            val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochSecond(epochSeconds).atZone(zone))
            resources.getString(R.string.battery_last_reading_today, time)
        }
        age >= 3600 -> resources.getString(R.string.battery_last_reading_hours, (age / 3600).toInt())
        else -> resources.getString(R.string.battery_last_reading_minutes, (age / 60).toInt().coerceAtLeast(1))
    }
}

@Composable
private fun partColor(part: BatteryPart): Color = when (part) {
    BatteryPart.LEFT -> Look.colors.accent
    BatteryPart.RIGHT -> Look.colors.label
    BatteryPart.CASE -> Look.colors.secondaryText
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = Look.type.small)
    }
}

/**
 * One line per battery part over the chosen range. A stretch with no reading stays empty: segments
 * break where the gap passes two hours in the day view and twelve in the week view, so
 * the graph never joins distant points as if the reading had been continuous.
 */
@Composable
private fun BatteryGraph(
    samples: List<BatterySample>,
    now: Long,
    rangeDays: Int,
    parts: List<BatteryPart>,
    onPick: (BatteryPart, BatterySample) -> Unit,
) {
    val colors = parts.associateWith { partColor(it) }
    val hairline = Look.colors.hairline
    val description = stringResource(R.string.battery_history_title)
    Canvas(
        Modifier.fillMaxWidth().height(180.dp)
            .semantics { contentDescription = description }
            .pointerInput(samples, now, rangeDays, parts) {
                detectTapGestures { tap ->
                    val start = now - rangeDays * 86_400L
                    val span = (rangeDays * 86_400L).toFloat()
                    var best: Pair<BatteryPart, BatterySample>? = null
                    var bestDistance = Float.MAX_VALUE
                    for (part in parts) {
                        for (sample in samples) {
                            val percent = sample.percent(part) ?: continue
                            val x = (sample.epochSeconds - start) / span * size.width
                            val y = size.height * (1f - percent / 100f)
                            val distance = abs(tap.x - x) + abs(tap.y - y)
                            if (distance < bestDistance) {
                                bestDistance = distance
                                best = part to sample
                            }
                        }
                    }
                    best?.let { onPick(it.first, it.second) }
                }
            },
    ) {
        val start = now - rangeDays * 86_400L
        val span = (rangeDays * 86_400L).toFloat()
        for (grid in 0..4) {
            val y = size.height * grid / 4f
            drawLine(hairline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        val maxGap = if (rangeDays == 1) 2L * 3600 else 12L * 3600
        for (part in parts) {
            val points = samples.mapNotNull { sample ->
                sample.percent(part)?.let { sample.epochSeconds to it }
            }
            for ((a, b) in points.zipWithNext()) {
                if (b.first - a.first > maxGap) continue
                fun at(point: Pair<Long, Int>) = Offset(
                    x = (point.first - start) / span * size.width,
                    y = size.height * (1f - point.second / 100f),
                )
                drawLine(colors.getValue(part), at(a), at(b), strokeWidth = 3f, cap = StrokeCap.Round)
            }
            for (point in points) {
                drawCircle(
                    colors.getValue(part),
                    radius = 3f,
                    center = Offset(
                        x = (point.first - start) / span * size.width,
                        y = size.height * (1f - point.second / 100f),
                    ),
                )
            }
        }
    }
}

@Composable
private fun pointTimeText(epochSeconds: Long, now: Long): String {
    val resources = LocalResources.current
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate()
    return if (date == LocalDate.now(zone)) {
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .format(Instant.ofEpochSecond(epochSeconds).atZone(zone))
        resources.getString(R.string.battery_graph_point_today, time)
    } else {
        lastReadingText(epochSeconds, now)
    }
}

private fun axisLabel(now: Long, rangeDays: Int): String {
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochSecond(now - rangeDays * 86_400L).atZone(zone)
    val end = Instant.ofEpochSecond(now).atZone(zone)
    return if (rangeDays == 1) {
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        time.format(start) + " · " + time.format(end)
    } else {
        val locale = Locale.getDefault()
        start.dayOfWeek.getDisplayName(JavaTextStyle.SHORT, locale) + " · " +
            end.dayOfWeek.getDisplayName(JavaTextStyle.SHORT, locale)
    }
}


@Composable
private fun forecastDuration(minutes: Int): String = when {
    minutes < 60 -> stringResource(R.string.battery_forecast_minutes, minutes)
    minutes % 60 == 0 -> stringResource(R.string.battery_forecast_hours, minutes / 60)
    else -> stringResource(R.string.battery_forecast_hours_minutes, minutes / 60, minutes % 60)
}
