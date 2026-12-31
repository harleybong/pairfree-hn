package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.Value
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The use profiles and the reapply of the approved preview (sections 1 and 2): the
 * defaults, the safe applying order, what a model without a setting skips, the restart
 * warning, the active mark, and a reapply that writes only what differs, once.
 */
class ProfilesTest {
    private class MemoryStore : TextStore {
        val texts = mutableMapOf<String, String>()
        override fun get(key: String): String? = texts[key]
        override fun put(key: String, value: String) {
            texts[key] = value
        }
    }

    private fun state(
        game: Boolean? = null,
        multipoint: Boolean? = null,
        ldac: Boolean? = null,
        anc: Int? = null,
    ): EarbudState {
        val values = mutableMapOf<Command, Value>()
        game?.let { values[Command.GAME_MODE] = Value.Switch(it) }
        multipoint?.let { values[Command.MULTIPOINT] = Value.Switch(it) }
        ldac?.let { values[Command.LDAC] = Value.Switch(it) }
        anc?.let { values[Command.ANC_MODE] = Value.Number(it) }
        return EarbudState(values)
    }

    private fun groups(vararg settings: Setting): List<SettingGroup> =
        listOf(SettingGroup("test", SettingTab.HOME, settings.toList()))

    private fun fields(plan: ProfilePlan): List<String> = plan.steps.map { it.field }

    @Test
    fun defaultsAreThePreviews() {
        assertEquals(
            ProfileSettings(gameMode = true, multipoint = true, ldac = false, ancMode = Profiles.ancValue("off")),
            Profiles.defaults(UseProfile.GAME),
        )
        assertEquals(
            ProfileSettings(gameMode = false, multipoint = false, ldac = true, ancMode = Profiles.ancValue("anc")),
            Profiles.defaults(UseProfile.MUSIC),
        )
        assertEquals(
            ProfileSettings(
                gameMode = false, multipoint = true, ldac = false,
                ancMode = Profiles.ancValue("transparency"), wind = true,
            ),
            Profiles.defaults(UseProfile.STREET),
        )
        // EQ is "keep" in all three, and the ANC numbers are the command table's.
        for (profile in UseProfile.entries) assertNull(Profiles.defaults(profile).eqPreset)
        assertEquals(0, Profiles.ancValue("off"))
        assertEquals(1, Profiles.ancValue("anc"))
        assertEquals(2, Profiles.ancValue("transparency"))
    }

    @Test
    fun profilesAreKeptPerDeviceAndResetReturnsToTheDefaults() {
        val store = MemoryStore()
        val a30 = ProfileStore(store, "AA:01")
        val edifier = ProfileStore(store, "BB:02")
        assertEquals(Profiles.defaults(UseProfile.GAME), a30.load(UseProfile.GAME))
        val edited = ProfileSettings(gameMode = true, eqPreset = 2, wind = false)
        a30.save(UseProfile.GAME, edited)
        assertEquals(edited, a30.load(UseProfile.GAME))
        assertEquals(Profiles.defaults(UseProfile.GAME), edifier.load(UseProfile.GAME))
        a30.reset(UseProfile.GAME)
        assertEquals(Profiles.defaults(UseProfile.GAME), a30.load(UseProfile.GAME))
        // A text that is not what it should be counts as never edited.
        store.put("use_profile_music_AA:01", "not a profile")
        assertEquals(Profiles.defaults(UseProfile.MUSIC), a30.load(UseProfile.MUSIC))
    }

    @Test
    fun gameProfileTurnsLdacOffBeforeMultipointAndGameOn() {
        val plan = planProfile(
            Profiles.defaults(UseProfile.GAME),
            state(game = false, multipoint = false, ldac = true, anc = Profiles.ancValue("anc")),
            emptyList(),
        )
        assertEquals(listOf("ldac", "ancMode", "multipoint", "gameMode"), fields(plan))
        assertTrue(plan.skippedFields.isEmpty())
        assertEquals(0, plan.unchanged)
    }

    @Test
    fun musicProfileTurnsMultipointAndGameOffBeforeLdacOn() {
        val plan = planProfile(
            Profiles.defaults(UseProfile.MUSIC),
            state(game = true, multipoint = true, ldac = false, anc = Profiles.ancValue("off")),
            emptyList(),
        )
        assertEquals(listOf("multipoint", "gameMode", "ancMode", "ldac"), fields(plan))
    }

