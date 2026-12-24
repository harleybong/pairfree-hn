package io.github.omegadestroyer.pairfree.protocol.speakers

/**
 * Speakers and soundbars PairFree recognises but does not control over a vendor protocol (Sonin 3.0).
 *
 * The honest basic support for these is recognition plus what the phone itself can do: the system
 * Bluetooth audio route (A2DP/AVRCP, volume and transport from the phone) and the phone-side
 * equalizer while the phone is the source. Everything else is stated as what it is, per capability,
 * in [SpeakerCapability.route]: done on the device itself (its buttons or remote), done only in the
 * maker's own app, or not available to PairFree at all. No control protocol is claimed for any model
 * here: none was read from a direct source, and inventing one would be worse than saying so.
 *
 * Facts are from the makers' own pages and manuals (each entry names its source in [SpeakerModel.source]):
 * JBL's Bar 2.1 page and support specs (Bluetooth 4.2, HDMI in and ARC out, optical, analogue and USB
 * inputs, wireless subwoofer, no battery, no app control claimed) and LG's XBOOM Go PK5 page and simple
 * manual (EQ modes Clear Vocal and Enhanced Bass, mood lighting, Dual Play with a second PK speaker,
 * battery LED levels, about 18 hours). Models known only by name from those same sources (the other JBL
 * Bar soundbars in JBL's reset FAQ, the PK7 the PK5 manual names as a Dual Play partner) are catalogued
 * with [SpeakerModel.detailed] false and no capability beyond recognition and phone audio: their specs
 * were not read, so none are stated.
 */

/** The maker of a catalogued speaker. Not [io.github.omegadestroyer.pairfree.protocol.Maker]: these have no control driver. */
public enum class SpeakerMaker { JBL, LG }

/** What the product is. */
public enum class SpeakerKind { SOUNDBAR, PORTABLE }

/** An input the model itself offers, as its maker lists it. */
public enum class SpeakerInput { BLUETOOTH, HDMI_ARC, HDMI_IN, OPTICAL, ANALOG, USB, AUX }

/**
 * How a capability can actually be reached. The screens must not offer a control for anything but
 * [PHONE_AUDIO] and [PHONE_EQ]; the rest is information, worded as such.
 */
public enum class SupportRoute {
    /** The phone does it over the system Bluetooth audio route: play, pause, volume. */
    PHONE_AUDIO,

    /** The phone-side equalizer shapes it, only while the phone is the Bluetooth source. */
    PHONE_EQ,

    /** Only on the device itself: its buttons or its remote. PairFree can say how, not do it. */
    ON_DEVICE,

    /** Only in the maker's own app. PairFree does not speak that protocol. */
    MAKER_APP,

    /** Not available to PairFree (for example a battery percentage the device never reports). */
    NOT_AVAILABLE,
}

/**
 * One thing a model can do and how it is reached. [id] is a stable key for the screens' words
 * (`speaker_<id>`), never shown as is. [options] are the maker's own option ids where the source
 * lists them (the PK5's EQ modes and lighting), empty otherwise.
 */
public data class SpeakerCapability(
    val id: String,
    val route: SupportRoute,
    val options: List<String> = emptyList(),
)

/**
 * One catalogued speaker or soundbar.
 *
 * @property id stable key (`jbl_bar_2_1`), for storage and the screens; never shown as is.
 * @property names Bluetooth names the model is known by, matched whole or as a prefix followed by a
 *   separator or a parenthesised suffix (the PK5 announces `LG-PK5(xx)`).
 * @property detailed true when the maker's own page or manual was read for this model; false for a
 *   name-only entry, whose [inputs] and [capabilities] then claim nothing beyond phone audio.
 * @property batteryHours the maker's stated battery life in hours, null where it has no battery or
 *   the figure was not read. A stated life is not a level: no percentage is implied.
 * @property source where the facts came from, for the next reader; not shown.
 */
