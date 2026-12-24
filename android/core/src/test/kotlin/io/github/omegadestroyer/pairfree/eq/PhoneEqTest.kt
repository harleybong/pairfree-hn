package io.github.omegadestroyer.pairfree.eq

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The phone-side equalizer: bands and presets, a curve kept per device, mapping onto a system equalizer's bands, and the HDMI limit. */
class PhoneEqTest {
    private class MemoryStore : TextStore {
        val texts = mutableMapOf<String, String>()
        override fun get(key: String): String? = texts[key]
        override fun put(key: String, value: String) {
            texts[key] = value
        }

        override fun remove(key: String) {
            texts.remove(key)
        }
    }

    @Test
    fun bandsPresetsAndClamping() {
        assertEquals(10, PhoneEq.BANDS_HZ.size)
        assertTrue(PhoneEq.PRESETS.all { it.gainsDb.size == PhoneEq.BANDS_HZ.size && it.builtIn })
        assertEquals(PhoneEq.FLAT, PhoneEq.PRESETS.first { it.name == "flat" }.gainsDb)
        // Out-of-range gains clamp, fractions step to half dB, missing bands are flat.
        assertEquals(listOf(12.0, -12.0, 1.5) + List(7) { 0.0 }, PhoneEq.clamp(listOf(30.0, -30.0, 1.4)))
        assertEquals(31, PhoneEq.bands(PhoneEq.FLAT).first().hz)
        assertEquals(16000, PhoneEq.bands(PhoneEq.FLAT).last().hz)
    }

    @Test
    fun onlyThePhonesBluetoothAudioIsShaped() {
        assertEquals(PhoneEqReach.APPLIES, PhoneEq.reach(PhoneEqRoute.BLUETOOTH))
        // A TV feeding a soundbar over HDMI ARC never passes through the phone.
        assertEquals(PhoneEqReach.HDMI_NOT_AFFECTED, PhoneEq.reach(PhoneEqRoute.HDMI_ARC))
        assertFalse(PhoneEq.reach(PhoneEqRoute.HDMI_ARC).applies)
        assertEquals(PhoneEqReach.WIRED_NOT_AFFECTED, PhoneEq.reach(PhoneEqRoute.WIRED))
        assertEquals(PhoneEqReach.ROUTE_UNKNOWN, PhoneEq.reach(PhoneEqRoute.UNKNOWN))
    }

    @Test
    fun aCurveMapsOntoTheSystemBandsInMillibels() {
        val bass = PhoneEq.PRESETS.first { it.name == "bass" }.gainsDb
        // A five-band system equalizer, Android's usual shape, with a ±15 dB range.
        val levels = PhoneEqMapping.millibels(bass, listOf(60, 230, 910, 3600, 14000), -15.0, 15.0)
        assertEquals(5, levels.size)
        assertTrue(levels[0] in 400..600, "the bass shelf reaches the lowest system band: $levels")
        assertEquals(0, levels[2])
        assertEquals(0, levels[4])
        // The system's own range wins over the curve.
        assertEquals(listOf(300), PhoneEqMapping.millibels(listOf(12.0) + List(9) { 0.0 }, listOf(31), -3.0, 3.0))
        // Between bands the gain interpolates; beyond the ends it holds.
        assertEquals(6.0, PhoneEqMapping.gainAt(bass, 20))
        assertEquals(0.0, PhoneEqMapping.gainAt(bass, 20000))
        val between = PhoneEqMapping.gainAt(bass, 90)
        assertTrue(between in 4.0..5.0, "between 62 and 125 Hz: $between")
    }

    @Test
    fun eachDeviceKeepsItsOwnCurveAndProfiles() {
        val store = PhoneEqStore(MemoryStore())
        val bar = "AA:BB:CC:DD:EE:01"
        val pk5 = "AA:BB:CC:DD:EE:02"
        assertEquals(PhoneEqSetting(), store.setting(bar))
        store.saveSetting(bar, PhoneEqSetting(enabled = true, profileId = "builtin:bass", gainsDb = PhoneEq.PRESETS[1].gainsDb))
        store.saveSetting(pk5, PhoneEqSetting(enabled = false, gainsDb = listOf(1.0) + List(9) { 0.0 }))
        assertTrue(store.setting(bar).enabled)
        assertEquals("builtin:bass", store.setting(bar).profileId)
        assertEquals(PhoneEq.PRESETS[1].gainsDb, store.setting(bar).appliedDb)
        // Off means flat is applied, whatever curve is kept.
        assertEquals(PhoneEq.FLAT, store.setting(pk5).appliedDb)
        assertEquals(1.0, store.setting(pk5).gainsDb.first())

        val saved = store.saveProfile(bar, PhoneEqProfile(PhoneEqProfile.USER + "mine", "mine", listOf(2.0) + List(9) { 0.0 }))
        assertEquals(PhoneEq.PRESETS.size + 1, store.profiles(bar).size)
        assertEquals(PhoneEq.PRESETS.size, store.profiles(pk5).size, "profiles do not leak between devices")
        store.saveProfile(bar, saved.copy(gainsDb = listOf(3.0) + List(9) { 0.0 }))
        assertEquals(3.0, store.profiles(bar).last().gainsDb.first(), "saving the same name replaces")
        store.deleteProfile(bar, saved.id)
        assertEquals(PhoneEq.PRESETS.size, store.profiles(bar).size)
        store.deleteProfile(bar, "builtin:bass")
        assertTrue(store.profiles(bar).any { it.id == "builtin:bass" }, "built-ins cannot be deleted")
    }

    @Test
    fun unreadableStoredTextIsAbsentNotACrash() {
        val memory = MemoryStore()
        memory.texts["phone_eq_setting_x"] = "not json"
        memory.texts["phone_eq_profiles_x"] = "{\"profiles\": 3}"
        val store = PhoneEqStore(memory)
        assertEquals(PhoneEqSetting(), store.setting("x"))
        assertEquals(PhoneEq.PRESETS, store.profiles("x"))
    }
}
