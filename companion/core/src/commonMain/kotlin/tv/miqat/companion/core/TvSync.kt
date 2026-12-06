package tv.miqat.companion.core

/** The same sync choices and dependency rules apply to both phone apps. */
object TvSync {
    val categories = listOf("location", "calculation", "offsets", "adhan", "recordings", "custom",
        "appearance", "display", "radio")
    val defaults = listOf("location", "calculation", "offsets")

    private val prayers = listOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha")
    private val fields = mapOf(
        "location" to listOf("prayer.location"),
        "calculation" to listOf("prayer.method", "prayer.asr", "prayer.hijri"),
        "offsets" to prayers.map { "offsets.$it" },
        "adhan" to listOf("reminders.adhan") + prayers.filterNot { it == "sunrise" }.map { "prayer.adhan-$it" },
        "recordings" to listOf("reminders.voice", "reminders.fajr-voice", "reminders.volume"),
        "appearance" to listOf("appearance.theme", "appearance.background", "appearance.reduce-motion"),
        "display" to listOf("display.language", "display.clock", "display.digits", "display.size"),
        "radio" to listOf("radio.station"),
    )

    class Result(
        val changes: Map<String, String>,
        val writing: Set<String>,
        val unavailable: Set<String>,
    ) {
        val skipped: Boolean get() = unavailable.isNotEmpty()
    }

    fun patch(
        selected: List<String>,
        phone: Map<String, String>,
        current: Map<String, String>,
        choices: Map<String, List<String>>,
        customSlots: List<String>,
        uploads: List<String>,
    ): Result {
        val changes = linkedMapOf<String, String>()
        val writing = linkedSetOf<String>()
        val unavailable = linkedSetOf<String>()
        fun supportedPhoneValue(id: String): String? {
            val value = phone[id] ?: return null
            val background = id == "appearance.background"
            val options = if (background) choices[id].orEmpty() else choices[id]
            val wireValue = if (background && value == "plain" && "solid" in options.orEmpty()) "solid" else value
            return wireValue.takeIf { id in current && options?.contains(it) != false }
        }
        for (category in categories.filter { it in selected }) {
            for (id in fields[category].orEmpty()) {
                if (id in uploads) continue
                val value = supportedPhoneValue(id)
                if (value == null || (id == "appearance.theme" && value == "custom")) {
                    unavailable += category
                } else if (current[id] != value || id in customSlots) {
                    changes[id] = value
                    writing += category
                }
            }
        }
        if ("prayer.location" in changes) {
            // Setting a TV city normally applies its defaults, including on older TVs.
            for (id in listOf("prayer.method", "prayer.asr")) {
                current[id]?.let { value -> changes.getOrPut(id) { value } }
            }
            val matchingCalculation = "calculation" in selected && fields.getValue("calculation").all { id ->
                id !in uploads && supportedPhoneValue(id)?.let { it == current[id] } == true
            }
            if (matchingCalculation) {
                // A v1 Location-only sync echoes Method and Asr but omits Hijri.
                changes["prayer.hijri"] = current.getValue("prayer.hijri")
                writing += "calculation"
            }
        }
        return Result(changes, writing, unavailable)
    }
}
