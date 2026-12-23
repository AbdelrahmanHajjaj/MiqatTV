package tv.miqat.core

/** The Android version a Staging tag such as `v0.9.2-staging.3` was built with. */
object StagingVersion {
    private const val MAX_ANDROID_VERSION_CODE = 2_100_000_000L
    private const val LAST_LEGACY_VERSION_CODE = 40L
    private val tagPattern = Regex("""v([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})-staging\.([1-9][0-9]{0,2})""")

    fun name(tag: String): String? = tagPattern.matchEntire(tag)?.groupValues?.get(1)

    /** Zero when the tag is not a Staging release. */
    fun code(tag: String): Long {
        val match = tagPattern.matchEntire(tag) ?: return 0
        val (major, minor, patch) = match.groupValues[1].split('.').map { it.toLong() }
        val expected = ((major * 100 + minor) * 1000 + patch) * 1000 + match.groupValues[2].toInt()
        return if (minor < 100 && patch < 1000 && expected in (LAST_LEGACY_VERSION_CODE + 1)..MAX_ANDROID_VERSION_CODE) expected else 0
    }
}
