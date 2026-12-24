package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.bluetooth.GameExitAction
import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.GameTransition
import io.github.omegadestroyer.pairfree.bluetooth.GameWatchState
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.bluetooth.gameReading
import io.github.omegadestroyer.pairfree.bluetooth.isGameExecutable
import io.github.omegadestroyer.pairfree.bluetooth.resolveGameExit
import io.github.omegadestroyer.pairfree.bluetooth.windowsGameSettings
import io.github.omegadestroyer.pairfree.eq.TextStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameRuleTest {
    private class MemoryStore : TextStore {
        val texts = mutableMapOf<String, String>()
        override fun get(key: String): String? = texts[key]
        override fun put(key: String, value: String) {
            texts[key] = value
        }
    }

    @Test
    fun ruleSurvivesSaving() {
        val store = GameRuleStore(MemoryStore())
        val rule = GameRule(
            enabled = true,
            executables = setOf("Hades.exe", "retroarch.exe"),
            exit = GameExitChoice.PREVIOUS,
            previous = UseProfile.STREET,
            inGame = true,
        )
        store.save("AA:BB", rule)
        assertEquals(rule, store.load("AA:BB"))
        // Another pair has its own rule, off with Music as the exit default.
        assertEquals(GameRule(), store.load("CC:DD"))
        assertEquals(GameExitChoice.MUSIC, store.load("CC:DD").exit)
    }

    @Test
    fun transitionNeedsTwoReadings() {
        var state = GameWatchState()
        var transition: GameTransition
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        gameReading(state, true).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.ENTER, transition)
        gameReading(state, false).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.NONE, transition)
        gameReading(state, false).also { state = it.first; transition = it.second }
        assertEquals(GameTransition.EXIT, transition)
    }

    @Test
    fun exitChoicesAndExecutableMatching() {
        assertEquals(
            GameExitAction.Profile(UseProfile.MUSIC),
            resolveGameExit(GameExitChoice.PREVIOUS, null),
        )
        assertEquals(GameExitAction.GameModeOff, resolveGameExit(GameExitChoice.GAME_OFF, UseProfile.MUSIC))
        assertTrue(isGameExecutable(setOf("C:\\Games\\Hades.exe"), "hades"))
        assertFalse(isGameExecutable(setOf("Hades.exe"), "chrome.exe"))
    }

    @Test
    fun windowsNeverTurnsLdacOn() {
        val game = windowsGameSettings(UseProfile.GAME, Profiles.defaults(UseProfile.GAME).copy(ldac = true))
        assertEquals(true, game.gameMode)
        assertEquals(true, game.multipoint)
        assertEquals(false, game.ldac)
        val music = windowsGameSettings(UseProfile.MUSIC, Profiles.defaults(UseProfile.MUSIC))
        assertEquals(false, music.gameMode)
        assertEquals(true, music.multipoint)
        assertNull(music.ldac)
    }
}
