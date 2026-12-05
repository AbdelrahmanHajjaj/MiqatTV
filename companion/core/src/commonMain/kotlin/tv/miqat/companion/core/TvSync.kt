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
        for (category in categories.filter { it in selected }) {
            for (id in fields[category].orEmpty()) {
                val background = id == "appearance.background"
                val options = if (background) choices[id].orEmpty() else choices[id]
                val resolved = phone[id]
                val value = if (background && resolved == "plain" && "solid" in options.orEmpty()) "solid" else resolved
                if (id in uploads) continue
                if (value == null || id !in current || options?.contains(value) == false) {
                    unavailable += category
                } else if (current[id] != value || id in customSlots) {
                    changes[id] = value
                    writing += category
                }
            }
        }
        // Setting a TV city normally applies its defaults. Keep the two calculation values
        // explicitly when only the location is being synced, including on older TVs.
        if ("prayer.location" in changes) {
            for (id in listOf("prayer.method", "prayer.asr")) {
                current[id]?.let { value -> changes.getOrPut(id) { value } }
            }
        }
        return Result(changes, writing, unavailable)
    }
}
