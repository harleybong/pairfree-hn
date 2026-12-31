package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup

/**
 * Reapplying the user's own adjustments when the earbuds reconnect, as the approved
 * preview's section 2 has it. Off by default, kept per device, and read and written
 * through [EarbudsConnection.reapplySettings] and [EarbudsConnection.setReapply]. Game
 * mode and LDAC stay out, because those changes restart the earbuds; everything else the
 * user changes while [enabled] is remembered as the wanted value, and on the next
 * connection only what differs is written, once, after the first state read.
 */
data class ReapplySettings(
    val enabled: Boolean = false,
    /** Reapply the noise mode and the EQ preset. */
    val ancEq: Boolean = false,
    /** Reapply the earbuds' switches, wind detection among them. */
    val toggles: Boolean = false,
)

/** One reapply on one connection: the writes sent, and the ones the channel did not take. */
data class ReapplyResult(val applied: Int, val failed: Int = 0)

/** [ReapplySettings] and the wanted values of one device, under keys of its address. */
internal class ReapplyStore(private val store: TextStore, private val address: String) {
    fun loadSettings(): ReapplySettings {
        val parts = store.get(SETTINGS_KEY + address)?.split(',') ?: return ReapplySettings()
        fun flag(index: Int): Boolean = parts.getOrNull(index) == "1"
        return ReapplySettings(enabled = flag(0), ancEq = flag(1), toggles = flag(2))
    }

    fun saveSettings(settings: ReapplySettings) {
        fun flag(value: Boolean): String = if (value) "1" else "0"
        store.put(SETTINGS_KEY + address, "${flag(settings.enabled)},${flag(settings.ancEq)},${flag(settings.toggles)}")
    }

    fun loadDesired(): ReapplyDesired {
        val text = store.get(DESIRED_KEY + address)?.takeIf { it.isNotEmpty() } ?: return ReapplyDesired()
        var desired = ReapplyDesired()
        for (part in text.split(';')) {
            val at = part.indexOf('=')
            if (at <= 0) continue
            val name = part.substring(0, at)
            val value = part.substring(at + 1)
            desired = when {
                name == "anc" -> desired.copy(ancMode = value.toIntOrNull()?.takeIf { it in Command.ANC_MODE.labels })
                name == "eq" -> desired.copy(eqPreset = value.toIntOrNull()?.takeIf { it >= 0 })
                name.startsWith("cmd:") -> {
                    val command = Command.entries.firstOrNull { it.name == name.substring(4) }
                    if (command == null || command in NEVER_REAPPLY) desired
                    else desired.copy(commandToggles = desired.commandToggles + (command to (value == "1")))
                }
                name.startsWith("row:") && value == "1" || name.startsWith("row:") && value == "0" ->
                    desired.copy(rowToggles = desired.rowToggles + (name.substring(4) to (value == "1")))
                else -> desired
            }
        }
        return desired
    }

    fun saveDesired(desired: ReapplyDesired) {
        val parts = mutableListOf<String>()
        desired.ancMode?.let { parts += "anc=$it" }
        desired.eqPreset?.let { parts += "eq=$it" }
        for ((command, on) in desired.commandToggles.entries.sortedBy { it.key.name }) {
            if (command !in NEVER_REAPPLY) parts += "cmd:${command.name}=${if (on) 1 else 0}"
        }
        for ((key, on) in desired.rowToggles.entries.sortedBy { it.key }) {
            if (key !in NEVER_REAPPLY_KEYS) parts += "row:$key=${if (on) 1 else 0}"
        }
        store.put(DESIRED_KEY + address, parts.joinToString(";"))
    }

    private companion object {
        const val SETTINGS_KEY = "reapply_settings_"
        const val DESIRED_KEY = "reapply_desired_"
    }
}

/**
 * The values the user last chose on one device while reapplying was on: the noise mode, the
 * EQ preset index (as in [ProfileSettings.eqPreset]) and the switches, shared commands and
 * brand rows apart. Game mode and LDAC are never in here.
 */
internal data class ReapplyDesired(
    val ancMode: Int? = null,
    val eqPreset: Int? = null,
    val commandToggles: Map<Command, Boolean> = emptyMap(),
    val rowToggles: Map<String, Boolean> = emptyMap(),
)

/** The shared switches reapplying may remember and write again. Game mode and LDAC restart the earbuds and stay out. */
internal val REAPPLY_COMMANDS = setOf(
    Command.MULTIPOINT, Command.IN_EAR_DETECTION, Command.ANC_ENV_ADAPTIVE, Command.DYNAMIC_EQ,
    Command.DYNAMIC_BASS, Command.MOVIE_MODE, Command.SPATIAL_AUDIO, Command.DOLBY,
    Command.ADAPTIVE_VOLUME, Command.PERSONAL_VOLUME, Command.LIGHT_EFFECT, Command.PRIVACY_MODE,
    Command.FALL_DETECTION, Command.WATER_DRAIN,
)

private val NEVER_REAPPLY = setOf(Command.GAME_MODE, Command.LDAC)
private val NEVER_REAPPLY_KEYS = GAME_KEYS + LDAC_KEYS

/**
 * The wanted values after the user changed one shared setting, or [desired] itself when the
 * change is not one reapplying remembers: game mode, LDAC, and anything that is not the
 * noise mode or a remembered switch.
 */
internal fun captureCommand(desired: ReapplyDesired, command: Command, value: Int): ReapplyDesired = when {
    command == Command.ANC_MODE ->
        if (value in Command.ANC_MODE.labels) desired.copy(ancMode = value) else desired
    command in REAPPLY_COMMANDS ->
        desired.copy(commandToggles = desired.commandToggles + (command to (value == 1)))
    else -> desired
}

