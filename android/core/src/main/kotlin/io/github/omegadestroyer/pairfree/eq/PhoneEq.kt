package io.github.omegadestroyer.pairfree.eq

import io.github.omegadestroyer.pairfree.eq.Stored.array
import io.github.omegadestroyer.pairfree.eq.Stored.doubles
import io.github.omegadestroyer.pairfree.eq.Stored.optString
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The phone-side equalizer (Sonin 3.0): an EQ that lives in the phone's own audio path, for the
 * devices PairFree cannot equalize in the device itself (the speakers and soundbars of
 * `protocol/speakers`, and any Bluetooth device with no EQ of its own).
 *
 * What it can and cannot do, stated plainly because the screens must say it too:
 * - It shapes only audio the phone itself sends over Bluetooth. Audio a soundbar takes from a TV
 *   over HDMI ARC, optical or analogue never passes through the phone, so no phone EQ can touch it
 *   ([PhoneEqRoute] says so per route).
 * - On Android it rides the platform equalizer (`android.media.audiofx.Equalizer`). Attaching that
 *   to the global output mix (session 0) is deprecated by Android and its reach over other apps'
 *   audio is the phone maker's choice, so this model never promises more than "the phone's audio,
 *   where the system lets an effect sit on it". The platform layer applies [PhoneEqMapping] to
 *   whatever bands the system reports; this file is the shared model, storage and maths, compiled
 *   for Android and desktop alike.
 * - Gains are kept per device ([PhoneEqStore]), keyed by the device's own key, so the soundbar and
 *   the portable speaker each keep their curve and presets.
 */

/** The route the audio is taking, as far as the phone EQ is concerned. */
enum class PhoneEqRoute {
    /** The phone is sending the audio over Bluetooth: the EQ applies. */
    BLUETOOTH,

    /** A TV feeds the device over HDMI ARC: the phone is not in the path. */
    HDMI_ARC,

    /** A cable feeds the device (optical, analogue, aux, USB): the phone is not in the path. */
    WIRED,

    /** The route is not known: the EQ must not claim to apply. */
    UNKNOWN,
}

/** Whether the phone EQ applies on a route, and why not when it does not: a stable key for the screens' words. */
enum class PhoneEqReach(val applies: Boolean) {
    APPLIES(true),
    HDMI_NOT_AFFECTED(false),
    WIRED_NOT_AFFECTED(false),
    ROUTE_UNKNOWN(false),
}

/** One band of the phone EQ: its centre frequency and the user's gain there, in dB. */
data class PhoneEqBand(val hz: Int, val gainDb: Double)

/**
 * A named curve: one gain per band of [PhoneEq.BANDS_HZ]. Built-in presets have ids starting
 * `builtin:` and cannot be changed; the user's own are saved per device by [PhoneEqStore].
 */
data class PhoneEqProfile(val id: String, val name: String, val gainsDb: List<Double>) {
    val builtIn: Boolean get() = id.startsWith(BUILTIN)

    /** The curve clamped to the EQ's range, one gain per band. */
    fun clamped(): PhoneEqProfile = copy(gainsDb = PhoneEq.clamp(gainsDb))

    companion object {
        const val BUILTIN = "builtin:"
        const val USER = "user:"
    }
}

/** What one device's phone EQ holds: on or off, the profile it came from, and the gains as edited. */
data class PhoneEqSetting(
    val enabled: Boolean = false,
    val profileId: String? = null,
    val gainsDb: List<Double> = PhoneEq.FLAT,
) {
    /** The gains to actually apply: flat while off, so turning off needs no second curve. */
    val appliedDb: List<Double> get() = if (enabled) PhoneEq.clamp(gainsDb) else PhoneEq.FLAT
}

/** The phone EQ's bands, presets and limits. */
object PhoneEq {
    /** Ten bands, an octave apart, the layout the screens draw. The system may report fewer; see [PhoneEqMapping]. */
    val BANDS_HZ: List<Int> = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    /** The gain range offered, in dB each way. Inside every Android equalizer range PairFree has met. */
    const val MAX_DB: Double = 12.0

    /** The step a band moves in, in dB. */
    const val STEP_DB: Double = 0.5

