package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.ProfileSettings
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.ReapplySettings
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.shell.SettingWords
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.TimeSource

/**
 * The use profiles and the reapply choice on the Home tab (the approved preview, sections 1 and 2),
 * with the same names, texts and states as Android: three cards across the content, the edit page
 * behind the Edit profiles button, and the "When reconnecting" section under them. The values and
 * the applying are the core's ([Profiles], the connection's applyProfile); [DesktopApp] holds the
 * state that outlives a frame and asks before a restart.
 */

internal fun profileNameKey(profile: UseProfile): String = when (profile) {
    UseProfile.GAME -> "profile_game"
    UseProfile.MUSIC -> "profile_music"
    UseProfile.STREET -> "profile_street"
}

private fun profileNoteKey(profile: UseProfile): String = when (profile) {
    UseProfile.GAME -> "profile_game_note"
    UseProfile.MUSIC -> "profile_music_note"
    UseProfile.STREET -> "profile_street_note"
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
 * The three profile cards in a panel across the content. The active one is outlined, filled,
 * heavier and checked; the one applying shows a turning arc and its name in place of the short
 * line, and the others do not take presses meanwhile. [notice] is the short outcome of the last
 * application or reapply, shown under the cards.
 */
internal fun profilesPanel(
    s: DesktopStrings,
    theme: Theme,
    active: UseProfile?,
    applying: UseProfile?,
    live: Boolean,
    notice: String?,
    onProfile: (UseProfile) -> Unit,
    onEdit: () -> Unit,
): Widget {
    val cards = UseProfile.entries.map { profile ->
        val isActive = profile == active
        val isApplying = profile == applying
        val enabled = live && applying == null
        Card(
            Column(
                listOf(
                    Row(
                        listOf(
                            if (isApplying) SpinnerMark(theme.accent) else ProfileMark(profile, if (isActive) theme.accent else theme.label),
                            Label(if (isActive) "✓" else "", theme.body, theme.accent, Align.END),
                        ),
                        8f,
                    ),
                    Label(
                        s.text(profileNameKey(profile)),
                        if (isActive) theme.heading else Font(16f),
                        if (enabled || isApplying || isActive) theme.text else theme.secondaryText,
                    ),
                    Label(
                        s.text(if (isApplying) "profile_applying" else profileNoteKey(profile)),
                        theme.small,
                        if (isApplying) theme.accent else theme.secondaryText,
                    ),
                ),
                6f,
            ),
            "profile_${profile.name}",
            selected = isActive || isApplying,
            enabled = enabled,
        ) { onProfile(profile) } as Widget
    }
    val parts = mutableListOf<Widget>(
        Split(
            Column(
                listOf(
                    Label(s.text("profiles_title"), theme.labelFont, theme.label, caps = true),
                    Label(s.text("profiles_note"), theme.small, theme.secondaryText),
                ),
                2f,
            ),
            Button(s.text("profiles_edit"), "profiles_edit", enabled = live) { onEdit() },
            150f,
        ),
        Row(cards, 12f),
    )
    if (applying != null && !live) parts += Label(s.text("profile_restarting"), theme.small, theme.accent)
    // Automation by time and place stays on Android; opening a game also runs on Windows (preview, section 5).
    parts += Label(s.text("automation_desktop_note"), theme.small, theme.secondaryText)
    if (notice != null) parts += Label(notice, theme.small, theme.accent)
    return Panel(Column(parts, 12f))
}

/**
 * "When reconnecting": the main switch, and under it the two parts and the limits the preview
 * keeps in sight while it is on. The choice is this computer's, for this device.
 */
internal fun reapplyPanel(
    s: DesktopStrings,
    theme: Theme,
    settings: ReapplySettings,
    onChange: (ReapplySettings) -> Unit,
): Widget {
    val parts = mutableListOf<Widget>(
        Label(s.text("reapply_title"), theme.labelFont, theme.label, caps = true),
        switchRow(
            "reapply",
            Column(
                listOf(
                    Label(s.text("reapply_switch")),
                    Label(s.text("reapply_note"), theme.small, theme.secondaryText),
                ),
                2f,
            ),
            settings.enabled,
        ) { onChange(settings.copy(enabled = it)) },
    )
    if (settings.enabled) {
        parts += Divider()
        parts += checkRow(theme, "reapply_anc_eq", s.text("reapply_anc_eq"), s.text("reapply_anc_eq_note"), settings.ancEq) {
            onChange(settings.copy(ancEq = it))
        }
        parts += checkRow(theme, "reapply_toggles", s.text("reapply_toggles"), s.text("reapply_toggles_note"), settings.toggles) {
            onChange(settings.copy(toggles = it))
        }
        parts += Label(s.text("reapply_limit"), theme.small, theme.secondaryText)
        parts += Label(s.text("reapply_multipoint_note"), theme.small, theme.secondaryText)
    }
    return Panel(Column(parts, 10f))
}

/** One of the reapply parts: a box that is ticked or not, its name and what it covers. */
private fun checkRow(
    theme: Theme,
    key: String,
    title: String,
    note: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
): Widget = Tappable(
    Split(
        Column(listOf(Label(title), Label(note, theme.small, theme.secondaryText)), 2f),
        CheckBox(checked),
        28f,
    ),
    "row_$key",
) { onChange(!checked) }

/** A tick box: filled with a check where it is on, an outline where it is not. */
private class CheckBox(private val checked: Boolean) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 22f

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        val bx = x + w - 22f
        if (checked) {
            c.fillRoundRect(bx, y, 22f, 22f, t.smallCorner, t.accent)
            c.line(bx + 5f, y + 11f, bx + 9f, y + 16f, t.onAccent, 2f)
            c.line(bx + 9f, y + 16f, bx + 17f, y + 6f, t.onAccent, 2f)
        } else {
            c.strokeRoundRect(bx + 0.5f, y + 0.5f, 21f, 21f, t.smallCorner, t.label, t.look.hairline)
        }
    }
}

