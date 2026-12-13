@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
class CompanionProtocolMatch(val advertised: Int, val accepted: Boolean, val mismatch: Boolean)

@JsExport
object CompanionProtocol {
    const val HEADER = "Miqat-Protocol"
    const val MISMATCH_STATUS = 409
    const val MISMATCH_ERROR = "protocol-mismatch"
    const val LEGACY_VERSION = 1
    const val NO_VERSION = 0
    private const val MAX_COMMAND_VALUE_LENGTH = 2048
    private const val MAX_VERSION = 999

    fun validCommandId(id: String): Boolean {
        val dot = id.indexOf('.')
        if (dot <= 0 || dot == id.lastIndex) return false
        return id.substring(0, dot).all { it in 'a'..'z' } &&
            id.substring(dot + 1).all { it in 'a'..'z' || it == '-' }
    }

    fun refreshAfterCommand(status: String): Boolean = status == "accepted" || status == "unavailable"

    fun isStopCommand(command: String): Boolean = command == "radio.stop" || command == "tests.cancel"

    fun canUseAdvertisedStop(command: String, local: Int, authenticated: Int, advertised: Int): Boolean =
        isStopCommand(command) && local in (LEGACY_VERSION + 1)..MAX_VERSION && authenticated == local && advertised == local

    fun acceptsCommandValue(command: String, value: String): Boolean =
        value.length <= MAX_COMMAND_VALUE_LENGTH && (command == "device.inputs" || value.isEmpty())

    fun canCompletePendingGrant(local: Int, pending: Boolean, scannedVersion: Int, issuedVersion: Int): Boolean {
        val version = if (scannedVersion == NO_VERSION) issuedVersion else scannedVersion
        return pending && local > LEGACY_VERSION && local <= MAX_VERSION && version == local
    }

    fun remoteVersion(local: Int, authenticatedPeer: Int): Int = when {
        authenticatedPeer == local && local in 1..MAX_VERSION -> local
        local == 2 && authenticatedPeer == LEGACY_VERSION -> LEGACY_VERSION
        else -> NO_VERSION
    }

    fun request(local: Int, route: Int, declared: String?, discoverVersion: Boolean): CompanionProtocolMatch {
        val advertised = if (declared == null && route == LEGACY_VERSION) LEGACY_VERSION else parse(declared)
        val compatibleRoute = route == local || discoverVersion && route == LEGACY_VERSION
        return match(local, advertised, compatibleRoute)
    }

    fun response(local: Int, declared: String?, legacyIdentity: Int): CompanionProtocolMatch {
        val advertised = if (declared == null && legacyIdentity == LEGACY_VERSION) LEGACY_VERSION else parse(declared)
        return match(local, advertised, true)
    }

    fun updateMessage(local: Int, peer: Int, localIsPhone: Boolean): String {
        val updatePhone = if (peer > local) localIsPhone else !localIsPhone
        return if (updatePhone) "pairPhoneProtocolUpdate" else "pairProtocolUpdate"
    }

    private fun match(local: Int, advertised: Int, compatibleRoute: Boolean): CompanionProtocolMatch =
        CompanionProtocolMatch(advertised, advertised != NO_VERSION && advertised == local && compatibleRoute,
            advertised != NO_VERSION && advertised != local)

    private fun parse(value: String?): Int = value?.toIntOrNull()
        ?.takeIf { it in 1..MAX_VERSION && it.toString() == value } ?: NO_VERSION
}
