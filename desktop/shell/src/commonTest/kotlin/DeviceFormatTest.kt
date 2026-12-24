package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.protocol.Form
import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceFormatTest {
    @Test
    fun stemBudsByFamily() {
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(Form.EARBUDS, "QCY MeloBuds A30"))
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(Form.EARBUDS, "Galaxy Buds3 Pro"))
        assertEquals(DeviceFormat.STEM_BUDS, deviceFormat(null, "AirPods Pro"))
    }

    @Test
    fun stemlessBudsByFamily() {
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "Galaxy Buds2 Pro"))
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "WF-1000XM5"))
        assertEquals(DeviceFormat.STEMLESS_BUDS, deviceFormat(Form.EARBUDS, "Soundcore Space A40"))
    }

    @Test
    fun headsetAndSpeakerComeFromTheForm() {
        assertEquals(DeviceFormat.HEADSET, deviceFormat(Form.HEADPHONES, "Edifier W820NB Plus"))
        assertEquals(DeviceFormat.SPEAKER, deviceFormat(Form.SPEAKER, "JBL Bar 2.1"))
    }

    @Test
    fun unknownBudsStayNeutral() {
        assertEquals(DeviceFormat.NEUTRAL, deviceFormat(Form.EARBUDS, "Some Buds X1"))
        assertEquals(DeviceFormat.NEUTRAL, deviceFormat(null, ""))
    }
}
