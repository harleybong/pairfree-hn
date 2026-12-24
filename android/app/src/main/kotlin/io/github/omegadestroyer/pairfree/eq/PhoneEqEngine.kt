package io.github.omegadestroyer.pairfree.eq

import android.media.audiofx.Equalizer
import io.github.omegadestroyer.pairfree.bluetooth.AudioLinks
import io.github.omegadestroyer.pairfree.bluetooth.SoundLink
import io.github.omegadestroyer.pairfree.bluetooth.SpeakerDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Android side of the phone equalizer ([PhoneEq]): the platform effect
 * (`android.media.audiofx.Equalizer`) on the phone's global output mix, and the rule for when it
 * may be on at all.
 *
 * The rule is the honest limit of the feature. The effect sits on the phone's own audio, so it is
 * only enabled while a recognised speaker is the phone's active Bluetooth output
 * ([SoundLink.ACTIVE]) and that speaker's own curve is the one applied. Audio the soundbar takes
 * from a TV over HDMI ARC, or from any cable, never passes through the phone and is never claimed
 * as shaped. When the route is anything else the effect is released, so a curve saved for the
 * soundbar cannot leak onto earbuds or the phone speaker.
 */

/** The route [sound] says the phone's audio is taking to one device, for [PhoneEq.reach]. */
fun phoneEqRoute(sound: SoundLink): PhoneEqRoute = when (sound) {
    SoundLink.ACTIVE -> PhoneEqRoute.BLUETOOTH
    // Connected for sound but the phone plays elsewhere, not connected, or not known: the phone
    // is not feeding this device, and whether a TV or a cable is cannot be read from the phone.
    SoundLink.CONNECTED, SoundLink.NOT_CONNECTED, SoundLink.UNKNOWN -> PhoneEqRoute.UNKNOWN
}

/**
 * The speaker whose curve the phone EQ should carry now: the first enabled one the phone is
 * actually playing through. Null when none is, which is when the effect stays off.
 */
fun phoneEqTarget(
    speakers: List<SpeakerDevice>,
    soundOf: (String) -> SoundLink,
    settingOf: (String) -> PhoneEqSetting,
): SpeakerDevice? = speakers.firstOrNull { speaker ->
    settingOf(speaker.eqKey).enabled && PhoneEq.reach(phoneEqRoute(soundOf(speaker.address))).applies
}

/** What the phone EQ is doing right now, for the screens to say as it is. */
enum class PhoneEqApply {
    /** A curve is on the phone's Bluetooth audio to [PhoneEqRuntime.address]. */
    APPLIED,

    /** No enabled speaker is the phone's active Bluetooth output, so nothing is applied. */
    WAITING_ROUTE,

    /** The system would not give Sonin the equalizer effect, so the curve cannot be applied. */
    UNAVAILABLE,
}

data class PhoneEqRuntime(val address: String? = null, val result: PhoneEqApply = PhoneEqApply.WAITING_ROUTE)

/**
 * The platform equalizer itself. One effect on the global output mix (session 0): Android
 * deprecated that attachment and its reach over other apps' audio is the phone maker's choice, so
 * [apply] only ever reports that the system took the bands, never that every app is shaped.
 */
class PhoneEqEngine {
    private var effect: Equalizer? = null

    /**
     * Puts [gainsDb] (the ten phone-EQ bands) on the system bands and enables the effect. False
     * when Android refuses the effect, another app holds it, or it reports no bands: the caller
     * says so instead of pretending the curve is on.
     */
    @Synchronized
    fun apply(gainsDb: List<Double>): Boolean = try {
        val eq = effect ?: Equalizer(PRIORITY, 0).also { effect = it }
        if (!eq.hasControl() || eq.numberOfBands.toInt() == 0) {
            release()
            false
        } else {
            val bandsHz = (0 until eq.numberOfBands.toInt()).map { band -> eq.getCenterFreq(band.toShort()) / 1000 }
            val range = eq.bandLevelRange
            val levels = PhoneEqMapping.millibels(
                gainsDb, bandsHz, range[0] / 100.0, range[1] / 100.0,
            )
            levels.forEachIndexed { band, millibels -> eq.setBandLevel(band.toShort(), millibels.toShort()) }
            eq.enabled = true
            eq.enabled
        }
    } catch (_: RuntimeException) {
        release()
        false
    }

    /** Takes the effect off the phone's audio and gives it back to the system. */
    @Synchronized
    fun disable() = release()

    private fun release() {
        val eq = effect ?: return
        effect = null
        try {
            eq.enabled = false
        } catch (_: RuntimeException) {
            // Already gone with its session; releasing below is still the way out.
        }
        try {
            eq.release()
        } catch (_: RuntimeException) {
            // Nothing else to give back.
        }
    }

    private companion object {
        /** Above a default app effect, below the system's own: Sonin asks, Android decides. */
        const val PRIORITY = 100
    }
}

/**
 * Keeps each recognised speaker's curve and profiles ([PhoneEqStore], per device) and the one
 * platform effect in step with the route: [refresh] applies the curve of the speaker the phone is
 * playing through, and releases the effect the moment that stops being true. The Hub calls it when
 * the audio route changes and the screens call it when they re-read the route, so no polling loop
 * of its own runs in the background.
 */
class PhoneEqController(
    private val store: PhoneEqStore,
    private val audio: AudioLinks,
    private val speakers: () -> List<SpeakerDevice>,
    private val engine: PhoneEqEngine = PhoneEqEngine(),
) {
    private val _runtime = MutableStateFlow(PhoneEqRuntime())

    /** Which speaker's curve is on the phone's audio now, or why none is. */
    val runtime: StateFlow<PhoneEqRuntime> = _runtime.asStateFlow()

    fun setting(device: SpeakerDevice): PhoneEqSetting = store.setting(device.eqKey)

    fun profiles(device: SpeakerDevice): List<PhoneEqProfile> = store.profiles(device.eqKey)

    fun saveSetting(device: SpeakerDevice, setting: PhoneEqSetting) {
        store.saveSetting(device.eqKey, setting.copy(gainsDb = PhoneEq.clamp(setting.gainsDb)))
        refresh()
    }

    fun saveProfile(device: SpeakerDevice, profile: PhoneEqProfile): PhoneEqProfile =
        store.saveProfile(device.eqKey, profile)

    fun deleteProfile(device: SpeakerDevice, id: String) = store.deleteProfile(device.eqKey, id)

    /** Re-reads the route and puts the right curve on, or takes the effect off. */
    @Synchronized
    fun refresh() {
        val target = phoneEqTarget(speakers(), audio::sound) { key -> store.setting(key) }
        _runtime.value = when {
            target == null -> {
                engine.disable()
                PhoneEqRuntime(result = PhoneEqApply.WAITING_ROUTE)
            }
            engine.apply(store.setting(target.eqKey).appliedDb) ->
                PhoneEqRuntime(target.address, PhoneEqApply.APPLIED)
            else -> PhoneEqRuntime(target.address, PhoneEqApply.UNAVAILABLE)
        }
    }
}