public data class SpeakerModel(
    val id: String,
    val maker: SpeakerMaker,
    val name: String,
    val kind: SpeakerKind,
    val names: List<String>,
    val detailed: Boolean,
    val inputs: List<SpeakerInput>,
    val capabilities: List<SpeakerCapability>,
    val batteryHours: Int? = null,
    val source: String,
) {
    /** True when the model has a battery whose life the maker states. */
    val hasBattery: Boolean get() = batteryHours != null

    /** True when a TV can feed it over HDMI ARC: the phone equalizer cannot touch that audio. */
    val hasHdmiArc: Boolean get() = SpeakerInput.HDMI_ARC in inputs

    /** The capability with [id], or null when the model does not list it. */
    public fun capability(id: String): SpeakerCapability? = capabilities.firstOrNull { it.id == id }

    /** True when PairFree itself can do [id] (phone audio or phone EQ), as opposed to only describing it. */
    public fun canDo(id: String): Boolean =
        capability(id)?.route.let { it == SupportRoute.PHONE_AUDIO || it == SupportRoute.PHONE_EQ }
}

/** The speaker and soundbar catalogue: recognition by Bluetooth name, and nothing beyond it. */
public object SpeakerCatalog {
    private fun phoneAudio(): List<SpeakerCapability> = listOf(
        SpeakerCapability("bluetooth_audio", SupportRoute.PHONE_AUDIO),
        SpeakerCapability("phone_eq", SupportRoute.PHONE_EQ),
    )

    public val ALL: List<SpeakerModel> = listOf(
        SpeakerModel(
            id = "jbl_bar_2_1",
            maker = SpeakerMaker.JBL,
            name = "JBL Bar 2.1",
            kind = SpeakerKind.SOUNDBAR,
            names = listOf("JBL Bar 2.1"),
            detailed = true,
            inputs = listOf(
                SpeakerInput.BLUETOOTH, SpeakerInput.HDMI_ARC, SpeakerInput.HDMI_IN,
                SpeakerInput.OPTICAL, SpeakerInput.ANALOG, SpeakerInput.USB,
            ),
            capabilities = phoneAudio() + listOf(
                // Source, volume, bass and surround are the bar's own buttons and remote; JBL lists
                // no app control for this model, and PairFree claims none.
                SpeakerCapability("source", SupportRoute.ON_DEVICE),
                SpeakerCapability("bass", SupportRoute.ON_DEVICE),
                SpeakerCapability("surround", SupportRoute.ON_DEVICE),
                SpeakerCapability("battery", SupportRoute.NOT_AVAILABLE),
            ),
            source = "JBL Bar 2.1 product page and support specs (jbl.com, support.jbl.com), read 2026-12-23",
        ),
        SpeakerModel(
            id = "jbl_bar_2_1_deep_bass",
            maker = SpeakerMaker.JBL,
            name = "JBL Bar 2.1 Deep Bass",
            kind = SpeakerKind.SOUNDBAR,
            names = listOf("JBL Bar 2.1 Deep Bass"),
            detailed = true,
            inputs = listOf(
                SpeakerInput.BLUETOOTH, SpeakerInput.HDMI_ARC, SpeakerInput.HDMI_IN,
                SpeakerInput.OPTICAL, SpeakerInput.USB,
            ),
            capabilities = phoneAudio() + listOf(
                SpeakerCapability("source", SupportRoute.ON_DEVICE),
                SpeakerCapability("bass", SupportRoute.ON_DEVICE),
                SpeakerCapability("surround", SupportRoute.ON_DEVICE),
                SpeakerCapability("battery", SupportRoute.NOT_AVAILABLE),
            ),
            source = "JBL Bar 2.1 Deep Bass support specs (support.jbl.com: A2DP 1.3, AVRCP 1.5, HDMI ARC), read 2026-12-23",
        ),
        // The other Bar soundbars JBL's own reset FAQ names. Name-only: recognised, phone audio only,
        // no input or control claimed until a model's own page or manual is read.
        nameOnly("jbl_bar_2_0", "JBL Bar 2.0 All-in-One"),
        nameOnly("jbl_bar_2_0_mk2", "JBL Bar 2.0 All-in-One MK2"),
        nameOnly("jbl_bar_2_1_deep_bass_mk2", "JBL Bar 2.1 Deep Bass MK2"),
        nameOnly("jbl_bar_3_1", "JBL Bar 3.1"),
        nameOnly("jbl_bar_5_1_surround", "JBL Bar 5.1 Surround"),
        nameOnly("jbl_bar_9_1", "JBL Bar 9.1"),
        SpeakerModel(
            id = "lg_xboom_go_pk5",
            maker = SpeakerMaker.LG,
            name = "LG XBOOM Go PK5",
            kind = SpeakerKind.PORTABLE,
            names = listOf("LG-PK5", "LG-PK5W", "LG XBOOM Go PK5", "LG PK5"),
            detailed = true,
            inputs = listOf(SpeakerInput.BLUETOOTH, SpeakerInput.AUX),
            capabilities = phoneAudio() + listOf(
                // The manual's sound effects, from its CLEAR VOCAL and ENHANCED BASS buttons. The
                // Music Flow Bluetooth app can also set them; PairFree does not speak to it.
                SpeakerCapability(
                    "eq_modes", SupportRoute.ON_DEVICE,
                    listOf("clear_vocal_enhanced_bass", "clear_vocal", "enhanced_bass", "standard"),
                ),
                // Mood light, held on the lighting button; the custom My Style needs LG's app.
                SpeakerCapability(
                    "lighting", SupportRoute.ON_DEVICE,
                    listOf("party", "water", "forest", "my_style", "off"),
                ),
                SpeakerCapability("lighting_custom", SupportRoute.MAKER_APP),
                // Two PK speakers (the manual names the PK5 and PK7), paired from the Dual Play button.
                SpeakerCapability("dual_play", SupportRoute.ON_DEVICE),
                // The battery LED gives bands (green at least 70 %, amber above 10 %, blinking red
                // low); the speaker reports no percentage PairFree can read.
                SpeakerCapability("battery", SupportRoute.ON_DEVICE, listOf("high", "mid", "low")),
                SpeakerCapability("battery_percent", SupportRoute.NOT_AVAILABLE),
            ),
            batteryHours = 18,
            source = "LG XBOOM Go PK5 page (lg.com) and PK5/PK5W simple manual MFL70480445, read 2026-12-23",
        ),
        SpeakerModel(
            id = "lg_xboom_go_pk7",
            maker = SpeakerMaker.LG,
            name = "LG XBOOM Go PK7",
            kind = SpeakerKind.PORTABLE,
            names = listOf("LG-PK7", "LG XBOOM Go PK7", "LG PK7"),
            detailed = false,
            inputs = listOf(SpeakerInput.BLUETOOTH),
            capabilities = phoneAudio() + listOf(
                // Named by the PK5 manual as a Dual Play partner; nothing else was read for it.
                SpeakerCapability("dual_play", SupportRoute.ON_DEVICE),
            ),
            source = "Named as a Dual Play partner in the LG PK5/PK5W simple manual, read 2026-12-23",
        ),
    )

