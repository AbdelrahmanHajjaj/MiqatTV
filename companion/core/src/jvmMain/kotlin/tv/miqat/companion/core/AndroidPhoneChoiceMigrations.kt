package tv.miqat.companion.core

import tv.miqat.core.AppearanceDraft
import tv.miqat.core.PhoneBackground

data class AndroidPhoneChoiceMigration(val version: Int, val id: String, val from: String, val to: String)
data class AndroidPhoneChoiceDefault(val since: Int, val id: String, val value: String)

object AndroidPhoneChoiceMigrations {
    private const val backgroundId = "appearance.background"
    private val settingId = Regex("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+")

    private val weekdaySoundId = Regex("(call\\.[a-z]+)\\.day-([0-6])-sound")

    @JvmOverloads
    fun apply(
        savedVersion: Int,
        currentVersion: Int,
        values: Map<String, String>,
        migrations: List<AndroidPhoneChoiceMigration>,
        presetRecipes: Map<Int, Map<String, String>> = emptyMap(),
        introductions: List<AndroidPhoneChoiceDefault> = emptyList(),
    ): Map<String, String> {
        require(savedVersion in 1..currentVersion) { "Invalid saved Android phone settings version" }
        val updated = values.toMutableMap()
        for ((id, value) in values) {
            if (legacyVoice(id, value))
                updated[id] = if (id == "call.fajr.voice") "chebae_fajr" else "almalki"
        }
        val seen = mutableSetOf<Triple<Int, String, String>>()
        var previousVersion = 2
        for ((version, id, from, to) in migrations) {
            require(version in previousVersion..currentVersion) { "Invalid Android phone choice migration version: $version" }
            require(id.matches(settingId) && from.isNotEmpty() && to.isNotEmpty() && from != to) {
                "Invalid Android phone choice migration"
            }
            require(!legacyVoice(id, from) && !legacyVoice(id, to)) {
                "Android phone choice migration must use normalized voice IDs: $id"
            }
            require(id != backgroundId ||
                PhoneBackground.choiceScene(from) == from && PhoneBackground.choiceScene(to) == to && to != "theme") {
                "Android phone choice migration must use normalized background IDs: $id"
            }
            require(id != "quiet.mode" || from != "off") {
                "Android quiet hours Off must continue to suppress alerts"
            }
            require(seen.add(Triple(version, id, from))) {
                "Duplicate Android phone choice migration: $id at $version"
            }
            previousVersion = version
        }
        val newDefaults = introductions.filter { it.since > savedVersion && it.since <= currentVersion }
            .sortedBy { it.since }.iterator()
        var seed = if (newDefaults.hasNext()) newDefaults.next() else null
        fun introduceDefaults(through: Int) {
            while (true) {
                val introduced = seed ?: return
                if (introduced.since > through) return
                updated.getOrPut(introduced.id) { introduced.value }
                seed = if (newDefaults.hasNext()) newDefaults.next() else null
            }
        }
        val applied = mutableSetOf<String>()
        for ((version, rules) in migrations.groupBy { it.version }) {
            if (version <= savedVersion) continue
            introduceDefaults(version)
            val recipes = presetRecipes[version]
            val savedAppearance = if (recipes.isNullOrEmpty()) null else appearance(updated)
            val changed = mutableSetOf<String>()
            for ((_, id, from, to) in rules) {
                if (updated[id] != from || !changed.add(id)) continue
                updated[id] = to
                if (from == "off") preserveOptOut(id, updated)
            }
            if (savedAppearance != null && backgroundId in changed) {
                val recipe = recipes?.get(savedAppearance.theme)
                val migrated = appearance(updated)
                if (migrated != null)
                    updated[backgroundId] = PhoneBackground.migratedThemeBackground(savedAppearance, migrated, recipe)
            }
            applied.addAll(changed)
        }
        introduceDefaults(currentVersion)
        for (id in applied) {
            val destination = updated.getValue(id)
            val needsImportedData = destination == "custom" && (id == "appearance.theme" || id.endsWith(".voice"))
            require(!needsImportedData) {
                "Android phone choice migration requires imported data for $id"
            }
            require(id != "prayer.zone" || destination == "system") {
                "Android phone time zone choice migration must end at system"
            }
            require(id != "quiet.mode" || PhonePrayerRules.supportsQuietMode(destination)) {
                "Invalid Android phone quiet mode migration destination"
            }
            require(!isPrayerMode(id) || PhonePrayerRules.prayerMode(destination) >= 0) {
                "Invalid Android phone prayer mode migration destination: $id"
            }
        }
        return updated
    }

    private fun appearance(values: Map<String, String>): AppearanceDraft? {
        val preset = values["appearance.preset"] ?: return null
        val theme = values["appearance.theme"] ?: return null
        val background = values[backgroundId] ?: return null
        return AppearanceDraft(preset, theme, background)
    }

    private fun preserveOptOut(id: String, values: MutableMap<String, String>) {
        if (isPrayerMode(id)) {
            values[id.removeSuffix(".mode") + ".enabled"] = "false"
            return
        }
        val day = weekdaySoundId.matchEntire(id) ?: return
        val (prayer, weekday) = day.destructured
        val days = "$prayer.weekdays"
        val mask = values[days]?.toInt() ?: return
        values[days] = (mask and (1 shl weekday.toInt()).inv()).toString()
    }

    private fun isPrayerMode(id: String): Boolean = id.startsWith("call.") && id.endsWith(".mode")

    private fun legacyVoice(id: String, value: String): Boolean =
        id.endsWith(".voice") && value == "alafasy"
}
