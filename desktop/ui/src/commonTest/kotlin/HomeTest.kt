package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.Value
import io.github.omegadestroyer.pairfree.shell.DesktopLook
import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import io.github.omegadestroyer.pairfree.shell.PathCommand
import io.github.omegadestroyer.pairfree.shell.SettingWords
import io.github.omegadestroyer.pairfree.shell.SystemTones
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A canvas that records drawn text and its positions, with fixed-width letters. */
private class HomeCanvas(override val scale: Float = 1f) : Canvas {
    val texts = mutableListOf<Pair<String, Float>>()

    override fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int) = Unit
    override fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int, width: Float) = Unit
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) = Unit
    override fun fillCircle(cx: Float, cy: Float, r: Float, color: Int) = Unit
    override fun text(text: String, x: Float, y: Float, font: Font, color: Int) { texts += text to x }
    override fun textWidth(text: String, font: Font) = text.length * font.size * 0.5f
    override fun lineHeight(font: Font) = font.size * 1.4f
    override fun path(commands: List<PathCommand>, x: Float, y: Float, scale: Float, mirror: Boolean, boxWidth: Float, fill: Int?, stroke: Int?, strokeWidth: Float) = Unit
    override fun pushClip(x: Float, y: Float, w: Float, h: Float) = Unit
    override fun popClip() = Unit
}

class HomeTest {
    private val strings = DesktopStrings("en")
    private val theme = Theme(DesktopLook.byId("sonin"), true, SystemTones(0xFF0078D4.toInt()))
    private val device = Paired("AA:BB", "Buds", alias = "My buds")

    private fun mode(name: String): Int = Command.ANC_MODE.labels.entries.first { it.value == name }.key

    private fun draw(widget: Widget, width: Float = 760f): Pair<HomeCanvas, List<Clickable>> {
        val canvas = HomeCanvas()
        val ctx = Ctx(canvas, theme)
        widget.place(ctx, 0f, 0f, width)
        widget.draw(ctx)
        val clicks = mutableListOf<Clickable>()
        widget.collect(clicks)
        return canvas to clicks
    }

    private fun home(state: EarbudState, live: Boolean = true, extra: List<Widget> = emptyList()): Widget =
        HomeScreen({}, device, state, live, strings, theme, preview = true).build(wide = true, extra = extra)

    @Test
    fun heroShowsTheAliasAndReconnectingBesideTheFirmware() {
        val state = EarbudState(
            values = mapOf(
                Command.FIRMWARE_VERSION to Value.Text("1.2.3"),
                Command.BATTERY_LEFT to Value.Number(80),
            ),
        )
        val (canvas, _) = draw(home(state, live = false))
        val words = canvas.texts.map { it.first }
        assertTrue("My buds" in words, "the alias is the hero name: $words")
        assertTrue(words.any { it.contains("Reconnecting", ignoreCase = true) }, "reconnecting shows with firmware: $words")
    }

    @Test
    fun steppedBatteryShowsNoInventedPercentAndMissingBatteryReadsAsReading() {
        val stepped = EarbudState(values = mapOf(Command.BATTERY_LEFT to Value.Steps(3, 5)))
        val (canvas, _) = draw(home(stepped))
        assertTrue(canvas.texts.none { it.first.contains("60%") }, "no invented percent: ${canvas.texts}")

        val (empty, _) = draw(home(EarbudState()))
        assertTrue(empty.texts.any { it.first.contains("Reading", ignoreCase = true) }, "reading shows: ${empty.texts}")
    }

    @Test
    fun ancOffersThreeModesAndAnUnknownModeSelectsNothing() {
        val unknown = EarbudState(values = mapOf(Command.ANC_MODE to Value.Number(99)))
        val (canvas, clicks) = draw(home(unknown))
        val modes = clicks.filter { it.key.startsWith("preview_anc_") }
        assertEquals(3, modes.size, "off, cancelling, transparency: ${clicks.map { it.key }}")
        assertTrue(canvas.texts.any { it.first.equals("Unknown", ignoreCase = true) }, "unknown reads unknown: ${canvas.texts}")

        val cancelling = EarbudState(values = mapOf(Command.ANC_MODE to Value.Number(mode("anc"))))
        val (_, onClicks) = draw(home(cancelling))
        assertEquals(3, onClicks.count { it.key.startsWith("preview_anc_") })
    }

    @Test
    fun homeGroupsReachTheHomeWithoutDuplicatingNativeRows() {
        val groups = listOf(
            SettingGroup(
                "noise", SettingTab.HOME,
                listOf(
                    Setting.Choice("anc_scene", "adaptive", listOf("adaptive", "indoor")),
                    Setting.Level("transparency_strength", 2, 1, 3),
                    Setting.Toggle("game_mode", true),
                ),
            ),
            SettingGroup(
                "ai_matrix", SettingTab.HOME,
                listOf(Setting.Toggle("qcy_ai_anc", true)),
            ),
        )
        val changes = mutableListOf<SettingChange>()
        val call = RowCallbacks({ changes += it }, { _, _, _, run -> run() }, { _, _ -> }, { _, _, _, _, done -> done("") }, {}, { null }, {})
        // game_mode is native on the home, so its row is excluded; the rest stays.
        val panels = SettingRows(groups, SettingTab.HOME, SettingWords(strings), strings, theme, RowState(), call, setOf("game_mode")).panels()
        assertEquals(2, panels.size, "noise and ai_matrix panels")
        val state = EarbudState(values = mapOf(Command.ANC_MODE to Value.Number(mode("anc")), Command.GAME_MODE to Value.Switch(true)))
        val (canvas, clicks) = draw(home(state, extra = panels))
        assertTrue(clicks.none { it.key == "row_game_mode" }, "no duplicated game row")
        assertTrue(clicks.any { it.key == "group_ai_matrix" }, "the AI matrix heading is on the home")
        assertTrue(canvas.texts.any { it.first.contains("AI noise", ignoreCase = true) }, "matrix words draw: ${canvas.texts}")
    }

