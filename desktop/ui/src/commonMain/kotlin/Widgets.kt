package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.shell.ArtDrawing
import kotlin.math.max
import kotlin.math.min

/** What a widget draws with and what the pointer is over. */
class Ctx(val canvas: Canvas, val theme: Theme, val hover: String? = null, val pressed: String? = null)

/**
 * The toolkit's widgets. A screen builds a tree of them from the current state each time it is drawn (cheap: a screen is some dozens of
 * widgets), the tree is laid out for the width it has and drawn, and its clickable widgets are kept to find what the pointer is over.
 * State that must outlive a frame (scroll, the pointer, a drag) lives in the app, never in a widget. The two big, slow-changing trees (the sidebar and a tab's
 * setting rows) are kept between frames by [DesktopApp] under a key of everything they were built from (the look, the strings, the state, the canvas's scale);
 * a widget therefore remembers its measure only for the last width it was asked, which is right as long as the tree is dropped when its key changes.
 */
abstract class Widget {
    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f

    private var measuredWidth = Float.NaN
    private var measuredHeight = 0f

    /** The height this widget takes at [width], measured once: a parent measures a child, then places it at the same width. */
    fun height(ctx: Ctx, width: Float): Float {
        if (width != measuredWidth) {
            measuredHeight = measure(ctx, width)
            measuredWidth = width
        }
        return measuredHeight
    }

    protected abstract fun measure(ctx: Ctx, width: Float): Float

    open fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        h = height(ctx, width)
    }

    abstract fun draw(ctx: Ctx)

    /** Moves this widget and its children down by [dy] after layout, without measuring them again. */
    open fun shift(dy: Float) {
        y += dy
    }

    /** Adds the clickable widgets here and under this one, back to front. */
    open fun collect(into: MutableList<Clickable>) {
        if (this is Clickable) into += this
    }

    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

/** A widget the pointer can press. [key] names it from one frame to the next. */
abstract class Clickable(val key: String, var enabled: Boolean = true, val onClick: () -> Unit) : Widget() {
    /** The pointer is down on this widget at ([px], [py]) and moves: a slider or a graph follows it. Called on the press too. */
    open fun drag(px: Float, py: Float) = Unit

    /** The pointer went down on this widget; by default the same as a move. */
    open fun press(px: Float, py: Float) = drag(px, py)
}

class Spacer(private val size: Float) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = size

    override fun draw(ctx: Ctx) = Unit
}

enum class Align { START, CENTER, END }

/** Text, wrapped to its width. */
class Label(
    private val text: String,
    private val font: Font? = null,
    private val color: Int? = null,
    private val align: Align = Align.START,
    private val caps: Boolean = false,
) : Widget() {
    private var lines: List<String> = emptyList()
    private var lineWidths: List<Float> = emptyList()
    private var linesWidth = Float.NaN

    private fun shown() = if (caps) text.uppercase() else text

    private fun wrap(ctx: Ctx, width: Float): Wrapped {
        val f = font ?: ctx.theme.body
        val shown = shown()
        val key = WrapKey(shown, f, width, align, ctx.canvas.scale)
        wraps.remove(key)?.let {
            wraps[key] = it
            return it
        }
        val out = mutableListOf<String>()
        for (paragraph in shown.split('\n')) {
            var line = ""
            for (word in paragraph.split(' ')) {
                // A single word wider than the label (a path, a long compound in
                // another language) breaks by characters instead of cutting off.
                var rest = word
                while (rest.isNotEmpty() && width > 0f && rest.length * f.size * 0.3f > width && ctx.canvas.textWidth(rest, f) > width) {
                    var cut = rest.length
                    while (cut > 1 && ctx.canvas.textWidth(rest.substring(0, cut), f) > width) cut--
                    if (line.isNotEmpty()) {
                        out += line
                        line = ""
                    }
                    out += rest.substring(0, cut)
                    rest = rest.substring(cut)
                }
                if (rest.isEmpty()) continue
                val tryLine = if (line.isEmpty()) rest else "$line $rest"
                if (line.isNotEmpty() && ctx.canvas.textWidth(tryLine, f) > width) {
                    out += line
                    line = rest
                } else {
                    line = tryLine
                }
            }
            out += line
        }
        // Only aligned lines need their width again when drawn; START lines draw from x.
        val widths = if (align == Align.START) emptyList() else out.map { ctx.canvas.textWidth(it, f) }
        val wrapped = Wrapped(out, widths)
        if (wraps.size >= 512) wraps.remove(wraps.keys.first())
        wraps[key] = wrapped
        return wrapped
    }

    private fun linesFor(ctx: Ctx, width: Float): List<String> {
        if (width != linesWidth) {
            val wrapped = wrap(ctx, width)
            lines = wrapped.lines
            lineWidths = wrapped.widths
            linesWidth = width
        }
        return lines
    }

    override fun measure(ctx: Ctx, width: Float): Float {
        val f = font ?: ctx.theme.body
        return linesFor(ctx, width).size * ctx.canvas.lineHeight(f)
    }

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        val f = font ?: ctx.theme.body
        h = linesFor(ctx, width).size * ctx.canvas.lineHeight(f)
    }

    override fun draw(ctx: Ctx) {
        val f = font ?: ctx.theme.body
        val c = color ?: ctx.theme.text
        val lh = ctx.canvas.lineHeight(f)
        for ((i, line) in lines.withIndex()) {
            val lx = when (align) {
                Align.START -> x
                Align.CENTER -> x + (w - lineWidths[i]) / 2f
                Align.END -> x + w - lineWidths[i]
            }
            ctx.canvas.text(line, lx, y + i * lh, f, c)
        }
    }

    private data class WrapKey(val text: String, val font: Font, val width: Float, val align: Align, val scale: Float)

    private data class Wrapped(val lines: List<String>, val widths: List<Float>)

    companion object {
        /** The same labels are built again on every frame; keep the wrapping, not just the width of each line. */
        private val wraps = LinkedHashMap<WrapKey, Wrapped>()

        internal fun clearWraps() = wraps.clear()
    }
}

