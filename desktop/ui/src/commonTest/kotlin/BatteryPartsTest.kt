package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.BatteryParts
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.Form
import kotlin.test.Test
import kotlin.test.assertEquals

class BatteryPartsTest {
    @Test
    fun earbudsHaveThreeParts() {
        // A TWS pair such as the QCY MeloBuds A30: left, right and case.
        assertEquals(
            listOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE),
            BatteryParts.of(Form.EARBUDS),
        )
        assertEquals(
            listOf("left" to Command.BATTERY_LEFT, "right" to Command.BATTERY_RIGHT, "case_label" to Command.BATTERY_CASE),
            batteryLineParts(Form.EARBUDS),
        )
    }

    @Test
    fun headphonesAndSpeakersHaveOneBatteryAndNoCase() {
        // Headphones such as the Edifier W820NB Plus, and a speaker: one battery, no sides and no case.
        for (form in listOf(Form.HEADPHONES, Form.SPEAKER)) {
            assertEquals(listOf(BatteryPart.LEFT), BatteryParts.of(form))
            assertEquals(listOf(null to Command.BATTERY_LEFT), batteryLineParts(form))
        }
    }
}