/** A profile's mark: a gamepad, a note, or wind, drawn with the toolkit's lines and circles. */
private class ProfileMark(private val profile: UseProfile, private val color: Int) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 24f

    override fun draw(ctx: Ctx) {
        val c = ctx.canvas
        val w = 1.8f
        when (profile) {
            UseProfile.GAME -> {
                c.strokeRoundRect(x + 1f, y + 7f, 22f, 11f, 5.5f, color, w)
                c.line(x + 7f, y + 10f, x + 7f, y + 15f, color, w)
                c.line(x + 4.5f, y + 12.5f, x + 9.5f, y + 12.5f, color, w)
                c.fillCircle(x + 16f, y + 10.5f, 1.6f, color)
                c.fillCircle(x + 19f, y + 14f, 1.6f, color)
            }
            UseProfile.MUSIC -> {
                c.line(x + 10f, y + 19f, x + 10f, y + 5f, color, w)
                c.line(x + 19f, y + 17f, x + 19f, y + 3f, color, w)
                c.line(x + 10f, y + 5f, x + 19f, y + 3f, color, w)
                c.fillCircle(x + 7f, y + 19f, 3f, color)
                c.fillCircle(x + 16f, y + 17f, 3f, color)
            }
            UseProfile.STREET -> {
                c.line(x + 2f, y + 8f, x + 16f, y + 8f, color, w)
                c.line(x + 16f, y + 8f, x + 19f, y + 5f, color, w)
                c.line(x + 2f, y + 13f, x + 20f, y + 13f, color, w)
                c.line(x + 2f, y + 18f, x + 13f, y + 18f, color, w)
                c.line(x + 13f, y + 18f, x + 16f, y + 21f, color, w)
            }
        }
    }
}

private val spinnerStart = TimeSource.Monotonic.markNow()

/** A turning arc while a profile applies, in the mark's place. */
private class SpinnerMark(private val color: Int) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 24f

    override fun draw(ctx: Ctx) {
        val c = ctx.canvas
        val cx = x + 12f
        val cy = y + 12f
        val r = 9f
        val start = (spinnerStart.elapsedNow().inWholeMilliseconds % 900L) / 900.0 * 2.0 * kotlin.math.PI
        var previous: Pair<Float, Float>? = null
        for (step in 0..24) {
            val angle = start + step / 24.0 * 1.5 * kotlin.math.PI
            val point = (cx + r * cos(angle)).toFloat() to (cy + r * sin(angle)).toFloat()
            previous?.let { c.line(it.first, it.second, point.first, point.second, color, 2f) }
            previous = point
        }
    }
}

/**
 * Editing the three profiles of one device: a tab per profile, one row per setting the model has,
 * and the known LDAC and multipoint conflict named before saving. Saving keeps only the tabs the
 * user changed, so a never-edited tab seeded from the settings in force is not written back over
 * its defaults; restoring one profile asks first and takes effect at once, as its confirmation
 * says. The state and rows are the ones the page opened with.
 */
