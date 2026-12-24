package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerCatalog
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerModel

/**
 * A paired speaker or soundbar PairFree recognises ([SpeakerCatalog]) but does not control over a
 * vendor protocol: the JBL Bar and LG XBOOM Go families of Sonin 3.0. It is not a [Paired]: there
 * is no control channel to open, so it never enters the earbuds connection. What Sonin offers is
 * recognition, the honest list of what the model can do and where, and the phone-side equalizer
 * while the phone is the Bluetooth source.
 */
data class SpeakerDevice(
    val address: String,
    /** The name the device announces, which is what [SpeakerCatalog] recognised it by. */
    val name: String,
    val model: SpeakerModel,
    /** The name the user gave it in Android's Bluetooth settings, when it differs from [name]. */
    val alias: String? = null,
) {
    /** What the screens call it. Recognition keeps [name], the device's own. */
    val shownName: String get() = alias ?: name

    /** The key its phone EQ curve and profiles are kept under: this device, not the model. */
    val eqKey: String get() = address
}

/**
 * The recognised speaker a bonded device is, or null. Recognition is by the announced [name] only,
 * never by the user's [alias]: a renamed speaker matches nothing, as [SpeakerCatalog.fromName]
 * states, and guessing a model from a user's own name would claim one at random.
 */
fun speakerDeviceOf(address: String, name: String?, alias: String?): SpeakerDevice? {
    val announced = name?.takeIf { it.isNotBlank() } ?: return null
    val model = SpeakerCatalog.fromName(announced) ?: return null
    return SpeakerDevice(address, announced, model, alias?.takeIf { it.isNotBlank() && it != announced })
}
