package tv.miqat.companion.core

object AndroidPackageUpdate {
    sealed class Source {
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
        records.serialsByPin[pin]?.let { saved ->
            return if (differentSerials(serial, saved)) Source.Conflict else Source.Pairing(pin)
        }
        records.selectedPredecessor?.let { previous ->
            val saved = records.serialsByPin[previous] ?: return Source.Conflict
            if (differentSerials(serial, saved)) return Source.NewBinding
            val observed = serial.ifEmpty { saved }
            val otherAtHost = records.hostsByPin.any { (owner, address) ->
                owner != previous && address == host && differentSerials(observed, records.serialsByPin[owner].orEmpty())
            }
            val legacy = records.serialsByHost[host]
            val conflictingHost = if (legacy == null) records.hasCurrentPort && records.hostsByPin[previous] != host
                else differentSerials(observed, legacy)
            return if (otherAtHost || conflictingHost) Source.Conflict else Source.Pairing(previous)
        }
        if (serial.isEmpty()) return Source.NewBinding
        val owners = records.serialsByPin.filterValues { it == serial }.keys
        val currentLegacy = records.serialsByHost[host] == serial
        val addressConflict = !currentLegacy && (host in records.serialsByHost || records.hasCurrentPort) ||
            records.hostsByPin.any { (owner, address) -> address == host && owner !in owners }
        if (currentLegacy) return Source.Legacy(host)
        if (addressConflict || owners.isNotEmpty()) return Source.NewBinding
        val legacyHosts = records.serialsByHost.filterValues { it == serial }.keys.toList()
        val pairedHosts = records.hostsByPin.values.toSet()
        movedLegacyInstallation(legacyHosts, pairedHosts, host)?.let { return Source.Legacy(it) }
        return Source.NewBinding
    }

    private fun differentSerials(first: String, second: String): Boolean =
        first.isNotEmpty() && second.isNotEmpty() && first != second

    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed

    fun retiredPredecessor(verifiedPredecessor: String?, selectedPin: String, savedPairings: Set<String>): String? =
        verifiedPredecessor?.takeIf { it != selectedPin && it !in savedPairings }

    fun movedLegacyInstallation(serialHosts: List<String>, pairedHosts: Set<String>, currentHost: String): String? =
        serialHosts.singleOrNull()?.takeIf { it.isNotBlank() && it != currentHost && it !in pairedHosts && currentHost !in pairedHosts }
}
