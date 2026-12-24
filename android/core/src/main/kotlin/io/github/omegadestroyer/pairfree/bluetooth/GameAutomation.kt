package io.github.omegadestroyer.pairfree.bluetooth

/**
 * The "when a game opens" automation, shared by Android and the desktop apps: while a
 * chosen game is in front, the earbuds are in the Game profile; when it closes, the
 * rule's exit choice runs. This file is the pure part only (choices, the debounced
 * transition, name matching); each system watches its own foreground app or window and
 * applies through [EarbudsConnection.applyProfile], only while the rule is on and the
 * earbuds' control is connected on that device.
 */

/**
 * What a game rule does when the game closes: apply the Game, Music or Street profile,
 * go back to the profile the earbuds were in before the game ([PREVIOUS], captured when
 * the game opened, Music where it could not be read), or only turn game mode off and
 * leave the rest as it is ([GAME_OFF]). Music is the default.
 */
enum class GameExitChoice { GAME, MUSIC, STREET, PREVIOUS, GAME_OFF }

/** What a game rule applies when the game closes, worked out from its [GameExitChoice]. */
sealed interface GameExitAction {
    /** Apply this use profile whole. */
    data class Profile(val profile: UseProfile) : GameExitAction

    /** Only turn game mode off; ANC, LDAC, multipoint and EQ stay as they are. */
    data object GameModeOff : GameExitAction
}

/**
 * The exit action for [choice]: the named profile, the [previous] profile captured when
 * the game opened (Music where none could be captured), or game mode off alone.
 */
fun resolveGameExit(choice: GameExitChoice, previous: UseProfile?): GameExitAction = when (choice) {
    GameExitChoice.GAME -> GameExitAction.Profile(UseProfile.GAME)
    GameExitChoice.MUSIC -> GameExitAction.Profile(UseProfile.MUSIC)
    GameExitChoice.STREET -> GameExitAction.Profile(UseProfile.STREET)
    GameExitChoice.PREVIOUS -> GameExitAction.Profile(previous ?: UseProfile.MUSIC)
    GameExitChoice.GAME_OFF -> GameExitAction.GameModeOff
}

/** What one debounced foreground reading means for a game rule. */
enum class GameTransition { NONE, ENTER, EXIT }

/**
 * The game watcher's debounce, pure so it is tested without a device: a reading is
 * whether the app or window in front is one of the rule's games, or null where nothing
 * could be read (screen off, no usage access, a system overlay in front). Entering and
 * leaving both need the same side of the line read [CONFIRM_READINGS] times in a row,
 * so a notification shade, a permission dialog or a quick switch through the launcher
 * or taskbar never flaps the profile, and the earbuds are not restarted for a glance.
 * A null reading holds the state and clears the count.
 */
data class GameWatchState(
    val inGame: Boolean = false,
    /** The side the last readings point to, where it differs from [inGame]. */
    val candidateInGame: Boolean? = null,
    val candidateReadings: Int = 0,
) {
    companion object {
        /** Readings in a row that confirm entering or leaving, at the watcher's poll. */
        const val CONFIRM_READINGS = 2
    }
}

/** One foreground reading ([foregroundIsGame], null where unread) against [state]. */
fun gameReading(state: GameWatchState, foregroundIsGame: Boolean?): Pair<GameWatchState, GameTransition> {
    if (foregroundIsGame == null) return state.copy(candidateInGame = null, candidateReadings = 0) to GameTransition.NONE
    if (foregroundIsGame == state.inGame) {
        return state.copy(candidateInGame = null, candidateReadings = 0) to GameTransition.NONE
    }
    val readings = if (state.candidateInGame == foregroundIsGame) state.candidateReadings + 1 else 1
    if (readings < GameWatchState.CONFIRM_READINGS) {
        return state.copy(candidateInGame = foregroundIsGame, candidateReadings = readings) to GameTransition.NONE
    }
    val next = GameWatchState(inGame = foregroundIsGame)
    return next to if (foregroundIsGame) GameTransition.ENTER else GameTransition.EXIT
}

/**
 * An executable name as the desktop rule compares it: the file name alone, lowercased,
 * with or without its `.exe`. A full path the user picked and the bare name Windows
 * reports for the foreground window meet here.
 */
fun executableKey(nameOrPath: String): String =
    nameOrPath.trim().replace('\\', '/').substringAfterLast('/').lowercase().removeSuffix(".exe")

/** True when the foreground executable is one of the rule's [selected] games. */
fun isGameExecutable(selected: Set<String>, foreground: String?): Boolean {
    val key = foreground?.let(::executableKey)?.takeIf { it.isNotEmpty() } ?: return false
    return selected.any { executableKey(it) == key }
}

/**
 * A profile's values as the Windows game rule applies them. LDAC does not work on the
 * PC, so Windows never turns it on and never promises it: entering the game turns LDAC
 * off first where it came on from the phone and would conflict with game mode and
 * multipoint (the write order in [planProfile] already puts LDAC off before the
 * others on), and leaving for Music does not turn it back on. Multipoint stays on,
 * since nothing here fights it. ANC, EQ and wind keep the edited profile's values, or
 * the defaults where the profile was never edited. Android applies the profile as it
 * stands; this adaptation is Windows automation only.
 */
fun windowsGameSettings(profile: UseProfile, edited: ProfileSettings): ProfileSettings = when (profile) {
    UseProfile.GAME -> edited.copy(gameMode = true, multipoint = true, ldac = false)
    UseProfile.MUSIC, UseProfile.STREET -> edited.copy(
        gameMode = false,
        multipoint = true,
        // Never on from Windows; an edited "off" still goes out, an edited "on" is kept
        // as it stands instead of being promised.
        ldac = if (edited.ldac == true) null else edited.ldac,
    )
}
