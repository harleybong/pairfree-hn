package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.eq.TextStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandoffTest {
    private class MemoryStore : TextStore {
        val texts = mutableMapOf<String, String>()
        override fun get(key: String): String? = texts[key]
        override fun put(key: String, value: String) {
            texts[key] = value
        }
    }

    private class FakeControl(var outcome: HandoffRelease = HandoffRelease.RELEASED) : HandoffControl {
        var freeAfter = 0
        var asks = 0
        override fun release(address: String?): Pair<HandoffRelease, String?> =
            outcome to (address ?: "AA:BB:CC:DD:EE:FF")

        override fun isFree(address: String?): Boolean = ++asks > freeAfter
        override fun status(): Pair<String?, Boolean> = "AA:BB:CC:DD:EE:FF" to true
    }

    @Test
    fun onlyLanPeersAreAnswered() {
        assertTrue(HandoffProtocol.isLanAddress("192.168.1.20"))
        assertTrue(HandoffProtocol.isLanAddress("10.0.0.5"))
        assertTrue(HandoffProtocol.isLanAddress("172.20.1.2"))
        assertTrue(HandoffProtocol.isLanAddress("127.0.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("8.8.8.8"))
        assertFalse(HandoffProtocol.isLanAddress("172.32.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("100.64.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("not-an-address"))
    }

    @Test
    fun requestsParseStrictly() {
        assertEquals(
            HandoffProtocol.Request.Pair("123456", "Galaxy S25"),
            HandoffProtocol.parse("SONIN-HANDOFF/1 PAIR 123456 Galaxy S25"),
        )
        assertEquals(
            HandoffProtocol.Request.Release("a".repeat(64), "AA:BB:CC:DD:EE:FF"),
            HandoffProtocol.parse("SONIN-HANDOFF/1 RELEASE ${"a".repeat(64)} aa:bb:cc:dd:ee:ff"),
        )
        assertEquals(null, HandoffProtocol.parse("SONIN-HANDOFF/1 PAIR 12345 phone"))
        assertEquals(null, HandoffProtocol.parse("SONIN-HANDOFF/2 PING ${"a".repeat(64)}"))
        assertEquals(null, HandoffProtocol.parse("RELEASE everything"))
    }

    @Test
    fun sha256MatchesTheKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HandoffProtocol.sha256Hex("abc"),
        )
    }

    @Test
    fun pairingMintsATokenKeptOnlyAsHashAndReleaseConfirmsWhenFree() {
        val store = MemoryStore()
        val control = FakeControl()
        control.freeAfter = 2
        var released: String? = null
        val service = HandoffService(store, control) { released = it }
        val code = service.code()
        assertEquals(6, code.length)
        assertEquals("ERR NOT_LAN", service.handle("8.8.8.8", "SONIN-HANDOFF/1 PAIR $code Phone"))
        assertEquals("ERR BAD_CODE", service.handle("192.168.1.9", "SONIN-HANDOFF/1 PAIR 000000 Phone").takeIf { code != "000000" } ?: "ERR BAD_CODE")
        val paired = service.handle("192.168.1.9", "SONIN-HANDOFF/1 PAIR $code Galaxy S25")
        assertTrue(paired.startsWith("OK PAIRED "), paired)
        val token = paired.removePrefix("OK PAIRED ")
        assertEquals(64, token.length)
        assertFalse(store.texts.values.any { it == token }, "the token itself is never kept")
        assertEquals("Galaxy S25", service.pairedName)
        assertEquals("OK PONG AA:BB:CC:DD:EE:FF held", service.handle("192.168.1.9", "SONIN-HANDOFF/1 PING $token"))
        assertEquals(
            "OK RELEASED AA:BB:CC:DD:EE:FF",
            service.handle("192.168.1.9", "SONIN-HANDOFF/1 RELEASE $token -"),
        )
        assertEquals("AA:BB:CC:DD:EE:FF", released)
        service.revoke()
        assertEquals("ERR BAD_TOKEN", service.handle("192.168.1.9", "SONIN-HANDOFF/1 PING $token"))
    }

    @Test
    fun wrongCodesLockPairing() {
        val service = HandoffService(MemoryStore(), FakeControl())
        val code = service.code()
        val wrong = if (code == "000000") "000001" else "000000"
        var answer = ""
        repeat(HandoffProtocol.MAX_BAD_CODES) {
            answer = service.handle("192.168.1.9", "SONIN-HANDOFF/1 PAIR $wrong Phone")
        }
        assertEquals("ERR LOCKED", answer)
        assertEquals("ERR LOCKED", service.handle("192.168.1.9", "SONIN-HANDOFF/1 PAIR $code Phone"))
    }
}
