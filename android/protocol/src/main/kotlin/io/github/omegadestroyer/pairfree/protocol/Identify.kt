package io.github.omegadestroyer.pairfree.protocol

import io.github.omegadestroyer.pairfree.protocol.baseus.BaseusModels
import io.github.omegadestroyer.pairfree.protocol.beyerdynamic.BeyerModels
import io.github.omegadestroyer.pairfree.protocol.cambridge.CambridgeModels
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierModels
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierServices
import io.github.omegadestroyer.pairfree.protocol.fairbuds.FairbudsModel
import io.github.omegadestroyer.pairfree.protocol.kz.KzModels
import io.github.omegadestroyer.pairfree.protocol.motorola.MotorolaModels
import io.github.omegadestroyer.pairfree.protocol.oneplus.OneplusModels
import io.github.omegadestroyer.pairfree.protocol.oneplus.OneplusWire

import io.github.omegadestroyer.pairfree.protocol.apple.AppleModels
import io.github.omegadestroyer.pairfree.protocol.apple.AppleWire
import io.github.omegadestroyer.pairfree.protocol.bose.BoseModels
import io.github.omegadestroyer.pairfree.protocol.earfun.EarfunModels
import io.github.omegadestroyer.pairfree.protocol.dell.DellProduct
import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiModels
import io.github.omegadestroyer.pairfree.protocol.jabra.JabraModels
import io.github.omegadestroyer.pairfree.protocol.jabra.fromName
import io.github.omegadestroyer.pairfree.protocol.jbl.AvneraModels
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModels
import io.github.omegadestroyer.pairfree.protocol.nothing.NothingModels
import io.github.omegadestroyer.pairfree.protocol.nothing.NothingWire
import io.github.omegadestroyer.pairfree.protocol.onemore.OneMoreModels
import io.github.omegadestroyer.pairfree.protocol.pixel.PixelModels
import io.github.omegadestroyer.pairfree.protocol.qcy.JieliWire
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyModels
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyWire
import io.github.omegadestroyer.pairfree.protocol.samsung.SamsungModels
import io.github.omegadestroyer.pairfree.protocol.sennheiser.Gaia2Models
import io.github.omegadestroyer.pairfree.protocol.sennheiser.Gaia2Wire
import io.github.omegadestroyer.pairfree.protocol.sennheiser.NautilusModels
import io.github.omegadestroyer.pairfree.protocol.sennheiser.NautilusWire
import io.github.omegadestroyer.pairfree.protocol.sennheiser.SennheiserModels
import io.github.omegadestroyer.pairfree.protocol.moondrop.MoondropModels
import io.github.omegadestroyer.pairfree.protocol.sennheiser.SennheiserWire
import io.github.omegadestroyer.pairfree.protocol.sony.SonyModels
import io.github.omegadestroyer.pairfree.protocol.sony.SonyWire
import io.github.omegadestroyer.pairfree.protocol.skullcandy.SkullcandyModels
import io.github.omegadestroyer.pairfree.protocol.skullcandy.SkullcandyServices
import io.github.omegadestroyer.pairfree.protocol.soundcore.SoundcoreModels
import io.github.omegadestroyer.pairfree.protocol.teufel.TeufelModels
import io.github.omegadestroyer.pairfree.protocol.xiaomi.XiaomiModels
import io.github.omegadestroyer.pairfree.protocol.yandex.YandexModels
import io.github.omegadestroyer.pairfree.protocol.yandex.YandexWire

/** The brands PairFree controls. */
public enum class Maker { SOUNDPEATS, SOUNDCORE, SAMSUNG, SONY, BOSE, JBL, APPLE, NOTHING, PIXEL, QCY, ONEMORE, EARFUN, CAMBRIDGE, ONEPLUS, SENNHEISER, JABRA, SKULLCANDY, HUAWEI, BASEUS, DELL, FAIRBUDS, MOONDROP, EDIFIER, YANDEX, BEYERDYNAMIC, TEUFEL, MOTOROLA, KZ, XIAOMI }

