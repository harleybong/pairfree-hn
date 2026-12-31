package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup

/**
 * The three use profiles of the approved preview (sections 1 and 2 of
 * previas-configuracoes-extras.md): one tap applies several settings at once. The screens
 * name them Jogo, Musica and Rua; the values each one holds are per device
 * ([ProfileStore]), and applying one is [EarbudsConnection.applyProfile]. This file is the
 * shared core only: no screen, tray or automation code lives here.
 */
enum class UseProfile { GAME, MUSIC, STREET }

/**
 * What a [UseProfile] asks for. Null is "keep": the setting is not written at all.
 * [ancMode] is a [Command.ANC_MODE] value (the numbers of data/soundpeats/commands.json:
 * off, anc and transparency, as the screens' NoiseMode reads them through the command's
 * labels). [eqPreset] is the index of the preset in the model's EQ preset row options
 * (the `eq_preset` choice row, or a brand's own `*_eq_preset` row), because presets have
 * no shared command and each model offers its own list; the edit screen offers that same
 * row's options, so the index means the same thing on both sides. [wind] is the
 * `wind_detection` row where the model has one.
 */
data class ProfileSettings(
    val gameMode: Boolean? = null,
    val multipoint: Boolean? = null,
    val ldac: Boolean? = null,
    val ancMode: Int? = null,
    val eqPreset: Int? = null,
    val wind: Boolean? = null,
) {
    /** How many settings this profile actually asks to change. */
    val asked: Int get() = listOf(gameMode, multipoint, ldac, ancMode, eqPreset, wind).count { it != null }
}

/**
 * One profile application, as the screens report it. [applied] counts the writes sent to
 * the earbuds, [skipped] the asked settings this model does not have (named in
 * [skippedFields], by [ProfileSettings] field name), [unchanged] the asked settings that
 * already held the wanted value and were not written again, and [failed] the writes that
 * could not go out because the channel did not come back. The result
 * [EarbudsConnection.applyProfile] returns at once is the plan (applied is the writes it
 * is about to send); the one its callback receives is what actually went out.
 */
data class ProfileResult(
    val profile: UseProfile,
    val applied: Int,
    val skipped: Int,
    val unchanged: Int = 0,
    val failed: Int = 0,
    val skippedFields: List<String> = emptyList(),
)

/**
 * The profiles of one device, in the app's settings under keys of the device's address
 * (the way [io.github.omegadestroyer.pairfree.brands.EdifierDesiredSettings] keeps its
 * texts). Editing one device's profile never touches another's. A text that is absent,
 * empty or not what it should be counts as never edited, so [load] gives the preview's
 * defaults; [reset] writes the empty text, which is the same thing, as [TextStore] has
 * no removal.
 */
class ProfileStore(private val store: TextStore, private val address: String) {
    fun load(profile: UseProfile): ProfileSettings {
        val text = store.get(key(profile))?.takeIf { it.isNotEmpty() } ?: return Profiles.defaults(profile)
        val fields = text.split(';').mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0) null else part.substring(0, at) to part.substring(at + 1)
        }.toMap()
        if (fields.isEmpty()) return Profiles.defaults(profile)
        fun bool(name: String): Boolean? = when (fields[name]) { "1" -> true; "0" -> false; else -> null }
        fun number(name: String): Int? = fields[name]?.toIntOrNull()
        return ProfileSettings(
            gameMode = bool("game"),
            multipoint = bool("multipoint"),
            ldac = bool("ldac"),
            ancMode = number("anc")?.takeIf { it in Command.ANC_MODE.labels },
            eqPreset = number("eq")?.takeIf { it in 0..MAX_EQ_PRESET },
            wind = bool("wind"),
        )
    }

    fun save(profile: UseProfile, settings: ProfileSettings) {
        fun bool(value: Boolean?): String = when (value) { true -> "1"; false -> "0"; null -> "-" }
        fun number(value: Int?): String = value?.toString() ?: "-"
        store.put(
            key(profile),
            "game=${bool(settings.gameMode)};multipoint=${bool(settings.multipoint)};ldac=${bool(settings.ldac)}" +
                ";anc=${number(settings.ancMode)};eq=${number(settings.eqPreset)};wind=${bool(settings.wind)}",
        )
    }

    fun reset(profile: UseProfile) {
        store.put(key(profile), "")
    }

    /** True where [profile] was edited and kept for this device, as [load] reads it; reset counts as never edited. */
    fun has(profile: UseProfile): Boolean {
        val text = store.get(key(profile))?.takeIf { it.isNotEmpty() } ?: return false
        return text.split(';').any { it.indexOf('=') > 0 }
    }

    private fun key(profile: UseProfile): String = "use_profile_" + profile.name.lowercase() + "_" + address

    private companion object {
        /** No model's preset row comes near this; a larger stored index is a corrupt text, not a preset. */
        const val MAX_EQ_PRESET = 256
    }
}

