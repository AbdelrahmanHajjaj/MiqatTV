package tv.miqat.companion.core

object AndroidPackageUpdate {
    fun available(installed: Long, candidate: Long): Boolean = installed > 0 && candidate > installed
}
