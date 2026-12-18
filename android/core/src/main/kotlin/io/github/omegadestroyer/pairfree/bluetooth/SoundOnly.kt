package io.github.omegadestroyer.pairfree.bluetooth

/**
 * Earbuds connected to this phone for sound while their control channel is not held
 * here: free, or held by the other device of a multipoint pair. QCY earbuds stop
 * advertising while a control channel is held, so a second device cannot even find
 * them to take control at the same time: control passes from one device to the other,
 * it is not shared. PairFree therefore never holds the QCY channel in the background
 * just to show this state, and does not take it back on its own after letting it go:
 * the earbuds show as connected for sound, with the last battery reading this phone
 * actually received, and tapping resume is what takes control back.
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
     * True when opening the screens may connect to the last earbuds on its own. After
     * PairFree let a QCY channel go on purpose ([controlReleased]), the other device
     * may hold it now, so opening the screens does not take it back unasked while the
     * earbuds are still on this phone for sound, or while that is not known yet: the
     * connected for sound state shows instead, and resume is a tap. Once the earbuds
     * are no longer on this phone for sound, connecting on open is as before.
     */
    fun autoConnect(brand: Brand, controlReleased: Boolean, audioConnected: Boolean?): Boolean =
        !(brand == Brand.QCY && controlReleased && audioConnected != false)
}

/** The connected for sound state of one pair: the last battery reading received here, if any. */
data class SoundOnly(val battery: BatterySample? = null)
