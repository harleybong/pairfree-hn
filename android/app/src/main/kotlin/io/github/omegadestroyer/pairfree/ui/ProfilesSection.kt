package io.github.omegadestroyer.pairfree.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.omegadestroyer.pairfree.R
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.ProfileSettings
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.ReapplySettings
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.ui.theme.Look

/**
 * The use profiles and the reapply choice on the Home tab (the approved preview, sections 1 and 2):
 * three cards under the battery, the edit screen behind the pencil, and the "When reconnecting"
 * section under them. The values and the applying are the core's ([Profiles],
 * [EarbudsConnection.applyProfile]); this file only draws them and asks before a restart.
 * [groups] is the connection's own setting rows, the same ones the core plans a profile from, so a
 * setting the edit screen offers is one applying can write.
 */

@StringRes
internal fun profileName(profile: UseProfile): Int = when (profile) {
    UseProfile.GAME -> R.string.profile_game
    UseProfile.MUSIC -> R.string.profile_music
    UseProfile.STREET -> R.string.profile_street
}

@StringRes
private fun profileNote(profile: UseProfile): Int = when (profile) {
    UseProfile.GAME -> R.string.profile_game_note
    UseProfile.MUSIC -> R.string.profile_music_note
    UseProfile.STREET -> R.string.profile_street_note
}

// The row keys the brands give the profile switches, as the core's plan knows them
// (bluetooth/Profiles.kt). They are repeated here because the core keeps its sets internal.
private val GAME_ROW_KEYS = setOf("game_mode", "samsung_game_mode", "low_latency", "sh_low_latency")
private val MULTIPOINT_ROW_KEYS = setOf("multipoint", "dual_connection", "two_devices")
private val LDAC_ROW_KEYS = setOf("ldac", "ef_ldac")
private val WIND_ROW_KEYS = setOf("wind_detection")
private val ANC_ROW_KEYS = setOf("anc", "anc_mode", "noise", "noise_mode")

private fun toggleRow(groups: List<SettingGroup>, keys: Set<String>): Setting.Toggle? =
    groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Toggle>().firstOrNull { it.key in keys }

/** True where the model has the switch, as a shared command it answered or as one of the brand's rows. */
private fun hasSwitch(state: EarbudState, groups: List<SettingGroup>, command: Command, keys: Set<String>): Boolean =
    state.supports(command) || toggleRow(groups, keys) != null

private fun hasAnc(state: EarbudState, groups: List<SettingGroup>): Boolean =
    state.supports(Command.ANC_MODE) ||
        groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Choice>().any { it.key in ANC_ROW_KEYS }

/** The EQ preset row, the shared key or a brand's own, as the core's plan finds it. */
private fun eqPresetRow(groups: List<SettingGroup>): Setting.Choice? =
    groups.asSequence().flatMap { it.settings }.filterIsInstance<Setting.Choice>()
        .firstOrNull { it.key == "eq_preset" || it.key.endsWith("_eq_preset") }

/**
 * The three profile cards. [live] is false while the channel is being reopened: the cards do not
 * take taps then, and a profile that is applying through the restart says so. Short outcomes go to
 * [onNotice], which the Home tab shows at its foot.
 */
@Composable
internal fun ProfilesSection(
    device: Paired,
    state: EarbudState,
    groups: List<SettingGroup>,
    connection: EarbudsConnection,
    live: Boolean,
    applying: UseProfile?,
    onApplyingChange: (UseProfile?) -> Unit,
    onEdit: () -> Unit,
    onNotice: (String) -> Unit,
    compact: Boolean = false,
) {
    val resources = LocalResources.current
    val store = remember(device.address) { connection.profileStore(device.address) }
    var confirming by remember(device.address) { mutableStateOf<UseProfile?>(null) }
    val active = store?.let { Profiles.activeProfile(state, groups, it) }

    fun start(profile: UseProfile) {
        onApplyingChange(profile)
        connection.applyProfile(profile) { result ->
            onApplyingChange(null)
            val name = resources.getString(profileName(profile))
            onNotice(
                when {
                    result.failed > 0 -> resources.getString(R.string.profile_failed)
                    result.skipped > 0 -> resources.getQuantityString(
                        R.plurals.profile_applied_skipped, result.skipped, name, result.skipped,
                    )
                    else -> resources.getString(R.string.profile_applied, name)
                },
            )
        }
    }

    confirming?.let { profile ->
        ConfirmDialog(
            title = stringResource(R.string.profile_restart_title, stringResource(profileName(profile))),
            body = stringResource(R.string.profile_restart_body),
            confirm = stringResource(R.string.profile_apply_button),
            onConfirm = { start(profile) },
            onDismiss = { confirming = null },
        )
    }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(stringResource(R.string.profiles_title))
                if (!compact) Text(stringResource(R.string.profiles_note), style = Look.type.small, color = Look.colors.secondaryText)
            }
            PencilButton(live, onEdit)
        }
        if (compact) {
            Segmented(
                UseProfile.entries,
                active,
                { stringResource(profileName(it)) },
                { profile ->
                    if (live && applying == null) {
                        val settings = store?.load(profile) ?: Profiles.defaults(profile)
                        if (Profiles.needsRestart(settings, state, groups)) confirming = profile else start(profile)
                    }
                },
            )
            if (applying != null) {
                Text(stringResource(R.string.profile_applying), style = Look.type.small, color = Look.colors.accent)
            }
            return@Panel
        }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (profile in UseProfile.entries) {
                ProfileCard(
                    profile = profile,
                    active = profile == active,
                    applying = profile == applying,
                    enabled = live && applying == null,
                    modifier = Modifier.weight(1f),
                ) {
                    val settings = store?.load(profile) ?: Profiles.defaults(profile)
                    if (Profiles.needsRestart(settings, state, groups)) confirming = profile else start(profile)
                }
            }
        }
        if (applying != null && !live) {
            Text(stringResource(R.string.profile_restarting), style = Look.type.small, color = Look.colors.accent)
        }
    }
}

