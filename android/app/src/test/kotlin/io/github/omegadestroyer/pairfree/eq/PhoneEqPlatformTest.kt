package io.github.omegadestroyer.pairfree.eq

import io.github.omegadestroyer.pairfree.bluetooth.SoundLink
import io.github.omegadestroyer.pairfree.bluetooth.speakerDeviceOf
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Android side of Sonin 3.0 speakers: recognition, and when the phone EQ may be on. */
class PhoneEqPlatformTest {
    @Test fun theJblBarAndLgPk5AreRecognisedAsSpeakers() {
        val bar = speakerDeviceOf("AA:BB:CC:DD:EE:01", "JBL Bar 2.1", null)
        assertEquals("jbl_bar_2_1", bar?.model?.id)
        assertEquals(SpeakerKind.SOUNDBAR, bar?.model?.kind)
        assertTrue(bar?.model?.hasHdmiArc == true)

        val pk5 = speakerDeviceOf("AA:BB:CC:DD:EE:02", "LG-PK5(3F)", "Caixa da sala")
        assertEquals("lg_xboom_go_pk5", pk5?.model?.id)
        assertEquals(SpeakerKind.PORTABLE, pk5?.model?.kind)
        assertEquals("Caixa da sala", pk5?.shownName)
        assertEquals("AA:BB:CC:DD:EE:02", pk5?.eqKey)
    }

    @Test fun aRenamedOrUnknownDeviceIsNotGuessed() {
        assertNull(speakerDeviceOf("AA:BB:CC:DD:EE:03", "Caixa da sala", "JBL Bar 2.1"))
        assertNull(speakerDeviceOf("AA:BB:CC:DD:EE:04", "Some Earbuds", null))
        assertNull(speakerDeviceOf("AA:BB:CC:DD:EE:05", null, null))
        assertNull(speakerDeviceOf("AA:BB:CC:DD:EE:06", "  ", null))
    }

    @Test fun onlyTheActiveBluetoothRouteLetsTheEqApply() {
        assertEquals(PhoneEqRoute.BLUETOOTH, phoneEqRoute(SoundLink.ACTIVE))
        assertTrue(PhoneEq.reach(phoneEqRoute(SoundLink.ACTIVE)).applies)
        // Connected but playing elsewhere, absent, or unknown: the phone is not feeding the
        // device, and an HDMI ARC feed from a TV is exactly what must not be claimed as shaped.
        for (sound in listOf(SoundLink.CONNECTED, SoundLink.NOT_CONNECTED, SoundLink.UNKNOWN)) {
            assertEquals(PhoneEqRoute.UNKNOWN, phoneEqRoute(sound))
            assertTrue(!PhoneEq.reach(phoneEqRoute(sound)).applies)
        }
        assertEquals(PhoneEqReach.HDMI_NOT_AFFECTED, PhoneEq.reach(PhoneEqRoute.HDMI_ARC))
    }

    @Test fun theCurveAppliedIsTheActiveSpeakersOwn() {
        val bar = speakerDeviceOf("AA:BB:CC:DD:EE:01", "JBL Bar 2.1", null)!!
        val pk5 = speakerDeviceOf("AA:BB:CC:DD:EE:02", "LG-PK5(3F)", null)!!
        val bass = PhoneEq.PRESETS.first { it.name == "bass" }
        val settings = mapOf(
            bar.eqKey to PhoneEqSetting(enabled = true, profileId = bass.id, gainsDb = bass.gainsDb),
            pk5.eqKey to PhoneEqSetting(enabled = true, gainsDb = PhoneEq.FLAT),
        )
        // Both enabled, only the PK5 is the phone output: its curve, not the soundbar bass curve.
        assertEquals(
            pk5,
            phoneEqTarget(listOf(bar, pk5), { if (it == pk5.address) SoundLink.ACTIVE else SoundLink.CONNECTED }) {
                settings.getValue(it)
            },
        )
        // The soundbar on HDMI ARC from the TV is not the phone output: nothing applies.
        assertNull(
            phoneEqTarget(listOf(bar, pk5), { SoundLink.NOT_CONNECTED }) { settings.getValue(it) },
        )
        // A disabled curve never applies, even on the active route.
        assertNull(
            phoneEqTarget(listOf(bar), { SoundLink.ACTIVE }) { PhoneEqSetting(enabled = false, gainsDb = bass.gainsDb) },
        )
    }
}
