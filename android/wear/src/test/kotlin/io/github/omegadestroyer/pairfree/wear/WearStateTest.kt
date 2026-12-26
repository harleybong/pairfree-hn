package io.github.omegadestroyer.pairfree.wear

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WearStateTest {
    @Test
    fun `stale name and battery are not connected earbuds`() {
        val stale = WearState(name = "QCY MeloBuds A30", left = 100, caseLevel = 45, right = 100)
        assertFalse(stale.hasEarbuds)
        assertFalse(stale.copy(owner = "phone").hasEarbuds)
    }

    @Test
    fun `phone control and released PC control are present`() {
        assertTrue(WearState(name = "QCY MeloBuds A30", owner = "phone", connected = true).hasEarbuds)
        assertTrue(WearState(name = "QCY MeloBuds A30", owner = "pc", connected = false).hasEarbuds)
    }

    @Test
    fun `empty published state is disconnected`() {
        assertFalse(WearState().hasEarbuds)
    }
}