/** The profiles' shared rules: the preview's defaults, the restart warning and the active mark. */
object Profiles {
    /** The ANC values by name, read from the command table once instead of on every profile plan. */
    private val ancValues: Map<String, Int> by lazy {
        Command.ANC_MODE.labels.entries.associate { (value, name) -> name to value }
    }

    /** A [Command.ANC_MODE] value by its name in the command table: "off", "anc" or "transparency". */
    fun ancValue(name: String): Int = ancValues.getValue(name)

    /**
     * The preview's defaults. EQ is "keep" in all three, and wind is "keep" outside Rua.
     * Music turns multipoint off because LDAC and multipoint do not stay on together on
     * the A30; the applying order turns it off before LDAC goes on.
     */
    fun defaults(profile: UseProfile): ProfileSettings = when (profile) {
        UseProfile.GAME -> ProfileSettings(gameMode = true, multipoint = true, ldac = false, ancMode = ancValue("off"))
        UseProfile.MUSIC -> ProfileSettings(gameMode = false, multipoint = false, ldac = true, ancMode = ancValue("anc"))
        UseProfile.STREET -> ProfileSettings(
            gameMode = false, multipoint = true, ldac = false, ancMode = ancValue("transparency"), wind = true,
        )
    }

    /**
     * True when applying [settings] would change game mode, multipoint or LDAC from what
     * [state] reports, the three changes that restart the earbuds on the models that
     * restart for them, so the screens warn before any write. A switch the state does not
     * report yet counts as a change: before the first read the warning is the safe side.
     * The overload with the setting rows is exact instead: a setting the model does not
     * have at all, neither as a command nor as a row, never warns.
     */
    fun needsRestart(settings: ProfileSettings, state: EarbudState): Boolean =
        listOf(
            settings.gameMode to state.switch(Command.GAME_MODE),
            settings.multipoint to state.switch(Command.MULTIPOINT),
            settings.ldac to state.switch(Command.LDAC),
        ).any { (wanted, current) -> wanted != null && wanted != current }

    /** [needsRestart] with the rows known: unsupported settings do not warn, row switches count. */
    fun needsRestart(settings: ProfileSettings, state: EarbudState, groups: List<SettingGroup>): Boolean =
        listOf(
            Triple(settings.gameMode, Command.GAME_MODE, GAME_KEYS),
            Triple(settings.multipoint, Command.MULTIPOINT, MULTIPOINT_KEYS),
            Triple(settings.ldac, Command.LDAC, LDAC_KEYS),
        ).any { (wanted, command, keys) ->
            wanted != null && switchNow(state, groups, command, keys)?.let { it != wanted } == true
        }

    /**
     * The profile the earbuds are in right now, for the active mark, or null when none
     * matches exactly. Every asked setting the model has must already hold the wanted
     * value, so changing one by hand afterwards takes the mark away; a setting the model
     * does not have cannot disagree and does not block the mark. At least one asked
     * setting must be readable, or an unread state would match the first profile. When
     * two edited profiles match at once, the first in [UseProfile] order wins.
     */
    fun activeProfile(state: EarbudState, groups: List<SettingGroup>, store: ProfileStore): UseProfile? =
        UseProfile.entries.firstOrNull { profile -> matches(store.load(profile), state, groups) }

    /**
     * The settings the earbuds hold right now, read from the current state and
     * rows: what an edit screen seeds from where a profile was never edited,
     * so the rows it offers are the model's own and the values are the ones
     * in force, not defaults for another model. Null where the model does
     * not report that setting at all.
     */
    fun currentSettings(state: EarbudState, groups: List<SettingGroup>): ProfileSettings = ProfileSettings(
        gameMode = switchNow(state, groups, Command.GAME_MODE, GAME_KEYS),
        multipoint = switchNow(state, groups, Command.MULTIPOINT, MULTIPOINT_KEYS),
        ldac = switchNow(state, groups, Command.LDAC, LDAC_KEYS),
        ancMode = ancNow(state, groups),
        eqPreset = eqNow(groups),
        wind = toggleRow(groups, WIND_KEYS)?.on,
    )