/** One profile: its mark, its name and its short line. The active one is outlined, filled and checked. */
@Composable
private fun ProfileCard(
    profile: UseProfile,
    active: Boolean,
    applying: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = Look.colors
    val shape = Look.shape.control
    Column(
        modifier
            .fillMaxHeight()
            .graphicsLayer(alpha = if (enabled || applying) 1f else 0.55f)
            .surface(
                shape,
                if (active) c.highlight else c.raised,
                if (active) c.accent else c.outline,
                width = if (active) 1.5.dp else Look.shape.hairline,
            )
            .selectable(selected = active, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (applying) Spinner() else ProfileMark(profile, if (active) c.accent else c.label)
            Box(Modifier.weight(1f))
            if (active) CheckMark(c.accent)
        }
        Text(
            stringResource(profileName(profile)),
            style = Look.type.body.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
        )
        Text(
            stringResource(if (applying) R.string.profile_applying else profileNote(profile)),
            style = Look.type.small,
            color = if (applying) c.accent else c.secondaryText,
        )
    }
}

/** The pencil beside the section title, named for screen readers as the preview has it. */
@Composable
private fun PencilButton(enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) Look.colors.accent else Look.colors.label
    val description = stringResource(R.string.profiles_edit)
    Box(
        Modifier
            .size(Look.shape.touch)
            .surface(Look.shape.control, Color.Transparent, Look.colors.outline)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val w = 1.8.dp.toPx()
            // The pencil's body, its tip at the lower left and a line under it.
            drawLine(color, Offset(size.width * 0.72f, size.height * 0.08f), Offset(size.width * 0.92f, size.height * 0.28f), w, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.82f, size.height * 0.18f), Offset(size.width * 0.22f, size.height * 0.78f), w, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.22f, size.height * 0.78f), Offset(size.width * 0.12f, size.height * 0.92f), w, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.12f, size.height * 0.92f), Offset(size.width * 0.36f, size.height * 0.86f), w, StrokeCap.Round)
            drawLine(color, Offset(size.width * 0.08f, size.height * 0.98f), Offset(size.width * 0.92f, size.height * 0.98f), w, StrokeCap.Round)
        }
    }
}

