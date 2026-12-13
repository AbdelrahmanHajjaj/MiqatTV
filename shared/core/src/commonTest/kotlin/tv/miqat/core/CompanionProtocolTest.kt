package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompanionProtocolTest {
    @Test
    fun onlyInputCommandsAcceptAValue() {
        assertTrue(CompanionProtocol.acceptsCommandValue("device.home", ""))
        assertFalse(CompanionProtocol.acceptsCommandValue("device.home", "hdmi1"))
        assertTrue(CompanionProtocol.acceptsCommandValue("device.inputs", "x".repeat(2048)))
        assertFalse(CompanionProtocol.acceptsCommandValue("device.inputs", "x".repeat(2049)))
    }

    @Test
    fun refreshesInventoryAfterExecutedOrWithdrawnCommands() {
        assertTrue(CompanionProtocol.refreshAfterCommand("accepted"))
        assertTrue(CompanionProtocol.refreshAfterCommand("unavailable"))
        assertFalse(CompanionProtocol.refreshAfterCommand("busy"))
        assertFalse(CompanionProtocol.refreshAfterCommand("uncertain"))
    }

    @Test
    fun additionalCommandIdsFollowThePublishedSyntax() {
        assertTrue(CompanionProtocol.validCommandId("device.home"))
        assertTrue(CompanionProtocol.validCommandId("future.open-panel"))
        assertTrue(CompanionProtocol.validCommandId("a.-"))
        for (invalid in listOf("", ".home", "device.", "future", "device.Home", "t-v.home", "a.b.c",
            "tv.h0me", "tv.\u00e9", "device.home\n")) {
            assertFalse(CompanionProtocol.validCommandId(invalid), invalid)
        }
    }

    @Test
    fun pendingGrantCompletionRequiresEvidenceOfTheCurrentProtocol() {
        val rules = CompanionProtocol
        assertTrue(rules.canCompletePendingGrant(2, true, rules.NO_VERSION, 2))
        assertTrue(rules.canCompletePendingGrant(2, true, 2, rules.NO_VERSION))
        assertFalse(rules.canCompletePendingGrant(2, false, 2, 2))
        assertFalse(rules.canCompletePendingGrant(2, true, rules.NO_VERSION, rules.NO_VERSION))
        assertFalse(rules.canCompletePendingGrant(2, true, rules.NO_VERSION, 1))
        assertFalse(rules.canCompletePendingGrant(2, true, 1, 2))
        assertFalse(rules.canCompletePendingGrant(2, true, 3, 2))
        assertFalse(rules.canCompletePendingGrant(1, true, 1, 1))
    }

    @Test
    fun remoteCompatibilityUsesTheAuthenticatedProtocol() {
        for (stop in listOf("radio.stop", "tests.cancel")) {
            assertTrue(CompanionProtocol.canUseAdvertisedStop(stop, 2, 2, 2))
            assertFalse(CompanionProtocol.canUseAdvertisedStop(stop, 2, 2, 1))
            assertFalse(CompanionProtocol.canUseAdvertisedStop(stop, 2, 1, 2))
            assertFalse(CompanionProtocol.canUseAdvertisedStop(stop, 2, 3, 2))
            assertFalse(CompanionProtocol.canUseAdvertisedStop(stop, 1, 1, 1))
        }
        assertFalse(CompanionProtocol.canUseAdvertisedStop("radio.play", 2, 2, 2))
        assertEquals(2, CompanionProtocol.remoteVersion(2, 2))
        assertEquals(1, CompanionProtocol.remoteVersion(2, 1))
        assertEquals(0, CompanionProtocol.remoteVersion(2, 0))
        assertEquals(0, CompanionProtocol.remoteVersion(2, 3))
        assertEquals(0, CompanionProtocol.remoteVersion(3, 1))
    }

    @Test
    fun onlyCurrentRoutesCanWrite() {
        assertTrue(CompanionProtocol.request(2, 2, "2", false).accepted)
        val wrongRoute = CompanionProtocol.request(2, 1, "2", false)
        assertFalse(wrongRoute.accepted)
        assertFalse(wrongRoute.mismatch)
        assertTrue(CompanionProtocol.request(2, 1, null, false).mismatch)
        assertTrue(CompanionProtocol.request(2, 3, "3", false).mismatch)
        val missing = CompanionProtocol.request(2, 2, null, false)
        assertFalse(missing.accepted)
        assertFalse(missing.mismatch)
    }

    @Test
    fun onlyTheOlderDeviceNeedsAnUpdate() {
        assertEquals("pairProtocolUpdate", CompanionProtocol.updateMessage(2, 1, localIsPhone = true))
        assertEquals("pairPhoneProtocolUpdate", CompanionProtocol.updateMessage(2, 3, localIsPhone = true))
        assertEquals("pairPhoneProtocolUpdate", CompanionProtocol.updateMessage(2, 1, localIsPhone = false))
        assertEquals("pairProtocolUpdate", CompanionProtocol.updateMessage(2, 3, localIsPhone = false))
    }

    @Test
    fun versionDiscoveryIsReadOnlyAndExplicit() {
        assertTrue(CompanionProtocol.request(2, 1, "2", true).accepted)
        assertTrue(CompanionProtocol.request(2, 1, null, true).mismatch)
        assertTrue(CompanionProtocol.response(2, null, 1).mismatch)
        assertEquals(1, CompanionProtocol.response(2, null, 1).advertised)
        assertFalse(CompanionProtocol.response(2, null, 2).accepted)
        assertFalse(CompanionProtocol.response(2, null, 0).mismatch)
        assertTrue(CompanionProtocol.response(2, "2", 0).accepted)
        assertTrue(CompanionProtocol.response(2, "3", 0).mismatch)
    }

    @Test
    fun malformedHeadersAreNotVersionMismatches() {
        for (version in listOf("0", "-2", "+2", "02", " 2", "2 ", "2.0", "2, 2", "1000")) {
            val request = CompanionProtocol.request(2, 2, version, false)
            val response = CompanionProtocol.response(2, version, 1)
            assertFalse(request.accepted, version)
            assertFalse(request.mismatch, version)
            assertFalse(response.accepted, version)
            assertFalse(response.mismatch, version)
        }
    }
}
