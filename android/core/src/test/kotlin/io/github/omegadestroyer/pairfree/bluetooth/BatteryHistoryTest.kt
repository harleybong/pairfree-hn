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
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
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
}
