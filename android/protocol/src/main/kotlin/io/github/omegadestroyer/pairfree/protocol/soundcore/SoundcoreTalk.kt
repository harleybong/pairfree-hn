package io.github.omegadestroyer.pairfree.protocol.soundcore

import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Fed
import io.github.omegadestroyer.pairfree.protocol.FitTest
import io.github.omegadestroyer.pairfree.protocol.Pacing
import io.github.omegadestroyer.pairfree.protocol.SessionTalk
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup

/**
 * Soundcore earbuds: asks for the state on connecting and now and then after, and applies every packet. The earbuds also
 * send changes unasked. A setting goes out as the model's packets, and the whole state is read back a moment later, which
 * confirms it.
 */
public class SoundcoreTalk(model: String) : SessionTalk<ByteArray>() {
    public val session: SoundcoreSession = SoundcoreSession(model)
    private val parser = SoundcoreParser(checksum = session.layout?.checksum ?: true)
    private var wrote = false
    private var askedLists = false
    private var outbox: List<ByteArray> = emptyList()
    // P31i (D1202): multipoint / LDAC to re-enable once the state shows the firmware dropped
    // them on the game-mode write (see set and feed). A manual off clears them in set.
    private var reEnableMultipoint = false
    private var reEnableLdac = false
    override val state: EarbudState get() = session.state
    override val groups: List<SettingGroup> get() = session.groups
    override val fitTest: FitTest get() = session
    override val pacing: Pacing = Pacing()
    override fun start(): List<ByteArray> = listOf(session.requestState())
    override fun poll(): List<ByteArray> = withPeers()
    override fun bytes(message: ByteArray): ByteArray = message
    override fun takeReadBacks(): List<ByteArray> = if (wrote) withPeers().also { wrote = false } else emptyList()
    override fun takeOutbox(): List<ByteArray> = outbox.also { outbox = emptyList() }

    /** The state request, and the lists the earbuds keep besides it. */
    private fun withPeers(): List<ByteArray> = listOf(session.requestState()) + session.requestLists()
    override fun set(command: Command, value: Int): List<ByteArray>? {
        // The P31i (D1202) drops multipoint (and LDAC) when game mode is turned on: its firmware
        // disables dual connections on the spatial game-mode write, even though the combination is
        // possible — the earbuds report all three on together when game mode is enabled first and
        // multipoint after (tried on a P31i, 2026-12-09; seen again in a video on 2026-12-10, where
        // multipoint switched off the moment game mode was switched on). Re-enable what was on
        // right after the game-mode write, so the three stay on together. The immediate re-enable
        // below races the firmware's drop (it sometimes lands before the drop, so the drop undoes
        // it — seen on the P31i on 2026-12-10, where it then failed once in a while), so the state
        // that shows it off re-enables it again in feed.
        val reEnable = if (command == Command.GAME_MODE && value != 0 && session.model == "D1202") {
            listOfNotNull(
                Command.MULTIPOINT.takeIf { session.state.switch(it) == true },
                Command.LDAC.takeIf { session.state.switch(it) == true },
            )
        } else emptyList()
        val packet = session.set(command, value) ?: return null
        if (command == Command.GAME_MODE && session.model == "D1202") {
            reEnableMultipoint = value != 0 && Command.MULTIPOINT in reEnable
            reEnableLdac = value != 0 && Command.LDAC in reEnable
        }
        // A manual off is the user's choice: never re-enable after it.
        if (command == Command.MULTIPOINT && value == 0) reEnableMultipoint = false
        if (command == Command.LDAC && value == 0) reEnableLdac = false
        val extra = reEnable.mapNotNull { session.set(it, 1) }
        return written(listOf(packet) + extra)
    }
    override fun change(change: SettingChange): List<ByteArray>? = session.change(change)?.let { written(session.frames(it)) }

    /** [frames] are a write: the state is read back after them ([takeReadBacks]). */
    public fun written(frames: List<ByteArray>): List<ByteArray> = frames.also { wrote = true }

    override fun feed(bytes: ByteArray): Fed {
        var changed = false
        var stateRefreshed = false
        for (packet in parser.feed(bytes)) guarded {
            log?.let { it("recv $packet") }
            if (session.receive(packet)) changed = true
            if (packet.command == SoundcoreCommand.STATE) stateRefreshed = true
            // The first state that shows there are lists (two devices switched on, or a dongle): ask at once rather than at the next poll.
            if (!askedLists && session.lastState != null && session.requestLists().isNotEmpty()) {
                askedLists = true
                outbox = session.requestLists()
            }
        }
        // P31i safety net for the race in set: once a fresh state shows game mode on but
        // multipoint (or LDAC) off after the game-mode write — the firmware's drop beat the
        // immediate re-enable — re-enable it now that the drop has happened. The flag is set
        // only by turning game mode on, and a manual off clears it in set, so this never
        // overrides the user. Only on a fresh state, never on a stale one.
        if (stateRefreshed && session.model == "D1202") {
            val gameModeOn = session.state.switch(Command.GAME_MODE) == true
            if (reEnableMultipoint) {
                if (gameModeOn && session.state.switch(Command.MULTIPOINT) == false) {
                    session.set(Command.MULTIPOINT, 1)?.let { outbox += it }
                }
                reEnableMultipoint = false
            }
            if (reEnableLdac) {
                if (gameModeOn && session.state.switch(Command.LDAC) == false) {
                    session.set(Command.LDAC, 1)?.let { outbox += it }
                }
                reEnableLdac = false
            }
        }
        return Fed(changed)
    }
}
