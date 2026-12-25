package io.github.omegadestroyer.pairfree.bluetooth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GameAutomationTest {
    @Test
    fun `entering and leaving need two readings in a row`() {
        var state = GameWatchState()
        var transition: GameTransition
        // One game reading is a glance, not entering.
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        assertFalse(state.inGame)
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.ENTER, transition)
        assertTrue(state.inGame)
        // Staying in the game fires nothing again.
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        // A quick switch out and back never leaves.
        gameReading(state, false).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        assertTrue(state.inGame)
        // Two readings out leave.
        gameReading(state, false).also { state = it.first; transition = it.second }
        gameReading(state, false).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.EXIT, transition)
        assertFalse(state.inGame)
    }

    @Test
    fun `an unread reading holds the state and clears the count`() {
        var state = GameWatchState(inGame = true)
        state = gameReading(state, false).first
        val (held, transition) = gameReading(state, null)
        assertEquals(GameTransition.NONE, transition)
        assertTrue(held.inGame)
        // The count cleared, so one more reading out is not leaving yet.
        val (next, after) = gameReading(held, false)
        assertEquals(GameTransition.NONE, after)
        assertTrue(next.inGame)
    }

    @Test
    fun `exit choices resolve, previous falling back to music`() {
        assertEquals(GameExitAction.Profile(UseProfile.GAME), resolveGameExit(GameExitChoice.GAME, UseProfile.STREET))
        assertEquals(GameExitAction.Profile(UseProfile.MUSIC), resolveGameExit(GameExitChoice.MUSIC, UseProfile.STREET))
        assertEquals(GameExitAction.Profile(UseProfile.STREET), resolveGameExit(GameExitChoice.STREET, null))
        assertEquals(GameExitAction.Profile(UseProfile.STREET), resolveGameExit(GameExitChoice.PREVIOUS, UseProfile.STREET))
        assertEquals(GameExitAction.Profile(UseProfile.MUSIC), resolveGameExit(GameExitChoice.PREVIOUS, null))
        assertEquals(GameExitAction.GameModeOff, resolveGameExit(GameExitChoice.GAME_OFF, UseProfile.MUSIC))
    }

    @Test
    fun `executable names meet with or without path and extension`() {
        val selected = setOf("C:\\Games\\Hades\\Hades.exe", "retroarch")
        assertTrue(isGameExecutable(selected, "Hades.exe"))
        assertTrue(isGameExecutable(selected, "hades"))
        assertTrue(isGameExecutable(selected, "RetroArch.EXE"))
        assertFalse(isGameExecutable(selected, "chrome.exe"))
        assertFalse(isGameExecutable(selected, null))
        assertFalse(isGameExecutable(emptySet(), "Hades.exe"))
    }

    @Test
    fun `windows game turns ldac off and keeps multipoint, music never turns ldac on`() {
        val editedGame = Profiles.defaults(UseProfile.GAME).copy(ldac = true, multipoint = false)
        val game = windowsGameSettings(UseProfile.GAME, editedGame)
        assertEquals(true, game.gameMode)
        assertEquals(true, game.multipoint)
        assertEquals(false, game.ldac)

        val music = windowsGameSettings(UseProfile.MUSIC, Profiles.defaults(UseProfile.MUSIC))
        assertEquals(false, music.gameMode)
        assertEquals(true, music.multipoint)
        // The edited Music profile asks LDAC on; Windows keeps it as it stands instead.
        assertNull(music.ldac)
        assertEquals(Profiles.defaults(UseProfile.MUSIC).ancMode, music.ancMode)

        val street = windowsGameSettings(UseProfile.STREET, Profiles.defaults(UseProfile.STREET))
        assertEquals(false, street.gameMode)
        assertEquals(true, street.multipoint)
        assertEquals(false, street.ldac)
        assertEquals(true, street.wind)
    }

    @Test
    fun `full paths must match, bare names meet by name, duplicates collapse`() {
        val selected = setOf("C:\\Games\\Hades\\Hades.exe")
        assertTrue(isGameExecutable(selected, "c:/games/hades/hades.EXE"))
        // The same file name elsewhere is another program, not the game.
        assertFalse(isGameExecutable(selected, "C:\\Other\\Hades.exe"))
        // A bare foreground name can only meet by name.
        assertTrue(isGameExecutable(selected, "Hades.exe"))
        assertEquals(
            setOf("C:\\Games\\Hades.exe", "D:\\retroarch.exe"),
            dedupeExecutables(
                listOf(
                    "C:\\Games\\Hades.exe", "c:/games/hades.exe", "Hades.exe",
                    "D:\\retroarch.exe", "d:\\RETROARCH.EXE",
                ),
            ),
        )
    }
}
