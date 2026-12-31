package io.github.omegadestroyer.pairfree.ui

import io.github.omegadestroyer.pairfree.shell.DeviceFormat
import io.github.omegadestroyer.pairfree.shell.PathCommand
import kotlin.math.min

/**
 * The format drawing of the Sonin 3.0 preview (previas-estilo/sonin.html,
 * the Windows hero, and sonin-notificacoes.html): the connected product drawn
 * by its format, stem buds in front of their case, stemless buds, an over-ear
 * headset or a speaker, in the look's graphite with the orange point where
 * the state lives. Coordinates are the preview's 270x168 box, scaled to fit
 * [boxHeight] and centred. A model whose format is unknown draws neutral
 * buds, never a wrong model.
 */
class FormatArt(private val format: DeviceFormat, private val boxHeight: Float) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = boxHeight

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        val scale = min(w / 270f, h / 168f)
        val ox = x + (w - 270f * scale) / 2f
        val oy = y + (h - 168f * scale) / 2f
        fun px(v: Float) = ox + v * scale
        fun py(v: Float) = oy + v * scale
        fun path(commands: List<PathCommand>, fill: Int?, stroke: Int?, strokeWidth: Float = 1.6f) =
            c.path(commands, ox, oy, scale, false, 270f * scale, fill, stroke, strokeWidth * scale)
        // The preview's own colours and gradients, fixed in both themes: the
        // case runs #2c313b to #1b1e24, a bud #3a404c to #22262e, strokes
        // #454c59 and #565f6e, the orange point on #15171c, shine #8b93a2.
        val caseTop = 0xFF2C313B.toInt()
        val caseBottom = 0xFF1B1E24.toInt()
        val budTop = 0xFF3A404C.toInt()
        val budBottom = 0xFF22262E.toInt()
        val caseEdge = 0xFF454C59.toInt()
        val budEdge = 0xFF565F6E.toInt()
        val inner = 0xFF15171C.toInt()
        val shine = 0xFF8B93A2.toInt()
        fun lerp(a: Int, b: Int, f: Float): Int {
            fun channel(shift: Int): Int {
                val av = (a shr shift) and 0xFF
                val bv = (b shr shift) and 0xFF
                return (av + (bv - av) * f + 0.5f).toInt().coerceIn(0, 255)
            }
            return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        // A vertical gradient in fine bands, clipped band by band: the canvas
        // has no gradient brush on either system.
        fun gradientBands(top: Float, bottom: Float, draw: (Int) -> Unit, topColor: Int, bottomColor: Int) {
            val colors = gradientColors(topColor, bottomColor) { a, b, f -> lerp(a, b, f) }
            val bandH = (bottom - top) / colors.size
            for (i in colors.indices) {
                c.pushClip(x, top + i * bandH, w, bandH + 1f)
                draw(colors[i])
                c.popClip()
            }
        }
        fun gradientRoundRect(rx: Float, ry: Float, rw: Float, rh: Float, radius: Float, topColor: Int, bottomColor: Int) {
            gradientBands(py(ry), py(ry + rh), { color ->
                c.fillRoundRect(px(rx), py(ry), rw * scale, rh * scale, radius * scale, color)
            }, topColor, bottomColor)
        }
        fun gradientPath(commands: List<PathCommand>, top: Float, bottom: Float, stroke: Int?) {
            gradientBands(py(top), py(bottom), { color -> path(commands, color, null) }, budTop, budBottom)
            if (stroke != null) path(commands, null, stroke)
        }
        when (format) {
            DeviceFormat.STEM_BUDS, DeviceFormat.NEUTRAL -> {
                // The case behind the buds, its lid line and its charge light.
                gradientRoundRect(35f, 52f, 200f, 104f, 34f, caseTop, caseBottom)
                c.strokeRoundRect(px(35f), py(52f), 200f * scale, 104f * scale, 34f * scale, caseEdge, 1.6f * scale)
                c.line(px(35f), py(86f), px(235f), py(86f), caseEdge, 1.6f * scale)
                c.fillCircle(px(135f), py(122f), 5f * scale, t.positive)
                if (format == DeviceFormat.STEM_BUDS) {
                    gradientPath(stemBud(mirror = false), 18f, 112f, budEdge)
                    gradientPath(stemBud(mirror = true), 18f, 112f, budEdge)
                    for (cx in listOf(81f, 189f)) {
                        c.fillCircle(px(cx), py(50f), 10f * scale, inner)
                        // The orange ring of the preview, 2.4 wide.
                        path(FormatArtArc.circle(cx, 50f, 10f), null, t.accent, 2.4f)
                    }
                    path(shine(mirror = false), null, shine, 2f)
                    path(shine(mirror = true), null, shine, 2f)
                } else {
                    for (cx in listOf(82f, 188f)) {
                        gradientPath(ellipse(cx, 52f, 30f, 34f), 18f, 86f, budEdge)
                        c.fillCircle(px(cx), py(52f), 10f * scale, inner)
                        path(FormatArtArc.circle(cx, 52f, 10f), null, t.accent, 2.4f)
                    }
                }
            }
            DeviceFormat.STEMLESS_BUDS -> {
                for (cx in listOf(82f, 188f)) {
                    gradientPath(ellipse(cx, 84f, 42f, 60f), 24f, 144f, budEdge)
                    c.fillCircle(px(cx), py(84f), 14f * scale, inner)
                    path(FormatArtArc.circle(cx, 84f, 14f), null, t.accent, 2.4f)
                    path(arc(cx, 84f, 30f, 44f, 200f, 290f), null, shine, 3f)
                }
            }
            DeviceFormat.HEADSET -> {
                path(arc(135f, 96f, 90f, 78f, 180f, 360f), null, budEdge, 16f)
                for (left in listOf(28f, 196f)) {
                    gradientRoundRect(left, 82f, 46f, 72f, 20f, budTop, budBottom)
                    c.strokeRoundRect(px(left), py(82f), 46f * scale, 72f * scale, 20f * scale, budEdge, 1.6f * scale)
                    c.fillCircle(px(left + 23f), py(118f), 9f * scale, inner)
                    path(FormatArtArc.circle(left + 23f, 118f, 9f), null, t.accent, 2.4f)
                }
            }
            DeviceFormat.SPEAKER -> {
                gradientRoundRect(75f, 14f, 120f, 140f, 30f, budTop, budBottom)
                c.strokeRoundRect(px(75f), py(14f), 120f * scale, 140f * scale, 30f * scale, budEdge, 1.6f * scale)
                path(ellipse(135f, 104f, 34f, 34f), null, shine, 5f)
                c.fillCircle(px(135f), py(104f), 13f * scale, t.accent)
                path(ellipse(135f, 44f, 10f, 10f), null, shine, 4f)
                c.fillCircle(px(135f), py(44f), 4f * scale, inner)
            }
        }
    }

    private companion object {
        // The identity drawing's paths and gradient bands never change: they are built once and
        // kept, instead of being rebuilt and re-lerped on every frame the home draws.
        private val stemBuds = listOf(buildStemBud(false), buildStemBud(true))
        private val shines = listOf(buildShine(false), buildShine(true))
        private val ellipses = HashMap<List<Float>, List<PathCommand>>()
        private val arcs = HashMap<List<Float>, List<PathCommand>>()
        private val gradients = HashMap<Pair<Int, Int>, List<Int>>()

        fun gradientColors(top: Int, bottom: Int, lerp: (Int, Int, Float) -> Int): List<Int> =
            gradients.getOrPut(top to bottom) { List(28) { lerp(top, bottom, (it + 0.5f) / 28) } }

        fun stemBud(mirror: Boolean): List<PathCommand> = stemBuds[if (mirror) 1 else 0]

        fun shine(mirror: Boolean): List<PathCommand> = shines[if (mirror) 1 else 0]

        /** One stem bud of the preview hero, mirrored for the right side. */
        private fun buildStemBud(mirror: Boolean): List<PathCommand> {
            fun x(v: Float) = if (mirror) 270f - v else v
            return listOf(
                PathCommand.MoveTo(x(82f), 18f),
                PathCommand.CubicTo(x(99f), 18f, x(109f), 31f, x(109f), 49f),
                PathCommand.CubicTo(x(109f), 62f, x(103f), 70f, x(95f), 76f),
                PathCommand.LineTo(x(90f), 110f),
                PathCommand.CubicTo(x(89f), 117f, x(80f), 118f, x(77f), 112f),
                PathCommand.LineTo(x(67f), 78f),
                PathCommand.CubicTo(x(59f), 71f, x(54f), 61f, x(54f), 49f),
                PathCommand.CubicTo(x(54f), 31f, x(66f), 18f, x(82f), 18f),
                PathCommand.Close,
            )
        }

        private fun buildShine(mirror: Boolean): List<PathCommand> {
            fun x(v: Float) = if (mirror) 270f - v else v
            return listOf(
                PathCommand.MoveTo(x(74f), 34f),
                PathCommand.CubicTo(x(78f), 29f, x(85f), 27f, x(91f), 30f),
            )
        }

        /** An ellipse as four cubic curves, kept by its measures. */
        fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): List<PathCommand> =
            ellipses.getOrPut(listOf(cx, cy, rx, ry)) { buildEllipse(cx, cy, rx, ry) }

        private fun buildEllipse(cx: Float, cy: Float, rx: Float, ry: Float): List<PathCommand> {
            val k = 0.5523f
            return listOf(
                PathCommand.MoveTo(cx - rx, cy),
                PathCommand.CubicTo(cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry),
                PathCommand.CubicTo(cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy),
                PathCommand.CubicTo(cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry),
                PathCommand.CubicTo(cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy),
                PathCommand.Close,
            )
        }

        /** An elliptical arc from [fromDeg] to [toDeg] (0 at the right, growing clockwise, y down), in cubic pieces, kept by its measures. */
        fun arc(cx: Float, cy: Float, rx: Float, ry: Float, fromDeg: Float, toDeg: Float): List<PathCommand> =
            arcs.getOrPut(listOf(cx, cy, rx, ry, fromDeg, toDeg)) { buildArc(cx, cy, rx, ry, fromDeg, toDeg) }

        private fun buildArc(cx: Float, cy: Float, rx: Float, ry: Float, fromDeg: Float, toDeg: Float): List<PathCommand> {
            val pieces = maxOf(1, ((toDeg - fromDeg) / 45f).toInt() + 1)
            val step = (toDeg - fromDeg) / pieces
            fun point(deg: Float): Pair<Float, Float> {
                val rad = deg * kotlin.math.PI.toFloat() / 180f
                return cx + rx * kotlin.math.cos(rad) to cy + ry * kotlin.math.sin(rad)
            }
            val out = mutableListOf<PathCommand>()
            val start = point(fromDeg)
            out += PathCommand.MoveTo(start.first, start.second)
            for (i in 0 until pieces) {
                val a0 = fromDeg + step * i
                val a1 = a0 + step
                val k = 4f / 3f * kotlin.math.tan((a1 - a0) * kotlin.math.PI.toFloat() / 720f)
                val (x0, y0) = point(a0)
                val (x1, y1) = point(a1)
                val r0 = a0 * kotlin.math.PI.toFloat() / 180f
                val r1 = a1 * kotlin.math.PI.toFloat() / 180f
                out += PathCommand.CubicTo(
                    x0 - k * rx * kotlin.math.sin(r0), y0 + k * ry * kotlin.math.cos(r0),
                    x1 + k * rx * kotlin.math.sin(r1), y1 - k * ry * kotlin.math.cos(r1),
                    x1, y1,
                )
            }
            return out
        }
    }
}

