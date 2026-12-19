package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LgGuidePassphraseTest {
    @Test fun onlyTheSamePairingAndSshIdentityCanRetry() {
        val guide = LgGuidePassphrase()
        for ((pairing, key) in listOf("other" to "host", "tv" to "other", null to "host", "tv" to null)) {
            guide.connected("tv", "host", "fixture", remember = false)
            assertEquals("fixture", guide.forConnection("tv", "host", "", null))
            assertEquals("", guide.forConnection(pairing, key, "", null))
            assertEquals("", guide.forConnection("tv", "host", "", null))
        }
        guide.connected("tv", "host", "fixture", remember = false)
        guide.clear()
        assertEquals("", guide.forConnection("tv", "host", "", null))
    }

    @Test fun manualSetupAndRememberUseTheirOwnSources() {
        val guide = LgGuidePassphrase()
        guide.connected(null, "host", "fixture", remember = false)
        assertEquals("", guide.forConnection(null, "host", "", null))
        guide.connected("tv", "host", "fixture", remember = true)
        assertEquals("", guide.forConnection("tv", "host", "", null))
        assertEquals("stored", guide.forConnection("tv", "host", "", "stored"))
        assertEquals("edited", guide.forConnection("tv", "host", "edited", "stored"))
    }
}
