package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.protocol.Form

/**
 * The shape of the connected product, for its drawing (the Sonin 3.0 preview,
 * previas-estilo/sonin.html and sonin-notificacoes.html): stem buds, stemless
 * buds, an over-ear headset and a speaker. [NEUTRAL] is a pair of buds with no
 * stem claimed either way, for a model whose shape the catalogue does not
 * tell: a neutral drawing of the kind, never a wrong model. The same
 * classification Android draws by, so both platforms show the same format.
 */
enum class DeviceFormat { STEM_BUDS, STEMLESS_BUDS, HEADSET, SPEAKER, NEUTRAL }

/**
 * The format of a product of [form] called [name]. Headphones and speakers
 * come from the model table's form. Earbuds have no stem field in the
 * catalogue, so only families whose shape is settled are named here, by
 * their Bluetooth name; anything else is [DeviceFormat.NEUTRAL] rather than
 * a guess.
 */
fun deviceFormat(form: Form?, name: String): DeviceFormat = when (form) {
    Form.HEADPHONES -> DeviceFormat.HEADSET
    Form.SPEAKER -> DeviceFormat.SPEAKER
    else -> {
        val n = name.lowercase()
        when {
            // Stemless families. Galaxy Buds gained stems at the Buds3, so the
            // stem rule below is read first for those names.
            STEM_BUDS.any { it in n } -> DeviceFormat.STEM_BUDS
            STEMLESS_BUDS.any { it in n } -> DeviceFormat.STEMLESS_BUDS
            else -> DeviceFormat.NEUTRAL
        }
    }
}

private val STEM_BUDS = listOf(
    "melobuds", "airpods", "buds3", "buds 3", "nothing ear", "ear (", "freebuds",
    "earfun air", "capsule3", "air3", "air4", "air5", "t13", "t21", "ht05",
)

private val STEMLESS_BUDS = listOf(
    "galaxy buds", "pixel buds", "wf-1000", "wf-c", "linkbuds", "quietcomfort earbuds",
    "qc earbuds", "jabra elite", "momentum true wireless", "eah-az", "buds pro",
    "buds2", "buds fe", "buds live", "soundcore liberty", "liberty 4", "space a40",
)