    /**
     * [settings] as this model can take it, for the edit screen and for
     * applying: an EQ preset index outside the current row's options is
     * brought into range (the row may have shrunk since the profile was
     * edited on another model), and a setting the model has no row or
     * command for becomes "keep" instead of a value nothing can apply.
     * Where the rows are not known yet (empty), [settings] stands as it is.
     */
    fun forModel(settings: ProfileSettings, state: EarbudState, groups: List<SettingGroup>): ProfileSettings {
        if (groups.isEmpty() && state.values.isEmpty()) return settings
        val eq = eqRow(groups)
        return settings.copy(
            gameMode = settings.gameMode.takeIf { switchNow(state, groups, Command.GAME_MODE, GAME_KEYS) != null },
            multipoint = settings.multipoint.takeIf { switchNow(state, groups, Command.MULTIPOINT, MULTIPOINT_KEYS) != null },
            ldac = settings.ldac.takeIf { switchNow(state, groups, Command.LDAC, LDAC_KEYS) != null },
            ancMode = settings.ancMode?.takeIf { wanted ->
                Command.ANC_MODE in state.values ||
                    (ancRow(groups)?.let { row -> ancOption(row, wanted) } != null)
            },
            eqPreset = when {
                settings.eqPreset == null -> null
                eq == null || eq.options.isEmpty() -> null
                else -> settings.eqPreset.coerceIn(eq.options.indices)
            },
            wind = settings.wind.takeIf { toggleRow(groups, WIND_KEYS) != null },
        )
    }

    private fun matches(settings: ProfileSettings, state: EarbudState, groups: List<SettingGroup>): Boolean {
        var readable = 0
        fun <T> check(wanted: T?, current: T?): Boolean {
            if (wanted == null) return true
            if (current == null) return true
            readable++
            return current == wanted
        }
        // ANC and EQ count as readable when the model has them at all: holding a mode or a
        // preset outside the wanted one is a disagreement, not an unread setting.
        val ancReadable = if (settings.ancMode != null && (Command.ANC_MODE in state.values || ancRow(groups) != null)) {
            readable++
            ancNow(state, groups) == settings.ancMode
        } else true
        val eqReadable = if (settings.eqPreset != null && eqRow(groups) != null) {
            readable++
            eqNow(groups) == settings.eqPreset
        } else true
        val ok = check(settings.gameMode, switchNow(state, groups, Command.GAME_MODE, GAME_KEYS)) &&
            check(settings.multipoint, switchNow(state, groups, Command.MULTIPOINT, MULTIPOINT_KEYS)) &&
            check(settings.ldac, switchNow(state, groups, Command.LDAC, LDAC_KEYS)) &&
            ancReadable && eqReadable &&
            check(settings.wind, toggleRow(groups, WIND_KEYS)?.on)
        return ok && readable > 0
    }
}

/** One write a profile or a reapply sends: a shared command, or one of the brand's rows. [field] names what it is for. */
internal sealed interface SettingStep {
    val field: String

    /** True for the game mode, multipoint and LDAC writes, after which the earbuds may restart. */
    // this.field, not field: inside a getter, bare field is the backing field identifier.
    // A reapply names its toggles "toggle:<command or row key>", which restart alike.
    val mayRestart: Boolean
        get() = this.field in RESTART_FIELDS ||
            this.field.substringAfter(':').lowercase() in RESTART_TOGGLE_NAMES

    data class CommandStep(override val field: String, val command: Command, val value: Int) : SettingStep
    data class ToggleStep(override val field: String, val key: String, val on: Boolean) : SettingStep
    data class ChoiceStep(override val field: String, val key: String, val option: String) : SettingStep
}

private val RESTART_FIELDS = setOf("gameMode", "multipoint", "ldac")
private val RESTART_TOGGLE_NAMES = setOf(
    "game_mode", "samsung_game_mode", "low_latency", "sh_low_latency",
    "multipoint", "dual_connection", "two_devices", "ldac", "ef_ldac",
)

