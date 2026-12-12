package tv.miqat.companion.core

object AndroidPackageUpdate {
    sealed class Source {
        object Current : Source()
        object Conflict : Source()
        data class Pairing(val pin: String) : Source()
        data class Legacy(val host: String) : Source()
        object NewBinding : Source()
    }

    data class Records(
        val serialsByPin: Map<String, String>,
        val hostsByPin: Map<String, String>,
        val serialsByHost: Map<String, String>,
        val hasCurrentPort: Boolean,
        val selectedPredecessor: String?,
    )

    fun installationSource(records: Records, pin: String, host: String, serial: String): Source {
        val owners = records.serialsByPin.filterValues { it == serial }.keys
        val currentLegacy = records.serialsByHost[host] == serial
        if (pin in records.serialsByPin) return when {
            pin !in owners -> Source.Conflict
            owners.size > 1 || currentLegacy -> Source.Pairing(pin)
            else -> Source.Current
        }
        val addressConflict = !currentLegacy && (host in records.serialsByHost || records.hasCurrentPort) ||
            records.hostsByPin.any { (owner, address) -> address == host && owner !in owners }
        records.selectedPredecessor?.let { return if (it in owners && !addressConflict) Source.Pairing(it) else Source.Conflict }
        if (currentLegacy) return Source.Legacy(host)
        if (addressConflict || owners.isNotEmpty()) return Source.NewBinding
        val legacyHosts = records.serialsByHost.filterValues { it == serial }.keys.toList()
        val pairedHosts = records.hostsByPin.values.toSet()
        movedLegacyInstallation(legacyHosts, pairedHosts, host)?.let { return Source.Legacy(it) }
        return if (legacyHosts.isEmpty() && host !in pairedHosts) Source.Current else Source.NewBinding
    }

    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed

    fun retiredPredecessor(verifiedPredecessor: String?, selectedPin: String, savedPairings: Set<String>): String? =
        verifiedPredecessor?.takeIf { it != selectedPin && it !in savedPairings }

    fun movedLegacyInstallation(serialHosts: List<String>, pairedHosts: Set<String>, currentHost: String): String? =
        serialHosts.singleOrNull()?.takeIf { it.isNotBlank() && it != currentHost && it !in pairedHosts && currentHost !in pairedHosts }
}
