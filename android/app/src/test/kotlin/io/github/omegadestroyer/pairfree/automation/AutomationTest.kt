package io.github.omegadestroyer.pairfree.automation

import io.github.omegadestroyer.pairfree.bluetooth.GameExitChoice
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Calendar

class AutomationTest {
    private fun rule(
        trigger: AutomationTrigger = AutomationTrigger.SCHEDULE,
        hour: Int = 8,
        minute: Int = 0,
        daysMask: Int = 0,
        enabled: Boolean = true,
        moment: PlaceMoment = PlaceMoment.ARRIVE,
        radius: Int = 200,
    ) = AutomationRule(
        id = 7, name = "Trabalho | manhã", address = "AA:BB", deviceName = "QCY MeloBuds A30",
        profile = UseProfile.STREET, enabled = enabled, trigger = trigger, hour = hour,
        minute = minute, daysMask = daysMask, placeName = "Casa", latitude = -5.79,
        longitude = -35.21, radiusMeters = radius, moment = moment, lastRunMs = 123,
        approximate = true,
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `next occurrence later today, else tomorrow`() {
        // 2026-12-16 is a Wednesday.
        assertEquals(at(2026, 12, 16, 8, 0), nextOccurrence(rule(), at(2026, 12, 16, 7, 0)))
        assertEquals(at(2026, 12, 17, 8, 0), nextOccurrence(rule(), at(2026, 12, 16, 8, 0)))
        assertEquals(at(2026, 12, 17, 8, 0), nextOccurrence(rule(), at(2026, 12, 16, 9, 30)))
    }

    @Test
    fun `weekday mask skips the weekend`() {
        // Friday 2026-12-18 after the time: Mon to Fri next lands Monday 2026-12-21.
        assertEquals(
            at(2026, 12, 21, 8, 0),
            nextOccurrence(rule(daysMask = 0x1F), at(2026, 12, 18, 9, 0)),
        )
        assertEquals(
            at(2026, 12, 19, 8, 0),
            nextOccurrence(rule(daysMask = 0x60), at(2026, 12, 18, 9, 0)),
        )
    }

    @Test
    fun `place and disabled rules have no time occurrence`() {
        assertNull(nextOccurrence(rule(trigger = AutomationTrigger.PLACE), at(2026, 12, 16, 7, 0)))
        assertNull(nextOccurrence(rule(enabled = false), at(2026, 12, 16, 7, 0)))
    }

    @Test
    fun `distance is zero at the place and grows away`() {
        assertEquals(0.0, distanceMeters(-5.79, -35.21, -5.79, -35.21), 0.001)
        val oneDegree = distanceMeters(0.0, 0.0, 1.0, 0.0)
        assertTrue(oneDegree in 110_000.0..112_000.0)
    }

    @Test
    fun `arriving fires once, leaving needs clearly out`() {
        val arrive = rule(trigger = AutomationTrigger.PLACE)
        assertEquals(true to true, placeReading(arrive, null, 50.0))
        assertEquals(true to false, placeReading(arrive, true, 50.0))
        // On the edge, inside holds, so the reading does not flap.
        assertEquals(true to false, placeReading(arrive, true, 230.0))
        assertEquals(false to false, placeReading(arrive, true, 300.0))

        val leave = rule(trigger = AutomationTrigger.PLACE, moment = PlaceMoment.LEAVE)
        assertEquals(false to false, placeReading(leave, null, 5_000.0))
        assertEquals(true to false, placeReading(leave, false, 50.0))
        assertEquals(true to false, placeReading(leave, true, 230.0))
        assertEquals(false to true, placeReading(leave, true, 300.0))
        assertFalse(placeReading(leave, false, 300.0).second)
    }

    @Test
    fun `a game rule survives encoding with its apps and exit choice`() {
        val original = rule(trigger = AutomationTrigger.GAME).copy(
            profile = UseProfile.GAME,
            gamePackages = setOf("com.example.game", "org.retroarch"),
            gameCategory = true,
            gameExit = GameExitChoice.PREVIOUS,
        )
        assertEquals(original, decodeRule(encodeRule(original)))
        assertTrue(original.hasGameApps)
        assertFalse(rule(trigger = AutomationTrigger.GAME).hasGameApps)
    }

    @Test
    fun `a rule written before game fields decodes with defaults`() {
        val legacy = encodeRule(rule()).split("|").take(17).joinToString("|")
        val decoded = decodeRule(legacy)
        assertEquals(emptySet<String>(), decoded?.gamePackages)
        assertEquals(false, decoded?.gameCategory)
        assertEquals(GameExitChoice.MUSIC, decoded?.gameExit)
    }

    @Test
    fun `a game app is picked by hand or classed a game where allowed`() {
        val picked = rule(trigger = AutomationTrigger.GAME).copy(gamePackages = setOf("org.retroarch"))
        assertTrue(isGameApp(picked, "org.retroarch", androidClassesItGame = false))
        assertFalse(isGameApp(picked, "com.example.game", androidClassesItGame = true))
        val category = picked.copy(gameCategory = true)
        assertTrue(isGameApp(category, "com.example.game", androidClassesItGame = true))
        assertFalse(isGameApp(category, "com.example.chat", androidClassesItGame = false))
    }

    @Test
    fun `only time and place rules use the pending window`() {
        assertTrue(rule(trigger = AutomationTrigger.SCHEDULE).usesPendingWindow)
        assertTrue(rule(trigger = AutomationTrigger.PLACE).usesPendingWindow)
        assertFalse(rule(trigger = AutomationTrigger.GAME).usesPendingWindow)
        assertNull(nextOccurrence(rule(trigger = AutomationTrigger.GAME), at(2026, 12, 16, 7, 0)))
    }

    @Test
    fun `a pending entry for a game rule is purged, time and place stay`() {
        val game = rule(trigger = AutomationTrigger.GAME)
        val schedule = rule().copy(id = 8)
        val place = rule(trigger = AutomationTrigger.PLACE).copy(id = 9)
        val pending = listOf(
            PendingAutomation(game.id, 100),
            PendingAutomation(schedule.id, 200),
            PendingAutomation(place.id, 300),
            PendingAutomation(404, 400),
        )
        assertEquals(
            listOf(PendingAutomation(8, 200), PendingAutomation(9, 300)),
            pendingToKeep(listOf(game, schedule, place), pending),
        )
    }

    @Test
    fun `a rule survives encoding with separators in its name`() {
        val original = rule()
        assertEquals(original, decodeRule(encodeRule(original)))
        assertNull(decodeRule(""))
        assertNull(decodeRule("not a rule"))
    }

    @Test
    fun `a name with spaces accents and separators survives encoding`() {
        val names = listOf(
            "  Manhã | trabalho, ção; 100% + rua  ",
            "Jogo à noite & café = sim?",
            "Casa #1 / quarto \\ varanda: São Paulo",
            "Música\tcom\ttabs e quebra\nde linha",
            "Rua (transparência) [vento] {ônibus}",
        )
        for (name in names) {
            val original = rule().copy(name = name, placeName = "  Praça | Açaí  ")
            assertEquals(original, decodeRule(encodeRule(original)), name)
        }
    }

    @Test
    fun `saving trims the name and fills a blank one with the default`() {
        assertEquals("Manhã | trabalho", rule().copy(name = "  Manhã | trabalho  ").savedCopy("Padrão").name)
        assertEquals("Jogo ao abrir um jogo", rule().copy(name = "").savedCopy("Jogo ao abrir um jogo").name)
        assertEquals("Rua por horário", rule().copy(name = "   ").savedCopy("  Rua por horário  ").name)
        // Inner spaces stay, and the place name is trimmed with it.
        val saved = rule().copy(name = "  dois  espaços  ", placeName = "  Casa  ").savedCopy("Padrão")
        assertEquals("dois  espaços", saved.name)
        assertEquals("Casa", saved.placeName)
        // What was saved is what comes back, name included.
        assertEquals(saved, decodeRule(encodeRule(saved)))
    }
}
