package tv.miqat.companion.core

object PhoneSettingsFile {
    const val FORMAT = "tv.miqat.phone.settings"
    const val VERSION = 1
    const val LIMIT = 65536
    const val FAJR_VOICE = "call.fajr.voice"
    const val FAJR_SOURCE = "call.fajr.voice-source"

    fun fajrSource(ios: Boolean): String = if (ios) "reminders.fajr-voice" else "reminders.voice"

    fun selection(values: Map<String, String>, selected: Set<String>): Map<String, String> =
        values.filterKeys { if (it == FAJR_SOURCE) FAJR_VOICE in selected else it in selected }

    fun review(accepted: Map<String, String>, source: String?, ios: Boolean): Map<String, String> = buildMap {
        putAll(accepted)
        if (FAJR_VOICE in accepted && source == fajrSource(ios)) put(FAJR_VOICE, "inherit")
        for ((id, value) in accepted) {
            if (!id.startsWith("call.") && !id.startsWith("quiet.")) continue
            val prefix = id.substringBeforeLast('.')
            if (id.endsWith(".enabled") && value == "true" && "$prefix.mode" !in accepted) remove(id)
            if (!ios || !id.endsWith(".mode")) continue
            if (value == "vibration") put(id, "silent")
            if (value == "off" && prefix != "quiet") {
                remove(id)
                put("$prefix.enabled", "false")
            }
        }
    }

    fun portable(id: String): Boolean = id !in setOf(
        "about.auto-updates", "prayer.background-location", "prayer.travel-refresh", "prayer.location", "prayer.zone",
    ) && !id.endsWith(".before-explicit")

    fun accepts(spec: SettingSpec, value: String): Boolean {
        if (!portable(spec.id) || value == "custom") return false
        if (spec.id == FAJR_VOICE && value == "inherit") return false
        if (spec.id.startsWith("call.") && spec.id.endsWith(".before") && value == "inherit") return true
        if (!spec.accepts(value)) return false
        if (spec.kind != "number") return true
        val number = value.toInt()
        return number.toString() == value && (number - spec.minimum) % spec.step == 0
    }

    fun changes(selected: Map<String, String>): Map<String, String> = buildMap {
        for ((id, value) in selected) {
            require(portable(id) && value != "custom")
            if (id.startsWith("call.") && id.endsWith(".before") && value == "inherit")
                put("$id-explicit", "false")
            else put(id, value)
            if (id.endsWith(".length-percent")) {
                val cap = id.removeSuffix(".length-percent") + ".duration"
                if (cap !in selected) put(cap, "0")
            }
        }
    }
}
