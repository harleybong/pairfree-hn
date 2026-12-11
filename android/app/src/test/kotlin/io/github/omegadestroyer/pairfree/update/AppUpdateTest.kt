package io.github.omegadestroyer.pairfree.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Android update check's reading of GitHub's latest release, and its version comparison. */
class AppUpdateTest {
    @Test fun theLatestReleaseNamesItsAndroidPackage() {
        val release = AppUpdates.parseLatest(
            """
            {
              "tag_name": "v1.1.0",
              "body": "What changed.",
              "assets": [
                {"name": "PairFree.exe", "browser_download_url": "https://example.invalid/PairFree.exe"},
                {"name": "pairfreehn-v1.1.0.apk", "browser_download_url": "https://example.invalid/pairfreehn-v1.1.0.apk"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals("1.1.0", release?.version)
        assertEquals("What changed.", release?.notes)
        assertEquals("pairfreehn-v1.1.0.apk", release?.apkName)
        assertEquals("https://example.invalid/pairfreehn-v1.1.0.apk", release?.apkUrl)
    }

    @Test fun aReleaseWithoutTheAndroidPackageStillReads() {
        val release = AppUpdates.parseLatest(
            """{"tag_name":"v1.1.0","body":null,"assets":[]}""",
        )

        assertEquals("1.1.0", release?.version)
        assertEquals("", release?.notes)
        assertNull(release?.apkName)
        assertNull(release?.apkUrl)
    }

    @Test fun anAnswerThatIsNotAReleaseDoesNotRead() {
        assertNull(AppUpdates.parseLatest("not json"))
        assertNull(AppUpdates.parseLatest("""{"tag_name":"nightly","assets":[]}"""))
        assertNull(AppUpdates.parseLatest("""{"assets":[]}"""))
    }

    @Test fun versionsCompareByNumber() {
        assertTrue(AppUpdates.isNewer("1.1.0", "1.0.1"))
        assertTrue(AppUpdates.isNewer("1.10.0", "1.9.9"))
        assertTrue(AppUpdates.isNewer("2.0.0", "1.99.99"))
        assertFalse(AppUpdates.isNewer("1.0.1", "1.0.1"))
        assertFalse(AppUpdates.isNewer("1.0.0", "1.0.1"))
        assertFalse(AppUpdates.isNewer("1.1.0", "1.1.0-dev"))
        assertFalse(AppUpdates.isNewer("nightly", "1.0.1"))
    }
}
