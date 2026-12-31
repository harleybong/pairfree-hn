package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import kotlin.time.Clock
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Putting two devices back after game mode on the MeloBuds A30 (item 4A, gameModePro).
 *
 * The earbuds refuse game mode while two devices is on, yet the two stay on together once
 * game mode went on first: QCY Audio's panel declares no conflict between them, only LDAC
 * against both, and the owner's A30 held both switches on in QCY's app (2026-12-16).
 * So turning game mode on with two devices on turns two devices off for the write
 * (QcySession), the earbuds restart, and this remembers the intention across the restart,
 * and across the app closing, in the app's settings under the device's address. On the
 * next channel, once the earbuds report game mode on, two devices off and LDAC off, two
 * devices goes back on.
 *
 * The intention is resilient but bounded. A restore write the earbuds refuse, or a
 * channel that drops under it, does not lose the intention: it is tried again on a later
 * channel, or on the same channel after [RETRY_WAIT_MS] (past the read-back, so the
 * state read then is the earbuds' own), at most [MAX_ATTEMPTS] writes in all. It dies
 * when two devices is reported on (the goal, however it got there), when a manual change
 * of game mode, two devices or LDAC makes it stale, when game mode is reported off with
 * two devices off on the channel the write went out on (the write was refused), and
 * after [INTENTION_TTL_MS], so an intention from a long-closed app never surprises the
 * user on a later day. LDAC reported on only blocks the restore while it is on; it does
 * not kill the intention, because that report can be the restart's own transient.
 * LDAC is never turned back on.
 *
 * On Windows the channel may not drop at all: the GATT session is maintained, Windows
 * reconnects the LE side by itself after the restart, and the same talk goes on
 * (owner's PC, 2026-12-16: game mode turned two devices off and it never came back,
 * while Android, whose channel drops, restored it). So the same channel also restores,
 * but only once the restart has had time to happen and the earbuds report the three
 * switches back: the state right after the write is PairFree's own guess, and writing
 * two devices back before the restart would lose the write in it.
 */
internal class QcyMultipointRestore(private val store: TextStore?, private val address: String) {
    /** The channel the intention was saved on; the restore waits for a later one, after the restart. */
    private var savedOn: Any? = null

    /** When game mode was turned on, for the same-channel wait after the restart. */
    private var savedAt: TimeMark? = null

    /** The channel the last restore write went out on, and when, for its confirmation wait. */
    private var attemptedOn: Any? = null
    private var attemptedAt: TimeMark? = null

    /** The kept intention: when it was saved (epoch ms, null for a legacy "1") and how many restore writes went out. */
    private data class Intention(val savedEpochMs: Long?, val attempts: Int)

    private fun intention(): Intention? {
        val text = store?.get(KEY + address)?.takeIf { it.isNotEmpty() } ?: return null
        val parts = text.split(':')
        if (parts.firstOrNull() != "1") return null
        return Intention(parts.getOrNull(1)?.toLongOrNull(), parts.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
    }

    private fun keep(savedEpochMs: Long?, attempts: Int) {
        store?.put(KEY + address, "1:${savedEpochMs ?: ""}:$attempts")
    }

    private fun clear() {
        savedOn = null
        savedAt = null
        attemptedOn = null
        attemptedAt = null
        if (intention() != null) store?.put(KEY + address, "")
    }

    /** Game mode is being turned on: remember two devices only when it was on. */
    fun turningGameModeOn(multipoint: Boolean?, talk: Any?) {
        if (multipoint == true) {
            keep(Clock.System.now().toEpochMilliseconds(), attempts = 0)
            savedOn = talk
            savedAt = TimeSource.Monotonic.markNow()
            attemptedOn = null
            attemptedAt = null
        } else {
            clear()
        }
    }

    /** A manual change of any of the three switches makes the intention stale. */
    fun userSet(command: Command, value: Int) {
        if (command == Command.MULTIPOINT || command == Command.LDAC ||
            (command == Command.GAME_MODE && value == 0)
        ) clear()
    }

    /**
     * How long [talk] still has to wait before [decide] can restore on it, or null when
     * no wait is owed: the same-channel restart wait before the first restore, and the
     * confirmation wait after a restore write on this channel. The driver schedules one
     * more look after it, as nothing else may publish meanwhile.
     */
    fun waitMs(talk: Any?): Long? {
        if (intention() == null || talk == null) return null
        val waits = listOfNotNull(
            if (talk === savedOn && attemptedOn == null) {
                savedAt?.elapsedNow()?.inWholeMilliseconds?.let { SAME_CHANNEL_WAIT_MS - it }
            } else null,
            if (talk === attemptedOn) {
                attemptedAt?.elapsedNow()?.inWholeMilliseconds?.let { RETRY_WAIT_MS - it }
            } else null,
        )
        return waits.filter { it > 0 }.maxOrNull()
    }

    /** [waitMs], under the name the same-channel wait had. */
    fun sameChannelWaitMs(talk: Any?): Long? = waitMs(talk)

    /**
     * Whether two devices goes back on now, from what the earbuds report on [talk].
     * Null is not reported yet, and an incomplete report never spends or kills the
     * intention. A true here spends one of the bounded attempts before the write, so a
     * drop under the write is retried on a later channel and never loops. [elapsedMs]
     * is how long ago game mode was turned on, and [nowEpochMs] the wall clock for the
     * intention's age, both for tests.
     */
    fun decide(
        talk: Any?,
        gameMode: Boolean?,
        multipoint: Boolean?,
        ldac: Boolean?,
        elapsedMs: Long = savedAt?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE,
        nowEpochMs: Long = Clock.System.now().toEpochMilliseconds(),
    ): Boolean {
        val intention = intention() ?: return false
        if (intention.savedEpochMs != null && nowEpochMs - intention.savedEpochMs > INTENTION_TTL_MS) {
            clear()
            return false
        }
        if (gameMode == null || multipoint == null || ldac == null) return false
        // The goal, however it got there, except the optimistic value of our own
        // restore write on this channel before its read-back could confirm it.
        if (gameMode && multipoint) {
            val ownGuess = talk != null && talk === attemptedOn &&
                (attemptedAt?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE) < RETRY_WAIT_MS
            if (!ownGuess) clear()
            return false
        }
        if (talk != null && talk === savedOn && attemptedOn == null) {
            if (!gameMode && !multipoint) {
                // The read-back on the channel the game write went out on: refused.
                clear()
                return false
            }
            if (elapsedMs < SAME_CHANNEL_WAIT_MS) return false
        }
        // Only the one combination restores. Anything else is blocked, not spent:
        // LDAC on may be the restart's transient, and game mode off on a later
        // channel may still be the read settling; the TTL bounds both.
        if (!gameMode || multipoint || ldac) return false
        if (talk != null && talk === attemptedOn &&
            (attemptedAt?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE) < RETRY_WAIT_MS
        ) return false
        if (intention.attempts >= MAX_ATTEMPTS) {
            clear()
            return false
        }
        keep(intention.savedEpochMs, intention.attempts + 1)
        attemptedOn = talk
        attemptedAt = TimeSource.Monotonic.markNow()
        return true
    }

    companion object {
        private const val KEY = "qcy_multipoint_after_game_"

        /**
         * How long a channel the restart did not drop waits before two devices goes back
         * on: past the restart itself and past the 3 s read-back, so the state the
         * decision reads is the earbuds' own report after they came back.
         */
        const val SAME_CHANNEL_WAIT_MS = 8_000L

        /** The same wait after a restore write, before it may be tried again on this channel. */
        const val RETRY_WAIT_MS = SAME_CHANNEL_WAIT_MS

        /** Restore writes in all, across channels, before the intention is given up. */
        const val MAX_ATTEMPTS = 3

        /** How long a kept intention stays alive across the app closing. */
        const val INTENTION_TTL_MS = 30L * 60_000
    }
}
