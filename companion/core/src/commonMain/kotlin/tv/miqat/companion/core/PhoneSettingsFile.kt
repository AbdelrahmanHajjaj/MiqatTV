package tv.miqat.companion.core

object PhoneSettingsFile {
    const val FORMAT = "tv.miqat.phone.settings"
    const val VERSION = 1
    const val LIMIT = 65536

    fun portable(id: String): Boolean = id !in setOf(
        "about.auto-updates", "prayer.background-location", "prayer.travel-refresh", "prayer.location", "prayer.zone",
    ) && !id.endsWith(".before-explicit")

    fun accepts(spec: SettingSpec, value: String): Boolean {
        if (!portable(spec.id) || value == "custom") return false
        if (spec.id == "call.fajr.voice" && value == "inherit") return false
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
