package io.github.omegadestroyer.pairfree.protocol.edifier

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The wire of the Edifier session, against the frames of the mEDIFIER capture (data/edifier/vectors.json). Only the W820NB Plus has been tried on hardware. */
class EdifierWireTest {
    private fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** One v1 reply frame for [command] and [payload]: BB LEN CMD PAYLOAD CHK_H CHK_L. */
    private fun reply(command: Int, payload: ByteArray): ByteArray {
        val out = ByteArray(payload.size + 5)
        out[0] = 0xBB.toByte()
        out[1] = (1 + payload.size).toByte()
        out[2] = command.toByte()
        payload.copyInto(out, 3)
        var sum = 0x2019
        for (i in 0 until payload.size + 3) sum += out[i].toInt() and 0xFF
        val check = sum and 0xFFFF
        out[payload.size + 3] = (check shr 8).toByte()
        out[payload.size + 4] = check.toByte()
        return out
    }

    /** A D8 fingerprint that offers renaming (byte 3 = 1, limit 24) and button modes (byte 16 > 0). */
    private fun fingerprint(): ByteArray = ByteArray(28).also { it[3] = 1; it[16] = 1; it[17] = 0x40; it[18] = 0x04 }

    /** [EdifierDesired] held in memory, for the re-apply tests. */
    private class Remembered(var name: String?, var buttons: Int?) : EdifierDesired {
        override fun name(): String? = name
        override fun buttons(): Int? = buttons
        override fun saveName(name: String) { this.name = name }
        override fun saveButtons(mask: Int) { buttons = mask }
    }

    @Test
    fun catalogueHoldsEveryConnectProduct() {
        assertEquals(269, EdifierModels.ALL.size)
        assertEquals(listOf("W820NB Plus"), EdifierModels.ALL.filter { it.tested }.map { it.name })
        assertEquals("W820NB Plus", EdifierModels.fromUuids(listOf("0000a500-0000-1000-8000-00805f9b34fb"))?.name)
        assertEquals("W860NB Pro", EdifierModels.fromName("EDIFIER W860NB Pro")?.name)
        // A shared name never decides the model alone; the search UUID does.
        assertEquals(null, EdifierModels.fromName("EDIFIER NeoBuds Pro"))
        assertEquals(118, EdifierModels.fromUuids(listOf("00003300-0000-1000-8000-00805f9b34fb"))?.appId)
        assertEquals(3, EdifierModels.ALL.count { it.transport == listOf("usb") })
    }

    @Test
    fun buildsV1Frames() {
        assertArrayEquals(hex("AA01D02194"), edifierBuildFrame(EdifierFraming.V1, false, 0xD0, byteArrayOf()))
        assertArrayEquals(hex("AA02C1012187"), edifierBuildFrame(EdifierFraming.V1, false, 0xC1, byteArrayOf(0x01)))
        assertArrayEquals(hex("AA03C103092193"), edifierBuildFrame(EdifierFraming.V1, false, 0xC1, byteArrayOf(0x03, 0x09)))
    }

    @Test
    fun buildsV2Frames() {
        assertArrayEquals(hex("AAECD800006E"), edifierBuildFrame(EdifierFraming.V2, false, 0xD8, byteArrayOf()))
        assertArrayEquals(hex("AAECD000019900"), edifierBuildFrame(EdifierFraming.V2, true, 0xD0, byteArrayOf(0x3C)))
    }

    @Test
    fun parsesV1Replies() {
        val frames = EdifierParser().feed(hex("BB02D04D21F3"))
        assertEquals(1, frames.size)
        assertEquals(0xD0, frames[0].command)
        assertArrayEquals(byteArrayOf(0x4D), frames[0].payload)
        assertFalse(frames[0].v2)
    }

    @Test
    fun parsesSplitReads() {
        val parser = EdifierParser()
        assertTrue(parser.feed(hex("BB02")).isEmpty(), "half a frame is held, not delivered")
        val frames = parser.feed(hex("D04D21F3"))
        assertEquals(1, frames.size)
        assertEquals(0xD0, frames[0].command)
        assertArrayEquals(byteArrayOf(0x4D), frames[0].payload)
    }

    @Test
    fun dropsBadChecksumsAndResyncs() {
        val frames = EdifierParser().feed(hex("BB02D04D21F4BB02D04D21F3"))
        assertEquals(1, frames.size, "the frame with the bad checksum is dropped and the good one still arrives")
        assertArrayEquals(byteArrayOf(0x4D), frames[0].payload)
    }

    @Test
    fun parsesV2Replies() {
        val frames = EdifierParser().feed(hex("BBECD000019911"))
        assertEquals(1, frames.size)
        assertEquals(0xD0, frames[0].command)
        assertArrayEquals(byteArrayOf(0x99.toByte()), frames[0].payload)
        assertTrue(frames[0].v2)
    }

    @Test
    fun readsTheBatteryFromAReply() {
        val talk = EdifierTalk(null)
        talk.feed(hex("BB02D04D21F3"))
        assertEquals(77, talk.state.batteryLeft)
    }

    @Test
    fun learnsXorFromTheBatteryReply() {
        val talk = EdifierTalk(null)
        talk.feed(hex("BBECD000019911"))
        assertEquals(60, talk.state.batteryLeft, "0x99 decrypts with XOR 0xA5 to 0x3C = 60%")
    }