/**
 * The wanted values after the user changed one of the brand's rows, or [desired] itself when
 * the change is not remembered: only toggles (game mode and LDAC rows aside), the EQ preset
 * row and a noise mode row are. [groups] is what the rows are now, for the preset index.
 */
internal fun captureRow(desired: ReapplyDesired, change: SettingChange, groups: List<SettingGroup>): ReapplyDesired =
    when (change) {
        is SettingChange.Toggle ->
            if (change.key in NEVER_REAPPLY_KEYS) desired
            else desired.copy(rowToggles = desired.rowToggles + (change.key to change.on))
        is SettingChange.Choice -> {
            val eq = eqRow(groups)
            val anc = ancRow(groups)
            when {
                eq != null && change.key == eq.key ->
                    eq.options.indexOf(change.option).takeIf { it >= 0 }
                        ?.let { desired.copy(eqPreset = it) } ?: desired
                anc != null && change.key == anc.key ->
                    ANC_OPTION_VALUE[change.option]?.let { desired.copy(ancMode = Profiles.ancValue(it)) } ?: desired
                else -> desired
            }
        }
        else -> desired
    }

/** What a noise row's option means, as a [Command.ANC_MODE] label. */
private val ANC_OPTION_VALUE = mapOf(
    "off" to "off", "anc" to "anc", "cancelling" to "anc", "noise_cancelling" to "anc",
    "transparency" to "transparency", "ambient" to "transparency", "transparency_mode" to "transparency",
)

/**
 * The wanted values as the earbuds hold them now, merged over [desired]: turning reapplying
 * on while connected remembers the current adjustments, so the next connection reapplies
 * those and not something older.
 */
internal fun snapshotDesired(desired: ReapplyDesired, state: EarbudState, groups: List<SettingGroup>): ReapplyDesired {
    var next = desired
    ancNow(state, groups)?.let { next = next.copy(ancMode = it) }
    eqNow(groups)?.let { next = next.copy(eqPreset = it) }
    for (command in REAPPLY_COMMANDS) {
        if (command in state.values) state.switch(command)?.let {
            next = next.copy(commandToggles = next.commandToggles + (command to it))
        }
    }
    for (setting in groups.flatMap { it.settings }) {
        if (setting is Setting.Toggle && setting.key !in NEVER_REAPPLY_KEYS) {
            next = next.copy(rowToggles = next.rowToggles + (setting.key to setting.on))
        }
    }
    return next
}

/**
 * The writes one reapply sends: only what differs from what the earbuds report now, only
 * the parts [settings] turns on, and never game mode or LDAC, even if an old stored text
 * names them. A wanted setting the model does not report, neither as a command nor as a
 * row, is left alone. Multipoint goes last, as its write may restart the earbuds and the
 * writes after it would be lost in the restart.
 */
internal fun planReapply(
    settings: ReapplySettings,
    desired: ReapplyDesired,
    state: EarbudState,
    groups: List<SettingGroup>,
): List<SettingStep> {
    if (!settings.enabled) return emptyList()
    val steps = mutableListOf<SettingStep>()
    if (settings.ancEq) {
        desired.ancMode?.let { wanted ->
            val row = ancRow(groups)
            when {
                ancNow(state, groups) == wanted -> Unit
                Command.ANC_MODE in state.values -> steps += SettingStep.CommandStep("ancMode", Command.ANC_MODE, wanted)
                row != null && ancOption(row, wanted) != null ->
                    steps += SettingStep.ChoiceStep("ancMode", row.key, ancOption(row, wanted)!!)
                else -> Unit
            }
        }
        desired.eqPreset?.let { wanted ->
            val row = eqRow(groups)
            if (row != null && wanted in row.options.indices && eqNow(groups) != wanted) {
                steps += SettingStep.ChoiceStep("eqPreset", row.key, row.options[wanted])
            }
        }
    }
    if (settings.toggles) {
        for ((command, wanted) in desired.commandToggles.entries.sortedBy { it.key.name }) {
            if (command in NEVER_REAPPLY || command !in REAPPLY_COMMANDS) continue
            if (command in state.values && state.switch(command) != wanted) {
                steps += SettingStep.CommandStep("toggle:${command.name}", command, if (wanted) 1 else 0)
            }
        }
        for ((key, wanted) in desired.rowToggles.entries.sortedBy { it.key }) {
            if (key in NEVER_REAPPLY_KEYS) continue
            val row = toggleRow(groups, setOf(key)) ?: continue
            if (row.on != wanted) steps += SettingStep.ToggleStep("toggle:$key", key, wanted)
        }
    }
    return steps.sortedBy { step ->
        val multipoint = (step as? SettingStep.CommandStep)?.command == Command.MULTIPOINT ||
            (step as? SettingStep.ToggleStep)?.key?.let { it in MULTIPOINT_KEYS } == true
        if (multipoint) 1 else 0
    }
}

/**
 * The bounded-rounds guard of a reapply: at most [maxClaims] rounds run on one
 * connection. The first round runs after the first settled read; a later round is
 * claimed only where the channel dropped and came back with a fresh settled read and
 * steps were still owed, so a restart the reapply itself caused gets its restoration
 * finished, while a refused write or a flapping channel never loops forever.
 */
internal class BoundedGate(private val maxClaims: Int) {
    private var claims = 0

    fun claim(): Boolean {
        if (claims >= maxClaims) return false
        claims++
        return true
    }

    /** How many rounds are still allowed. */
    val left: Int get() = (maxClaims - claims).coerceAtLeast(0)
}
