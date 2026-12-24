package io.github.omegadestroyer.pairfree.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerCatalog
import io.github.omegadestroyer.pairfree.protocol.speakers.SpeakerKind
import io.github.omegadestroyer.pairfree.ui.theme.Look
import io.github.omegadestroyer.pairfree.ui.theme.PreviewArt

/**
 * The shape of the connected product, for its drawing (the Sonin 3.0 preview):
 * stem buds, stemless buds, an over-ear headset, a portable speaker and a
 * soundbar. [NEUTRAL] is a pair of buds with no stem claimed either way, for a
 * model whose shape the catalogue does not tell: a neutral drawing of the
 * kind, never a wrong model.
 */
enum class DeviceFormat { STEM_BUDS, STEMLESS_BUDS, HEADSET, SPEAKER, SOUNDBAR, NEUTRAL }

/**
 * The format of a product of [form] called [name]. Headphones and speakers come
 * from the model table's form. Earbuds have no stem field in the catalogue, so
 * only families whose shape is settled are named here, by their Bluetooth name;
 * anything else is [DeviceFormat.NEUTRAL] rather than a guess.
 */
fun deviceFormat(form: Form?, name: String): DeviceFormat = when {
    // A recognised speaker draws as what it is: the JBL Bar wide with its
    // subwoofer, the LG PK5 upright, never one generic box for both.
    SpeakerCatalog.fromName(name)?.kind == SpeakerKind.SOUNDBAR -> DeviceFormat.SOUNDBAR
    SpeakerCatalog.fromName(name)?.kind == SpeakerKind.PORTABLE -> DeviceFormat.SPEAKER
    form == Form.HEADPHONES -> DeviceFormat.HEADSET
    form == Form.SPEAKER -> DeviceFormat.SPEAKER
    else -> {
        val n = name.lowercase()
        when {
            // Stemless families. Galaxy Buds gained stems at the Buds3, so the
            // stem rule below is read first for those names.
            STEM_BUDS.any { it in n } -> DeviceFormat.STEM_BUDS
            STEMLESS_BUDS.any { it in n } -> DeviceFormat.STEMLESS_BUDS
            else -> DeviceFormat.NEUTRAL
        }
    }
}

/** The drawing of a recognised speaker, from its catalogued kind. */
fun speakerFormat(kind: SpeakerKind): DeviceFormat = when (kind) {
    SpeakerKind.SOUNDBAR -> DeviceFormat.SOUNDBAR
    SpeakerKind.PORTABLE -> DeviceFormat.SPEAKER
}

private val STEM_BUDS = listOf(
    "melobuds", "airpods", "buds3", "buds 3", "nothing ear", "ear (", "freebuds",
    "earfun air", "capsule3", "air3", "air4", "air5", "t13", "t21", "ht05",
)

private val STEMLESS_BUDS = listOf(
    "galaxy buds", "pixel buds", "wf-1000", "wf-c", "linkbuds", "quietcomfort earbuds",
    "qc earbuds", "jabra elite", "momentum true wireless", "eah-az", "buds pro",
    "buds2", "buds fe", "buds live", "soundcore liberty", "liberty 4", "space a40",
)

/**
 * The format drawing of the preview, in the look's colours: a graphite body, a
 * hairline edge and the orange point where the state lives. The stem buds stand
 * in front of their case, as the preview's hero has them.
 */
@Composable
fun DeviceFormatDrawing(format: DeviceFormat, modifier: Modifier = Modifier) {
    val c = Look.colors
    Canvas(modifier) {
        // The preview's drawing keeps its own graphite gradients and edge in
        // both themes; only the live points take the look's accent and green.
        drawDeviceFormat(
            format, PreviewArt.body, PreviewArt.caseEdge, c.accent, c.panel, c.positive,
            PreviewArt.shine, PreviewArt.inner,
        )
    }
}

/** The preview's case gradient, top to bottom. */
private fun caseBrush(top: Float, bottom: Float) =
    Brush.verticalGradient(listOf(PreviewArt.caseTop, PreviewArt.caseBottom), startY = top, endY = bottom)

/** The preview's bud gradient, corner to corner. */
private fun budBrush(from: Offset, to: Offset) =
    Brush.linearGradient(listOf(PreviewArt.budTop, PreviewArt.budBottom), start = from, end = to)