/** Sonin's mark of the preview: an orange rounded tile with the two buds in dark. */
class LogoMark(private val size: Float = 40f) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = size

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        val s = size / 24f
        c.fillRoundRect(x, y, size, size, 13f * size / 40f, t.accent)
        // The preview's logo paths, in its 24 box.
        c.path(BUD_PATHS[0], x, y, s, false, size, null, t.onAccent, 2.2f * s)
        c.path(BUD_PATHS[1], x, y, s, false, size, null, t.onAccent, 2.2f * s)
    }
}

/** The green presence dot of the preview, with its soft halo. */
class PresenceDot : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 16f

    override fun draw(ctx: Ctx) {
        val c = ctx.canvas
        val green = ctx.theme.positive
        c.fillCircle(x + 8f, y + h / 2f, 8f, ctx.theme.withAlpha(green, 0.15f))
        c.fillCircle(x + 8f, y + h / 2f, 4f, green)
    }
}

/** A side-menu glyph of the preview, drawn in [color]: earbuds, sound bars, devices, automation clock, settings gear. */
class NavIcon(private val kind: String, private val color: Int) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 19f

    override fun draw(ctx: Ctx) {
        val c = ctx.canvas
        val s = 19f / 24f
        fun path(commands: List<PathCommand>, fill: Int? = null) =
            c.path(commands, x, y, s, false, 19f, fill, if (fill == null) color else null, 2f * s)
        when (kind) {
            "earbuds" -> {
                path(BUD_PATHS[0])
                path(BUD_PATHS[1])
            }
            "profiles" -> {
                c.line(x + 5f * s, y + 20f * s, x + 5f * s, y + 10f * s, color, 2f * s)
                c.line(x + 12f * s, y + 20f * s, x + 12f * s, y + 4f * s, color, 2f * s)
                c.line(x + 19f * s, y + 20f * s, x + 19f * s, y + 13f * s, color, 2f * s)
            }
            "devices" -> {
                c.strokeRoundRect(x + 3f * s, y + 5f * s, 12f * s, 14f * s, 3f * s, color, 2f * s)
                c.strokeRoundRect(x + 13f * s, y + 9f * s, 8f * s, 10f * s, 2.5f * s, color, 2f * s)
            }
            "automation" -> {
                path(FormatArtArc.circle(12f, 12f, 8f))
                c.line(x + 12f * s, y + 8f * s, x + 12f * s, y + 12f * s, color, 2f * s)
                c.line(x + 12f * s, y + 12f * s, x + 15f * s, y + 14f * s, color, 2f * s)
            }
            else -> {
                // Settings: a ring with spokes, the preview's gear simplified to read at 19px.
                path(FormatArtArc.circle(12f, 12f, 3.2f))
                for (deg in listOf(0f, 60f, 120f, 180f, 240f, 300f)) {
                    val rad = deg * kotlin.math.PI.toFloat() / 180f
                    c.line(
                        x + (12f + 5.5f * kotlin.math.cos(rad)) * s, y + (12f + 5.5f * kotlin.math.sin(rad)) * s,
                        x + (12f + 9f * kotlin.math.cos(rad)) * s, y + (12f + 9f * kotlin.math.sin(rad)) * s,
                        color, 2f * s,
                    )
                }
            }
        }
    }
}

