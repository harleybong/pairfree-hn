package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.bluetooth.dedupeExecutables
import io.github.omegadestroyer.pairfree.eq.TextStore

/**
 * The desktop "when a game opens" rule for one pair of earbuds: the name the
 * user gave it (empty for the default name), the executables the user picked,
 * whether it is on, what leaving the game does, and the profile captured when
 * the game opened (for the Previous exit, kept so a restart mid-game still
 * knows it). Time and place automation stays on Android; this rule is the
 * desktop's, and on Windows it runs only while the earbuds' control is
 * connected on the PC.
 */
data class GameRule(
    val enabled: Boolean = false,
    val executables: Set<String> = emptySet(),
    val exit: GameExitChoice = GameExitChoice.MUSIC,
    val previous: UseProfile? = null,
    val inGame: Boolean = false,
    /** The rule's own name, trimmed and at most 60 characters; empty means the default name. */
    val name: String = "",
    /**
     * The user dismissed this rule's skipped notice for these earbuds: it is
     * not shown again for this rule and device, and another pair's rule has
     * its own. Cleared where the rule is edited back on or fires cleanly.
     */
    val noticeDismissed: Boolean = false,
) {
    /** A rule with no game chosen never fires. */
    val hasGames: Boolean get() = executables.isNotEmpty()
}

/** [GameRule] kept per earbuds address in the settings texts. */
class GameRuleStore(private val store: TextStore) {
    // The automation poll and the settings screen read-modify-write the
    // same rule from different threads; the lock keeps one from losing the
    // other's change (inGame, the dismissed notice, an edited game list).
    private val lock = PlatformLock()

    fun load(address: String): GameRule = lock.withLock { loadLocked(address) }

    private fun loadLocked(address: String): GameRule {
        val text = store.get(key(address))?.takeIf { it.isNotEmpty() } ?: return GameRule()
        val parts = text.split("|")
        if (parts.size < 5) return GameRule()
        return GameRule(
            enabled = parts[0] == "1",
            exit = GameExitChoice.entries.firstOrNull { it.name == parts[1] } ?: GameExitChoice.MUSIC,
            previous = UseProfile.entries.firstOrNull { it.name == parts[2] },
            inGame = parts[3] == "1",
            executables = dedupeExecutables(
                parts[4].takeIf { it.isNotEmpty() }
                    ?.split(";")?.map { unescape(it) }?.filter { it.isNotBlank() }.orEmpty(),
            ),
            // The name is a sixth field, escaped like an executable: a rule
            // saved before it existed has five fields and loads unnamed.
            name = parts.getOrNull(5)?.let { unescape(it) }?.trim()?.take(60).orEmpty(),
            // A seventh field, as the name was a sixth: older rules load undismissed.
            noticeDismissed = parts.getOrNull(6) == "1",
        )
    }

    fun save(address: String, rule: GameRule) {
        lock.withLock { saveLocked(address, rule) }
    }

    private fun saveLocked(address: String, rule: GameRule) {
        store.put(
            key(address),
            listOf(
                if (rule.enabled) "1" else "0",
                rule.exit.name,
                rule.previous?.name ?: "-",
                if (rule.inGame) "1" else "0",
                dedupeExecutables(rule.executables).sorted().joinToString(";") { escape(it) },
                escape(rule.name.trim().take(60)),
                if (rule.noticeDismissed) "1" else "0",
            ).joinToString("|"),
        )
    }

    /** [transform] applied to the rule at [address] and saved, as one locked step; the rule as saved. */
    fun update(address: String, transform: (GameRule) -> GameRule): GameRule = lock.withLock {
        val next = transform(loadLocked(address))
        saveLocked(address, next)
        next.copy(executables = dedupeExecutables(next.executables), name = next.name.trim().take(60))
    }

    /**
     * The enabled rules with games among [addresses], in the order given:
     * the automation considers every eligible pair, not only the one the
     * window happens to show, so a rule for earbuds connected for sound
     * still fires while another pair is selected on screen.
     */
    fun eligible(addresses: Collection<String>): List<Pair<String, GameRule>> = lock.withLock {
        addresses.distinct().mapNotNull { address ->
            loadLocked(address).takeIf { it.enabled && it.hasGames }?.let { address to it }
        }
    }

    private fun key(address: String) = "game_rule_" + address.lowercase()

    private fun escape(text: String): String =
        text.replace("%", "%25").replace(";", "%3B").replace("|", "%7C").replace("\n", "%0A").replace("\r", "%0D")

    private fun unescape(text: String): String =
        text.replace("%3B", ";").replace("%7C", "|").replace("%0A", "\n").replace("%0D", "\r").replace("%25", "%")
}
