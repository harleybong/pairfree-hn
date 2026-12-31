package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Game mode and two devices together on the MeloBuds A30: the earbuds refuse game mode
 * while two devices is on, but hold both once game mode went on first (the owner's A30
 * in QCY's app, 2026-12-16, LDAC off). PairFree turns two devices off for the game mode
 * write and puts it back once, on the channel after the restart.
 */
class QcyMultipointRestoreTest {
    private class MapStore(val map: MutableMap<String, String> = mutableMapOf()) : TextStore {
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
    }

    private val address = "AA:BB:CC:DD:EE:01"

    @Test
    fun twoDevicesGoesBackOnOnceAfterTheRestart() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        val before = Any()
        restore.turningGameModeOn(multipoint = true, talk = before)
        // The same channel, showing the switches as the write left them: no restore yet,
        // and the intention is not dropped while the restart is still to come.
        assertFalse(restore.decide(before, gameMode = true, multipoint = false, ldac = false, elapsedMs = 0))
        assertFalse(
            restore.decide(
                before, gameMode = true, multipoint = false, ldac = false,
                elapsedMs = QcyMultipointRestore.SAME_CHANNEL_WAIT_MS - 1,
            ),
        )
        // A later channel, as a new driver after the app closed would see it: the
        // intention survived in the settings, and two devices goes back on.
        val reopened = QcyMultipointRestore(store, address)
        val after = Any()
        assertFalse(reopened.decide(after, gameMode = true, multipoint = null, ldac = false), "not reported yet")
        assertTrue(reopened.decide(after, gameMode = true, multipoint = false, ldac = false))
        // The same channel does not write again before the read-back could confirm
        // the first restore; a later channel retries a refused or dropped one.
        assertFalse(reopened.decide(after, gameMode = true, multipoint = false, ldac = false))
        assertTrue(reopened.decide(Any(), gameMode = true, multipoint = false, ldac = false))
    }

    @Test
    fun aRefusedRestoreIsRetriedOnlyABoundedNumberOfTimes() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        restore.turningGameModeOn(multipoint = true, talk = Any())
        repeat(QcyMultipointRestore.MAX_ATTEMPTS) { attempt ->
            assertTrue(
                restore.decide(Any(), gameMode = true, multipoint = false, ldac = false),
                "attempt ${attempt + 1}",
            )
        }
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false), "bounded")
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false), "and stays given up")
    }

    @Test
    fun anOldIntentionExpiresAndAnIncompleteReportSpendsNothing() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        restore.turningGameModeOn(multipoint = true, talk = Any())
        val saved = store.map.values.single().split(':')[1].toLong()
        // Not reported yet: neither spent nor killed, however often it is asked.
        repeat(5) {
            assertFalse(restore.decide(Any(), gameMode = null, multipoint = false, ldac = false, nowEpochMs = saved))
        }
        assertTrue(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false, nowEpochMs = saved))
        // A second intention, left past its life while the app was closed, is dead.
        restore.turningGameModeOn(multipoint = true, talk = Any())
        val again = store.map.values.single().split(':')[1].toLong()
        assertFalse(
            restore.decide(
                Any(), gameMode = true, multipoint = false, ldac = false,
                nowEpochMs = again + QcyMultipointRestore.INTENTION_TTL_MS + 1,
            ),
        )
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false, nowEpochMs = again))
    }
    }

    @Test
    fun aChannelTheRestartDidNotDropRestoresAfterTheWait() {
        // Windows maintains its GATT session and reconnects the LE side by itself, so
        // the same talk goes on after the restart (owner's PC, 2026-12-16). Once the
        // wait is over and the earbuds report game mode on, two devices off and LDAC
        // off, two devices goes back on, exactly once.
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        val talk = Any()
        restore.turningGameModeOn(multipoint = true, talk = talk)
        assertFalse(restore.decide(talk, gameMode = true, multipoint = false, ldac = false, elapsedMs = 3_000))
        assertTrue(
            restore.decide(
                talk, gameMode = true, multipoint = false, ldac = false,
                elapsedMs = QcyMultipointRestore.SAME_CHANNEL_WAIT_MS,
            ),
        )
        assertFalse(
            restore.decide(
                talk, gameMode = true, multipoint = false, ldac = false,
                elapsedMs = QcyMultipointRestore.SAME_CHANNEL_WAIT_MS + 1_000,
            ),
            "no second write on this channel before the first one's read-back",
        )
        assertTrue(restore.waitMs(talk)?.let { it > 0 } == true, "the driver is told to look again")
    }

    @Test
    fun twoDevicesOffIsNeverTurnedOn() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        restore.turningGameModeOn(multipoint = false, talk = Any())
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false))
        restore.turningGameModeOn(multipoint = null, talk = Any())
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false))
        assertEquals(emptyMap<String, String>(), store.map.filterValues { it.isNotEmpty() })
    }

    @Test
    fun ldacStaysOffAndBlocksTheRestoreWhileItIsOn() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        restore.turningGameModeOn(multipoint = true, talk = Any())
        // LDAC on when the earbuds report back: no restore while it is on, and the
        // intention is not spent by that report, which can be the restart's transient.
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = true))
        assertTrue(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false))
    }

    @Test
    fun aRefusedGameModeWriteDropsTheIntention() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        val talk = Any()
        restore.turningGameModeOn(multipoint = true, talk = talk)
        // The read-back on the same channel: game mode still off, two devices off.
        assertFalse(restore.decide(talk, gameMode = false, multipoint = false, ldac = false))
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false))
    }

    @Test
    fun manualChangesDropTheIntention() {
        for ((command, value) in listOf(
            Command.MULTIPOINT to 0,
            Command.MULTIPOINT to 1,
            Command.LDAC to 1,
            Command.GAME_MODE to 0,
        )) {
            val store = MapStore()
            val restore = QcyMultipointRestore(store, address)
            restore.turningGameModeOn(multipoint = true, talk = Any())
            restore.userSet(command, value)
            assertFalse(
                restore.decide(Any(), gameMode = true, multipoint = false, ldac = false),
                "$command $value",
            )
        }
    }

    @Test
    fun alreadyTogetherNeedsNothing() {
        val store = MapStore()
        val restore = QcyMultipointRestore(store, address)
        restore.turningGameModeOn(multipoint = true, talk = Any())
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = true, ldac = false))
        assertFalse(restore.decide(Any(), gameMode = true, multipoint = false, ldac = false))
    }
}
