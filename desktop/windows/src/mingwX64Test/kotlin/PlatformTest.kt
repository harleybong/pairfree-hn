package io.github.omegadestroyer.pairfree.windows

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlatformTest {
    @Test
    fun aRegionalLocaleDecidesByItsLanguagePrefix() {
        assertEquals("pt-BR", normalizeLanguageTag("pt-PT"))
        assertEquals("es", normalizeLanguageTag("es-MX"))
        assertEquals("zh-CN", normalizeLanguageTag("zh-TW"))
        assertNull(normalizeLanguageTag("xx-YY"))
        assertNull(normalizeLanguageTag(null))
    }

    @Test
    fun aSecondStartsSectionSurvivesTheTrip() {
        for (name in listOf("earbuds", "profiles", "automation", "settings", "devices")) {
            assertEquals(name, sectionName(sectionCode(name)))
        }
        assertEquals(0, sectionCode(null))
        assertEquals(0, sectionCode("nonsense"))
        assertNull(sectionName(0))
    }

    @Test
    fun aRememberedPlaceIsClampedIntoTheWorkArea() {
        val work = intArrayOf(0, 0, 1920, 1040)
        assertEquals(100 to 100, clampedPosition(100, 100, 860, 720, work))
        assertEquals(1060 to 320, clampedPosition(5000, 5000, 860, 720, work))
        assertEquals(0 to 0, clampedPosition(-500, -500, 860, 720, work))
        // A second monitor to the left keeps its own coordinates.
        val left = intArrayOf(-1920, 0, 0, 1040)
        assertEquals(-1500 to 100, clampedPosition(-1500, 100, 860, 720, left))
    }

    @Test
    fun foldersCompareHoweverTheyAreWritten() {
        assertTrue(sameFolder("C:\\Users\\x\\AppData\\Local\\Programs\\Sonin\\", "c:/users/x/appdata/local/programs/sonin"))
        assertFalse(sameFolder("C:\\Program Files\\Sonin", "C:\\Users\\x\\Sonin"))
        assertFalse(sameFolder("", "C:\\Sonin"))
    }

    @Test
    fun updateReasonsFollowTheLanguage() {
        assertEquals("cancelado", SelfUpdate.reason("pt-BR", "cancelled"))
        assertEquals("la firma no coincide", SelfUpdate.reason("es", "signature"))
        assertEquals("download failed", SelfUpdate.reason("en", "download"))
    }
}
