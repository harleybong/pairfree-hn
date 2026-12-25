package io.github.omegadestroyer.pairfree.shell

/**
 * A plain reentrant lock for the shell's shared state: the settings file is
 * written from the window thread (bounds, choices) and from the connection
 * threads (the store texts, battery history, game rule) at the same time,
 * and those writes must not interleave. Reentrant, because a settings change
 * saves inside the same lock its getter was read under.
 */
expect class PlatformLock() {
    fun lock()
    fun unlock()
}

/** Runs [block] under this lock, releasing it however [block] ends. */
inline fun <T> PlatformLock.withLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}