private fun DrawScope.drawDeviceFormat(format: DeviceFormat, body: Color, edge: Color, accent: Color, panel: Color, positive: Color, shine: Color, inner: Color) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = (w / 270f).coerceAtLeast(1f), cap = StrokeCap.Round)
    // The preview draws in a 270x168 box for the hero and 100x84 in the
    // notification; both are the same shapes scaled to the box given here.
    fun x(v: Float) = v / 270f * w
    fun y(v: Float) = v / 168f * h
    when (format) {
        DeviceFormat.STEM_BUDS, DeviceFormat.NEUTRAL -> {
            // The case behind the buds, its lid line and its charge light.
            drawRoundRect(caseBrush(y(52f), y(156f)), Offset(x(35f), y(52f)), Size(x(200f), y(104f)), androidx.compose.ui.geometry.CornerRadius(x(34f), y(34f)))
            drawRoundRect(edge, Offset(x(35f), y(52f)), Size(x(200f), y(104f)), androidx.compose.ui.geometry.CornerRadius(x(34f), y(34f)), style = stroke)
            drawLine(edge, Offset(x(35f), y(86f)), Offset(x(235f), y(86f)), stroke.width)
            drawCircle(positive, x(5f), Offset(x(135f), y(122f)))
            if (format == DeviceFormat.STEM_BUDS) {
                drawStemBud(body, edge, accent, inner, shine, mirror = false)
                drawStemBud(body, edge, accent, inner, shine, mirror = true)
            } else {
                drawNeutralBud(body, edge, accent, inner, shine, cx = 82f)
                drawNeutralBud(body, edge, accent, inner, shine, cx = 188f)
            }
        }
        DeviceFormat.STEMLESS_BUDS -> {
            for (cx in listOf(82f, 188f)) {
                drawOval(budBrush(Offset(x(cx - 42f), y(24f)), Offset(x(cx + 42f), y(144f))), Offset(x(cx - 42f), y(24f)), Size(x(84f), y(120f)))
                drawOval(edge, Offset(x(cx - 42f), y(24f)), Size(x(84f), y(120f)), style = stroke)
                drawCircle(accent, x(14f), Offset(x(cx), y(84f)))
                drawArc(
                    shine, -140f, 70f, false,
                    topLeft = Offset(x(cx - 30f), y(38f)), size = Size(x(60f), y(80f)), style = stroke,
                )
            }
        }
        DeviceFormat.HEADSET -> {
            drawArc(
                edge, 180f, 180f, false,
                topLeft = Offset(x(45f), y(18f)), size = Size(x(180f), y(150f)),
                style = Stroke(width = x(16f), cap = StrokeCap.Round),
            )
            for (left in listOf(28f, 196f)) {
                drawRoundRect(budBrush(Offset(x(left), y(82f)), Offset(x(left + 46f), y(154f))), Offset(x(left), y(82f)), Size(x(46f), y(72f)), androidx.compose.ui.geometry.CornerRadius(x(20f), y(20f)))
                drawRoundRect(edge, Offset(x(left), y(82f)), Size(x(46f), y(72f)), androidx.compose.ui.geometry.CornerRadius(x(20f), y(20f)), style = stroke)
                drawCircle(accent, x(9f), Offset(x(left + 23f), y(118f)))
            }
        }
        DeviceFormat.SPEAKER -> {
            drawRoundRect(caseBrush(y(14f), y(154f)), Offset(x(75f), y(14f)), Size(x(120f), y(140f)), androidx.compose.ui.geometry.CornerRadius(x(30f), y(30f)))
            drawRoundRect(edge, Offset(x(75f), y(14f)), Size(x(120f), y(140f)), androidx.compose.ui.geometry.CornerRadius(x(30f), y(30f)), style = stroke)
            drawCircle(edge, x(34f), Offset(x(135f), y(104f)), style = Stroke(width = x(5f)))
            drawCircle(accent, x(13f), Offset(x(135f), y(104f)))
            drawCircle(edge, x(10f), Offset(x(135f), y(44f)), style = Stroke(width = x(4f)))
            drawCircle(panel, x(4f), Offset(x(135f), y(44f)))
        }
        DeviceFormat.SOUNDBAR -> {
            // The bar itself, wide and low, its two drivers and centre light,
            // and the wireless subwoofer standing beside it.
            drawRoundRect(caseBrush(y(58f), y(110f)), Offset(x(14f), y(58f)), Size(x(186f), y(52f)), androidx.compose.ui.geometry.CornerRadius(x(26f), y(26f)))
            drawRoundRect(edge, Offset(x(14f), y(58f)), Size(x(186f), y(52f)), androidx.compose.ui.geometry.CornerRadius(x(26f), y(26f)), style = stroke)
            for (cx in listOf(52f, 162f)) {
                drawCircle(edge, x(15f), Offset(x(cx), y(84f)), style = Stroke(width = x(4f)))
                drawCircle(panel, x(6f), Offset(x(cx), y(84f)))
            }
            drawCircle(accent, x(5f), Offset(x(107f), y(84f)))
            drawRoundRect(caseBrush(y(34f), y(138f)), Offset(x(212f), y(34f)), Size(x(46f), y(104f)), androidx.compose.ui.geometry.CornerRadius(x(10f), y(10f)))
            drawRoundRect(edge, Offset(x(212f), y(34f)), Size(x(46f), y(104f)), androidx.compose.ui.geometry.CornerRadius(x(10f), y(10f)), style = stroke)
            drawCircle(edge, x(14f), Offset(x(235f), y(96f)), style = Stroke(width = x(4f)))
            drawCircle(accent, x(5f), Offset(x(235f), y(96f)))
        }
    }
}

