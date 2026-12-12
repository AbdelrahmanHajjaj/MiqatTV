package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallerAdbTest {
    @Test
    fun publicPackageVersionsUseTheStableOrStagingTag() {
        assertEquals("0.7.20", PublicReleaseVersion.fromTag("v0.7.20"))
        assertEquals("0.8.0", PublicReleaseVersion.fromTag("v0.8.0-staging.12"))
        for (invalid in listOf("0.8.0", "v0.8", "v0.8.0-staging.0", "v0.8.0-preview.1",
            "v0.8.0-staging.01", "v0.8.0-staging.1234", "v1000000.0.0")) {
            assertNull(PublicReleaseVersion.fromTag(invalid), invalid)
        }
    }

    @Test
    fun duplicateSerialInstallationSources() {
        val serial = "shared"
        val first = "first"
        val second = "second"
        val firstHost = "192.0.2.1"
        val secondHost = "192.0.2.2"
        val moved = "192.0.2.3"
        val legacy = AndroidPackageUpdate.Records(emptyMap(), emptyMap(), mapOf(firstHost to serial, secondHost to serial), true, null)
        val one = legacy.copy(serialsByPin = mapOf(first to serial), hostsByPin = mapOf(first to firstHost),
            serialsByHost = mapOf(secondHost to serial))
        val both = one.copy(serialsByPin = mapOf(first to serial, second to serial),
            hostsByPin = mapOf(first to firstHost, second to secondHost), serialsByHost = emptyMap(), hasCurrentPort = false)
        data class Case(val records: AndroidPackageUpdate.Records, val pin: String, val host: String,
            val expected: AndroidPackageUpdate.Source)
        val cases = listOf(
            Case(legacy, first, firstHost, AndroidPackageUpdate.Source.Legacy(firstHost)),
            Case(legacy.copy(serialsByHost = emptyMap(), hasCurrentPort = false), first, firstHost,
                AndroidPackageUpdate.Source.NewBinding),
            Case(one, first, firstHost, AndroidPackageUpdate.Source.Pairing(first)),
            Case(one, first, moved, AndroidPackageUpdate.Source.Pairing(first)),
            Case(legacy.copy(serialsByHost = mapOf(firstHost to serial)), "other", firstHost, AndroidPackageUpdate.Source.Legacy(firstHost)),
            Case(one, second, secondHost, AndroidPackageUpdate.Source.Legacy(secondHost)),
            Case(one, first, secondHost, AndroidPackageUpdate.Source.Pairing(first)),
            Case(one.copy(hostsByPin = mapOf(first to secondHost)), second, secondHost, AndroidPackageUpdate.Source.Legacy(secondHost)),
            Case(both, first, firstHost, AndroidPackageUpdate.Source.Pairing(first)),
            Case(both, second, secondHost, AndroidPackageUpdate.Source.Pairing(second)),
            Case(one.copy(serialsByHost = emptyMap(), hasCurrentPort = false), second, moved, AndroidPackageUpdate.Source.NewBinding),
            Case(both, "new", moved, AndroidPackageUpdate.Source.NewBinding),
            Case(legacy.copy(hasCurrentPort = false), "new", moved, AndroidPackageUpdate.Source.NewBinding),
            Case(one.copy(selectedPredecessor = first, hasCurrentPort = false), second, moved, AndroidPackageUpdate.Source.Pairing(first)),
            Case(both.copy(selectedPredecessor = second), "new", moved, AndroidPackageUpdate.Source.Pairing(second)),
            Case(both.copy(selectedPredecessor = "unknown"), "new", moved, AndroidPackageUpdate.Source.Conflict),
            Case(one.copy(serialsByHost = mapOf(secondHost to "different")), second, secondHost, AndroidPackageUpdate.Source.NewBinding),
        )
        for ((records, pin, host, expected) in cases) {
            assertEquals(expected, AndroidPackageUpdate.installationSource(records, pin, host, serial))
        }
        assertEquals(AndroidPackageUpdate.Source.Pairing(first), AndroidPackageUpdate.installationSource(
            one.copy(selectedPredecessor = first), second, firstHost, ""))
        assertEquals(AndroidPackageUpdate.Source.Pairing(first), AndroidPackageUpdate.installationSource(one, first, moved, ""))
        assertEquals(AndroidPackageUpdate.Source.Pairing(first), AndroidPackageUpdate.installationSource(
            one.copy(serialsByPin = mapOf(first to "")), first, moved, serial))
    }

    @Test
    fun selectedPredecessorUsesOnlyKnownSerialDifferences() {
        val old = "old"
        val host = "192.0.2.1"
        fun source(saved: String, observed: String, predecessor: String? = old) =
            AndroidPackageUpdate.installationSource(AndroidPackageUpdate.Records(mapOf(old to saved),
                mapOf(old to host), mapOf(host to ""), true, predecessor), "new", host, observed)
        assertEquals(AndroidPackageUpdate.Source.Pairing(old), source("", "visible"))
        assertEquals(AndroidPackageUpdate.Source.Pairing(old), source("visible", ""))
        assertEquals(AndroidPackageUpdate.Source.Pairing(old), source("", ""))
        assertEquals(AndroidPackageUpdate.Source.NewBinding, source("first", "second"))
        assertEquals(AndroidPackageUpdate.Source.NewBinding, source("", "", null))
        assertEquals(AndroidPackageUpdate.Source.Conflict, source("", "", "missing"))
    }

    @Test
    fun verifiedRepairOnlyRetiresAForgottenPredecessor() {
        val saved = setOf("selected", "other")
        assertNull(AndroidPackageUpdate.retiredPredecessor("other", "selected", saved))
        assertNull(AndroidPackageUpdate.retiredPredecessor("selected", "selected", saved))
        assertNull(AndroidPackageUpdate.retiredPredecessor(null, "selected", saved))
        assertEquals("forgotten", AndroidPackageUpdate.retiredPredecessor("forgotten", "selected", saved))
    }

    @Test
    fun aMovedLegacyInstallationRequiresOneSourceAndTwoUnclaimedAddresses() {
        val previous = "192.0.2.2"
        val current = "192.0.2.3"
        val other = "192.0.2.4"
        assertEquals(previous, AndroidPackageUpdate.movedLegacyInstallation(listOf(previous), setOf(other), current))
        assertNull(AndroidPackageUpdate.movedLegacyInstallation(emptyList(), emptySet(), current))
        assertNull(AndroidPackageUpdate.movedLegacyInstallation(listOf(previous, other), emptySet(), current))
        assertNull(AndroidPackageUpdate.movedLegacyInstallation(listOf(current), emptySet(), current))
        assertNull(AndroidPackageUpdate.movedLegacyInstallation(listOf(previous), setOf(previous), current))
        assertNull(AndroidPackageUpdate.movedLegacyInstallation(listOf(previous), setOf(current), current))
    }

    @Test
    fun pairedUpdateNeedsAnInstalledPackageAndANewerVersion() {
        assertFalse(AndroidPackageUpdate.available(0, 7))
        assertFalse(AndroidPackageUpdate.available(-1, 7))
        assertFalse(AndroidPackageUpdate.available(7, 0))
        assertFalse(AndroidPackageUpdate.available(7, 6))
        assertFalse(AndroidPackageUpdate.available(7, 7))
        assertTrue(AndroidPackageUpdate.available(7, 8))
        assertTrue(AndroidPackageUpdate.available(Long.MAX_VALUE - 1, Long.MAX_VALUE))
    }

    @Test
    fun oldPeerUsesUnsignedByteSumAndRejectsChangedPayload() {
        val bytes = byteArrayOf(0xff.toByte(), 0x80.toByte(), 0)
        val packet = AdbPacket(AdbCommand.WRITE, 7, 10, bytes)
        val frame = assertNotNull(InstallerAdb.encodeHeader(packet, InstallerAdb.legacyVersion))
        assertContentEquals(
            byteArrayOf(
                0x57, 0x52, 0x54, 0x45, 7, 0, 0, 0, 10, 0, 0, 0,
                3, 0, 0, 0, 0x7f, 1, 0, 0, 0xa8.toByte(), 0xad.toByte(), 0xab.toByte(), 0xba.toByte(),
            ),
            frame,
        )
        val header = assertNotNull(InstallerAdb.decodeHeader(frame, 4096))
        assertEquals(AdbCommand.WRITE, header.command)
        assertEquals(7, header.first)
        assertEquals(10, header.second)
        assertContentEquals(bytes, assertNotNull(InstallerAdb.decodePayload(header, bytes, InstallerAdb.legacyVersion)).payload)
        assertNull(InstallerAdb.decodePayload(header, byteArrayOf(0, 0, 0), InstallerAdb.legacyVersion))
        assertNull(InstallerAdb.decodePayload(header, byteArrayOf(0), InstallerAdb.currentVersion))
    }

    @Test
    fun badHeaderIsRejectedBeforePayloadAllocation() {
        val packet = AdbPacket(AdbCommand.WRITE, 1, 2, ByteArray(4097))
        val frame = assertNotNull(InstallerAdb.encodeHeader(packet, InstallerAdb.currentVersion))
        assertNull(InstallerAdb.decodeHeader(frame, 4096))
        val allowed = assertNotNull(InstallerAdb.decodeHeader(frame, 8192))
        assertEquals(0, allowed.checksum)
        assertNotNull(InstallerAdb.decodePayload(allowed, ByteArray(4097) { 1 }, InstallerAdb.currentVersion))
        assertNull(InstallerAdb.decodeHeader(frame.copyOf(22), 8192))
        val corrupted = frame.copyOf().also { it[20] = 0 }
        assertNull(InstallerAdb.decodeHeader(corrupted, 8192))
        val negative = frame.copyOf().also { it[15] = -1 }
        assertNull(InstallerAdb.decodeHeader(negative, 8192))
    }

    @Test
    fun registeredKeySignsAndNewKeyIsOfferedOnlyAfterSecondChallenge() {
        val handshake = ClassicAdbHandshake()
        assertEquals(AdbCommand.CONNECT, handshake.hello().command)
        assertEquals(AdbHandshakeAction.SIGN, handshake.receive(challenge()))
        assertEquals(AdbHandshakeAction.OFFER_KEY, handshake.receive(challenge()))
        assertEquals(AdbHandshakeAction.CONNECTED, handshake.receive(peer(InstallerAdb.currentVersion, 1024 * 1024)))
        assertEquals(InstallerAdb.currentVersion, handshake.version)
        assertEquals(InstallerAdb.maximumPayload, handshake.payloadLimit)
        assertEquals(AdbHandshakeAction.REJECT, handshake.receive(challenge()))

        val old = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.SIGN, old.receive(challenge()))
        assertEquals(AdbHandshakeAction.CONNECTED, old.receive(peer(InstallerAdb.legacyVersion, 4096)))
        assertEquals(InstallerAdb.legacyVersion, old.version)
        assertEquals(4096, old.payloadLimit)
    }

    @Test
    fun unapprovedConnectionAndUnexpectedProtocolStopTheHandshake() {
        val unsolicited = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.REJECT, unsolicited.receive(peer(InstallerAdb.currentVersion, 4096)))
        assertEquals(AdbHandshakeAction.REJECT, unsolicited.receive(challenge()))

        val shortToken = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.REJECT, shortToken.receive(AdbPacket(AdbCommand.AUTH, 1, 0, ByteArray(19))))

        val repeatedToken = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.SIGN, repeatedToken.receive(challenge()))
        assertEquals(AdbHandshakeAction.OFFER_KEY, repeatedToken.receive(challenge()))
        assertEquals(AdbHandshakeAction.REJECT, repeatedToken.receive(challenge()))

        val wireless = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.WIRELESS_REQUIRED, wireless.receive(
            AdbPacket(AdbCommand.START_TLS, InstallerAdb.legacyVersion, 0, byteArrayOf()),
        ))
        assertEquals(AdbHandshakeAction.REJECT, wireless.receive(challenge()))
    }

    @Test
    fun wirelessAcceptsConnectOnlyAfterStartTls() {
        val upgrade = AdbPacket(AdbCommand.START_TLS, InstallerAdb.legacyVersion, 0, byteArrayOf())
        val connected = peer(InstallerAdb.currentVersion, 8192)
        val wireless = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.WIRELESS_REQUIRED, wireless.receive(upgrade))
        assertEquals(AdbHandshakeAction.CONNECTED, wireless.receiveOverTls(connected))
        assertEquals(8192, wireless.payloadLimit)
        val plaintext = ClassicAdbHandshake()
        assertEquals(AdbHandshakeAction.WIRELESS_REQUIRED, plaintext.receive(upgrade))
        assertEquals(AdbHandshakeAction.REJECT, plaintext.receive(connected))
        assertEquals(AdbHandshakeAction.REJECT, plaintext.receiveOverTls(connected))
        assertEquals(AdbHandshakeAction.REJECT, ClassicAdbHandshake().receiveOverTls(connected))
    }


    @Test
    fun newPeerCanOmitHandshakeChecksumAndLegacyPeerCannotOmitBannerChecksum() {
        val auth = AdbPacket(AdbCommand.AUTH, 1, 0, ByteArray(20) { 4 })
        val modern = assertNotNull(InstallerAdb.encodeHeader(auth, InstallerAdb.currentVersion))
        val header = assertNotNull(InstallerAdb.decodeHeader(modern, 4096))
        assertNotNull(InstallerAdb.decodeHandshakePayload(header, auth.payload))

        val old = peer(InstallerAdb.legacyVersion, 4096)
        val skipped = assertNotNull(InstallerAdb.encodeHeader(old, InstallerAdb.currentVersion))
        assertNull(InstallerAdb.decodeHandshakePayload(
            assertNotNull(InstallerAdb.decodeHeader(skipped, 4096)), old.payload,
        ))
        val checked = assertNotNull(InstallerAdb.encodeHeader(old, InstallerAdb.legacyVersion))
        assertNotNull(InstallerAdb.decodeHandshakePayload(
            assertNotNull(InstallerAdb.decodeHeader(checked, 4096)), old.payload,
        ))
    }

    @Test
    fun uploadWaitsForReadyAndReturnsThePeersOutputAndClose() {
        val stream = ClassicAdbStream(5, 4096)
        val open = assertNotNull(stream.open("exec:example"))
        assertContentEquals("exec:example\u0000".encodeToByteArray(), open.payload)
        assertNull(stream.write(byteArrayOf(1)))
        fun reply(command: AdbCommand, payload: ByteArray = byteArrayOf()) = AdbPacket(command, 7, 5, payload)
        assertEquals(AdbStreamAction.OPENED, stream.receive(reply(AdbCommand.READY)))

        val sent = assertNotNull(stream.write(byteArrayOf(1, 2)))
        assertEquals(7, sent.second)
        assertNull(stream.write(byteArrayOf(3)))
        assertEquals(AdbStreamAction.OUTPUT, stream.receive(reply(AdbCommand.WRITE, byteArrayOf(10))))
        assertEquals(AdbCommand.READY, assertNotNull(stream.acknowledgeOutput()).command)
        assertNull(stream.write(byteArrayOf(3)))
        assertEquals(AdbStreamAction.ACKNOWLEDGED, stream.receive(reply(AdbCommand.READY)))
        assertNotNull(stream.write(byteArrayOf(3)))
        assertEquals(AdbStreamAction.ACKNOWLEDGED, stream.receive(reply(AdbCommand.READY)))
        assertEquals(AdbStreamAction.CLOSED, stream.receive(reply(AdbCommand.CLOSE)))
        assertEquals(7, assertNotNull(stream.close()).second)
        assertNull(stream.close())
    }

    @Test
    fun refusesUnsolicitedOrCrossStreamReplies() {
        val rejected = ClassicAdbStream(5, 4096)
        assertNotNull(rejected.open("exec:example"))
        assertEquals(AdbStreamAction.REFUSED, rejected.receive(AdbPacket(AdbCommand.CLOSE, 0, 5, byteArrayOf())))
        assertNull(rejected.write(byteArrayOf(1)))

        val wrongStream = ClassicAdbStream(5, 4096)
        assertNotNull(wrongStream.open("exec:example"))
        assertEquals(AdbStreamAction.OPENED, wrongStream.receive(AdbPacket(AdbCommand.READY, 7, 5, byteArrayOf())))
        assertEquals(AdbStreamAction.REJECT, wrongStream.receive(AdbPacket(AdbCommand.WRITE, 8, 5, byteArrayOf(1))))
        assertNull(wrongStream.write(byteArrayOf(1)))
    }

    private fun challenge() = AdbPacket(AdbCommand.AUTH, 1, 0, ByteArray(20))
    private fun peer(version: Int, limit: Int) =
        AdbPacket(AdbCommand.CONNECT, version, limit, "device::ro.product.device=tv;\u0000".encodeToByteArray())
}
