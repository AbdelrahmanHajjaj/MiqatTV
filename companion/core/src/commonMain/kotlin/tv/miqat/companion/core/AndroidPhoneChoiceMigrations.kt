package tv.miqat.companion.core

data class AndroidPhoneChoiceMigration(val version: Int, val id: String, val from: String, val to: String)

object AndroidPhoneChoiceMigrations {
    private val settingId = Regex("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+")

    fun apply(
        savedVersion: Int,
        currentVersion: Int,
        values: Map<String, String>,
        migrations: List<AndroidPhoneChoiceMigration>,
    ): Map<String, String> {
        require(savedVersion in 1..currentVersion) { "Invalid saved Android phone settings version" }
        val updated = values.toMutableMap()
        for ((id, value) in values) {
            if (id.endsWith(".voice") && value == "alafasy")
                updated[id] = if (id == "call.fajr.voice") "chebae_fajr" else "almalki"
        }
        if (migrations.isEmpty()) return updated
        val appliedVersions = mutableMapOf<String, Int>()
        val seen = mutableSetOf<Triple<Int, String, String>>()
        var previousVersion = 2
        for ((version, id, from, to) in migrations) {
            require(version in previousVersion..currentVersion) { "Invalid Android phone choice migration version: $version" }
            require(id.matches(settingId) && from.isNotEmpty() && to.isNotEmpty() && from != to) {
                "Invalid Android phone choice migration"
            }
            require(seen.add(Triple(version, id, from))) {
                "Duplicate Android phone choice migration: $id at $version"
            }
            if (version > (appliedVersions[id] ?: savedVersion) && updated[id] == from) {
                updated[id] = to
                appliedVersions[id] = version
            }
            previousVersion = version
        }
        return updated
    }
}
