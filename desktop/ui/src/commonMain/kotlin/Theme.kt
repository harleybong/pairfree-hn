package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.shell.ArtRole
import io.github.omegadestroyer.pairfree.shell.DesktopLook
import io.github.omegadestroyer.pairfree.shell.DesktopPalette
import io.github.omegadestroyer.pairfree.shell.SystemTones
import io.github.omegadestroyer.pairfree.shell.Tone

/** A look as the toolkit draws by it: every colour of the palette in use as an ARGB number, and the shape and type tokens. */
class Theme(val look: DesktopLook, night: Boolean, tones: SystemTones) {
    private val p = look.palette(night)
    val background = tones.resolve(p.background)
    val panel = tones.resolve(p.panel)
    val raised = tones.resolve(p.raised)
    val hairline = tones.resolve(p.hairline)
    val text = tones.resolve(p.text)
    val secondaryText = tones.resolve(p.secondaryText)
    val label = tones.resolve(p.label)
    val accent = tones.resolve(p.accent)
    val onAccent = tones.resolve(p.onAccent)
    val destructive = tones.resolve(p.destructive)
    /** The live, connected state: the presence dot and the case's charge light. */
    val positive = 0xFF3DDC97.toInt()
    /** The accent softened for a glyph on a raised tile. */
    val softAccent = 0xFFFFB37A.toInt()
    val outline = tones.resolve(p.outline)
    val shadow = tones.resolve(p.shadow)
    val highlight = tones.resolve(p.highlight)
    private val artFill = tones.resolve(p.artFill)
    private val artAccent = tones.resolve(p.artAccent)

    val corner: Float get() = look.corner
    val smallCorner: Float get() = look.smallCorner

    /** The look's colour for a role of the device drawings (docs/LOOKS.md). */
    fun art(role: ArtRole): Int = when (role) {
        ArtRole.BACKGROUND -> background
        ArtRole.PANEL -> artFill
        ArtRole.RAISED -> raised
        ArtRole.HAIRLINE -> hairline
        ArtRole.INK -> text
        ArtRole.GUIDE -> label
        ArtRole.ACCENT -> artAccent
    }

    val body = Font(14f, mono = false)
    val small = Font(12f)
    val title = Font(21f, bold = true)
    val heading = Font(17f, bold = true)
    val bigNumber = Font(26f, bold = true)
    val labelFont = Font(11f, mono = true)

    /** [alpha] (0..1) of an opaque colour. */
    fun withAlpha(color: Int, alpha: Float): Int = ((alpha * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)
}

/**
 * The Sonin 3.0 preview's own palette (previas-estilo/sonin.html), for the new
 * interface on the computer: graphite with orange only on the live state. The
 * new layout always draws in it: dark graphite at night, the preview's light
 * graphite by day, and pure black at night when the OLED look is chosen, so
 * the choice is honoured here too and not only in the classic layout. The
 * classic layout keeps its look's colours; the shape follows the
 * preview too (card radius 20, small radius 12).
 */
fun previewLook(look: DesktopLook): DesktopLook {
    fun fixed(argb: Int) = Tone.Fixed(argb)
    fun palette(
        background: Int, panel: Int, raised: Int, line: Int, text: Int, muted: Int,
    ) = DesktopPalette(
        background = fixed(background),
        panel = fixed(panel),
        raised = fixed(raised),
        hairline = fixed(line),
        text = fixed(text),
        secondaryText = fixed(muted),
        label = fixed(muted),
        accent = fixed(0xFFFF7A1A.toInt()),
        onAccent = fixed(0xFF1A0E02.toInt()),
        destructive = fixed(0xFFFF5A5A.toInt()),
        outline = fixed(line),
        shadow = fixed(0xFF0E0F12.toInt()),
        highlight = fixed(raised),
        artFill = fixed(raised),
        artAccent = fixed(0xFFFF7A1A.toInt()),
    )
    val dark = if (look.id.contains("oled")) {
        // OLED: pure black behind, panels a breath above it, borders and inactive text still legible on black.
        palette(0xFF000000.toInt(), 0xFF0A0B0D.toInt(), 0xFF14161A.toInt(), 0xFF2A2E36.toInt(), 0xFFF2F3F5.toInt(), 0xFFB4BAC4.toInt())
    } else {
        palette(0xFF14161A.toInt(), 0xFF1D2026.toInt(), 0xFF242830.toInt(), 0xFF31363F.toInt(), 0xFFF2F3F5.toInt(), 0xFFA7ADB8.toInt())
    }
    val light = palette(0xFFF4F4F6.toInt(), 0xFFFFFFFF.toInt(), 0xFFECEEF2.toInt(), 0xFFDDE0E6.toInt(), 0xFF17191D.toInt(), 0xFF5C626D.toInt())
    return look.copy(
        dark = dark,
        light = light,
        corner = 20f,
        smallCorner = 12f,
        panelBorder = true,
        hairline = 1f,
        shadow = 0f,
        selectedFill = true,
    )
}
