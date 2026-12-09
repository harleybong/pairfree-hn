package io.github.omegadestroyer.pairfree.protocol.edifier

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The wire of the Edifier session, against the frames of the mEDIFIER capture (data/edifier/vectors.json). Not tried on any device. */
class EdifierWireTest {
    private fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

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
}