    @Test
    fun theOpeningReadsAreAllowed() {
        val talk = EdifierTalk(null)
        assertTrue(talk.start().all(talk::allowed))
        assertTrue(talk.start().any { talk.bytes(it).contentEquals(hex("AA01D02194")) }, "the battery is asked first")
        assertTrue(talk.start().any { talk.bytes(it).contentEquals(hex("AA01D8219C")) }, "the fingerprint follows")
    }

    @Test
    fun neverSendsTheDangerousCommands() {
        val talk = EdifierTalk(null)
        for (cmd in listOf(0x07, 0xCE, 0xCF, 0xCD, 0xC2)) {
            assertFalse(talk.allowed(EdifierMessage(cmd, byteArrayOf())), "0x${cmd.toString(16)} must never go out")
        }
    }

    @Test
    fun buildsV1ReplyFrames() {
        assertArrayEquals(hex("BB02D04D21F3"), reply(0xD0, byteArrayOf(0x4D)))
    }

    @Test
    fun reappliesTheRememberedName() {
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"), Remembered("My Plus", null))
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        val out = talk.takeOutbox()
        val write = out.firstOrNull { it.command == 0xCA }
        assertNotNull(write, "the remembered name goes out when the earbuds report the default")
        assertArrayEquals("My Plus".encodeToByteArray(), write!!.payload)
        assertTrue(talk.allowed(write), "the re-applied rename passes the closed list")
    }

    @Test
    fun doesNotReapplyTheSameNameAndButtons() {
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"), Remembered("EDIFIER W820NB Plus", 0x00))
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        talk.feed(reply(0xF0, byteArrayOf(0x0A, 0x00)))
        assertTrue(talk.takeOutbox().isEmpty(), "matching values are left alone")
    }

    @Test
    fun reappliesTheRememberedButtons() {
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"), Remembered(null, 0x07))
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xF0, byteArrayOf(0x0A, 0x00)))
        val out = talk.takeOutbox()
        val write = out.firstOrNull { it.command == 0xF1 }
        assertNotNull(write, "the remembered button modes go out when the earbuds report all off")
        assertArrayEquals(byteArrayOf(0x0A, 0x07), write!!.payload)
        assertTrue(talk.allowed(write), "a mask that differs in three bits passes the closed list")
    }

    @Test
    fun doesNotReapplyWithoutRememberedValues() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        talk.feed(reply(0xF0, byteArrayOf(0x0A, 0x00)))
        assertTrue(talk.takeOutbox().isEmpty(), "nothing remembered, nothing re-applied")
    }

    @Test
    fun readsTwsBatteryFromF2() {
        val talk = EdifierTalk(EdifierModels.fromUuids(listOf("00003300-0000-1000-8000-00805f9b34fb")))
        talk.feed(reply(0xF2, byteArrayOf(3, 80, 70, 60, 0)))
        assertEquals(80, talk.state.batteryLeft)
        assertEquals(70, talk.state.batteryRight)
        assertEquals(60, talk.state.batteryCase)
        assertTrue(talk.poll().any { it.command == 0xF2 }, "a TWS model polls F2")
    }

    @Test
    fun readsAncIndexFromV2Reply() {
        val talk = EdifierTalk(null)
        val d8 = ByteArray(28).also { it[0] = 0x11 }
        talk.feed(reply(0xD8, d8))
        // v2 reply: BB EC CC 0002 10 01 CRC, ancIndex 16 value 1 = ANC high
        val body = byteArrayOf(0xBB.toByte(), 0xEC.toByte(), 0xCC.toByte(), 0, 2, 16, 1)
        talk.feed(body + (body.sumOf { it.toInt() and 0xFF } and 0xFF).toByte())
        assertEquals(1, talk.state.number(io.github.omegadestroyer.pairfree.protocol.Command.ANC_MODE))
        val anc = talk.groups.flatMap { it.settings }.firstOrNull { it.key == "edifier_anc" }
        assertNotNull(anc, "the ancIndex options are offered as a choice")
    }

    @Test
    fun controlTableHoldsOnlySimpleGestures() {
        assertEquals(2, EdifierControl.groups(2).size)
        assertTrue(EdifierControl.groups(17).isEmpty(), "a multi-select bitmask gesture stays unbuilt")
        assertTrue(EdifierControl.groups(11).isEmpty(), "an external-data gesture stays unbuilt")
    }

    @Test
    fun readsSceneHdCodecAndTap() {
        val talk = EdifierTalk(null)
        val d8 = ByteArray(28).also { it[17] = 0x48; it[22] = 0x01 }
        talk.feed(reply(0xD8, d8))
        talk.feed(reply(0x08, byteArrayOf(1, 7)))
        talk.feed(reply(0x91, byteArrayOf(2, 1)))
        talk.feed(reply(0xFD, byteArrayOf(2, 9)))
        val keys = talk.groups.flatMap { it.settings }.map { it.key }
        assertTrue("edifier_scene" in keys, "the scene choice is offered")
        assertTrue("edifier_hd_codec" in keys, "the HD codec choice is offered")
        assertTrue("edifier_tap_sensitivity" in keys, "the tap level is offered")
    }

    @Test
    fun reappliesTheNameAtMostOnce() {
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"), Remembered("My Plus", null))
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        val first = talk.takeOutbox()
        assertEquals(1, first.count { it.command == 0xCA }, "one rename write")
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        assertTrue(talk.takeOutbox().none { it.command == 0xCA }, "a second report does not re-apply it")
    }
}
