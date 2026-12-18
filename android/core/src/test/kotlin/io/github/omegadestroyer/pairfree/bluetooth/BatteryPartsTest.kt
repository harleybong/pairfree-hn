package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.protocol.Form
import kotlin.test.Test
import kotlin.test.assertEquals

/** Battery by kind of product: headphones one battery, TWS earbuds three parts. */
class BatteryPartsTest {
    @Test fun headphonesAndSpeakersHaveOneBatteryAndNoCaseOrSides() {
        assertEquals(listOf(BatteryPart.LEFT), BatteryParts.of(Form.HEADPHONES))
        assertEquals(listOf(BatteryPart.LEFT), BatteryParts.of(Form.SPEAKER))
        // Even a stray right or case report does not add parts to headphones.
        assertEquals(
            listOf(BatteryPart.LEFT),
            BatteryParts.shown(Form.HEADPHONES, setOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE)),
        )
    }

    @Test fun earbudsHaveLeftRightAndCase() {
        assertEquals(
            listOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE),
            BatteryParts.of(Form.EARBUDS),
        )
        assertEquals(
            listOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE),
            BatteryParts.shown(Form.EARBUDS, setOf(BatteryPart.LEFT)),
        )
    }

    @Test fun unknownFormShowsOnlyWhatWasReported() {
        assertEquals(listOf(BatteryPart.LEFT), BatteryParts.shown(null, setOf(BatteryPart.LEFT)))
        assertEquals(
            listOf(BatteryPart.LEFT, BatteryPart.RIGHT, BatteryPart.CASE),
            BatteryParts.shown(null, setOf(BatteryPart.CASE, BatteryPart.LEFT, BatteryPart.RIGHT)),
        )
        assertEquals(emptyList(), BatteryParts.shown(null, emptySet()))
    }
}