    @Test
    fun streetProfileWritesWindThroughItsRow() {
        val plan = planProfile(
            Profiles.defaults(UseProfile.STREET),
            state(game = true, multipoint = false, ldac = true, anc = Profiles.ancValue("anc")),
            groups(Setting.Toggle("wind_detection", false)),
        )
        assertEquals(listOf("ldac", "gameMode", "ancMode", "wind", "multipoint"), fields(plan))
        assertEquals(
            SettingStep.ToggleStep("wind", "wind_detection", true),
            plan.steps.first { it.field == "wind" },
        )
    }

    @Test
    fun whatTheModelDoesNotHaveIsSkippedAndTheRestStillApplies() {
        // No LDAC command, no wind row and no EQ preset row on this model.
        val settings = Profiles.defaults(UseProfile.STREET).copy(eqPreset = 1)
        val plan = planProfile(
            settings,
            state(game = false, multipoint = false, anc = Profiles.ancValue("off")),
            emptyList(),
        )
        assertEquals(listOf("ldac", "eqPreset", "wind"), plan.skippedFields)
        assertEquals(listOf("ancMode", "multipoint"), fields(plan))
        assertEquals(1, plan.unchanged)
    }

    @Test
    fun aSettingAlreadyAsWantedIsNotWrittenAgain() {
        val plan = planProfile(
            Profiles.defaults(UseProfile.GAME),
            state(game = true, multipoint = true, ldac = false, anc = Profiles.ancValue("off")),
            emptyList(),
        )
        assertTrue(plan.steps.isEmpty())
        assertEquals(4, plan.unchanged)
    }

    @Test
    fun rowSwitchesAndTheEqPresetRowAreUsedWhereThereIsNoCommand() {
        val settings = ProfileSettings(gameMode = true, multipoint = true, eqPreset = 1)
        val plan = planProfile(
            settings,
            EarbudState(),
            groups(
                Setting.Toggle("game_mode", false),
                Setting.Toggle("dual_connection", false),
                Setting.Choice("edifier_eq_preset", "Flat", listOf("Flat", "Bass")),
            ),
        )
        assertEquals(listOf("eqPreset", "multipoint", "gameMode"), fields(plan))
        assertEquals(
            SettingStep.ChoiceStep("eqPreset", "edifier_eq_preset", "Bass"),
            plan.steps.first { it.field == "eqPreset" },
        )
        // A preset index the row does not offer is skipped, not written.
        val outside = planProfile(settings.copy(eqPreset = 5), EarbudState(), groups(
            Setting.Choice("eq_preset", "Flat", listOf("Flat", "Bass")),
        ))
        assertEquals(listOf("eqPreset", "multipoint", "gameMode"), outside.skippedFields)
    }

    @Test
    fun needsRestartOnlyWhenARestartingSwitchChanges() {
        val street = Profiles.defaults(UseProfile.STREET)
        // The preview's example: game and LDAC already off, multipoint already on, so
        // only ANC and wind change and there is no restart warning.
        val settled = state(game = false, multipoint = true, ldac = false, anc = Profiles.ancValue("anc"))
        assertFalse(Profiles.needsRestart(street, settled))
        assertTrue(Profiles.needsRestart(street, state(game = true, multipoint = true, ldac = false)))
        assertTrue(Profiles.needsRestart(Profiles.defaults(UseProfile.MUSIC), settled))
        // Before the first read the warning is the safe side; with the rows known, a
        // setting the model does not have never warns.
        assertTrue(Profiles.needsRestart(street, EarbudState()))
        assertFalse(Profiles.needsRestart(street, EarbudState(), emptyList()))
        assertTrue(
            Profiles.needsRestart(
                street, EarbudState(), groups(Setting.Toggle("dual_connection", false)),
            ),
        )
    }

    @Test
    fun theActiveProfileNeedsAnExactMatchAndAManualChangeTakesItAway() {
        val store = ProfileStore(MemoryStore(), "AA:01")
        val inGame = state(game = true, multipoint = true, ldac = false, anc = Profiles.ancValue("off"))
        assertEquals(UseProfile.GAME, Profiles.activeProfile(inGame, emptyList(), store))
        // ANC changed by hand afterwards: no profile matches exactly any more.
        val touched = state(game = true, multipoint = true, ldac = false, anc = Profiles.ancValue("anc"))
        assertNull(Profiles.activeProfile(touched, emptyList(), store))
        // Nothing read yet matches nothing.
        assertNull(Profiles.activeProfile(EarbudState(), emptyList(), store))
        // A setting the model does not have does not block the mark: no wind row here,
        // and Street still matches on the rest.
        val inStreet = state(
            game = false, multipoint = true, ldac = false, anc = Profiles.ancValue("transparency"),
        )
        assertEquals(UseProfile.STREET, Profiles.activeProfile(inStreet, emptyList(), store))
    }

