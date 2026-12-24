package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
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
) {
    /** A rule with no game chosen never fires. */
    val hasGames: Boolean get() = executables.isNotEmpty()
}

/** [GameRule] kept per earbuds address in the settings texts. */
class GameRuleStore(private val store: TextStore) {
    fun load(address: String): GameRule {
        val text = store.get(key(address))?.takeIf { it.isNotEmpty() } ?: return GameRule()
        val parts = text.split("|")
        if (parts.size < 5) return GameRule()
        return GameRule(
            enabled = parts[0] == "1",
            exit = GameExitChoice.entries.firstOrNull { it.name == parts[1] } ?: GameExitChoice.MUSIC,
            previous = UseProfile.entries.firstOrNull { it.name == parts[2] },
            inGame = parts[3] == "1",
            executables = parts[4].takeIf { it.isNotEmpty() }
                ?.split(";")?.map { unescape(it) }?.filter { it.isNotBlank() }?.toSet().orEmpty(),
            // The name is a sixth field, escaped like an executable: a rule
            // saved before it existed has five fields and loads unnamed.
            name = parts.getOrNull(5)?.let { unescape(it) }?.trim()?.take(60).orEmpty(),
        )
    }

    fun save(address: String, rule: GameRule) {
        store.put(
            key(address),
            listOf(
                if (rule.enabled) "1" else "0",
                rule.exit.name,
                rule.previous?.name ?: "-",
                if (rule.inGame) "1" else "0",
                rule.executables.sorted().joinToString(";") { escape(it) },
                escape(rule.name.trim().take(60)),
            ).joinToString("|"),
        )
    }

    private fun key(address: String) = "game_rule_" + address.lowercase()

    private fun escape(text: String): String =
        text.replace("%", "%25").replace(";", "%3B").replace("|", "%7C").replace("\n", "%0A").replace("\r", "%0D")

    private fun unescape(text: String): String =
        text.replace("%3B", ";").replace("%7C", "|").replace("%0A", "\n").replace("%0D", "\r").replace("%25", "%")
}
