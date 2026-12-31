package io.github.omegadestroyer.pairfree.ui

/**
 * One battery icon for the tray, one per part as Perin does for its devices: the left earbud and the
 * right earbud each get their own icon with their own percentage, and the case gets one only where
 * Settings asks for it. Headphones and a speaker have the single icon. The drawing is plain RGBA made
 * here, in common code, so Windows turns it into tray icons and Linux into a StatusNotifier pixmap
 * from the same pixels, and a test can read them without a screen.
 */
enum class TrayBatteryPart { LEFT, RIGHT, CASE, SINGLE }

class TrayBatteryIcon(
    val part: TrayBatteryPart,
    /** The part's short name in the language in use ("Esquerdo"), for the tooltip. */
    val label: String,
    val percent: Int,
    val charging: Boolean,
    val size: Int,
    /** [size] x [size] pixels, row by row, four bytes each: red, green, blue, alpha. */
    val rgba: ByteArray,
) {
    /** The tooltip one icon carries: the part and its level, charging said where it is. */
    fun tip(deviceName: String, chargingWord: String): String =
        "$deviceName · $label $percent%" + if (charging) " · $chargingWord" else ""

    /** The same pixels as ARGB32 in network byte order, the StatusNotifierItem IconPixmap form. */
    fun argbBytes(): ByteArray {
        val out = ByteArray(rgba.size)
        for (i in rgba.indices step 4) {
            out[i] = rgba[i + 3]
            out[i + 1] = rgba[i]
            out[i + 2] = rgba[i + 1]
            out[i + 3] = rgba[i + 2]
        }
        return out
    }
}

/** Several part icons side by side as one image, for a tray that shows a single icon (Linux's). */
class TrayBatteryStrip(val width: Int, val height: Int, val rgba: ByteArray) {
    fun argbBytes(): ByteArray {
        val out = ByteArray(rgba.size)
        for (i in rgba.indices step 4) {
            out[i] = rgba[i + 3]
            out[i + 1] = rgba[i]
            out[i + 2] = rgba[i + 1]
            out[i + 3] = rgba[i + 2]
        }
        return out
    }
}

fun trayBatteryStrip(icons: List<TrayBatteryIcon>): TrayBatteryStrip? {
    if (icons.isEmpty()) return null
    val size = icons.first().size
    val gap = 2
    val width = icons.size * size + (icons.size - 1) * gap
    val rgba = ByteArray(width * size * 4)
    icons.forEachIndexed { index, icon ->
        val ox = index * (size + gap)
        for (y in 0 until size) {
            icon.rgba.copyInto(rgba, ((y * width) + ox) * 4, y * size * 4, (y + 1) * size * 4)
        }
    }
    return TrayBatteryStrip(width, size, rgba)
}

/**
 * Draws one part's icon at [size] pixels (32 by default, scaled down by the tray): a dark tile that
 * reads on a light or a dark taskbar, the part's letter, the percentage in large digits and a level
 * bar under it, red when low and with a bolt where the part is charging. [letter] is the part's
 * initial in the language in use (E/D/C, L/R/C, I/D/C); the single battery has none.
 */
