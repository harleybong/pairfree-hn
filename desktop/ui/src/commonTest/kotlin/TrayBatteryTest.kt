package io.github.omegadestroyer.pairfree.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrayBatteryTest {
    private fun filledBarPixels(icon: TrayBatteryIcon): Int {
        // The level bar's row near the bottom, counting its coloured (non-track) pixels.
        val y = icon.size - 5
        var count = 0
        for (x in 0 until icon.size) {
            val i = (y * icon.size + x) * 4
            val r = icon.rgba[i].toInt() and 0xFF
            val g = icon.rgba[i + 1].toInt() and 0xFF
            val b = icon.rgba[i + 2].toInt() and 0xFF
            if (g > 150 || r > 200) count++
        }
        return count
    }

    @Test
    fun iconIsSquareRgbaWithTransparentCorners() {
        val icon = renderTrayBatteryIcon(TrayBatteryPart.LEFT, "Esquerdo", 82, charging = false, letter = 'E')
        assertEquals(32 * 32 * 4, icon.rgba.size)
        assertEquals(0, icon.rgba[3].toInt(), "the corner stays transparent")
        val centre = (16 * 32 + 16) * 4
        assertEquals(0xFF, icon.rgba[centre + 3].toInt() and 0xFF, "the tile is opaque")
        assertEquals("Fone · Esquerdo 82%", icon.tip("Fone", "carregando"))
    }

    @Test
    fun barFillsWithTheLevelAndChargingSaysSo() {
        val low = renderTrayBatteryIcon(TrayBatteryPart.RIGHT, "Direito", 10, charging = false, letter = 'D')
        val high = renderTrayBatteryIcon(TrayBatteryPart.RIGHT, "Direito", 90, charging = false, letter = 'D')
        assertTrue(filledBarPixels(high) > filledBarPixels(low), "90% fills more bar than 10%")
        val charging = renderTrayBatteryIcon(TrayBatteryPart.CASE, "Estojo", 50, charging = true, letter = 'E')
        assertEquals("Fone · Estojo 50% · carregando", charging.tip("Fone", "carregando"))
    }

    @Test
    fun argbIsTheSamePixelsInNetworkOrder() {
        val icon = renderTrayBatteryIcon(TrayBatteryPart.SINGLE, "Bateria", 100, charging = false, letter = null)
        val argb = icon.argbBytes()
        for (i in icon.rgba.indices step 4) {
            assertEquals(icon.rgba[i + 3], argb[i])
            assertEquals(icon.rgba[i], argb[i + 1])
            assertEquals(icon.rgba[i + 1], argb[i + 2])
            assertEquals(icon.rgba[i + 2], argb[i + 3])
        }
    }

    @Test
    fun stripCompositesPartsSideBySide() {
        val left = renderTrayBatteryIcon(TrayBatteryPart.LEFT, "Esquerdo", 80, false, 'E')
        val right = renderTrayBatteryIcon(TrayBatteryPart.RIGHT, "Direito", 70, false, 'D')
        val strip = assertNotNull(trayBatteryStrip(listOf(left, right)))
        assertEquals(32 * 2 + 2, strip.width)
        assertEquals(32, strip.height)
        assertEquals(strip.width * strip.height * 4, strip.rgba.size)
        assertNull(trayBatteryStrip(emptyList()))
    }

    @Test
    fun combinedIconReadsBothSidesAndTipNamesCase() {
        val icon = assertNotNull(renderCombinedTrayBatteryIcon(
            "QCY MeloBuds A30",
            listOf(
                TrayBatteryReading(TrayBatteryPart.LEFT, "Esquerdo", 100, false),
                TrayBatteryReading(TrayBatteryPart.RIGHT, "Direito", 100, false),
                TrayBatteryReading(TrayBatteryPart.CASE, "Estojo", 82, false),
            ),
            "carregando",
        ))
        assertEquals("100 · 100", icon.displayText)
        assertEquals("QCY MeloBuds A30 · Esquerdo 100% · Direito 100% · Estojo 82%", icon.tip("x", "y"))
        assertEquals(32 * 32 * 4, icon.rgba.size)
    }

    @Test
    fun refreshIsFastWhileWaitingAndSlowInTheTray() {
        assertEquals(1_000, adaptiveDeviceRefreshMs(windowVisible = true, windowShown = true, connected = false, released = false, hasDevice = true))
        assertEquals(3_000, adaptiveDeviceRefreshMs(windowVisible = true, windowShown = true, connected = true, released = false, hasDevice = true))
        assertEquals(4_000, adaptiveDeviceRefreshMs(windowVisible = false, windowShown = false, connected = false, released = true, hasDevice = true))
        assertEquals(10_000, adaptiveDeviceRefreshMs(windowVisible = false, windowShown = false, connected = true, released = false, hasDevice = true))
    }
}
