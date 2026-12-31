@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.ui.TrayBatteryIcon
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.gdiplus.*
import platform.windows.HICON
import platform.windows.HICONVar

/**
 * Sonin's icon, the same as the Android launcher's (an orange earbud dot, an orange sound arc and a cream outer arc on graphite),
 * drawn at [size] pixels with GDI+: no image file is shipped for it.
 */
internal fun appIcon(size: Int): HICON? = memScoped {
    val bitmap = alloc<COpaquePointerVar>()
    GdipCreateBitmapFromScan0(size, size, 0, 0x26200A /* PixelFormat32bppARGB */, null, bitmap.ptr)
    val g = alloc<COpaquePointerVar>()
    GdipGetImageGraphicsContext(bitmap.value, g.ptr)
    GdipSetSmoothingMode(g.value, SmoothingModeAntiAlias)
    // The launcher icon is drawn on a 108 unit canvas whose middle 66 units show; this takes those.
    val unit = size / 66f
    GdipTranslateWorldTransform(g.value, -21f * unit, -21f * unit, MatrixOrderPrepend)
    GdipScaleWorldTransform(g.value, unit, unit, MatrixOrderPrepend)
    val back = alloc<COpaquePointerVar>()
    GdipCreateSolidFill(0xFF202124u, back.ptr)
    GdipFillRectangle(g.value, back.value, 21f, 21f, 66f, 66f)
    GdipDeleteBrush(back.value)
    val orange = 0xFFFF7A1Au
    val dot = alloc<COpaquePointerVar>()
    GdipCreateSolidFill(orange, dot.ptr)
    GdipFillEllipse(g.value, dot.value, 34f, 44f, 20f, 20f)
    GdipDeleteBrush(dot.value)
    // The launcher arc paths exactly: M56,38 A22 to M56,70 in orange and
    // M66,28 A36 to M66,80 in cream, stroke 6. Each arc's centre sits left of
    // its chord, at x 40.9 and 41.1, so the sweeps are about 93 degrees.
    val pen = alloc<COpaquePointerVar>()
    GdipCreatePen1(orange, 6f, UnitWorld, pen.ptr)
    GdipSetPenLineCap197819(pen.value, LineCapRound, LineCapRound, DashCapRound)
    GdipDrawArc(g.value, pen.value, 40.9f - 22f, 54f - 22f, 44f, 44f, -46.7f, 93.4f)
    GdipDeletePen(pen.value)
    val creamPen = alloc<COpaquePointerVar>()
    GdipCreatePen1(0xFFF5F2ECu, 6f, UnitWorld, creamPen.ptr)
    GdipSetPenLineCap197819(creamPen.value, LineCapRound, LineCapRound, DashCapRound)
    GdipDrawArc(g.value, creamPen.value, 41.1f - 36f, 54f - 36f, 72f, 72f, -46.3f, 92.6f)
    GdipDeletePen(creamPen.value)
    GdipDeleteGraphics(g.value)
    val icon = alloc<HICONVar>()
    GdipCreateHICONFromBitmap(bitmap.value, icon.ptr)
    GdipDisposeImage(bitmap.value)
    icon.value
}

/**
 * One battery part's tray icon at [size] pixels, from the pixels the shared app rendered
 * ([TrayBatteryIcon], the same drawing Linux puts in its StatusNotifier icon): the part's
 * letter, the percentage large on graphite, the level bar and the bolt while charging.
 * Scaled nearest-neighbour from the rendered tile, so no second drawing lives here.
 * The caller owns the returned icon and destroys it with DestroyIcon once the tray no
 * longer shows it.
 */
internal fun batteryTrayIcon(size: Int, icon: TrayBatteryIcon): HICON? {
    val px = size.coerceAtLeast(16)
    // GDI+'s 32bppARGB is B, G, R, A in memory; the shared tile is R, G, B, A.
    val bgra = ByteArray(px * px * 4)
    for (y in 0 until px) {
        val sy = y * icon.size / px
        for (x in 0 until px) {
            val sx = x * icon.size / px
            val from = (sy * icon.size + sx) * 4
            val to = (y * px + x) * 4
            bgra[to] = icon.rgba[from + 2]
            bgra[to + 1] = icon.rgba[from + 1]
            bgra[to + 2] = icon.rgba[from]
            bgra[to + 3] = icon.rgba[from + 3]
        }
    }
    // The bitmap reads the pinned buffer, so the HICON is made and the bitmap disposed
    // before the pin is released.
    return bgra.usePinned { pinned ->
        memScoped {
            val bitmap = alloc<COpaquePointerVar>()
            GdipCreateBitmapFromScan0(px, px, px * 4, 0x26200A /* PixelFormat32bppARGB */, pinned.addressOf(0).reinterpret(), bitmap.ptr)
            val handle = alloc<HICONVar>()
            GdipCreateHICONFromBitmap(bitmap.value, handle.ptr)
            GdipDisposeImage(bitmap.value)
            handle.value
        }
    }
}
