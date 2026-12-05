package tv.miqat.core

import kotlin.test.*

class WebOsReleaseTest {
    @Test fun versionsUseTheExistingNumericIpkOrdering() {
        assertEquals(1, WebOsRelease.compareVersions("0.2.28", "0.2.9"))
        assertEquals(0, WebOsRelease.compareVersions("1.0", "1.0.0.0"))
        assertEquals(-1, WebOsRelease.compareVersions("0.7.9", "0.7.20"))
        assertEquals(-1, WebOsRelease.compareVersions("0.7.9", "0.7.9.1"))
        assertNull(WebOsRelease.compareVersions("1.0-staging.1", "1.0"))
        assertNull(WebOsRelease.compareVersions("1.0", "100000000.0"))
        assertFalse(WebOsRelease.validVersion("0.7.9\n"))
        assertFalse(WebOsRelease.validVersion("٠.٧.٩"))
        assertFalse(WebOsRelease.validVersion("0..9"))
        assertFalse(WebOsRelease.validVersion("0.7."))
        assertFalse(WebOsRelease.validVersion("0.7.9.0.0"))
    }

    @Test fun stableMetadataRequiresTheMatchingLgAsset() {
        assertEquals("0.7.9", WebOsRelease.stableVersion("v0.7.9", "tv.miqat.webos_0.7.9_all.ipk"))
        assertNull(WebOsRelease.stableVersion("v0.7.9", "tv.miqat.webos_0.7.8_all.ipk"))
        assertNull(WebOsRelease.stableVersion("v0.7.9-staging.1", "tv.miqat.webos_0.7.9_all.ipk"))
        assertNull(WebOsRelease.stableVersion("v0.7.9", "https://outside.invalid/tv.miqat.webos_0.7.9_all.ipk"))
    }
}
