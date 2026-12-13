package io.github.omegadestroyer.pairfree.protocol.apple

import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model

/**
 * One model from data/apple/devices.json: its name, the A numbers it reports in its information packet
 * (AirPods only, from LibrePods), its Bluetooth product id (from MagicPodsCore), and whether it has
 * Adaptive Audio.
 */
public data class AppleModel(val name: String, val form: Form, val modelNumbers: List<String>, val productId: Int, val adaptive: Boolean, val b2p: Boolean = false, val bcd: Boolean = false, val features: List<String> = emptyList()) {
    /** True when Apple's Beats app lists [feature] for this model (products_descriptor.json). */
    public fun has(feature: String): Boolean = feature in features
}

/** Every AirPods and Beats model PairFree knows, and how a paired device is recognised as one. */
public object AppleModels {
    private val SPACE_PLUS = Regex("""\s+\+""")
    private val SPACE = Regex("""\s+""")
    private val b2pModels: List<Pair<AppleModel, String>> by lazy {
        APPLE_MODELS.filter { it.b2p }.sortedByDescending { it.name.length }.map { it to normal(it.name) }
    }
    private val bcdModels: List<Pair<AppleModel, String>> by lazy {
        APPLE_MODELS.filter { it.bcd }.sortedByDescending { it.name.length }.map { it to normal(it.name) }
    }

    public val ALL: List<AppleModel> get() = APPLE_MODELS

    /** The model that reports [number] ("A3048"), or null. */
    public fun byModelNumber(number: String?): AppleModel? = APPLE_MODELS.firstOrNull { number != null && number in it.modelNumbers }

    /**
     * True for a paired device that speaks Apple's accessory protocol: it lists Apple's accessory
     * service ([AppleWire.SERVICE_UUID]), as LibrePods checks, else "AirPods" is in its name. Beats are
     * known by the service alone: the ones on Beats' own chips use another protocol.
     */
    public fun identify(name: String, uuids: List<String>): Boolean =
        uuids.any { it.equals(AppleWire.SERVICE_UUID, ignoreCase = true) } || name.contains(AIRPODS, ignoreCase = true) || b2p(name) != null || bcd(name) != null

    /**
     * The Beats on Apple's chips that Apple's Beats app controls over an ordinary serial channel with the B2P protocol
     * (docs/apple/B2P.md), by the model named in [name] (the user's own part of the name may surround it).
     */
    public fun b2p(name: String?): AppleModel? {
        val n = normal(name ?: return null)
        return b2pModels.firstOrNull { n.contains(it.second) }?.first
    }

    /** The older Beats that Apple's Beats app controls with the BCD protocol (docs/apple/B2P.md). */
    public fun bcd(name: String?): AppleModel? {
        val n = normal(name ?: return null)
        return bcdModels.firstOrNull { n.contains(it.second) }?.first
    }

    /** A session for the Beats named [name], or null when it speaks neither B2P nor BCD. */
    public fun beatsSession(name: String?): BeatsControl? =
        b2p(name)?.let { BeatsSession(it) } ?: bcd(name)?.let { BcdSession(it) }

    private fun normal(s: String) = s.lowercase().replace(SPACE_PLUS, "+").replace(SPACE, " ").trim()

    /** The screens' [Model] for a model name as PairFree shows it, with [form] for one PairFree does not know. */
    public fun model(name: String?, form: Form? = null): Model? {
        val n = name?.takeIf { it.isNotBlank() } ?: return null
        val known = APPLE_MODELS.firstOrNull { it.name == n }
        return Model(n, listOf(n), FAMILY, fitKeepsAnc = true, form = known?.form ?: form ?: Form.EARBUDS)
    }

    private const val AIRPODS = "AirPods"
    private const val FAMILY = "APPLE"
}
