package io.github.omegadestroyer.pairfree.protocol.newbrands

import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierExpansion045
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierFraming
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierModels
import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiParser
import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiTlv
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerCatalog
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The upstream-0.45 brands ported additively, and the Edifier expansion behind Sonin's own core. */
class NewBrandsTest {

    @Test
    fun everyUpstream045BrandIsCataloguedAndAwaitingHardware() {
        assertEquals("0.45.0", NewBrands.UPSTREAM_VERSION)
        assertEquals(
            listOf("HONOR", "BOAT", "GOBOULT", "TECHNICS", "HOCO", "SHOKZ", "LENOVO", "PHILIPS", "UGREEN", "VIVO", "DENON"),
            NewBrand.entries.map { it.name },
        )
        assertTrue(NewBrand.entries.all { it.awaitingHardware })
        // Upstream tried only Denon's PerL Pro (Windows SPP); Sonin has tried none of these.
        assertEquals(listOf(NewBrand.DENON), NewBrand.entries.filter { it.upstreamHardwareTried })
        assertTrue(NewBrand.entries.all { it.officialApp.isNotEmpty() && it.wireFamily.isNotEmpty() })
    }

    @Test
    fun recognitionIsWholeWordOrModelPrefixAndNeverGuessed() {
        assertEquals(NewBrand.HONOR, NewBrands.fromName("HONOR Earbuds 3 Pro"))
        assertEquals(NewBrand.BOAT, NewBrands.fromName("boAt Airdopes 141"))
        assertEquals(NewBrand.GOBOULT, NewBrands.fromName("GOBOULT Astro Buds"))
        assertEquals(NewBrand.TECHNICS, NewBrands.fromName("EAH-AZ80"))
        assertEquals(NewBrand.TECHNICS, NewBrands.fromName("Technics EAH-A800"))
        assertEquals(NewBrand.HOCO, NewBrands.fromName("HOCO EW58"))
        assertEquals(NewBrand.SHOKZ, NewBrands.fromName("Shokz OpenRun Pro"))
        assertEquals(NewBrand.LENOVO, NewBrands.fromName("Lenovo LP40"))
        assertEquals(NewBrand.PHILIPS, NewBrands.fromName("Philips TAT2206"))
        assertEquals(NewBrand.UGREEN, NewBrands.fromName("UGREEN HiTune T3"))
        assertEquals(NewBrand.VIVO, NewBrands.fromName("vivo TWS 3e"))
        assertEquals(NewBrand.VIVO, NewBrands.fromName("iQOO TWS 1"))
        assertEquals(NewBrand.DENON, NewBrands.fromName("Denon PerL Pro"))
        // Inside another word, empty, and two brands claiming one name: unclaimed.
        assertNull(NewBrands.fromName("Sailboat Speaker"))
        assertNull(NewBrands.fromName(""))
        assertNull(NewBrands.fromName("HONOR boAt"))
        assertNull(NewBrands.fromName("EDIFIER W820NB Plus"))
    }

    @Test
    fun honorFrameIsTheHuaweiFrameSoninAlreadySpeaks() {
        val frame = NewBrandFrames.honorFrame(0x0108, listOf(HuaweiTlv(1, byteArrayOf(2))))
        val parsed = HuaweiParser().feed(frame).single()
        assertEquals(0x01, parsed.service)
        assertEquals(0x08, parsed.command)
        assertArrayEquals(byteArrayOf(2), parsed.fields.single().value)
    }

    @Test
    fun bluetrumFramesFragmentAndReassemble() {
        val payload = ByteArray(40) { it.toByte() }
        val frames = NewBrandFrames.Bluetrum.frames(seq = 14, command = 0x21, payload = payload)
        assertEquals(3, frames.size)
        assertTrue(frames.all { it[1].toInt() and 0xFF == 0x21 })
        val reader = NewBrandFrames.Bluetrum.Reader()
        val packets = frames.flatMap { reader.push(it) }
        assertEquals(1, packets.size)
        assertArrayEquals(payload, packets.single().payload)
        // A stream with junk before the frame still cuts the frame out.
        val single = NewBrandFrames.Bluetrum.frames(0, 0x10, byteArrayOf(7)).single()
        assertEquals(1, NewBrandFrames.Bluetrum.Reader().push(byteArrayOf(0x55) + single).size)
    }

