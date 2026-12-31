package io.github.omegadestroyer.pairfree.protocol.edifier

/**
 * The Edifier expansion of the upstream 0.45.0 sync, additive behind Sonin's own Edifier core.
 * Sonin's session ([EdifierTalk]) is not replaced: it keeps the 269-product catalogue (266
 * Bluetooth, 3 USB-C catalogued only, 42 speakers), the D8 fingerprint gating every feature, and
 * the W820NB Plus as the only model tried on hardware. Upstream's Edifier (231 published models,
 * not tried on any device) is narrower, so only what Sonin lacks is taken: the two per-model wire
 * facts its catalogue records, as an advisory hint for the framing negotiation Sonin already
 * runs (v1, then v2 plaintext, then v2 XOR, locked by the first valid reply). The hint never
 * overrides a reply, and it does not name the W820NB Plus, so the tested path is unchanged.
 * Nothing is offered from these sets alone: features still wait for the D8 fingerprint.
 */
public object EdifierExpansion045 {
    /** Models whose app framing is the older single-byte-length v1 frame. */
    public val V1: Set<String> = setOf(
        "Air+", "BH10", "DreamPods 2", "DreamPods Pro", "Ejoy5", "FitPods", "FitPods DSP",
        "FitPods 冇心版", "FunBuds 小黄人", "Lolli Pods Pro", "Lolli Pro 2S", "NeoBuds Pro",
        "Retro pro", "TWS NB2 Pro", "TWS NB3", "W200BT Plus", "W280NB", "W300BT Plus",
        "W820NB", "W820NB 双金标版", "W820NB经典版",
    )

    /** Models whose payloads the app XORs with 0xA5 (Sonin's v2 XOR negotiation already detects this from the battery reply). */
    public val ENCRYPTED: Set<String> = setOf(
        "Atom ANC", "Atom CC", "Atom Lace", "Auro Clip", "BH 8", "Comfo Clip", "Comfo Clip Q",
        "Comfo Clip Q2", "Comfo Clip Ultra", "Comfo Fit", "Comfo Fit Ⅱ", "Comfo Run", "Comfo SE",
        "Comfo Solo", "Evo Open", "Evo Pro", "Evo Space", "FitBuds Pro", "FitClip Ultra",
        "FitFree Turbo", "GT3", "GX07", "H1000 光年", "Halo Clip", "Halo Space", "K750W",
        "K750W Air", "LS820NB PRO", "LS880NB Pro 龙吟版", "Lolli 3", "Lolli ANC", "Lolli Pro 2",
        "Lolli Pro 3", "Lolli Spark", "Lolli3 ANC", "LolliClip", "LolliClip AI", "LolliClip SE",
        "MT6", "Magic ANC", "MiniBuds2", "NeoBuds Evo", "NeoBuds Planar", "NeoBuds Pro 3",
        "NeoBuds Pro 5", "NeoBuds S", "NeoDots", "NewSound Clip", "Retro Pro 2",
        "STAX SPIRIT S10", "STAX SPIRIT S3", "STAX SPIRIT S5", "Shiny 流光", "TWS1 ANC",
        "TWS1 Air", "TWS1 Pro 2", "TWS5 Pro", "W200BT Free", "W210BT", "W280NB Pro",
        "W820NB三金标版", "W820NB空间音频版", "W820NB臻品版", "W830NB", "W860NB Pro", "W900NB",
        "WE-BASS", "X Clip", "X Fit", "X200BT", "Z3 Pro", "Zero Clip", "Zero Open", "Zero Pro",
        "悦影耳夹",
    )

    /** The framing to try first for [modelName], or null where upstream records nothing and Sonin's order stands. */
    public fun firstFraming(modelName: String?): EdifierFraming? = when {
        modelName == null -> null
        modelName in V1 -> EdifierFraming.V1
        modelName in ENCRYPTED -> EdifierFraming.V2
        else -> null
    }

    /** True where upstream records the XOR payload for [modelName]; a hint only, the battery reply still decides. */
    public fun expectsXor(modelName: String?): Boolean = modelName != null && modelName in ENCRYPTED
}