/** A profile's mark: a gamepad, a note, or wind. Drawn, as the app draws its other marks. */
@Composable
private fun ProfileMark(profile: UseProfile, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = 1.8.dp.toPx()
        val stroke = Stroke(width = w, cap = StrokeCap.Round)
        when (profile) {
            UseProfile.GAME -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(size.width * 0.06f, size.height * 0.28f),
                    size = Size(size.width * 0.88f, size.height * 0.44f),
                    cornerRadius = CornerRadius(size.height * 0.22f),
                    style = stroke,
                )
                drawLine(color, Offset(size.width * 0.30f, size.height * 0.42f), Offset(size.width * 0.30f, size.height * 0.58f), w, StrokeCap.Round)
                drawLine(color, Offset(size.width * 0.22f, size.height * 0.50f), Offset(size.width * 0.38f, size.height * 0.50f), w, StrokeCap.Round)
                drawCircle(color, w * 0.9f, Offset(size.width * 0.66f, size.height * 0.44f))
                drawCircle(color, w * 0.9f, Offset(size.width * 0.78f, size.height * 0.56f))
            }
            UseProfile.MUSIC -> {
                drawLine(color, Offset(size.width * 0.42f, size.height * 0.78f), Offset(size.width * 0.42f, size.height * 0.20f), w, StrokeCap.Round)
                drawLine(color, Offset(size.width * 0.80f, size.height * 0.68f), Offset(size.width * 0.80f, size.height * 0.12f), w, StrokeCap.Round)
                drawLine(color, Offset(size.width * 0.42f, size.height * 0.20f), Offset(size.width * 0.80f, size.height * 0.12f), w, StrokeCap.Round)
                drawCircle(color, size.width * 0.13f, Offset(size.width * 0.30f, size.height * 0.80f))
                drawCircle(color, size.width * 0.13f, Offset(size.width * 0.68f, size.height * 0.70f))
            }
            UseProfile.STREET -> {
                drawLine(color, Offset(size.width * 0.08f, size.height * 0.34f), Offset(size.width * 0.66f, size.height * 0.34f), w, StrokeCap.Round)
                drawArc(
                    color, startAngle = -90f, sweepAngle = 220f, useCenter = false,
                    topLeft = Offset(size.width * 0.58f, size.height * 0.20f),
                    size = Size(size.width * 0.30f, size.height * 0.28f), style = stroke,
                )
                drawLine(color, Offset(size.width * 0.08f, size.height * 0.56f), Offset(size.width * 0.82f, size.height * 0.56f), w, StrokeCap.Round)
                drawLine(color, Offset(size.width * 0.08f, size.height * 0.78f), Offset(size.width * 0.54f, size.height * 0.78f), w, StrokeCap.Round)
                drawArc(
                    color, startAngle = 90f, sweepAngle = 220f, useCenter = false,
                    topLeft = Offset(size.width * 0.46f, size.height * 0.64f),
                    size = Size(size.width * 0.30f, size.height * 0.28f), style = stroke,
                )
            }
        }
    }
}

/** The check in the active card's corner. */
@Composable
private fun CheckMark(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val w = 2.dp.toPx()
        drawLine(color, Offset(size.width * 0.12f, size.height * 0.55f), Offset(size.width * 0.40f, size.height * 0.82f), w, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.40f, size.height * 0.82f), Offset(size.width * 0.90f, size.height * 0.18f), w, StrokeCap.Round)
    }
}

/** A turning arc while a profile applies, in the mark's place. */
@Composable
private fun Spinner() {
    val color = Look.colors.accent
    val turn = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            turn.snapTo(0f)
            turn.animateTo(360f, tween(900, easing = LinearEasing))
        }
    }
    Canvas(Modifier.size(24.dp)) {
        val w = 2.dp.toPx()
        drawArc(
            color, startAngle = turn.value, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(w, w), size = Size(size.width - 2 * w, size.height - 2 * w),
            style = Stroke(width = w, cap = StrokeCap.Round),
        )
    }
}

/**
 * "When reconnecting": the main switch, and under it the two parts and the limits the preview
 * keeps in sight while it is on. What a reapply on this connection did is announced by the
 * connected screen, which watches it on every tab.
 */
@Composable
internal fun ReapplySection(device: Paired, connection: EarbudsConnection) {
    var settings by remember(device.address) { mutableStateOf(connection.reapplySettings(device.address)) }
    fun update(next: ReapplySettings) {
        settings = next
        connection.setReapply(device.address, next)
    }
    Panel {
        Label(stringResource(R.string.reapply_title))
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = settings.enabled, role = Role.Switch) { update(settings.copy(enabled = it)) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.reapply_switch))
                Text(stringResource(R.string.reapply_note), style = Look.type.small, color = Look.colors.secondaryText)
            }
            SwitchMark(settings.enabled)
        }
        if (settings.enabled) {
            Divider()
            CheckRow(
                title = stringResource(R.string.reapply_anc_eq),
                note = stringResource(R.string.reapply_anc_eq_note),
                checked = settings.ancEq,
            ) { update(settings.copy(ancEq = it)) }
            CheckRow(
                title = stringResource(R.string.reapply_toggles),
                note = stringResource(R.string.reapply_toggles_note),
                checked = settings.toggles,
            ) { update(settings.copy(toggles = it)) }
            Text(stringResource(R.string.reapply_limit), style = Look.type.small, color = Look.colors.secondaryText)
            Text(stringResource(R.string.reapply_multipoint_note), style = Look.type.small, color = Look.colors.secondaryText)
        }
    }
}

/** One of the reapply parts: a box that is ticked or not, its name and what it covers. */
@Composable
private fun CheckRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Look.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .background(if (checked) c.accent else Color.Transparent, Look.shape.control)
                .border(if (checked) 1.5.dp else Look.shape.hairline, if (checked) c.accent else c.label, Look.shape.control),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) CheckMark(c.onAccent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            Text(note, style = Look.type.small, color = c.secondaryText)
        }
    }
}