/** Drops every kept label wrapping: the display scale changed, so widths measured at the old one must not be reused. */
internal fun clearLabelWrapCache() = Label.clearWraps()

/** Children one under the other, [gap] apart. */
class Column(private val children: List<Widget>, private val gap: Float = 8f) : Widget() {
    override fun measure(ctx: Ctx, width: Float): Float =
        children.sumOf { it.height(ctx, width).toDouble() }.toFloat() + gap * max(0, children.size - 1)

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        var cy = y
        var total = 0f
        for (c in children) {
            c.place(ctx, x, cy, width)
            cy += c.h + gap
            total += c.h
        }
        h = total + gap * max(0, children.size - 1)
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        children.forEach { it.shift(dy) }
    }

    override fun draw(ctx: Ctx) = children.forEach { it.draw(ctx) }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        children.forEach { it.collect(into) }
    }
}

/**
 * Children one under the other in exactly [totalHeight]: the spare room goes
 * before the child at [flexIndex], so a side menu's footer sits at the
 * bottom as the preview's does (margin-top: auto).
 */
class StretchColumn(
    private val children: List<Widget>,
    private val gap: Float = 8f,
    private val totalHeight: Float,
    private val flexIndex: Int,
) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = totalHeight

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        val heights = children.map { it.height(ctx, width) }
        val spare = max(0f, totalHeight - heights.sum() - gap * max(0, children.size - 1))
        var cy = y
        children.forEachIndexed { i, child ->
            if (i == flexIndex) cy += spare
            child.place(ctx, x, cy, width)
            cy += child.h + gap
        }
        h = totalHeight
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        children.forEach { it.shift(dy) }
    }

    override fun draw(ctx: Ctx) = children.forEach { it.draw(ctx) }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        children.forEach { it.collect(into) }
    }
}

/** Children side by side, sharing the width by [weights] (all alike when not given). */
class Row(
    private val children: List<Widget>,
    private val gap: Float = 8f,
    private val weights: List<Float>? = null,
    /** Grid cards share the tallest height, as the preview's grid stretches them. */
    private val stretch: Boolean = false,
) : Widget() {
    private fun widths(width: Float): List<Float> {
        val ws = weights ?: children.map { 1f }
        val free = width - gap * max(0, children.size - 1)
        val total = ws.sum().coerceAtLeast(0.0001f)
        return ws.map { free * it / total }
    }

    override fun measure(ctx: Ctx, width: Float): Float = widths(width).withIndex().maxOfOrNull { (i, cw) -> children[i].height(ctx, cw) } ?: 0f

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        var cx = x
        var tallest = 0f
        for ((i, cw) in widths(width).withIndex()) {
            val child = children[i]
            child.place(ctx, cx, y, cw)
            tallest = max(tallest, child.h)
            cx += cw + gap
        }
        h = tallest
        if (stretch) children.forEach { it.h = tallest }
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        children.forEach { it.shift(dy) }
    }

    override fun draw(ctx: Ctx) = children.forEach { it.draw(ctx) }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        children.forEach { it.collect(into) }
    }
}

