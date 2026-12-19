package tv.miqat.companion.core

object PublicReleaseVersion {
    private const val MAX_ANDROID_VERSION_CODE = 2_100_000_000L
    private const val LAST_LEGACY_VERSION_CODE = 40L
    private val tagPattern = Regex("""v([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})(?:-staging\.([1-9][0-9]{0,2}))?""")

    fun fromTag(tag: String): String? = tagPattern.matchEntire(tag)?.groupValues?.get(1)

    fun matchesAndroidPackage(tag: String, staging: Boolean, name: String, code: Long, productionCode: Long): Boolean {
        val match = tagPattern.matchEntire(tag) ?: return false
        if (name != match.groupValues[1] || code !in 1L..MAX_ANDROID_VERSION_CODE) return false
        val attempt = match.groups[2]?.value?.toInt()
        if (attempt == null) return !staging && code == productionCode
        if (!staging) return false
        val (major, minor, patch) = name.split('.').map { it.toLong() }
        val expected = ((major * 100 + minor) * 1000 + patch) * 1000 + attempt
        return minor < 100 && patch < 1000 && code > LAST_LEGACY_VERSION_CODE && code == expected
    }
}