    @Test
    fun shokzFrameRoundTripsAndRejectsBadCrc() {
        val frame = NewBrandFrames.Shokz.build(NewBrandFrames.Shokz.GET, command = 0x1234, value = byteArrayOf(1, 2, 3))
        val (direction, command, value) = NewBrandFrames.Shokz.parse(frame)!!
        assertEquals(NewBrandFrames.Shokz.GET, direction)
        assertEquals(0x1234, command)
        assertArrayEquals(byteArrayOf(1, 2, 3), value)
        val broken = frame.copyOf().also { it[it.lastIndex] = (it[it.lastIndex] + 1).toByte() }
        assertNull(NewBrandFrames.Shokz.parse(broken))
    }

    @Test
    fun ugreenFrameRoundTripsAndRejectsBadCrc() {
        val payload = NewBrandFrames.Ugreen.tlv(0x01, byteArrayOf(5))
        val frame = NewBrandFrames.Ugreen.encode(cmdType = 0x02, payload = payload, hasTlv = true, fsn = 9)
        val parsed = NewBrandFrames.Ugreen.parse(frame)!!
        assertEquals(0x80, parsed[0])
        assertEquals(9, parsed[1])
        assertEquals(0x02, parsed[2])
        assertArrayEquals(payload, parsed[3] as ByteArray)
        val broken = frame.copyOf().also { it[6] = (it[6] + 1).toByte() }
        assertNull(NewBrandFrames.Ugreen.parse(broken))
    }

    @Test
    fun philipsFrameRoundTripsAndRejectsBadXor() {
        val frame = NewBrandFrames.Philips.build(command = 0x0102, data = byteArrayOf(3, 4))
        assertEquals(frame.size, frame[2].toInt() and 0xFF)
        val (command, data) = NewBrandFrames.Philips.parse(frame)!!
        assertEquals(0x0102, command)
        assertArrayEquals(byteArrayOf(3, 4), data)
        val broken = frame.copyOf().also { it[7] = (it[7] + 1).toByte() }
        assertNull(NewBrandFrames.Philips.parse(broken))
    }

    @Test
    fun lenovoBnFrameRoundTripsAndRejectsBadSum() {
        val items = listOf(
            NewBrandFrames.LenovoBn.Item.u32(0x0001, 42),
            NewBrandFrames.LenovoBn.Item(0x0002, byteArrayOf(1)),
        )
        val frame = NewBrandFrames.LenovoBn.build(flags = 0, command = 0x0100, items = items)
        val (flags, command, parsed) = NewBrandFrames.LenovoBn.parse(frame)!!
        assertEquals(0, flags)
        assertEquals(0x0100, command)
        assertEquals(42L, parsed[0].u32())
        assertArrayEquals(byteArrayOf(1), parsed[1].value)
        val broken = frame.copyOf().also { it[10] = (it[10] + 1).toByte() }
        assertNull(NewBrandFrames.LenovoBn.parse(broken))
    }

    @Test
    fun vivoInnerPacketIsTheFactAndTheEnvelopeTheInference() {
        assertArrayEquals(
            byteArrayOf(0x00, 0x1D, 0x01, 0x02, 9),
            NewBrandFrames.Vivo.inner(vendor = 0x001D, command = 0x0102, payload = byteArrayOf(9)),
        )
        val envelope = NewBrandFrames.Vivo.envelope(version = 1, vendor = 0x001D, command = 0x0102, payload = byteArrayOf(9))
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 1, 0, 1), envelope.copyOfRange(0, 4))
    }

    @Test
    fun edifierExpansionKeepsSoninCoreListSpeakersAndTestedModel() {
        // Sonin's catalogue stands: 269 products, 42 speakers, only the W820NB Plus tried.
        assertEquals(269, EdifierModels.ALL.size)
        assertEquals(42, EdifierModels.ALL.count { it.kind == "speaker" })
        assertEquals(listOf("W820NB Plus"), EdifierModels.ALL.filter { it.tested }.map { it.name })
        // The expansion is a hint only and does not name the tested model, so its path is unchanged.
        assertNull(EdifierExpansion045.firstFraming("W820NB Plus"))
        assertFalse(EdifierExpansion045.expectsXor("W820NB Plus"))
        assertEquals(EdifierFraming.V1, EdifierExpansion045.firstFraming("W820NB"))
        assertEquals(EdifierFraming.V2, EdifierExpansion045.firstFraming("W860NB Pro"))
        assertTrue(EdifierExpansion045.expectsXor("W860NB Pro"))
        assertNull(EdifierExpansion045.firstFraming(null))
        assertTrue(EdifierExpansion045.V1.intersect(EdifierExpansion045.ENCRYPTED).isEmpty())
        // The speaker catalogue beside it is untouched.
        assertEquals("jbl_bar_2_1", SpeakerCatalog.fromName("JBL Bar 2.1")!!.id)
    }
}
