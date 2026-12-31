package io.github.omegadestroyer.pairfree.protocol.newbrands

/**
 * The brands PairFree upstream added between 0.34 and 0.45.0 (GPL-3.0, read as text from the public
 * repository at tag v0.45.0 for the Sonin 3.3.0 sync), ported additively: recognition, the official
 * app's name, the wire family and the frame codecs ([NewBrandFrames]) land first, behind no user
 * facing claim. Nothing here registers a [io.github.omegadestroyer.pairfree.protocol.Maker] or a
 * brand spec yet: that wiring needs the generated model tables (`data/<brand>/`, outside this
 * front's scope) and the exhaustive `when`s in app and desktop, and every one of these brands is
 * still awaiting hardware in Sonin (upstream itself says "not tried on any device" for all of them
 * except Denon's PerL Pro, tried there over Windows SPP only). HONOR already reaches Sonin through
 * the Huawei core (`protocol/huawei/HonorPeers.kt`); its entry here records the upstream split
 * without moving that working path. Edifier is not here: Sonin's own Edifier core (269 products,
 * W820NB Plus tried) stays, see `protocol/edifier/EdifierExpansion045.kt`.
 */
public enum class NewBrand(
    /** The name shown for the brand. A proper name, so not translated. */
    public val display: String,
    /** The maker's own app, as upstream names it. */
    public val officialApp: String,
    /** Whole words of a Bluetooth name that are this brand's. */
    public val brandWords: List<String>,
    /** Model-code prefixes that name the brand without its word (Technics' `EAH-`). */
    public val modelPrefixes: List<String> = emptyList(),
    /** The wire family upstream read for the brand; the codec, where one is ported, is in [NewBrandFrames]. */
    public val wireFamily: String,
    /** True only where upstream tried real hardware. Sonin has tried none of these yet. */
    public val upstreamHardwareTried: Boolean = false,
) {
    HONOR("HONOR", "HONOR AI Space", listOf("HONOR"), wireFamily = "Huawei MBB frame (5A, CRC-16/XMODEM), already in Sonin's Huawei core"),
    BOAT("boAt", "boAt Hearables", listOf("BOAT"), wireFamily = "five families (Airoha, BES, Bluetrum ABmate, CEVA, JieLi, Wuqi); Bluetrum codec ported"),
    GOBOULT("GOBOULT", "Goboult Amp", listOf("GOBOULT"), wireFamily = "Bluetrum ABmate and JieLi; Bluetrum codec ported"),
    TECHNICS("Technics", "Technics Audio Connect", listOf("TECHNICS"), modelPrefixes = listOf("EAH-"), wireFamily = "Airoha RACE with Panasonic commands"),
    HOCO("HOCO", "hoco.music", listOf("HOCO"), wireFamily = "Bluetrum ABmate and JieLi; Bluetrum codec ported"),
    SHOKZ("Shokz", "Shokz", listOf("SHOKZ"), wireFamily = "Shokz TLV frame (A5 5A, CRC-16/MAXIM); codec ported"),
    LENOVO("Lenovo", "Smart Wearable+ or Smart Wearable", listOf("LENOVO"), wireFamily = "BN frame (42 4E, LE items, 32-bit sum); codec ported"),
    PHILIPS("Philips", "Philips Headphones", listOf("PHILIPS"), wireFamily = "Philips API Command frame (FF 01 LEN 04 71, XOR); codec ported"),
    UGREEN("UGREEN", "UGREEN Audio", listOf("UGREEN"), wireFamily = "AA frame (CRC16/CCITT-FALSE over the payload); codec ported"),
    VIVO("vivo/iQOO", "vivo TWS", listOf("VIVO", "IQOO", "JOVI"), wireFamily = "vivo GAIA packet; outer envelope inferred upstream, not read, codec flagged as such"),
    DENON("Denon", "Denon Headphones", listOf("DENON", "PERL"), wireFamily = "GAIA (Nura and Qualcomm conventions on one SPP stream)", upstreamHardwareTried = true),
    ;

    /** Every brand here still awaits a hardware test in Sonin before it may be offered as controlled. */
    public val awaitingHardware: Boolean get() = true
}

/** Recognition of the upstream-0.45 brands by Bluetooth name alone, whole words only, never guessed. */
public object NewBrands {
    /** The upstream release these facts were read from. */
    public const val UPSTREAM_VERSION: String = "0.45.0"

    private val WORD_SPLIT = Regex("[^A-Z0-9+]+")

    /**
     * The one new brand [name] is, or null. A brand word must be a whole word (`boAt` in
     * "boAt Airdopes", not inside another word), a model prefix must start the name (Technics'
     * `EAH-AZ80`), and two brands claiming one name leave it unclaimed, as [io.github.omegadestroyer.pairfree.protocol.Identify] does.
     */
    public fun fromName(name: String): NewBrand? {
        val n = name.trim()
        if (n.isEmpty()) return null
        val words = n.uppercase().split(WORD_SPLIT).filter { it.isNotEmpty() }
        val claims = NewBrand.entries.filter { brand ->
            brand.brandWords.any { it in words } ||
                brand.modelPrefixes.any { n.uppercase().startsWith(it) }
        }
        return claims.singleOrNull()
    }
}
