@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object CompanionProtocol {
    const val HEADER = "Miqat-Protocol"
    const val LEGACY_VERSION = 1

    fun advertisedVersion(header: String?): Int = header?.toIntOrNull()
        ?.takeIf { it in 1..999 && it.toString() == header } ?: 0

    fun requestVersion(route: Int, header: String?, read: Boolean): Int {
        val peer = if (route == LEGACY_VERSION && header == null) LEGACY_VERSION else advertisedVersion(header)
        return if (peer == route || read && route == LEGACY_VERSION) peer else 0
    }

    fun supportsPairedRemote(local: Int, peer: Int): Boolean =
        peer == local || local == 2 && peer == LEGACY_VERSION

    fun isStopCommand(command: String): Boolean = command == "radio.stop" || command == "tests.cancel"

    fun canUseAdvertisedStop(command: String, local: Int, authenticated: Int, advertised: Int): Boolean =
        isStopCommand(command) && local in 2..999 && authenticated == local && advertised == local

    fun refreshAfterCommand(status: String): Boolean = status == "accepted" || status == "unavailable"

    fun canCompletePendingGrant(local: Int, pending: Boolean, issued: Int, scanned: Int): Boolean =
        pending && local == (if (issued == 0) LEGACY_VERSION else issued) && (scanned == 0 || scanned == local)

    fun updateMessage(local: Int, peer: Int, localIsPhone: Boolean): String =
        if ((peer > local) == localIsPhone) "pairPhoneProtocolUpdate" else "pairProtocolUpdate"
}