    val FLAT: List<Double> = List(BANDS_HZ.size) { 0.0 }

    /** The built-in presets. Names are keys for the screens' words (`phone_eq_preset_<name>`), never shown as is. */
    val PRESETS: List<PhoneEqProfile> = listOf(
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "flat", "flat", FLAT),
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "bass", "bass", listOf(6.0, 5.0, 4.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "vocal", "vocal", listOf(-2.0, -1.0, 0.0, 1.0, 3.0, 4.0, 3.0, 2.0, 0.0, -1.0)),
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "treble", "treble", listOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 3.0, 4.0, 4.0)),
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "movie", "movie", listOf(4.0, 3.0, 1.0, 0.0, 1.0, 2.0, 2.0, 1.0, 0.0, 0.0)),
        PhoneEqProfile(PhoneEqProfile.BUILTIN + "night", "night", listOf(-6.0, -5.0, -3.0, -1.0, 1.0, 2.0, 2.0, 1.0, 0.0, -1.0)),
    )

    /** [gainsDb] brought to one clamped, stepped gain per band; missing bands are flat, extra ones dropped. */
    fun clamp(gainsDb: List<Double>): List<Double> = BANDS_HZ.indices.map { i ->
        val g = gainsDb.getOrNull(i) ?: 0.0
        ((g.coerceIn(-MAX_DB, MAX_DB) / STEP_DB).roundToInt() * STEP_DB)
    }

    /** The bands with [gainsDb] on them, for drawing. */
    fun bands(gainsDb: List<Double>): List<PhoneEqBand> =
        BANDS_HZ.zip(clamp(gainsDb)) { hz, gain -> PhoneEqBand(hz, gain) }

    /** Whether the EQ applies on [route]. Only the phone's own Bluetooth audio is ever shaped. */
    fun reach(route: PhoneEqRoute): PhoneEqReach = when (route) {
        PhoneEqRoute.BLUETOOTH -> PhoneEqReach.APPLIES
        PhoneEqRoute.HDMI_ARC -> PhoneEqReach.HDMI_NOT_AFFECTED
        PhoneEqRoute.WIRED -> PhoneEqReach.WIRED_NOT_AFFECTED
        PhoneEqRoute.UNKNOWN -> PhoneEqReach.ROUTE_UNKNOWN
    }
}

/**
 * Putting the ten-band curve on the bands a system equalizer actually reports (Android's is often
 * five). Each system band takes the curve's gain at its own centre frequency, interpolated between
 * the neighbouring phone-EQ bands on a log-frequency axis, then clamped to the system's range and
 * given in millibels, the unit `android.media.audiofx.Equalizer.setBandLevel` takes.
 */
object PhoneEqMapping {
    /**
     * The level for each of [systemBandsHz], in millibels, for the curve [gainsDb] on
     * [PhoneEq.BANDS_HZ]. [systemMinDb] and [systemMaxDb] are the system's own range
     * (`Equalizer.getBandLevelRange`, in millibels there; dB here).
     */
    fun millibels(gainsDb: List<Double>, systemBandsHz: List<Int>, systemMinDb: Double, systemMaxDb: Double): List<Int> {
        val curve = PhoneEq.clamp(gainsDb)
        return systemBandsHz.map { hz ->
            (gainAt(curve, hz).coerceIn(systemMinDb, systemMaxDb) * 100).roundToInt()
        }
    }

    /** The curve's gain at [hz]: the band's own inside the layout, interpolated between bands, flat beyond the ends. */
    fun gainAt(curveDb: List<Double>, hz: Int): Double {
        val curve = PhoneEq.clamp(curveDb)
        val bands = PhoneEq.BANDS_HZ
        if (hz <= bands.first()) return curve.first()
        if (hz >= bands.last()) return curve.last()
        val upper = bands.indexOfFirst { it >= hz }
        if (bands[upper] == hz) return curve[upper]
        val lowHz = bands[upper - 1]
        val fraction = (ln(hz.toDouble()) - ln(lowHz.toDouble())) / (ln(bands[upper].toDouble()) - ln(lowHz.toDouble()))
        return curve[upper - 1] + (curve[upper] - curve[upper - 1]) * fraction
    }
}

