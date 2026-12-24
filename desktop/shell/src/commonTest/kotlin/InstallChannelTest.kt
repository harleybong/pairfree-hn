package io.github.omegadestroyer.pairfree.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InstallChannelTest {
    @Test
    fun packageIdentityAlwaysMeansStore() {
        val channel = InstallChannels.classify(true, "user", "C:\\Users\\Ana\\AppData\\Local\\Programs\\Sonin\\Sonin.exe")
        assertEquals(InstallChannel.MICROSOFT_STORE, channel)
        assertFalse(InstallChannels.canSelfUpdate(channel))
        assertFalse(InstallChannels.canCheckGitHub(channel))
    }

    @Test
    fun windowsAppsPathIsStoreFallback() {
        assertEquals(
            InstallChannel.MICROSOFT_STORE,
            InstallChannels.classify(false, null, "C:\\Program Files\\WindowsApps\\Sonin_3.0.3.0_x64__abc\\Sonin.exe"),
        )
    }

    @Test
    fun allUsersInstallKeepsGitHubCheckButNotSelfSwap() {
        val channel = InstallChannels.classify(false, "all", "C:\\Program Files\\Sonin\\Sonin.exe")
        assertEquals(InstallChannel.GITHUB_ALL_USERS, channel)
        assertTrue(InstallChannels.canCheckGitHub(channel))
        assertFalse(InstallChannels.canSelfUpdate(channel))
    }

    @Test
    fun legacyPerUserInstallStillSelfUpdates() {
        val channel = InstallChannels.classify(false, null, "C:\\Users\\Ana\\AppData\\Local\\Programs\\Sonin\\Sonin.exe")
        assertEquals(InstallChannel.GITHUB_PER_USER, channel)
        assertTrue(InstallChannels.canSelfUpdate(channel))
    }
}
