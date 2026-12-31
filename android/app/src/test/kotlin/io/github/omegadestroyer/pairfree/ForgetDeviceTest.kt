package io.github.omegadestroyer.pairfree

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Forgetting earbuds takes their local keys, in both address spellings, and no one else's. */
class ForgetDeviceTest {
    private val address = "AA:BB:CC:DD:EE:FF"

    @Test fun keysCarryingTheAddressBelongToThePair() {
        assertTrue(ForgetDevice.keyBelongsTo("status_reading_$address", address))
        assertTrue(ForgetDevice.keyBelongsTo("status_choice_$address", address))
        assertTrue(ForgetDevice.keyBelongsTo("battery_history_$address", address))
        assertTrue(ForgetDevice.keyBelongsTo("eq_setting_$address", address))
        // The QCY LE memory spells the address with underscores.
        assertTrue(ForgetDevice.keyBelongsTo("qcy_le_AA_BB_CC_DD_EE_FF", address))
        assertTrue(ForgetDevice.keyBelongsTo("status_reading_aa:bb:cc:dd:ee:ff", address))
    }

    @Test fun otherPairsAndAppKeysStay() {
        assertFalse(ForgetDevice.keyBelongsTo("status_reading_11:22:33:44:55:66", address))
        assertFalse(ForgetDevice.keyBelongsTo("qcy_le_11_22_33_44_55_66", address))
        assertFalse(ForgetDevice.keyBelongsTo("app_language", address))
        assertFalse(ForgetDevice.keyBelongsTo("handoff_token", address))
        assertFalse(ForgetDevice.keyBelongsTo("last_earbuds", address))
    }
}