/** Two widgets side by side when [width] allows (each at least [minEach] wide), else one above the other: a left and a right earbud's settings. */
class Beside(private val first: Widget, private val second: Widget, private val minEach: Float = 380f, private val gap: Float = 12f) : Widget() {
    private fun sideBySide(width: Float) = width >= 2 * minEach + gap

    override fun measure(ctx: Ctx, width: Float): Float =
        if (sideBySide(width)) {
            val each = (width - gap) / 2f
            max(first.height(ctx, each), second.height(ctx, each))
        } else {
            first.height(ctx, width) + gap + second.height(ctx, width)
        }

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        if (sideBySide(width)) {
            val each = (width - gap) / 2f
            first.place(ctx, x, y, each)
            second.place(ctx, x + each + gap, y, each)
            h = max(first.h, second.h)
        } else {
            first.place(ctx, x, y, width)
            second.place(ctx, x, y + first.h + gap, width)
            h = first.h + gap + second.h
        }
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        first.shift(dy)
        second.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        first.draw(ctx)
        second.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        first.collect(into)
        second.collect(into)
    }
}

/**
 * A raised area with the look's panel colour, its outline when the look has
 * one, and padding inside: [pad] all round, unless the preview's asymmetric
 * paddings are given ([padV] above and below, [padH] at the sides, [padTop]
 * and [padBottom] winning over [padV]).
 */
class Panel(
    private val child: Widget,
    private val pad: Float = 20f,
    private val padV: Float? = null,
    private val padH: Float? = null,
    private val padTop: Float? = null,
    private val padBottom: Float? = null,
) : Widget() {
    private val top get() = padTop ?: padV ?: pad
    private val bottom get() = padBottom ?: padV ?: pad
    private val side get() = padH ?: pad

    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, width - 2 * side) + top + bottom

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x + side, y + top, width - 2 * side)
        h = child.h + top + bottom
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val look = t.look
        if (look.shadow > 0f) ctx.canvas.fillRoundRect(x + look.shadow, y + look.shadow, w, h, t.corner, t.shadow)
        ctx.canvas.fillRoundRect(x, y, w, h, t.corner, t.panel)
        if (look.panelBorder) ctx.canvas.strokeRoundRect(x + 0.5f, y + 0.5f, w - 1f, h - 1f, t.corner, t.outline, look.hairline)
        child.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}


/**
 * [text] broken into lines that fit [width] in [font], by words and then by
 * characters for a word wider than the box: a long label in another language
 * wraps instead of truncating or leaking past its button, at any scale.
 */
internal fun wrapWords(c: Canvas, text: String, font: Font, width: Float): List<String> {
    val room = width.coerceAtLeast(1f)
    if (c.textWidth(text, font) <= room) return listOf(text)
    val out = mutableListOf<String>()
    var line = ""
    for (word in text.split(' ')) {
        var rest = word
        while (rest.isNotEmpty() && c.textWidth(rest, font) > room) {
            var cut = rest.length
            while (cut > 1 && c.textWidth(rest.substring(0, cut), font) > room) cut--
            if (line.isNotEmpty()) { out += line; line = "" }
            out += rest.substring(0, cut)
            rest = rest.substring(cut)
        }
        if (rest.isEmpty()) continue
        val tried = if (line.isEmpty()) rest else "$line $rest"
        if (line.isNotEmpty() && c.textWidth(tried, font) > room) { out += line; line = rest } else line = tried
    }
    if (line.isNotEmpty() || out.isEmpty()) out += line
    return out
}