internal class EditProfilesPage(
    private val openedState: EarbudState,
    private val groups: List<SettingGroup>,
    initial: Map<UseProfile, ProfileSettings>,
    s: DesktopStrings,
    theme: Theme,
    private val words: SettingWords,
    private val confirm: (title: String, body: String, confirm: String, onConfirm: () -> Unit) -> Unit,
    private val changed: () -> Unit,
    private val onSave: (Map<UseProfile, ProfileSettings>) -> Unit,
    private val onRestore: (UseProfile) -> Unit,
    onClose: () -> Unit,
) : Page(s, theme, onClose) {
    private var tab = UseProfile.GAME
    private var drafts: Map<UseProfile, ProfileSettings> = initial
    private val edited = mutableSetOf<UseProfile>()

    private fun edit(next: ProfileSettings) {
        drafts = drafts + (tab to next)
        edited += tab
        changed()
    }

    override fun build(state: EarbudState): Widget {
        val draft = drafts.getValue(tab)
        val rows = mutableListOf<Widget>()
        if (hasSwitch(openedState, groups, Command.GAME_MODE, GAME_ROW_KEYS)) {
            rows += switchChoice("game", s.text("game_mode"), draft.gameMode) { edit(draft.copy(gameMode = it)) }
        }
        if (hasSwitch(openedState, groups, Command.MULTIPOINT, MULTIPOINT_ROW_KEYS)) {
            rows += switchChoice("multipoint", s.text("profile_multipoint"), draft.multipoint) { edit(draft.copy(multipoint = it)) }
        }
        if (hasSwitch(openedState, groups, Command.LDAC, LDAC_ROW_KEYS)) {
            rows += switchChoice("ldac", s.text("ldac"), draft.ldac) { edit(draft.copy(ldac = it)) }
        }
        if (toggleRow(groups, WIND_ROW_KEYS) != null) {
            rows += switchChoice("wind", s.text("profile_wind"), draft.wind) { edit(draft.copy(wind = it)) }
        }
        if (hasAnc(openedState, groups)) {
            val modes = listOf<Int?>(null, Profiles.ancValue("off"), Profiles.ancValue("transparency"), Profiles.ancValue("anc"))
            val names = listOf(
                s.text("profile_keep"), s.text("anc_off"), s.text("anc_transparency"), s.text("on"),
            )
            rows += Column(
                listOf(
                    Label(s.text("profile_anc")),
                    segmented("prof_${tab.name}_anc", names, modes.indexOf(draft.ancMode).takeIf { it >= 0 }, primary = false) {
                        edit(draft.copy(ancMode = modes[it]))
                    },
                ),
                6f,
            )
        }
        eqPresetRow(groups)?.let { row ->
            val names = listOf(s.text("profile_keep")) + row.options.map { words.optionLabel(row.key, it) }
            val selected = draft.eqPreset?.let { it + 1 } ?: 0
            rows += Column(
                listOf(
                    Label(s.text("profile_eq")),
                    segmented("prof_${tab.name}_eq", names, selected, primary = false, perRow = 3) {
                        edit(draft.copy(eqPreset = if (it == 0) null else it - 1))
                    },
                ),
                6f,
            )
        }
        if (draft.ldac == true && draft.multipoint == true) {
            rows += Label(s.text("profile_conflict_ldac_multipoint"), theme.small, theme.accent)
        }
        return Column(
            listOf(
                head("profiles_edit"),
                segmented(
                    "prof_tab",
                    UseProfile.entries.map { s.text(profileNameKey(it)) },
                    UseProfile.entries.indexOf(tab),
                ) {
                    tab = UseProfile.entries[it]
                    changed()
                },
                Panel(Column(rows, 12f)),
                Row(
                    listOf(
                        Button(s.text("profiles_restore"), "profiles_restore") {
                            confirm(
                                s.text("profile_restore_title", s.text(profileNameKey(tab))),
                                s.text("profile_restore_body"),
                                s.text("profile_restore_button"),
                            ) {
                                drafts = drafts + (tab to Profiles.forModel(Profiles.defaults(tab), openedState, groups))
                                edited -= tab
                                onRestore(tab)
                                changed()
                            }
                        },
                        Button(s.text("save"), "profiles_save", primary = true) {
                            onSave(drafts.filterKeys { it in edited })
                            close()
                        },
                    ),
                    12f,
                ),
            ),
            16f,
        )
    }

    /** One switch of a profile: keep, turn on or turn off. */
    private fun switchChoice(key: String, title: String, value: Boolean?, onChange: (Boolean?) -> Unit): Widget {
        val choices = listOf<Boolean?>(null, true, false)
        val names = listOf(s.text("profile_keep"), s.text("profile_turn_on"), s.text("profile_turn_off"))
        return Column(
            listOf(
                Label(title),
                segmented("prof_${tab.name}_$key", names, choices.indexOf(value).takeIf { it >= 0 }, primary = false) {
                    onChange(choices[it])
                },
            ),
            6f,
        )
    }
}