/** What applying [ProfileSettings] comes to on one model: the writes in order, what was skipped and what already matched. */
internal data class ProfilePlan(
    val steps: List<SettingStep>,
    val skippedFields: List<String>,
    val unchanged: Int,
)

/**
 * The writes for [settings] on the earbuds [state] and [groups] describe, in a safe order,
 * skipping what the model does not have: a setting is had when its command is in
 * [EarbudState.values] or its row is among the groups, and skipped when neither is there.
 * A setting that already holds the wanted value is not written again, so applying a
 * profile the earbuds are already in restarts nothing.
 *
 * The order keeps the known conflicts apart: LDAC off goes before multipoint or game mode
 * on, multipoint and game mode off go before LDAC on, and ANC, EQ and wind go before the
 * switches that restart the earbuds, so their writes are not lost in a restart. Multipoint
 * on goes before game mode on, so on the QCY models whose game mode drops multipoint for
 * the write, the normal game mode write is the one that brings multipoint back after the
 * restart, as it already does for a manual change. LDAC on goes last: in a hand-edited
 * profile that asks for LDAC together with multipoint or game mode, which the earbuds do
 * not hold together, LDAC is the one that wins.
 */
internal fun planProfile(settings: ProfileSettings, state: EarbudState, groups: List<SettingGroup>): ProfilePlan {
    val steps = mutableListOf<SettingStep>()
    val skipped = mutableListOf<String>()
    var unchanged = 0

    fun switch(field: String, wanted: Boolean?, command: Command, keys: Set<String>) {
        if (wanted == null) return
        val current = switchNow(state, groups, command, keys)
        when {
            current == null -> skipped += field
            current == wanted -> unchanged++
            command in state.values -> steps += SettingStep.CommandStep(field, command, if (wanted) 1 else 0)
            else -> steps += SettingStep.ToggleStep(field, toggleRow(groups, keys)!!.key, wanted)
        }
    }

    // LDAC off first, then the other two off: nothing that conflicts with a later "on" is still on.
    if (settings.ldac == false) switch("ldac", false, Command.LDAC, LDAC_KEYS)
    if (settings.multipoint == false) switch("multipoint", false, Command.MULTIPOINT, MULTIPOINT_KEYS)
    if (settings.gameMode == false) switch("gameMode", false, Command.GAME_MODE, GAME_KEYS)

    settings.ancMode?.let { wanted ->
        val current = ancNow(state, groups)
        val row = ancRow(groups)
        when {
            current == wanted -> unchanged++
            Command.ANC_MODE in state.values -> steps += SettingStep.CommandStep("ancMode", Command.ANC_MODE, wanted)
            row != null && ancOption(row, wanted) != null ->
                steps += SettingStep.ChoiceStep("ancMode", row.key, ancOption(row, wanted)!!)
            else -> skipped += "ancMode"
        }
    }
    settings.eqPreset?.let { wanted ->
        val row = eqRow(groups)
        when {
            row == null || wanted !in row.options.indices -> skipped += "eqPreset"
            eqNow(groups) == wanted -> unchanged++
            else -> steps += SettingStep.ChoiceStep("eqPreset", row.key, row.options[wanted])
        }
    }
    settings.wind?.let { wanted ->
        val row = toggleRow(groups, WIND_KEYS)
        when {
            row == null -> skipped += "wind"
            row.on == wanted -> unchanged++
            else -> steps += SettingStep.ToggleStep("wind", row.key, wanted)
        }
    }

    if (settings.multipoint == true) switch("multipoint", true, Command.MULTIPOINT, MULTIPOINT_KEYS)
    if (settings.gameMode == true) switch("gameMode", true, Command.GAME_MODE, GAME_KEYS)
    if (settings.ldac == true) switch("ldac", true, Command.LDAC, LDAC_KEYS)

    return ProfilePlan(steps, skipped, unchanged)
}

/** The row keys brands give the profile switches when they are rows instead of shared commands. */
internal val GAME_KEYS = setOf("game_mode", "samsung_game_mode", "low_latency", "sh_low_latency")
internal val MULTIPOINT_KEYS = setOf("multipoint", "dual_connection", "two_devices")
internal val LDAC_KEYS = setOf("ldac", "ef_ldac")
internal val WIND_KEYS = setOf("wind_detection")

internal fun toggleRow(groups: List<SettingGroup>, keys: Set<String>): Setting.Toggle? =
    groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Toggle>().firstOrNull { it.key in keys }

