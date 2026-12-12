package tv.miqat.companion.core

object AndroidPackageUpdate {
    sealed class Source {
        object Current : Source()
        object Conflict : Source()
        data class Pairing(val pin: String) : Source()
        data class Legacy(val host: String) : Source()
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
        if (!currentLegacy && (host in records.serialsByHost || records.hasCurrentPort)) return Source.Conflict
        if (records.hostsByPin.any { (owner, address) -> address == host && owner !in owners }) return Source.Conflict
        records.selectedPredecessor?.let { return if (it in owners) Source.Pairing(it) else Source.Conflict }
        if (currentLegacy) return if (owners.isEmpty()) Source.Current else Source.Legacy(host)
        if (owners.size > 1) return Source.Conflict
        owners.singleOrNull()?.let { return Source.Pairing(it) }
        val legacyHosts = records.serialsByHost.filterValues { it == serial }.keys.toList()
        val pairedHosts = records.hostsByPin.values.toSet()
        movedLegacyInstallation(legacyHosts, pairedHosts, host)?.let { return Source.Legacy(it) }
        return if (legacyHosts.isEmpty() && host !in pairedHosts) Source.Current else Source.Conflict
    }

    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed

    fun obsoleteInstallation(serialOwners: List<String>, savedPairings: Set<String>, selectedForRepair: String?): String? {
        val owner = serialOwners.singleOrNull() ?: return null
        return owner.takeIf { it == selectedForRepair || it !in savedPairings }
    }

    fun movedLegacyInstallation(serialHosts: List<String>, pairedHosts: Set<String>, currentHost: String): String? =
        serialHosts.singleOrNull()?.takeIf { it.isNotBlank() && it != currentHost && it !in pairedHosts && currentHost !in pairedHosts }
}
