package io.github.omegadestroyer.pairfree.bluetooth

/**
 * Earbuds connected to this phone for sound while their control channel is not held
 * here: free, or held by the other device of a multipoint pair. QCY earbuds stop
 * advertising while a control channel is held, so a second device cannot even find
 * them to take control at the same time: control passes from one device to the other,
 * it is not shared. PairFree therefore never holds the QCY channel in the background
 * just to show this state. Opening the app in the foreground is the user asking for
 * control here, so it resumes on its own without a tap, unless the user disconnected
 * by hand. In the background it never takes the channel back.
 */
object SoundOnlyPolicy {
    /**
     * True when [brand] earbuds are in the connected for sound state: the phone has
     * them for sound ([audioConnected]) and no control channel to them is open or
     * opening here ([controlHere]). Only QCY has the release and handover behaviour
     * this state names; other brands keep their plain list row.
     */
    fun isSoundOnly(brand: Brand, audioConnected: Boolean?, controlHere: Boolean): Boolean =
        brand == Brand.QCY && audioConnected == true && !controlHere

    /**
     * True when the last earbuds may connect on their own. Only in the foreground:
     * opening or showing the app resumes QCY control automatically, even after the
     * channel was released in the background and the earbuds stayed here for sound.
     * A manual disconnect always wins, and background work never takes the channel.
     */
    fun autoConnect(
        brand: Brand,
        controlReleased: Boolean,
        audioConnected: Boolean?,
        foreground: Boolean,
        manuallyDisconnected: Boolean = false,
    ): Boolean = foreground && !manuallyDisconnected
}

/** The connected for sound state of one pair: the last battery reading received here, if any. */
data class SoundOnly(val battery: BatterySample? = null)