    @Test
    fun captureRemembersAncEqAndTogglesButNeverGameOrLdac() {
        var desired = ReapplyDesired()
        desired = captureCommand(desired, Command.ANC_MODE, Profiles.ancValue("transparency"))
        desired = captureCommand(desired, Command.MULTIPOINT, 1)
        desired = captureCommand(desired, Command.GAME_MODE, 1)
        desired = captureCommand(desired, Command.LDAC, 1)
        desired = captureRow(
            desired, SettingChange.Toggle("wind_detection", true), emptyList(),
        )
        desired = captureRow(desired, SettingChange.Toggle("game_mode", true), emptyList())
        desired = captureRow(
            desired,
            SettingChange.Choice("eq_preset", "Bass"),
            groups(Setting.Choice("eq_preset", "Flat", listOf("Flat", "Bass"))),
        )
        assertEquals(Profiles.ancValue("transparency"), desired.ancMode)
        assertEquals(1, desired.eqPreset)
        assertEquals(mapOf(Command.MULTIPOINT to true), desired.commandToggles)
        assertEquals(mapOf("wind_detection" to true), desired.rowToggles)
    }

    @Test
    fun reapplyWritesOnlyWhatDiffersAndOnlyThePartsTurnedOn() {
        val desired = ReapplyDesired(
            ancMode = Profiles.ancValue("anc"),
            eqPreset = 1,
            commandToggles = mapOf(Command.MULTIPOINT to true, Command.GAME_MODE to true, Command.LDAC to true),
            rowToggles = mapOf("wind_detection" to true, "in_ear" to false),
        )
        val now = state(game = false, multipoint = false, ldac = false, anc = Profiles.ancValue("off"))
        val rows = groups(
            Setting.Toggle("wind_detection", true),
            Setting.Toggle("in_ear", false),
            Setting.Choice("eq_preset", "Flat", listOf("Flat", "Bass")),
        )
        val all = planReapply(ReapplySettings(enabled = true, ancEq = true, toggles = true), desired, now, rows)
        // ANC and EQ differ, wind and in-ear already match, game and LDAC stay out, and
        // multipoint goes last because its write may restart the earbuds.
        assertEquals(listOf("ancMode", "eqPreset", "toggle:MULTIPOINT"), all.map { it.field })
        // The parts turned off are not written, and off altogether writes nothing.
        val togglesOnly = planReapply(ReapplySettings(enabled = true, toggles = true), desired, now, rows)
        assertEquals(listOf("toggle:MULTIPOINT"), togglesOnly.map { it.field })
        assertTrue(planReapply(ReapplySettings(), desired, now, rows).isEmpty())
        // Everything already as wanted writes nothing.
        val settled = state(multipoint = true, anc = Profiles.ancValue("anc"))
        val settledRows = groups(
            Setting.Toggle("wind_detection", true),
            Setting.Toggle("in_ear", false),
            Setting.Choice("eq_preset", "Bass", listOf("Flat", "Bass")),
        )
        assertTrue(
            planReapply(ReapplySettings(enabled = true, ancEq = true, toggles = true), desired, settled, settledRows)
                .isEmpty(),
        )
    }

    @Test
    fun reapplySettingsAndDesiredAreKeptPerDevice() {
        val store = MemoryStore()
        val a30 = ReapplyStore(store, "AA:01")
        assertEquals(ReapplySettings(), a30.loadSettings())
        a30.saveSettings(ReapplySettings(enabled = true, ancEq = true, toggles = false))
        assertEquals(ReapplySettings(enabled = true, ancEq = true), a30.loadSettings())
        assertEquals(ReapplySettings(), ReapplyStore(store, "BB:02").loadSettings())
        val desired = ReapplyDesired(
            ancMode = Profiles.ancValue("anc"), eqPreset = 2,
            commandToggles = mapOf(Command.MULTIPOINT to false),
            rowToggles = mapOf("wind_detection" to true),
        )
        a30.saveDesired(desired)
        assertEquals(desired, a30.loadDesired())
        assertEquals(ReapplyDesired(), ReapplyStore(store, "BB:02").loadDesired())
    }