    @Test
    fun aToggleThatDemandsConfirmationConfirmsBeforeSending() {
        // edifier_ldac is a choice-confirm row in the shared data; as a toggle it must still confirm first.
        val groups = listOf(SettingGroup("noise", SettingTab.HOME, listOf(Setting.Toggle("edifier_ldac", false))))
        val changes = mutableListOf<SettingChange>()
        var confirmations = 0
        val call = RowCallbacks(
            change = { changes += it },
            confirm = { _, _, _, run -> confirmations++; run() },
            notice = { _, _ -> },
            askText = { _, _, _, _, done -> done("") },
            openUrl = {},
            pickFile = { null },
            changed = {},
        )
        val panels = SettingRows(groups, SettingTab.HOME, SettingWords(strings), strings, theme, RowState(), call).panels()
        val (_, clicks) = draw(Column(panels, 16f))
        clicks.first { it.key == "row_edifier_ldac" }.onClick()
        assertEquals(1, confirmations, "confirmation came first")
        assertEquals(listOf<SettingChange>(SettingChange.Toggle("edifier_ldac", true)), changes)
    }

    @Test
    fun eqGraphPressOnlySelectsAndDragChangesTheGain() {
        val selected = mutableListOf<Int>()
        val gains = mutableListOf<Pair<Int, Double>>()
        val graph = EqGraph(
            listOf(0.0, 0.0, 0.0), listOf("60", "1k", "8k"), 12, 12, 1.0, 0, true, "eqgraph",
            onSelect = { selected += it },
            onGain = { band, gain -> gains += band to gain },
        )
        val canvas = HomeCanvas()
        graph.place(Ctx(canvas, theme), 0f, 0f, 400f)
        graph.press(graph.x + graph.w - 20f, graph.y + 20f)
        assertEquals(listOf(2), selected)
        assertTrue(gains.isEmpty(), "a click alone changes no gain: $gains")
        graph.drag(graph.x + graph.w - 20f, graph.y + 20f)
        assertEquals(1, gains.size)
        assertEquals(2, gains[0].first, "the drag moves the pressed band")
    }

    @Test
    fun aLongNameKeepsItsCaretInsideTheField() {
        val name = "A very long profile name that goes on and on"
        val field = TextField(name, name.length, "", true, "field") {}
        val canvas = HomeCanvas()
        val ctx = Ctx(canvas, theme)
        field.place(ctx, 0f, 0f, 160f)
        field.draw(ctx)
        val drawnAt = canvas.texts.first { it.first == name }.second
        assertTrue(drawnAt < 10f, "the text scrolled so the caret is visible: $drawnAt")
    }

    @Test
    fun longButtonAndSegmentLabelsWrapInsteadOfTruncating() {
        val long = "Transparência adaptativa para ambientes muito barulhentos"
        val button = Button(long, "b") {}
        val canvas = HomeCanvas()
        val ctx = Ctx(canvas, theme)
        button.place(ctx, 0f, 0f, 90f)
        button.draw(ctx)
        assertTrue(button.h > 36f, "the button grew for wrapped lines: ${button.h}")
        assertTrue(canvas.texts.none { it.first.contains('…') }, "no ellipsis: ${canvas.texts}")
        assertEquals(long, canvas.texts.joinToString(" ") { it.first })

        val segmented = segmented("seg_", listOf(long, long), 0, perRow = 2) {}
        val canvas2 = HomeCanvas()
        val ctx2 = Ctx(canvas2, theme)
        segmented.place(ctx2, 0f, 0f, 180f)
        segmented.draw(ctx2)
        assertTrue(canvas2.texts.none { it.first.contains('…') }, "no ellipsis in segments: ${canvas2.texts}")
    }

    @Test
    fun labelWrapsAreKeyedByScale() {
        clearLabelWrapCache()
        val label = Label("one two three four five six", theme.body)
        val atOne = HomeCanvas(scale = 1f)
        label.place(Ctx(atOne, theme), 0f, 0f, 70f)
        val heightOne = label.h
        // A canvas whose letters measure wider (another scale's metrics) must not reuse the wrap.
        val wide = object : Canvas by HomeCanvas(scale = 2f) {
            override fun textWidth(text: String, font: Font) = text.length * font.size * 1.0f
        }
        val label2 = Label("one two three four five six", theme.body)
        label2.place(Ctx(wide, theme), 0f, 0f, 70f)
        assertTrue(label2.h > heightOne, "wider metrics, more lines: ${label2.h} vs $heightOne")
    }
}
