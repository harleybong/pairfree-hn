package io.github.omegadestroyer.pairfree.handoff

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The phone side of SONIN-HANDOFF/1, against the desktop server's protocol
 * (desktop Handoff.kt): same lines, same port, home network only.
 */
class HandoffClientTest {
    @Test fun thePortIsTheDesktops() {
        assertEquals(47831, HandoffProtocol.PORT)
    }

    @Test fun requestLinesMatchTheDesktopProtocol() {
        assertEquals(
            "SONIN-HANDOFF/1 PAIR 123456 Galaxy S25",
            HandoffProtocol.pairLine("123456", "Galaxy  S25"),
        )
        assertEquals(
            "SONIN-HANDOFF/1 PING ${"a".repeat(64)}",
            HandoffProtocol.pingLine("a".repeat(64)),
        )
        assertEquals(
            "SONIN-HANDOFF/1 RELEASE ${"b".repeat(64)} AA:BB:CC:DD:EE:FF",
            HandoffProtocol.releaseLine("b".repeat(64), "aa:bb:cc:dd:ee:ff"),
        )
        // No address, or not an address: the pair the computer is showing.
        assertEquals(
            "SONIN-HANDOFF/1 RELEASE ${"b".repeat(64)} -",
            HandoffProtocol.releaseLine("b".repeat(64), null),
        )
        assertEquals(
            "SONIN-HANDOFF/1 RELEASE ${"b".repeat(64)} -",
            HandoffProtocol.releaseLine("b".repeat(64), "not-an-address"),
        )
    }

    @Test fun answerLinesParseAsTheDesktopSendsThem() {
        assertEquals(
            HandoffProtocol.Answer.Paired("c".repeat(64)),
            HandoffProtocol.parseAnswer("OK PAIRED ${"c".repeat(64)}"),
        )
        assertEquals(
            HandoffProtocol.Answer.Pong("AA:BB:CC:DD:EE:FF", held = true),
            HandoffProtocol.parseAnswer("OK PONG AA:BB:CC:DD:EE:FF held"),
        )
        assertEquals(
            HandoffProtocol.Answer.Pong(null, held = false),
            HandoffProtocol.parseAnswer("OK PONG - free"),
        )
        assertEquals(
            HandoffProtocol.Answer.Released("AA:BB:CC:DD:EE:FF", alreadyFree = false),
            HandoffProtocol.parseAnswer("OK RELEASED AA:BB:CC:DD:EE:FF"),
        )
        assertEquals(
            HandoffProtocol.Answer.Released("AA:BB:CC:DD:EE:FF", alreadyFree = true),
            HandoffProtocol.parseAnswer("OK ALREADY_FREE AA:BB:CC:DD:EE:FF"),
        )
        assertEquals(HandoffProtocol.Answer.Error("BAD_CODE"), HandoffProtocol.parseAnswer("ERR BAD_CODE"))
        assertEquals(HandoffProtocol.Answer.Error("LOCKED"), HandoffProtocol.parseAnswer("ERR LOCKED"))
        assertEquals(HandoffProtocol.Answer.Error("BAD_TOKEN"), HandoffProtocol.parseAnswer("ERR BAD_TOKEN"))
    }

    @Test fun malformedAnswersAreNotBelieved() {
        assertNull(HandoffProtocol.parseAnswer(null))
        assertNull(HandoffProtocol.parseAnswer(""))
        assertNull(HandoffProtocol.parseAnswer("OK PAIRED short"))
        assertNull(HandoffProtocol.parseAnswer("OK PONG AA:BB:CC:DD:EE:FF maybe"))
        assertNull(HandoffProtocol.parseAnswer("HELLO"))
        assertNull(HandoffProtocol.parseAnswer("OK RELEASED"))
    }

    @Test fun onlyTheHomeNetworkIsSpokenTo() {
        assertTrue(HandoffProtocol.isLanAddress("192.168.1.20"))
        assertTrue(HandoffProtocol.isLanAddress("10.0.0.5"))
        assertTrue(HandoffProtocol.isLanAddress("172.20.1.2"))
        assertTrue(HandoffProtocol.isLanAddress("127.0.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("8.8.8.8"))
        assertFalse(HandoffProtocol.isLanAddress("172.32.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("100.64.0.1"))
        assertFalse(HandoffProtocol.isLanAddress("computer.local"))
        assertFalse(HandoffProtocol.isLanAddress("192.168.1"))
        assertFalse(HandoffProtocol.isLanAddress("192.168.1.999"))
    }

    @Test fun manualResumeAlwaysAsksOrSaysWhyNot() {
        assertEquals(HandoffResumeAction.ASK_COMPUTER, HandoffResume.decide(pairedComputer = true, busy = false))
        assertEquals(HandoffResumeAction.NOT_PAIRED, HandoffResume.decide(pairedComputer = false, busy = false))
        assertEquals(HandoffResumeAction.BUSY, HandoffResume.decide(pairedComputer = true, busy = true))
    }

    @Test fun aPublicHostIsRefusedBeforeAnySocket() {
        assertEquals(
            HandoffProtocol.Answer.Error("NOT_LAN"),
            HandoffClient().pair("8.8.8.8", "123456", "Phone"),
        )
    }
}