private object FormatArtArc {
    private val arcs = HashMap<List<Float>, List<PathCommand>>()
    private val circles = HashMap<List<Float>, List<PathCommand>>()

    fun arc(cx: Float, cy: Float, rx: Float, ry: Float, fromDeg: Float, toDeg: Float): List<PathCommand> =
        arcs.getOrPut(listOf(cx, cy, rx, ry, fromDeg, toDeg)) { buildArc(cx, cy, rx, ry, fromDeg, toDeg) }

    private fun buildArc(cx: Float, cy: Float, rx: Float, ry: Float, fromDeg: Float, toDeg: Float): List<PathCommand> {
        val pieces = maxOf(1, ((toDeg - fromDeg) / 45f).toInt() + 1)
        val step = (toDeg - fromDeg) / pieces
        fun point(deg: Float): Pair<Float, Float> {
            val rad = deg * kotlin.math.PI.toFloat() / 180f
            return cx + rx * kotlin.math.cos(rad) to cy + ry * kotlin.math.sin(rad)
        }
        val out = mutableListOf<PathCommand>()
        val start = point(fromDeg)
        out += PathCommand.MoveTo(start.first, start.second)
        for (i in 0 until pieces) {
            val a0 = fromDeg + step * i
            val a1 = a0 + step
            val k = 4f / 3f * kotlin.math.tan((a1 - a0) * kotlin.math.PI.toFloat() / 720f)
            val (x0, y0) = point(a0)
            val (x1, y1) = point(a1)
            val r0 = a0 * kotlin.math.PI.toFloat() / 180f
            val r1 = a1 * kotlin.math.PI.toFloat() / 180f
            out += PathCommand.CubicTo(
                x0 - k * rx * kotlin.math.sin(r0), y0 + k * ry * kotlin.math.cos(r0),
                x1 + k * rx * kotlin.math.sin(r1), y1 - k * ry * kotlin.math.cos(r1),
                x1, y1,
            )
        }
        return out
    }

