package io.github.omegadestroyer.pairfree.protocol.edifier

/**
 * What PairFree remembers of one Edifier device's name and button modes, so a power-off that resets them can be
 * undone on the next connect. The earbuds forget both when they power off, and the official app never re-applies
 * them; PairFree remembers them instead. The app supplies it, backed by its settings; null where there is none,
 * and then nothing is remembered or re-applied.
 */
public interface EdifierDesired {
    /** The name the user last set for this device in PairFree, or null when they never renamed it there. */
    public fun name(): String?

    /** The button mask the user last set for this device (bits: 1 normal, 2 ANC, 4 ambient), or null when never set. */
    public fun buttons(): Int?

    /** Remembers [name] as the name this device should hold. */
    public fun saveName(name: String)

    /** Remembers [mask] as the button modes this device should hold. */
    public fun saveButtons(mask: Int)
}
