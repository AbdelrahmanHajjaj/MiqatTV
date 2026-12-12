package tv.miqat.companion.core

object AndroidPackageUpdate {
    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed

    fun obsoleteInstallation(serialOwners: List<String>, savedPairings: Set<String>, selectedForRepair: String?): String? {
        val owner = serialOwners.singleOrNull() ?: return null
        return owner.takeIf { it == selectedForRepair || it !in savedPairings }
    }

    fun movedLegacyInstallation(serialHosts: List<String>, pairedHosts: Set<String>, currentHost: String): String? =
        serialHosts.singleOrNull()?.takeIf { it.isNotBlank() && it != currentHost && it !in pairedHosts && currentHost !in pairedHosts }
}