/**
 * Which brand a paired device is, from what Android keeps for it: its Bluetooth name and the services it lists
 * (data/identify.json, docs/DESIGN.md, Finding the earbuds). Brand first, model later: each brand's own code then
 * picks the model, and its protocol reports the model once connected.
 *
 * 1. A name in the not-ours list ([IdentifyTables.NOT_OURS]) is no brand of ours.
 * 2. A whole word of the name that is one brand's ([IdentifyTables.BRAND_WORDS]), or the name as exactly one
 *    brand's model name, decides over a listed service: services collide across brands (a QCY MeloBuds A30 on
 *    Windows listed a UUID the Edifier catalogue claims for its ZX3, and was taken for Edifier), while the
 *    name the earbuds announce is theirs. Sony's model names match as Sony matches them: they hold no brand word.
 * 3. Else a service only one brand's devices list decides; with two such brands and a silent name, nothing.
 *
 * Two brands claiming a device by name leave it out rather than guess, unless one listed service decides.
 */
public object Identify {
    private val WORD_SPLIT = Regex("[^A-Z0-9+\u0400-\u04FF]+")
    private val notOursWords: List<List<String>> by lazy { IdentifyTables.NOT_OURS.map(::words) }

    public fun maker(name: String, uuids: List<String>): Maker? {
        val n = name.trim()
        val words = words(n)
        if (notOursWords.any { phrase -> containsPhrase(words, phrase) }) return null
        val serviceUuids = uuids.map { it.lowercase() }
        val byService = Maker.entries.filter { hasOwnService(it, serviceUuids) }
        // The name decides over a listed service: services collide across brands (OnePlus's may sit on other
        // makers' OPPO-based chips, issue #30; a QCY MeloBuds A30 on Windows listed a UUID the Edifier
        // catalogue claims for its ZX3 and was taken for Edifier), while the announced name is the earbuds' own.
        byName(Maker.entries, n, words)?.value?.let { return it }
        // A silent or ambiguous name leaves it to the services: one brand's service decides, two leave it out.
        return byService.singleOrNull()
    }

    /** Step 2 over [candidates]: a brand word of the name, else the name as a model name; null when neither says. */
    private fun byName(candidates: List<Maker>, name: String, words: List<String>): Claim? =
        single(candidates.filter { m -> IdentifyTables.BRAND_WORDS.getValue(m.name).any { w -> containsPhrase(words, words(w)) } })
            ?: single(candidates.filter { modelName(it, name) })

    /** The one maker in [makers]; null inside when two or more claim it (left out), and no result when none does. */
    private fun single(makers: List<Maker>): Claim? = when (makers.size) {
        0 -> null
        1 -> Claim(makers[0])
        else -> Claim(null)
    }

    private class Claim(val value: Maker?)

    private fun hasOwnService(m: Maker, list: List<String>): Boolean {
        return when (m) {
            Maker.SOUNDCORE -> list.any(SoundcoreModels::isVendorService)
            Maker.EDIFIER -> list.any(EdifierServices::isVendorService)
            Maker.SAMSUNG -> SamsungModels.hasOwnService(list)
            Maker.SONY -> SonyWire.SET1_SERVICE.lowercase() in list || SonyWire.SET2_SERVICE.lowercase() in list
            Maker.BOSE -> BoseModels.hasService(list)
            Maker.APPLE -> AppleWire.SERVICE_UUID.lowercase() in list
            Maker.NOTHING -> NothingWire.SERVICE_UUID.lowercase() in list
            Maker.ONEPLUS -> OneplusWire.SPP_UUID.lowercase() in list
            Maker.PIXEL -> PixelModels.hasService(list) || PixelModels.isFirstGeneration(list)
            // QCY's JieLi RCSP service and its older custom service; other JieLi brands may list them too, so the name still decides first.
            Maker.QCY -> JieliWire.SERVICE.lowercase() in list || QcyWire.SERVICE.lowercase() in list
            // Sennheiser's GAIA 3 serial service (its own UUID, not Qualcomm's) and the one that differs in its last letter for GAIA v2: Smart Control opens them.
            Maker.SENNHEISER -> SennheiserWire.CLASSIC_UUID.lowercase() in list || Gaia2Wire.SPP_UUID.lowercase() in list || NautilusWire.SPP_UUID.lowercase() in list
            // The standard serial service, and Airoha's and JieLi's, which other brands' earbuds offer too.
            // Skullcandy's own serial services: the AT one its Airoha earbuds list and Bragi's RPC one (docs/skullcandy/PROTOCOL.md section 9).
            Maker.SKULLCANDY -> SkullcandyServices.AT.lowercase() in list || SkullcandyServices.RPC.lowercase() in list
            Maker.BEYERDYNAMIC -> BeyerModels.ownService(list) != null
            Maker.SOUNDPEATS, Maker.JBL, Maker.ONEMORE, Maker.EARFUN, Maker.CAMBRIDGE, Maker.JABRA, Maker.HUAWEI, Maker.BASEUS, Maker.DELL, Maker.FAIRBUDS, Maker.MOONDROP, Maker.TEUFEL, Maker.MOTOROLA, Maker.KZ, Maker.XIAOMI -> false
            // Yandex's state service (the same one a Drops earbud lists over GATT on the classic radio, docs/yandex/PROTOCOL.md section 2).
            Maker.YANDEX -> YandexWire.SERVICE.lowercase() in list
        }
    }