internal fun choiceRow(groups: List<SettingGroup>, keys: Set<String>): Setting.Choice? =
    groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Choice>().firstOrNull { it.key in keys }

/** The EQ preset row: the shared key, or a brand's own (`edifier_eq_preset`, `op_eq_preset`). */
internal fun eqRow(groups: List<SettingGroup>): Setting.Choice? =
    groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Choice>()
        .firstOrNull { it.key == "eq_preset" || it.key.endsWith("_eq_preset") }

/** The noise mode row of a brand that has no shared ANC command, where there is one. */
internal fun ancRow(groups: List<SettingGroup>): Setting.Choice? =
    choiceRow(groups, setOf("anc", "anc_mode", "noise", "noise_mode"))

/** A switch as the earbuds report it now: the shared command where they answered it, else its row, else null. */
internal fun switchNow(state: EarbudState, groups: List<SettingGroup>, command: Command, keys: Set<String>): Boolean? =
    if (command in state.values) state.switch(command) else toggleRow(groups, keys)?.on

/** The noise mode as a [Command.ANC_MODE] value now, from the command or from a noise row's option. */
internal fun ancNow(state: EarbudState, groups: List<SettingGroup>): Int? {
    if (Command.ANC_MODE in state.values) return state.number(Command.ANC_MODE)
    val row = ancRow(groups) ?: return null
    val option = row.value ?: return null
    return ANC_OPTION_NAMES.entries.firstOrNull { option in it.value }?.key?.let { Profiles.ancValue(it) }
}

/** The option of a noise [row] that means the [Command.ANC_MODE] value [wanted], or null when the row has none. */
internal fun ancOption(row: Setting.Choice, wanted: Int): String? {
    val name = Command.ANC_MODE.labels[wanted] ?: return null
    val names = ANC_OPTION_NAMES[name] ?: setOf(name)
    return row.options.firstOrNull { it in names }
}

/** What brands call the three noise modes in their rows; transparency is ambient in some of them. */
private val ANC_OPTION_NAMES = mapOf(
    "off" to setOf("off"),
    "anc" to setOf("anc", "cancelling", "noise_cancelling"),
    "transparency" to setOf("transparency", "ambient", "transparency_mode"),
)

/** The EQ preset index now, or null when there is no preset row or the earbuds hold something outside its options. */
internal fun eqNow(groups: List<SettingGroup>): Int? {
    val row = eqRow(groups) ?: return null
    val value = row.value ?: return null
    return row.options.indexOf(value).takeIf { it >= 0 }
}

/**
 * Whether [step]'s wanted value is what [state] and [groups] report now: true where it
 * matches, false where the earbuds report something else (a refused write, once the
 * read-back replaced the optimistic value), and null where that setting is not reported
 * at all, so nothing can confirm it yet. This is the real-confirmation check a profile
 * or reapply step waits on after its write and read-back window; the optimistic value a
 * driver shows at once is not by itself a confirmation, which is why the caller also
 * waits the window out (or for a fresh settled read after a reconnection) before it
 * trusts a true here.
 */
internal fun stepMatches(step: SettingStep, state: EarbudState, groups: List<SettingGroup>): Boolean? = when (step) {
    is SettingStep.CommandStep -> when (val value = state.values[step.command]) {
        is io.github.omegadestroyer.pairfree.protocol.Value.Switch -> value.on == (step.value == 1)
        is io.github.omegadestroyer.pairfree.protocol.Value.Number -> value.value == step.value
        else -> null
    }
    is SettingStep.ToggleStep -> toggleRow(groups, setOf(step.key))?.let { it.on == step.on }
    is SettingStep.ChoiceStep -> choiceRow(groups, setOf(step.key))?.let { row ->
        row.value?.let { it == step.option }
    }
}

/**
 * The [steps] of a fresh plan the earbuds do not hold yet, replanned against a fresh
 * read after a reconnection: a step the restart reverted comes back, a step that landed
 * while the channel was down drops out (the fresh plan never held it), and a field in
 * [exhausted] (its bounded retries already spent) never comes back, so replanning
 * cannot loop. Order is the fresh plan's own safe order.
 */
internal fun remainingSteps(steps: List<SettingStep>, exhausted: Set<String>): List<SettingStep> =
    steps.filter { it.field !in exhausted }
