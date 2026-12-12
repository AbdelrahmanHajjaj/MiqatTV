package tv.miqat.companion.core

object AndroidPackageUpdate {
    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed

    fun obsoleteInstallation(serialOwners: List<String>, savedPairings: Set<String>, selectedForRepair: String?): String? {
        val owner = serialOwners.singleOrNull() ?: return null
        return owner.takeIf { it == selectedForRepair || it !in savedPairings }
    }
}
