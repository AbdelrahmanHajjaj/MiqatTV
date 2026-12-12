package tv.miqat.companion.core

object PublicReleaseVersion {
    private val tagPattern = Regex("""v([0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6})(?:-staging\.[1-9][0-9]{0,2})?""")

    fun fromTag(tag: String): String? = tagPattern.matchEntire(tag)?.groupValues?.get(1)
}
