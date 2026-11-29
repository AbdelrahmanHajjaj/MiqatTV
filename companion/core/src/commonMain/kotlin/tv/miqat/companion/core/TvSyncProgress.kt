package tv.miqat.companion.core

enum class TvSyncProgressState { WAITING, WORKING, CHECKED, FAILED, SKIPPED }

data class TvSyncProgressRow(
    val id: String,
    val state: TvSyncProgressState,
    val percent: Int?,
    val message: String,
    internal val contribution: Int = 0,
)
data class TvSyncProgressSnapshot(val rows: List<TvSyncProgressRow>, val percent: Int)

/** Per-category timeline for the foreground copy. Percentages describe processed work. */
class TvSyncProgress(selected: List<String>) {
    private val rows = (listOf("connection") + TvSync.categories.filter { it in selected })
        .associateWithTo(linkedMapOf()) { TvSyncProgressRow(it, TvSyncProgressState.WAITING, null, "") }

    init {
        working("connection", "reading_settings")
    }

    fun snapshot(): TvSyncProgressSnapshot {
        val completed = rows.values.sumOf {
            when (it.state) {
                TvSyncProgressState.WAITING -> 0
                TvSyncProgressState.WORKING -> it.contribution
                else -> 100
            }
        }
        return TvSyncProgressSnapshot(rows.values.toList(), completed / rows.size)
    }

    fun settingsRead(patch: TvSync.Result) {
        finish("connection", TvSyncProgressState.CHECKED, "tv_sync_complete_item")
        for (id in rows.keys.filter { it != "connection" && it != "custom" }) {
            when {
                id in patch.writing -> working(id, "tv_sync_writing")
                id in patch.unavailable -> finish(id, TvSyncProgressState.SKIPPED, "tv_sync_unavailable")
                else -> finish(id, TvSyncProgressState.CHECKED, "tv_sync_current_item")
            }
        }
    }

    fun settingsWritten(patch: TvSync.Result) {
        for (id in patch.writing) {
            if (id in patch.unavailable) finish(id, TvSyncProgressState.SKIPPED, "tv_sync_partial_item")
            else finish(id, TvSyncProgressState.CHECKED, "tv_sync_complete_item")
        }
    }

    fun settingsRejected(status: String) = failUnfinished(when (status) {
        "conflict" -> "tv_sync_changed"
        "busy" -> "tv_sync_tv_busy"
        else -> "tv_sync_failed"
    })

    fun recordingProgress(id: String, percent: Int, completed: Int, total: Int) =
        transfer("custom", percent, completed, total,
            if (id == "reminders.fajr-voice") "tv_sync_send_fajr" else "tv_sync_send_default")

    fun recordingsFinished(supported: Boolean, expected: List<String>, failed: List<String>) {
        val (state, message) = when {
            !supported -> TvSyncProgressState.SKIPPED to "tv_sync_unavailable"
            expected.isEmpty() -> TvSyncProgressState.SKIPPED to "tv_sync_no_recordings"
            failed.isEmpty() -> TvSyncProgressState.CHECKED to "tv_sync_complete_item"
            failed.size > 1 -> TvSyncProgressState.FAILED to "tv_sync_failed_recordings"
            "reminders.fajr-voice" in failed -> TvSyncProgressState.FAILED to "tv_sync_failed_fajr"
            else -> TvSyncProgressState.FAILED to "tv_sync_failed_default"
        }
        finish("custom", state, message)
    }

    private fun working(id: String, message: String) = update(id, TvSyncProgressState.WORKING, null, message)

    private fun transfer(id: String, percent: Int, completed: Int, total: Int, message: String) {
        val sent = percent.coerceIn(0, 99)
        val contribution = (completed * 100 + sent) / total
        val previous = rows[id] ?: return
        if (contribution < previous.contribution) return
        rows[id] = TvSyncProgressRow(id, TvSyncProgressState.WORKING, sent, message, contribution)
    }

    private fun finish(id: String, state: TvSyncProgressState, message: String) = update(id, state, null, message)

    fun failUnfinished(message: String) {
        if (rows.values.none { it.state == TvSyncProgressState.WORKING }) {
            finish("connection", TvSyncProgressState.FAILED, message)
        }
        for (row in rows.values.toList()) {
            when (row.state) {
                TvSyncProgressState.WORKING -> finish(row.id, TvSyncProgressState.FAILED, message)
                TvSyncProgressState.WAITING -> finish(row.id, TvSyncProgressState.SKIPPED, "tv_sync_not_run")
                else -> Unit
            }
        }
    }

    private fun update(id: String, state: TvSyncProgressState, percent: Int?, message: String) {
        if (id in rows) rows[id] = TvSyncProgressRow(id, state, percent, message)
    }
}