    @Test
    fun theReapplyGateClaimsOnlyItsBoundedRounds() {
        val gate = BoundedGate(2)
        assertEquals(2, gate.left)
        assertTrue(gate.claim())
        assertTrue(gate.claim())
        assertFalse(gate.claim(), "a flapping channel never loops the reapply")
        assertEquals(0, gate.left)
    }

    @Test
    fun aStepMatchesOnlyWhatTheEarbudsReport() {
        val game = SettingStep.CommandStep("gameMode", Command.GAME_MODE, 1)
        assertEquals(true, stepMatches(game, state(game = true), emptyList()))
        assertEquals(false, stepMatches(game, state(game = false), emptyList()), "the read-back reverted a refused write")
        assertNull(stepMatches(game, EarbudState(), emptyList()), "not reported yet confirms nothing")
        val anc = SettingStep.CommandStep("ancMode", Command.ANC_MODE, Profiles.ancValue("anc"))
        assertEquals(true, stepMatches(anc, state(anc = Profiles.ancValue("anc")), emptyList()))
        assertEquals(false, stepMatches(anc, state(anc = Profiles.ancValue("off")), emptyList()))
        val wind = SettingStep.ToggleStep("wind", "wind_detection", true)
        assertEquals(true, stepMatches(wind, EarbudState(), groups(Setting.Toggle("wind_detection", true))))
        assertEquals(false, stepMatches(wind, EarbudState(), groups(Setting.Toggle("wind_detection", false))))
        assertNull(stepMatches(wind, EarbudState(), emptyList()))
        val eq = SettingStep.ChoiceStep("eqPreset", "eq_preset", "Bass")
        assertEquals(
            true,
            stepMatches(eq, EarbudState(), groups(Setting.Choice("eq_preset", "Bass", listOf("Flat", "Bass")))),
        )
        assertNull(
            stepMatches(eq, EarbudState(), groups(Setting.Choice("eq_preset", null, listOf("Flat", "Bass")))),
            "a row with no reported value confirms nothing",
        )
    }

    @Test
    fun replanningAfterAReconnectDropsLandedAndExhaustedSteps() {
        // The fresh plan after the restart: multipoint was reverted by game mode and
        // comes back, ANC landed while the channel was down and is not in the fresh
        // plan at all, and a field whose retries are spent never returns.
        val fresh = planProfile(
            Profiles.defaults(UseProfile.GAME),
            state(game = true, multipoint = false, ldac = false, anc = Profiles.ancValue("off")),
            emptyList(),
        )
        assertEquals(listOf("multipoint"), fields(fresh))
        assertEquals(listOf("multipoint"), remainingSteps(fresh.steps, emptySet()).map { it.field })
        assertTrue(remainingSteps(fresh.steps, setOf("multipoint")).isEmpty())
    }

    @Test
    fun anEditedProfileIsKnownFromANeverEditedOne() {
        val store = ProfileStore(MemoryStore(), "AA:01")
        assertFalse(store.has(UseProfile.GAME))
        store.save(UseProfile.GAME, ProfileSettings(gameMode = true))
        assertTrue(store.has(UseProfile.GAME))
        assertFalse(store.has(UseProfile.MUSIC))
        store.reset(UseProfile.GAME)
        assertFalse(store.has(UseProfile.GAME))
    }

    @Test
    fun currentRowsSeedEditingAndEqStaysInRange() {
        val rows = groups(
            Setting.Choice("eq_preset", "b", listOf("a", "b", "c")),
            Setting.Toggle("wind_detection", true),
        )
        val now = Profiles.currentSettings(state(game = true, anc = 1), rows)
        assertEquals(true, now.gameMode)
        assertEquals(1, now.eqPreset)
        assertEquals(true, now.wind)
        assertNull(now.ldac)
        // An index past this model's row is brought into range; a setting
        // the model lacks becomes keep, not a value nothing can apply.
        val fitted = Profiles.forModel(
            ProfileSettings(gameMode = true, ldac = true, eqPreset = 9, wind = false),
            state(game = false), rows,
        )
        assertEquals(2, fitted.eqPreset)
        assertNull(fitted.ldac)
        assertEquals(false, fitted.wind)
    }
}