/**
 * Each device's phone EQ, kept on the phone: its setting and its own saved profiles, under keys
 * holding the device's key (its Bluetooth address, or the catalogue id where there is no address).
 * One device's curve never leaks into another's.
 */
class PhoneEqStore(private val prefs: TextStore) {
    /** The setting kept for [deviceKey]; flat and off where none was saved or the text is unreadable. */
    fun setting(deviceKey: String): PhoneEqSetting = try {
        val o = prefs.get(SETTING + deviceKey)?.let { Stored.objectOf(it) } ?: return PhoneEqSetting()
        PhoneEqSetting(
            enabled = o.optString("enabled") == "true",
            profileId = o.optString("profile").ifEmpty { null },
            gainsDb = PhoneEq.clamp(o.array("gains").doubles()),
        )
    } catch (_: IllegalArgumentException) {
        PhoneEqSetting()
    }

    fun saveSetting(deviceKey: String, setting: PhoneEqSetting) {
        prefs.put(
            SETTING + deviceKey,
            Stored.printed(
                buildJsonObject {
                    put("enabled", setting.enabled)
                    setting.profileId?.let { put("profile", it) }
                    put("gains", JsonArray(PhoneEq.clamp(setting.gainsDb).map { Stored.number(it) }))
                },
            ),
        )
    }

    /** The built-in presets and [deviceKey]'s own saved profiles. */
    fun profiles(deviceKey: String): List<PhoneEqProfile> = PhoneEq.PRESETS + saved(deviceKey)

    /** Saves [profile] as one of [deviceKey]'s own, replacing a saved profile of the same name. */
    fun saveProfile(deviceKey: String, profile: PhoneEqProfile): PhoneEqProfile {
        val own = profile.copy(
            id = if (profile.builtIn) PhoneEqProfile.USER + profile.name else profile.id,
            gainsDb = PhoneEq.clamp(profile.gainsDb),
        )
        val kept = saved(deviceKey).filter { it.name != own.name && it.id != own.id } + own
        prefs.put(
            PROFILES + deviceKey,
            Stored.printed(
                buildJsonObject {
                    put(
                        "profiles",
                        JsonArray(
                            kept.map { p ->
                                buildJsonObject {
                                    put("id", p.id)
                                    put("name", p.name)
                                    put("gains", JsonArray(p.gainsDb.map { Stored.number(it) }))
                                }
                            },
                        ),
                    )
                },
            ),
        )
        return own
    }

    /** Removes [deviceKey]'s saved profile [id]. Built-ins are not stored and cannot be removed. */
    fun deleteProfile(deviceKey: String, id: String) {
        if (!id.startsWith(PhoneEqProfile.USER)) return
        val kept = saved(deviceKey).filter { it.id != id }
        if (kept.isEmpty()) {
            prefs.remove(PROFILES + deviceKey)
            return
        }
        // Rewriting through saveProfile would re-add; write the list as it stands.
        prefs.put(
            PROFILES + deviceKey,
            Stored.printed(
                buildJsonObject {
                    put(
                        "profiles",
                        JsonArray(
                            kept.map { p ->
                                buildJsonObject {
                                    put("id", p.id)
                                    put("name", p.name)
                                    put("gains", JsonArray(p.gainsDb.map { Stored.number(it) }))
                                }
                            },
                        ),
                    )
                },
            ),
        )
    }

    private fun saved(deviceKey: String): List<PhoneEqProfile> = try {
        val o = prefs.get(PROFILES + deviceKey)?.let { Stored.objectOf(it) } ?: return emptyList()
        o.array("profiles").let { array ->
            array.map { element ->
                val p = element as? kotlinx.serialization.json.JsonObject ?: throw IllegalArgumentException("not an object")
                PhoneEqProfile(
                    id = p.optString("id"),
                    name = p.optString("name"),
                    gainsDb = PhoneEq.clamp(p.array("gains").doubles()),
                )
            }.filter { it.id.startsWith(PhoneEqProfile.USER) && it.name.isNotEmpty() }
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    private companion object {
        const val SETTING = "phone_eq_setting_"
        const val PROFILES = "phone_eq_profiles_"
    }
}
