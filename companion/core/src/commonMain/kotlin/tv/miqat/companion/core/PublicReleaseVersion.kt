package tv.miqat.companion.core

import tv.miqat.core.StagingVersion

object PublicReleaseVersion {
    private const val MAX_ANDROID_VERSION_CODE = 2_100_000_000L
    private const val CANDIDATE = "[Verified Staging candidate]"
    private const val LINK = "$CANDIDATE(https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/tag/"
    private val tagPattern = Regex("""v([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})(?:-staging\.[1-9][0-9]{0,2})?""")

    fun fromTag(tag: String): String? = tagPattern.matchEntire(tag)?.groupValues?.get(1)

    fun productionCode(tag: String, notes: String): Long {
        val line = notes.lineSequence().singleOrNull { it.startsWith(CANDIDATE) } ?: return 0
        if (!line.startsWith("$LINK$tag-staging.") || !line.endsWith(").")) return 0
        return StagingVersion.code(line.substring(LINK.length, line.length - 2))
    }

    fun matchesAndroidPackage(tag: String, staging: Boolean, name: String, code: Long, productionCode: Long): Boolean {
        if (name != fromTag(tag) || code !in 1L..MAX_ANDROID_VERSION_CODE) return false
        return if (staging) code == StagingVersion.code(tag) else tag == "v$name" && code == productionCode
    }
}
