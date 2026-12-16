package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** The desktop remembered LE side, in the same key and text Android keeps. */
class QcyLeMemoryTest {
    private class MapStore(val map: MutableMap<String, String> = mutableMapOf()) : TextStore {
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun roundTripForgetAndOtherPair() {
        val store = MapStore()
        val memory = QcyLeMemoryStore(store)
        memory.save("aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:02", 0x8076)
        assertEquals(QcyRememberedLe("AA:BB:CC:DD:EE:02", 0x8076), memory.load("AA:BB:CC:DD:EE:01"))
        assertNull(memory.load("AA:BB:CC:DD:EE:09"))
        memory.forget("AA:BB:CC:DD:EE:01")
        assertNull(memory.load("AA:BB:CC:DD:EE:01"))
        store.map["qcy_le_AA_BB_CC_DD_EE_01"] = "AA:BB:CC:DD:EE:09|AA:BB:CC:DD:EE:02|8076"
        assertNull(memory.load("AA:BB:CC:DD:EE:01"), "saved for another pair")
        store.map["qcy_le_AA_BB_CC_DD_EE_01"] = "broken"
        assertNull(memory.load("AA:BB:CC:DD:EE:01"))
    }
}
