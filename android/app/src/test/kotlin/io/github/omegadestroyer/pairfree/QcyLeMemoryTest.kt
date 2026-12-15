package io.github.omegadestroyer.pairfree

import io.github.omegadestroyer.pairfree.bluetooth.QcyLeMemoryCodec
import io.github.omegadestroyer.pairfree.bluetooth.QcyRememberedLe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The LE address remembered for QCY earbuds that stop advertising after a restart, as the MeloBuds
 * A30 does for game mode while audio and QCY's app still work. The fallback reconnects to that
 * address directly, so an entry must only ever come back for the pair it was saved under.
 */
class QcyLeMemoryTest {
    private val classic = "AA:BB:CC:DD:EE:01"
    private val le = "AA:BB:CC:DD:EE:02"

    @Test fun theRememberedLeSideComesBackForItsPair() {
        val value = QcyLeMemoryCodec.encode(classic, le, 0x8076)
        assertEquals(QcyRememberedLe(le, 0x8076), QcyLeMemoryCodec.decode(value, classic))
        assertEquals(QcyRememberedLe(le, 0x8076), QcyLeMemoryCodec.decode(value, classic.lowercase()))
    }

    @Test fun anEntrySavedForAnotherPairIsNeverUsed() {
        val value = QcyLeMemoryCodec.encode("11:22:33:44:55:66", le, 0x8076)
        assertNull(QcyLeMemoryCodec.decode(value, classic))
    }

    @Test fun eachPairKeepsItsOwnKey() {
        assertEquals("qcy_le_AA_BB_CC_DD_EE_01", QcyLeMemoryCodec.key(classic))
        assertEquals(QcyLeMemoryCodec.key(classic), QcyLeMemoryCodec.key(classic.lowercase()))
    }

    @Test fun malformedEntriesAreDropped() {
        assertNull(QcyLeMemoryCodec.decode(null, classic))
        assertNull(QcyLeMemoryCodec.decode("", classic))
        assertNull(QcyLeMemoryCodec.decode("$classic|not-an-address|8076", classic))
        assertNull(QcyLeMemoryCodec.decode("$classic|$le|zzzz", classic))
        assertNull(QcyLeMemoryCodec.decode("$classic|$le|12345", classic))
        assertNull(QcyLeMemoryCodec.encode(classic, "nope", 0x8076))
        assertNull(QcyLeMemoryCodec.encode(classic, le, 0x10000))
    }
}
