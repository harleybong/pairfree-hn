package io.github.omegadestroyer.pairfree.protocol.speakers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The speaker and soundbar catalogue: recognition by announced name, and support stated only as far as the makers' own pages and manuals go. */
class SpeakerCatalogTest {
    @Test
    fun theJblBar21IsRecognisedWithItsInputsAndNoInventedControl() {
        val bar = SpeakerCatalog.fromName("JBL Bar 2.1")!!
        assertEquals("jbl_bar_2_1", bar.id)
        assertEquals(SpeakerKind.SOUNDBAR, bar.kind)
        assertTrue(bar.detailed)
        assertTrue(bar.hasHdmiArc)
        assertFalse(bar.hasBattery)
        // Phone audio and phone EQ are PairFree's to do; source, bass and surround are the bar's own.
        assertTrue(bar.canDo("bluetooth_audio"))
        assertTrue(bar.canDo("phone_eq"))
        assertEquals(SupportRoute.ON_DEVICE, bar.capability("bass")!!.route)
        assertEquals(SupportRoute.ON_DEVICE, bar.capability("surround")!!.route)
        assertEquals(SupportRoute.NOT_AVAILABLE, bar.capability("battery")!!.route)
        // The Deep Bass is itself, not the Bar 2.1 by prefix.
        assertEquals("jbl_bar_2_1_deep_bass", SpeakerCatalog.fromName("JBL Bar 2.1 Deep Bass")!!.id)
        // A name-only Bar claims recognition and phone audio, nothing else.
        val bar91 = SpeakerCatalog.fromName("JBL Bar 9.1")!!
        assertFalse(bar91.detailed)
        assertEquals(listOf(SpeakerInput.BLUETOOTH), bar91.inputs)
        assertNull(bar91.capability("bass"))
    }

    @Test
    fun theLgPk5IsRecognisedByItsAnnouncedNameWithManualOnlyControls() {
        for (name in listOf("LG-PK5", "LG-PK5(3F)", "LG-PK5W", "LG XBOOM Go PK5")) {
            assertEquals("lg_xboom_go_pk5", SpeakerCatalog.fromName(name)!!.id, name)
        }
        val pk5 = SpeakerCatalog.fromName("LG-PK5(3F)")!!
        assertEquals(SpeakerKind.PORTABLE, pk5.kind)
        assertEquals(18, pk5.batteryHours)
        assertFalse(pk5.hasHdmiArc)
        // EQ modes, lighting and Dual Play exist on the speaker; PairFree describes, the buttons do.
        assertEquals(
            listOf("clear_vocal_enhanced_bass", "clear_vocal", "enhanced_bass", "standard"),
            pk5.capability("eq_modes")!!.options,
        )
        assertEquals(SupportRoute.ON_DEVICE, pk5.capability("eq_modes")!!.route)
        assertEquals(listOf("party", "water", "forest", "my_style", "off"), pk5.capability("lighting")!!.options)
        assertEquals(SupportRoute.MAKER_APP, pk5.capability("lighting_custom")!!.route)
        assertEquals(SupportRoute.ON_DEVICE, pk5.capability("dual_play")!!.route)
        // Battery bands from the LED; a percentage is not available and is said so.
        assertEquals(listOf("high", "mid", "low"), pk5.capability("battery")!!.options)
        assertEquals(SupportRoute.NOT_AVAILABLE, pk5.capability("battery_percent")!!.route)
        assertTrue(pk5.canDo("phone_eq"))
        // The PK7 is catalogued as the Dual Play partner the PK5 manual names, and no further.
        val pk7 = SpeakerCatalog.fromName("LG-PK7")!!
        assertFalse(pk7.detailed)
        assertEquals(SupportRoute.ON_DEVICE, pk7.capability("dual_play")!!.route)
        assertNull(pk7.batteryHours)
    }

    @Test
    fun renamedAndUnknownDevicesMatchNothing() {
        assertNull(SpeakerCatalog.fromName(""))
        assertNull(SpeakerCatalog.fromName("Living room"))
        assertNull(SpeakerCatalog.fromName("JBL Flip 6"))
        assertNull(SpeakerCatalog.fromName("LG-PK55"))
        assertNull(SpeakerCatalog.fromName("JBL Bar 2.10"))
    }

    @Test
    fun everyEntryStatesItsSourceAndUniqueIds() {
        assertEquals(SpeakerCatalog.ALL.size, SpeakerCatalog.ALL.map { it.id }.distinct().size)
        assertTrue(SpeakerCatalog.ALL.all { it.source.isNotEmpty() })
        assertTrue(SpeakerCatalog.ALL.all { it.canDo("bluetooth_audio") && it.canDo("phone_eq") })
    }
}
