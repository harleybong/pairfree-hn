package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Value
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BatteryHistoryTest {
    private class MapStore(val map: MutableMap<String, String> = mutableMapOf()) : TextStore {
        val puts = mutableMapOf<String, Int>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            puts[key] = (puts[key] ?: 0) + 1
            map[key] = value
        }
    }

    private fun state(left: Int?, right: Int?, case: Int?, caseCharging: Boolean? = null): EarbudState {
        val charging = caseCharging?.let { mapOf(Command.BATTERY_CASE to it) }.orEmpty()
        return EarbudState(
            values = mapOf(
                Command.BATTERY_LEFT to Value.Number(left),
                Command.BATTERY_RIGHT to Value.Number(right),
                Command.BATTERY_CASE to Value.Number(case),
            ),
            batteryCharging = charging,
        )
    }

    @Test fun recordsChangesRepeatsSteadyAndPrunesOld() {
        val store = BatteryHistoryStore(MapStore(), "AA")
        val t0 = 1_000_000L
        store.record(state(70, 30, 65), t0)
        store.record(state(70, 30, 65), t0 + 60)
        store.record(state(70, 30, 65), t0 + 15 * 60)
        store.record(state(65, 30, 60, caseCharging = true), t0 + 16 * 60)
        val samples = store.samples(t0 + 16 * 60)
        assertEquals(3, samples.size)
        assertEquals(true, samples.last().caseCharging)
        assertEquals(t0 + 16 * 60, store.lastReading(BatteryPart.CASE, t0 + 16 * 60)?.epochSeconds)
        assertTrue(store.samples(t0 + 8L * 24 * 60 * 60).isEmpty())
    }

    @Test fun steadyReadingRepeatsOnTheForegroundCadence() {
        val store = BatteryHistoryStore(MapStore(), "AA")
        val t0 = 4_000_000L
        store.record(state(70, 30, 65), t0, repeatSeconds = 60)
        // Hidden cadence: a steady reading a minute later is not kept again.
        store.record(state(70, 30, 65), t0 + 60)
        assertEquals(1, store.samples(t0 + 60).size)
        // On view, the same steady reading a minute on is the new last reading.
        store.record(state(70, 30, 65), t0 + 60, repeatSeconds = 60)
        assertEquals(2, store.samples(t0 + 60).size)
        assertEquals(t0 + 60, store.lastReading(BatteryPart.CASE, t0 + 60)?.epochSeconds)
    }

    @Test fun lowAlertFiresOnceAndRearmsAboveTheLimit() {
        val store = BatteryHistoryStore(MapStore(), "AA")
        assertEquals(BatteryAlertSettings(enabled = false, threshold = 20), store.settings())
        store.saveSettings(BatteryAlertSettings(enabled = true, threshold = 20))
        val t0 = 2_000_000L
        assertNull(store.record(state(70, 70, 25), t0))
        assertEquals(20, store.record(state(70, 70, 20), t0 + 3600))
        assertNull(store.record(state(70, 70, 20), t0 + 7200))
        assertEquals(10, store.record(state(70, 70, 10), t0 + 10800))
        assertNull(store.record(state(70, 70, 80), t0 + 14400))
        assertEquals(15, store.record(state(70, 70, 15), t0 + 18000))
        store.saveSettings(BatteryAlertSettings(enabled = false, threshold = 30))
        assertNull(store.record(state(70, 70, 90), t0 + 21600))
        assertNull(store.record(state(70, 70, 20), t0 + 25200))
    }

    @Test fun alertStateIsOnlyWrittenWhenItsFieldsChange() {
        val backing = MapStore()
        val store = BatteryHistoryStore(backing, "AA")
        val alertKey = "battery_alert_AA"
        val t0 = 3_000_000L

        // The preview default needs no write at all: off, with a 20 percent limit.
        assertEquals(BatteryAlertSettings(enabled = false, threshold = 20), store.settings())
        assertNull(store.record(state(70, 70, 10), t0))
        assertEquals(0, backing.puts[alertKey] ?: 0)

        store.saveSettings(BatteryAlertSettings(enabled = true, threshold = 20))
        assertEquals(1, backing.puts[alertKey])
        store.saveSettings(BatteryAlertSettings(enabled = true, threshold = 20))
        assertEquals(1, backing.puts[alertKey])

        // Above the limit while already armed, then the same low reading again:
        // neither changes alerted or armed, so neither writes the alert fields.
        assertNull(store.record(state(70, 70, 25), t0 + 3600))
        assertEquals(20, store.record(state(70, 70, 20), t0 + 7200))
        assertEquals(2, backing.puts[alertKey])
        assertNull(store.record(state(70, 70, 20), t0 + 10800))
        assertNull(store.record(state(70, 70, 15), t0 + 14400))
        assertEquals(2, backing.puts[alertKey])

        // A much lower reading fires again, and rising above the limit rearms.
        assertEquals(10, store.record(state(70, 70, 10), t0 + 18000))
        assertEquals(3, backing.puts[alertKey])
        assertNull(store.record(state(70, 70, 80), t0 + 21600))
        assertEquals(4, backing.puts[alertKey])
        assertNull(store.record(state(70, 70, 80), t0 + 25200))
        assertEquals(4, backing.puts[alertKey])
    }

    @Test fun estimateNeedsObservedDrainAndCharges() {
        val day = 86_400L
        val thin = listOf(BatterySample(0, case = 80), BatterySample(day, case = 70))
        assertEquals(BatteryEstimate(), BatteryEstimates.estimate(thin, day))
        val samples = listOf(
            BatterySample(0, left = 20, right = 20, case = 100),
            BatterySample(day / 2, left = 100, right = 100, case = 75),
            BatterySample(day, left = 20, right = 20, case = 75),
            BatterySample(day + day / 2, left = 100, right = 100, case = 50),
            BatterySample(2 * day, left = 60, right = 60, case = 50),
        )
        val estimate = BatteryEstimates.estimate(samples, 2 * day)
        assertEquals(2.0, estimate.chargesRemaining)
        assertTrue((estimate.daysToEmpty ?: 0.0) > 0.0)
    }

    @Test fun monthlySummaryPersistsTrendAndRecalibratesForecast() {
        val backing = MapStore()
        val store = BatteryHistoryStore(backing, "AA")
        val january = BatteryMonths.key(2026, 1)
        val february = BatteryMonths.key(2026, 2)
        val hour = 3600L
        // January: left drains 10 points in one hour. February: 20 points in one hour.
        store.record(state(90, 90, 90), 0, january)
        store.record(state(80, 90, 90), hour, january)
        store.record(state(90, 90, 90), 2 * hour, february)
        store.record(state(70, 90, 90), 3 * hour, february)
        val trend = store.monthlyTrend(BatteryPart.LEFT, february)
        assertEquals(10.0, trend.previous?.drainPerHour)
        assertEquals(20.0, trend.current?.drainPerHour)
        assertEquals(100, trend.drainChangePercent)
        // The short history can be pruned without losing the monthly summary.
        assertTrue(store.samples(30L * 24 * 3600).isEmpty())
        assertEquals(20.0, store.monthlySummary(BatteryPart.LEFT, february)?.drainPerHour)
        // Thin short history falls back to the monthly pace: 70 percent at 20 per hour.
        val thin = listOf(BatterySample(3 * hour, left = 70, leftCharging = false))
        val forecast = BatteryEstimates.forecast(thin, BatteryPart.LEFT, 3 * hour, store.monthlySummaries(), february)
        assertEquals(210, forecast.minutesToEmpty)
        // A new month with no summary yet recalibrates from last month instead of blanking.
        val march = BatteryMonths.key(2026, 3)
        val recalibrated = BatteryEstimates.forecast(thin, BatteryPart.LEFT, 3 * hour, store.monthlySummaries(), march)
        assertEquals(210, recalibrated.minutesToEmpty)
        assertEquals(january, BatteryMonths.utcKey(1_767_225_600L)) // 2026-01-01 UTC
    }

    @Test fun forecastLearnsDrainAndChargePacePerPart() {
        val hour = 3600L
        // Left drains 20 points in 2 hours, then charges 40 points in 1 hour to 80.
        val samples = listOf(
            BatterySample(0, left = 60, leftCharging = false),
            BatterySample(hour, left = 50, leftCharging = false),
            BatterySample(2 * hour, left = 40, leftCharging = false),
            BatterySample(3 * hour, left = 80, leftCharging = true),
        )
        val forecast = BatteryEstimates.forecast(samples, BatteryPart.LEFT, 3 * hour)
        assertEquals(480, forecast.minutesToEmpty)
        assertEquals(30, forecast.minutesToFull)
        // Thin history invents nothing.
        val thin = listOf(BatterySample(0, left = 90), BatterySample(600, left = 85))
        assertEquals(BatteryForecast(), BatteryEstimates.forecast(thin, BatteryPart.LEFT, 600))
    }

    @Test fun seededBatteryIsNotRecordedAgainNorAlerts() {
        val store = BatteryHistoryStore(MapStore(), "AA")
        store.saveSettings(BatteryAlertSettings(enabled = true, threshold = 20))
        val t0 = 5_000_000L
        // The kept low reading, seeded while the channel opens: no new
        // sample at now, and no alert for the old percent.
        val seeded = state(70, 70, 10).copy(
            seededBattery = setOf(Command.BATTERY_LEFT, Command.BATTERY_RIGHT, Command.BATTERY_CASE),
        )
        assertNull(store.record(seeded, t0))
        assertTrue(store.samples(t0).isEmpty())
        // The same percent actually received records and alerts once.
        assertEquals(10, store.record(state(70, 70, 10), t0 + 60))
        assertEquals(1, store.samples(t0 + 60).size)
        // A partly seeded state records only the part that arrived.
        val partly = state(60, 70, 10).copy(seededBattery = setOf(Command.BATTERY_CASE))
        assertNull(store.record(partly, t0 + 3600))
        val last = store.samples(t0 + 3600).last()
        assertEquals(60, last.left)
        assertNull(last.case)
    }

    @Test fun sevenDaysFitByThinningOlderSamples() {
        val backing = MapStore()
        val store = BatteryHistoryStore(backing, "AA")
        val day = 86_400L
        val now = 100 * day
        // A steady minute cadence for a whole week, written as an older
        // build kept it, still reads back covering the seven days.
        val dense = (0..7 * 24 * 60).joinToString(";") { minute ->
            "${now - 7 * day + minute * 60L},70,70,65,-,-,-"
        }
        backing.map["battery_history_AA"] = dense
        val samples = store.samples(now)
        assertTrue(samples.size < 2_500, "compacted to ${samples.size}")
        assertTrue(samples.first().epochSeconds <= now - 7 * day + 15 * 60)
        assertEquals(now, samples.last().epochSeconds)
    }

    @Test fun forecastCountsSteadySecondsAndExpires() {
        val hour = 3600L
        // Drain of 10 points over 3 observed hours, steady hours included:
        // the pace is 10 points in 3 hours, not 10 an hour.
        val samples = listOf(
            BatterySample(0, left = 80, leftCharging = false),
            BatterySample(hour, left = 80, leftCharging = false),
            BatterySample(2 * hour, left = 70, leftCharging = false),
            BatterySample(3 * hour, left = 70, leftCharging = false),
        )
        assertEquals(1260, BatteryEstimates.forecast(samples, BatteryPart.LEFT, 3 * hour).minutesToEmpty)
        // A rise with no charging flag is charging; a fall while flagged
        // charging counts for neither side.
        val charging = listOf(
            BatterySample(0, left = 40),
            BatterySample(hour, left = 60),
            BatterySample(2 * hour, left = 80),
        )
        assertEquals(60, BatteryEstimates.forecast(charging, BatteryPart.LEFT, 2 * hour).minutesToFull)
        // A stale level forecasts nothing as if it were current.
        assertEquals(
            BatteryForecast(),
            BatteryEstimates.forecast(samples, BatteryPart.LEFT, 3 * hour + 25 * hour),
        )
        // Full is full, with no pace needed.
        val full = listOf(BatterySample(0, left = 100, leftCharging = true))
        assertEquals(0, BatteryEstimates.forecast(full, BatteryPart.LEFT, 0).minutesToFull)
    }
}
