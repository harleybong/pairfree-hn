package io.github.omegadestroyer.pairfree.linux

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SystemLanguageTest {
    @Test
    fun aRegionalLocaleDecidesByItsLanguagePrefix() {
        assertEquals("pt-BR", normalizeLanguageTag("pt_PT.UTF-8"))
        assertEquals("pt-BR", normalizeLanguageTag("pt-BR"))
        assertEquals("es", normalizeLanguageTag("es_MX"))
        assertEquals("zh-CN", normalizeLanguageTag("zh_TW.UTF-8"))
        assertEquals("en", normalizeLanguageTag("en_GB"))
        assertEquals("de", normalizeLanguageTag("de_DE@euro"))
    }

    @Test
    fun noLanguageOrAnUnknownOneGivesNothing() {
        assertNull(normalizeLanguageTag(null))
        assertNull(normalizeLanguageTag(""))
        assertNull(normalizeLanguageTag("C"))
        assertNull(normalizeLanguageTag("POSIX"))
        assertNull(normalizeLanguageTag("xx_YY"))
    }

    @Test
    fun updateReasonsFollowTheLanguage() {
        assertEquals("cancelado", SelfUpdate.reason("pt-BR", "cancelled"))
        assertEquals("la descarga falló", SelfUpdate.reason("es", "download"))
        assertEquals("download failed", SelfUpdate.reason("en", "download"))
    }
}
