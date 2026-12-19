package tv.miqat.companion.core

object PublicReleaseVersion {
    private const val MAX_ANDROID_VERSION_CODE = 2_100_000_000L
    private const val LAST_LEGACY_VERSION_CODE = 40L
    private const val CANDIDATE = "[Verified Staging candidate]"
    private const val LINK = "$CANDIDATE(https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/tag/"
    private val tagPattern = Regex("""v([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})(?:-staging\.([1-9][0-9]{0,2}))?""")

    fun fromTag(tag: String): String? = tagPattern.matchEntire(tag)?.groupValues?.get(1)

    fun productionCode(tag: String, notes: String): Long {
        val line = notes.lineSequence().singleOrNull { it.startsWith(CANDIDATE) } ?: return 0
        if (!line.startsWith("$LINK$tag-staging.") || !line.endsWith(").")) return 0
        return stagingCode(line.substring(LINK.length, line.length - 2))
    }

    fun matchesAndroidPackage(tag: String, staging: Boolean, name: String, code: Long, productionCode: Long): Boolean {
        if (name != fromTag(tag) || code !in 1L..MAX_ANDROID_VERSION_CODE) return false
        return if (staging) code == stagingCode(tag) else tag == "v$name" && code == productionCode
    }

    private fun stagingCode(tag: String): Long {
        val match = tagPattern.matchEntire(tag) ?: return 0
        val attempt = match.groups[2]?.value?.toInt() ?: return 0
        val name = match.groupValues[1]
        val (major, minor, patch) = name.split('.').map { it.toLong() }
        val expected = ((major * 100 + minor) * 1000 + patch) * 1000 + attempt
        return if (minor < 100 && patch < 1000 && expected in (LAST_LEGACY_VERSION_CODE + 1)..MAX_ANDROID_VERSION_CODE) expected else 0
    }
}
