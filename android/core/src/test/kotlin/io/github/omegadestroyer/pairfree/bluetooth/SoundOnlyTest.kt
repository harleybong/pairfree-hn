package io.github.omegadestroyer.pairfree.bluetooth

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Connected for sound with the QCY control channel free or with the other device. */
class SoundOnlyTest {
    @Test fun qcyOnThisPhoneForSoundWithoutControlHereIsSoundOnly() {
        assertTrue(SoundOnlyPolicy.isSoundOnly(Brand.QCY, audioConnected = true, controlHere = false))
        assertFalse(SoundOnlyPolicy.isSoundOnly(Brand.QCY, audioConnected = true, controlHere = true))
        assertFalse(SoundOnlyPolicy.isSoundOnly(Brand.QCY, audioConnected = false, controlHere = false))
        assertFalse(SoundOnlyPolicy.isSoundOnly(Brand.QCY, audioConnected = null, controlHere = false))
        assertFalse(SoundOnlyPolicy.isSoundOnly(Brand.EDIFIER, audioConnected = true, controlHere = false))
    }

    @Test fun openingTheScreensDoesNotTakeReleasedQcyControlBackUnasked() {
        assertFalse(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = true))
        assertFalse(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = null))
        // Gone from this phone for sound, or never released: connecting on open is as before.
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = false))
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = false, audioConnected = true))
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.EDIFIER, controlReleased = true, audioConnected = true))
    }
}
