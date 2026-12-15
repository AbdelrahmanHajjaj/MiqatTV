@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

/** Compare semantic settings against an editor baseline without touching storage. */
@JsExport
object SettingChanges {
    fun baselineIndices(ids: Array<String>, groups: Array<String>, expected: Array<String?>, changes: Array<String>): IntArray {
        require(groups.size == ids.size && expected.size == ids.size)
        require(ids.distinct().size == ids.size && changes.distinct().size == changes.size)
        require(changes.all { it in ids }) { "Unknown setting" }
        val changedGroups = mutableSetOf<String>()
        for (i in ids.indices) if (ids[i] in changes && groups[i].isNotEmpty()) changedGroups.add(groups[i])
        val result = mutableListOf<Int>()
        for (i in ids.indices) {
            if (ids[i] !in changes && (groups[i].isEmpty() || groups[i] !in changedGroups)) continue
            require(expected[i] != null) { "Missing edit baseline: ${ids[i]}" }
            result.add(i)
        }
        return result.toIntArray()
    }

    fun conflicts(
        ids: Array<String>, groups: Array<String>, current: Array<String>,
        expected: Array<String?>, changes: Array<String>,
    ): Array<String> {
        require(current.size == ids.size)
        return baselineIndices(ids, groups, expected, changes)
            .filter { current[it] != expected[it] }.map { ids[it] }.toTypedArray()
    }
}