/** One stem bud of the preview hero, mirrored for the right side. Coordinates are the preview's 270x168 box. */
private fun DrawScope.drawStemBud(body: Color, edge: Color, accent: Color, inner: Color, shine: Color, mirror: Boolean) {
    val w = size.width
    val h = size.height
    fun x(v: Float) = (if (mirror) 270f - v else v) / 270f * w
    fun y(v: Float) = v / 168f * h
    val path = Path().apply {
        moveTo(x(82f), y(18f))
        cubicTo(x(99f), y(18f), x(109f), y(31f), x(109f), y(49f))
        cubicTo(x(109f), y(62f), x(103f), y(70f), x(95f), y(76f))
        lineTo(x(90f), y(110f))
        cubicTo(x(89f), y(117f), x(80f), y(118f), x(77f), y(112f))
        lineTo(x(67f), y(78f))
        cubicTo(x(59f), y(71f), x(54f), y(61f), x(54f), y(49f))
        cubicTo(x(54f), y(31f), x(66f), y(18f), x(82f), y(18f))
        close()
    }
    drawPath(path, budBrush(Offset(x(54f), y(18f)), Offset(x(109f), y(112f))))
    drawPath(path, PreviewArt.budEdge, style = Stroke(width = (w / 270f).coerceAtLeast(1f), cap = StrokeCap.Round))
    drawCircle(inner, (w * 10f / 270f).coerceAtLeast(3f), Offset(x(81f), y(50f)))
    drawCircle(accent, (w * 10f / 270f).coerceAtLeast(3f), Offset(x(81f), y(50f)), style = Stroke(width = (w * 2.4f / 270f).coerceAtLeast(1.6f)))
    val shinePath = Path().apply {
        moveTo(x(74f), y(34f))
        cubicTo(x(78f), y(29f), x(85f), y(27f), x(91f), y(30f))
    }
    drawPath(shinePath, shine, style = Stroke(width = (w / 270f).coerceAtLeast(1f), cap = StrokeCap.Round))
}

private fun DrawScope.drawNeutralBud(body: Color, edge: Color, accent: Color, inner: Color, shine: Color, cx: Float) {
    val w = size.width
    val h = size.height
    fun x(v: Float) = v / 270f * w
    fun y(v: Float) = v / 168f * h
    drawCircle(budBrush(Offset(x(cx - 30f), y(22f)), Offset(x(cx + 30f), y(82f))), x(30f), Offset(x(cx), y(52f)))
    drawCircle(PreviewArt.budEdge, x(30f), Offset(x(cx), y(52f)), style = Stroke(width = (w / 270f).coerceAtLeast(1f)))
    drawCircle(inner, x(10f), Offset(x(cx), y(52f)))
    drawCircle(accent, x(10f), Offset(x(cx), y(52f)), style = Stroke(width = (w * 2.4f / 270f).coerceAtLeast(1.6f)))
    val shinePath = Path().apply {
        moveTo(x(cx - 8f), y(36f))
        cubicTo(x(cx - 4f), y(31f), x(cx + 3f), y(29f), x(cx + 9f), y(32f))
    }
    drawPath(shinePath, shine, style = Stroke(width = (w / 270f).coerceAtLeast(1f), cap = StrokeCap.Round))
}

/**
 * The same drawing as a bitmap for a notification's RemoteViews, which cannot
 * run Compose. Colours are passed in as ARGB so the caller tints it from the
 * chosen look, exactly as the notification's text is tinted.
 */
