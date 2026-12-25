package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.BatteryEstimates
import io.github.omegadestroyer.pairfree.bluetooth.BatteryHistoryStore
import io.github.omegadestroyer.pairfree.bluetooth.BatteryMonths
import io.github.omegadestroyer.pairfree.bluetooth.BatteryPart
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.brands.modelOf
import io.github.omegadestroyer.pairfree.protocol.BatteryLevel
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.shell.ArtDrawing
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.shell.deviceArt
import io.github.omegadestroyer.pairfree.shell.deviceFormat

/** The Home screen: what the earbuds report and the settings used most, as two columns when the window is wide enough (docs/DESKTOP.md). */
internal class HomeScreen(
    private val act: (EarbudsConnection.() -> Unit) -> Unit,
    private val device: Paired,
    private val state: EarbudState,
    private val live: Boolean,
    private val s: DesktopStrings,
    private val theme: Theme,
    private val lastReading: String? = null,
    private val onBattery: () -> Unit = {},
    private val batteryHistory: BatteryHistoryStore? = null,
    private val nowSeconds: Long = 0,
    private val currentMonth: Int = 0,
    /** The Sonin 3.0 preview's home (hero card and card grid); false keeps the classic home. */
    private val preview: Boolean = false,
    private val activeProfile: UseProfile? = null,
    private val applyingProfile: UseProfile? = null,
    private val onProfile: (UseProfile) -> Unit = {},
    /** Explains a switch another setting blocks (EarFun's two devices while LDAC is on) instead of changing it. */
    private val notice: (title: String, body: String) -> Unit = { _, _ -> },
) {
    private val model = modelOf(device, state)
    private val form = model?.form ?: Form.EARBUDS
    private val art = deviceArt(state.firmware?.code, device.name, form)

    private fun label(text: String) = Label(text, theme.labelFont, theme.label, caps = true)

    private fun mode(name: String): Int = Command.ANC_MODE.labels.entries.first { it.value == name }.key

    fun build(wide: Boolean, extra: List<Widget> = emptyList(), top: List<Widget> = emptyList()): Widget {
        if (preview) return previewBuild(wide, extra, top)
        val header = header()
        val battery = battery()
        // Noise control and the quick switches stay visible on the home screen, mirroring Android.
        val left = listOfNotNull(battery, if (state.supports(Command.ANC_MODE)) noiseControl() else null)
        val right = listOfNotNull(quickSwitches()) + extra
        val body: Widget = if (wide && left.isNotEmpty() && right.isNotEmpty()) {
            Row(listOf(Column(left, 16f), Column(right, 16f)), gap = 16f, weights = listOf(1f, 1f))
        } else {
            Column(left + right, 16f)
        }
        // Profiles and automation live in their own sections, never duplicated on home.
        return Column(listOf(header) + top + listOf(body) + listOfNotNull(if (left.isEmpty() && right.isEmpty()) Label(s.text("reading"), color = theme.secondaryText) else null), 16f)
    }


    /**
     * The preview's Windows home: the wide hero card (name, meta, the format
     * drawing, battery by side and case, the learned prediction), then the
     * two-card grid (noise, game and multipoint rows; the active profile with
     * its LDAC and find chips). What the preview does not show but the app has
     * (the brand's own HOME rows: scene and level, transparency strength, the
     * AI matrix; in-ear detection) stays below the grid, never dropped.
     */
    private fun previewBuild(wide: Boolean, extra: List<Widget>, top: List<Widget>): Widget {
        val parts = mutableListOf<Widget>()
        parts += top
        parts += hero()
        val left = switchesCard()
        val right = profileCard()
        parts += if (wide && left != null) {
            Row(listOf(left, right), 16f, weights = listOf(1f, 1f), stretch = true)
        } else {
            Column(listOfNotNull(left, right), 16f)
        }
        quickSwitches(listOf(Command.IN_EAR_DETECTION))?.let { parts += it }
        parts += extra
        return Column(parts, 16f)
    }

    private fun hero(): Widget {
        // The link state always shows, firmware or not: reconnecting must never hide behind a version number.
        val meta = listOfNotNull(
            s.text(if (live) "connected" else "reconnecting"),
            state.firmware?.let { s.text("firmware", it.version) },
            s.text("ldac").takeIf { state.switch(Command.LDAC) == true },
            s.text("preview_multipoint_meta").takeIf { state.switch(Command.MULTIPOINT) == true },
        ).joinToString("  ·  ")
        val rows = mutableListOf<Widget>(
            Label(device.shownName, Font(17f, bold = true), align = Align.CENTER),
            Spacer(4f),
            Label(meta, Font(12.5f), theme.secondaryText, Align.CENTER),
            Spacer(14f),
            // The preview's Windows drawing: a 300 by 168 box, centred.
            Centered(FormatArt(deviceFormat(form, device.name), 168f), 300f),
        )
        val tiles = batteryTiles()
        if (tiles != null) {
            rows += Spacer(18f)
            rows += tiles
        } else {
            // No battery answered yet: say it is being read instead of leaving the hero silent.
            rows += Spacer(14f)
            rows += Label(s.text("reading"), Font(12.5f), theme.secondaryText, Align.CENTER)
        }
        predictionLine()?.let {
            rows += Spacer(14f)
            rows += it
        }
        return Tappable(Panel(Column(rows, 0f), padTop = 24f, padBottom = 20f, padH = 20f), "battery_card", padV = 0f, padH = 0f) { onBattery() }
    }

    /** Battery by side and case as the preview's tiles: big number, name, orange bar. */
    private fun batteryTiles(): Widget? {
        val items = when (form) {
            Form.EARBUDS -> listOfNotNull(
                Battery(s.text("left"), state.battery(Command.BATTERY_LEFT), null, false, BatteryPart.LEFT).takeIf { state.supports(Command.BATTERY_LEFT) },
                Battery(s.text("right"), state.battery(Command.BATTERY_RIGHT), null, true, BatteryPart.RIGHT).takeIf { state.supports(Command.BATTERY_RIGHT) },
                Battery(s.text("case_label"), state.battery(Command.BATTERY_CASE), null, false, BatteryPart.CASE).takeIf { state.supports(Command.BATTERY_CASE) },
            )
            Form.HEADPHONES, Form.SPEAKER -> listOfNotNull(
                Battery(s.text(if (form == Form.SPEAKER) "speaker" else "headphones"), state.battery(Command.BATTERY_LEFT), null, false, BatteryPart.LEFT).takeIf { state.supports(Command.BATTERY_LEFT) },
            )
        }
        if (items.isEmpty()) return null
        return Row(items.map { b ->
            val reading = b.reading
            // Steps stay steps: a fifth is never dressed up as an invented percentage.
            val stepped = reading != null && reading.level != null && !reading.isPercent
            val percent = if (stepped) null else reading?.percent
            Tile(
                Column(
                    listOfNotNull(
                        if (stepped) Spacer(6f) else Label(percent?.let { s.text("percent", it) } ?: s.text("unknown"), theme.bigNumber, align = Align.CENTER),
                        Label(b.label, Font(11.5f), theme.secondaryText, Align.CENTER),
                        Label("⚡ " + s.text("battery_charging"), Font(11.5f), theme.accent, Align.CENTER).takeIf { reading?.charging == true },
                        Spacer(4f),
                        if (stepped) StepBar(reading!!.level!!, reading.levels)
                        else LevelBar(percent?.let { it / 100f }, warnWhenLow = true, barHeight = 5f, previewTrack = true),
                    ),
                    3f,
                ),
                14f,
            ) as Widget
        }, 12f)
    }

    /** The learned prediction under the tiles: the shortest side decides, charging reads to full. */
    private fun predictionLine(): Widget? {
        val history = batteryHistory ?: return null
        val month = if (currentMonth != 0) currentMonth else BatteryMonths.utcKey(nowSeconds)
        val samples = history.samples(nowSeconds)
        val summaries = history.monthlySummaries()
        val parts = if (form == Form.EARBUDS) listOf(BatteryPart.LEFT, BatteryPart.RIGHT) else listOf(BatteryPart.LEFT)
        val minutes = parts.mapNotNull { part ->
            val forecast = BatteryEstimates.forecast(samples, part, nowSeconds, summaries, month)
            val charging = state.battery(if (part == BatteryPart.RIGHT) Command.BATTERY_RIGHT else Command.BATTERY_LEFT)?.charging == true
            if (charging) forecast?.minutesToFull else forecast?.minutesToEmpty
        }.minOrNull()
        val value = if (minutes == null) {
            s.text("battery_forecast_learning")
        } else {
            val duration = when {
                minutes < 60 -> s.text("battery_forecast_minutes", minutes)
                minutes % 60 == 0 -> s.text("battery_forecast_hours", minutes / 60)
                else -> s.text("battery_forecast_hours_minutes", minutes / 60, minutes % 60)
            }
            s.text("desktop_prediction_remaining", duration)
        }
        return Split(
            Label(s.text("desktop_prediction_learned"), Font(12.5f), theme.secondaryText),
            Label(value, Font(12.5f, bold = true), align = Align.END),
            180f,
        )
    }

    /**
     * The preview's left grid card: only noise, game mode and multipoint, each
     * with its own icon, in a panel padded 6 by 20 with rows padded 15 by 4.
     */
    private fun switchesCard(): Widget? {
        fun row(icon: String, titleKey: String, note: String): Widget = LeadRow(
            IconTile(icon),
            Column(
                listOf(
                    Label(s.text(titleKey), Font(15f, bold = true)),
                    Label(note, Font(12.5f), theme.secondaryText),
                ),
                2f,
            ),
            leadWidth = 38f,
            gap = 14f,
        )
        val rows = mutableListOf<Widget>()
        if (state.supports(Command.ANC_MODE)) {
            // The three modes, as Android's noise screen has them: off, cancelling, transparency.
            // A mode outside the three selects nothing and reads unknown, never off; LDAC blocks the whole control.
            val modes = listOf("off" to "anc_off", "anc" to "anc_cancelling", "transparency" to "anc_transparency")
                .filter { state.noiseModeValues?.contains(mode(it.first)) != false }
            val currentName = Command.ANC_MODE.labels[state.number(Command.ANC_MODE)]
            val blocked = state.blockedByLdac(Command.ANC_MODE, model)
            val note = if (blocked) s.text("needs_ldac_off") else s.text(
                when (currentName) {
                    "anc" -> "preview_anc_adaptive"
                    "transparency" -> "preview_anc_transparency"
                    "off" -> "preview_anc_off"
                    else -> "preview_anc_unknown"
                },
            )
            val parts = mutableListOf<Widget>(
                row("anc", "preview_anc_title", note),
                segmented(
                    "preview_anc_",
                    modes.map { s.text(it.second) },
                    modes.indexOfFirst { it.first == currentName }.takeIf { it >= 0 },
                    preview = true,
                    enabled = !blocked,
                ) { index -> act { set(Command.ANC_MODE, mode(modes[index].first)) } },
            )
            // The scene or transparency levels the earbuds report as a command, under the modes as on Android.
            // Brands that report them as HOME rows (QCY's scene and strength) show those rows below instead.
            val levels = when (currentName) {
                "anc" -> Command.ANC_LEVEL
                "transparency" -> Command.TRANSPARENCY_LEVEL
                else -> null
            }
            val choices = levels?.let(state::levels).orEmpty()
            if (levels != null && choices.isNotEmpty()) {
                parts += label(s.text(if (levels == Command.ANC_LEVEL) "scene" else "transparency_level"))
                parts += segmented(
                    "level", choices.map { if (levels == Command.ANC_LEVEL) scene(it.code) else transparency(it.code) },
                    choices.indexOfFirst { it.active }.takeIf { it >= 0 }, primary = false, perRow = 3, enabled = !blocked,
                ) { act { set(levels, choices[it].code) } }
            }
            rows += Tappable(Column(parts, 10f), "noise_modes_card", enabled = false, padV = 15f, padH = 4f) {}
        }
        for ((command, titleKey, noteKey, icon) in listOf(
            PreviewSwitch(Command.GAME_MODE, "game_mode", if (state.supports(Command.MULTIPOINT)) "preview_game_note" else "preview_game_note_solo", "game"),
            PreviewSwitch(Command.MULTIPOINT, "profile_multipoint", "preview_multipoint_note_desktop", "multipoint"),
        )) {
            if (!state.supports(command)) continue
            val on = state.switch(command) == true
            val blocked = state.blockedByLdac(command, model)
            rows += switchRow(
                "preview_${command.name}",
                row(icon, titleKey, if (blocked) s.text("needs_ldac_off") else s.text(noteKey)),
                on,
                enabled = !blocked,
                padV = 15f,
                padH = 4f,
                gap = 14f,
            ) { next -> act { set(command, if (next) 1 else 0) } }
        }
        if (rows.isEmpty()) return null
        val divided = mutableListOf<Widget>()
        rows.forEachIndexed { i, r ->
            if (i > 0) divided += Divider()
            divided += r
        }
        return Panel(Column(divided, 0f), padV = 6f, padH = 20f)
    }

    private data class PreviewSwitch(val command: Command, val titleKey: String, val noteKey: String, val icon: String)

    /** The preview's right grid card: the active profile, its note and the LDAC and find chips. */
    private fun profileCard(): Widget {
        // Chips hug their words (padding 8 by 14 in the preview), so each
        // carries a weight from its label's length.
        val chips = mutableListOf<Pair<Widget, Float>>()
        if (state.supports(Command.LDAC)) {
            val on = state.switch(Command.LDAC) == true
            val label = s.text("ldac")
            chips += (Button(label, "chip_ldac", primary = on, chip = true) { act { set(Command.LDAC, if (on) 0 else 1) } } to (label.length + 4f))
        }
        val finds = listOf(Command.FIND_LEFT, Command.FIND_RIGHT).filter { state.supports(it) }
        if (finds.isNotEmpty()) {
            val beeping = finds.any { state.switch(it) == true }
            val label = s.text("find_earbuds")
            chips += (Button(label, "chip_find", primary = beeping, chip = true) {
                act {
                    for (command in finds) {
                        set(command, command.labels.entries.first { it.value == (if (beeping) "stop" else "beep") }.key)
                    }
                }
            } to (label.length + 4f))
        }
        val parts = mutableListOf<Widget>(
            Label(s.text("desktop_profile_active"), Font(15f, bold = true)),
            Spacer(12f),
            segmented(
                "preview_profile_",
                UseProfile.entries.map { s.text(profileNameKey(it)) },
                selected = activeProfile?.ordinal,
                preview = true,
            ) { index -> if (applyingProfile == null) onProfile(UseProfile.entries[index]) },
            Spacer(14f),
            Label(s.text("desktop_profile_quick_note"), Font(13f), theme.secondaryText),
        )
        if (applyingProfile != null) {
            parts += Spacer(8f)
            parts += Label(s.text("profile_applying"), theme.small, theme.accent)
        }
        if (chips.isNotEmpty()) {
            parts += Spacer(12f)
            parts += Row(
                chips.map { it.first } + Spacer(0f),
                8f,
                weights = chips.map { it.second } + 6f,
            )
        }
        return Panel(Column(parts, 0f), 20f)
    }

    private fun header(): Widget {
        val link = s.text(if (live) "connected" else "reconnecting")
        val firmware = state.firmware?.let { s.text("firmware", it.version) }
        return Column(
            listOf(
                Label(device.shownName, theme.title),
                Label(listOfNotNull(link, firmware).joinToString("  ·  "), theme.labelFont, if (live) theme.label else theme.accent, caps = true),
            ),
            4f,
        )
    }

    private class Battery(val label: String, val reading: BatteryLevel?, val drawing: String?, val mirrored: Boolean, val part: BatteryPart)

    private fun battery(): Widget? {
        val items = when (form) {
            Form.EARBUDS -> if (model?.wholeBattery == true) listOfNotNull(
                Battery(s.text("earbuds_battery"), state.battery(Command.BATTERY_LEFT), art.bud, false, BatteryPart.LEFT).takeIf { state.supports(Command.BATTERY_LEFT) },
            ) else listOfNotNull(
                Battery(s.text("left"), state.battery(Command.BATTERY_LEFT), art.bud, false, BatteryPart.LEFT).takeIf { state.supports(Command.BATTERY_LEFT) },
                Battery(s.text("case_label"), state.battery(Command.BATTERY_CASE), art.case, false, BatteryPart.CASE).takeIf { state.supports(Command.BATTERY_CASE) },
                Battery(s.text("right"), state.battery(Command.BATTERY_RIGHT), art.bud, true, BatteryPart.RIGHT).takeIf { state.supports(Command.BATTERY_RIGHT) },
            )
            // Headphones and a speaker have one battery and no case, whatever a stray reading says.
            Form.HEADPHONES, Form.SPEAKER -> listOfNotNull(
                Battery(s.text(if (form == Form.SPEAKER) "speaker" else "headphones"), state.battery(Command.BATTERY_LEFT), art.bud, false, BatteryPart.LEFT).takeIf { state.supports(Command.BATTERY_LEFT) },
            )
        }
        if (items.isEmpty()) return null
        val rows = mutableListOf<Widget>(label(s.text("battery")), Row(items.map(::batteryItem), 12f))
        lastReading?.let { rows += Label(it, theme.small, theme.secondaryText) }
        rows += Label(s.text("battery_tap_history"), theme.small, theme.secondaryText)
        return Card(Column(rows, 12f), "battery_card", selected = false) { onBattery() }
    }

    private fun batteryItem(b: Battery): Widget {
        val reading = b.reading
        val level = reading?.level
        val number: Widget
        val bar: Widget
        if (reading == null || level == null || reading.isPercent) {
            val percent = reading?.percent
            number = Label(percent?.let { s.text("percent", it) } ?: s.text("unknown"), theme.bigNumber, align = Align.CENTER)
            bar = LevelBar(percent?.let { it / 100f }, warnWhenLow = true)
        } else {
            number = Spacer(0f)
            bar = StepBar(level, reading.levels)
        }
        val rows = mutableListOf<Widget>(
            ArtView(b.drawing?.let(ArtDrawing::of), 56f, b.mirrored),
            Label(b.label, theme.labelFont, theme.label, Align.CENTER, caps = true),
        )
        if (reading?.charging == true) {
            rows += Label("⚡ " + s.text("battery_charging"), theme.small, theme.accent, Align.CENTER)
        }
        rows += number
        rows += bar
        if (reading == null || level == null || reading.isPercent) {
            val month = if (currentMonth != 0) currentMonth else BatteryMonths.utcKey(nowSeconds)
            val forecast = batteryHistory?.let {
                BatteryEstimates.forecast(it.samples(nowSeconds), b.part, nowSeconds, it.monthlySummaries(), month)
            }
            val minutes = if (reading?.charging == true) forecast?.minutesToFull else forecast?.minutesToEmpty
            val text = if (minutes != null) {
                val duration = when {
                    minutes < 60 -> s.text("battery_forecast_minutes", minutes)
                    minutes % 60 == 0 -> s.text("battery_forecast_hours", minutes / 60)
                    else -> s.text("battery_forecast_hours_minutes", minutes / 60, minutes % 60)
                }
                s.text(if (reading?.charging == true) "battery_forecast_full_short" else "battery_forecast_empty_short", duration)
            } else {
                s.text("battery_forecast_learning")
            }
            rows += Label(text, theme.small, theme.secondaryText, Align.CENTER)
        }
        return Column(rows, 6f)
    }

    private fun noiseControl(): Widget {
        val modes = listOf("off" to "anc_off", "anc" to "anc_cancelling", "transparency" to "anc_transparency")
            .filter { state.noiseModeValues?.contains(mode(it.first)) != false }
        val current = modes.indexOfFirst { mode(it.first) == state.number(Command.ANC_MODE) }.takeIf { it >= 0 }
        val levels = when (current?.let { modes[it].first }) {
            "anc" -> Command.ANC_LEVEL
            "transparency" -> Command.TRANSPARENCY_LEVEL
            else -> null
        }
        val choices = levels?.let(state::levels).orEmpty()
        val blocked = state.blockedByLdac(Command.ANC_MODE, model)
        val parts = mutableListOf<Widget>(
            label(s.text("noise_control")),
            segmented("anc", modes.map { s.text(it.second) }, current, enabled = !blocked) { act { set(Command.ANC_MODE, mode(modes[it].first)) } },
        )
        if (blocked) parts += Label(s.text("needs_ldac_off"), theme.small, theme.secondaryText)
        if (levels != null && choices.isNotEmpty()) {
            parts += label(s.text(if (levels == Command.ANC_LEVEL) "scene" else "transparency_level"))
            parts += segmented(
                "level", choices.map { if (levels == Command.ANC_LEVEL) scene(it.code) else transparency(it.code) }, choices.indexOfFirst { it.active }.takeIf { it >= 0 },
                primary = false, perRow = 3, enabled = !blocked,
            ) { act { set(levels, choices[it].code) } }
        }
        return Panel(Column(parts, 10f))
    }

    private fun code(code: Int) = s.text("code_unknown", "0x" + code.toString(16).uppercase().padStart(2, '0'))

    private fun scene(code: Int): String = when (val name = Command.ANC_LEVEL.labels[code]) {
        "normal", "adaptive" -> s.text("scene_adaptive")
        "indoor" -> s.text("scene_indoor")
        "outdoor" -> s.text("scene_outdoor")
        "traffic" -> s.text("scene_traffic")
        "anti_wind" -> s.text("scene_wind")
        else -> if (name != null && name.startsWith("level_")) s.text("scene_level", code) else code(code)
    }

    private fun transparency(code: Int): String = when (Command.TRANSPARENCY_LEVEL.labels[code]) {
        "voice_enhance" -> s.text("transparency_voice")
        "standard" -> s.text("transparency_standard")
        else -> code(code)
    }

    private fun quickSwitches(only: List<Command>? = null): Widget? {
        val switches = listOf(
            Command.GAME_MODE to "game_mode", Command.MULTIPOINT to "two_devices", Command.IN_EAR_DETECTION to "in_ear_detection", Command.LDAC to "ldac",
        ).filter { state.supports(it.first) && (only == null || it.first in only) }
        if (switches.isEmpty()) return null
        val rows = switches.chunked(2).map { row ->
            Row(row.map { (command, title) -> switchTile(command, s.text(title)) } + if (row.size == 1) listOf(Spacer(0f)) else emptyList(), 8f)
        }
        val blockedNote = if (switches.any { state.blockedByLdac(it.first, model) }) {
            Label(s.text("needs_ldac_off"), theme.small, theme.secondaryText)
        } else {
            null
        }
        return Panel(Column(listOf(label(s.text("quick_switches"))) + rows + listOfNotNull(blockedNote), 10f))
    }

    private fun switchTile(command: Command, title: String): Widget {
        val on = state.switch(command) == true
        val blocked = state.blockedByLdac(command, model)
        val explain = command in state.blocked
        return Button(
            "$title  ·  ${s.text(if (on) "on" else "off")}",
            "switch_${command.name}",
            primary = on && !blocked,
            enabled = !blocked,
        ) {
            if (!on && explain) notice(title, s.text("needs_ldac_off")) else act { set(command, if (on) 0 else 1) }
        }
    }
}