/** [font] shrunk just enough for [text] to fit [width] on one line, never below [floor]; null when even the floor does not fit and wrapping must take over. */
internal fun shrunkFont(c: Canvas, text: String, font: Font, width: Float, floor: Float = 10f): Font? {
    val full = c.textWidth(text, font)
    if (full <= width) return font
    val size = font.size * width.coerceAtLeast(1f) / full
    return if (size >= floor) font.copy(size = size) else null
}

/** A push button: the accent one is the screen's main action. */
class Button(
    private val text: String,
    key: String,
    private val primary: Boolean = false,
    enabled: Boolean = true,
    /** The preview's chip: a pill with a hairline, orange when it is on. */
    private val chip: Boolean = false,
    onClick: () -> Unit,
) : Clickable(key, enabled, onClick) {
    override fun measure(ctx: Ctx, width: Float): Float {
        val base = if (chip) 34f else 36f
        val f = if (chip) Font(13f, bold = true) else ctx.theme.body
        val room = (width - 16f).coerceAtLeast(1f)
        if (shrunkFont(ctx.canvas, text, f, room) != null) return base
        val lines = wrapWords(ctx.canvas, text, f.copy(size = 10f), room).size
        return max(base, lines * ctx.canvas.lineHeight(f.copy(size = 10f)) + 12f)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val hot = enabled && ctx.hover == key
        val down = enabled && ctx.pressed == key
        val fill = when {
            primary && !enabled -> t.withAlpha(t.accent, 0.35f)
            primary -> if (down) t.withAlpha(t.accent, 0.8f) else t.accent
            down -> t.highlight
            hot -> t.highlight
            else -> t.raised
        }
        val c = ctx.canvas
        val radius = if (chip) h / 2f else t.smallCorner
        if (t.look.shadow > 0f && !down) c.fillRoundRect(x + t.look.shadow, y + t.look.shadow, w, h, radius, t.shadow)
        c.fillRoundRect(x, y, w, h, radius, fill)
        if (!primary) c.strokeRoundRect(x + 0.5f, y + 0.5f, w - 1f, h - 1f, radius, if (hot) t.accent else t.outline, t.look.hairline)
        val color = when {
            !enabled -> if (primary) t.text else t.secondaryText
            primary -> t.onAccent
            chip -> t.secondaryText
            else -> t.text
        }
        // A long label in another language shrinks to fit, then wraps: never cut off, never past the button.
        val base = if (chip) Font(13f, bold = true) else t.body
        val room = (w - 16f).coerceAtLeast(1f)
        val one = shrunkFont(c, text, base, room)
        if (one != null) {
            c.text(text, x + (w - c.textWidth(text, one)) / 2f, y + (h - c.lineHeight(one)) / 2f, one, color)
        } else {
            val f = base.copy(size = 10f)
            val lines = wrapWords(c, text, f, room)
            val lh = c.lineHeight(f)
            lines.forEachIndexed { i, line ->
                c.text(line, x + (w - c.textWidth(line, f)) / 2f, y + (h - lines.size * lh) / 2f + i * lh, f, color)
            }
        }
    }
}

/** One choice of a segmented control: the trough ([Trough]) is behind it, so it draws only what marks it. */
private class Choice(
    private val text: String,
    key: String,
    private val selected: Boolean,
    private val primary: Boolean,
    enabled: Boolean,
    /** The preview's segmented button: 13px, radius 10 inside a 4px trough. */
    private val preview: Boolean = false,
    onClick: () -> Unit,
) : Clickable(key, enabled, onClick) {
    override fun measure(ctx: Ctx, width: Float): Float {
        val base = when {
            preview -> 38f
            primary -> 40f
            else -> 34f
        }
        val f = if (preview) Font(13f, bold = true) else ctx.theme.body
        val room = (width - 12f).coerceAtLeast(1f)
        if (shrunkFont(ctx.canvas, text, f, room) != null) return base
        val lines = wrapWords(ctx.canvas, text, f.copy(size = 10f), room).size
        return max(base, lines * ctx.canvas.lineHeight(f.copy(size = 10f)) + 10f)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        val hot = enabled && ctx.hover == key
        val inset = if (preview) 4f else 3f
        val ix = x + inset
        val iy = y + inset
        val iw = w - 2 * inset
        val ih = h - 2 * inset
        val r = if (preview) 10f else max(2f, t.smallCorner - 2f)
        when {
            selected -> {
                c.fillRoundRect(ix, iy, iw, ih, r, if (primary) t.accent else if (t.look.selectedFill) t.highlight else t.panel)
                if (!primary) c.strokeRoundRect(ix + 0.75f, iy + 0.75f, iw - 1.5f, ih - 1.5f, r, t.accent, 1.5f)
            }
            hot -> c.fillRoundRect(ix, iy, iw, ih, r, t.highlight)
        }
        val color = when {
            !enabled -> t.secondaryText
            selected && primary -> t.onAccent
            selected -> t.accent
            else -> t.text
        }
        val base = if (preview) Font(13f, bold = true) else t.body
        val room = (w - 12f).coerceAtLeast(1f)
        val one = shrunkFont(c, text, base, room)
        if (one != null) {
            c.text(text, x + (w - c.textWidth(text, one)) / 2f, y + (h - c.lineHeight(one)) / 2f, one, color)
        } else {
            val f = base.copy(size = 10f)
            val lines = wrapWords(c, text, f, room)
            val lh = c.lineHeight(f)
            lines.forEachIndexed { i, line ->
                c.text(line, x + (w - c.textWidth(line, f)) / 2f, y + (h - lines.size * lh) / 2f + i * lh, f, color)
            }
        }
    }
}

