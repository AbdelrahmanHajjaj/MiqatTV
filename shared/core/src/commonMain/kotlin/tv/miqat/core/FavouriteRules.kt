@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object FavouriteRules {
    const val MIN = 4
    const val MAX = HomeNavigation.MAX_APPS
    private const val ADD = "favourites.add"
    private const val REMOVE = "favourites.remove"
    private const val EARLIER = "favourites.move-earlier"
    private const val LATER = "favourites.move-later"
    private const val REPLACE = "favourites.replace"
    private const val CANCEL = "favourites.cancel"

    fun valid(order: Array<String>, available: Array<String>): Boolean =
        order.size in MIN..MAX && order.distinct().size == order.size && order.all { it in available }

    fun visibleCount(count: Int, classic: Boolean): Int = count.coerceIn(0, if (classic) MIN else MAX)

    fun columns(count: Int, classic: Boolean): Int {
        val visible = visibleCount(count, classic)
        return maxOf(1, if (classic) visible else (visible + 1) / 2)
    }

    fun actions(order: Array<String>, app: String): Array<String> {
        require(order.size in MIN..MAX && app.isNotEmpty())
        val position = order.indexOf(app)
        val actions = mutableListOf<String>()
        if (position >= 0) {
            if (order.size > MIN) actions.add(REMOVE)
            if (position > 0) actions.add(EARLIER)
            if (position < order.lastIndex) actions.add(LATER)
        } else {
            if (order.size < MAX) actions.add(ADD)
            actions.add(REPLACE)
        }
        actions.add(CANCEL)
        return actions.toTypedArray()
    }

    fun edit(order: Array<String>, app: String, action: String, slot: Int): Array<String> {
        require(action != CANCEL && action in actions(order, app))
        val next = order.toMutableList()
        when (action) {
            ADD -> next.add(app)
            REMOVE -> next.remove(app)
            EARLIER, LATER -> {
                val position = next.indexOf(app)
                next.removeAt(position)
                next.add(position + if (action == EARLIER) -1 else 1, app)
            }
            REPLACE -> {
                require(slot in next.indices)
                next[slot] = app
            }
        }
        return next.toTypedArray()
    }
}
