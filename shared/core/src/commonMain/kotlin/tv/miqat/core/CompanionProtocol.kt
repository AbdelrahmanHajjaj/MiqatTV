@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object CompanionProtocol {
    const val HEADER = "Miqat-Protocol"
    const val LEGACY_VERSION = 1

    fun advertisedVersion(header: String?): Int = header?.toIntOrNull()
        ?.takeIf { it in 1..999 && it.toString() == header } ?: 0

    fun requestVersion(route: Int, header: String?, discovery: Boolean): Int {
        val peer = if (header == null && route == LEGACY_VERSION) LEGACY_VERSION else advertisedVersion(header)
        return if (route == peer || discovery && route == LEGACY_VERSION) peer else 0
    }

    fun supportsPairedRemote(local: Int, peer: Int): Boolean =
        peer == local || local == 2 && peer == LEGACY_VERSION

    fun updateMessage(local: Int, peer: Int, localIsPhone: Boolean): String =
        if ((peer > local) == localIsPhone) "pairPhoneProtocolUpdate" else "pairProtocolUpdate"
}
