package io.github.omegadestroyer.pairfree.protocol.edifier

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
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

    private fun keys(talk: EdifierTalk): List<String> = talk.groups.flatMap { it.settings }.map { it.key }
    private fun choice(talk: EdifierTalk, key: String): Setting.Choice? =
        talk.groups.flatMap { it.settings }.firstOrNull { it.key == key } as? Setting.Choice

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
        assertEquals(266, EdifierModels.ALL.count { it.transport != listOf("usb") }, "266 Bluetooth products")
        assertEquals(265, EdifierModels.ALL.count { it.transport != listOf("usb") && !it.tested }, "265 Bluetooth models await hardware")
        assertEquals(150, EdifierModels.ALL.count { it.kind == "earbuds" })
        assertEquals(74, EdifierModels.ALL.count { it.kind == "headphones" })
        assertEquals(42, EdifierModels.ALL.count { it.kind == "speaker" })
        // The USB-C products are catalogued only: a guessed name never resolves to one.
        assertEquals(null, EdifierModels.fromName("EDIFIER H180 Plus (Type C)"))
        assertEquals(null, EdifierModels.fromName("EDIFIER H230P Type-C"))
        assertEquals(null, EdifierModels.fromName("EDIFIER P180 USB-C"))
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
    fun w820nbPlusHasOneBatteryAndNoCaseOrSides() {
        // The catalogue calls the W820NB Plus headphones, not TWS: one battery, and
        // the TWS state is neither asked for nor read into right and case parts.
        val model = EdifierModels.fromName("EDIFIER W820NB Plus")
        assertEquals("headphones", model?.kind)
        assertEquals(false, model?.tws)
        val talk = EdifierTalk(model)
        assertTrue(talk.start().none { it.command == 0xF2 }, "no TWS state read for headphones")
        talk.feed(reply(0xD0, byteArrayOf(77)))
        talk.feed(reply(0xF2, byteArrayOf(0, 80, 70, 60)))
        assertEquals(77, talk.state.batteryLeft)
        assertEquals(null, talk.state.batteryRight)
        assertEquals(null, talk.state.batteryCase)
        assertTrue(talk.poll().all { it.command == 0xD0 }, "the single battery is polled")
    }

    @Test
    fun twsEarbudsHaveLeftRightAndCaseBatteries() {
        val model = EdifierModels.ALL.first { it.kind == "earbuds" && it.tws }
        val talk = EdifierTalk(model)
        assertTrue(talk.start().any { it.command == 0xF2 }, "the TWS state is read for earbuds")
        talk.feed(reply(0xF2, byteArrayOf(0, 80, 70, 60)))
        assertEquals(80, talk.state.batteryLeft)
        assertEquals(70, talk.state.batteryRight)
        assertEquals(60, talk.state.batteryCase)
        assertTrue(talk.poll().all { it.command == 0xF2 }, "the TWS state is polled")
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
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"), Remembered(null, null))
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
        val d8 = ByteArray(28).also { it[17] = 0x48; it[18] = 0x02; it[22] = 0x01 }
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
    @Test
    fun sceneSupportIndexOneIsMusicAndGameOnly() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, ByteArray(28).also { it[17] = 0x40 }))
        talk.feed(reply(0x08, byteArrayOf(0, 1)))
        assertEquals(listOf("music", "game"), choice(talk, "edifier_scene")?.options)
        assertEquals(null, talk.change(SettingChange.Choice("edifier_scene", "spatial_audio")))
    }

    @Test
    fun sceneEchoDoesNotOverwriteTheSupportIndex() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, ByteArray(28).also { it[17] = 0x40 }))
        talk.feed(reply(0x08, byteArrayOf(0, 7, 0)))
        assertEquals("classic", choice(talk, "edifier_scene_menu")?.value)
        // The 09 echo is [scene, menu]: game with the classic menu, still supportIndex 7.
        talk.feed(reply(0x09, byteArrayOf(1, 0)))
        assertEquals("game", choice(talk, "edifier_scene")?.value)
        assertEquals(listOf("music", "game", "sports", "vocal", "theatre"), choice(talk, "edifier_scene")?.options)
        assertFalse("edifier_scene_menu" in keys(talk), "no menu under Game")
        val back = talk.change(SettingChange.Choice("edifier_scene", "music"))
        assertArrayEquals(byteArrayOf(0, 0), back?.first()?.payload, "the menu byte is preserved")
    }

    @Test
    fun sceneMenusWriteWithReadback() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, ByteArray(28).also { it[17] = 0x40 }))
        talk.feed(reply(0x08, byteArrayOf(0, 11, 0)))
        val bass = talk.change(SettingChange.Choice("edifier_scene_menu", "bass_boost"))
        assertEquals(0x09, bass?.first()?.command)
        assertArrayEquals(byteArrayOf(0, 1), bass?.first()?.payload)
        assertEquals(0x08, bass?.get(1)?.command, "the menu write is read back")

        val spatial = EdifierTalk(null)
        spatial.feed(reply(0xD8, ByteArray(28).also { it[17] = 0x40 }))
        spatial.feed(reply(0x08, byteArrayOf(2, 9, 1)))
        assertEquals("head_tracking_follow", choice(spatial, "edifier_scene_menu")?.value)
        val lock = spatial.change(SettingChange.Choice("edifier_scene_menu", "head_tracking_lock"))
        assertArrayEquals(byteArrayOf(2, 0), lock?.first()?.payload)
    }

    @Test
    fun sceneMenu1StaysReadOnlyAndPreserved() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, ByteArray(28).also { it[17] = 0x40 }))
        talk.feed(reply(0x08, byteArrayOf(0, 10, 3, 4)))
        assertFalse("edifier_scene_menu" in keys(talk), "MENU1 is not offered")
        val game = talk.change(SettingChange.Choice("edifier_scene", "game"))
        assertArrayEquals(byteArrayOf(1, 3, 4), game?.first()?.payload, "the MENU1 bytes are preserved")
        assertTrue(talk.allowed(game!!.first()))
    }

    @Test
    fun hdCodecIsReadOnlyWhenLdacAlsoExists() {
        val talk = EdifierTalk(null)
        // LHDC and LDAC both present: payload[1] may be the LDAC value, so no HD row and no write.
        talk.feed(reply(0xD8, ByteArray(28).also { it[18] = 0x06; it[22] = 0x01 }))
        talk.feed(reply(0x91, byteArrayOf(2, 1)))
        assertFalse("edifier_hd_codec" in keys(talk))
        assertEquals(null, talk.change(SettingChange.Choice("edifier_hd_codec", "500k")))
        assertFalse(talk.allowed(EdifierMessage(0x92, byteArrayOf(2, 2))), "the HD write stays closed")
    }

    @Test
    fun renameLimitCountsUtf8Bytes() {
        val talk = EdifierTalk(EdifierModels.fromName("EDIFIER W820NB Plus"))
        talk.feed(reply(0xD8, fingerprint()))
        talk.feed(reply(0xC9, "EDIFIER W820NB Plus".encodeToByteArray()))
        val fits = "é".repeat(12)
        val tooLong = "é".repeat(13)
        assertEquals(24, fits.encodeToByteArray().size)
        assertNotNull(talk.change(SettingChange.Choice("edifier_rename", fits)), "24 UTF-8 bytes fit the limit")
        assertEquals(null, talk.change(SettingChange.Choice("edifier_rename", tooLong)), "26 UTF-8 bytes do not, though 13 characters would")
        assertFalse(talk.allowed(EdifierMessage(0xCA, tooLong.encodeToByteArray())))
    }

    @Test
    fun ancPatchAppliesBySearchUuid() {
        val talk = EdifierTalk(EdifierModels.fromUuids(listOf("0000cb00-0000-1000-8000-00805f9b34fb")))
        talk.feed(reply(0xD8, ByteArray(28).also { it[0] = 0x01 }))
        talk.feed(reply(0xCC, byteArrayOf(5)))
        assertEquals("off", choice(talk, "edifier_anc")?.value, "ancIndex 26 value 5 is off")
        assertTrue(choice(talk, "edifier_anc")?.options?.contains("anc_high") == true)
    }

    @Test
    fun speakerGatesHideEarbudRows() {
        val talk = EdifierTalk(EdifierModels.fromUuids(listOf("00008e00-0000-1000-8000-00805f9b34fb")))
        val d8 = ByteArray(28).also { it[13] = 12; it[17] = 0x4D; it[18] = 0x10 }
        talk.feed(reply(0xD8, d8))
        talk.feed(reply(0x08, byteArrayOf(0, 1)))
        talk.feed(reply(0xF7, byteArrayOf(1)))
        talk.feed(reply(0xFB, byteArrayOf(1, 1)))
        talk.feed(reply(0xFD, byteArrayOf(1, 9)))
        talk.feed(reply(0x5C, byteArrayOf(1)))
        talk.feed(reply(0xD5, byteArrayOf(3)))
        val shown = keys(talk)
        for (key in listOf("edifier_scene", "edifier_led", "edifier_tap_sensitivity", "edifier_wind_noise")) {
            assertFalse(key in shown, "$key is not a speaker row")
        }
        assertEquals(listOf("music", "game", "movie"), choice(talk, "edifier_eq_preset")?.options, "the DIY preset is omitted on the M25")
        assertEquals("custom", choice(talk, "edifier_eq_preset")?.value, "the held DIY preset still shows as the value")
    }

    @Test
    fun s3000BatteryIsHiddenAndAtomLaceBatteryRounds() {
        val speaker = EdifierTalk(EdifierModels.fromUuids(listOf("00006c00-0000-1000-8000-00805f9b34fb")))
        speaker.feed(reply(0xD0, byteArrayOf(80)))
        assertEquals(null, speaker.state.batteryLeft)

        val lace = EdifierTalk(EdifierModels.fromUuids(listOf("00004e01-0000-1000-8000-00805f9b34fb")))
        lace.feed(reply(0xD0, byteArrayOf(77)))
        lace.feed(reply(0xC6, byteArrayOf(1, 0, 0)))
        assertEquals(80, lace.state.batteryLeft, "firmware 1.0.0 rounds to the nearest ten")
    }

    @Test
    fun timerReadsBigEndianSecondsAndWritesMinutes() {
        val talk = EdifierTalk(null)
        talk.feed(reply(0xD8, ByteArray(28).also { it[9] = 2 }))
        talk.feed(reply(0xD3, byteArrayOf(0x07, 0x08)))
        assertEquals("30", choice(talk, "edifier_timer")?.value, "1800 seconds read as 30 minutes")
        assertEquals(listOf("off", "5", "15", "30", "60", "180"), choice(talk, "edifier_timer")?.options)
        val write = talk.change(SettingChange.Choice("edifier_timer", "15"))
        assertEquals(0xD1, write?.first()?.command)
        assertArrayEquals(byteArrayOf(0, 15), write?.first()?.payload, "the write stays big-endian minutes")

        val first = EdifierTalk(null)
        first.feed(reply(0xD8, ByteArray(28).also { it[9] = 1 }))
        first.feed(reply(0xD3, byteArrayOf(0, 10)))
        assertEquals(listOf("off", "10", "20", "30", "60", "90"), choice(first, "edifier_timer")?.options)
    }

    @Test
    fun phoneAudioDecodingIsOnlyARead() {
        val talk = EdifierTalk(null)
        assertTrue(talk.start().any { it.command == 104 }, "the diagnostic query is in the opening reads")
        assertTrue(talk.allowed(EdifierMessage(104, byteArrayOf())))
        assertFalse(talk.allowed(EdifierMessage(0x44, byteArrayOf(0))), "the custom EQ write is never sent")
        assertFalse(talk.allowed(EdifierMessage(0x43, byteArrayOf())), "the custom EQ query is not sent either")
    }
}