    fun circle(cx: Float, cy: Float, r: Float): List<PathCommand> =
        circles.getOrPut(listOf(cx, cy, r)) { buildCircle(cx, cy, r) }

    private fun buildCircle(cx: Float, cy: Float, r: Float): List<PathCommand> {
        val k = 0.5523f * r
        return listOf(
            PathCommand.MoveTo(cx - r, cy),
            PathCommand.CubicTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r),
            PathCommand.CubicTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy),
            PathCommand.CubicTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r),
            PathCommand.CubicTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy),
            PathCommand.Close,
        )
    }
}

/** The preview's row icon: a 38px raised tile, radius 12, with an orange glyph. */
class IconTile(private val kind: String) : Widget() {
    override fun measure(ctx: Ctx, width: Float) = 38f

    override fun draw(ctx: Ctx) {
        val t = ctx.theme
        val c = ctx.canvas
        c.fillRoundRect(x, y, 38f, 38f, 12f, t.raised)
        val orange = t.softAccent
        val s = 20f / 24f
        val ox = x + 9f
        val oy = y + 9f
        fun path(commands: List<PathCommand>) = c.path(commands, ox, oy, s, false, 20f, null, orange, 2f * s)
        when (kind) {
            "anc" -> {
                path(FormatArtArc.arc(12f, 12f, 7f, 7f, 180f, 360f))
                path(FormatArtArc.arc(12f, 12f, 3.5f, 3.5f, 180f, 360f))
                c.fillCircle(ox + 12f * s, oy + 17f * s, 1.6f * s, orange)
            }
            "game" -> {
                for ((gx, top, bottom) in listOf(Triple(6f, 4f, 10f), Triple(12f, 4f, 7f), Triple(18f, 4f, 13f))) {
                    c.line(ox + gx * s, oy + top * s, ox + gx * s, oy + bottom * s, orange, 2f * s)
                    c.line(ox + gx * s, oy + (bottom + 4f) * s, ox + gx * s, oy + 20f * s, orange, 2f * s)
                }
            }
            else -> {
                c.strokeRoundRect(ox + 3f * s, oy + 6f * s, 13f * s, 12f * s, 3f * s, orange, 2f * s)
                path(
                    listOf(
                        PathCommand.MoveTo(16f, 10f),
                        PathCommand.LineTo(21f, 7f),
                        PathCommand.LineTo(21f, 17f),
                        PathCommand.LineTo(16f, 14f),
                    ),
                )
            }
        }
    }
}

/** The mark's two buds in their 24 box, built once: the logo and the side menu draw them every frame. */
private val BUD_PATHS: List<List<PathCommand>> = listOf(false, true).map { mirror ->
    fun px(v: Float) = if (mirror) 24f - v else v
    listOf(
        PathCommand.MoveTo(px(8f), 6f),
        PathCommand.CubicTo(px(10.2f), 6f, px(12f), 7.8f, px(12f), 10f),
        PathCommand.LineTo(px(12f), 15f),
        PathCommand.CubicTo(px(12f), 17.2f, px(10.2f), 19f, px(8f), 19f),
        PathCommand.CubicTo(px(5.8f), 19f, px(4f), 17.2f, px(4f), 15f),
        PathCommand.LineTo(px(4f), 10f),
        PathCommand.CubicTo(px(4f), 7.8f, px(5.8f), 6f, px(8f), 6f),
        PathCommand.Close,
    )
}
