package sc.fawanews.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReleaseTest {
    @Test
    fun newerVersionIsHigherNumbersOnly() {
        assertTrue(isNewerVersion("1.0.11", "1.0.10"))
        assertTrue(isNewerVersion("v1.1.0", "1.0.10"))
        assertTrue(isNewerVersion("1.1.3", "1.1.2"))
        assertFalse(isNewerVersion("1.0.10", "1.0.10"))
        assertFalse(isNewerVersion("1.0.9", "1.0.10"))
    }

    @Test
    fun releaseApkSkipsDebugName() {
        val release = selectReleaseApk(
            tagName = "v1.0.11",
            assets = listOf(
                ReleaseAsset("app-debug.apk", "https://example.com/debug.apk"),
                ReleaseAsset("FawaNews-1.0.11.apk", "https://example.com/FawaNews-1.0.11.apk", sizeBytes = 4_200_000L),
            ),
            releaseNotes = "  Fixed playback freezes.  ",
        )
        assertEquals("1.0.11", release?.versionName)
        assertEquals("FawaNews-1.0.11.apk", release?.apkName)
        assertEquals("Fixed playback freezes.", release?.releaseNotes)
        assertEquals(4_200_000L, release?.apkSizeBytes)
    }

    @Test
    fun releaseApkPrefersClutchName() {
        val release = selectReleaseApk(
            tagName = "v1.1.0",
            assets = listOf(
                ReleaseAsset("notes.apk", "https://example.com/notes.apk"),
                ReleaseAsset("Clutch-1.1.0.apk", "https://example.com/Clutch-1.1.0.apk"),
            ),
        )
        assertEquals("Clutch-1.1.0.apk", release?.apkName)
    }

    @Test
    fun missingApkMeansNoUpdate() {
        assertNull(selectReleaseApk("v1.0.11", emptyList()))
    }

    @Test
    fun redirectUrlFallbackBuildsExpectedApkDownloadUrl() {
        val release = releaseFromRedirectUrl("https://github.com/d1same/fawanews/releases/tag/v1.1.3")
        assertEquals("1.1.3", release?.versionName)
        assertEquals("Clutch-1.1.3.apk", release?.apkName)
        assertEquals(
            "https://github.com/d1same/fawanews/releases/download/v1.1.3/Clutch-1.1.3.apk",
            release?.apkUrl,
        )
        assertNull(releaseFromRedirectUrl("https://github.com/d1same/fawanews/releases"))
    }

    @Test
    fun apkMagicHeaderValidatesZipSignature() {
        assertTrue(hasValidApkMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(hasValidApkMagic("<html>404</html>".toByteArray()))
        assertFalse(hasValidApkMagic(byteArrayOf(0x50, 0x4B)))
    }
}
