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

    @Test fun foregroundOpeningResumesReleasedQcyControlAutomatically() {
        // Opening the app is enough: no tap on resume, even connected for sound here.
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = true, foreground = true))
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = null, foreground = true))
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = false, foreground = true))
        assertTrue(SoundOnlyPolicy.autoConnect(Brand.EDIFIER, controlReleased = true, audioConnected = true, foreground = true))
        // Background never takes or holds the channel, and manual disconnect wins.
        assertFalse(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = true, foreground = false))
        assertFalse(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = false, audioConnected = true, foreground = false))
        assertFalse(SoundOnlyPolicy.autoConnect(Brand.QCY, controlReleased = true, audioConnected = true, foreground = true, manuallyDisconnected = true))
    }
}
