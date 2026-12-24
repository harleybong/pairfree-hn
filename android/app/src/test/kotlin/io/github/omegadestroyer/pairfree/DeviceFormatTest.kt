package io.github.omegadestroyer.pairfree

import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.ui.DeviceFormat
import io.github.omegadestroyer.pairfree.ui.deviceFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The Sonin 3.0 drawing follows the connected format, and never guesses a model. */
class DeviceFormatTest {
    @Test fun stemBudsDrawWithStems() {
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(Form.EARBUDS, "QCY MeloBuds A30"))
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(Form.EARBUDS, "Galaxy Buds3 Pro"))
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(Form.EARBUDS, "AirPods Pro"))
    }

    @Test fun stemlessBudsDrawWithoutStems() {
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "Galaxy Buds2 Pro"))
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "Pixel Buds Pro"))
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "WF-1000XM5"))
    }

    @Test fun headsetAndSpeakerComeFromTheForm() {
        assertEquals(DeviceFormat.HEADSET, deviceFormat(Form.HEADPHONES, "WH-1000XM5"))
        assertEquals(DeviceFormat.SPEAKER, deviceFormat(Form.SPEAKER, "Some Speaker"))
    }

    @Test fun recognisedSpeakersDrawAsWhatTheyAre() {
        // The JBL Bar is a soundbar with its subwoofer, the LG PK5 an upright
        // portable: never one generic box for both.
        assertEquals(DeviceFormat.SOUNDBAR, deviceFormat(Form.SPEAKER, "JBL Bar 2.1"))
        assertEquals(DeviceFormat.SOUNDBAR, deviceFormat(null, "JBL Bar 2.1 Deep Bass"))
        assertEquals(DeviceFormat.SPEAKER, deviceFormat(null, "LG-PK5(3F)"))
        assertEquals(
            DeviceFormat.SOUNDBAR,
            io.github.omegadestroyer.pairfree.ui.speakerFormat(
                io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind.SOUNDBAR,
            ),
        )
        assertEquals(
            DeviceFormat.SPEAKER,
            io.github.omegadestroyer.pairfree.ui.speakerFormat(
                io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind.PORTABLE,
            ),
        )
    }

    @Test fun unknownEarbudsStayNeutral() {
        assertEquals(DeviceFormat.NEUTRAL, deviceFormat(Form.EARBUDS, "Some New Buds X1"))
        assertEquals(DeviceFormat.NEUTRAL, deviceFormat(null, ""))
    }
}
