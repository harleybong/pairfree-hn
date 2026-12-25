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
        assertTrue(isGameExecutable(setOf("C:\\Games\\Hades.exe"), "c:/games/hades.exe"))
        assertFalse(isGameExecutable(setOf("C:\\Games\\Hades.exe"), "D:\\Other\\Hades.exe"))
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

    @Test
    fun ruleNameSurvivesSavingAndOldRulesLoadUnnamed() {
        val memory = MemoryStore()
        val store = GameRuleStore(memory)
        // Separators and a percent in the name survive the escaped sixth field.
        val rule = GameRule(enabled = true, executables = setOf("Hades.exe"), name = "Jogo | 100%; noite")
        store.save("AA:BB", rule)
        assertEquals(rule, store.load("AA:BB"))
        // A rule saved before the name existed has five fields and loads unnamed.
        memory.texts["game_rule_cc:dd"] = "1|MUSIC|-|0|Hades.exe"
        val old = store.load("CC:DD")
        assertEquals("", old.name)
        assertEquals(setOf("Hades.exe"), old.executables)
        assertTrue(old.enabled)
        // Saving trims the name and caps it at 60 characters.
        store.save("EE:FF", GameRule(name = "  " + "x".repeat(70) + "  "))
        assertEquals("x".repeat(60), store.load("EE:FF").name)
    }


    @Test
    fun duplicatesCollapseNoticeIsPerRuleAndEligibleCoversEveryPair() {
        val store = GameRuleStore(MemoryStore())
        store.save(
            "AA:BB",
            GameRule(
                enabled = true,
                executables = setOf("C:\\Games\\Hades.exe", "c:/games/hades.exe", "Hades.exe"),
                noticeDismissed = true,
            ),
        )
        store.save("CC:DD", GameRule(enabled = true, executables = setOf("retroarch.exe")))
        store.save("EE:FF", GameRule(enabled = false, executables = setOf("retroarch.exe")))
        val loaded = store.load("AA:BB")
        assertEquals(1, loaded.executables.size)
        assertTrue(loaded.noticeDismissed)
        assertEquals(false, store.load("CC:DD").noticeDismissed)
        // Not only the selected pair: every eligible address is considered.
        assertEquals(
            listOf("CC:DD", "AA:BB"),
            store.eligible(listOf("CC:DD", "EE:FF", "AA:BB", "CC:DD")).map { it.first },
        )
        val updated = store.update("AA:BB") { it.copy(inGame = true) }
        assertTrue(updated.inGame && updated.noticeDismissed)
    }
}