fun deviceFormatBitmap(format: DeviceFormat, widthPx: Int, heightPx: Int, body: Int, edge: Int, accent: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = body; style = Paint.Style.FILL }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = edge; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = (widthPx * 0.02f).coerceAtLeast(1.5f)
    }
    val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.FILL }
    // The notification preview's 100x84 box.
    fun x(v: Float) = v / 100f * widthPx
    fun y(v: Float) = v / 84f * heightPx
    when (format) {
        DeviceFormat.STEM_BUDS, DeviceFormat.NEUTRAL -> {
            for (mirror in listOf(false, true)) {
                fun mx(v: Float) = x(if (mirror) 100f - v else v)
                if (format == DeviceFormat.STEM_BUDS) {
                    val path = AndroidPath().apply {
                        moveTo(mx(30f), y(12f))
                        cubicTo(mx(39f), y(12f), mx(45f), y(19f), mx(45f), y(29f))
                        cubicTo(mx(45f), y(36f), mx(42f), y(41f), mx(37f), y(44f))
                        lineTo(mx(34f), y(68f))
                        cubicTo(mx(33.5f), y(72f), mx(28f), y(73f), mx(26f), y(69f))
                        lineTo(mx(20f), y(44f))
                        cubicTo(mx(16f), y(40f), mx(13f), y(35f), mx(13f), y(29f))
                        cubicTo(mx(13f), y(19f), mx(20f), y(12f), mx(30f), y(12f))
                        close()
                    }
                    canvas.drawPath(path, fill)
                    canvas.drawPath(path, line)
                    canvas.drawCircle(mx(29f), y(30f), x(5.5f), point)
                } else {
                    val cx = if (mirror) 70f else 30f
                    canvas.drawCircle(x(cx), y(36f), x(15f), fill)
                    canvas.drawCircle(x(cx), y(36f), x(15f), line)
                    canvas.drawCircle(x(cx), y(36f), x(5.5f), point)
                }
            }
        }
        DeviceFormat.STEMLESS_BUDS -> {
            for (cx in listOf(30f, 70f)) {
                canvas.drawOval(x(cx - 17f), y(21f), x(cx + 17f), y(63f), fill)
                canvas.drawOval(x(cx - 17f), y(21f), x(cx + 17f), y(63f), line)
                canvas.drawCircle(x(cx), y(42f), x(6f), point)
            }
        }
        DeviceFormat.HEADSET -> {
            val band = Paint(line).apply { strokeWidth = x(7f) }
            canvas.drawArc(x(20f), y(14f), x(80f), y(74f), 180f, 180f, false, band)
            for (left in listOf(12f, 70f)) {
                canvas.drawRoundRect(x(left), y(52f), x(left + 18f), y(80f), x(8f), y(8f), fill)
                canvas.drawRoundRect(x(left), y(52f), x(left + 18f), y(80f), x(8f), y(8f), line)
                canvas.drawCircle(x(left + 9f), y(66f), x(4.5f), point)
            }
        }
        DeviceFormat.SPEAKER -> {
            canvas.drawRoundRect(x(24f), y(10f), x(76f), y(74f), x(14f), y(14f), fill)
            canvas.drawRoundRect(x(24f), y(10f), x(76f), y(74f), x(14f), y(14f), line)
            canvas.drawCircle(x(50f), y(48f), x(15f), line)
            canvas.drawCircle(x(50f), y(48f), x(6f), point)
            canvas.drawCircle(x(50f), y(22f), x(4f), line)
        }
        DeviceFormat.SOUNDBAR -> {
            canvas.drawRoundRect(x(4f), y(30f), x(74f), y(56f), x(13f), y(13f), fill)
            canvas.drawRoundRect(x(4f), y(30f), x(74f), y(56f), x(13f), y(13f), line)
            canvas.drawCircle(x(20f), y(43f), x(6f), line)
            canvas.drawCircle(x(58f), y(43f), x(6f), line)
            canvas.drawCircle(x(39f), y(43f), x(2.5f), point)
            canvas.drawRoundRect(x(80f), y(18f), x(97f), y(70f), x(5f), y(5f), fill)
            canvas.drawRoundRect(x(80f), y(18f), x(97f), y(70f), x(5f), y(5f), line)
            canvas.drawCircle(x(88.5f), y(50f), x(5.5f), line)
            canvas.drawCircle(x(88.5f), y(50f), x(2.5f), point)
        }
    }
    return bitmap
}

/** The accent as the notification tints it, for callers holding Compose colours. */
internal fun Color.argb(): Int = toArgb()