/** The track a segmented control's choices sit in: one outlined, rounded bar, so they read as one control and not as separate buttons. */
private class Trough(private val child: Widget, private val preview: Boolean = false) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, width)

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x, y, width)
        h = child.h
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val radius = if (preview) 14f else t.smallCorner
        ctx.canvas.fillRoundRect(x, y, w, h, radius, t.raised)
        if (!preview) ctx.canvas.strokeRoundRect(x + 0.5f, y + 0.5f, w - 1f, h - 1f, radius, t.outline, t.look.hairline)
        child.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** Choices side by side, one of them selected: noise control's modes, a scene. Several rows when they do not fit one. */
fun segmented(prefix: String, items: List<String>, selected: Int?, primary: Boolean = true, perRow: Int = items.size, preview: Boolean = false, enabled: Boolean = true, disabled: Set<Int> = emptySet(), onSelect: (Int) -> Unit): Widget {
    // Rows of nearly equal length, so that seven choices at three a row are 3, 2 and 2 and not 3, 3 and 1.
    val lines = ((items.size + perRow.coerceAtLeast(1) - 1) / perRow.coerceAtLeast(1)).coerceAtLeast(1)
    val each = (items.size + lines - 1) / lines
    val rows = items.withIndex().chunked(each.coerceAtLeast(1)).map { chunk ->
        val cells = chunk.map { (i, text) -> Choice(text, "$prefix$i", i == selected, primary, enabled && i !in disabled, preview) { onSelect(i) } as Widget }
        Trough(Row(cells, gap = 0f), preview) as Widget
    }
    return Column(rows, gap = 6f)
}

/** A level as a bar: [fraction] 0..1, or null while unknown. */
class LevelBar(private val fraction: Float?, private val warnWhenLow: Boolean = false, private val barHeight: Float = 6f, private val previewTrack: Boolean = false) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = barHeight

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        ctx.canvas.fillRoundRect(x, y, w, h, h / 2f, if (previewTrack) t.hairline else t.raised)
        if (fraction != null) {
            val f = min(1f, max(0f, fraction))
            val low = warnWhenLow && fraction < 0.2f
            ctx.canvas.fillRoundRect(x, y, max(h, w * f), h, h / 2f, if (low) t.destructive else t.accent)
        }
    }
}

/** One bar per step, [level] of them filled, for earbuds that report a level in steps (fifths on the Space A40). */
class StepBar(private val level: Int, private val steps: Int) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 22f

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val gap = 4f
        val bw = (w - gap * (steps - 1)) / steps
        for (i in 0 until steps) ctx.canvas.fillRoundRect(x + i * (bw + gap), y, bw, h, 2f, if (i < level) t.accent else t.raised)
    }
}

