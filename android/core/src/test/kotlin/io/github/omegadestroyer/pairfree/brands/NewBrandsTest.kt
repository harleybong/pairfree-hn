package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.protocol.newbrands.NewBrand
import io.github.omegadestroyer.pairfree.rows.RowWords
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The upstream-0.45 brands in core: recognised, worded with already-translated strings, and not yet offered as controlled. */
class NewBrandsTest {

    @Test
    fun allNewBrandsAwaitHardwareAndNoneIsRegisteredYet() {
        assertEquals(11, NewBrandCore.ALL.size)
        assertEquals(NewBrandCore.ALL, NewBrandCore.awaitingHardware)
        // Dormant by design: Brands.ALL holds only brands with a Maker, tables, session and hardware path.
        assertTrue(Brands.ALL.none { it.brand.name in NewBrand.entries.map { brand -> brand.name } })
    }

    @Test
    fun recognitionAndOfficialAppsComeFromTheCatalogue() {
        assertEquals(NewBrand.BOAT, NewBrandCore.fromName("boAt Airdopes 141"))
        assertEquals(NewBrand.VIVO, NewBrandCore.fromName("iQOO TWS 1"))
        assertNull(NewBrandCore.fromName("EDIFIER W820NB Plus"))
        assertEquals("HONOR AI Space", NewBrandCore.officialApp(NewBrand.HONOR))
        assertEquals("UGREEN Audio", NewBrandCore.officialApp(NewBrand.UGREEN))
    }

    @Test
    fun sharedRowsUseOnlyAlreadyTranslatedStringNames() {
        val words = RowWords(listOf(NewBrandCore.rows))
        assertEquals("noise_control", words.title("newbrand_anc")!!.name)
        assertEquals("setting_eq_preset", words.title("newbrand_eq_preset")!!.name)
        assertEquals("action_game_mode", words.title("newbrand_game_mode")!!.name)
        assertEquals(listOf("action_off"), words.option("newbrand_anc", "off")!!.map { it.name })
        assertEquals(listOf("setting_anc"), words.option("newbrand_anc", "anc")!!.map { it.name })
        assertEquals(listOf("setting_ambient_sound"), words.option("newbrand_anc", "ambient")!!.map { it.name })
    }
}