    private fun nameOnly(id: String, name: String): SpeakerModel = SpeakerModel(
        id = id,
        maker = SpeakerMaker.JBL,
        name = name,
        kind = SpeakerKind.SOUNDBAR,
        names = listOf(name),
        detailed = false,
        inputs = listOf(SpeakerInput.BLUETOOTH),
        capabilities = phoneAudio(),
        source = "Named in JBL's Bar series reset FAQ (support.jbl.com), read 2026-12-23; specs not read",
    )

    /**
     * The catalogued model a paired device's Bluetooth [name] is, or null. Exact names win over
     * prefix ones, and the longest name wins, so `JBL Bar 2.1 Deep Bass` is itself and not the
     * Bar 2.1, and `LG-PK5(3F)` is the PK5. A renamed device matches nothing: recognition is by the
     * name the device announces, and guessing from a user's own name would claim a model at random.
     */
    public fun fromName(name: String): SpeakerModel? {
        val n = name.trim()
        if (n.isEmpty()) return null
        ALL.firstOrNull { m -> m.names.any { it.equals(n, ignoreCase = true) } }?.let { return it }
        return ALL.flatMap { m -> m.names.map { m to it } }
            .filter { (_, known) -> isPrefixName(n, known) }
            .maxByOrNull { (_, known) -> known.length }
            ?.first
    }

    /** [name] is [known] plus a separator-led suffix: `LG-PK5(3F)`, `JBL Bar 2.1 - living room`. */
    private fun isPrefixName(name: String, known: String): Boolean {
        if (name.length <= known.length || !name.startsWith(known, ignoreCase = true)) return false
        val next = name[known.length]
        return next == '(' || next == '-' || next == ' ' || next == '_'
    }
}
