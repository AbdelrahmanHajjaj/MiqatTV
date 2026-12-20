package tv.miqat.companion.core

class TvServiceUse internal constructor(
    private val screensavers: Set<String>,
    private val clients: Map<String, Set<String>>,
) {
    fun screensaver(app: String) = app in screensavers
    fun clientProcesses(app: String) = clients[app].orEmpty().sorted()
    fun protectedApp(app: String) = screensaver(app) || app in clients
}

object TvServiceScan {
    private val component = Regex("""([\w.]+)/[\w.$]+""")
    private val binding = Regex("""binding=AppBindRecord\{[\da-fA-F]+ ([\w.]+)/[^:\s]+:([\w.]+(?::[^}\s]+)?)\}""")

    fun parse(output: String): TvServiceUse? {
        val lines = output.lineSequence().map { it.trim() }.iterator()
        val screensavers = mutableSetOf<String>()
        repeat(2) {
            if (!lines.hasNext()) return null
            val value = lines.next()
            if (value != "null" && value.isNotEmpty()) {
                for (entry in value.split(',')) {
                    val match = component.matchEntire(entry.trim()) ?: return null
                    screensavers.add(match.groupValues[1])
                }
            }
        }
        if (!lines.hasNext() || !lines.next().startsWith("ACTIVITY MANAGER SERVICES (")) return null
        val clients = mutableMapOf<String, MutableSet<String>>()
        for (line in lines) {
            if (line == "MIQAT_SERVICES_COMPLETE" && !lines.hasNext()) return TvServiceUse(screensavers, clients)
            val match = binding.matchEntire(line) ?: return null
            val (service, client) = match.destructured
            clients.getOrPut(service) { mutableSetOf() }.add(client)
        }
        return null
    }
}
