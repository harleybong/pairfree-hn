package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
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
 * devices goes back on exactly once: the intention is cleared before the write, so a
 * refusal, a drop or a restart never loops. LDAC is never turned back on, and any manual
 * change of game mode, two devices or LDAC drops the intention.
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

    private fun remembered(): Boolean = store?.get(KEY + address) == "1"

    private fun clear() {
        savedOn = null
        savedAt = null
        if (remembered()) store?.put(KEY + address, "")
    }

    /** Game mode is being turned on: remember two devices only when it was on. */
    fun turningGameModeOn(multipoint: Boolean?, talk: Any?) {
        if (multipoint == true) {
            store?.put(KEY + address, "1")
            savedOn = talk
            savedAt = TimeSource.Monotonic.markNow()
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

    /** How long the same channel still has to wait before the restore, or null when it does not. */
    fun sameChannelWaitMs(talk: Any?): Long? {
        if (!remembered() || talk == null || talk !== savedOn) return null
        val elapsed = savedAt?.elapsedNow()?.inWholeMilliseconds ?: return null
        return (SAME_CHANNEL_WAIT_MS - elapsed).takeIf { it > 0 }
    }

    /**
     * Whether two devices goes back on now, from what the earbuds report on [talk].
     * Null is not reported yet. On the channel the intention was saved on, a read-back of
     * game mode off with two devices off means the write was refused, and the intention
     * dies there instead of surfacing on some later connection; game mode on with two
     * devices off restores once [SAME_CHANNEL_WAIT_MS] has passed, for a channel the
     * restart did not drop. [elapsedMs] is how long ago game mode was turned on, for tests.
     */
    fun decide(
        talk: Any?,
        gameMode: Boolean?,
        multipoint: Boolean?,
        ldac: Boolean?,
        elapsedMs: Long = savedAt?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE,
    ): Boolean {
        if (!remembered()) return false
        if (talk != null && talk === savedOn) {
            if (gameMode == false && multipoint == false) {
                clear()
                return false
            }
            if (elapsedMs < SAME_CHANNEL_WAIT_MS) return false
        }
        if (gameMode == null || multipoint == null || ldac == null) return false
        clear()
        return gameMode && !multipoint && !ldac
    }

    companion object {
        private const val KEY = "qcy_multipoint_after_game_"

        /**
         * How long a channel the restart did not drop waits before two devices goes back
         * on: past the restart itself and past the 3 s read-back, so the state the
         * decision reads is the earbuds' own report after they came back.
         */
        const val SAME_CHANNEL_WAIT_MS = 8_000L
    }
}