/** A device drawing in the look's colours, as large as fits the [boxHeight] and centred. */
class ArtView(private val drawing: ArtDrawing?, private val boxHeight: Float, private val mirrored: Boolean = false) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = boxHeight

    override fun draw(ctx: Ctx) {
        val d = drawing ?: return
        val scale = min(w / d.width, h / d.height)
        val dw = d.width * scale
        val ox = x + (w - dw) / 2f
        val oy = y + (h - d.height * scale) / 2f
        for (p in d.paths) {
            ctx.canvas.path(p.commands, ox, oy, scale, mirrored, dw, p.fill?.let(ctx.theme::art), p.stroke?.let(ctx.theme::art), p.strokeWidth * scale)
        }
    }
}

/** Puts [child] at a fixed width, at the start. */
class Sized(private val child: Widget, private val width: Float) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, this.width)

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x, y, this.width)
        h = child.h
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) = child.draw(ctx)

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** Children laid over each other in the same box: the last is drawn on top. Used for a title line with a button at its end. */
class Stack(private val children: List<Widget>) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = children.maxOfOrNull { it.height(ctx, width) } ?: 0f

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        var tallest = 0f
        children.forEach {
            it.place(ctx, x, y, width)
            tallest = max(tallest, it.h)
        }
        h = tallest
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        children.forEach { it.shift(dy) }
    }

    override fun draw(ctx: Ctx) = children.forEach { it.draw(ctx) }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        children.forEach { it.collect(into) }
    }
}

/** A clickable card holding other widgets: an earbuds entry in the sidebar, a use profile. The selected one has the accent outline and fill. */
class Card(private val child: Widget, key: String, private val selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) : Clickable(key, enabled, onClick) {
    private val pad = 12f

    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, width - 2 * pad) + 2 * pad

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x + pad, y + pad, width - 2 * pad)
        h = child.h + 2 * pad
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val hot = enabled && ctx.hover == key
        ctx.canvas.fillRoundRect(x, y, w, h, t.corner, if (selected || hot) t.highlight else t.raised)
        ctx.canvas.strokeRoundRect(x + 0.5f, y + 0.5f, w - 1f, h - 1f, t.corner, if (selected) t.accent else t.outline, if (selected) 1.5f else t.look.hairline)
        child.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** [left] takes the width that [right] leaves, [right] a fixed [rightWidth]; both centred on the taller one's line. */
class Split(private val left: Widget, private val right: Widget, private val rightWidth: Float, private val gap: Float = 12f) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = max(left.height(ctx, width - rightWidth - gap), right.height(ctx, rightWidth))

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        val lw = width - rightWidth - gap
        left.place(ctx, x, y, lw)
        right.place(ctx, x + width - rightWidth, y, rightWidth)
        h = max(left.h, right.h)
        left.shift((h - left.h) / 2f)
        right.shift((h - right.h) / 2f)
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        left.shift(dy)
        right.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        left.draw(ctx)
        right.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        left.collect(into)
        right.collect(into)
    }
}

/** A switch's pill: on is the accent colour with the knob at the end. */
class SwitchMark(private val on: Boolean, private val enabled: Boolean = true) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 30f

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        // The preview's switch: 50x30, orange when on, a white knob either way.
        val track = if (on) t.accent else t.hairline
        c.fillRoundRect(x + w - 50f, y, 50f, h, 15f, if (enabled) track else t.withAlpha(track, 0.4f))
        c.fillCircle(x + w - (if (on) 15f else 35f), y + h / 2f, 12f, if (enabled) WHITE else t.label)
    }

    private companion object {
        val WHITE = 0xFFFFFFFF.toInt()
    }
}

/** A whole row that can be pressed, holding other widgets; the line under the pointer lights up. */
class Tappable(
    private val child: Widget,
    key: String,
    enabled: Boolean = true,
    private val padV: Float = 8f,
    private val padH: Float = 8f,
    onClick: () -> Unit,
) : Clickable(key, enabled, onClick) {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, width - 2 * padH) + 2 * padV

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x + padH, y + padV, width - 2 * padH)
        h = child.h + 2 * padV
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        if (enabled && ctx.hover == key) ctx.canvas.fillRoundRect(x, y, w, h, ctx.theme.smallCorner, ctx.theme.highlight)
        child.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** A fixed-width lead beside the rest: the preview's logo and row icon tiles, which never stretch. */