    private fun modelName(m: Maker, name: String): Boolean = when (m) {
        Maker.SOUNDPEATS -> Models.find(null, name) != null
        Maker.SOUNDCORE -> SoundcoreModels.fromName(name) != null
        Maker.SONY -> SonyModels.fromName(name) != null
        Maker.JBL -> JblModels.fromName(name) != null || AvneraModels.fromName(name) != null
        Maker.NOTHING -> NothingModels.fromName(name) != null
        Maker.PIXEL -> PixelModels.fromName(name) != null
        Maker.QCY -> QcyModels.fromName(name).isNotEmpty()
        Maker.ONEMORE -> OneMoreModels.fromName(name) != null
        Maker.EARFUN -> EarfunModels.fromName(name) != null
        Maker.CAMBRIDGE -> CambridgeModels.fromName(name) != null
        Maker.FAIRBUDS -> FairbudsModel.fromName(name) != null
        Maker.ONEPLUS -> OneplusModels.fromName(name) != null
        Maker.JABRA -> JabraModels.fromName(name) != null
        Maker.DELL -> DellProduct.fromName(name) != null
        Maker.MOONDROP -> MoondropModels.fromName(name) != null
        Maker.HUAWEI -> HuaweiModels.fromName(name) != null
        Maker.SKULLCANDY -> SkullcandyModels.fromName(name) != null
        Maker.BASEUS -> BaseusModels.fromName(name)?.supported == true
        Maker.BEYERDYNAMIC -> BeyerModels.fromName(name) != null
        Maker.SENNHEISER -> SennheiserModels.fromName(name) != null || Gaia2Models.fromName(name) != null || NautilusModels.fromName(name) != null
        // Galaxy Buds names hold "Galaxy"; Bose's "Bose"; the Beats that speak B2P are known by name.
        Maker.APPLE -> AppleModels.b2p(name) != null || AppleModels.bcd(name) != null
        Maker.EDIFIER -> EdifierModels.fromName(name) != null
        Maker.YANDEX -> YandexModels.fromName(name) != null
        Maker.TEUFEL -> TeufelModels.fromName(name) != null
        Maker.MOTOROLA -> MotorolaModels.fromName(name) != null
        Maker.KZ -> KzModels.fromName(name) != null
        Maker.XIAOMI -> XiaomiModels.fromName(name) != null
        Maker.SAMSUNG, Maker.BOSE -> false
    }

    /** The name's words, upper case: letters (Latin and Cyrillic), digits and +, split at anything else. */
    private fun words(s: String): List<String> = s.uppercase().split(WORD_SPLIT).filter { it.isNotEmpty() }

    private fun containsPhrase(words: List<String>, phrase: List<String>): Boolean =
        phrase.isNotEmpty() && (0..words.size - phrase.size).any { i -> phrase.indices.all { words[i + it] == phrase[it] } }
}