fun renderTrayBatteryIcon(
    part: TrayBatteryPart,
    label: String,
    percent: Int,
    charging: Boolean,
    letter: Char?,
    size: Int = 32,
): TrayBatteryIcon {
    val level = percent.coerceIn(0, 100)
    val rgba = ByteArray(size * size * 4)
    fun set(x: Int, y: Int, argb: Int) {
        if (x !in 0 until size || y !in 0 until size) return
        val i = (y * size + x) * 4
        rgba[i] = (argb shr 16).toByte()
        rgba[i + 1] = (argb shr 8).toByte()
        rgba[i + 2] = argb.toByte()
        rgba[i + 3] = (argb ushr 24).toByte()
    }
    fun rect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        for (yy in y until y + h) for (xx in x until x + w) set(xx, yy, argb)
    }
    val scale = size / 32f
    fun px(v: Float): Int = (v * scale + 0.5f).toInt()

    // The tile: rounded corners left transparent, a hairline edge so it stands off a dark bar too.
    val tile = 0xFF20242C.toInt()
    val edge = 0xFF565F6E.toInt()
    for (y in 0 until size) {
        for (x in 0 until size) {
            val dx = maxOf(px(7f) - x, x - (size - 1 - px(7f)), 0)
            val dy = maxOf(px(7f) - y, y - (size - 1 - px(7f)), 0)
            val corner = dx * dx + dy * dy
            val radius = px(7f)
            when {
                corner > radius * radius -> Unit
                corner > (radius - maxOf(1, px(1f))) * (radius - maxOf(1, px(1f))) -> set(x, y, edge)
                x == 0 || y == 0 || x == size - 1 || y == size - 1 -> set(x, y, edge)
                else -> set(x, y, tile)
            }
        }
    }

    val ink = 0xFFFFFFFF.toInt()
    val accent = 0xFFFF7A1A.toInt()
    val levelColor = when {
        charging -> 0xFFFFC02E.toInt()
        level <= 20 -> 0xFFFF4D4D.toInt()
        level <= 35 -> 0xFFFFB02E.toInt()
        else -> 0xFF35D07F.toInt()
    }

    // The part's letter, small at the top left; the bolt at the top right where it charges.
    letter?.let { drawGlyph(::set, it, px(4f), px(3f), maxOf(1, px(1f)), accent) }
    if (charging) drawGlyph(::set, '⚡', size - px(4f) - glyphWidth('⚡') * maxOf(1, px(1f)), px(3f), maxOf(1, px(1f)), levelColor)

    // The percentage, as large as the tile allows: two digits at double size, three a touch smaller.
    val digits = level.toString()
    val digitScale = if (digits.length <= 2) maxOf(1, px(2f)) else maxOf(1, px(1.5f))
    val digitW = 4 * digitScale
    val gap = maxOf(1, px(2f))
    val totalW = digits.length * digitW + (digits.length - 1) * gap
    var dx = (size - totalW) / 2
    val dy = px(11f)
    for (digit in digits) {
        drawGlyph(::set, digit, dx, dy, digitScale, ink)
        dx += digitW + gap
    }

    // The level bar along the bottom, filled to the percentage.
    val barX = px(4f)
    val barW = size - px(8f)
    val barY = size - px(7f)
    val barH = maxOf(2, px(4f))
    rect(barX, barY, barW, barH, 0xFF3A404C.toInt())
    rect(barX, barY, barW * level / 100, barH, levelColor)

    return TrayBatteryIcon(part, label, level, charging, size, rgba)
}

private fun glyphWidth(c: Char): Int = GLYPHS[c]?.firstOrNull()?.length ?: 4

private fun drawGlyph(set: (Int, Int, Int) -> Unit, c: Char, ox: Int, oy: Int, scale: Int, argb: Int) {
    val rows = GLYPHS[c] ?: return
    rows.forEachIndexed { y, row ->
        row.forEachIndexed { x, pixel ->
            if (pixel == '#') {
                for (yy in 0 until scale) for (xx in 0 until scale) {
                    set(ox + x * scale + xx, oy + y * scale + yy, argb)
                }
            }
        }
    }
}

/** The 4x7 digits and the part letters the tray icons draw, row by row. */
private val GLYPHS: Map<Char, List<String>> = mapOf(
    '0' to listOf(".##.", "#..#", "#.##", "##.#", "#..#", "#..#", ".##."),
    '1' to listOf("..#.", ".##.", "..#.", "..#.", "..#.", "..#.", ".###"),
    '2' to listOf(".##.", "#..#", "...#", "..#.", ".#..", "#...", "####"),
    '3' to listOf("###.", "...#", "...#", ".##.", "...#", "...#", "###."),
    '4' to listOf("...#", "..##", ".#.#", "#..#", "####", "...#", "...#"),
    '5' to listOf("####", "#...", "###.", "...#", "...#", "#..#", ".##."),
    '6' to listOf(".##.", "#...", "#...", "###.", "#..#", "#..#", ".##."),
    '7' to listOf("####", "...#", "..#.", "..#.", ".#..", ".#..", ".#.."),
    '8' to listOf(".##.", "#..#", "#..#", ".##.", "#..#", "#..#", ".##."),
    '9' to listOf(".##.", "#..#", "#..#", ".###", "...#", "...#", ".##."),
    'E' to listOf("####", "#...", "#...", "###.", "#...", "#...", "####"),
    'D' to listOf("###.", "#..#", "#..#", "#..#", "#..#", "#..#", "###."),
    'C' to listOf(".###", "#...", "#...", "#...", "#...", "#...", ".###"),
    'L' to listOf("#...", "#...", "#...", "#...", "#...", "#...", "####"),
    'R' to listOf("###.", "#..#", "#..#", "###.", "#.#.", "#..#", "#..#"),
    'I' to listOf(".###", "..#.", "..#.", "..#.", "..#.", "..#.", ".###"),
    '⚡' to listOf("...#", "..#.", ".#..", "####", "..#.", ".#..", "#..."),
)