class LeadRow(
    private val lead: Widget,
    private val rest: Widget,
    private val leadWidth: Float,
    private val gap: Float = 12f,
) : Widget() {
    override fun measure(ctx: Ctx, width: Float) =
        max(lead.height(ctx, leadWidth), rest.height(ctx, max(1f, width - leadWidth - gap)))

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        lead.place(ctx, x, y, leadWidth)
        rest.place(ctx, x + leadWidth + gap, y, max(1f, width - leadWidth - gap))
        h = max(lead.h, rest.h)
        lead.shift((h - lead.h) / 2f)
        rest.shift((h - rest.h) / 2f)
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        lead.shift(dy)
        rest.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        lead.draw(ctx)
        rest.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        lead.collect(into)
        rest.collect(into)
    }
}

/** [child] at most [maxWidth] wide, centred in the width it is given: the preview's hero drawing. */
class Centered(private val child: Widget, private val maxWidth: Float) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, min(width, maxWidth))

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        val cw = min(width, maxWidth)
        child.place(ctx, x + (width - cw) / 2f, y, cw)
        h = child.h
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) = child.draw(ctx)

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** [child] inset by [left] and [right]: the preview's brand row inside the side menu. */
class Inset(private val child: Widget, private val left: Float, private val right: Float = left) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, max(1f, width - left - right))

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x + left, y, max(1f, width - left - right))
        h = child.h
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) = child.draw(ctx)

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}

/** A hairline between rows. */
class Divider : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 1f

    override fun draw(ctx: Ctx) = ctx.canvas.line(x, y + 0.5f, x + w, y + 0.5f, ctx.theme.hairline, 1f)
}

/**
 * A side-menu entry of the Sonin 3.0 preview: a glyph and a name, 42 tall,
 * radius 12, orange with dark text when it is the section shown, raised on
 * hover. The name shrinks to fit instead of cutting off.
 */
class NavItem(
    private val text: String,
    private val icon: String,
    key: String,
    private val selected: Boolean,
    onClick: () -> Unit,
) : Clickable(key, true, onClick) {
    override fun measure(ctx: Ctx, width: Float): Float {
        val room = (width - 12f - 19f - 12f - 8f).coerceAtLeast(1f)
        val f = Font(14f, bold = true)
        if (shrunkFont(ctx.canvas, text, f, room) != null) return 42f
        val lines = wrapWords(ctx.canvas, text, f.copy(size = 10f), room).size
        return max(42f, lines * ctx.canvas.lineHeight(f.copy(size = 10f)) + 12f)
    }

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        val hot = ctx.hover == key
        if (selected) c.fillRoundRect(x, y, w, h, 12f, t.accent)
        else if (hot) c.fillRoundRect(x, y, w, h, 12f, t.raised)
        val color = when {
            selected -> t.onAccent
            hot -> t.text
            else -> t.secondaryText
        }
        val glyph = NavIcon(icon, color)
        glyph.place(ctx, x + 12f, y + (h - 19f) / 2f, 19f)
        glyph.draw(ctx)
        val base = Font(14f, bold = true)
        val room = (w - 12f - 19f - 12f - 8f).coerceAtLeast(1f)
        val one = shrunkFont(c, text, base, room)
        if (one != null) {
            c.text(text, x + 12f + 19f + 12f, y + (h - c.lineHeight(one)) / 2f, one, color)
        } else {
            val f = base.copy(size = 10f)
            val lines = wrapWords(c, text, f, room)
            val lh = c.lineHeight(f)
            lines.forEachIndexed { i, line ->
                c.text(line, x + 12f + 19f + 12f, y + (h - lines.size * lh) / 2f + i * lh, f, color)
            }
        }
    }
}

/** A raised tile inside a card: the preview's battery cell (radius 16, padding 14). */
class Tile(private val child: Widget, private val pad: Float = 14f) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = child.height(ctx, width - 2 * pad) + 2 * pad

    override fun place(ctx: Ctx, x: Float, y: Float, width: Float) {
        this.x = x
        this.y = y
        w = width
        child.place(ctx, x + pad, y + pad, width - 2 * pad)
        h = child.h + 2 * pad
    }

    override fun shift(dy: Float) {
        super.shift(dy)
        child.shift(dy)
    }

    override fun draw(ctx: Ctx) {
        ctx.canvas.fillRoundRect(x, y, w, h, 16f, ctx.theme.raised)
        child.draw(ctx)
    }

    override fun collect(into: MutableList<Clickable>) {
        super.collect(into)
        child.collect(into)
    }
}