/**
 * Editing the three profiles of one device: a tab per profile, one row per setting the model has,
 * and the known LDAC and multipoint conflict named before saving. Saving keeps all three tabs;
 * restoring one profile asks first and takes effect at once, as its confirmation says.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditProfilesScreen(
    device: Paired,
    state: EarbudState,
    groups: List<SettingGroup>,
    connection: EarbudsConnection,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val store = remember(device.address) { connection.profileStore(device.address) }
    var tab by rememberSaveable { mutableStateOf(UseProfile.GAME) }
    var drafts by remember(device.address) {
        mutableStateOf(UseProfile.entries.associateWith { store?.load(it) ?: Profiles.defaults(it) })
    }
    var restoring by remember { mutableStateOf(false) }
    val draft = drafts.getValue(tab)
    fun edit(next: ProfileSettings) {
        drafts = drafts + (tab to next)
    }

    if (restoring) {
        ConfirmDialog(
            title = stringResource(R.string.profile_restore_title, stringResource(profileName(tab))),
            body = stringResource(R.string.profile_restore_body),
            confirm = stringResource(R.string.profile_restore_button),
            onConfirm = {
                store?.reset(tab)
                edit(Profiles.defaults(tab))
            },
            onDismiss = { restoring = false },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.profiles_edit), Modifier.weight(1f), style = Look.type.title)
            AppButton(stringResource(R.string.capture_close), onClose)
        }
        Segmented(
            UseProfile.entries,
            tab,
            { stringResource(profileName(it)) },
            { tab = it },
        )
        Panel {
            if (hasSwitch(state, groups, Command.GAME_MODE, GAME_ROW_KEYS)) {
                SwitchChoice(stringResource(R.string.game_mode), draft.gameMode) { edit(draft.copy(gameMode = it)) }
            }
            if (hasSwitch(state, groups, Command.MULTIPOINT, MULTIPOINT_ROW_KEYS)) {
                SwitchChoice(stringResource(R.string.profile_multipoint), draft.multipoint) { edit(draft.copy(multipoint = it)) }
            }
            if (hasSwitch(state, groups, Command.LDAC, LDAC_ROW_KEYS)) {
                SwitchChoice(stringResource(R.string.ldac), draft.ldac) { edit(draft.copy(ldac = it)) }
            }
            if (toggleRow(groups, WIND_ROW_KEYS) != null) {
                SwitchChoice(stringResource(R.string.profile_wind), draft.wind) { edit(draft.copy(wind = it)) }
            }
            if (hasAnc(state, groups)) {
                val modes = listOf<Int?>(
                    null,
                    Profiles.ancValue("off"),
                    Profiles.ancValue("transparency"),
                    Profiles.ancValue("anc"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.profile_anc))
                    Segmented(modes, draft.ancMode, { mode ->
                        stringResource(
                            when (mode) {
                                null -> R.string.profile_keep
                                Profiles.ancValue("off") -> R.string.anc_off
                                Profiles.ancValue("transparency") -> R.string.anc_transparency
                                else -> R.string.on
                            },
                        )
                    }, { edit(draft.copy(ancMode = it)) }, primary = false)
                }
            }
            eqPresetRow(groups)?.let { row ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.profile_eq))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(stringResource(R.string.profile_keep), draft.eqPreset == null) {
                            edit(draft.copy(eqPreset = null))
                        }
                        row.options.forEachIndexed { index, option ->
                            Chip(context.optionLabel(row.key, option), draft.eqPreset == index) {
                                edit(draft.copy(eqPreset = index))
                            }
                        }
                    }
                }
            }
            if (draft.ldac == true && draft.multipoint == true) {
                Text(
                    stringResource(R.string.profile_conflict_ldac_multipoint),
                    style = Look.type.small,
                    color = Look.colors.accent,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppButton(stringResource(R.string.profiles_restore), { restoring = true }, Modifier.weight(1f))
            AppButton(
                stringResource(R.string.save),
                {
                    for ((profile, settings) in drafts) store?.save(profile, settings)
                    onClose()
                },
                Modifier.weight(1f),
                primary = true,
            )
        }
    }
}

/** One switch of a profile: keep, turn on or turn off. */
@Composable
private fun SwitchChoice(title: String, value: Boolean?, onChange: (Boolean?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title)
        Segmented(
            listOf<Boolean?>(null, true, false),
            value,
            {
                stringResource(
                    when (it) {
                        null -> R.string.profile_keep
                        true -> R.string.profile_turn_on
                        false -> R.string.profile_turn_off
                    },
                )
            },
            onChange,
            primary = false,
        )
    }
}
